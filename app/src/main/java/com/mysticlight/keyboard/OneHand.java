package com.mysticlight.keyboard;

final class OneHand {
    private OneHand() { }

    static final int MIN_PCT = 55;
    static final float RAIL_MIN_DP = 40f;

    static int maxPct(int totalPx, float density) {
        if (totalPx <= 0 || density <= 0f) return 85;
        float railPx = RAIL_MIN_DP * density;
        int pct = (int) Math.floor(100f - 100f * railPx / totalPx - 0.001f);
        return Math.max(MIN_PCT, Math.min(99, pct));
    }

    static int clampPct(int pct, int totalPx, float density) {
        return Math.max(MIN_PCT, Math.min(maxPct(totalPx, density), pct));
    }
}
