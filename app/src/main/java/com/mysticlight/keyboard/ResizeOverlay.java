package com.mysticlight.keyboard;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;

/**
 * Futo-style resize surface: a translucent panel over the keyboard with one handle on each
 * edge, plus Reset / Apply actions. Dragging an edge reports a cumulative pixel delta; the
 * host clamps it to the allowed range and returns {@code false} when a limit is reached so the
 * border can flash an error colour, exactly like the LatinIME resizer.
 */
final class ResizeOverlay extends View {

    interface Listener {
        /** @return false when the requested delta was clamped by a limit. */
        boolean onResize(int handle, float dx, float dy);
        void onResizeEnd();
        void onReset();
        void onApply();
    }

    static final int TOP = 0, BOTTOM = 1, LEFT = 2, RIGHT = 3;

    private static final int NONE = -1, BTN_RESET = 8, BTN_APPLY = 9;
    private static final int REJECT = Color.rgb(255, 86, 86);

    private final float den;
    private final Theme th;
    private final View target;
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF frame = new RectF(), rf = new RectF(), resetBtn = new RectF(), applyBtn = new RectF();
    private final int slop;
    private final String resetLabel = KbText.t("Сбросить"), applyLabel = KbText.t("Применить");

    private Listener lis;
    private String badge;
    private int active = NONE;
    private float downX, downY, lastX, lastY;
    private boolean moved, dragging, rejected;

    ResizeOverlay(Context c, Theme theme, View target) {
        super(c);
        this.th = theme;
        this.target = target;
        den = c.getResources().getDisplayMetrics().density;
        slop = Math.max(1, ViewConfiguration.get(c).getScaledTouchSlop());
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeWidth(3 * den);
        stroke.setStrokeCap(Paint.Cap.ROUND);
        text.setTextAlign(Paint.Align.CENTER);
        text.setFakeBoldText(true);
        text.setTextSize(14 * den);
        setClickable(true);
    }

    private float bottomInset;

    /** Space below the keys that belongs to the bottom padding, not to the board. The frame and bottom handle stop above it. */
    void setBottomInset(float px) { bottomInset = Math.max(0f, px); }

    void setListener(Listener l) { lis = l; }

    void setBadge(String s) { badge = s; invalidate(); }

    /**
     * Track the keyboard's height instead of filling the parent. A MATCH_PARENT child makes
     * the wrapping IME window measure full-screen, which pushes the keyboard to the top of
     * the display the moment the resizer opens.
     */
    @Override protected void onMeasure(int wSpec, int hSpec) {
        int w = MeasureSpec.getSize(wSpec);
        int h = target != null ? target.getMeasuredHeight() : 0;
        if (h <= 0 && MeasureSpec.getMode(hSpec) == MeasureSpec.EXACTLY) h = MeasureSpec.getSize(hSpec);
        setMeasuredDimension(w, h);
    }

    private void computeFrame() {
        // The keyboard's bounds in this layer's own coordinates. The layer is bottom-anchored and may be shorter
        // than the window, so the two views' offsets must be subtracted.
        if (target != null) {
            // Include the board's own transform, so the frame glides with it during a reset.
            RectF r = new RectF(0f, 0f, target.getWidth(), target.getHeight());
            target.getMatrix().mapRect(r);
            float ox = target.getLeft() - getLeft(), oy = target.getTop() - getTop();
            frame.set(r.left + ox, r.top + oy, r.right + ox, r.bottom + oy - bottomInset);
        }
        else frame.set(0, 0, getWidth(), getHeight());
    }

    private float hx(int i) {
        switch (i) {
            case LEFT: return frame.left + 18 * den;
            case RIGHT: return frame.right - 18 * den;
            default: return frame.centerX();
        }
    }

    private float hy(int i) {
        switch (i) {
            case TOP: return frame.top + 18 * den;
            case BOTTOM: return frame.bottom - 15 * den;
            default: return frame.centerY();
        }
    }

    private int hitHandle(float x, float y) {
        float r = 30 * den;
        for (int i = 0; i < 4; i++) {
            float dx = x - hx(i), dy = y - hy(i);
            if (dx * dx + dy * dy <= r * r) return i;
        }
        return NONE;
    }

    private void layoutButtons() {
        float tw = Math.max(text.measureText(resetLabel), text.measureText(applyLabel));
        float bw = tw + 34 * den, bh = 40 * den, gap = 14 * den;
        float cy = frame.centerY() + 62 * den;
        float left = frame.centerX() - (bw + gap / 2f);
        resetBtn.set(left, cy - bh / 2f, left + bw, cy + bh / 2f);
        applyBtn.set(resetBtn.right + gap, cy - bh / 2f, resetBtn.right + gap + bw, cy + bh / 2f);
    }

    private void button(Canvas c, RectF r, String label, boolean primary, boolean down) {
        int accent = rejected ? REJECT : th.accent;
        fill.setColor(primary ? (down ? th.accent : accent) : Theme.fade(th.key, down ? 0.75f : 0.95f));
        c.drawRect(r, fill);
        stroke.setStrokeWidth(2 * den);
        stroke.setColor(primary ? Theme.mix(th.accent, Color.BLACK, 0.35f) : Theme.mix(th.key, th.text, 0.55f));
        c.drawRect(r, stroke);
        text.setColor(primary ? th.onAccent : th.text);
        Paint.FontMetrics fm = text.getFontMetrics();
        c.drawText(label, r.centerX(), r.centerY() - (fm.ascent + fm.descent) / 2f, text);
    }

    @Override protected void onDraw(Canvas c) {
        computeFrame();
        layoutButtons();
        int accent = rejected ? REJECT : th.accent;

        fill.setColor(Color.argb(72, 0, 0, 0));
        c.drawRect(frame, fill);

        stroke.setStrokeWidth(3 * den);
        stroke.setColor(accent);
        c.drawRect(frame.left + 1.5f * den, frame.top + 1.5f * den, frame.right - 1.5f * den, frame.bottom - 1.5f * den, stroke);

        // Edge handles. The bar inside each circle points in the resize direction.
        for (int i = 0; i < 4; i++) {
            float x = hx(i), y = hy(i);
            boolean on = active == i;
            fill.setColor(on ? accent : Theme.fade(th.key, 0.96f));
            c.drawCircle(x, y, (on ? 13 : 15) * den, fill);
            stroke.setStrokeWidth(2 * den);
            stroke.setColor(accent);
            c.drawCircle(x, y, (on ? 13 : 15) * den, stroke);

            float a = 4.5f * den;
            text.setColor(on ? th.onAccent : accent);
            float lw = Math.max(2 * den, 2.4f * den);
            stroke.setStrokeWidth(lw);
            stroke.setColor(on ? th.onAccent : accent);
            if (i == TOP || i == BOTTOM) {
                c.drawLine(x, y - a, x, y + a, stroke);
                float d = i == TOP ? -1 : 1;
                c.drawLine(x, y + d * a, x - a * 0.65f, y + d * (a - a * 0.65f), stroke);
                c.drawLine(x, y + d * a, x + a * 0.65f, y + d * (a - a * 0.65f), stroke);
            } else {
                c.drawLine(x - a, y, x + a, y, stroke);
                float d = i == LEFT ? -1 : 1;
                c.drawLine(x + d * a, y, x + d * (a - a * 0.65f), y - a * 0.65f, stroke);
                c.drawLine(x + d * a, y, x + d * (a - a * 0.65f), y + a * 0.65f, stroke);
            }
        }

        if (badge != null) {
            text.setTextSize(12 * den);
            float tw = text.measureText(badge), bw = tw + 20 * den, bh = 24 * den;
            float top = frame.top + 14 * den;
            rf.set(frame.centerX() - bw / 2f, top, frame.centerX() + bw / 2f, top + bh);
            fill.setColor(Theme.fade(th.key, 0.92f));
            c.drawRect(rf, fill);
            stroke.setStrokeWidth(2 * den);
            stroke.setColor(accent);
            c.drawRect(rf, stroke);
            text.setColor(th.text);
            Paint.FontMetrics fm = text.getFontMetrics();
            c.drawText(badge, rf.centerX(), rf.centerY() - (fm.ascent + fm.descent) / 2f, text);
            text.setTextSize(14 * den);
        }

        boolean down = active == BTN_RESET || active == BTN_APPLY;
        button(c, resetBtn, resetLabel, false, down && active == BTN_RESET);
        button(c, applyBtn, applyLabel, true, down && active == BTN_APPLY);
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN: {
                computeFrame();
                if (applyBtn.contains(e.getX(), e.getY())) { active = BTN_APPLY; invalidate(); return true; }
                if (resetBtn.contains(e.getX(), e.getY())) { active = BTN_RESET; invalidate(); return true; }
                int h = hitHandle(e.getX(), e.getY());
                if (h == NONE) return true;
                active = h;
                downX = e.getX(); downY = e.getY();
                lastX = downX; lastY = downY;
                moved = false; dragging = false; rejected = false;
                invalidate();
                return true;
            }
            case MotionEvent.ACTION_MOVE: {
                if (active < 0 || active > RIGHT) return true;
                float totalX = e.getX() - downX, totalY = e.getY() - downY;
                if (!dragging && Math.hypot(totalX, totalY) < slop) return true;
                float dx = e.getX() - lastX, dy = e.getY() - lastY;
                lastX = e.getX(); lastY = e.getY();
                dragging = true;
                if (lis != null) rejected = !lis.onResize(active, dx, dy);
                moved = true;
                invalidate();
                return true;
            }
            case MotionEvent.ACTION_UP: {
                int was = active;
                active = NONE;
                invalidate();
                if (was == BTN_APPLY) {
                    if (lis != null) lis.onApply();
                    return true;
                }
                if (was == BTN_RESET) {
                    if (lis != null) lis.onReset();
                    return true;
                }
                if (was >= 0 && was <= RIGHT && dragging && lis != null) lis.onResizeEnd();
                return true;
            }
            case MotionEvent.ACTION_CANCEL: {
                int was = active;
                active = NONE;
                invalidate();
                if (was >= 0 && was <= RIGHT && dragging && lis != null) lis.onResizeEnd();
                return true;
            }
            default:
                return true;
        }
    }
}
