package com.mysticlight.keyboard;

import static org.junit.Assert.*;
import org.junit.Test;

import java.io.File;
import java.nio.ByteBuffer;

public class FontsTest {
    private static File font(int from, int to) throws Exception {
        ByteBuffer b = ByteBuffer.allocate(64);
        b.putInt(0x00010000).putShort((short) 1).putShort((short) 0).putShort((short) 0).putShort((short) 0);
        b.putInt(0x636D6170).putInt(0).putInt(28).putInt(36);
        b.putShort((short) 0).putShort((short) 1).putShort((short) 3).putShort((short) 1).putInt(12);
        b.putShort((short) 4).putShort((short) 24).putShort((short) 0).putShort((short) 2).putShort((short) 0).putShort((short) 0).putShort((short) 0);
        b.putShort((short) to).putShort((short) 0).putShort((short) from);
        File f = File.createTempFile("font", ".ttf");
        f.deleteOnExit();
        java.nio.file.Files.write(f.toPath(), b.array());
        return f;
    }

    @Test public void coverageFollowsTheCharacterMap() throws Exception {
        assertTrue(Fonts.covers(font('a', 0x0500), 'a', 0x0416));
        assertFalse(Fonts.covers(font('a', 'z'), 'a', 0x0416));
    }

    @Test public void damagedFontsAreIgnored() throws Exception {
        java.util.Random r = new java.util.Random(12);
        File f = font('a', 'z');
        byte[] good = java.nio.file.Files.readAllBytes(f.toPath());
        for (int i = 0; i < 3000; i++) {
            byte[] bad = i % 2 == 0 ? java.util.Arrays.copyOf(good, r.nextInt(good.length)) : good.clone();
            if (bad.length > 0) bad[r.nextInt(bad.length)] ^= 1 << r.nextInt(8);
            java.nio.file.Files.write(f.toPath(), bad);
            Fonts.covers(f, 'a');
        }
    }

    @Test public void namesAreParsedAndSafe() {
        assertEquals("Lora", Fonts.title("+Lora-Regular.ttf +i"));
        assertEquals(2, Fonts.style("serif +i"));
        assertEquals("serif", Fonts.family("serif +b"));
        assertTrue(Fonts.candidate("Lora-Regular.ttf"));
        assertFalse(Fonts.candidate("Lora-Bold.ttf"));
        assertFalse(Fonts.candidate("../x.ttf"));
        assertFalse(Fonts.candidate("NotoColorEmoji.ttf"));
    }
}
