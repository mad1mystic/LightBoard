package com.mysticlight.keyboard;

import static org.junit.Assert.*;
import org.junit.Test;

import java.io.File;
import java.nio.file.Files;

public class SourceRulesTest {
    private static boolean hasComment(String s) {
        for (int i = 0; i + 1 < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '"' || c == '\'') {
                for (i++; i < s.length() && s.charAt(i) != c; i++) if (s.charAt(i) == '\\') i++;
            } else if (c == '/' && (s.charAt(i + 1) == '/' || s.charAt(i + 1) == '*')) return true;
        }
        return false;
    }

    @Test public void appSourcesHaveNoCommentsOrDebugLogs() throws Exception {
        File[] all = new File("src/main/java/com/mysticlight/keyboard").listFiles();
        assertNotNull(all);
        for (File f : all) {
            String s = new String(Files.readAllBytes(f.toPath()), "UTF-8");
            assertFalse(f.getName(), hasComment(s));
            assertFalse(f.getName(), s.contains("Log.d(") || s.contains("Log.v(") || s.contains("printStackTrace("));
        }
    }
}
