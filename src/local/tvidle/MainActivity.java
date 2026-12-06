package local.tvidle;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.format.DateFormat;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.function.LongConsumer;
import java.util.function.LongPredicate;
import java.util.function.LongSupplier;

/**
 * Settings screen: the three timers (see Config) as left/right value rows, live idle time,
 * the clock time the TV turns off, and a test countdown. While setup is incomplete (missing
 * permissions, or the countdown service is not running) it shows a setup checklist instead.
 * Needs WRITE_SECURE_SETTINGS, DUMP and PACKAGE_USAGE_STATS, granted once over adb.
 */
public class MainActivity extends Activity {
    private static final long MIN = Config.MIN;
    private static final String[] PERMS = {"WRITE_SECURE_SETTINGS", "DUMP", "PACKAGE_USAGE_STATS"};
    /** How long the service may take to start after the app enables it, before setup shows. */
    private static final long START_GRACE = 3000;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private TextView idle, offAtLabel, offAt;
    private LinearLayout live, settings, setup;
    /**
     * Shows the setup checklist as if setup were incomplete, without changing anything:
     * adb shell am start --activity-single-top -n local.tvidle/.MainActivity --es setup_preview fresh|tcl
     * (fresh: nothing done yet; tcl: only TCL's Safety Guard step left).
     */
    private static final String PREVIEW = "setup_preview";
    private String preview;
    private Row offRow, warnRow, backRow, soundRow;
    private long resumedAt;
    private String setupState = "";
    private boolean restartTried;

    /** A focusable "title / subtitle    ◀ value ▶" row; left/right steps through values. */
    private class Row {
        final String name;
        final long[] values;
        String[] labels; // null: format values as durations
        LongPredicate allowed = v -> true;
        final LongSupplier get;
        final LongConsumer set;
        final LinearLayout view;
        final TextView title, sub, value, prev, next;

        Row(String name, long[] values, LongSupplier get, LongConsumer set) {
            this.name = name;
            this.values = values;
            this.get = get;
            this.set = set;
            view = new LinearLayout(MainActivity.this);
            view.setGravity(Gravity.CENTER_VERTICAL);
            view.setPadding(dp(28), dp(10), dp(20), dp(10));
            view.setFocusable(true);
            view.setBackground(states(Color.WHITE, Ui.CARD));

            LinearLayout texts = new LinearLayout(MainActivity.this);
            texts.setOrientation(LinearLayout.VERTICAL);
            title = text(name, 20, Color.WHITE, true);
            sub = text("", 14, Ui.DIM, false);
            texts.addView(title);
            texts.addView(sub);
            view.addView(texts, new LinearLayout.LayoutParams(0, -2, 1f));

            prev = text("◀", 18, Color.WHITE, false);
            value = text("", 22, Color.WHITE, true);
            value.setGravity(Gravity.CENTER);
            next = text("▶", 18, Color.WHITE, false);
            view.addView(prev);
            view.addView(value, new LinearLayout.LayoutParams(dp(150), -2));
            view.addView(next);
            // TalkBack reads the row's description instead of the glyphs.
            for (View v : new View[]{texts, title, sub, prev, value, next}) {
                v.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            }

            view.setOnKeyListener((v, code, e) -> {
                if (e.getAction() != KeyEvent.ACTION_DOWN) return false;
                if (code == KeyEvent.KEYCODE_DPAD_LEFT) { step(-1); return true; }
                if (code == KeyEvent.KEYCODE_DPAD_RIGHT) { step(1); return true; }
                return false;
            });
            view.setOnFocusChangeListener((v, focused) -> colors());
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(600), -2);
            lp.setMargins(0, dp(6), 0, dp(6));
            view.setLayoutParams(lp);
        }

        /** Index of the stored value, or the nearest one if it is not in the list. */
        int index() {
            long cur = get.getAsLong();
            int best = 0;
            for (int i = 0; i < values.length; i++) {
                if (Math.abs(values[i] - cur) < Math.abs(values[best] - cur)) best = i;
            }
            return best;
        }

        /** The next allowed index in direction d, or -1. */
        int nextIndex(int d) {
            for (int i = index() + d; i >= 0 && i < values.length; i += d) {
                if (allowed.test(values[i])) return i;
            }
            return -1;
        }

        void step(int d) {
            int i = nextIndex(d);
            if (i < 0) return;
            long v = values[i];
            if (v != get.getAsLong()) change(() -> set.accept(v));
        }

        void refresh(String subtitle) {
            int i = index();
            String shown = labels != null ? labels[i] : label(values[i]);
            value.setText(shown);
            sub.setText(subtitle);
            view.setContentDescription(name + ", " + shown + ". " + subtitle
                    + ". Press left or right to change.");
            colors();
        }

        void colors() {
            boolean f = view.isFocused();
            int fg = f ? Ui.BG : Color.WHITE;
            title.setTextColor(fg);
            value.setTextColor(fg);
            prev.setTextColor(fg);
            next.setTextColor(fg);
            sub.setTextColor(f ? Ui.DIM_ON_LIGHT : Ui.DIM);
            // Arrows only on the focused row, and only where a step is possible.
            prev.setVisibility(f && nextIndex(-1) >= 0 ? View.VISIBLE : View.INVISIBLE);
            next.setVisibility(f && nextIndex(1) >= 0 ? View.VISIBLE : View.INVISIBLE);
        }
    }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        preview = getIntent().getStringExtra(PREVIEW);

        // The two columns, centred vertically as one block.
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Ui.BG);
        LinearLayout cols = new LinearLayout(this);
        cols.setPadding(dp(56), dp(32), dp(56), dp(32));
        root.addView(cols, new FrameLayout.LayoutParams(-1, -2, Gravity.CENTER_VERTICAL));

        // Left: title, then live state (or the setup checklist).
        LinearLayout info = new LinearLayout(this);
        info.setOrientation(LinearLayout.VERTICAL);
        info.addView(text(getString(R.string.app_name), 34, Color.WHITE, true));

        live = new LinearLayout(this);
        live.setOrientation(LinearLayout.VERTICAL);
        idle = text("", 22, Ui.DIM, false);
        idle.setPadding(0, dp(28), 0, dp(20));
        live.addView(idle);
        offAtLabel = text("TV turns off at", 20, Ui.DIM, false);
        live.addView(offAtLabel);
        offAt = text("", 48, Ui.ACCENT, true);
        live.addView(offAt);
        TextView about = text("Idle means no remote button pressed, also while a video plays. "
                + "Any button cancels the countdown.", 15, Ui.DIM, false);
        about.setPadding(0, dp(28), dp(24), 0);
        live.addView(about);
        info.addView(live);

        setup = new LinearLayout(this);
        setup.setOrientation(LinearLayout.VERTICAL);
        setup.setVisibility(View.GONE);
        info.addView(setup);
        cols.addView(info, new LinearLayout.LayoutParams(0, -2, 1f));

        // Right: the timers and the test button.
        settings = new LinearLayout(this);
        settings.setOrientation(LinearLayout.VERTICAL);

        List<Long> off = new ArrayList<>();
        off.add(-1L);
        for (long m = 5; m <= 120; m += 5) off.add(m * MIN);
        for (long m = 135; m <= 480; m += 15) off.add(m * MIN);
        offRow = new Row("Turn off after", toArray(off),
                () -> Config.offAfter(this), v -> Config.setOffAfter(this, v));
        warnRow = new Row("Countdown", Config.WARNINGS,
                () -> Config.warning(this), v -> Config.setWarning(this, v));
        warnRow.allowed = v -> {
            long o = Config.offAfter(this);
            return o <= 0 || v < o;
        };
        long[] backs = {-1, MIN, 2 * MIN, 5 * MIN, 10 * MIN, 15 * MIN, 30 * MIN};
        backRow = new Row("Fallback if this app stops", backs,
                () -> Config.backstop(this), v -> Config.setBackstop(this, v));
        backRow.labels = new String[backs.length];
        for (int i = 0; i < backs.length; i++) {
            backRow.labels[i] = backs[i] > 0 ? "+" + label(backs[i]) : "Off";
        }
        long[] sets = new long[Config.SOUND_LABELS.length];
        for (int i = 0; i < sets.length; i++) sets[i] = i;
        soundRow = new Row("Sound", sets, () -> Config.sound(this), v -> {
            Config.setSound(this, (int) v);
            IdleService s = IdleService.instance;
            if (s != null) s.preview((int) v);
        });
        soundRow.labels = Config.SOUND_LABELS;
        for (Row r : new Row[]{offRow, warnRow, soundRow, backRow}) settings.addView(r.view);

        LinearLayout test = new LinearLayout(this);
        test.setOrientation(LinearLayout.VERTICAL);
        test.setGravity(Gravity.CENTER);
        test.setFocusable(true);
        test.setClickable(true);
        test.setPadding(dp(28), dp(12), dp(28), dp(12));
        test.setBackground(states(Color.WHITE, Ui.ACTION));
        TextView testTitle = text("Test countdown", 20, Color.WHITE, true);
        TextView testSub = text("15 seconds, as it looks for real. The TV stays on at the end",
                14, Ui.DIM, false);
        testTitle.setDuplicateParentStateEnabled(true);
        testSub.setDuplicateParentStateEnabled(true);
        testTitle.setTextColor(focusColors(Ui.BG, Color.WHITE));
        testSub.setTextColor(focusColors(Ui.DIM_ON_LIGHT, Ui.DIM));
        test.addView(testTitle);
        test.addView(testSub);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(600), -2);
        lp.setMargins(0, dp(22), 0, 0);
        settings.addView(test, lp);
        test.setOnClickListener(v -> {
            IdleService s = IdleService.instance;
            if (s != null) {
                s.startTest();
            } else {
                Toast.makeText(this, "The countdown service is not running. Setup steps are on screen.",
                        Toast.LENGTH_LONG).show();
                resumedAt = 0; // skip the start grace, show the checklist now
                refreshSetup();
            }
        });

        cols.addView(settings, new LinearLayout.LayoutParams(-2, -2));
        setContentView(root);
    }

    @Override
    protected void onResume() {
        super.onResume();
        resumedAt = SystemClock.elapsedRealtime();
        restartTried = false;
        refresh();
        offRow.view.requestFocus();
        handler.post(liveUpdate);
    }

    @Override
    protected void onPause() {
        handler.removeCallbacks(liveUpdate);
        super.onPause();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        preview = intent.getStringExtra(PREVIEW);
        setupState = null;
    }

    @Override
    protected void onStop() {
        preview = null; // the preview lasts until the app is left
        setupState = null;
        super.onStop();
    }

    private final Runnable liveUpdate = new Runnable() {
        @Override
        public void run() {
            refreshSetup();
            IdleService s = IdleService.instance;
            if (s == null) { // starting up; the setup checklist takes over if it does not
                idle.setText("Starting the countdown service…");
                offAtLabel.setText("");
                offAt.setText("");
            } else {
                idle.setText("Idle for " + Config.approx(s.idleMs()));
                long left = s.leftMs();
                offAtLabel.setText(left >= 0 ? "TV turns off at" : "Auto-off");
                offAt.setText(left >= 0
                        ? DateFormat.getTimeFormat(MainActivity.this)
                                .format(new Date(System.currentTimeMillis() + left))
                        : "Off");
            }
            handler.postDelayed(this, 1000);
        }
    };

    private void change(Runnable r) {
        try {
            r.run();
        } catch (SecurityException e) {
            Toast.makeText(this, "Permission missing, see the setup steps on screen",
                    Toast.LENGTH_LONG).show();
        }
        refresh();
        handler.removeCallbacks(liveUpdate);
        handler.post(liveUpdate);
    }

    private void refresh() {
        long off = Config.offAfter(this), warn = Config.warning(this), back = Config.backstop(this);
        offRow.refresh(off > 0 ? "Without a remote button press" : "Only TCL's own 4 hour limit applies");
        warnRow.refresh(off > 0 ? "Appears after " + Config.duration(Math.max(0, off - warn)) + " idle"
                : "Shown before the TV turns off");
        soundRow.refresh(Config.sound(this) == 0 ? "No sound, only the countdown on screen"
                : "Plays when the countdown appears and at 10 s left");
        backRow.refresh(off <= 0 ? "Only used when auto-off is on"
                : back > 0 ? "TV still turns off after " + Config.duration(off + back) + " idle"
                : "Then only TCL's own 4 hour limit applies");
        if (missingPerms().isEmpty()) Config.enableService(this);
        refreshSetup();
    }

    private List<String> missingPerms() {
        List<String> missing = new ArrayList<>();
        for (String perm : PERMS) {
            if (checkSelfPermission("android.permission." + perm) != PackageManager.PERMISSION_GRANTED) {
                missing.add(perm);
            }
        }
        return missing;
    }

    /** Shows the setup checklist instead of the live state and settings while anything is missing. */
    private void refreshSetup() {
        List<String> missing = missingPerms();
        boolean grace = SystemClock.elapsedRealtime() - resumedAt < START_GRACE;
        boolean enabled = Config.serviceEnabled(this) || (restartTried && grace);
        boolean alive = IdleService.instance != null;
        boolean running = alive || grace;
        if (preview != null) { // a look at the checklist, the real setup is left alone
            boolean fresh = preview.equals("fresh");
            missing = fresh ? Arrays.asList(PERMS) : new ArrayList<>();
            enabled = !fresh;
            alive = running = false;
        }
        boolean perms = missing.isEmpty();
        if (preview == null && !running && perms && enabled && !restartTried) {
            // Enabled but dead: Android will not rebind it by itself. Toggle it once.
            restartTried = true;
            resumedAt = SystemClock.elapsedRealtime();
            Config.disableService(this);
            handler.postDelayed(() -> Config.enableService(this), 1000);
            return;
        }
        String state = missing + " " + enabled + " " + running + " " + preview;
        if (state.equals(setupState)) return;
        setupState = state;

        boolean ok = perms && enabled && running;
        live.setVisibility(ok ? View.VISIBLE : View.GONE);
        settings.setVisibility(ok ? View.VISIBLE : View.GONE);
        setup.setVisibility(ok ? View.GONE : View.VISIBLE);
        setup.removeAllViews();
        if (ok) {
            offRow.view.requestFocus();
            return;
        }

        TextView head = text("Finish setup", 22, Ui.WARN, true);
        head.setPadding(0, dp(28), 0, dp(4));
        setup.addView(head);
        setup.addView(text("This screen updates by itself as each step is done.", 15, Ui.DIM, false));

        StringBuilder cmds = new StringBuilder();
        for (String perm : missing) {
            if (cmds.length() > 0) cmds.append('\n');
            cmds.append("adb shell pm grant ").append(getPackageName())
                    .append(" android.permission.").append(perm);
        }
        step(perms, "Grant permissions, from a computer", perms ? null : cmds.toString(), true);
        step(enabled, "Countdown service turned on",
                enabled ? null : "Turns on by itself once the permissions are granted.", false);
        step(alive, "Countdown service running",
                alive ? null : !(perms && enabled) ? "Starts after the steps above."
                        : "TCL stops it unless allowed: Safety Guard › Permission Shield, set "
                        + getString(R.string.app_name) + " to Opened under Auto Launch Permission and under "
                        + "Relevance Start Permission. Then open this app again.", false);
    }

    /** One checklist line: a Done / To do tag, the step, and for a to-do step what to do. */
    private void step(boolean done, String label, String detail, boolean mono) {
        LinearLayout line = new LinearLayout(this);
        line.setPadding(0, dp(18), 0, 0);
        TextView tag = text(done ? "Done" : "To do", 16, done ? Ui.ACCENT : Ui.WARN, true);
        tag.setCompoundDrawablesRelativeWithIntrinsicBounds(done ? R.drawable.step_done : R.drawable.step_todo, 0, 0, 0);
        tag.setCompoundDrawablePadding(dp(8));
        tag.setGravity(Gravity.CENTER_VERTICAL);
        line.addView(tag, new LinearLayout.LayoutParams(dp(104), -2));
        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.addView(text(label, 18, done ? Ui.DIM : Color.WHITE, !done));
        if (detail != null) {
            TextView d = text(detail, 15, Ui.DIM, false);
            if (mono) d.setTypeface(Typeface.MONOSPACE);
            d.setPadding(0, dp(4), 0, 0);
            texts.addView(d);
        }
        line.addView(texts, new LinearLayout.LayoutParams(0, -2, 1f));
        setup.addView(line);
    }

    private static String label(long ms) {
        if (ms <= 0) return "Off";
        long m = ms / MIN;
        if (ms < MIN) return ms / 1000 + " s";
        if (m < 60) return m + " min";
        return m % 60 == 0 ? m / 60 + " h" : String.format("%d h %02d", m / 60, m % 60);
    }

    private static long[] toArray(List<Long> list) {
        long[] a = new long[list.size()];
        for (int i = 0; i < a.length; i++) a[i] = list.get(i);
        return a;
    }

    private TextView text(String s, int sp, int color, boolean bold) {
        return Ui.text(this, s, sp, color, bold);
    }

    private static ColorStateList focusColors(int focused, int normal) {
        return new ColorStateList(new int[][]{{android.R.attr.state_focused}, {}},
                new int[]{focused, normal});
    }

    private StateListDrawable states(int focused, int normal) {
        StateListDrawable bg = new StateListDrawable();
        bg.addState(new int[]{android.R.attr.state_focused}, rounded(focused));
        bg.addState(new int[]{}, rounded(normal));
        return bg;
    }

    private GradientDrawable rounded(int color) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(14));
        return d;
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
