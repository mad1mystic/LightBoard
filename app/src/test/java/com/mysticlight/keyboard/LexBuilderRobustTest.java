package com.mysticlight.keyboard;

import static org.junit.Assert.*;
import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;

public class LexBuilderRobustTest {
    private static void tryBuild(byte[] in) throws Exception {
        try { LexBuilder.build("en", new ByteArrayInputStream(in), 1000, new File(Fixtures.tmp(), "lex_en.lex")); }
        catch (IOException expected) { }
    }

    @Test public void hostileInputIsRejectedOrBuilt() throws Exception {
        tryBuild(new byte[0]);
        tryBuild(new byte[100000]);
        java.util.Random r = new java.util.Random(9);
        for (int i = 0; i < 40; i++) { byte[] b = new byte[r.nextInt(20000)]; r.nextBytes(b); tryBuild(b); }
        tryBuild("hello 999999999999999999999999\nworld -5\nabc\n\n   \nx/YZ 3\n".getBytes("UTF-8"));
    }

    @Test public void damagedDictionaryFileDoesNotCrash() throws Exception {
        final File dir = Fixtures.tmp();
        File f = new File(dir, "lex_en.lex");
        LexBuilder.build("en", new ByteArrayInputStream(Fixtures.list(new String[]{"hello"}, 2000).getBytes("UTF-8")), 1000, f);
        byte[] good = java.nio.file.Files.readAllBytes(f.toPath());
        java.util.Random r = new java.util.Random(4);
        for (int i = 0; i < 150; i++) {
            byte[] bad = i % 2 == 0 ? java.util.Arrays.copyOf(good, r.nextInt(good.length)) : good.clone();
            if (i % 2 == 1) for (int k = 0; k < 4; k++) bad[r.nextInt(bad.length)] ^= 1 << r.nextInt(8);
            java.nio.file.Files.write(f.toPath(), bad);
            Lexicon lx = Lexicon.load(new android.content.ContextWrapper(null) { @Override public File getFilesDir() { return dir; } }, "en");
            if (lx != null) { lx.correct("helo"); lx.suggest("he", new String[3]); }
        }
    }
}
