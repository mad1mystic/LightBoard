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
 * The slim rail beside a one-handed keyboard: opens the resize surface, resets the width,
 * switches the keyboard language, or collapses the keyboard. The collapse button is placed on
 * the same row as the {@code 123} key and the globe sits directly above it.
 */
final class SideBar extends View {

    interface Listener {
        void onResizeOpen();
        void onCollapse();
        void onNormal();
        void onLang();
    }

    static final int HANDLE_FREE = 0, HANDLE_NORMAL = 1, HANDLE_LANG = 2, HANDLE_COLLAPSE = 3;

    private Theme th;
    private final float den;
    private Listener lis;
    private int W, H;
    private final Paint pPanel = new Paint(Paint.ANTI_ALIAS_FLAG), pFill = new Paint(Paint.ANTI_ALIAS_FLAG),
            pStroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final float[] at = new float[4];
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

    /** Recompute the four button centres from the board's own {@code 123} key. */
    private void layoutHandles() {
        float r = radius();
        float pad = r + 2 * den;
        float pageY = mate instanceof BoardView ? ((BoardView) mate).centerYOf(BoardView.T_PAGE) : -1f;
        if (pageY <= 0f) pageY = H - pad;
        float collapse = Math.min(H - r, Math.max(pad, pageY));
        // Keep the stack above the collapse button while staying inside the rail.
        float gap = Math.max(46 * den, Math.min(56 * den, (collapse - pad) / 3f));
        at[HANDLE_COLLAPSE] = collapse;
        at[HANDLE_LANG] = collapse - gap;
        at[HANDLE_NORMAL] = collapse - 2 * gap;
        at[HANDLE_FREE] = collapse - 3 * gap;
    }

    private float by(int i) { return at[i]; }

    private float radius() { return 19 * den; }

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
            c.drawCircle(cx, cy, (on ? 17 : 19) * u, pFill);
            pStroke.setColor(th.keyText);
            if (i == HANDLE_FREE) {
                float q = 8 * u, a = 3.2f * u;
                c.drawLine(cx - q, cy + q, cx + q, cy - q, pStroke);
                c.drawLine(cx + q, cy - q, cx + q - a * 1.6f, cy - q, pStroke);
                c.drawLine(cx + q, cy - q, cx + q, cy - q + a * 1.6f, pStroke);
                c.drawLine(cx - q, cy + q, cx - q + a * 1.6f, cy + q, pStroke);
                c.drawLine(cx - q, cy + q, cx - q, cy + q - a * 1.6f, pStroke);
            } else if (i == HANDLE_NORMAL) {
                Icons.width(c, path, pStroke, cx, cy, u * 0.9f, th.keyText);
            } else if (i == HANDLE_LANG) {
                Icons.globe(c, pStroke, cx, cy, u * 0.9f, th.keyText);
            } else {
                Icons.chevronDown(c, path, pStroke, cx, cy, u * 0.9f, th.keyText);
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
                    else if (was == HANDLE_NORMAL) lis.onNormal();
                    else if (was == HANDLE_LANG) lis.onLang();
                    else lis.onCollapse();
                }
                return true;
            }
            default: return true;
        }
    }
}
