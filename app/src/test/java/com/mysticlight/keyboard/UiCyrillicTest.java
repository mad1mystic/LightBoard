package com.mysticlight.keyboard;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.BufferedReader;
import java.io.File;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import org.junit.Test;

public class UiCyrillicTest {
    private static final Set<String> DATA_FILES = new HashSet<>(Arrays.asList(
            "Layouts.java", "Learner.java", "SmsReceiver.java", "KeyPlan.java", "Calc.java", "Pics.java"));

    private static boolean cyrillic(String s) {
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c >= 0x0400 && c <= 0x04FF) return true;
        }
        return false;
    }

    private static Map<String, String> translations() throws Exception {
        HashMap<String, String> out = new HashMap<>();
        try (BufferedReader br = new BufferedReader(new InputStreamReader(
                L10n.class.getResourceAsStream("/l10n.tsv"), StandardCharsets.UTF_8))) {
            String[] keys = br.readLine().split("\t", -1);
            String[] en = br.readLine().split("\t", -1);
            for (int i = 0; i < keys.length && i < en.length; i++) out.put(keys[i], en[i]);
        }
        return out;
    }

    private static boolean languageData(String file, String literal) {
        if (DATA_FILES.contains(file)) return true;
        return "EmojiView.java".equals(file) && literal.startsWith("lov,");
    }

    @Test public void everyCyrillicUiLiteralHasKeyAndEnglishValue() throws Exception {
        Map<String, String> en = translations();
        File[] files = new File("src/main/java/com/mysticlight/keyboard").listFiles();
        assertTrue(files != null && files.length > 0);
        for (File f : files) {
            if (!f.getName().endsWith(".java")) continue;
            String src = new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
            int n = src.length();
            for (int i = 0; i < n; i++) {
                if (src.charAt(i) != '"') continue;
                StringBuilder sb = new StringBuilder();
                int j = i + 1;
                for (; j < n; j++) {
                    char c = src.charAt(j);
                    if (c == '\\' && j + 1 < n) { sb.append(src.charAt(++j)); continue; }
                    if (c == '"') break;
                    sb.append(c);
                }
                i = j;
                String lit = sb.toString();
                if (!cyrillic(lit) || languageData(f.getName(), lit)) continue;
                assertTrue(f.getName() + ": missing key " + lit, en.containsKey(lit));
                String v = en.get(lit);
                assertTrue(f.getName() + ": empty English for " + lit, v != null && !v.trim().isEmpty());
                assertFalse(f.getName() + ": English still Cyrillic for " + lit, cyrillic(v));
            }
        }
    }
}
