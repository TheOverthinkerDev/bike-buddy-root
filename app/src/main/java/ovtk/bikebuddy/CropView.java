package ovtk.bikebuddy;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;

/**
 * A square window onto a picture. Drag to move the picture, pinch to zoom; what shows inside
 * the square is what {@link #crop} returns. The picture always covers the whole square.
 */
final class CropView extends View {
    private static final float MAX_ZOOM = 12f;

    private final Paint img = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Matrix m = new Matrix();
    private final RectF box = new RectF();
    private final float[] mv = new float[9];
    private final ScaleGestureDetector pinch;
    private final int frame, mark;
    private Bitmap bmp;
    private float cover = 1, lastX, lastY;
    private int pointer = -1;

    CropView(Context c) {
        super(c);
        frame = Dyn.col(c, R.color.outline);
        mark = Dyn.col(c, R.color.primary);
        line.setStyle(Paint.Style.STROKE);
        line.setStrokeCap(Paint.Cap.SQUARE);
        pinch = new ScaleGestureDetector(c, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override
            public boolean onScale(ScaleGestureDetector d) {
                if (bmp == null) return false;
                m.getValues(mv);
                float now = mv[Matrix.MSCALE_X];
                float f = Math.max(cover / now, Math.min(d.getScaleFactor(), cover * MAX_ZOOM / now));
                m.postScale(f, f, d.getFocusX(), d.getFocusY());
                settle();
                return true;
            }
        });
    }

    void setBitmap(Bitmap b) {
        bmp = b;
        reset();
    }

    boolean hasBitmap() {
        return bmp != null;
    }

    @Override
    protected void onMeasure(int wSpec, int hSpec) {
        int side = MeasureSpec.getSize(wSpec);
        setMeasuredDimension(side, side);
    }

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        reset();
    }

    /** Fills the square with the middle of the picture. */
    private void reset() {
        if (bmp == null || getWidth() == 0) return;
        float side = getWidth();
        cover = Math.max(side / bmp.getWidth(), side / bmp.getHeight());
        m.reset();
        m.postScale(cover, cover);
        m.postTranslate((side - bmp.getWidth() * cover) / 2, (side - bmp.getHeight() * cover) / 2);
        invalidate();
    }

    /** Pulls the picture back so that no edge of it is inside the square. */
    private void settle() {
        box.set(0, 0, bmp.getWidth(), bmp.getHeight());
        m.mapRect(box);
        float dx = box.left > 0 ? -box.left : box.right < getWidth() ? getWidth() - box.right : 0;
        float dy = box.top > 0 ? -box.top : box.bottom < getHeight() ? getHeight() - box.bottom : 0;
        m.postTranslate(dx, dy);
        invalidate();
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (bmp == null) return false;
        // The screen scrolls; while a finger is on the picture, the gesture belongs to the picture.
        getParent().requestDisallowInterceptTouchEvent(true);
        pinch.onTouchEvent(e);
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                pointer = e.getPointerId(0);
                lastX = e.getX();
                lastY = e.getY();
                break;
            case MotionEvent.ACTION_MOVE: {
                int i = e.findPointerIndex(pointer);
                if (i < 0) break;
                if (!pinch.isInProgress() && e.getPointerCount() == 1) {
                    m.postTranslate(e.getX(i) - lastX, e.getY(i) - lastY);
                    settle();
                }
                lastX = e.getX(i);
                lastY = e.getY(i);
                break;
            }
            case MotionEvent.ACTION_POINTER_UP: {
                // Carry on with a finger that is still down.
                int up = e.getActionIndex();
                if (e.getPointerId(up) == pointer) {
                    int keep = up == 0 ? 1 : 0;
                    pointer = e.getPointerId(keep);
                    lastX = e.getX(keep);
                    lastY = e.getY(keep);
                }
                break;
            }
            default:
                break;
        }
        return true;
    }

    @Override
    protected void onDraw(Canvas cv) {
        float w = getWidth(), h = getHeight();
        if (bmp != null) cv.drawBitmap(bmp, m, img);
        // Frame, with heavier corners: the QR code's own three corner squares line up with them.
        float thin = Ui.dp(getContext(), 1), thick = Ui.dp(getContext(), 3);
        float len = Ui.dp(getContext(), 28), in = thick / 2;
        line.setColor(frame);
        line.setStrokeWidth(thin);
        cv.drawRect(thin / 2, thin / 2, w - thin / 2, h - thin / 2, line);
        line.setColor(mark);
        line.setStrokeWidth(thick);
        for (int i = 0; i < 4; i++) {
            float x = i % 2 == 0 ? in : w - in, y = i < 2 ? in : h - in;
            float sx = i % 2 == 0 ? 1 : -1, sy = i < 2 ? 1 : -1;
            cv.drawLine(x, y, x + sx * len, y, line);
            cv.drawLine(x, y, x, y + sy * len, line);
        }
    }

    /** The part of the picture inside the square, at most {@code maxSide} pixels a side. */
    Bitmap crop(int maxSide) {
        if (bmp == null || getWidth() == 0) return null;
        m.getValues(mv);
        // One view pixel is 1/scale picture pixels: do not invent detail the picture lacks.
        int side = Math.round(getWidth() / mv[Matrix.MSCALE_X]);
        side = Math.max(64, Math.min(maxSide, side));
        Bitmap out = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888);
        Canvas cv = new Canvas(out);
        cv.drawColor(Color.WHITE); // under a see-through picture, so the code still reads
        Matrix d = new Matrix(m);
        d.postScale(side / (float) getWidth(), side / (float) getHeight());
        cv.drawBitmap(bmp, d, img);
        return out;
    }
}
