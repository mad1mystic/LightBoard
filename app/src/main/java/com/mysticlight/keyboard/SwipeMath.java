package com.mysticlight.keyboard;

final class SwipeMath {
    static final int WORDS = 3;

    private SwipeMath() { }

    static boolean suggestSwipe(int z, float sdxPx, float sdyPx, float minHorizontalPx) {
        return gestureSwipe(z, sdxPx, sdyPx, minHorizontalPx);
    }

    static boolean gestureSwipe(int slot, float sdxPx, float sdyPx, float minHorizontalPx) {
        if (slot < 0 || slot >= WORDS) return false;
        return Math.abs(sdxPx) >= minHorizontalPx && Math.abs(sdxPx) > Math.abs(sdyPx);
    }
}