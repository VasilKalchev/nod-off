package local.tvidle;

import android.accessibilityservice.AccessibilityService;
import android.animation.ObjectAnimator;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioAttributes;
import android.media.SoundPool;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.view.animation.AccelerateInterpolator;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.LinearInterpolator;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

/**
 * Tracks the last remote button press, shows a countdown (Config.warning) before the configured
 * idle time and puts the TV to sleep when it reaches zero. Key events pass through, except
 * the press that dismisses the countdown: it is consumed so it does not also pause or leave
 * the video. A consumed key still counts as user activity for Android's own idle timer (the
 * backstop): KeyEventDispatcher.setOnKeyEventResult calls PowerManager.userActivity.
 */
public class IdleService extends AccessibilityService {
    private final Handler handler = new Handler(Looper.getMainLooper());
    private WindowManager wm;
    private View overlay;
    private TextView countdown;
    private ProgressBar bar;
    private ObjectAnimator drain;
    private View fading; // a dismissed countdown still fading out
    private boolean urgent;
    private boolean darkening;
    private ColorDrawable scrim;
    private static final long URGENT_MS = 10_000;
    /** The screen fades to black over the last seconds, so the TV dims rather than cuts out. */
    private static final long FADE_MS = 10_000;
    /** The test countdown is short, and ends without turning the TV off. */
    private static final long TEST_MS = 15_000;
    /** How long the end of a test stays on screen before the picture comes back. */
    private static final long TEST_OVER_MS = 2_500;
    /** The running service, for the settings screen (same process). */
    static volatile IdleService instance;

    private long lastActivity;
    private long testDeadline;
    private long testLength; // elapsedRealtime of a test countdown's end, 0 when none
    private boolean screenOn = true;
    private int swallowing = -1; // key code whose press dismissed the countdown, until its release
    private SoundPool sounds;
    private final int[] startSounds = new int[Config.START_SOUNDS.length];
    private final int[] endSounds = new int[Config.END_SOUNDS.length];
    private TextView title, hint;
    private final Runnable testDone = this::activity;

    private final Runnable tick = this::tick;

    private final BroadcastReceiver screen = new BroadcastReceiver() {
        @Override
        public void onReceive(Context c, Intent i) {
            screenOn = Intent.ACTION_SCREEN_ON.equals(i.getAction());
            if (screenOn) GuardWhitelist.applyAsync(IdleService.this);
            activity();
        }
    };

    @Override
    protected void onServiceConnected() {
        wm = getSystemService(WindowManager.class);
        IntentFilter f = new IntentFilter(Intent.ACTION_SCREEN_ON);
        f.addAction(Intent.ACTION_SCREEN_OFF);
        registerReceiver(screen, f);
        GuardWhitelist.applyAsync(this);
        // Media usage: follows the TV volume and mixes with the video without taking audio focus.
        sounds = new SoundPool.Builder().setMaxStreams(2).setAudioAttributes(new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()).build();
        for (int i = 0; i < startSounds.length; i++) {
            startSounds[i] = sounds.load(this, Config.START_SOUNDS[i], 1);
            endSounds[i] = sounds.load(this, Config.END_SOUNDS[i], 1);
        }
        instance = this;
        activity();
    }

    @Override
    public void onDestroy() {
        instance = null;
        handler.removeCallbacksAndMessages(null);
        hide(0);
        if (fading != null) removeNow(fading);
        unregisterReceiver(screen);
        if (sounds != null) sounds.release();
        super.onDestroy();
    }

    @Override
    protected boolean onKeyEvent(KeyEvent event) {
        boolean dismissing = overlay != null;
        activity();
        int code = event.getKeyCode();
        if (event.getAction() == KeyEvent.ACTION_DOWN && dismissing && !passThrough(code)) {
            swallowing = code;
            return true;
        }
        if (code == swallowing) { // the repeats and the release of the dismissing press
            if (event.getAction() == KeyEvent.ACTION_UP) swallowing = -1;
            return true;
        }
        return false;
    }

    /** Keys that keep working while the countdown shows: volume, and turning the TV off. */
    private static boolean passThrough(int code) {
        switch (code) {
            case KeyEvent.KEYCODE_VOLUME_UP:
            case KeyEvent.KEYCODE_VOLUME_DOWN:
            case KeyEvent.KEYCODE_VOLUME_MUTE:
            case KeyEvent.KEYCODE_POWER:
            case KeyEvent.KEYCODE_TV_POWER:
            case KeyEvent.KEYCODE_SLEEP:
                return true;
            default:
                return false;
        }
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {}

    @Override
    public void onInterrupt() {}

    /** Time since the last remote button press. */
    long idleMs() {
        return SystemClock.elapsedRealtime() - lastActivity;
    }

    /** Time until the TV turns off, or -1 when nothing is scheduled. */
    long leftMs() {
        long deadline = deadline();
        return deadline > 0 ? Math.max(0, deadline - SystemClock.elapsedRealtime()) : -1;
    }

    /** Starts a short countdown now: any button cancels it; at zero it shows where the TV would turn off. */
    void startTest() {
        testLength = TEST_MS;
        testDeadline = SystemClock.elapsedRealtime() + testLength;
        handler.removeCallbacks(tick);
        handler.post(tick);
    }

    void configChanged() {
        handler.post(this::activity);
    }

    private long deadline() {
        if (!screenOn) return -1;
        if (testDeadline > 0) return testDeadline;
        long offAfter = Config.offAfter(this);
        return offAfter > 0 ? lastActivity + offAfter : -1;
    }

    /** Restart the idle clock, cancel any countdown (test included). */
    private void activity() {
        lastActivity = SystemClock.elapsedRealtime();
        testDeadline = 0;
        hide(screenOn ? 200 : 0);
        handler.removeCallbacks(tick);
        handler.removeCallbacks(testDone);
        long offAfter = Config.offAfter(this);
        if (!screenOn || offAfter <= 0) return;
        handler.postDelayed(tick, Math.max(0, offAfter - Config.warning(this)));
    }

    private void tick() {
        long deadline = deadline();
        if (deadline <= 0) {
            hide(0);
            return;
        }
        long warning = testDeadline > 0 ? testLength : Config.warning(this);
        long left = deadline - SystemClock.elapsedRealtime();
        if (left <= 0 && testDeadline > 0) {
            testOver();
            return;
        }
        if (left <= 0) {
            hide(0);
            performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN); // goToSleep on Android 9+
            return;
        }
        if (left > warning) { // woke up early, wait for the warning time
            handler.postDelayed(tick, left - warning);
            return;
        }
        show(left, warning);
        handler.postDelayed(tick, left % 1000 == 0 ? 1000 : left % 1000);
    }

    /** Plays a sound set's first sound, for choosing one in the settings. */
    void preview(int set) {
        play(startSounds, set);
    }

    private void play(int[] ids, int set) {
        if (sounds != null && set > 0) sounds.play(ids[set - 1], 1f, 1f, 1, 0, 1f);
    }

    /** The test reached zero: hold the dark screen for a moment instead of turning the TV off. */
    private void testOver() {
        testDeadline = 0;
        if (overlay == null) return;
        countdown.setText("0:00");
        title.setText("Test over");
        hint.setText("Here the TV turns off");
        handler.postDelayed(testDone, TEST_OVER_MS); // then fades out like a dismissal
    }

    private void show(long left, long warning) {
        if (overlay == null) {
            build(warning);
            play(startSounds, Config.sound(this));
            urgent = left <= URGENT_MS; // too late for the second sound right after the first
            if (urgent) urge();
            View shown = overlay;
            String say = "TV turns off in " + Config.spoken(left + 999) + ". Press any button to keep watching.";
            handler.post(() -> { if (overlay == shown) shown.announceForAccessibility(say); });
        }
        countdown.setText(Config.clock(left + 999));
        if (!urgent && left <= URGENT_MS) {
            urgent = true;
            urge();
            play(endSounds, Config.sound(this));
        }
        if (!darkening && left <= FADE_MS) {
            darkening = true;
            ObjectAnimator dark = ObjectAnimator.ofInt(scrim, "alpha", 0, 235);
            dark.setDuration(left);
            dark.setInterpolator(new LinearInterpolator()); // visibly dimming from the first second
            dark.start();
        }
        // Drain the bar smoothly to the deadline; restarted each tick so it never drifts.
        if (drain != null) drain.cancel();
        drain = ObjectAnimator.ofInt(bar, "progress", (int) (left * 1000 / warning), 0);
        drain.setDuration(left);
        drain.setInterpolator(new LinearInterpolator());
        drain.start();
    }

    /** The last seconds: orange time and bar. */
    private void urge() {
        countdown.setTextColor(Ui.WARN);
        bar.setProgressTintList(ColorStateList.valueOf(Ui.WARN));
    }

    /** Removes the countdown, fading it out over fadeMs (0: at once). */
    private void hide(long fadeMs) {
        if (overlay == null) return;
        if (drain != null) drain.cancel();
        drain = null;
        View v = overlay;
        overlay = null;
        if (fadeMs <= 0) {
            removeNow(v);
            return;
        }
        fading = v;
        v.animate().alpha(0f).setDuration(fadeMs).setInterpolator(new AccelerateInterpolator())
                .withEndAction(() -> removeNow(v)).start();
    }

    private void removeNow(View v) {
        if (v == fading) fading = null;
        v.animate().cancel();
        if (v.isAttachedToWindow()) wm.removeView(v);
    }

    /**
     * A compact card in the top-right corner, clear of subtitles and the lower third: the
     * time left first, what happens and how to stop it beside it, and the card's bottom edge
     * draining as the time runs out. No outline: on a TV a bright ring means focus. The card
     * sits in a full-screen window whose background stays clear until the final fade.
     */
    private void build(long warning) {
        urgent = false;
        darkening = false;
        countdown = shadowed(Ui.text(this, "", 48, Color.WHITE, true));
        countdown.setFontFeatureSettings("tnum");
        countdown.setIncludeFontPadding(false);
        countdown.setGravity(Gravity.END);
        // Wide enough for the longest time this countdown shows, so the card never resizes.
        String widest = Config.clock(warning).replaceAll("[0-9]", "0");
        countdown.setMinWidth((int) Math.ceil(countdown.getPaint().measureText(widest)));

        title = shadowed(Ui.text(this, "TV turns off", 20, Color.WHITE, false));
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        hint = shadowed(Ui.text(this, "Press any button to keep watching", 16, Ui.DIM, false));
        hint.setPadding(0, dp(2), 0, 0);
        LinearLayout words = new LinearLayout(this);
        words.setOrientation(LinearLayout.VERTICAL);
        words.addView(title);
        words.addView(hint);

        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(24), dp(16), dp(28), dp(18));
        row.addView(countdown);
        LinearLayout.LayoutParams wp = new LinearLayout.LayoutParams(-2, -2);
        wp.setMarginStart(dp(20));
        row.addView(words, wp);

        bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        bar.setMax(1000);
        bar.setProgressTintList(ColorStateList.valueOf(Ui.ACCENT));
        bar.setProgressBackgroundTintList(ColorStateList.valueOf(Color.argb(60, 255, 255, 255)));

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        // Semi-transparent: the picture stays visible behind it; the text shadows keep it
        // readable over bright scenes.
        bg.setColor(Color.argb(205, Color.red(Ui.BG), Color.green(Ui.BG), Color.blue(Ui.BG)));
        bg.setCornerRadius(dp(16));
        card.setBackground(bg);
        card.setClipToOutline(true); // rounds the bar's ends into the card's corners
        card.addView(row);
        card.addView(bar, new LinearLayout.LayoutParams(-1, dp(5)));

        FrameLayout screen = new FrameLayout(this);
        scrim = new ColorDrawable(Color.BLACK);
        scrim.setAlpha(0);
        screen.setBackground(scrim);
        FrameLayout.LayoutParams cp = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.END);
        cp.topMargin = dp(40);
        cp.setMarginEnd(dp(48));
        screen.addView(card, cp);

        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT);
        overlay = screen;
        wm.addView(overlay, lp);

        // Fades in while sliding from the screen edge it is anchored to; the animator scale
        // setting (Remove animations) turns this off by itself.
        card.setAlpha(0f);
        card.setTranslationX(dp(32));
        card.animate().alpha(1f).translationX(0f).setDuration(420)
                .setInterpolator(new DecelerateInterpolator(2.5f)).start();
    }

    private TextView shadowed(TextView t) {
        t.setShadowLayer(dp(3), 0, dp(1), Color.argb(170, 0, 0, 0));
        return t;
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
