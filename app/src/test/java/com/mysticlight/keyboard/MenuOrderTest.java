package com.mysticlight.keyboard;

import static org.junit.Assert.*;
import org.junit.Test;

public class MenuOrderTest {
    @Test public void defaultIsIdentity() {
        int[] o = MenuOrder.parse(MenuOrder.DEFAULT);
        for (int i = 0; i < o.length; i++) assertEquals(i, o[i]);
    }

    @Test public void roundTrip() {
        int[] o = {3, 1, 0, 2};
        assertEquals("3102", MenuOrder.encode(o));
        int[] p = MenuOrder.parse("3102");
        for (int i = 0; i < 4; i++) assertEquals(o[i], p[i]);
    }
}
