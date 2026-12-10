package com.mysticlight.keyboard;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Shader;
import android.view.MotionEvent;
import android.view.View;

/**
 * The slim rail beside a one-handed keyboard: opens the resize surface or resets the width
 * back to the full board. Language switching and collapsing live on the board itself
 * (the bottom-bar language key), not on this rail.
 */
final class SideBar extends View {

    interface Listener {
        void onResizeOpen();
        void onNormal();
    }

    static final int HANDLE_FREE = 0, HANDLE_NORMAL = 1;

    /** Empty space between the resize handle and the reset handle below it. */
    private static final float STACK_GAP_DP = 15f;

    private Theme th;
    private final float den;
    private Listener lis;
    private int W, H;
    private final Paint pPanel = new Paint(Paint.ANTI_ALIAS_FLAG), pFill = new Paint(Paint.ANTI_ALIAS_FLAG),
            pStroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final float[] at = new float[2];
    private int active = -1;
    private float downX, downY;
    private boolean moved;
    private View mate;

    SideBar(Context c, Theme theme) {
        super(c);
        th = theme;
        den = c.getResources().getDisplayMetrics().density;
        pStroke.setStyle(Paint.Style.STROKE); pStroke.setStrokeWidth(1.8f * den);
        pStroke.setStrokeCap(Paint.Cap.ROUND); pStroke.setStrokeJoin(Paint.Join.ROUND);
    }

    void setListener(Listener l) { lis = l; }
    void setMate(View v) {
        mate = v;
        if (v != null) v.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
            @Override public void onLayoutChange(View x, int l, int t, int r, int b, int ol, int ot, int or, int ob) {
                if (b - t != ob - ot) requestLayout();
            }
        });
    }

    void setTheme(Theme t) { th = t; }

    void themeChanged() { makeShader(); invalidate(); }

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

    /** Recompute the two button centres: the resize handle level with the number row, the reset handle a 3 dp gap under it. */
    private void layoutHandles() {
        float r = radius();
        float pad = r + 3 * den;
        // The resize handle sits level with the number row.
        float top = pad;
        if (mate instanceof BoardView) {
            float numY = ((BoardView) mate).topYOf(BoardView.T_CHAR);
            if (numY > 0f) top = Math.max(pad, numY);
        }
        // The reset handle hangs a 3 dp gap below the resize handle instead of sitting on the board's bottom edge.
        float step = 2 * r + STACK_GAP_DP * den;
        for (int i = 0; i < at.length; i++) at[i] = top + i * step;
        // Only on a board too short for the stack: pull the reset handle up so it stays inside the rail.
        if (at.length > 1 && at[1] > H - pad) at[1] = Math.max(top, H - pad);
    }

    private float by(int i) { return at[i]; }

    private float radius() { return 16 * den; }

    private int hit(float x, float y) {
        float r = radius() + 4 * den, best = r;
        int found = -1;
        for (int i = 0; i < at.length; i++) {
            if (Math.abs(x - W / 2f) > Math.max(r, W / 2f)) continue;
            float d = Math.abs(y - by(i));
            if (d < best) { best = d; found = i; }
        }
        return found;
    }

    @Override protected void onDraw(Canvas c) {
        layoutHandles();
        float rad = 16 * den;
        c.drawRoundRect(0, 0, W, H + rad, rad, rad, pPanel);
        float cx = W / 2f, u = den;
        for (int i = 0; i < at.length; i++) {
            float cy = by(i);
            boolean on = active == i;
            pFill.setColor(Theme.fade(th.key, on ? 0.7f : 1f));
            c.drawCircle(cx, cy, on ? radius() - 2 * u : radius(), pFill);
            pStroke.setColor(th.keyText);
            if (i == HANDLE_FREE) {
                float q = 8 * u, a = 3.2f * u;
                c.drawLine(cx - q, cy + q, cx + q, cy - q, pStroke);
                c.drawLine(cx + q, cy - q, cx + q - a * 1.6f, cy - q, pStroke);
                c.drawLine(cx + q, cy - q, cx + q, cy - q + a * 1.6f, pStroke);
                c.drawLine(cx - q, cy + q, cx - q + a * 1.6f, cy + q, pStroke);
                c.drawLine(cx - q, cy + q, cx - q, cy + q - a * 1.6f, pStroke);
            } else {
                Icons.width(c, path, pStroke, cx, cy, u * 0.9f, th.keyText);
            }
        }
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                layoutHandles();
                active = hit(e.getX(), e.getY());
                downX = e.getRawX(); downY = e.getRawY();
                moved = false;
                invalidate();
                return true;
            case MotionEvent.ACTION_MOVE:
                if (active >= 0 && (Math.abs(e.getRawX() - downX) > 12 * den || Math.abs(e.getRawY() - downY) > 12 * den)) {
                    moved = true;
                }
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL: {
                int was = active;
                active = -1; invalidate();
                if (was >= 0 && !moved && e.getActionMasked() == MotionEvent.ACTION_UP && lis != null) {
                    if (was == HANDLE_FREE) lis.onResizeOpen();
                    else lis.onNormal();
                }
                return true;
            }
            default: return true;
        }
    }
}
