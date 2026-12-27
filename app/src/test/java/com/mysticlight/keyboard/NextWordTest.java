package com.mysticlight.keyboard;

import static org.junit.Assert.*;
import org.junit.Test;

public class NextWordTest {
    private static Learner learned() {
        Learner l = new Learner();
        for (String w : new String[]{"домой", "гулять", "иду", "я", "мы"}) { l.bump(w, 0); l.bump(w, 0); }
        for (int i = 0; i < 2; i++) l.pair("я+иду", "домой");
        for (int i = 0; i < 5; i++) l.pair("иду", "гулять");
        return l;
    }

    @Test public void twoWordsBeatOne() {
        Learner l = learned();
        String[] out = new String[3];
        int n = l.next("я+иду", out, 0);
        n = l.next("иду", out, n);
        assertEquals(2, n);
        assertEquals("домой", out[0]);
        assertEquals("гулять", out[1]);
    }

    @Test public void contextIsTakenFromTheText() {
        assertEquals("я+иду", Learner.twoBack("Я иду ", 6, 32));
        assertEquals("+я", Learner.twoBack("Привет. Я иду", 9, 32));
        assertNull(Learner.twoBack("я, иду ", 7, 32));
        assertNull(Learner.twoBack("", 0, 32));
    }

    @Test public void chainsSurviveSaveAndAreForgotten() {
        Learner a = learned();
        Learner b = new Learner();
        b.loadWords(a.saveWords());
        b.loadPairs(a.savePairs());
        String[] out = new String[3];
        assertEquals(1, b.next("я+иду", out, 0));
        b.forget("я");
        assertEquals(0, b.next("я+иду", new String[3], 0));
    }
}
