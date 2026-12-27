package com.mysticlight.keyboard;

import static org.junit.Assert.*;
import org.junit.Test;

import android.content.ContextWrapper;
import java.io.ByteArrayInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileOutputStream;

public class LexFormatTest {
    private static Lexicon load(final File dir, String lang) {
        return Lexicon.load(new ContextWrapper(null) { @Override public File getFilesDir() { return dir; } }, lang);
    }

    private static Lexicon build(String lang, StringBuilder list) throws Exception {
        File dir = Fixtures.tmp();
        LexBuilder.build(lang, new ByteArrayInputStream(list.toString().getBytes("UTF-8")), 200000, new File(dir, "lex_" + lang + ".lex"));
        return load(dir, lang);
    }

    @Test public void longPrefixesAndTailsSurvivePacking() throws Exception {
        String[] words = {"a", "abcdefghijklmnop", "abcdefghijklmnopq", "abcdefghijklmnopqrstuvwx", "b", "zyxwvutsrqponmlkjihgfe"};
        StringBuilder sb = new StringBuilder(Fixtures.list(new String[0], 1500));
        for (String w : words) sb.append(w).append(" 9\n");
        Lexicon lx = build("en", sb);
        for (String w : words) assertTrue(w, w.length() == 1 || lx.contains(w));
    }

    @Test public void oldFilesStillLoad() throws Exception {
        File dir = Fixtures.tmp();
        try (DataOutputStream o = new DataOutputStream(new FileOutputStream(new File(dir, "lex_en.lex")))) {
            o.writeInt(LexBuilder.MAGIC_V4);
            o.writeInt(2);
            o.writeInt(5);
            o.writeInt(7);
            o.writeByte(3);
            o.writeChar('a');
            o.writeChar('b');
            o.writeChar('c');
            o.write(new byte[]{9, 8});
            o.write(new byte[]{0, 1, 2, 0, 2, 3, 0});
        }
        Lexicon lx = load(dir, "en");
        assertTrue(lx.contains("ab"));
        assertTrue(lx.contains("abc"));
    }

    @Test public void apostropheWordsAreKeptAndRestored() throws Exception {
        StringBuilder sb = new StringBuilder("п\u2019ять 900000\nм'яч 800000\n'перед 5\nзад' 5\n");
        String a = "бвгдклмнпрст", v = "аеиоу";
        for (int i = 0; i < 1500; i++) sb.append(a.charAt(i % 12)).append(v.charAt(i % 5)).append(a.charAt(i / 12 % 12)).append(v.charAt(i / 60 % 5)).append(a.charAt(i / 300 % 12)).append(" 3\n");
        Lexicon lx = build("uk", sb);
        assertTrue(lx.contains("п'ять"));
        assertTrue(lx.contains("м'яч"));
        assertEquals("п'ять", lx.correct("пять", 1000000000L));
        assertEquals("м'яч", lx.correct("мяч", 1000000000L));
    }
}
