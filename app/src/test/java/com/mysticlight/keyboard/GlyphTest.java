package com.mysticlight.keyboard;

import static org.junit.Assert.*;
import org.junit.Test;

public class GlyphTest {
    private static int len(String s) { return Learner.lastGlyph(s); }

    @Test public void compositeEmojiAreOneGlyph() {
        assertEquals(1, len("abc"));
        assertEquals(2, len("a\uD83D\uDE00"));
        assertEquals(4, len("a\uD83C\uDDF7\uD83C\uDDFA"));
        assertEquals(2, len("\uD83C\uDDF7\uD83C\uDDFA\uD83C\uDDE9"));
        assertEquals(4, len("a\uD83D\uDC4D\uD83C\uDFFD"));
        assertEquals(3, len("1\uFE0F\u20E3"));
        assertEquals(11, len("a\uD83D\uDC68\u200D\uD83D\uDC69\u200D\uD83D\uDC67\u200D\uD83D\uDC66"));
    }

    @Test public void resultAlwaysStaysInsideTheText() {
        java.util.Random r = new java.util.Random(2);
        char[] a = {'a', ' ', '\u200D', '\uFE0F', '\u20E3', '\uD83C', '\uDFFD', '\uDDF7', '\uD83D', '\uDE00'};
        for (int i = 0; i < 100000; i++) {
            char[] c = new char[1 + r.nextInt(12)];
            for (int k = 0; k < c.length; k++) c[k] = a[r.nextInt(a.length)];
            int n = len(new String(c));
            assertTrue(n >= 1 && n <= c.length);
        }
    }
}
