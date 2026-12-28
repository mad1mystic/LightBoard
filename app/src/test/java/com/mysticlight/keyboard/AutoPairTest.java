package com.mysticlight.keyboard;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class AutoPairTest {
    @Test public void opensAndCloses() {
        assertTrue(AutoPair.opener('('));
        assertTrue(AutoPair.closer(')'));
        assertEquals(')', AutoPair.closerFor('('));
        assertEquals('(', AutoPair.openerFor(')'));
        assertTrue(AutoPair.shouldPair('"', false));
        assertFalse(AutoPair.shouldPair('"', true));
    }
}
