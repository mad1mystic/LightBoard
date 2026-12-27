package com.mysticlight.keyboard;

import java.text.Normalizer;
import java.util.ArrayList;

final class Telex {
    private Telex() { }

    private static final String TONES = "sfrxj", MARKS = "\u0301\u0300\u0309\u0303\u0323", SHAPES = "\u0302\u0306\u031B", VOW = "aeiouy";

    static String apply(String word, char key) {
        char k = Character.toLowerCase(key);
        boolean up = Character.isUpperCase(key);
        ArrayList<String> u = units(word);
        int n = u.size();
        if (TONES.indexOf(k) >= 0 || k == 'z') return n == 0 ? null : tone(u, k == 'z' ? 0 : MARKS.charAt(TONES.indexOf(k)));
        String last = n > 0 ? u.get(n - 1) : "";
        char b = n > 0 ? Character.toLowerCase(bc(last)) : 0;
        char sh = n > 0 ? find(last, SHAPES) : 0;
        if (k == 'd') {
            if (b != 'd' || n == 0) return null;
            u.set(n - 1, Character.isUpperCase(bc(last)) ? "\u0110" : "\u0111");
            return join(u);
        }
        if (k == 'w') {
            if (n > 0 && sh == 0 && (b == 'a' || b == 'o' || b == 'u')) {
                char shape = b == 'a' ? '\u0306' : '\u031B';
                u.set(n - 1, make(bc(last), shape, find(last, MARKS)));
                if (b == 'o' && n > 1 && Character.toLowerCase(bc(u.get(n - 2))) == 'u' && find(u.get(n - 2), SHAPES) == 0 && (n < 3 || Character.toLowerCase(bc(u.get(n - 3))) != 'q'))
                    u.set(n - 2, make(bc(u.get(n - 2)), '\u031B', find(u.get(n - 2), MARKS)));
                return join(u);
            }
            if (n > 0 && sh != 0 && (b == 'a' || b == 'o' || b == 'u')) return null;
            return join(u) + (up ? "\u01AF" : "\u01B0");
        }
        if ((k == 'a' || k == 'e' || k == 'o') && b == k && sh == 0) {
            u.set(n - 1, make(bc(last), '\u0302', find(last, MARKS)));
            return join(u);
        }
        return null;
    }

    private static String tone(ArrayList<String> u, char mark) {
        int n = u.size(), s = -1, e = -1;
        for (int i = 0; i < n; i++) {
            char b = Character.toLowerCase(bc(u.get(i)));
            boolean v = VOW.indexOf(b) >= 0;
            char p = i > 0 ? Character.toLowerCase(bc(u.get(i - 1))) : 0;
            if (v && b == 'u' && p == 'q') v = false;
            if (v && b == 'i' && p == 'g' && i + 1 < n && VOW.indexOf(Character.toLowerCase(bc(u.get(i + 1)))) >= 0) v = false;
            if (v) { if (s < 0) s = i; e = i; } else if (s >= 0) break;
        }
        if (s < 0) return null;
        int len = e - s + 1, at = s, mk = -1;
        for (int i = s; i <= e; i++) if (find(u.get(i), SHAPES) != 0) mk = i;
        if (mk >= 0) at = mk;
        else if (len == 3) at = s + 1;
        else if (len == 2) at = e < n - 1 ? e : s;
        String cur = u.get(at);
        if (mark == 0 && find(cur, MARKS) == 0) return null;
        u.set(at, make(bc(cur), find(cur, SHAPES), mark));
        return join(u);
    }

    private static char bc(String unit) { return Normalizer.normalize(unit, Normalizer.Form.NFD).charAt(0); }

    private static char find(String unit, String set) {
        String d = Normalizer.normalize(unit, Normalizer.Form.NFD);
        for (int i = 1; i < d.length(); i++) if (set.indexOf(d.charAt(i)) >= 0) return d.charAt(i);
        return 0;
    }

    private static String make(char base, char shape, char tone) {
        StringBuilder sb = new StringBuilder().append(base);
        if (shape != 0) sb.append(shape);
        if (tone != 0) sb.append(tone);
        return Normalizer.normalize(sb, Normalizer.Form.NFC);
    }

    private static ArrayList<String> units(String w) {
        ArrayList<String> r = new ArrayList<>();
        String d = Normalizer.normalize(w, Normalizer.Form.NFD);
        for (int i = 0; i < d.length(); ) {
            int j = i + 1;
            while (j < d.length() && Character.getType(d.charAt(j)) == Character.NON_SPACING_MARK) j++;
            r.add(Normalizer.normalize(d.substring(i, j), Normalizer.Form.NFC));
            i = j;
        }
        return r;
    }

    private static String join(ArrayList<String> u) {
        StringBuilder sb = new StringBuilder();
        for (String s : u) sb.append(s);
        return sb.toString();
    }
}
