package com.mysticlight.keyboard;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class ResizeMathTest {

    private static void assertFloats(float[] got, float... want) {
        assertEquals(want.length, got.length);
        for (int i = 0; i < want.length; i++) assertEquals("index " + i, want[i], got[i], 0.001f);
    }

    @Test public void fromWidthCentersAndFillsTheRailSide() {
        assertFloats(ResizeMath.fromWidth(0, 100), 0f, 0f);
        assertFloats(ResizeMath.fromWidth(0, 50), 25f, 25f);
        assertFloats(ResizeMath.fromWidth(1, 80), 0f, 20f);
        assertFloats(ResizeMath.fromWidth(2, 80), 20f, 0f);
        assertFloats(ResizeMath.fromWidth(0, 120), 0f, 0f);
        assertFloats(ResizeMath.fromWidth(1, 20), 0f, 50f);
    }

    @Test public void enforceKeepsHalfWidthAndRail() {
        assertFloats(ResizeMath.enforce(0, 60, 60, 0), 25f, 25f);
        assertFloats(ResizeMath.enforce(1, 0, 10, 20), 0f, 20f);
        assertFloats(ResizeMath.enforce(1, 30, 10, 20), 30f, 20f);
        assertFloats(ResizeMath.enforce(2, 10, 0, 20), 20f, 0f);
    }

    @Test public void solveScaleInvertsTheLinearHeight() {
        assertEquals(0.5f, ResizeMath.solveScale(150, 100, 200), 0.0001f);
        assertEquals(2f, ResizeMath.solveScale(300, 100, 200), 0.0001f);
        assertEquals(-0.5f, ResizeMath.solveScale(50, 100, 200), 0.0001f);
        assertTrue(Float.isNaN(ResizeMath.solveScale(150, 200, 100)));
    }

    private static final ResizeMath.HeightFn LIN = new ResizeMath.HeightFn() {
        @Override public float at(float scale, int padDp) { return 100f * scale + padDp; }
    };

    @Test public void bottomDragKeepsTheTopEdgeAndPinsAtLimits() {
        float[] a = ResizeMath.bottomDrag(LIN, 200, 10, 0, 1f, 1f, 80, 160, 40);
        assertEquals(10f, a[0], 0.001f);
        assertEquals(100f, a[1], 0.001f);
        assertEquals(0f, a[2], 0.001f);

        float[] b = ResizeMath.bottomDrag(LIN, 200, 10, 50, 1f, 1f, 80, 160, 40);
        assertEquals(0f, b[0], 0.001f);
        assertEquals(100f, b[1], 0.001f);
        assertEquals(1f, b[2], 0.001f);

        float[] c = ResizeMath.bottomDrag(LIN, 200, 50, 0, 1f, 1f, 80, 160, 40);
        assertEquals(40f, c[0], 0.001f);
        assertEquals(80f, c[1], 0.001f);
        assertEquals(1f, c[2], 0.001f);
    }

    @Test public void topDragMovesTheTopEdgeAndPinsAtLimits() {
        float[] a = ResizeMath.topDrag(LIN, 200, 10, -50, 1f, 80, 160);
        assertEquals(150f, a[0], 0.001f);
        assertEquals(260f, a[1], 0.001f);
        assertEquals(0f, a[2], 0.001f);

        float[] b = ResizeMath.topDrag(LIN, 200, 10, 200, 1f, 80, 160);
        assertEquals(80f, b[0], 0.001f);
        assertEquals(190f, b[1], 0.001f);
        assertEquals(1f, b[2], 0.001f);
    }

    @Test public void clampSideKeepsTheBoardAtHalfAndTheOtherSide() {
        assertEquals(20f, ResizeMath.clampSide(60, 0, 30), 0.001f);
        assertEquals(0f, ResizeMath.clampSide(-10, 0, 30), 0.001f);
        assertEquals(40f, ResizeMath.clampSide(20, 40, 30), 0.001f);
    }
}