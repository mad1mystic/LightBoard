package com.mysticlight.keyboard;

import android.content.ContextWrapper;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.util.Random;

final class Fixtures {
    static File tmp() throws Exception {
        File d = java.nio.file.Files.createTempDirectory("lb").toFile();
        d.deleteOnExit();
        return d;
    }

    static String list(String[] top, int filler) {
        StringBuilder sb = new StringBuilder();
        int f = 1000000;
        for (String w : top) sb.append(w).append(' ').append(f--).append('\n');
        Random r = new Random(7);
        String cons = "bcdfghklmnprstvz", vow = "aeiou";
        for (int i = 0; i < filler; i++) {
            StringBuilder w = new StringBuilder();
            int syl = 2 + r.nextInt(3);
            for (int s = 0; s < syl; s++) w.append(cons.charAt(r.nextInt(16))).append(vow.charAt(r.nextInt(5)));
            sb.append(w).append(' ').append(Math.max(1, 500 - i / 20)).append('\n');
        }
        return sb.toString();
    }

    static Lexicon lexicon(String lang, String[] top, int filler) throws Exception {
        final File dir = tmp();
        LexBuilder.build(lang, new ByteArrayInputStream(list(top, filler).getBytes("UTF-8")), 200000, new File(dir, "lex_" + lang + ".lex"));
        return Lexicon.load(new ContextWrapper(null) { @Override public File getFilesDir() { return dir; } }, lang);
    }
}
