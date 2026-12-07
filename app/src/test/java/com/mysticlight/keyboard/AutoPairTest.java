package com.mysticlight.keyboard;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class AutoPairTest {
    @Test public void bracketsAlwaysOpen() {
        assertTrue(AutoPair.shouldPair('(', false));
        assertTrue(AutoPair.shouldPair('[', false));
        assertTrue(AutoPair.shouldPair('{', false));
        assertTrue(AutoPair.shouldPair('(', true));
    }

    @Test public void quoteOpensWhenNothingIsOpen() {
        assertTrue(AutoPair.shouldPair('"', false));
    }

    @Test public void quoteClosesWhileAnAutoQuoteIsOpen() {
        assertFalse(AutoPair.shouldPair('"', true));
    }

    @Test public void unrelatedCharactersDoNotPair() {
        assertFalse(AutoPair.shouldPair('a', false));
        assertFalse(AutoPair.shouldPair('\'', false));
        assertFalse(AutoPair.shouldPair(')', false));
    }

    @Test public void closersMapBackToOpeners() {
        assertEquals(')', AutoPair.closerFor('('));
        assertEquals(']', AutoPair.closerFor('['));
        assertEquals('}', AutoPair.closerFor('{'));
        assertEquals('"', AutoPair.closerFor('"'));
        assertEquals('(', AutoPair.openerFor(')'));
        assertEquals('[', AutoPair.openerFor(']'));
        assertEquals('{', AutoPair.openerFor('}'));
        assertEquals('"', AutoPair.openerFor('"'));
    }
}
