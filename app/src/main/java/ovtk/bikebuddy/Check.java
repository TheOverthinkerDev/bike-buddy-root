package ovtk.bikebuddy;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.View;

/** Material 3 checkbox mark: an 18dp box in a 24dp view. Display only; the list row is the target. */
final class Check extends View {
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path tick = new Path();
    private final float d;
    private final int fill, mark, line;
    private boolean on;

    Check(Context c) {
        super(c);
        d = c.getResources().getDisplayMetrics().density;
        fill = Dyn.col(c, R.color.primary);
        mark = Dyn.col(c, R.color.on_primary);
        line = Dyn.col(c, R.color.on_surface_variant);
        tick.moveTo(7.2f * d, 12.4f * d);
        tick.lineTo(10.6f * d, 15.8f * d);
        tick.lineTo(17f * d, 8.6f * d);
        p.setStrokeCap(Paint.Cap.SQUARE);
    }

    void setChecked(boolean b) {
        if (b == on) return;
        on = b;
        invalidate();
    }

    @Override
    protected void onMeasure(int w, int h) {
        setMeasuredDimension(Math.round(24 * d), Math.round(24 * d));
    }

    @Override
    protected void onDraw(Canvas cv) {
        p.setStrokeWidth(2 * d);
        if (on) {
            p.setStyle(Paint.Style.FILL);
            p.setColor(fill);
            cv.drawRoundRect(3 * d, 3 * d, 21 * d, 21 * d, 2 * d, 2 * d, p);
            p.setStyle(Paint.Style.STROKE);
            p.setColor(mark);
            cv.drawPath(tick, p);
        } else {
            p.setStyle(Paint.Style.STROKE);
            p.setColor(line);
            cv.drawRoundRect(4 * d, 4 * d, 20 * d, 20 * d, 2 * d, 2 * d, p);
        }
    }
}
