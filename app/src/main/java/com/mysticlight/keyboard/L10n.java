package com.mysticlight.keyboard;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Locale;

final class L10n {
    private L10n() { }

    static final String[] LANGS = {"ru", "en", "uk", "de", "es", "pt", "fr", "it", "tr", "pl", "id", "vi"};

    private static BufferedReader reader() {
        return new BufferedReader(new InputStreamReader(L10n.class.getResourceAsStream("/l10n.tsv"), StandardCharsets.UTF_8));
    }

    private static HashMap<String, String> map;
    private static String cur;

    static void set(String pref) {
        String l = pref == null || pref.equals("auto") ? Locale.getDefault().getLanguage() : pref;
        if (l.equals("in")) l = "id";
        if (l.equals(cur)) return;
        cur = l;
        int col = 1;
        for (int i = 0; i < LANGS.length; i++) if (LANGS[i].equals(l)) { col = i; break; }
        if (col == 0) { map = null; return; }
        HashMap<String, String> m = new HashMap<>(640);
        try (BufferedReader br = reader()) {
            String[] keys = br.readLine().split("\t", -1);
            String line = null;
            for (int i = 0; i < col; i++) line = br.readLine();
            String[] values = line.split("\t", -1);
            for (int i = 0; i < keys.length && i < values.length; i++) m.put(keys[i], values[i]);
        } catch (IOException | RuntimeException ignored) { }
        map = m;
    }

    static String t(String ru) {
        if (map == null) return ru;
        String v = map.get(ru);
        return v == null ? ru : v;
    }
}
