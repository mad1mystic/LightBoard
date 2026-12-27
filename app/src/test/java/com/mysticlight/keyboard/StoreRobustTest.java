package com.mysticlight.keyboard;

import static org.junit.Assert.*;
import org.junit.Test;

public class StoreRobustTest {
    @Test public void clipStoreSurvivesGarbage() {
        java.util.Random r = new java.util.Random(6);
        String a = "0123456789\t\n%+ abcP|;:-";
        for (int i = 0; i < 20000; i++) {
            StringBuilder s = new StringBuilder();
            for (int n = r.nextInt(80); n > 0; n--) s.append(a.charAt(r.nextInt(a.length())));
            ClipStore c = new ClipStore();
            c.load(s.toString());
            c.save();
        }
    }

    @Test public void clipStoreStaysBounded() {
        ClipStore c = new ClipStore();
        for (int i = 0; i < 2000; i++) c.add("item " + i, i);
        assertTrue(c.size() <= 100);
    }

    @Test public void learnerSurvivesGarbageAndStaysBounded() {
        Learner l = new Learner();
        String bad = "\n\n \t>>> 1 2 3\nword\nword x\nword 99999999999999\n> >\n";
        l.loadWords(bad);
        l.loadPairs(bad);
        l.loadOwn(bad);
        l.loadUser(bad);
        for (int i = 0; i < 20000; i++) {
            String w = "w" + (char) ('a' + i % 26) + (char) ('a' + i / 26 % 26) + (char) ('a' + i / 676 % 26);
            l.bump(w, 1);
            l.pair(w, "next");
        }
        assertTrue(l.saveWords().length() < 200000);
        assertTrue(l.savePairs().length() < 200000);
    }

    @Test public void learnerRoundTripKeepsUserWords() {
        Learner a = new Learner();
        a.learnUser("lightboard");
        Learner b = new Learner();
        b.loadUser(a.saveUser());
        assertTrue(b.isUser("lightboard"));
    }
}
