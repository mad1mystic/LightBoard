package com.mysticlight.keyboard;

import static org.junit.Assert.*;
import org.junit.Test;

public class CloserAndSoundTest {
    @Test public void closingMarksStickToTheWord() {
        assertTrue(Learner.closer('"', "\"привет"));
        assertFalse(Learner.closer('"', "привет"));
        assertFalse(Learner.closer('"', "\"да\" и"));
        assertTrue(Learner.closer(')', "(привет"));
        assertTrue(Learner.closer('»', "«привет"));
        assertTrue(Learner.closer('“', "„привет"));
        assertFalse(Learner.closer('“', "привет"));
        assertFalse(Learner.closer('\'', "don't say"));
        assertFalse(Learner.closer('(', "привет"));
    }

    @Test public void everySoundStyleIsDistinctAndAudible() {
        java.util.HashSet<Integer> seen = new java.util.HashSet<>();
        for (int s = 0; s < ClickSynth.STYLES.length; s++) {
            byte[] w = ClickSynth.wav(0, s);
            assertTrue(seen.add(java.util.Arrays.hashCode(w)));
            int peak = 0;
            for (int i = 44; i + 1 < w.length; i += 2) peak = Math.max(peak, Math.abs((short) ((w[i] & 255) | w[i + 1] << 8)));
            assertTrue(peak > 20000);
        }
    }
}
