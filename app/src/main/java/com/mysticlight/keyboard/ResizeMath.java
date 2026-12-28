package com.mysticlight.keyboard;

final class ResizeMath {
    static final float MIN_WIDTH = 50f;

    private ResizeMath() { }

    static float[] fromWidth(int mode, float widthPct) {
        float free = 100f - Math.max(MIN_WIDTH, Math.min(100f, widthPct));
        if (mode == 1) return new float[]{0f, free};
        if (mode == 2) return new float[]{free, 0f};
        return new float[]{free / 2f, free / 2f};
    }

    static float[] enforce(int mode, float l, float r, float rail) {
        if (mode == 1) r = Math.max(r, rail);
        else if (mode == 2) l = Math.max(l, rail);
        float over = l + r - (100f - MIN_WIDTH);
        if (over > 0f) {
            if (mode == 1) r -= over;
            else if (mode == 2) l -= over;
            else { l -= over / 2f; r -= over / 2f; }
        }
        return new float[]{Math.max(0f, l), Math.max(0f, r)};
    }

    static float solveScale(float targetPx, float heightAt1, float heightAt2) {
        float b = heightAt2 - heightAt1;
        if (b <= 0f) return Float.NaN;
        float a = heightAt1 - b;
        return (targetPx - a) / b;
    }

    interface HeightFn { float at(float scale, int padDp); }

    private static float clamp(float v, float lo, float hi) { return Math.max(lo, Math.min(hi, v)); }

    static float[] bottomDrag(HeightFn f, float totalPx, float padDp, float dyPx, float den, float mul,
                              float minPct, float maxPct, float maxPad) {
        float want = padDp - dyPx / den;
        float cl = clamp(want, 0f, maxPad);
        boolean pinned = cl != want;
        int padI = Math.round(cl);
        float pct = solveScale(totalPx, f.at(1f, padI), f.at(2f, padI)) / mul * 100f;
        if (Float.isNaN(pct)) return new float[]{padDp, Float.NaN, 1f};
        float cp = clamp(pct, minPct, maxPct);
        if (cp != pct) {
            pinned = true;
            cl = clamp((totalPx - f.at(cp / 100f * mul, 0)) / den, 0f, maxPad);
        }
        return new float[]{cl, cp, pinned ? 1f : 0f};
    }

    static float[] topDrag(HeightFn f, float totalPx, int padDp, float dyPx, float mul, float minPct, float maxPct) {
        float pct = solveScale(totalPx - dyPx, f.at(1f, padDp), f.at(2f, padDp)) / mul * 100f;
        if (Float.isNaN(pct)) return new float[]{Float.NaN, totalPx, 1f};
        float cp = clamp(pct, minPct, maxPct);
        return new float[]{cp, f.at(cp / 100f * mul, padDp), cp != pct ? 1f : 0f};
    }

    static float clampSide(float want, float min, float otherSide) {
        float hi = Math.max(min, (100f - MIN_WIDTH) - otherSide);
        return Math.max(min, Math.min(hi, want));
    }
}