package com.mysticlight.keyboard;

import static org.junit.Assert.*;
import org.junit.Test;

import java.util.Random;

public class SwipeAccuracyTest {
    private static final String[] ROWS = {"qwertyuiop", "asdfghjkl", "zxcvbnm"};
    private static final float[] SHIFT = {0f, 0.5f, 1.5f};
    private static final float PITCH = 40f, RH = 56f;
    private static final String[] WORDS = {"the", "hello", "world", "people", "because", "through", "before", "little", "another", "thought", "without", "between", "message", "tomorrow", "morning", "keyboard", "picture", "weekend", "family", "water", "house", "music", "phone", "night"};
    private static final String LETTERS = ROWS[0] + ROWS[1] + ROWS[2];
    private static final float[] CX = new float[26], CY = new float[26];
    static {
        int k = 0;
        for (int r = 0; r < 3; r++) for (int i = 0; i < ROWS[r].length(); i++, k++) { CX[k] = (i + SHIFT[r] + 0.5f) * PITCH; CY[k] = (r + 0.5f) * RH; }
    }

    private static String swipe(SwipeDecoder d, Lexicon lx, String word, Random r, float noise) {
        float[] px = new float[512], py = new float[512];
        int n = 0;
        float lx0 = 0, ly0 = 0;
        char prev = 0;
        for (int i = 0; i < word.length(); i++) {
            char c = word.charAt(i);
            if (c == prev) continue;
            prev = c;
            int k = LETTERS.indexOf(c);
            float x = CX[k] + (float) r.nextGaussian() * noise, y = CY[k] + (float) r.nextGaussian() * noise;
            if (n == 0) { px[n] = x; py[n++] = y; }
            else {
                int steps = Math.max(1, (int) (Math.hypot(x - lx0, y - ly0) / 8));
                for (int s = 1; s <= steps && n < 512; s++) { px[n] = lx0 + (x - lx0) * s / steps; py[n++] = ly0 + (y - ly0) * s / steps; }
            }
            lx0 = x; ly0 = y;
        }
        String[] out = new String[3];
        return d.decode(false, lx, LETTERS, CX, CY, PITCH, px, py, n, out) > 0 ? out[0] : null;
    }

    private static void check(float noise, int percent) throws Exception {
        Lexicon lx = Fixtures.lexicon("en", WORDS, 4000);
        SwipeDecoder d = new SwipeDecoder();
        Random r = new Random(11);
        int good = 0, total = 0;
        for (int pass = 0; pass < 10; pass++) for (String w : WORDS) { total++; if (w.equals(swipe(d, lx, w, r, noise))) good++; }
        System.out.println("swipe noise " + noise + ": " + good + "/" + total);
        assertTrue(good + "/" + total, good * 100 >= total * percent);
    }

    @Test public void cleanSwipes() throws Exception { check(0f, 85); }
    @Test public void slightlySloppySwipes() throws Exception { check(5f, 75); }
    @Test public void sloppySwipes() throws Exception { check(10f, 55); }

    @Test public void randomPathsNeverThrow() throws Exception {
        Lexicon lx = Fixtures.lexicon("en", WORDS, 2000);
        SwipeDecoder d = new SwipeDecoder();
        Random r = new Random(5);
        for (int i = 0; i < 1500; i++) {
            float[] px = new float[512], py = new float[512];
            int n = r.nextInt(513);
            for (int k = 0; k < n; k++) { px[k] = r.nextFloat() * 500 - 50; py[k] = r.nextFloat() * 250 - 40; }
            d.decode(false, lx, LETTERS, CX, CY, PITCH, px, py, n, new String[3]);
        }
    }
}
