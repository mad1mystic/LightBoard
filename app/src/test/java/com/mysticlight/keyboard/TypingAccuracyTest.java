package com.mysticlight.keyboard;

import static org.junit.Assert.*;
import org.junit.Test;

public class TypingAccuracyTest {
    private static final String[] WORDS = {"the", "and", "that", "have", "with", "this", "from", "they", "would", "there", "their", "about", "which", "people", "because", "really", "through", "before", "little", "another", "thought", "without", "between", "message", "tomorrow", "morning", "keyboard", "picture", "weekend", "family"};

    private static int[] score(Lexicon lx, int kind) {
        int good = 0, total = 0;
        for (String w : WORDS) {
            if (w.length() < 5) continue;
            int m = w.length() / 2;
            String typo = kind == 0 ? w.substring(0, m) + w.substring(m + 1)
                : kind == 1 ? w.substring(0, m) + w.charAt(m) + w.substring(m)
                : w.substring(0, m) + w.charAt(m + 1) + w.charAt(m) + w.substring(m + 2);
            if (typo.equals(w) || lx.contains(typo)) continue;
            total++;
            if (w.equals(lx.correct(typo, 1000000000L))) good++;
        }
        return new int[]{good, total};
    }

    private static void check(int kind) throws Exception {
        int[] s = score(Fixtures.lexicon("en", WORDS, 4000), kind);
        System.out.println("autocorrect kind " + kind + ": " + s[0] + "/" + s[1]);
        assertTrue(s[0] + "/" + s[1], s[0] * 100 >= s[1] * 80);
    }

    @Test public void missingLetter() throws Exception { check(0); }
    @Test public void doubledLetter() throws Exception { check(1); }
    @Test public void swappedLetters() throws Exception { check(2); }

    @Test public void knownWordsAreNeverRewritten() throws Exception {
        Lexicon lx = Fixtures.lexicon("en", WORDS, 4000);
        for (String w : WORDS) {
            String c = lx.correct(w, 1000000000L);
            assertTrue(w + " -> " + c, c == null || c.equals(w));
        }
    }

    @Test public void randomInputNeverThrows() throws Exception {
        Lexicon lx = Fixtures.lexicon("en", WORDS, 2000);
        java.util.Random r = new java.util.Random(3);
        String a = "abcdefghijklmnopqrstuvwxyz'-1\u044F";
        String[] out = new String[3];
        for (int i = 0; i < 3000; i++) {
            StringBuilder s = new StringBuilder();
            for (int n = 1 + r.nextInt(30); n > 0; n--) s.append(a.charAt(r.nextInt(a.length())));
            lx.correct(s.toString());
            lx.suggest(s.toString(), out);
            lx.split(s.toString());
            lx.unseenTriples(s.toString());
        }
    }
}
