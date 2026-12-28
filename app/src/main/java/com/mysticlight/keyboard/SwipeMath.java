package com.mysticlight.keyboard;

final class SwipeMath {
    static final int WORDS = 3;

    private SwipeMath() { }

    static boolean suggestSwipe(int z, float sdxPx, float sdyPx, float minHorizontalPx) {
        return z >= 0 && z < WORDS && Math.abs(sdxPx) >= minHorizontalPx && Math.abs(sdxPx) > Math.abs(sdyPx);
    }
}