package com.mysticlight.keyboard;

import static org.junit.Assert.*;
import java.lang.reflect.Field;
import java.util.HashSet;
import org.junit.Test;

public class L10nTest {
    private static String[][] table() throws Exception {
        Field f = L10n.class.getDeclaredField("T");
        f.setAccessible(true);
        return (String[][]) f.get(null);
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

    @Test public void everyUiStringPassedToTranslateHasARow() throws Exception {
        java.io.File dir = new java.io.File("src/main/java/com/mysticlight/keyboard");
        if (!dir.isDirectory()) return;
        HashSet<String> keys = new HashSet<>();
        for (String[] r : table()) keys.add(r[0]);
        java.util.regex.Pattern p = java.util.regex.Pattern.compile("(?:L10n\\.t|(?<![.\\w])t)\\(\"((?:[^\"\\\\]|\\\\.)*)\"\\)");
        StringBuilder missing = new StringBuilder();
        java.io.File[] files = dir.listFiles();
        assertNotNull(files);
        for (java.io.File f : files) {
            if (!f.getName().endsWith(".java") || f.getName().equals("L10n.java")) continue;
            String src = new String(java.nio.file.Files.readAllBytes(f.toPath()), java.nio.charset.StandardCharsets.UTF_8);
            java.util.regex.Matcher m = p.matcher(src);
            while (m.find()) {
                String k = m.group(1).replace("\\\"", "\"");
                if (!k.matches("(?s)[^\\p{L}]*") && !keys.contains(k)) missing.append(f.getName()).append(": ").append(k).append('\n');
            }
        }
        assertEquals("Strings passed to t() without a translation row:\n" + missing, 0, missing.length());
    }
}
