package com.mysticlight.keyboard;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import org.junit.Test;

public class BottomRowTest {
    private static final int PAGE = BoardView.T_PAGE, EMOJI = BoardView.T_EMOJI, SPACE = BoardView.T_SPACE,
            PUNCT = BoardView.T_PUNCT, ENTER = BoardView.T_ENTER, HIDE = BoardView.T_HIDE;

    private static int[] normal() { return new int[]{PAGE, EMOJI, SPACE, PUNCT, ENTER}; }
    private static float[] weights() { return new float[]{105f, 60f, 340f, 60f, 97f}; }

    @Test public void storedValuesMapToThePositions() {
        assertEquals(BottomRow.NORMAL, BottomRow.position("right"));
        assertEquals(BottomRow.RIGHT_OF_COMMA, BottomRow.position("left"));
        assertEquals(BottomRow.LEFT_OF_COMMA, BottomRow.position("beforecomma"));
        assertEquals(BottomRow.NORMAL, BottomRow.position(null));
        assertEquals(BottomRow.NORMAL, BottomRow.position("something else"));
    }

    @Test public void normalKeepsThePeriodAfterTheSpaceBar() {
        BottomRow r = BottomRow.arrange(normal(), weights(), BottomRow.NORMAL, true, 0f);
        assertArrayEquals(normal(), r.types);
        assertArrayEquals(weights(), r.weights, 0f);
    }

    @Test public void rightOfCommaPutsThePeriodBetweenCommaAndSpace() {
        BottomRow r = BottomRow.arrange(normal(), weights(), BottomRow.RIGHT_OF_COMMA, true, 0f);
        assertArrayEquals(new int[]{PAGE, EMOJI, PUNCT, SPACE, ENTER}, r.types);
        assertArrayEquals(new float[]{105f, 60f, 60f, 340f, 97f}, r.weights, 0f);
    }

    @Test public void leftOfCommaPutsThePeriodBeforeTheCommaKey() {
        BottomRow r = BottomRow.arrange(normal(), weights(), BottomRow.LEFT_OF_COMMA, true, 0f);
        assertArrayEquals(new int[]{PAGE, PUNCT, EMOJI, SPACE, ENTER}, r.types);
        assertArrayEquals(new float[]{105f, 60f, 60f, 340f, 97f}, r.weights, 0f);
    }

    @Test public void leftOfCommaWithoutACommaKeyGoesAfterTheEmojiKey() {
        BottomRow r = BottomRow.arrange(normal(), weights(), BottomRow.LEFT_OF_COMMA, false, 0f);
        assertArrayEquals(new int[]{PAGE, EMOJI, PUNCT, SPACE, ENTER}, r.types);
    }

    @Test public void bottomBarLayoutHasNoCommaSoThePeriodGoesBeforeTheSpaceBar() {
        int[] t = {PAGE, SPACE, PUNCT, ENTER};
        float[] w = {105f, 400f, 60f, 97f};
        assertArrayEquals(new int[]{PAGE, PUNCT, SPACE, ENTER}, BottomRow.arrange(t, w, BottomRow.LEFT_OF_COMMA, true, 0f).types);
        assertArrayEquals(new int[]{PAGE, PUNCT, SPACE, ENTER}, BottomRow.arrange(t, w, BottomRow.RIGHT_OF_COMMA, true, 0f).types);
    }

    @Test public void collapseKeyComesFirstAndOnlyWhenAsked() {
        BottomRow r = BottomRow.arrange(normal(), weights(), BottomRow.LEFT_OF_COMMA, true, 40f);
        assertArrayEquals(new int[]{HIDE, PAGE, PUNCT, EMOJI, SPACE, ENTER}, r.types);
        assertEquals(40f, r.weights[0], 0f);
        assertEquals(5, BottomRow.arrange(normal(), weights(), BottomRow.NORMAL, true, 0f).types.length);
    }

    @Test public void inputArraysAreNotChanged() {
        int[] t = normal();
        BottomRow.arrange(t, weights(), BottomRow.LEFT_OF_COMMA, true, 40f);
        assertArrayEquals(normal(), t);
    }
}
