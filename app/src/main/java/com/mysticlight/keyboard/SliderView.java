package com.mysticlight.keyboard;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;

final class SliderView extends View {
    interface Listener {
        void onValue(int v);
        void onStop(int v);
    }

    private final float den;
    private final int min, max, accent, inactive;
    private final boolean hue;
    private Shader rainbow;
    private int value;
    private Listener lis;
    private boolean drag;
<<<<<<< HEAD:app/src/main/java/com/mysticlight/keyboard/SliderView.java
    private float downX, downY;
    private boolean tracking;
=======
    private int def = Integer.MIN_VALUE;
    private float downX, downY, grab;
>>>>>>> upstream/main:app/src/main/java/com/lightboard/keyboard/SliderView.java
    private final int slop;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rf = new RectF();

    SliderView(Context c, int min, int max, int value, int accent, int inactive) { this(c, min, max, value, accent, inactive, false); }

    SliderView(Context c, int min, int max, int value, int accent, int inactive, boolean hue) {
        super(c);
        den = c.getResources().getDisplayMetrics().density;
<<<<<<< HEAD:app/src/main/java/com/mysticlight/keyboard/SliderView.java
        slop = ViewConfiguration.get(c).getScaledTouchSlop();
=======
        slop = android.view.ViewConfiguration.get(c).getScaledTouchSlop();
>>>>>>> upstream/main:app/src/main/java/com/lightboard/keyboard/SliderView.java
        this.min = min; this.max = max; this.value = value; this.accent = accent; this.inactive = inactive; this.hue = hue;
    }

    void setValue(int v) { value = Math.max(min, Math.min(max, v)); invalidate(); }

    @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
        if (hue) {
            float k = 360f / Theme.HUE_MAX;
            rainbow = new LinearGradient(left(), 0, right(), 0,
                    new int[]{0xFFFF0000, 0xFFFFFF00, 0xFF00FF00, 0xFF00FFFF, 0xFF0000FF, 0xFFFF00FF, 0xFFFF0000, 0xFF000000},
                    new float[]{0f, k / 6f, k / 3f, k / 2f, 2f * k / 3f, 5f * k / 6f, k, 1f}, Shader.TileMode.CLAMP);
        }
    }

    void setListener(Listener l) { lis = l; }

    void setDefault(int d) { def = d; }

    @Override protected void onMeasure(int w, int h) { setMeasuredDimension(MeasureSpec.getSize(w), (int) (44 * den)); }

    private float left() { return (hue ? 16 : 6) * den; }
    private float right() { return getWidth() - (hue ? 16 : 6) * den; }

    @Override protected void onDraw(Canvas c) {
        float l = left(), r = right(), cy = getHeight() / 2f, th = (drag ? 18f : 16f) * den, gap = 6 * den;
        float t = (value - min) / (float) Math.max(1, max - min), x = l + t * (r - l), rad = th / 2f, inner = 3 * den;
        paint.setStyle(Paint.Style.FILL);
        if (hue) {
            paint.setShader(rainbow);
            rf.set(l, cy - th / 2f, r, cy + th / 2f);
            c.drawRect(rf, paint);
            paint.setShader(null);
            paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(2 * den);
            paint.setColor(Theme.mix(accent, inactive, 0.5f));
            c.drawRect(rf, paint);
            paint.setStyle(Paint.Style.FILL);
            float cr = (drag ? 14f : 12f) * den;
            paint.setColor(Color.WHITE);
            c.drawRect(x - cr, cy - cr, x + cr, cy + cr, paint);
            paint.setColor(Theme.hueColor(value));
            c.drawRect(x - cr + 3 * den, cy - cr + 3 * den, x + cr - 3 * den, cy + cr - 3 * den, paint);
            paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(2 * den);
            paint.setColor(Theme.mix(accent, Color.BLACK, 0.35f));
            c.drawRect(x - cr, cy - cr, x + cr, cy + cr, paint);
            paint.setStyle(Paint.Style.FILL);
            return;
        }
        if (x - gap > l + 1) {
            paint.setColor(accent);
            rf.set(l, cy - th / 2f, x - gap, cy + th / 2f);
            c.drawRect(rf, paint);
            rf.set(x - gap - rad * 1.2f, cy - th / 2f, x - gap, cy + th / 2f); c.drawRect(rf, paint);
        }
        if (x + gap < r - 1) {
            paint.setColor(inactive);
            rf.set(x + gap, cy - th / 2f, r, cy + th / 2f);
            c.drawRect(rf, paint);
            rf.set(x + gap, cy - th / 2f, x + gap + rad * 1.2f, cy + th / 2f); c.drawRect(rf, paint);
        }
<<<<<<< HEAD:app/src/main/java/com/mysticlight/keyboard/SliderView.java
        paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(2 * den);
        paint.setColor(Theme.mix(inactive, accent, 0.5f));
        c.drawRect(l, cy - th / 2f, r, cy + th / 2f, paint);
        paint.setStyle(Paint.Style.FILL);
=======
        if (def != Integer.MIN_VALUE && def != value && def >= min && def <= max) {
            float dx = Math.max(l + 4 * den, Math.min(r - 4 * den, l + (def - min) / (float) Math.max(1, max - min) * (r - l)));
            if (Math.abs(dx - x) > gap + 3 * den) {
                paint.setColor(hue || dx < x ? Color.WHITE : Theme.fade(accent, 0.7f));
                c.drawCircle(dx, cy, 2.2f * den, paint);
            }
        }
>>>>>>> upstream/main:app/src/main/java/com/lightboard/keyboard/SliderView.java
        paint.setColor(accent);
        float hw = (drag ? 3f : 4f) * den, hh = 40 * den / 2f;
        rf.set(x - hw / 2f - (drag ? 0.5f * den : 0f), cy - hh, x + hw / 2f + (drag ? 0.5f * den : 0f), cy + hh);
        c.drawRect(rf, paint);
        paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(2 * den);
        paint.setColor(Theme.mix(accent, Color.BLACK, 0.3f));
        c.drawRect(rf, paint);
        paint.setStyle(Paint.Style.FILL);
    }

    private void update(float x) {
        float t = Anim.clamp((x - left()) / Math.max(1f, right() - left()), 0f, 1f);
        int v = min + Math.round(t * (max - min));
        if (v != value) { value = v; invalidate(); Haptic.tick(this); if (lis != null) lis.onValue(v); }
    }

    private float thumbX() {
        float t = (value - min) / (float) Math.max(1, max - min);
        return left() + t * (right() - left());
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        float x = e.getX(), y = e.getY();
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
<<<<<<< HEAD:app/src/main/java/com/mysticlight/keyboard/SliderView.java
                downX = e.getX(); downY = e.getY();
                tracking = false; drag = false;
                invalidate();
                return true;
            case MotionEvent.ACTION_MOVE:
                if (!tracking) {
                    float dx = Math.abs(e.getX() - downX), dy = Math.abs(e.getY() - downY);
                    if (dx < slop && dy < slop) return true;
                    if (dy > dx) {
                        getParent().requestDisallowInterceptTouchEvent(false);
                        return false;
                    }
                    tracking = true; drag = true;
                    getParent().requestDisallowInterceptTouchEvent(true);
                }
                update(e.getX(), true);
=======
                downX = x; downY = y; drag = false;
                return true;
            case MotionEvent.ACTION_MOVE:
                if (!drag) {
                    float dx = x - downX, dy = y - downY;
                    if (Math.abs(dx) <= slop || Math.abs(dx) <= 1.5f * Math.abs(dy)) return true;
                    drag = true;
                    getParent().requestDisallowInterceptTouchEvent(true);
                    grab = thumbX() - x;
                    invalidate();
                }
                update(x + grab);
>>>>>>> upstream/main:app/src/main/java/com/lightboard/keyboard/SliderView.java
                return true;
            case MotionEvent.ACTION_UP:
                if (tracking) {
                    update(e.getX(), true);
                    if (lis != null) lis.onStop(value);
                } else if (Math.abs(e.getX() - downX) < slop && Math.abs(e.getY() - downY) < slop) {
                    update(e.getX(), true);
                    if (lis != null) lis.onStop(value);
                }
                tracking = false; drag = false; invalidate();
                getParent().requestDisallowInterceptTouchEvent(false);
                return true;
            case MotionEvent.ACTION_CANCEL:
<<<<<<< HEAD:app/src/main/java/com/mysticlight/keyboard/SliderView.java
                tracking = false; drag = false; invalidate();
                getParent().requestDisallowInterceptTouchEvent(false);
=======
                boolean was = drag;
                drag = false;
                if (was) { invalidate(); if (lis != null) lis.onStop(value); }
>>>>>>> upstream/main:app/src/main/java/com/lightboard/keyboard/SliderView.java
                return true;
            default:
                return true;
        }
    }
}
