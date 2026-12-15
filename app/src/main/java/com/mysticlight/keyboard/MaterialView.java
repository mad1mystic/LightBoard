package com.mysticlight.keyboard;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.os.SystemClock;
import java.util.ArrayList;

final class MaterialView extends BoardView {

    { numRow = true; }
    private static final float PITCH = 46, STRIP = 48, PAD = 4, GAP = 4, BAR = 46;

    /** Pinned strip buttons: a 19 dp radius each, so a 6 dp edge gap needs a 44 dp step between centres. */
    private static final float PIN_R = 19, PIN_GAP = 6, PIN_STEP = 2 * PIN_R + PIN_GAP;
    /** Right/left edge reserved for both pinned buttons: outer slot + step + radius + breathing room. */
    private static final float PIN_EDGE_BOTH = 34 + PIN_STEP + PIN_R + 5;

private boolean logoOn;

    private int spaceInk;

MaterialView(Context c, Theme theme) {
        super(c);
        th = theme;
        den = c.getResources().getDisplayMetrics().density;
        for (int i = 0; i < MAXP; i++) {
            final int s = i; psug[i] = -1;
            lp[i] = new Runnable() { @Override public void run() { longPress(s); } };
        }
        pStroke.setStyle(Paint.Style.STROKE); pStroke.setStrokeWidth(d(1.8f));
        pStroke.setStrokeCap(Paint.Cap.ROUND); pStroke.setStrokeJoin(Paint.Join.ROUND);
        pTrail.setStyle(Paint.Style.STROKE); pTrail.setStrokeCap(Paint.Cap.ROUND); pTrail.setStrokeJoin(Paint.Join.ROUND);
        setup(pLetter, 22); setup(pMid, 15); setup(pSug, 17); setup(pPop, 32);
        offLetter = off(pLetter); offMid = off(pMid); offSug = off(pSug); offPop = off(pPop);
    }

    @Override public void setLogo(boolean on) { if (logoOn != on) { logoOn = on; invalidate(); } }

    private float hsEff() { return hs * (numpad != 0 && numRow ? 1.25f : 1f); }

    @Override public void setRound(int v) { if (round != v) { round = v; build(); invalidate(); } }
    @Override public int[] strip() { return new int[]{(int) sx0(), (int) (W - sx1()), (int) stripBottom()}; }
    @Override public void themeChanged() { invalidate(); }

void build() {
        if (W == 0) return;
        ArrayList<Key> L = new ArrayList<>(48);
        float pad = d(PAD), gx = d(GAP), full = W - 2 * pad, top = d(showWords ? STRIP : 6);
        float pitch = d(PITCH) * hsEff(), kh = pitch - d(9), vg = (pitch - kh) / 2f;
        float[] y = new float[5];
        for (int i = 0; i < 5; i++) y[i] = top + (i - (numRow ? 0 : 1)) * pitch + vg;

        float[] ys = new float[4];
        for (int i = 0; i < 4; i++) ys[i] = top + i * pitch + vg;
        int npm = numpad;
        if (npm != 0) {
            KeyPlan np = KeyPlan.numpad(npm);
            float gp = d(10), nw = tablet ? Math.min(full, np.total * 1.45f * kh + (np.total - 1f) * gp) : full;
            buildFromPlan(L, np, (W - nw) / 2f, nw, gp, ys, 0, kh, 0);
            finishKeys(L, gx);
            letters = "";
            return;
        }
        if (tablet) {
            buildFromPlan(L, KeyPlan.tablet(lay, numRow, page), pad, full, gx, y, numRow ? 0 : 1, kh, numRow ? 0 : 1);
            finishKeys(L, gx);
            return;
        }

        if (page != 0) {
            buildFromPlan(L, KeyPlan.symbols(lay, page, numRow), pad, full, gx, numRow ? y : ys, 0, kh, 0);
            finishKeys(L, gx);
            letters = "";
            return;
        }

        float kwn = (full - 9 * gx) / 10f;
        if (numRow) row(L, "1234567890", pad, y[0], kwn, kh, gx, false, 0);

        if (page == 0) {
            final String r1 = lay.r1, r2 = lay.r2, r3 = lay.r3;
            final int cols = lay.cols;
            float kw = (full - (cols - 1) * gx) / cols;
            float w1 = r1.length() * kw + (r1.length() - 1) * gx;
            row(L, r1, r1.length() == cols ? pad : (W - w1) / 2f, y[1], kw, kh, gx, true, 1);
            float w2 = r2.length() * kw + (r2.length() - 1) * gx;
            row(L, r2, (W - w2) / 2f, y[2], kw, kh, gx, true, 2);
            float w3 = r3.length() * kw + (r3.length() - 1) * gx, rem = full - w3;
            float sw = Math.min(1.5f * kw, (rem - 2 * gx) / 2f), side = (rem - 2 * sw) / 2f;
            Key sh = new Key(T_SHIFT, null, null, 0, 3);
            add(L, sh, pad, y[3], sw, kh); sh.rad = kh * 0.5f;
            row(L, r3, pad + sw + side, y[3], kw, kh, gx, true, 3);
            Key bk = new Key(T_BACK, null, null, 0, 3);
            add(L, bk, W - pad - sw, y[3], sw, kh); bk.rad = kh * 0.5f;
        }

        float[] w;
        int[] types;
        if (bb()) {
            w = new float[]{105f, 400f, 60f, 97f};
            types = new int[]{T_PAGE, T_SPACE, T_PUNCT, T_ENTER};
        } else if (showWords) {
            w = langKey ? new float[]{105f, 60f, 60f, 280f, 60f, 97f} : new float[]{105f, 60f, 340f, 60f, 97f};
            types = langKey ? new int[]{T_PAGE, T_EMOJI, T_LANG, T_SPACE, T_PUNCT, T_ENTER} : new int[]{T_PAGE, T_EMOJI, T_SPACE, T_PUNCT, T_ENTER};
        } else {
            w = langKey ? new float[]{105f, 60f, 60f, 60f, 220f, 60f, 97f} : new float[]{105f, 60f, 60f, 280f, 60f, 97f};
            types = langKey ? new int[]{T_PAGE, T_EMOJI, T_LANG, T_MIC, T_SPACE, T_PUNCT, T_ENTER} : new int[]{T_PAGE, T_EMOJI, T_MIC, T_SPACE, T_PUNCT, T_ENTER};
        }
        if (!micOn) for (int i = 0; i < types.length; i++) if (types[i] == T_MIC) {
            float[] w2 = new float[w.length - 1]; int[] t2 = new int[w.length - 1];
            for (int j = 0, q = 0; j < w.length; j++) { if (j == i) continue; w2[q] = w[j]; t2[q++] = types[j]; }
            for (int j = 0; j < t2.length; j++) if (t2[j] == T_SPACE) w2[j] += w[i];
            w = w2; types = t2; break;
        }
        BottomRow br = BottomRow.arrange(types, w, punctBeforeComma ? BottomRow.LEFT_OF_COMMA : punctLeft ? BottomRow.RIGHT_OF_COMMA : BottomRow.NORMAL, commaKey);
        types = br.types; w = br.weights;
        float tot = 0, x = pad, c123 = 0, cEn = 0;
        for (float v : w) tot += v;
        float avail = full - (w.length - 1) * gx;
        for (int i = 0; i < w.length; i++) {
            float wi = avail * w[i] / tot;
            Key k = types[i] == T_PAGE ? new Key(T_PAGE, page == 0 ? "?123" : "ABC", null, page == 0 ? 1 : 0, 4)
                    : types[i] == T_PUNCT ? new Key(T_PUNCT, ".", PUNCT_MENU, 0, 4) : new Key(types[i], null, null, 0, 4);
            add(L, k, x, y[4], wi, kh);
            k.rad = types[i] == T_PUNCT ? kh * 0.34f : kh * 0.5f;
            if (types[i] == T_PAGE) c123 = x + wi / 2f;
            if (types[i] == T_ENTER) cEn = x + wi / 2f;
            x += wi + gx;
        }
        if (bb()) {
            float it = y[4] + kh + d(5), ib = H - d(3), hw = d(28);
            float cA = swapIcons ? cEn : c123, cB = swapIcons ? c123 : cEn;
            if (langKey) {
                float h2 = d(23), off = d(25);
                add(L, new Key(T_EMOJI, null, null, 0, 5), cA - off - h2, it, 2 * h2, ib - it);
                add(L, new Key(T_LANG, null, null, 0, 5), cA + off - h2, it, 2 * h2, ib - it);
            } else add(L, new Key(T_EMOJI, null, null, 0, 5), cA - hw, it, 2 * hw, ib - it);
            if (micOn && (micPos != 0 || !showWords)) add(L, new Key(T_MIC, null, null, 0, 5), cB - hw, it, 2 * hw, ib - it);
        }

        finishKeys(L, gx);
    }

@Override protected void onMeasure(int ws, int hSpec) {
        int w = MeasureSpec.getSize(ws);
        if (w == 0) w = getResources().getDisplayMetrics().widthPixels;
        setMeasuredDimension(w, heightFor(hs, botPad));
    }

    /** Height of the board at a given key scale and bottom padding. Linear in the scale. */
    @Override public int heightFor(float scale, int padDp) {
        float content = d(showWords ? STRIP : 6) + d((numRow ? PITCH : 0) + 4 * PITCH) * scale;
        // The bottom key row ends d(4.5) above the content height. Without the bottom icon bar the
        // panel edge sits 1dp under that row, so the keys are flush with the keyboard instead of
        // floating 6.5dp above it. With the bar the icons own the space below the keys.
        float tail = bb() ? d(BAR) : -d(3.5f);
        return Math.round(content + tail + d(padDp));
    }

void draw0(Canvas c) {
        long now = SystemClock.uptimeMillis();
        slowTick = false;
        boolean anim = tick(now);
        float rad = d(Ui.panelR);
        pFill.setColor(th.panelTop);
        c.drawRoundRect(0, 0, W, H + rad, rad, rad, pFill);
        drawStrip(c);
        float pe = Anim.ease(pageP);
        boolean sa = Math.abs(spP - (split ? 1f : 0f)) > 0.002f && numpad == 0;
        if (sa) splitFrame(true);
        for (Key k : keys) drawKey(c, k, pe, now);
        if (sa) splitFrame(false);
        drawPops(c);
        if (menuP > 0f) drawMenu(c);
        if (clearSlot >= 0) drawClearArc(c, now);
        long trNow = SystemClock.uptimeMillis();
        if (lineOn && Trail.live(trT, gn, trNow)) drawTrail(c, trNow);
        if (anim) postInvalidateOnAnimation(); else if (slowTick) invalidateSlow();
    }

    private void drawStrip(Canvas c) {
        if (!showWords) return;
        float cy = d(STRIP) / 2f + d(1), sp = Anim.ease(sugP), u = den;
        float bx = menuSwap ? W - d(27) : d(27);
        if (toolsP < 1f) Icons.apps(c, pFill, rf, bx, cy, u, Theme.fade(th.text, 1f - toolsP));
        if (toolsP > 0f) Icons.chevron(c, path, pStroke, bx, cy, u, Theme.fade(th.text, toolsP));

        // Edge slot first, inner slot one step towards the suggestions; clipright decides
        // which of the two pinned icons takes the edge.
        float ex = menuSwap ? d(34) : W - d(34);
        float in = ex + (menuSwap ? d(PIN_STEP) : -d(PIN_STEP));
        float micCx = ex, clipCx = ex;
        if (bothPinned()) { if (clipSwap()) { clipCx = ex; micCx = in; } else { micCx = ex; clipCx = in; } }
        if (idleRow()) {
            // Idle row: mic, app circles, clipboard on the shared 44 dp grid. The mic and
            // clipboard glide in from their usual pinned slots as the apps arrive.
            float gp = appEase();
            if (micSlot()) {
                float mcx = micCx + (slotCx(0) - micCx) * gp;
                if (listening) {
                    float ph = (SystemClock.uptimeMillis() % 1100) / 1100f;
                    pFill.setColor(Theme.fade(th.accent, 0.35f * (1f - ph))); c.drawCircle(mcx, cy, d(PIN_R) + d(9) * ph, pFill);
                    setMicBox(mcx, cy, d(30));
                }
                pFill.setColor(listening ? th.accent : th.key);
                c.drawCircle(mcx, cy, d(PIN_R), pFill);
                int mc = listening ? th.onAccent : th.text;
                Icons.mic(c, pStroke, rf, mcx - d(1.5f), cy + d(1), u * 0.9f, mc);
                Icons.sparkle(c, path, pFill, mcx + d(9), cy - d(8), d(4.2f), mc);
            }
            drawApps(c, cy);
            if (clipSlot()) {
                float ccx = clipCx + (slotCx(slotCount() - 1) - clipCx) * gp;
                pFill.setColor(th.key);
                c.drawCircle(ccx, cy, d(PIN_R), pFill);
                Icons.clip(c, pStroke, rf, ccx, cy, u * 1.05f, th.text);
            }
            return;
        }
        if (clipTop() || micInMenu()) {
            pFill.setColor(th.key);
            c.drawCircle(clipCx, cy, d(PIN_R), pFill);
            Icons.clip(c, pStroke, rf, clipCx, cy, u * 1.05f, th.text);
        }
        if (micTop() && !micInMenu()) {
            if (listening) {
                float ph = (SystemClock.uptimeMillis() % 1100) / 1100f;
                pFill.setColor(Theme.fade(th.accent, 0.35f * (1f - ph))); c.drawCircle(micCx, cy, d(PIN_R) + d(9) * ph, pFill);
                setMicBox(micCx, cy, d(30));
            }
            pFill.setColor(listening ? th.accent : th.key);
            c.drawCircle(micCx, cy, d(PIN_R), pFill);
            int mc = listening ? th.onAccent : th.text;
            Icons.mic(c, pStroke, rf, micCx - d(1.5f), cy + d(1), u * 0.9f, mc);
            Icons.sparkle(c, path, pFill, micCx + d(9), cy - d(8), d(4.2f), mc);
        }

        float x0 = sx0(), x1 = sx1();
        if (toolsP > 0f) MenuBar.draw(c, pStroke, pFill, rf, x0, x1, cy, u, th.text, th.accent, onP, spP, toolsP, menuPressed(), micInMenu(), listening);
        if (toolsP >= 1f || stripHidden) return;
        sp *= 1f - toolsP;
        if (clipText != null) {
            float l = x0, r = x1;
            pFill.setColor(Theme.fade(th.key, sp));
            c.drawRoundRect(l, cy - d(17), r, cy + d(17), d(17), d(17), pFill);
            if (clipImg != null) drawThumb(c, l + d(20), cy, sp); else Icons.clip(c, pStroke, rf, l + d(20), cy, u, Theme.fade(th.muted, sp));
            Icons.cross(c, pStroke, r - d(20), cy, u, Theme.fade(th.muted, sp));
            if (clipDisp == null) {
                String s = clipText.replace('\n', ' ');
                float maxW = r - l - d(80);
                if (pSug.measureText(s) > maxW) { int n = pSug.breakText(s, true, maxW - d(10), null); s = s.substring(0, Math.max(1, n - 1)) + "…"; }
                clipDisp = s;
            }
            txt(c, clipDisp, (l + r) / 2f, cy, pSug, offSug, Theme.fade(th.text, sp));
            return;
        }
        if (undoLabel != null) {
            float tw = pSug.measureText(undoLabel), pw = Math.min(x1 - x0, tw + d(66)), m = (x0 + x1) / 2f, pl = m - pw / 2f, pr = m + pw / 2f;
            pFill.setColor(Theme.fade(th.key, sp));
            c.drawRoundRect(pl, cy - d(17), pr, cy + d(17), d(17), d(17), pFill);
            Icons.undo(c, path, pStroke, pl + d(25), cy, u * 0.95f, Theme.fade(th.accent, sp), undoRedo);
            txt(c, undoLabel, pl + d(41) + tw / 2f, cy, pSug, offSug, Theme.fade(th.text, sp));
            return;
        }
        fitSug(pSug, x0, x1, d(14));
        for (int i = 0; i < 3; i++) {
            String s = sug[i];
            if (s == null || s.isEmpty()) continue;
            float cx = (sugE[i] + sugE[i + 1]) / 2f;
            float sz = pSug.getTextSize(), k = sugK[i];
            if (k < 1f) pSug.setTextSize(sz * k);
            txt(c, sugDisp[i], cx, cy + (1f - sp) * d(3), pSug, offSug * k, Theme.fade(th.text, sp));
            pSug.setTextSize(sz);
        }
        if (toolsP >= 0.34f) return;
        pFill.setColor(Theme.fade(th.div, 1f - toolsP * 3f));
        for (int i = 1; i < 3; i++) { float x = sugE[i]; c.drawRect(x - d(0.5f), cy - d(10), x + d(0.5f), cy + d(10), pFill); }
    }

    private void drawKey(Canvas c, Key k, float pe, long now) {
        if (pe <= 0.01f) return;
        float u = uu(), cx = (k.l + k.r) / 2f, cy = (k.t + k.b) / 2f;
        int base, down;
        boolean accent = k.type == T_ENTER && numpad == 0 && !(tablet && enterLabel == null);
        if (accent) { base = th.accent; down = Theme.mix(th.accent, th.onAccent, 0.2f); }
        else if (k.type == T_CHAR || k.type == T_SPACE || (!tablet && (k.type == T_EMOJI || k.type == T_LANG)) || k.type == T_MIC || (!tablet && k.type == T_SHIFT && shift != 0)) { base = th.key; down = th.keyDown; }
        else { base = th.spec; down = th.specDown; }
        int nk = neonKind(k), nc = nk < 0 ? 0 : Theme.neon(nk);
        boolean sg = nc != 0 && Theme.sign;
        int bc = borderOf(nk, nc), onN = nc == 0 ? 0 : (sg ? nc : Theme.onColor(nc));
        if (nc != 0) { base = sg ? signBody(nc) : nc; down = Theme.mix(nc, Color.BLACK, sg ? 0.7f : 0.3f); }
        float dy = (1f - pe) * d(4), sq = Shape.squeeze(round), kw2 = k.r - k.l, kh2 = k.b - k.t;
        float ix = kw2 > kh2 && kw2 <= 1.6f * kh2 ? (kw2 - kh2) * sq / 2f : 0f, iy = kh2 > kw2 ? (kh2 - kw2) * sq / 2f : 0f;
        float fb = ((keyBg || accent || nc != 0) && k.row != 5) ? pe : pe * k.p;
        if (fb > 0.01f) {
            pFill.setColor(Theme.fade(Theme.mix(base, down, k.p), fb));
            c.drawRoundRect(k.l + ix, k.t + dy + iy, k.r - ix, k.b + dy - iy, k.rad, k.rad, pFill);
        }
        if (nc != 0 || bc != 0) keyFx(c, pStroke, k.l + ix, k.t + dy + iy, k.r - ix, k.b + dy - iy, k.rad, nc, bc, k.row != 5 ? pe : pe * k.p);
        int tc = Theme.fade(nc != 0 ? onN : th.keyText, pe);
        if (nc == 0) tc = labelInk(k, tc, pe);
        if (dy != 0f) { c.save(); c.translate(0, dy); }
                if (sg && Theme.glow > 0) { float gr = d(6f * Theme.glow / 100f); pLetter.setShadowLayer(gr, 0, 0, Theme.fade(nc, 0.9f)); pMid.setShadowLayer(gr, 0, 0, Theme.fade(nc, 0.9f)); }
        switch (k.type) {
            case T_CHAR:
                drawLetter(c, pLetter, k, cx, cy, tc, Theme.fade(th.keyMuted, 0.85f * pe));
                break;
            case T_PAGE: txt(c, k.label, cx, cy, pMid, offMid, tc); break;
            case T_PUNCT: txt(c, k.label != null ? k.label : ".", cx, cy, pLetter, offLetter, tc); break;
            case T_SHIFT: Icons.shift(c, path, pFill, pStroke, cx, cy, u, shift, tc); break;
            case T_BACK: Icons.back(c, path, pStroke, cx, cy, u, tc); break;
            case T_EMOJI:
                if (commaKey && page == 0) txt(c, ",", cx, cy, pLetter, offLetter, tc);
                else if (globeMode) Icons.globe(c, pStroke, cx, cy, u * 0.9f, tc); else Icons.smiley(c, pFill, pStroke, rf, cx, cy, u * 0.9f, tc);
                break;
            case T_MIC: Icons.mic(c, pStroke, rf, cx, cy, u, listening ? th.accent : tc); break;
            case T_ENTER:
                if (numpad != 0) Icons.check(c, path, pStroke, cx, cy, u, Theme.fade(th.keyText, pe));
                else Icons.enter(c, path, pStroke, cx, cy, u, Theme.fade(nc != 0 ? onN : (accent ? th.onAccent : th.keyText), pe));
                break;
            case T_LANG: Icons.globe(c, pStroke, cx, cy, u * 0.9f, tc); break;
            case T_HIDE: Icons.chevronDown(c, path, pStroke, cx, cy, u * 0.8f, tc); break;
            case T_TAB: Icons.tab(c, pStroke, cx, cy, u, tc); break;
            case T_CAPS: Icons.caps(c, pStroke, cx, cy, u, shift == 2 ? th.accent : tc); break;
            case T_LEFT: Icons.triangle(c, path, pFill, cx, cy, u, true, tc); break;
            case T_RIGHT: Icons.triangle(c, path, pFill, cx, cy, u, false, tc); break;
            case T_SPACE: {
                if (incoActive) Icons.incognito(c, pStroke, k.l + d(24), cy, u * 0.8f, Theme.fade(th.keyMuted, pe));
                spaceInk = nc != 0 ? onN : th.keyMuted;
                if (!logoOn) { txt(c, lay.name, cx, cy, pMid, offMid, Theme.fade(spaceInk, pe)); break; }
                float la = spaceLabelAlpha(now);
                if (la < 1f) Icons.logo(c, path, pStroke, pFill, cx, cy, u, Theme.fade(th.keyMuted, pe * (1f - la)));
                drawSpaceLabel(c, cx, cy, pe, now);
                break;
            }
            default: break;
        }
        if (sg) { pLetter.clearShadowLayer(); pMid.clearShadowLayer(); }
        if (dy != 0f) c.restore();
    }

    private float spaceLabelAlpha(long now) {
        if (langT == 0) return 0f;
        float t = now - langT;
        return t < 150f ? t / 150f : (t > 850f ? Math.max(0f, 1f - (t - 850f) / 250f) : 1f);
    }

    private void drawSpaceLabel(Canvas c, float cx, float cy, float fa, long now) {
        float a = spaceLabelAlpha(now);
        if (a <= 0f) return;
        txt(c, lay.name, cx, cy, pMid, offMid, Theme.fade(spaceInk, fa * a));
    }

    @Override void drawPopup(Canvas c, Key k, String text, float p) {
        p = Anim.ease(Math.min(1f, p));
        float a = Math.min(1f, p * 1.6f), sc = 0.88f + 0.12f * p, cx = (k.l + k.r) / 2f;
        float bw = Math.max(k.r - k.l + d(16), d(48)), bh = d(52), rr = d(14);
        float l = Math.max(d(2), Math.min(cx - bw / 2f, W - d(2) - bw)), b = k.t - d(6), t = b - bh;
        c.save(); c.scale(sc, sc, cx, k.t);
        pFill.setColor(Theme.fade(Color.argb(60, 0, 0, 0), a)); c.drawRoundRect(l, t + d(2), l + bw, b + d(2), rr, rr, pFill);
        pFill.setColor(Theme.fade(th.pop, a)); c.drawRoundRect(l, t, l + bw, b, rr, rr, pFill);
        txt(c, text, l + bw / 2f, (t + b) / 2f, pPop, offPop, Theme.fade(th.keyText, a));
        c.restore();
    }

    private void drawMenu(Canvas c) {
        final boolean open = menuOn;
        float bp = MenuFx.body(menuP, open), sc = 0.5f + 0.5f * bp, a = Math.min(1f, menuP * 2.4f), rr = d(14);
        float px = Math.max(menuL, Math.min(menuR, menuAx));
        c.save(); c.scale(sc, sc, px, menuB + d(8));
        pFill.setColor(Theme.fade(Color.argb(60, 0, 0, 0), a)); c.drawRoundRect(menuL, menuT + d(1 + 2 * bp), menuR, menuB + d(1 + 2 * bp), rr, rr, pFill);
        pFill.setColor(Theme.fade(th.pop, a)); c.drawRoundRect(menuL, menuT, menuR, menuB, rr, rr, pFill);
        if (menuSel >= 0 && menuSel < menuItems.length) {
            pFill.setColor(Theme.fade(th.accent, a * Math.min(1f, MenuFx.item(menuP, open, 0) * 2f)));
            c.drawCircle(fx.hx, fx.hy, (Math.min(menuCell, menuCellH) / 2f - d(3)) * fx.hlScale(), pFill);
        }
        for (int j = 0; j < menuItems.length; j++) {
            float ip = MenuFx.item(menuP, open, j % menuCols + j / menuCols);
            if (ip <= 0f) continue;
            float cx = menuR - (j % menuCols + 0.5f) * menuCell, cy = menuB - (j / menuCols + 0.5f) * menuCellH;
            boolean on = j == menuSel;
            float gs = (0.35f + 0.65f * Anim.back(ip)) * (on ? 1.12f : 1f), ga = a * Math.min(1f, ip * 1.8f);
            c.save(); c.scale(gs, gs, cx, cy);
            txt(c, menuItems[j], cx, cy, pLetter, offLetter, Theme.fade(on ? th.onAccent : th.keyText, ga));
            c.restore();
        }
        c.restore();
    }

    private void drawTrail(Canvas c, long now) {
        if (!Trail.ribbon(trail, trX, trY, trT, gn, now, d(10))) return;
        pFill.setColor(Theme.fade(th.accent, 0.92f));
        c.drawPath(trail, pFill);
        c.drawCircle(trX[gn - 1], trY[gn - 1], d(5) * (1f - (now - trT[gn - 1]) / (float) Trail.LIFE), pFill);
    }

@Override float letterPt() { return 22f; }

    @Override float edge() { return d(PAD); }

    @Override float stripBottomY() { return stripBottom(); }

    @Override float popRise() { return d(60); }

    @Override float pressOutMs() { return 140f; }

    @Override float pageMs() { return 160f; }

    @Override float sugMs() { return 130f; }

    @Override float langMs() { return 1100f; }

    @Override void keyAdded(Key k, float w, float hh) { k.rad = Math.min(hh * 0.36f, w * 0.5f); }

    @Override void planAdded(Key k, KeyPlan plan, KeyPlan.Spec sp, float w, float hh) {
        k.rad = (plan.pill || sp.kind == KeyPlan.ENTER || (sp.kind == KeyPlan.PAGE && sp.target == 0)) ? hh * 0.5f : Math.min(hh * 0.36f, w * 0.5f);
    }

    @Override int stripZoneAt(float x) { return zone(x); }

    @Override Key hitAt(float x, float y) { return y < stripBottom() ? null : hit(x, y); }

    @Override Key hitKey(float x, float y) { return hit(x, y); }

    @Override boolean letterRow(Key k) { return k.row >= 1; }

    @Override int hintRow() { return 1; }

    @Override void onKeysReady() {
        for (Key rk : keys) rk.rad = Shape.radius(rk.rad, Math.min(rk.r - rk.l, rk.b - rk.t) * 0.5f, round);
    }

    @Override float chipTapX() { return sx1() - d(46); }

    @Override boolean popKeyOk(Key k) { return true; }

    @Override float popFrom() { return 0f; }

    @Override float popOutMs() { return 1f; }

    float sx0() { return menuSwap ? (bothPinned() ? d(PIN_EDGE_BOTH) : (micTop() || clipTop() ? d(58) : d(8))) : d(56); }

    /** First idle-row slot: next to the menu button, or the old pinned edge slot when swapped. */
    @Override float rowStartCx() { return menuSwap ? d(34) : d(54) + d(6) + d(PIN_R); }

    float sx1() { return menuSwap ? W - d(56) : (bothPinned() ? W - d(PIN_EDGE_BOTH) : (micTop() || clipTop() ? W - d(58) : W - d(8))); }

    private float stripBottom() { return showWords ? d(STRIP) : 0f; }

    private Key hit(float x, float y) {
        float hx = d(GAP) / 2f, hy = d(4), bd = Float.MAX_VALUE;
        Key best = null;
        for (Key k : keys) {
            if (x >= k.l - hx && x < k.r + hx && y >= k.t - hy && y < k.b + hy) return k;
            float dx = x < k.l ? k.l - x : (x > k.r ? x - k.r : 0), dy = y < k.t ? k.t - y : (y > k.b ? y - k.b : 0);
            float dd = dx * dx + dy * dy;
            if (dd < bd) { bd = dd; best = k; }
        }
        return (numpad != 0 && tablet) || (split && Math.abs(x - W / 2f) < Split.GAP * (W - 2 * d(PAD)) / 2f) ? null : best;
    }

    @SuppressWarnings("deprecation")

private int zone(float x) {
        if (menuSwap ? x > W - d(54) : x < d(54)) return 10;
        int az = appZoneAt(x);
        if (az >= 0) return az;
        if (bothPinned()) {
            if (menuSwap ? x < d(34 + PIN_STEP + PIN_R) : x > W - d(34 + PIN_STEP + PIN_R)) return menuSwap ? (x < d(34 + PIN_STEP / 2) ? 11 : 12) : (x > W - d(34 + PIN_STEP / 2) ? 11 : 12);
        } else if ((micTop() || clipTop()) && (menuSwap ? x < d(62) : x > W - d(62))) return 11;
        if (!showWords) return -1;
        if (toolsOpen) { int h = MenuBar.hit(x, sx0(), sx1()); return h < 0 ? -1 : 20 + h; }
        return sugAt(x, sx0(), sx1());
    }
}
