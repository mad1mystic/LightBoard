package com.mysticlight.keyboard;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class SuggestSwipeTouchTest {
    private static final float MIN = 40f;

    @Test public void wordSlotSwipeWorksEvenWhenEndLeavesTheSlot() {
        assertTrue(SwipeMath.gestureSwipe(0, 80f, 4f, MIN));
        assertTrue(SwipeMath.gestureSwipe(2, -80f, 9f, MIN));
        assertTrue(SwipeMath.gestureSwipe(1, 60f, -12f, MIN));
    }

    @Test public void shortOrVerticalSwipeIsATap() {
        assertFalse(SwipeMath.gestureSwipe(0, 30f, 2f, MIN));
        assertFalse(SwipeMath.gestureSwipe(0, 50f, 60f, MIN));
        assertFalse(SwipeMath.gestureSwipe(0, 39f, 0f, MIN));
        assertFalse(SwipeMath.gestureSwipe(1, 120f, 130f, MIN));
    }

    @Test public void appMenuToolAndPinnedSlotsNeverSwipe() {
        assertFalse(SwipeMath.gestureSwipe(SwipeMath.WORDS, 80f, 4f, MIN));
        assertFalse(SwipeMath.gestureSwipe(SwipeMath.WORDS + 3, 80f, 4f, MIN));
        assertFalse(SwipeMath.gestureSwipe(10, 80f, 4f, MIN));
        assertFalse(SwipeMath.gestureSwipe(11, 80f, 4f, MIN));
        assertFalse(SwipeMath.gestureSwipe(12, 80f, 4f, MIN));
        assertFalse(SwipeMath.gestureSwipe(-1, 80f, 4f, MIN));
    }

    @Test public void leftoverClipTextDoesNotBlockAPlainWordSwipe() {
        assertTrue(SwipeMath.gestureSwipe(0, 80f, 4f, MIN));
        assertTrue(SwipeMath.gestureSwipe(2, -80f, 4f, MIN));
    }

    @Test public void startSlotDecidesNotEndSlot() {
        assertTrue(SwipeMath.gestureSwipe(0, 80f, 4f, MIN));
        assertFalse(SwipeMath.gestureSwipe(29, 80f, 4f, MIN));
        assertFalse(SwipeMath.gestureSwipe(19, 80f, 4f, MIN));
    }
}
