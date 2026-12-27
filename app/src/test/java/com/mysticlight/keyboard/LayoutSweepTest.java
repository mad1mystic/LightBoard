package com.mysticlight.keyboard;

import static org.junit.Assert.*;
import org.junit.Test;

public class LayoutSweepTest {
    @Test public void everyLayoutIsUsable() {
        for (String id : Layouts.supportedIds()) {
            Layouts.L l = Layouts.byLang(id);
            assertNotNull(id, l);
            for (char c = 32; c < 0x3200; c++) l.alt(c);
            assertNotNull(id, l.upper("a"));
            assertNotNull(id, l.tabletRows());
        }
    }

    @Test public void splitNeverMovesKeysOffScreen() {
        for (int m = 0; m < 200; m += 10) for (float x = 0; x <= 1000; x += 25) {
            float a = Split.x(x, 1000, m, false), b = Split.x(x, 1000, m, true);
            assertTrue(a >= -0.01f && a <= 1000.01f && b >= -0.01f && b <= 1000.01f);
        }
    }

    @Test public void menuOrderAlwaysDecodesToValidButtons() {
        java.util.Random r = new java.util.Random(8);
        String a = "0123456789,-x ";
        for (int i = 0; i < 50000; i++) {
            StringBuilder s = new StringBuilder();
            for (int n = r.nextInt(14); n > 0; n--) s.append(a.charAt(r.nextInt(a.length())));
            int[] o = MenuOrder.parse(s.toString());
            java.util.HashSet<Integer> seen = new java.util.HashSet<>();
            for (int v : o) assertTrue(v >= 0 && v < 9 && seen.add(v));
        }
    }
}
