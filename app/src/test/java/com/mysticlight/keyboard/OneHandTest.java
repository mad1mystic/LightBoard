package com.mysticlight.keyboard;

import static org.junit.Assert.*;
import org.junit.Test;

public class OneHandTest {

    private static int railPx(int total, int pct) { return total - (int) (total * pct / 100f); }

    @Test public void minimumStays55() {
        assertEquals(55, OneHand.MIN_PCT);
        assertEquals(55, OneHand.clampPct(0, 1080, 2.75f));
        assertEquals(55, OneHand.clampPct(54, 1080, 2.75f));
        assertEquals(55, OneHand.clampPct(55, 1080, 2.75f));
        assertEquals(55, OneHand.clampPct(50, 720, 2f));
    }

    @Test public void capRisesPast85OnRealScreens() {
        assertEquals(91, OneHand.maxPct(1080, 2.75f));
        assertEquals(92, OneHand.maxPct(1440, 3.5f));
        assertEquals(91, OneHand.maxPct(720, 2f));
        assertEquals(91, OneHand.clampPct(100, 1080, 2.75f));
        assertEquals(91, OneHand.clampPct(95, 1080, 2.75f));
        assertEquals(70, OneHand.clampPct(70, 1080, 2.75f));
        assertEquals(80, OneHand.clampPct(80, 1080, 2.75f));
    }

    @Test public void railStaysAtLeast32DpAtTheWidestSetting() {
        int[] totals = {240, 320, 360, 480, 540, 720, 1080, 1200, 1440, 1600, 2160, 2560, 3840};
        float[] densities = {0.75f, 1f, 1.5f, 2f, 2.75f, 3f, 3.5f, 4f};
        for (int total : totals) for (float den : densities) {
            int pct = OneHand.maxPct(total, den);
            assertTrue(pct >= OneHand.MIN_PCT);
            assertTrue(pct <= 99);
            if (total / den < 200f) continue;
            float railDp = railPx(total, pct) / den;
            assertTrue("total=" + total + " den=" + den + " pct=" + pct, railDp + 0.01f >= OneHand.RAIL_MIN_DP);
        }
    }

    @Test public void onePercentWiderWouldShrinkTheRailBelow32Dp() {
        int pct = OneHand.maxPct(1080, 2.75f);
        assertEquals(91, pct);
        assertTrue(railPx(1080, pct + 1) < OneHand.RAIL_MIN_DP * 2.75f);
    }

    @Test public void junkInputFallsBackToTheOldCap() {
        assertEquals(85, OneHand.maxPct(0, 2.75f));
        assertEquals(85, OneHand.maxPct(-5, 2.75f));
        assertEquals(85, OneHand.maxPct(1080, 0f));
        assertEquals(85, OneHand.clampPct(200, 0, 2.75f));
        assertEquals(55, OneHand.clampPct(30, 0, 2.75f));
    }
}
