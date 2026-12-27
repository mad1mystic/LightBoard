package com.mysticlight.keyboard;

import static org.junit.Assert.*;
import java.util.HashSet;
import org.junit.Test;

public class L10nTest {
    private static String[][] table() {
        java.util.ArrayList<String[]> rows = new java.util.ArrayList<>();
        try (java.io.BufferedReader br = new java.io.BufferedReader(new java.io.InputStreamReader(L10n.class.getResourceAsStream("/l10n.tsv"), java.nio.charset.StandardCharsets.UTF_8))) {
            java.util.ArrayList<String[]> langs = new java.util.ArrayList<>();
            for (String line = br.readLine(); line != null; line = br.readLine()) langs.add(line.split("\t", -1));
            for (String[] l : langs) assertEquals((long) langs.get(0).length, (long) l.length);
            for (int k = 0; k < langs.get(0).length; k++) {
                String[] r = new String[langs.size()];
                for (int i = 0; i < r.length; i++) r[i] = langs.get(i)[k];
                rows.add(r);
            }
        } catch (java.io.IOException e) { throw new RuntimeException(e); }
        return rows.toArray(new String[0][]);
    }

    @Test public void everyRowHasAllLanguagesAndNoDuplicates() throws Exception {
        HashSet<String> seen = new HashSet<>();
        for (String[] r : table()) {
            assertEquals((long) L10n.LANGS.length, (long) r.length);
            assertTrue("duplicate key " + r[0], seen.add(r[0]));
            for (int i = 1; i < r.length; i++) assertTrue("empty translation " + r[0] + " / " + L10n.LANGS[i], !r[i].trim().isEmpty());
        }
    }

    @Test public void translatesNewStrings() {
        L10n.set("de");
        assertEquals("Wörterbücher", L10n.t("Словари"));
        L10n.set("vi");
        assertEquals("Từ điển", L10n.t("Словари"));
        L10n.set("ru");
        assertEquals("Dictionaries", L10n.t("Словари"));
        L10n.set("hinglish");
        assertEquals("Dictionaries", L10n.t("Словари"));
    }

    @Test public void fallbacksAndAliases() {
        L10n.set("xx");
        assertEquals("Clipboard", L10n.t("Буфер обмена"));
        assertEquals("нет такой", L10n.t("нет такой"));
        L10n.set("vi");
        assertEquals("Hoàn tác", L10n.t("Отменить"));
        L10n.set("in");
        assertEquals("Urungkan", L10n.t("Отменить"));
    }
}
