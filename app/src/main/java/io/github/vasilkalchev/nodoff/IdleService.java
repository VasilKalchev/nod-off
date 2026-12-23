package io.github.vasilkalchev.nodoff;

import android.accessibilityservice.AccessibilityService;
import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.drawable.ColorDrawable;
import android.media.AudioAttributes;
import android.media.SoundPool;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.view.animation.AccelerateInterpolator;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.LinearInterpolator;
import android.widget.FrameLayout;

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
    private Popup popup;
    private ObjectAnimator drain;
    private View fading; // a dismissed countdown still fading out
    private boolean urgent;
    private boolean darkening;
    private ColorDrawable scrim;
    private long shownSecond; // the whole seconds left last shown, for the ticking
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
    private int tickSound;
    private View previewView; // the popup as configured, while the settings change it
    private String previewKey; // what previewView shows, to leave it running when nothing changed
    private Runnable previewDemo;
    private ValueAnimator previewDim;
    private static final long PREVIEW_LEAD_MS = 3_000, PREVIEW_REST_MS = 2_000;
    private final Runnable testDone = this::activity;
    // The TV ignored the sleep request: give the picture back instead of a black screen forever.
    private final Runnable sleepFailed = this::activity;
    // After the screen goes off: the overlay stays a moment, as some panels go dark only after
    // the broadcast and dropping the black overlay early flashes the picture.
    private final Runnable offCleanup = () -> { if (!screenOn) hide(0); };
    private static final long SLEEP_WAIT_MS = 5_000, OFF_CLEANUP_MS = 3_000;
    private ObjectAnimator darkAnim;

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
        tickSound = sounds.load(this, R.raw.tick, 1);
        instance = this;
        activity();
    }

    @Override
    public void onDestroy() {
        instance = null;
        handler.removeCallbacksAndMessages(null);
        hide(0);
        hidePreview();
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
        handler.removeCallbacks(sleepFailed);
        handler.removeCallbacks(offCleanup);
        if (screenOn) hide(200);
        else handler.postDelayed(offCleanup, OFF_CLEANUP_MS);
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
            blackOut(); // stays until the screen is off, see offCleanup
            performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN); // goToSleep on Android 9+
            handler.postDelayed(sleepFailed, SLEEP_WAIT_MS);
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

    /**
     * Shows the popup as configured, for the settings screen, in a window that ignores keys so
     * the settings keep focus. Plain: frozen mid-countdown. Ending: the final seconds play out
     * for real, from a moment before them to zero, with the sounds, ticking and the picture
     * (the settings' stand-in, not the settings) dimming, then again from the start. Called
     * after each change; starts over only when something it shows changed.
     */
    void showPreview(boolean ending, Scene picture) {
        long alert = Config.finalMs(this), warning = Config.warning(this);
        String key = ending + " " + Config.theme(this) + " " + Config.size(this) + " " + Config.opacity(this) + " " + Config.position(this)
                + " " + alert + " " + Config.ticking(this) + " " + Config.dims(this) + " " + Config.sound(this)
                + " " + warning;
        if (previewView != null && key.equals(previewKey)) return;
        boolean first = previewView == null;
        hidePreview();
        previewKey = key;
        Popup p = new Popup(this, Config.SCALES[Config.size(this)], Config.opacity(this), Config.clock(warning));
        FrameLayout screen = new FrameLayout(this);
        screen.addView(p.card, Popup.place(this, Config.position(this), 1f));
        screen.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        previewView = screen;
        wm.addView(screen, overlayParams());
        if (first) {
            p.card.setAlpha(0f);
            p.card.animate().alpha(1f).setDuration(200).start();
        }
        if (picture != null) picture.setDim(0);
        if (!ending) {
            p.countdown.setText("1:45");
            p.bar.setProgress(870);
            return;
        }
        // Warning >= every final seconds choice except a minute against a minute countdown.
        long from = Math.min(warning, alert + PREVIEW_LEAD_MS), start = SystemClock.elapsedRealtime();
        long fade = Config.fade(this);
        ObjectAnimator drain = ObjectAnimator.ofInt(p.bar, "progress", (int) (from * 1000 / warning), 0);
        drain.setDuration(from);
        drain.setInterpolator(new LinearInterpolator());
        drain.start();
        previewDemo = new Runnable() {
            long shown = -1;
            boolean urged, dark;

            @Override
            public void run() {
                if (previewView != screen) return;
                long left = from - (SystemClock.elapsedRealtime() - start);
                if (left <= 0) {
                    p.countdown.setText("0:00");
                    previewKey = null; // so the next round rebuilds
                    handler.postDelayed(() -> {
                        if (previewView == screen) showPreview(true, picture);
                    }, PREVIEW_REST_MS);
                    return;
                }
                long second = (left + 999) / 1000;
                p.countdown.setText(Config.clock(left + 999));
                boolean chimed = false;
                if (!urged && left <= alert) {
                    urged = chimed = true;
                    p.urge();
                    play(endSounds, Config.sound(IdleService.this));
                }
                if (!chimed && second != shown && urged && Config.ticking(IdleService.this)) tick(second);
                shown = second;
                if (!dark && fade > 0 && left <= fade && picture != null) {
                    dark = true;
                    ValueAnimator dim = ValueAnimator.ofInt(0, 235);
                    dim.setDuration(left);
                    dim.setInterpolator(new LinearInterpolator());
                    dim.addUpdateListener(a -> picture.setDim((int) a.getAnimatedValue()));
                    previewDim = dim;
                    dim.start();
                }
                handler.postDelayed(this, left % 1000 == 0 ? 1000 : left % 1000);
            }
        };
        handler.post(previewDemo);
    }

    void hidePreview() {
        if (previewDemo != null) handler.removeCallbacks(previewDemo);
        previewDemo = null;
        if (previewDim != null) previewDim.cancel();
        previewDim = null;
        previewKey = null;
        if (previewView == null) return;
        removeNow(previewView);
        previewView = null;
    }

    /** Alternates two pitches, tick and tock, by the seconds left. */
    private void tick(long second) {
        if (sounds != null) sounds.play(tickSound, 1f, 1f, 0, 0, second % 2 == 0 ? 1f : 0.84f);
    }

    private void play(int[] ids, int set) {
        if (sounds != null && set > 0) sounds.play(ids[set - 1], 1f, 1f, 1, 0, 1f);
    }

    /** The test reached zero: hold the dark screen for a moment instead of turning the TV off. */
    private void testOver() {
        testDeadline = 0;
        if (overlay == null) return;
        popup.countdown.setText("0:00");
        popup.title.setText("Test over");
        popup.hint.setText("Here the TV turns off");
        handler.postDelayed(testDone, TEST_OVER_MS); // then fades out like a dismissal
    }

    private void show(long left, long warning) {
        long alert = Config.finalMs(this), fade = Config.fade(this);
        long second = (left + 999) / 1000;
        boolean first = overlay == null;
        if (first) {
            build(warning);
            play(startSounds, Config.sound(this));
            urgent = left <= alert; // too late for the second sound right after the first
            if (urgent) popup.urge();
            View shown = overlay;
            String say = "TV turns off in " + Config.spoken(left + 999) + ". Press any button to keep watching.";
            handler.post(() -> { if (overlay == shown) shown.announceForAccessibility(say); });
        }
        popup.countdown.setText(Config.clock(left + 999));
        boolean chimed = first;
        if (!urgent && left <= alert) {
            urgent = true;
            popup.urge();
            play(endSounds, Config.sound(this));
            chimed = true;
        }
        if (!chimed && second != shownSecond && left <= alert && Config.ticking(this)) tick(second);
        shownSecond = second;
        if (!darkening && left <= fade) {
            darkening = true;
            darkAnim = ObjectAnimator.ofInt(scrim, "alpha", 0, 255);
            darkAnim.setDuration(left);
            darkAnim.setInterpolator(new LinearInterpolator()); // visibly dimming from the first second
            darkAnim.start();
        }
        // Drain the bar smoothly to the deadline; restarted each tick so it never drifts.
        if (drain != null) drain.cancel();
        drain = ObjectAnimator.ofInt(popup.bar, "progress", (int) (left * 1000 / warning), 0);
        drain.setDuration(left);
        drain.setInterpolator(new LinearInterpolator());
        drain.start();
    }

    /** Turns the overlay fully black and fades the card out, for the moment the TV goes off. */
    private void blackOut() {
        if (overlay == null) build(Config.warning(this));
        if (drain != null) drain.cancel();
        if (darkAnim != null) darkAnim.cancel();
        darkAnim = null;
        scrim.setAlpha(255);
        popup.card.animate().cancel();
        popup.card.animate().alpha(0f).setDuration(150).start();
    }

    /** Removes the countdown, fading it out over fadeMs (0: at once). */
    private void hide(long fadeMs) {
        if (overlay == null) return;
        if (drain != null) drain.cancel();
        drain = null;
        if (darkAnim != null) darkAnim.cancel();
        darkAnim = null;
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
     * The card (see Popup) where the settings put it, clear of subtitles by default, in a
     * full-screen window whose background stays clear until the final fade.
     */
    private void build(long warning) {
        urgent = false;
        darkening = false;
        shownSecond = -1;
        popup = new Popup(this, Config.SCALES[Config.size(this)], Config.opacity(this), Config.clock(warning));

        FrameLayout screen = new FrameLayout(this);
        scrim = new ColorDrawable(Color.BLACK);
        scrim.setAlpha(0);
        screen.setBackground(scrim);
        int position = Config.position(this);
        screen.addView(popup.card, Popup.place(this, position, 1f));

        overlay = screen;
        wm.addView(overlay, overlayParams());

        // Fades in while sliding from the screen edge it is anchored to; the animator scale
        // setting (Remove animations) turns this off by itself.
        View card = popup.card;
        card.setAlpha(0f);
        if (position == 2) card.setTranslationY(-dp(24));
        else card.setTranslationX(position == 1 || position == 4 ? -dp(32) : dp(32));
        card.animate().alpha(1f).translationX(0f).translationY(0f).setDuration(420)
                .setInterpolator(new DecelerateInterpolator(2.5f)).start();
    }

    /** A full-screen window over everything that takes no keys or touches. */
    private static WindowManager.LayoutParams overlayParams() {
        return new WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT);
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
