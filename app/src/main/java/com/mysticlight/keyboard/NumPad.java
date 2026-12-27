package com.mysticlight.keyboard;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Shader;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;

final class NumPad extends View {

    interface Listener {
        void onKey(String s);
        void onClose();
    }

    private static final String[] KEYS = {"7", "8", "9", "4", "5", "6", "1", "2", "3", ".", "0", ">"};

    private Theme th;
    private final float den;
    private Listener lis;
    private View mate;
    private int W, H, down = -1;
    private final Paint pPanel = new Paint(Paint.ANTI_ALIAS_FLAG), pFill = new Paint(Paint.ANTI_ALIAS_FLAG), pText = new Paint(Paint.ANTI_ALIAS_FLAG);

    NumPad(Context c, Theme theme) {
        super(c);
        th = theme;
        den = c.getResources().getDisplayMetrics().density;
        pText.setTextAlign(Paint.Align.CENTER);
    }

    void setListener(Listener l) { lis = l; }

    void setMate(View v) { mate = v; }

    void setTheme(Theme t) { th = t; }

    void themeChanged() { makeShader(); invalidate(); }

    private void makeShader() {
        if (H > 0) pPanel.setShader(new LinearGradient(0, 0, 0, H, th.panelTop, th.panelBot, Shader.TileMode.CLAMP));
    }

    @Override protected void onMeasure(int w, int h) {
        int hh = mate != null ? mate.getMeasuredHeight() : 0;
        if (hh == 0 && MeasureSpec.getMode(h) == MeasureSpec.EXACTLY) hh = MeasureSpec.getSize(h);
        setMeasuredDimension(MeasureSpec.getSize(w), hh);
    }

    @Override protected void onSizeChanged(int w, int h, int ow, int oh) { W = w; H = h; makeShader(); }

    private float cw() { return (W - 14 * den - 10 * den) / 3f; }

    private float ch() { return (H - 16 * den - 15 * den) / 4f; }

    private int hit(float x, float y) {
        float cw = cw(), ch = ch(), gx = 5 * den;
        int c = (int) ((x - 7 * den) / (cw + gx)), r = (int) ((y - 8 * den) / (ch + gx));
        return c < 0 || c > 2 || r < 0 || r > 3 ? -1 : r * 3 + c;
    }

    @Override protected void onDraw(Canvas c) {
        float rad = 16 * den;
        c.drawRoundRect(0, 0, W, H + rad, rad, rad, pPanel);
        float cw = cw(), ch = ch(), gx = 5 * den, r = Math.min(cw, ch) * 0.28f;
        pText.setTextSize(Math.min(cw, ch) * 0.46f);
        for (int i = 0; i < 12; i++) {
            float x = 7 * den + (i % 3) * (cw + gx), y = 8 * den + (i / 3) * (ch + gx);
            boolean dig = i != 9 && i != 11;
            pFill.setColor(Theme.fade(dig ? th.key : th.spec, down == i ? 0.65f : 1f));
            c.drawRoundRect(x, y, x + cw, y + ch, r, r, pFill);
            pText.setColor(th.keyText);
            float cx = x + cw / 2f, cy = y + ch / 2f;
            if (i == 11) {
                pText.setStyle(Paint.Style.STROKE); pText.setStrokeWidth(2f * den); pText.setStrokeCap(Paint.Cap.ROUND);
                c.drawLine(cx - 3 * den, cy - 7 * den, cx + 4 * den, cy, pText);
                c.drawLine(cx + 4 * den, cy, cx - 3 * den, cy + 7 * den, pText);
                pText.setStyle(Paint.Style.FILL);
            } else c.drawText(KEYS[i], cx, cy - (pText.ascent() + pText.descent()) / 2f, pText);
        }
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN: case MotionEvent.ACTION_MOVE: {
                int h = hit(e.getX(), e.getY());
                if (e.getActionMasked() == MotionEvent.ACTION_DOWN && h >= 0) performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                if (h != down) { down = e.getActionMasked() == MotionEvent.ACTION_DOWN ? h : (h == down ? h : -1); invalidate(); }
                return true;
            }
            case MotionEvent.ACTION_UP: {
                int h = hit(e.getX(), e.getY()), was = down;
                down = -1; invalidate();
                if (lis != null && h >= 0 && h == was) { if (h == 11) lis.onClose(); else lis.onKey(KEYS[h]); }
                return true;
            }
            default: down = -1; invalidate(); return true;
        }
    }
}
