package com.mysticlight.keyboard;

import static org.junit.Assert.assertEquals;
import org.junit.Test;

public class ResizeMathTest {
    private static final float EPS = 0.001f;

    @Test public void oldWidthCentresInNormalMode() {
        float[] p = ResizeMath.fromWidth(0, 80f);
        assertEquals(10f, p[0], EPS);
        assertEquals(10f, p[1], EPS);
    }

    @Test public void oldWidthPushesToOneSideInOneHandModes() {
        float[] a = ResizeMath.fromWidth(1, 80f);
        assertEquals(0f, a[0], EPS);
        assertEquals(20f, a[1], EPS);
        float[] b = ResizeMath.fromWidth(2, 80f);
        assertEquals(20f, b[0], EPS);
        assertEquals(0f, b[1], EPS);
    }

    @Test public void railSideNeverShrinksBelowTheRail() {
        float[] p = ResizeMath.enforce(2, 0f, 3f, 12f);
        assertEquals(12f, p[0], EPS);
        assertEquals(3f, p[1], EPS);
        float[] q = ResizeMath.enforce(1, 3f, 0f, 12f);
        assertEquals(3f, q[0], EPS);
        assertEquals(12f, q[1], EPS);
    }

    @Test public void boardKeepsAtLeastHalfTheScreen() {
        float[] p = ResizeMath.enforce(0, 40f, 40f, 12f);
        assertEquals(50f, p[0] + p[1], EPS);
        float[] q = ResizeMath.enforce(2, 45f, 30f, 12f);
        assertEquals(50f, q[0] + q[1], EPS);
        assertEquals(30f, q[1], EPS);
    }

    @Test public void eachSideMovesIndependently() {
        // Pulling the right edge in must not move the left padding, and vice versa.
        assertEquals(20f, ResizeMath.clampSide(20f, 0f, 5f), EPS);
        assertEquals(0f, ResizeMath.clampSide(-4f, 0f, 5f), EPS);
    }

    @Test public void sideStopsWhereTheBoardWouldGetTooNarrow() {
        assertEquals(35f, ResizeMath.clampSide(60f, 0f, 15f), EPS);
        assertEquals(12f, ResizeMath.clampSide(1f, 12f, 10f), EPS);
        assertEquals(12f, ResizeMath.clampSide(60f, 12f, 45f), EPS);
    }

    @Test public void solvedScaleGivesBackTheRequestedHeight() {
        // height = 100 + 300 * scale
        assertEquals(1.5f, ResizeMath.solveScale(550f, 400f, 700f), EPS);
        assertEquals(0.8f, ResizeMath.solveScale(340f, 400f, 700f), EPS);
        assertEquals(true, Float.isNaN(ResizeMath.solveScale(500f, 400f, 400f)));
    }
}
