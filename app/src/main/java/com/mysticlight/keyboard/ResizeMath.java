package com.mysticlight.keyboard;

/** Pure maths for the board's independent left and right padding. All values are percent of the screen width. */
final class ResizeMath {
    /** The board always keeps at least this share of the screen. */
    static final float MIN_WIDTH = 50f;

    private ResizeMath() { }

    /** Padding derived from the old single width setting: centred in normal mode, pushed to one side in one-hand modes. */
    static float[] fromWidth(int mode, float widthPct) {
        float free = 100f - Math.max(MIN_WIDTH, Math.min(100f, widthPct));
        if (mode == 1) return new float[]{0f, free};
        if (mode == 2) return new float[]{free, 0f};
        return new float[]{free / 2f, free / 2f};
    }

    /** Keeps the rail side at least as wide as the rail, and the board at least half the screen. */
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

    /**
     * The keyboard's height is linear in its scale: height = a + b * scale. Given the height at scale 1 and scale 2,
     * returns the scale that gives targetPx, or NaN when the height does not depend on the scale.
     */
    static float solveScale(float targetPx, float heightAt1, float heightAt2) {
        float b = heightAt2 - heightAt1;
        if (b <= 0f) return Float.NaN;
        float a = heightAt1 - b;
        return (targetPx - a) / b;
    }

    /** The board's height in px for a key scale and a bottom padding in dp. */
    interface HeightFn { float at(float scale, int padDp); }

    private static float clamp(float v, float lo, float hi) { return Math.max(lo, Math.min(hi, v)); }

    /**
     * Dragging the bottom edge. The bottom padding takes or gives the room and the keys rescale so the total
     * height, and with it the top edge, stays where it is. Returns {padDp, scalePercent, pinned (1 or 0)}.
     */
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
            // The keys cannot grow or shrink any further, so the padding stops here as well.
            pinned = true;
            cl = clamp((totalPx - f.at(cp / 100f * mul, 0)) / den, 0f, maxPad);
        }
        return new float[]{cl, cp, pinned ? 1f : 0f};
    }

    /** Dragging the top edge up (dy < 0) or down. The bottom edge and the padding stay. Returns {scalePercent, totalPx, pinned}. */
    static float[] topDrag(HeightFn f, float totalPx, int padDp, float dyPx, float mul, float minPct, float maxPct) {
        float pct = solveScale(totalPx - dyPx, f.at(1f, padDp), f.at(2f, padDp)) / mul * 100f;
        if (Float.isNaN(pct)) return new float[]{Float.NaN, totalPx, 1f};
        float cp = clamp(pct, minPct, maxPct);
        return new float[]{cp, f.at(cp / 100f * mul, padDp), cp != pct ? 1f : 0f};
    }

    /** Clamps one side's padding to [min, 50 - otherSide], so the sides stay independent but the board stays wide enough. */
    static float clampSide(float want, float min, float otherSide) {
        float hi = Math.max(min, (100f - MIN_WIDTH) - otherSide);
        return Math.max(min, Math.min(hi, want));
    }
}
