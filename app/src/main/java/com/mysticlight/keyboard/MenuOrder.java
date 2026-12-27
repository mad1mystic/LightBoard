package com.mysticlight.keyboard;

final class MenuOrder {
    private MenuOrder() { }

    static final int N = 9;
    static final String DEFAULT = "0123";

    static int[] parse(String s) {
        int[] def = {0, 1, 2, 3};
        if (s == null || s.isEmpty() || s.length() > N) return def;
        boolean[] seen = new boolean[N];
        int[] r = new int[s.length()];
        for (int i = 0; i < r.length; i++) {
            int v = s.charAt(i) - '0';
            if (v < 0 || v >= N || seen[v]) return def;
            seen[v] = true;
            r[i] = v;
        }
        return r;
    }

    static String encode(int[] o) {
        StringBuilder sb = new StringBuilder(N);
        for (int v : o) sb.append((char) ('0' + v));
        return sb.toString();
    }
}
