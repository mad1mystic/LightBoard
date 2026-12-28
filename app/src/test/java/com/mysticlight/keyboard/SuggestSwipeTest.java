package com.mysticlight.keyboard;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class SuggestSwipeTest {

    @Test public void wordSlotHorizontalSwipeAddsOrBlocks() {
        assertTrue(SwipeMath.suggestSwipe(0, 60, 10, 40));
        assertTrue(SwipeMath.suggestSwipe(2, -60, 10, 40));
        assertTrue(SwipeMath.suggestSwipe(1, 40, 0, 40));
    }

    @Test public void shortOrVerticalSwipeIsATap() {
        assertFalse(SwipeMath.suggestSwipe(1, 30, 5, 40));
        assertFalse(SwipeMath.suggestSwipe(1, 50, 60, 40));
        assertFalse(SwipeMath.suggestSwipe(1, 39, 0, 40));
    }

    @Test public void appChipAndUndoSlotsDoNotSwipe() {
        assertFalse(SwipeMath.suggestSwipe(30, 60, 10, 40));
        assertFalse(SwipeMath.suggestSwipe(-1, 60, 10, 40));
        assertFalse(SwipeMath.suggestSwipe(25, 60, 10, 40));
    }

    @Test public void decisionUsesTheStartSlotNotTheEnd() {
        assertTrue(SwipeMath.suggestSwipe(0, 80, 5, 40));
        assertFalse(SwipeMath.suggestSwipe(29, 80, 5, 40));
    }
}