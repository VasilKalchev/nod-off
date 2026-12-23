package io.github.vasilkalchev.nodoff;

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
import android.widget.ScrollView;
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
     * adb shell am start --activity-single-top -n io.github.vasilkalchev.nodoff/.MainActivity --es setup_preview fresh|tcl
     * (fresh: nothing done yet; tcl: only TCL's Safety Guard step left).
     */
    private static final String PREVIEW = "setup_preview";
    private String preview;
    private Row offRow, warnRow, backRow, soundRow, fadeRow, finalRow, tickRow, themeRow, posRow, sizeRow, opacityRow;
    /** Stand-in picture behind the popup preview, so its transparency and the dimming show. */
    private Scene scene;
    private LinearLayout info;
    private ScrollView scroll;
    private boolean previewing, paused = true;
    private View popupHeading, endingHeading;
    /** Settings most people never need, behind the "More settings" button. */
    private LinearLayout more;
    private TextView moreToggle;
    private long resumedAt;
    private String setupState = "";
    private boolean restartTried;
    /** Where focus starts: the first row, or the theme row after a theme change rebuilt the screen. */
    private View startFocus;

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
            view.setPadding(dp(24), dp(6), dp(16), dp(6));
            view.setFocusable(true);
            view.setBackground(states(Color.WHITE, Ui.CARD));

            LinearLayout texts = new LinearLayout(MainActivity.this);
            texts.setOrientation(LinearLayout.VERTICAL);
            title = text(name, 17, Color.WHITE, true);
            sub = text("", 13, Ui.DIM, false);
            texts.addView(title);
            texts.addView(sub);
            view.addView(texts, new LinearLayout.LayoutParams(0, -2, 1f));

            prev = text("◀", 15, Color.WHITE, false);
            value = text("", 19, Color.WHITE, true);
            value.setGravity(Gravity.CENTER);
            next = text("▶", 15, Color.WHITE, false);
            view.addView(prev);
            view.addView(value, new LinearLayout.LayoutParams(dp(120), -2));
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
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(540), -2);
            lp.setMargins(0, dp(3), 0, dp(3));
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
        Ui.use(this);
        preview = getIntent().getStringExtra(PREVIEW);

        // The two columns, centred vertically as one block.
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Ui.BG);
        scene = new Scene(this);
        scene.setVisibility(View.GONE);
        root.addView(scene, new FrameLayout.LayoutParams(-1, -1));
        root.getViewTreeObserver().addOnGlobalFocusChangeListener((was, now) -> updatePreview());
        LinearLayout cols = new LinearLayout(this);
        cols.setGravity(Gravity.CENTER_VERTICAL);
        cols.setPadding(dp(56), dp(24), dp(48), dp(24));
        root.addView(cols, new FrameLayout.LayoutParams(-1, -2, Gravity.CENTER_VERTICAL));

        // Left: title, then live state (or the setup checklist).
        info = new LinearLayout(this);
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
        fadeRow = new Row("Screen dims", new long[]{0, 1}, () -> Config.dims(this) ? 1 : 0,
                v -> Config.setDims(this, v == 1));
        fadeRow.labels = new String[]{"Off", "On"};
        finalRow = new Row("Final seconds", Config.FINALS,
                () -> Config.finalMs(this), v -> Config.setFinal(this, v));
        finalRow.labels = lastLabels(Config.FINALS);
        tickRow = new Row("Ticking", new long[]{0, 1}, () -> Config.ticking(this) ? 1 : 0,
                v -> Config.setTicking(this, v == 1));
        tickRow.labels = new String[]{"Off", "On"};
        themeRow = new Row("Theme", indices(Config.THEMES.length),
                () -> Config.theme(this), v -> {
                    Config.setTheme(this, (int) v);
                    recreate(); // every colour is set while building, so build again
                });
        themeRow.labels = Config.THEMES;
        posRow = new Row("Position", indices(Config.POSITIONS.length),
                () -> Config.position(this), v -> Config.setPosition(this, (int) v));
        posRow.labels = Config.POSITIONS;
        sizeRow = new Row("Size", indices(Config.SIZES.length),
                () -> Config.size(this), v -> Config.setSize(this, (int) v));
        sizeRow.labels = Config.SIZES;
        opacityRow = new Row("Background", Config.OPACITIES,
                () -> Config.opacity(this), v -> Config.setOpacity(this, (int) v));
        opacityRow.labels = new String[Config.OPACITIES.length];
        for (int i = 0; i < opacityRow.labels.length; i++) opacityRow.labels[i] = Config.OPACITIES[i] + "%";

        // What everyone needs first, then the test, then the rest folded away.
        for (Row r : new Row[]{offRow, warnRow, soundRow}) settings.addView(r.view);
        LinearLayout test = button("Test countdown", "15 seconds, as it looks for real. The TV stays on at the end");
        settings.addView(test);
        // A quiet disclosure line, not a card: it unfolds settings, it is not an action.
        moreToggle = text("", 16, Ui.DIM, true);
        moreToggle.setFocusable(true);
        moreToggle.setClickable(true);
        moreToggle.setPadding(dp(24), dp(8), dp(24), dp(8));
        moreToggle.setBackground(states(Color.WHITE, Color.TRANSPARENT));
        moreToggle.setTextColor(focusColors(Ui.BG, Ui.DIM));
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(-2, -2);
        mlp.topMargin = dp(10);
        settings.addView(moreToggle, mlp);
        moreToggle.setOnClickListener(v -> showMore(more.getVisibility() != View.VISIBLE));

        more = new LinearLayout(this);
        more.setOrientation(LinearLayout.VERTICAL);
        more.setVisibility(View.GONE);
        popupHeading = section(more, "Appearance");
        for (Row r : new Row[]{themeRow, posRow, sizeRow, opacityRow}) more.addView(r.view);
        endingHeading = section(more, "Ending");
        for (Row r : new Row[]{finalRow, tickRow, fadeRow}) more.addView(r.view);
        section(more, "Safety net");
        more.addView(backRow.view);
        settings.addView(more);
        boolean rebuilt = state != null && state.getBoolean(THEMED);
        showMore(rebuilt);
        startFocus = rebuilt ? themeRow.view : offRow.view;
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

        scroll = new ScrollView(this);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setVerticalFadingEdgeEnabled(true); // a hint that more rows are above or below
        scroll.setFadingEdgeLength(dp(40));
        scroll.setClipToPadding(false);
        scroll.addView(settings);
        cols.addView(scroll, new LinearLayout.LayoutParams(-2, -2));
        setContentView(root);
    }

    @Override
    protected void onResume() {
        super.onResume();
        resumedAt = SystemClock.elapsedRealtime();
        restartTried = false;
        paused = false;
        refresh();
        startFocus.requestFocus();
        handler.post(liveUpdate);
    }

    private static final String THEMED = "themed";

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putBoolean(THEMED, getCurrentFocus() == themeRow.view);
    }

    @Override
    protected void onPause() {
        IdleService s = IdleService.instance;
        if (s != null) s.hidePreview();
        paused = true;
        updatePreview(); // hides the preview and brings the other rows back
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
        offRow.refresh(off > 0 ? "Without a remote button press" : "Only the TV's own auto-off applies, if it has one");
        warnRow.refresh(off > 0 ? "Appears after " + Config.duration(Math.max(0, off - warn)) + " idle"
                : "Shown before the TV turns off");
        long last = Config.finalMs(this);
        boolean tick = Config.ticking(this), dims = Config.dims(this);
        soundRow.refresh(Config.sound(this) == 0 ? "No sound, only the countdown on screen"
                : "Plays when the countdown appears and at " + Config.duration(last) + " left");
        fadeRow.refresh(dims ? "Fades to black over the last " + Config.duration(last)
                : "The picture stays until the TV turns off");
        finalRow.refresh("Second sound, orange countdown"
                + (tick && dims ? ", ticking, dimming" : tick ? " and ticking" : dims ? " and dimming" : ""));
        tickRow.refresh(tick ? "A soft tick every second in the last " + Config.duration(last)
                : "Silent seconds");
        themeRow.refresh("Colours of this screen and the countdown");
        posRow.refresh("Where the countdown appears");
        sizeRow.refresh("Small is the least in the way");
        opacityRow.refresh("Lower lets more of the picture show through");
        if (previewing) updatePreview(); // shows the change
        backRow.refresh(off <= 0 ? "Only used when auto-off is on"
                : back > 0 ? "TV still turns off after " + Config.duration(off + back) + " idle"
                : "Then only the TV's own auto-off applies, if it has one");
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
        if (preview == null && perms && !enabled) { // the permissions were just granted
            resumedAt = SystemClock.elapsedRealtime();
            Config.enableService(this);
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
            startFocus.requestFocus();
            updatePreview(); // focus may already be there, so no focus change shows it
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

    /** Off / Last 10 s / Whole countdown labels for a timing row. */
    private static String[] lastLabels(long[] values) {
        String[] l = new String[values.length];
        for (int i = 0; i < l.length; i++) {
            l[i] = values[i] <= 0 ? "Off" : "Last " + label(values[i]);
        }
        return l;
    }

    private static long[] indices(int n) {
        long[] a = new long[n];
        for (int i = 0; i < n; i++) a[i] = i;
        return a;
    }

    private View section(LinearLayout parent, String name) {
        TextView t = text(name.toUpperCase(), 13, Ui.DIM, true);
        t.setLetterSpacing(0.08f);
        t.setPadding(dp(24), dp(14), 0, dp(3));
        parent.addView(t);
        return t;
    }

    /** Unfolds or folds the settings most people never need. */
    private void showMore(boolean show) {
        more.setVisibility(show ? View.VISIBLE : View.GONE);
        moreToggle.setText(show ? "Fewer settings  ▴" : "More settings  ▾");
        // Room below the last rows, so a popup row can scroll to the middle of the screen.
        settings.setPadding(0, 0, 0, show ? dp(220) : 0);
        moreToggle.setContentDescription(show ? "Fewer settings" : "More settings: final seconds, ticking, dimming, popup look");
    }

    /** A full-width action: title and a line saying what it does. */
    private LinearLayout button(String title, String sub) {
        LinearLayout b = new LinearLayout(this);
        b.setOrientation(LinearLayout.VERTICAL);
        b.setGravity(Gravity.CENTER);
        b.setFocusable(true);
        b.setClickable(true);
        b.setPadding(dp(24), dp(9), dp(24), dp(9));
        b.setBackground(states(Color.WHITE, Ui.ACTION));
        TextView t = text(title, 18, Color.WHITE, true);
        TextView s = text(sub, 13, Ui.DIM, false);
        for (TextView v : new TextView[]{t, s}) {
            v.setDuplicateParentStateEnabled(true);
            v.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        }
        t.setTextColor(focusColors(Ui.BG, Color.WHITE));
        s.setTextColor(focusColors(Ui.DIM_ON_LIGHT, Ui.DIM));
        b.addView(t);
        b.addView(s);
        b.setContentDescription(title + ". " + sub);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(540), -2);
        lp.setMargins(0, dp(16), 0, dp(2));
        b.setLayoutParams(lp);
        return b;
    }

    /**
     * While a popup or ending row has focus the service shows the real popup, as configured,
     * over a stand-in picture (the ending rows play the final seconds out), and that group of
     * rows moves clear of it.
     */
    private void updatePreview() {
        View f = getCurrentFocus();
        Row[] popupRows = {themeRow, posRow, sizeRow, opacityRow}, endingRows = {finalRow, tickRow, fadeRow};
        boolean popup = false, ending = false;
        for (Row r : popupRows) popup |= r.view == f;
        for (Row r : endingRows) ending |= r.view == f;
        IdleService s = IdleService.instance;
        boolean show = (popup || ending) && s != null && setup.getVisibility() != View.VISIBLE && !paused;
        View heading = ending ? endingHeading : popupHeading;
        View last = ending ? fadeRow.view : opacityRow.view;
        if (show) {
            s.showPreview(ending, scene);
            // The rows go to the half of the screen the popup is not on; posted, as right after
            // a theme change rebuilt the screen nothing is laid out yet.
            scroll.post(() -> {
                int top = more.getTop() + heading.getTop(), bottom = more.getTop() + last.getBottom();
                boolean low = Config.position(this) >= 3;
                float centre = scroll.getHeight() * (low ? 0.38f : 0.62f);
                scroll.smoothScrollTo(0, Math.max(0, Math.round((top + bottom) / 2f - centre)));
            });
        } else {
            if (s != null && previewing) s.hidePreview();
            scene.setDim(0);
        }
        previewing = show;
        scene.setVisibility(show ? View.VISIBLE : View.GONE);
        info.setVisibility(show ? View.INVISIBLE : View.VISIBLE);
        // Only the focused group stays, so the popup is seen over the picture, not over
        // settings. Transparent rather than invisible: invisible views cannot take focus, and
        // moving focus onto a neighbouring row is how the preview ends.
        float others = show ? 0f : 1f;
        for (int i = 0; i < settings.getChildCount(); i++) {
            View v = settings.getChildAt(i);
            if (v != more) v.setAlpha(others);
        }
        Row[] group = ending ? endingRows : popupRows;
        for (int i = 0; i < more.getChildCount(); i++) {
            View v = more.getChildAt(i);
            boolean kept = v == heading;
            for (Row r : group) kept |= v == r.view;
            v.setAlpha(kept ? 1f : others);
        }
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
