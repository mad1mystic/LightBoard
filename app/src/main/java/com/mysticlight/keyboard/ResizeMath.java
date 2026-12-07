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

    /** Clamps one side's padding to [min, 50 - otherSide], so the sides stay independent but the board stays wide enough. */
    static float clampSide(float want, float min, float otherSide) {
        float hi = Math.max(min, (100f - MIN_WIDTH) - otherSide);
        return Math.max(min, Math.min(hi, want));
    }
}
