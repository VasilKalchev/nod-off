package io.github.vasilkalchev.nodoff;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

/**
 * The countdown card: the time left first, what happens and how to stop it beside it, and the
 * card's bottom edge draining as the time runs out. No outline: on a TV a bright ring means
 * focus. Built at a scale so the settings screen can show a true-to-proportion miniature.
 */
final class Popup {
    final LinearLayout card;
    final TextView countdown, title, hint;
    final ProgressBar bar;
    private final Context c;
    private final float scale;

    /**
     * @param scale  size factor (Config.SCALES, times the miniature ratio for a preview)
     * @param opacity background opacity in percent
     * @param widest the longest time the countdown shows, so the card never resizes
     */
    Popup(Context c, float scale, int opacity, String widest) {
        this.c = c;
        this.scale = scale;
        Ui.use(c);
        countdown = shadowed(text("", 48, Color.WHITE));
        countdown.setTypeface(Typeface.DEFAULT_BOLD);
        countdown.setFontFeatureSettings("tnum");
        countdown.setIncludeFontPadding(false);
        countdown.setGravity(Gravity.END);
        countdown.setMinWidth((int) Math.ceil(countdown.getPaint().measureText(widest.replaceAll("[0-9]", "0"))));

        title = shadowed(text("TV turns off", 20, Color.WHITE));
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        hint = shadowed(text("Press any button to keep watching", 16, Ui.DIM));
        hint.setPadding(0, px(2), 0, 0);
        LinearLayout words = new LinearLayout(c);
        words.setOrientation(LinearLayout.VERTICAL);
        words.addView(title);
        words.addView(hint);

        LinearLayout row = new LinearLayout(c);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(px(24), px(16), px(28), px(18));
        row.addView(countdown);
        LinearLayout.LayoutParams wp = new LinearLayout.LayoutParams(-2, -2);
        wp.setMarginStart(px(20));
        row.addView(words, wp);

        bar = new ProgressBar(c, null, android.R.attr.progressBarStyleHorizontal);
        bar.setMax(1000);
        bar.setProgress(1000);
        bar.setProgressTintList(ColorStateList.valueOf(Ui.ACCENT));
        bar.setProgressBackgroundTintList(ColorStateList.valueOf(Color.argb(60, 255, 255, 255)));

        card = new LinearLayout(c);
        card.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        // See-through: the picture stays visible behind it; the text shadows keep it readable.
        bg.setColor(Color.argb(Math.round(opacity * 2.55f), Color.red(Ui.BG), Color.green(Ui.BG), Color.blue(Ui.BG)));
        bg.setCornerRadius(px(16));
        card.setBackground(bg);
        card.setClipToOutline(true); // rounds the bar's ends into the card's corners
        card.addView(row);
        card.addView(bar, new LinearLayout.LayoutParams(-1, Math.max(1, px(5))));
    }

    /** The last seconds: orange time and bar. */
    void urge() {
        countdown.setTextColor(Ui.WARN);
        bar.setProgressTintList(ColorStateList.valueOf(Ui.WARN));
    }

    /**
     * Layout params placing the card at a Config.POSITIONS index on a screen, with the margins
     * multiplied by ratio (1 on the real screen, smaller in a miniature).
     */
    static FrameLayout.LayoutParams place(Context c, int position, float ratio) {
        int top = Math.round(Ui.dp(c, 40) * ratio), side = Math.round(Ui.dp(c, 48) * ratio);
        int g;
        switch (position) {
            case 1: g = Gravity.TOP | Gravity.START; break;
            case 2: g = Gravity.TOP | Gravity.CENTER_HORIZONTAL; break;
            case 3: g = Gravity.BOTTOM | Gravity.END; break;
            case 4: g = Gravity.BOTTOM | Gravity.START; break;
            default: g = Gravity.TOP | Gravity.END;
        }
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-2, -2, g);
        lp.topMargin = lp.bottomMargin = top;
        if (position != 2) lp.setMarginStart(side);
        if (position != 2) lp.setMarginEnd(side);
        return lp;
    }

    private TextView text(String s, int sp, int color) {
        TextView t = Ui.text(c, s, 0, color, false);
        t.setTextSize(TypedValue.COMPLEX_UNIT_PX, scale * TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_SP, sp, c.getResources().getDisplayMetrics()));
        return t;
    }

    private TextView shadowed(TextView t) {
        t.setShadowLayer(Math.max(0.5f, px(3)), 0, px(1), Color.argb(170, 0, 0, 0));
        return t;
    }

    private int px(int dp) {
        return Math.round(dp * scale * c.getResources().getDisplayMetrics().density);
    }
}
