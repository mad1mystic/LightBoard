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
    private float downX, downY;
    private boolean tracking;
    private final int slop;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rf = new RectF();

    SliderView(Context c, int min, int max, int value, int accent, int inactive) { this(c, min, max, value, accent, inactive, false); }

    SliderView(Context c, int min, int max, int value, int accent, int inactive, boolean hue) {
        super(c);
        den = c.getResources().getDisplayMetrics().density;
        slop = ViewConfiguration.get(c).getScaledTouchSlop();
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
        paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(2 * den);
        paint.setColor(Theme.mix(inactive, accent, 0.5f));
        c.drawRect(l, cy - th / 2f, r, cy + th / 2f, paint);
        paint.setStyle(Paint.Style.FILL);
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
                tracking = false; drag = false; invalidate();
                getParent().requestDisallowInterceptTouchEvent(false);
                return true;
            default:
                return true;
        }
    }
}
