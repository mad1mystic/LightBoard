package com.mysticlight.keyboard;

final class SwipeDecoder {
    private static final int N = 24, K = 32, BAND = 3;
    private static final float WEND = 2.4f, WF = 0.34f;
    private static final float CW = 0.6f, KW = 0.25f;
    private final float[] ux = new float[N], uy = new float[N], tx = new float[N], ty = new float[N];
    private final float[] wx = new float[32], wy = new float[32], poolS = new float[K], poolG = new float[K];
    private final int[] poolI = new int[K], poolF = new int[K];
    private final String[] poolW = new String[K], ownW = new String[300];
    private final int[] ownC = new int[300];
    private final boolean[] fOk = new boolean[64], lOk = new boolean[64];
    private static final int HM = 128;
    private final char[] hk = new char[HM];
    private final short[] hv = new short[HM];
    private final float[] dtw0 = new float[N + 1], dtw1 = new float[N + 1];
    private int poolN;
    private float pitch;
    private Learner learner;

    private volatile String prev;
    private volatile boolean contr;
    private volatile float bx, by;
    private float[] sx = new float[256], sy = new float[256];

    void setContractions(boolean on) { contr = on; }

    void setBias(float x, float y) { bx = x; by = y; }

    void setLearner(Learner l) { learner = l; }

    void setPrev(String p) { prev = p; }

    private int mapGet(char c) {
        int i = (c * 31 + (c >>> 7)) & (HM - 1);
        while (hv[i] != 0) { if (hk[i] == c) return hv[i] - 1; i = (i + 1) & (HM - 1); }
        return -1;
    }

    private void mapPut(char c, int v) {
        int i = (c * 31 + (c >>> 7)) & (HM - 1);
        while (hv[i] != 0 && hk[i] != c) i = (i + 1) & (HM - 1);
        hk[i] = c; hv[i] = (short) (v + 1);
    }

    private final int[] aKey = new int[256];
    private Lexicon curLex;

    private int kc(char c) {
        int k = mapGet(c);
        if (k >= 0 || curLex == null) return k;
        int b = curLex.foldOfChar(c);
        return b > 0 ? mapGet(curLex.alpha[b]) : -1;
    }

    int decode(boolean ru, Lexicon lex, String letters, float[] lcx, float[] lcy, float pitch,
               float[] px, float[] py, int n, String[] out) {
        return decode(ru, lex, letters, lcx, lcy, pitch, px, py, null, n, out);
    }

    int decode(boolean ru, Lexicon lex, String letters, float[] lcx, float[] lcy, float pitch,
               float[] px, float[] py, long[] pt, int n, String[] out) {
        int nl = letters.length();
        if (lex == null || lex.n == 0 || n < 2 || nl == 0 || pitch <= 0) return 0;
        this.pitch = pitch;
        if (bx != 0f || by != 0f) {
            if (sx.length < n) { sx = new float[n]; sy = new float[n]; }
            for (int i = 0; i < n; i++) { sx[i] = px[i] - bx; sy[i] = py[i] - by; }
            px = sx; py = sy;
        }
        float plen = 0;
        for (int i = 1; i < n; i++) plen += dist(px[i] - px[i - 1], py[i] - py[i - 1]);
        if (plen < pitch * 0.7f) return 0;
        resample(px, py, n, ux, uy);
        findDwell(px, py, pt, n, plen);

        java.util.Arrays.fill(hv, (short) 0);
        for (int i = 0; i < nl; i++) mapPut(letters.charAt(i), i);
        curLex = lex;
        final char[] al = lex.alpha;
        for (int i = 1; i < al.length && i < 256; i++) {
            int k = mapGet(al[i]);
            if (k < 0) { int b = lex.foldOf(i); if (b > 0) k = mapGet(al[b]); }
            aKey[i] = k;
        }
        final boolean[] okF = fOk, okL = lOk;
        for (int attempt = 0; attempt < 2; attempt++) {
        float r = pitch * (attempt == 0 ? 1.1f : 1.6f);
        for (int i = 0; i < nl; i++) {
            okF[i] = dist(lcx[i] - px[0], lcy[i] - py[0]) <= r;
            okL[i] = dist(lcx[i] - px[n - 1], lcy[i] - py[n - 1]) <= r;
        }

        poolN = 0;
        int[] off = lex.off;
        for (int fi = 0; fi < nl; fi++) {
            if (!okF[fi]) continue;
            for (int ai = 1; ai < al.length && ai < 256; ai++) {
                if (aKey[ai] != fi) continue;
                char c = al[ai];
                int lo = lex.lowerBound(String.valueOf(c)), hi = lex.lowerBound(String.valueOf((char) (c + 1)));
                for (int wi = lo; wi < hi; wi++) {
                    int s = off[wi], e = off[wi + 1], L = e - s;
                    if (L < 2 || L > 24) continue;
                    int li = aKey[lex.ci(e - 1)];
                    if (li < 0 || !okL[li]) continue;
                    int m = 0, pk = -1;
                    boolean bad = false;
                    for (int i = s; i < e; i++) {
                        int k = aKey[lex.ci(i)];
                        if (k < 0) { if (LexBuilder.joiner(lex.at(i))) continue; bad = true; break; }
                        if (k == pk) continue;
                        wx[m] = lcx[k]; wy[m] = lcy[k]; m++; pk = k;
                    }
                    if (bad || m < 2) continue;
                    float g = geo(m, plen);
                    if (g >= 0f) push(g, wi, null, lex.freq[wi] & 0xFF);
                }
            }
        }
        if (learner != null) {
            int xn = learner.swipeOwn(ownW, ownC);
            for (int q = 0; q < xn; q++) {
                String w = ownW[q];
                int L = w.length();
                if (L < 2 || L > 24 || lex.contains(w)) continue;
                int fi = kc(w.charAt(0)), li = kc(w.charAt(L - 1));
                if (fi < 0 || li < 0 || !okF[fi] || !okL[li]) continue;
                int m = fill(w, lcx, lcy);
                if (m < 2) continue;
                float g = geo(m, plen);
                if (g >= 0f) push(g, -1, w, 110 + Math.min(80, 8 * ownC[q]));
            }
        }
        if (contr) {
            for (String ck : Lexicon.CTR_K) {
                if (lex.find(ck) >= 0) continue;
                int fi = mapGet(ck.charAt(0)), li = mapGet(ck.charAt(ck.length() - 1));
                if (fi < 0 || li < 0 || !okF[fi] || !okL[li]) continue;
                int m = fill(ck, lcx, lcy);
                if (m < 2) continue;
                float g = geo(m, plen);
                if (g >= 0f) push(g, -1, ck, 200);
            }
        }
        if (poolN >= 3) break;
        }

        for (int i = 0; i < poolN; i++) {
            String w = poolW[i] != null ? poolW[i] : lex.word(poolI[i]);
            poolW[i] = w;
            int m = fill(w, lcx, lcy);
            float s = poolG[i];
            if (m >= 2) {
                resample(wx, wy, m, tx, ty);
                s = elastic() / pitch;
            }
            if (m >= 2) s += CW * coverage(m) + KW * corners(m);
            if (m >= 2 && dwN > 0) s += DW * dwell(m);
            int fq = poolF[i];
            s += (m <= 2 ? 1.57f : 1f) * WF * (255 - fq) / 232f;
            if (learner != null) {
                int cnt = learner.count(w);
                if (cnt > 0) s -= Math.min(0.15f, 0.045f * (float) (Math.log(1 + cnt) / Math.log(2)));
                String pv = prev;
                int pc = pv == null ? 0 : learner.pairCount(pv, w);
                if (pc >= 2) s -= Math.min(0.12f, 0.04f * (float) (Math.log(pc) / Math.log(2) + 1d));
            }
            poolS[i] = s;
        }
        int found = 0;
        for (; found < out.length && found < poolN; found++) {
            int bi = found;
            for (int i = found + 1; i < poolN; i++) if (poolS[i] < poolS[bi]) bi = i;
            String w = poolW[bi]; float sc = poolS[bi];
            poolW[bi] = poolW[found]; poolS[bi] = poolS[found];
            poolW[found] = w; poolS[found] = sc;
            String ct = contr ? Lexicon.contraction(w) : null;
            out[found] = ct != null ? ct : w;
        }
        return found;
    }

    private static final int DW_MAX = 6;
    private static final float DW = 0.25f;
    private final float[] dwX = new float[DW_MAX], dwY = new float[DW_MAX], spd = new float[512], cum = new float[512];
    private int dwN;

    private void findDwell(float[] px, float[] py, long[] pt, int n, float plen) {
        dwN = 0;
        if (pt == null || n < 6 || n > spd.length) return;
        long total = pt[n - 1] - pt[0];
        if (total < 250L) return;
        float thr = 0.4f * plen / total;
        cum[0] = 0f;
        for (int i = 1; i < n; i++) cum[i] = cum[i - 1] + dist(px[i] - px[i - 1], py[i] - py[i - 1]);
        for (int i = 1; i < n - 1; i++) {
            long dt = pt[i + 1] - pt[i - 1];
            spd[i] = (cum[i + 1] - cum[i - 1]) / (dt < 1L ? 1L : dt);
        }
        int i = 1;
        while (i < n - 1 && dwN < DW_MAX) {
            if (spd[i] >= thr) { i++; continue; }
            int st = i, best = i;
            while (i < n - 1 && spd[i] < thr) { if (spd[i] < spd[best]) best = i; i++; }
            if (pt[i] - pt[st - 1] < 70L) continue;
            if (cum[best] < 0.1f * plen || cum[best] > 0.9f * plen) continue;
            if (dwN > 0 && dist(px[best] - dwX[dwN - 1], py[best] - dwY[dwN - 1]) < 0.8f * pitch) continue;
            dwX[dwN] = px[best]; dwY[dwN] = py[best]; dwN++;
        }
    }

    private float dwell(int m) {
        float tot = 0;
        for (int d = 0; d < dwN; d++) {
            float best = 1e9f;
            for (int k = 0; k < m; k++) { float q = Anim.sq(wx[k] - dwX[d]) + Anim.sq(wy[k] - dwY[d]); if (q < best) best = q; }
            float e = (float) Math.sqrt(best) / pitch - 0.6f;
            if (e > 0) tot += Math.min(e, 1.5f);
        }
        return tot / dwN;
    }

    private float coverage(int m) {
        float tot = 0;
        for (int k = 0; k < m; k++) {
            float best = 1e9f;
            for (int j = 0; j < N; j++) { float d = Anim.sq(wx[k] - ux[j]) + Anim.sq(wy[k] - uy[j]); if (d < best) best = d; }
            float d = (float) Math.sqrt(best) / pitch - 0.45f;
            if (d > 0) tot += d;
        }
        return tot / m;
    }

    private float corners(int m) {
        float tot = 0; int c = 0;
        for (int j = 2; j < N - 2; j++) {
            float ax = ux[j] - ux[j - 2], ay = uy[j] - uy[j - 2], bx = ux[j + 2] - ux[j], by = uy[j + 2] - uy[j];
            float la = (float) Math.sqrt(ax * ax + ay * ay), lb = (float) Math.sqrt(bx * bx + by * by);
            if (la < 1e-3f || lb < 1e-3f) continue;
            float cos = (ax * bx + ay * by) / (la * lb);
            if (cos > 0.5f) continue;
            float best = 1e9f;
            for (int k = 0; k < m; k++) { float d = Anim.sq(wx[k] - ux[j]) + Anim.sq(wy[k] - uy[j]); if (d < best) best = d; }
            float d = (float) Math.sqrt(best) / pitch - 0.5f;
            if (d > 0) tot += d;
            c++;
        }
        return c == 0 ? 0f : tot / c;
    }

    private int fill(String w, float[] lcx, float[] lcy) {
        int m = 0, pk = -1;
        for (int i = 0; i < w.length(); i++) {
            int k = kc(w.charAt(i));
            if (k < 0) { if (LexBuilder.joiner(w.charAt(i))) continue; return 0; }
            if (k == pk) continue;
            wx[m] = lcx[k]; wy[m] = lcy[k]; m++; pk = k;
        }
        return m;
    }

    private float geo(int m, float plen) {
        float wl = 0;
        for (int i = 1; i < m; i++) wl += dist(wx[i] - wx[i - 1], wy[i] - wy[i - 1]);
        if (wl < 0.45f * plen || wl > 2.2f * plen) return -1f;
        resample(wx, wy, m, tx, ty);
        float d = 0, ws = 0;
        for (int i = 0; i < N; i++) {
            float w = (i < 3 || i >= N - 3) ? 2f : 1f;
            d += w * dist(ux[i] - tx[i], uy[i] - ty[i]); ws += w;
        }
        d = d / ws / pitch;
        return d > 2f ? -1f : d;
    }

    private float elastic() {
        float[] a = dtw0, b = dtw1;
        final float INF = 1e9f;
        for (int j = 0; j <= N; j++) a[j] = INF;
        a[0] = 0f;
        for (int i = 1; i <= N; i++) {
            for (int j = 0; j <= N; j++) b[j] = INF;
            int j0 = Math.max(1, i - BAND), j1 = Math.min(N, i + BAND);
            for (int j = j0; j <= j1; j++) {
                float best = a[j - 1];
                if (a[j] < best) best = a[j];
                if (b[j - 1] < best) best = b[j - 1];
                float we = (i <= 3 || i > N - 3 || j <= 3 || j > N - 3) ? WEND : 1f;
                b[j] = best + we * dist(ux[i - 1] - tx[j - 1], uy[i - 1] - ty[j - 1]);
            }
            float[] t = a; a = b; b = t;
        }
        return a[N] / (2f * N);
    }

    private void push(float g, int wi, String w, int freq) {
        float rough = g + 0.35f * (255 - freq) / 232f;
        int KK = K;
        int pos = poolN < KK ? poolN : KK;
        while (pos > 0 && poolS[pos - 1] > rough) pos--;
        if (pos >= KK) return;
        int last = Math.min(poolN, KK - 1);
        for (int j = last; j > pos; j--) { poolS[j] = poolS[j - 1]; poolI[j] = poolI[j - 1]; poolW[j] = poolW[j - 1]; poolG[j] = poolG[j - 1]; poolF[j] = poolF[j - 1]; }
        poolS[pos] = rough; poolI[pos] = wi; poolW[pos] = w; poolG[pos] = g; poolF[pos] = freq;
        if (poolN < KK) poolN++;
    }

    private static float dist(float dx, float dy) { return (float) Math.sqrt(dx * dx + dy * dy); }

    private static void resample(float[] x, float[] y, int n, float[] ox, float[] oy) {
        float total = 0;
        for (int i = 1; i < n; i++) total += dist(x[i] - x[i - 1], y[i] - y[i - 1]);
        if (total == 0) { for (int k = 0; k < N; k++) { ox[k] = x[0]; oy[k] = y[0]; } return; }
        float step = total / (N - 1), c = 0;
        int seg = 1;
        ox[0] = x[0]; oy[0] = y[0];
        for (int k = 1; k < N - 1; k++) {
            float target = k * step, sl = dist(x[seg] - x[seg - 1], y[seg] - y[seg - 1]);
            while (seg < n - 1 && c + sl < target) {
                c += sl; seg++;
                sl = dist(x[seg] - x[seg - 1], y[seg] - y[seg - 1]);
            }
            float f = sl == 0 ? 0 : (target - c) / sl;
            if (f > 1) f = 1;
            ox[k] = x[seg - 1] + (x[seg] - x[seg - 1]) * f;
            oy[k] = y[seg - 1] + (y[seg] - y[seg - 1]) * f;
        }
        ox[N - 1] = x[n - 1]; oy[N - 1] = y[n - 1];
    }
}
