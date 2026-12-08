package com.mysticlight.keyboard;

import static org.junit.Assert.*;
import org.junit.Test;

public class KeyPlanSymbolsTest {
    private static String text(KeyPlan p, int row) {
        StringBuilder sb = new StringBuilder();
        for (KeyPlan.Spec s : p.rows.get(row)) if (s.kind == KeyPlan.CHAR) sb.append(s.label);
        return sb.toString();
    }

    @Test public void symbolPagesKeepFourRowsWithoutNumberRow() {
        assertEquals(4, KeyPlan.symbols(Layouts.EN, 1).rows.size());
        assertEquals(4, KeyPlan.symbols(Layouts.EN, 2).rows.size());
        assertEquals(4, KeyPlan.symbols(Layouts.EN, 1, false).rows.size());
    }

    @Test public void numberRowAddsOneMoreRowInsteadOfStretching() {
        KeyPlan one = KeyPlan.symbols(Layouts.EN, 1, true), two = KeyPlan.symbols(Layouts.EN, 2, true);
        assertEquals(5, one.rows.size());
        assertEquals(5, two.rows.size());
        assertEquals("1234567890", text(one, 0));
        assertEquals(text(KeyPlan.symbols(Layouts.EN, 2), 0), text(one, 1));
        assertEquals("@#$_&-+()/", text(one, 2));
        assertEquals("1234567890", text(two, 0));
        assertEquals(text(KeyPlan.symbols(Layouts.EN, 2), 0), text(two, 1));
    }

    @Test public void currencyHintsExpandToTheFullSet() {
        String[] items = KeyPlan.altItems("$");
        assertNotNull(items);
        assertEquals(6, items.length);
        assertEquals("$", items[0]);
        assertEquals("₹", items[1]);
        assertEquals("₿", items[5]);
        String[] mixed = KeyPlan.altItems("$|á");
        assertEquals(7, mixed.length);
        assertEquals("á", mixed[6]);
        String[] plain = KeyPlan.altItems("á|à");
        assertEquals(2, plain.length);
    }

    private static int[] bottomKinds(KeyPlan p) {
        java.util.List<KeyPlan.Spec> row = p.rows.get(p.rows.size() - 1);
        int[] k = new int[row.size()];
        for (int i = 0; i < k.length; i++) k[i] = row.get(i).kind;
        return k;
    }

    @Test public void symbolBottomRowStartsWithTheCollapseKeyAndFollowsThePeriodSetting() {
        boolean left = KeyPlan.punctLeft, before = KeyPlan.punctBeforeComma, hide = KeyPlan.hideKey;
        try {
            KeyPlan.punctLeft = false; KeyPlan.punctBeforeComma = false; KeyPlan.hideKey = true;
            assertArrayEquals(new int[]{KeyPlan.HIDE, KeyPlan.PAGE, KeyPlan.PUNCT, KeyPlan.EMOJI, KeyPlan.SPACE, KeyPlan.PUNCT, KeyPlan.ENTER}, bottomKinds(KeyPlan.symbols(Layouts.EN, 1)));
            KeyPlan.hideKey = false;
            assertArrayEquals(new int[]{KeyPlan.PAGE, KeyPlan.PUNCT, KeyPlan.EMOJI, KeyPlan.SPACE, KeyPlan.PUNCT, KeyPlan.ENTER}, bottomKinds(KeyPlan.symbols(Layouts.EN, 1)));
            KeyPlan.punctBeforeComma = true;
            assertArrayEquals(new int[]{KeyPlan.PAGE, KeyPlan.PUNCT, KeyPlan.PUNCT, KeyPlan.EMOJI, KeyPlan.SPACE, KeyPlan.ENTER}, bottomKinds(KeyPlan.symbols(Layouts.EN, 1)));
            KeyPlan.punctBeforeComma = false; KeyPlan.punctLeft = true;
            assertArrayEquals(new int[]{KeyPlan.PAGE, KeyPlan.PUNCT, KeyPlan.PUNCT, KeyPlan.EMOJI, KeyPlan.SPACE, KeyPlan.ENTER}, bottomKinds(KeyPlan.symbols(Layouts.EN, 1)));
        } finally {
            KeyPlan.punctLeft = left; KeyPlan.punctBeforeComma = before; KeyPlan.hideKey = hide;
        }
    }
}
