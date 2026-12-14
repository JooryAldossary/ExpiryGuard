package com.expiryguard.app;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Matrix;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.util.AttributeSet;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.widget.ImageView;

/** Fit the whole photo initially, then allow native pinch, double-tap and drag. */
public class ZoomPhotoView extends ImageView {
    private final Matrix transform = new Matrix();
    private final ScaleGestureDetector pinch;
    private final GestureDetector gestures;
    private float baseScale = 1f;
    private float zoom = 1f;

    public ZoomPhotoView(Context context, AttributeSet attrs) {
        super(context, attrs);
        setScaleType(ScaleType.MATRIX);
        pinch = new ScaleGestureDetector(context, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override public boolean onScale(ScaleGestureDetector detector) {
                scaleTo(zoom * detector.getScaleFactor(), detector.getFocusX(), detector.getFocusY());
                return true;
            }
        });
        gestures = new GestureDetector(context, new GestureDetector.SimpleOnGestureListener() {
            @Override public boolean onDown(MotionEvent e) { return true; }
            @Override public boolean onDoubleTap(MotionEvent e) {
                if (zoom > 1.05f) reset(); else scaleTo(2.5f, e.getX(), e.getY());
                return true;
            }
            @Override public boolean onScroll(MotionEvent first, MotionEvent current, float dx, float dy) {
                if (zoom > 1f && !pinch.isInProgress() && current.getPointerCount() == 1) {
                    transform.postTranslate(-dx, -dy);
                    clamp();
                }
                return true;
            }
            @Override public boolean onSingleTapConfirmed(MotionEvent e) { return performClick(); }
        });
    }

    @Override public void setImageBitmap(Bitmap bitmap) { super.setImageBitmap(bitmap); reset(); }
    @Override protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh); reset();
    }

    private void reset() {
        Drawable d = getDrawable();
        if (transform == null || d == null || d.getIntrinsicWidth() <= 0 || d.getIntrinsicHeight() <= 0
                || getWidth() <= 0 || getHeight() <= 0) return;
        float w = d.getIntrinsicWidth(), h = d.getIntrinsicHeight();
        baseScale = Math.min(getWidth()/w, getHeight()/h);
        zoom = 1f;
        transform.reset();
        transform.setScale(baseScale, baseScale);
        transform.postTranslate((getWidth()-w*baseScale)/2f, (getHeight()-h*baseScale)/2f);
        setImageMatrix(transform);
    }

    private void scaleTo(float desired, float x, float y) {
        if (getDrawable() == null || Float.isNaN(desired) || Float.isInfinite(desired)) return;
        float next = Math.max(1f, Math.min(4f, desired));
        float factor = next/zoom;
        transform.postScale(factor, factor, x, y);
        zoom = next;
        clamp();
    }

    private void clamp() {
        Drawable d = getDrawable();
        if (d == null) return;
        RectF bounds = new RectF(0,0,d.getIntrinsicWidth(),d.getIntrinsicHeight());
        transform.mapRect(bounds);
        float dx = bounds.width() <= getWidth() ? (getWidth()-bounds.width())/2f-bounds.left
                : bounds.left > 0 ? -bounds.left : bounds.right < getWidth() ? getWidth()-bounds.right : 0;
        float dy = bounds.height() <= getHeight() ? (getHeight()-bounds.height())/2f-bounds.top
                : bounds.top > 0 ? -bounds.top : bounds.bottom < getHeight() ? getHeight()-bounds.bottom : 0;
        transform.postTranslate(dx,dy);
        setImageMatrix(transform);
    }

    @Override public boolean onTouchEvent(MotionEvent event) {
        pinch.onTouchEvent(event);
        gestures.onTouchEvent(event);
        return true;
    }
    @Override public boolean performClick() { super.performClick(); return true; }
}
