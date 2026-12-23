package io.github.vasilkalchev.nodoff;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.widget.TextView;

/**
 * Colours and small view helpers shared by the settings screen and the countdown overlay. The
 * colours come from the theme in the settings: call use() before building views.
 */
final class Ui {
    /** Per Config.THEMES: background, row, button, dim text, dim text on white, accent, warning. */
    private static final int[][] THEMES = {
            {0x10141e, 0x242b3c, 0x2c3446, 0xaab4c8, 0x465064, 0x8cbeff, 0xffaa78}, // Night
            {0x121214, 0x2a2a2e, 0x333338, 0xb4b4bc, 0x50505a, 0x82dcc8, 0xffaa78}, // Graphite
            {0x0e1814, 0x1e3028, 0x263a30, 0xa5c3b4, 0x3c5a4b, 0x82dca0, 0xffaa78}, // Forest
            {0x1a1020, 0x30223a, 0x3a2a46, 0xc3afd2, 0x5a4669, 0xd2a0ff, 0xffaa78}, // Plum
            {0x1e120e, 0x3a2620, 0x463028, 0xd2b9aa, 0x6e5040, 0xffc864, 0xff7864}, // Ember
    };
    static int BG, CARD, ACTION, DIM, DIM_ON_LIGHT, ACCENT, WARN;

    static {
        use(0);
    }

    private Ui() {}

    static void use(Context c) {
        use(Config.theme(c));
    }

    static void use(int theme) {
        int[] t = THEMES[theme];
        BG = 0xff000000 | t[0];
        CARD = 0xff000000 | t[1];
        ACTION = 0xff000000 | t[2];
        DIM = 0xff000000 | t[3];
        DIM_ON_LIGHT = 0xff000000 | t[4];
        ACCENT = 0xff000000 | t[5];
        WARN = 0xff000000 | t[6];
    }

    static TextView text(Context c, String s, int sp, int color, boolean bold) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    static int dp(Context c, int v) {
        return Math.round(v * c.getResources().getDisplayMetrics().density);
    }
}
