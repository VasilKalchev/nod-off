package local.tvidle;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.widget.TextView;

/** Colours and small view helpers shared by the settings screen and the countdown overlay. */
final class Ui {
    static final int BG = Color.rgb(16, 20, 30);
    static final int CARD = Color.rgb(36, 43, 60);
    static final int ACTION = Color.rgb(44, 52, 70);
    static final int DIM = Color.rgb(170, 180, 200);
    static final int DIM_ON_LIGHT = Color.rgb(70, 80, 100);
    static final int ACCENT = Color.rgb(140, 190, 255);
    static final int WARN = Color.rgb(255, 170, 120);

    private Ui() {}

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
