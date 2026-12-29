package com.mysticlight.keyboard;

import static org.junit.Assert.*;
import org.junit.Test;

public class AppStripTest {
    @Test public void pinsComeFirstAndRecentsFillLastThree() {
        String[] p = AppStrip.packages("pin1;pin2", "r1;r2;r3;r4", "self");
        assertArrayEquals(new String[]{"pin1", "pin2", "r3", "r2", "r1"}, p);
    }

    @Test public void foregroundIsExcludedFromRecents() {
        String[] p = AppStrip.packages("", "self;r1;r2", "self");
        assertArrayEquals(new String[]{"r2", "r1"}, p);
    }

    @Test public void pinsAreUniqueAndCappedAtThree() {
        String[] p = AppStrip.packages("a;a;b;c;d", "r", "self");
        assertArrayEquals(new String[]{"a", "b", "c", "r"}, p);
    }

    @Test public void fractionsMatchOrder() {
        float[] f = AppStrip.fractions("pin1;pin2", "r1;r2;r3", "self");
        assertEquals(5, f.length);
        assertEquals(0.0f, f[0], 0.0001f);
        assertEquals(0.2f, f[1], 0.0001f);
        assertEquals(0.6f, f[2], 0.0001f);
        assertEquals(0.8f, f[3], 0.0001f);
        assertEquals(1.0f, f[4], 0.0001f);
    }
}
