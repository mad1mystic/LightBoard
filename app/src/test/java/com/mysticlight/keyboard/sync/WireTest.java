package com.mysticlight.keyboard.sync;

import static org.junit.Assert.*;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.Arrays;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.Timeout;

public class WireTest {
    @Rule public Timeout globalTimeout = Timeout.seconds(15);

    private static byte[] hex(String s) {
        byte[] b = new byte[s.length() / 2];
        for (int i = 0; i < b.length; i++) b[i] = (byte) Integer.parseInt(s.substring(i * 2, i * 2 + 2), 16);
        return b;
    }
    private static String str(byte[] b) { return Wire.base64Url(b); }
    private static void check(boolean ok) { if (!ok) fail(); }

    @Test public void hkdfMatchesRfc5869() throws Exception {
        byte[] ikm = new byte[22]; Arrays.fill(ikm, (byte) 0x0b);
        byte[] salt = hex("000102030405060708090a0b0c");
        byte[] info = hex("f0f1f2f3f4f5f6f7f8f9");
        assertEquals("3cb25f25faacd57a90434f64d0362f2a2d2d0a90cf1a5a4c5db02d56ecc4c5bf34007208d5b887185865",
                bytesHex(Wire.hkdf(salt, ikm, info, 42)));
    }

    private static String bytesHex(byte[] b) {
        StringBuilder s = new StringBuilder();
        for (byte x : b) s.append(String.format("%02x", x));
        return s.toString();
    }

    @Test public void aesGcmRoundTripAndTamper() throws Exception {
        byte[] key = new byte[32]; Arrays.fill(key, (byte) 7);
        byte[] nonce = new byte[12]; nonce[11] = 1;
        byte[] aad = {0, 0, 0, 4};
        byte[] plain = "hello clip".getBytes(StandardCharsets.UTF_8);
        byte[] enc = Wire.aesSeal(key, nonce, aad, plain);
        assertArrayEquals(plain, Wire.aesOpen(key, nonce, aad, enc));
        byte[] bad = enc.clone(); bad[0] ^= 1;
        try { Wire.aesOpen(key, nonce, aad, bad); fail(); } catch (GeneralSecurityException expected) { }
        byte[] badAad = {0, 0, 0, 5};
        try { Wire.aesOpen(key, nonce, badAad, enc); fail(); } catch (GeneralSecurityException expected) { }
    }

    @Test public void frameCipherRejectsWrongCounterAndReplay() throws Exception {
        byte[] key = new byte[32]; Arrays.fill(key, (byte) 3);
        Wire.FrameCipher a = new Wire.FrameCipher(key), b = new Wire.FrameCipher(key);
        byte[] f0 = a.seal("one".getBytes(StandardCharsets.UTF_8));
        byte[] f1 = a.seal("two".getBytes(StandardCharsets.UTF_8));
        try { b.open(f1); fail(); } catch (GeneralSecurityException expected) { }
        Wire.FrameCipher c = new Wire.FrameCipher(key);
        assertArrayEquals("one".getBytes(StandardCharsets.UTF_8), c.open(f0));
        try { c.open(f0); fail(); } catch (GeneralSecurityException expected) { }
        try { c.open(f1); fail(); } catch (GeneralSecurityException expected) { }
        Wire.FrameCipher d = new Wire.FrameCipher(key);
        assertArrayEquals("one".getBytes(StandardCharsets.UTF_8), d.open(f0));
        assertArrayEquals("two".getBytes(StandardCharsets.UTF_8), d.open(f1));
    }

    @Test public void framingRejectsOversizeBeforeAllocating() throws Exception {
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        try { Wire.writeFrame(bo, new byte[Wire.MAX_PAYLOAD + 1]); fail(); } catch (java.io.IOException expected) { }
        byte[] huge = new byte[]{0, 2, 0, 1};
        try { Wire.readFrame(new ByteArrayInputStream(huge)); fail(); } catch (java.io.IOException expected) { }
        Wire.writeFrame(bo, new byte[]{1, 2, 3});
        assertArrayEquals(new byte[]{1, 2, 3}, Wire.readFrame(new ByteArrayInputStream(bo.toByteArray())));
    }

    @Test public void noPlaintextOnTheWireAndOldCountersRejected() throws Exception {
        byte[] key = new byte[32]; Arrays.fill(key, (byte) 9);
        String secret = "meeting at 9pm secret";
        byte[] inner = Wire.clipInner(Wire.random(8), 123L, secret);
        byte[] frame = new Wire.FrameCipher(key).seal(inner);
        byte[] needle = secret.getBytes(StandardCharsets.UTF_8);
        for (int i = 0; i + needle.length <= frame.length; i++) {
            if (Arrays.equals(Arrays.copyOfRange(frame, i, i + needle.length), needle)) fail();
        }
        assertFalse(new String(frame, StandardCharsets.ISO_8859_1).contains(secret));
        Wire.Message m = Wire.parseInner(inner);
        assertEquals(Wire.TYPE_CLIP, m.type);
        assertEquals(123L, m.ts);
        assertEquals(secret, m.text);
        check(Arrays.equals(m.id, Arrays.copyOfRange(inner, 1, 9)));
        byte[] ack = Wire.ackInner(m.id);
        assertEquals(Wire.TYPE_ACK, Wire.parseInner(ack).type);
        assertArrayEquals(m.id, Wire.parseInner(ack).id);
        try { Wire.clipInner(m.id, 1L, new String(new char[100001]).replace('\0', 'a')); fail(); } catch (GeneralSecurityException expected) { }
    }

    @Test public void base64UrlRoundTripAndPadding() throws Exception {
        for (int n = 0; n < 40; n++) {
            byte[] b = Wire.random(n);
            assertArrayEquals(b, Wire.fromBase64Url(str(b)));
        }
        try { Wire.fromBase64Url("a"); fail(); } catch (GeneralSecurityException expected) { }
        try { Wire.fromBase64Url("ab*c"); fail(); } catch (GeneralSecurityException expected) { }
    }
}
