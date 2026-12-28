package com.mysticlight.keyboard;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import org.junit.Test;

public class GlideTest {
    @Test public void springSettlesOnTheTargetWithinAFewFrames() {
        float[] x = {0f}, v = {0f};
        int frames = 0;
        while (!Glide.chase(x, v, 0, 10f, 16f) && frames < 120) frames++;
        assertTrue("took " + frames + " frames", frames < 40);
        assertEquals(10f, x[0], 0f);
        assertEquals(0f, v[0], 0f);
    }

    @Test public void springDoesNotOvershootNoticeably() {
        float[] x = {0f}, v = {0f};
        float max = 0f;
        for (int i = 0; i < 120 && !Glide.chase(x, v, 0, 10f, 16f); i++) max = Math.max(max, x[0]);
        assertTrue("peaked at " + max, max < 10.3f);
    }

    @Test public void springFollowsAMovingTarget() {
        float[] x = {0f}, v = {0f};
        float t = 0f;
        for (int i = 0; i < 30; i++) { t += 2f; Glide.chase(x, v, 0, t, 16f); }
        // It trails the target a little while it moves, and never runs ahead of it.
        assertTrue(x[0] < t && x[0] > t - 12f);
    }

    @Test public void restingSpringStaysPut() {
        float[] x = {5f}, v = {0f};
        assertTrue(Glide.chase(x, v, 0, 5f, 16f));
        assertEquals(5f, x[0], 0f);
    }

    @Test public void bigFrameGapsAreCappedSoItNeverBlowsUp() {
        float[] x = {0f}, v = {0f};
        Glide.chase(x, v, 0, 10f, 5000f);
        assertTrue(x[0] >= 0f && x[0] < 11f);
    }
}
