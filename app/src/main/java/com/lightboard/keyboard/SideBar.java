package com.lightboard.keyboard;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.MotionEvent;
import android.view.View;

/** The slim rail beside a one-handed keyboard: a freeform resize handle (height and width at once) and a button back to the normal keyboard. */
final class SideBar extends View {

    interface Listener {
        void onResizeStart(int handle);
        void onResize(int handle, float dx, float dy);
        void onResizeEnd();
        void onNormal();
    }

    static final int HANDLE_FREE = 0, HANDLE_NORMAL = 1;

    private Theme th;
    private final float den;
    private Listener lis;
    private int W, H;
    private final Paint pPanel = new Paint(Paint.ANTI_ALIAS_FLAG), pFill = new Paint(Paint.ANTI_ALIAS_FLAG),
            pStroke = new Paint(Paint.ANTI_ALIAS_FLAG), pText = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF badgeRect = new RectF();
    private int active = -1;
    private float downX, downY;
    private String badge;
    private boolean moved;
    private View mate;

    SideBar(Context c, Theme theme) {
        super(c);
        th = theme;
        den = c.getResources().getDisplayMetrics().density;
        pStroke.setStyle(Paint.Style.STROKE); pStroke.setStrokeWidth(1.8f * den);
        pStroke.setStrokeCap(Paint.Cap.ROUND); pStroke.setStrokeJoin(Paint.Join.ROUND);
        pText.setTextAlign(Paint.Align.CENTER);
        pText.setTextSize(12f * den);
        pText.setFakeBoldText(true);
    }

    void setListener(Listener l) { lis = l; }
    void setMate(View v) { mate = v; }

    void setTheme(Theme t) { th = t; }

    void themeChanged() { makeShader(); invalidate(); }

    void setBadge(String s) { badge = s; invalidate(); }

    private void makeShader() {
        if (H == 0) return;
        pPanel.setShader(new LinearGradient(0, 0, 0, H, th.panelTop, th.panelBot, Shader.TileMode.CLAMP));
    }

    @Override protected void onMeasure(int w, int h) {
        int hh = mate != null ? mate.getMeasuredHeight() : 0;
        if (hh == 0 && MeasureSpec.getMode(h) == MeasureSpec.EXACTLY) hh = MeasureSpec.getSize(h);
        setMeasuredDimension(MeasureSpec.getSize(w), hh);
    }

    @Override protected void onSizeChanged(int w, int h, int ow, int oh) { W = w; H = h; makeShader(); }

    private float by(int i) { return H * (i == HANDLE_FREE ? 0.32f : 0.68f); }

    private float radius() { return 22 * den; }

    private int hit(float x, float y) {
        float r = radius() + 10 * den;
        for (int i = 0; i < 2; i++) if (Math.abs(y - by(i)) < r && Math.abs(x - W / 2f) < Math.max(r, W / 2f)) return i;
        return -1;
    }

    @Override protected void onDraw(Canvas c) {
        float rad = 16 * den;
        c.drawRoundRect(0, 0, W, H + rad, rad, rad, pPanel);
        float cx = W / 2f, u = den;
        for (int i = 0; i < 2; i++) {
            float cy = by(i);
            boolean on = active == i;
            pFill.setColor(Theme.fade(th.key, on ? 0.7f : 1f));
            c.drawCircle(cx, cy, (on ? 20 : 22) * u, pFill);
            pStroke.setColor(th.keyText);
            if (i == HANDLE_FREE) {
                float q = 8 * u, a = 3.2f * u;
                c.drawLine(cx - q, cy + q, cx + q, cy - q, pStroke);
                c.drawLine(cx + q, cy - q, cx + q - a * 1.6f, cy - q, pStroke);
                c.drawLine(cx + q, cy - q, cx + q, cy - q + a * 1.6f, pStroke);
                c.drawLine(cx - q, cy + q, cx - q + a * 1.6f, cy + q, pStroke);
                c.drawLine(cx - q, cy + q, cx - q, cy + q - a * 1.6f, pStroke);
            } else {
                pText.setColor(th.keyText);
                Paint.FontMetrics fm = pText.getFontMetrics();
                c.drawText("1:1", cx, cy - (fm.ascent + fm.descent) / 2f, pText);
            }
        }
        if (active >= 0 && badge != null) {
            float tw = pText.measureText(badge), bw = tw + 16 * u, bh = 22 * u;
            float bx = cx - bw / 2f, byy = by(active) - 36 * u;
            if (byy < 4 * u) byy = by(active) + 28 * u;
            badgeRect.set(bx, byy, bx + bw, byy + bh);
            pFill.setColor(Theme.fade(th.key, 0.9f));
            c.drawRoundRect(badgeRect, bh / 2f, bh / 2f, pFill);
            Paint.FontMetrics fm = pText.getFontMetrics();
            float ty = byy + bh / 2f - (fm.ascent + fm.descent) / 2f;
            pText.setColor(th.keyText);
            c.drawText(badge, cx, ty, pText);
        }
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                active = hit(e.getX(), e.getY());
                downX = e.getRawX(); downY = e.getRawY();
                moved = false;
                invalidate();
                if (active == HANDLE_FREE && lis != null) lis.onResizeStart(active);
                return true;
            case MotionEvent.ACTION_MOVE:
                if (active == HANDLE_FREE && lis != null) {
                    lis.onResize(active, e.getRawX() - downX, e.getRawY() - downY);
                    invalidate();
                } else if (active == HANDLE_NORMAL && (Math.abs(e.getRawX() - downX) > 12 * den || Math.abs(e.getRawY() - downY) > 12 * den)) {
                    moved = true;
                }
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL: {
                int was = active;
                active = -1; invalidate();
                if (was == HANDLE_FREE && lis != null) lis.onResizeEnd();
                else if (was == HANDLE_NORMAL && !moved && e.getActionMasked() == MotionEvent.ACTION_UP && lis != null) lis.onNormal();
                return true;
            }
            default: return true;
        }
    }
}
