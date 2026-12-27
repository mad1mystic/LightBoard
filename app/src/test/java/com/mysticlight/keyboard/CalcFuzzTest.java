package com.mysticlight.keyboard;

import static org.junit.Assert.*;
import org.junit.Test;

public class CalcFuzzTest {
    @Test public void randomInputNeverThrows() {
        java.util.Random r = new java.util.Random(1);
        String a = "0123456789+-*/^().,%= xe";
        for (int i = 0; i < 100000; i++) {
            StringBuilder s = new StringBuilder();
            for (int n = r.nextInt(40); n > 0; n--) s.append(a.charAt(r.nextInt(a.length())));
            Calc.solve(s.append('='));
        }
    }

    @Test public void deepNestingAndHugeValuesAreSafe() {
        StringBuilder s = new StringBuilder();
        for (int i = 0; i < 5000; i++) s.append('(');
        Calc.solve(s.append("1="));
        Calc.solve("9^9^9^9=");
        Calc.solve("1/0=");
    }
}
