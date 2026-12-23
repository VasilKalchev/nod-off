package io.github.vasilkalchev.nodoff;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Shader;
import android.view.View;

/**
 * A stand-in for the TV picture behind the popup preview: a bright evening sky with a sun in
 * the upper right and hills below, so the popup's transparency shows in every corner.
 */
final class Scene extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private int dim; // 0 to 255, black drawn over the picture, as the final seconds dim it

    void setDim(int alpha) {
        dim = alpha;
        invalidate();
    }

    Scene(Context c) {
        super(c);
    }

    @Override
    protected void onDraw(Canvas cv) {
        float w = getWidth(), h = getHeight();
        paint.setShader(new LinearGradient(0, 0, 0, h * 0.7f,
                Color.rgb(64, 120, 200), Color.rgb(250, 190, 120), Shader.TileMode.CLAMP));
        cv.drawRect(0, 0, w, h, paint);
        paint.setShader(null);
        paint.setColor(Color.rgb(255, 236, 180));
        cv.drawCircle(w * 0.8f, h * 0.22f, h * 0.13f, paint);
        paint.setColor(Color.argb(200, 255, 255, 255));
        cv.drawOval(w * 0.08f, h * 0.12f, w * 0.34f, h * 0.24f, paint);
        hill(cv, w, h, 0.62f, Color.rgb(70, 110, 90));
        hill(cv, w, h, 0.74f, Color.rgb(40, 70, 60));
        if (dim > 0) cv.drawColor(Color.argb(dim, 0, 0, 0));
    }

    private void hill(Canvas cv, float w, float h, float top, int color) {
        path.reset();
        path.moveTo(0, h);
        path.lineTo(0, h * (top + 0.08f));
        path.cubicTo(w * 0.3f, h * (top - 0.1f), w * 0.6f, h * (top + 0.14f), w, h * top);
        path.lineTo(w, h);
        path.close();
        paint.setColor(color);
        cv.drawPath(path, paint);
    }
}
