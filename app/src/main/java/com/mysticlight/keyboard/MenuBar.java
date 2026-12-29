package com.mysticlight.keyboard;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;

final class MenuBar {
    private MenuBar() { }

    private static final android.graphics.Path PATH = new android.graphics.Path();
    private static int[] order = {0, 1, 2, 3};

    static void setOrder(String s) { order = MenuOrder.parse(s); }

    static int id(int pos) { return order[pos]; }

    static int hit(float x, float x0, float x1) {
        if (x < x0 || x > x1) return -1;
        return Math.min(order.length - 1, (int) ((x - x0) / ((x1 - x0) / order.length)));
    }

    static void draw(Canvas c, Paint stroke, Paint fill, RectF rf, float x0, float x1, float cy, float u, int color, int active, float onP, float spP, float flP, float prog, int pressed, boolean micHere, boolean listening) {
        int n = order.length;
        float cell = (x1 - x0) / n, us = Math.min(u * Math.min(1f, 6f / n), (cell - 2 * u) / 40f);
        for (int i = 0; i < n; i++) {
            float q = Anim.clamp((prog - i * 0.1f) / (1f - (n - 1) * 0.1f), 0f, 1f);
            if (q <= 0f) continue;
            float cx = x0 + cell * (i + 0.5f), yy = cy + (1f - Anim.ease(q)) * 7 * us;
            int id = order[i];
            float a = id == Board.MENU_ONEHAND ? onP : id == Board.MENU_SPLIT ? spP : id == Board.MENU_FLOAT ? flP : 0f;
            float sc = (0.55f + 0.45f * Anim.back(q)) * (pressed == i ? 0.86f : 1f);
            if (a > 0f) {
                fill.setColor(Theme.fade(active, 0.18f * a * q));
                rf.set(cx - 20 * us, yy - 15 * us, cx + 20 * us, yy + 15 * us);
                c.drawRoundRect(rf, 15 * us, 15 * us, fill);
            }
            int col = Theme.fade(Theme.mix(color, active, a), q);
            c.save();
            c.scale(sc, sc, cx, yy);
            switch (id) {
                case Board.MENU_CLIP:
                    if (micHere) Icons.mic(c, stroke, rf, cx, yy, us, listening ? Theme.fade(active, q) : col);
                    else Icons.clip(c, stroke, rf, cx, yy, us * 1.1f, col);
                    break;
                case Board.MENU_ONEHAND: Icons.oneHand(c, stroke, rf, cx, yy, us, col); break;
                case Board.MENU_SPLIT: Icons.split(c, stroke, rf, cx, yy, us, col); break;
                case Board.MENU_COPY: Icons.copy(c, stroke, rf, cx, yy, us, col); break;
                case Board.MENU_SELECT: Icons.select(c, stroke, rf, cx, yy, us, col); break;
                case Board.MENU_FLOAT: Icons.floating(c, stroke, rf, cx, yy, us, col); break;
                case Board.MENU_UNDO: case Board.MENU_REDO: Icons.undo(c, PATH, stroke, cx, yy, us * 1.1f, col, id == Board.MENU_REDO); break;
                default: Icons.gear(c, stroke, cx, yy, us, col); break;
            }
            c.restore();
        }
    }
}
