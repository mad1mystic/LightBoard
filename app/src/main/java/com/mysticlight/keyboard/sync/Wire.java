package com.mysticlight.keyboard.sync;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.KeyPairGenerator;
import java.security.MessageDigest;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.SecureRandom;
import java.security.Signature;
import java.security.interfaces.ECPublicKey;
import java.security.spec.ECGenParameterSpec;
import java.security.spec.ECParameterSpec;
import java.security.spec.ECPoint;
import java.security.spec.ECPublicKeySpec;
import java.security.spec.EllipticCurve;
import java.util.Arrays;
import javax.crypto.Cipher;
import javax.crypto.KeyAgreement;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/** Wire format and cryptographic primitives for ClipSync. No Android APIs here. */
public final class Wire {
    private Wire() { }

    public static final int MAX_PAYLOAD = 131072, MAX_TEXT = 100000;
    public static final byte TYPE_CLIP = 1, TYPE_ACK = 2;
    private static final char[] B64 = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_".toCharArray();
    private static final int[] B64V = new int[128];
    static {
        Arrays.fill(B64V, -1);
        for (int i = 0; i < B64.length; i++) B64V[B64[i]] = i;
    }

    public static String base64Url(byte[] b) {
        StringBuilder s = new StringBuilder((b.length * 4 + 2) / 3);
        for (int i = 0; i < b.length; i += 3) {
            int n = (b[i] & 0xFF) << 16;
            int rem = b.length - i;
            if (rem > 1) n |= (b[i + 1] & 0xFF) << 8;
            if (rem > 2) n |= b[i + 2] & 0xFF;
            s.append(B64[(n >>> 18) & 63]).append(B64[(n >>> 12) & 63]);
            if (rem > 1) s.append(B64[(n >>> 6) & 63]);
            if (rem > 2) s.append(B64[n & 63]);
        }
        return s.toString();
    }

    public static byte[] fromBase64Url(String s) throws GeneralSecurityException {
        if (s == null) throw new GeneralSecurityException("bad base64");
        int n = s.length(), pad = n & 3;
        if (pad == 1) throw new GeneralSecurityException("bad base64");
        byte[] out = new byte[n / 4 * 3 + (pad == 2 ? 1 : pad == 3 ? 2 : 0)];
        int o = 0, acc = 0, bits = 0;
        for (int i = 0; i < n; i++) {
            char c = s.charAt(i);
            int v = c < 128 ? B64V[c] : -1;
            if (v < 0) throw new GeneralSecurityException("bad base64");
            acc = (acc << 6) | v;
            bits += 6;
            if (bits >= 8) {
                bits -= 8;
                out[o++] = (byte) (acc >>> bits);
                acc &= (1 << bits) - 1;
            }
        }
        if (bits > 0 && acc != 0) throw new GeneralSecurityException("bad base64");
        return out;
    }

    public static byte[] sha256(byte[]... parts) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            for (byte[] p : parts) if (p != null) md.update(p);
            return md.digest();
        } catch (GeneralSecurityException e) { throw new IllegalStateException(e); }
    }

    public static byte[] hmac(byte[] key, byte[]... parts) {
        try {
            Mac m = Mac.getInstance("HmacSHA256");
            m.init(new SecretKeySpec(key, "HmacSHA256"));
            for (byte[] p : parts) if (p != null) m.update(p);
            return m.doFinal();
        } catch (GeneralSecurityException e) { throw new IllegalStateException(e); }
    }

    public static byte[] hkdfExtract(byte[] salt, byte[] ikm) {
        return hmac(salt == null || salt.length == 0 ? new byte[32] : salt, ikm);
    }

    public static byte[] hkdfExpand(byte[] prk, byte[] info, int len) throws GeneralSecurityException {
        if (len < 0 || len > 255 * 32) throw new GeneralSecurityException("hkdf length");
        byte[] out = new byte[len];
        byte[] t = new byte[0];
        int o = 0;
        for (int i = 1; o < len; i++) {
            t = hmac(prk, t, info, new byte[]{(byte) i});
            int c = Math.min(t.length, len - o);
            System.arraycopy(t, 0, out, o, c);
            o += c;
        }
        return out;
    }

    public static byte[] hkdf(byte[] salt, byte[] ikm, byte[] info, int len) throws GeneralSecurityException {
        return hkdfExpand(hkdfExtract(salt, ikm), info, len);
    }

    public static byte[] ecPublicBytes(PublicKey k) {
        ECPoint w = ((ECPublicKey) k).getW();
        byte[] out = new byte[65];
        out[0] = 4;
        putFixed(out, 1, w.getAffineX(), 32);
        putFixed(out, 33, w.getAffineY(), 32);
        return out;
    }

    public static PublicKey parseEcPublic(byte[] b) throws GeneralSecurityException {
        if (b == null || b.length != 65 || b[0] != 4) throw new GeneralSecurityException("bad point");
        ECPublicKeySpec spec = new ECPublicKeySpec(pointFor(b), p256());
        try {
            return KeyFactory.getInstance("EC").generatePublic(spec);
        } catch (GeneralSecurityException e) {
            throw e;
        } catch (RuntimeException e) {
            throw new GeneralSecurityException("bad point");
        }
    }

    private static ECPoint pointFor(byte[] b) throws GeneralSecurityException {
        ECParameterSpec p = p256();
        EllipticCurve c = p.getCurve();
        BigInteger x = new BigInteger(1, Arrays.copyOfRange(b, 1, 33));
        BigInteger y = new BigInteger(1, Arrays.copyOfRange(b, 33, 65));
        BigInteger mod = ((java.security.spec.ECFieldFp) c.getField()).getP();
        if (x.compareTo(mod) >= 0 || y.compareTo(mod) >= 0) throw new GeneralSecurityException("off curve");
        BigInteger lhs = y.multiply(y).mod(mod);
        BigInteger rhs = x.multiply(x).mod(mod).multiply(x).add(c.getA().multiply(x)).add(c.getB()).mod(mod);
        if (!lhs.equals(rhs)) throw new GeneralSecurityException("off curve");
        return new ECPoint(x, y);
    }

    private static ECParameterSpec p256() throws GeneralSecurityException {
        java.security.AlgorithmParameters ap = java.security.AlgorithmParameters.getInstance("EC");
        ap.init(new ECGenParameterSpec("secp256r1"));
        return ap.getParameterSpec(ECParameterSpec.class);
    }

    private static void putFixed(byte[] out, int off, BigInteger v, int len) {
        byte[] b = v.toByteArray();
        int copy = Math.min(b.length, len);
        int src = b.length - copy;
        if (copy == len && b[0] == 0) { src++; copy--; }
        System.arraycopy(b, src, out, off + len - copy, copy);
    }

    public static java.security.KeyPair generateEc() throws GeneralSecurityException {
        KeyPairGenerator g = KeyPairGenerator.getInstance("EC");
        g.initialize(new ECGenParameterSpec("secp256r1"), new SecureRandom());
        return g.generateKeyPair();
    }

    public static byte[] ecdh(PrivateKey mine, PublicKey theirs) throws GeneralSecurityException {
        KeyAgreement ka = KeyAgreement.getInstance("ECDH");
        ka.init(mine);
        ka.doPhase(theirs, true);
        return ka.generateSecret();
    }

    public static byte[] signEc(PrivateKey k, byte[] data) throws GeneralSecurityException {
        Signature s = Signature.getInstance("SHA256withECDSA");
        s.initSign(k);
        s.update(data);
        return s.sign();
    }

    public static boolean verifyEc(PublicKey k, byte[] data, byte[] sig) {
        try {
            Signature s = Signature.getInstance("SHA256withECDSA");
            s.initVerify(k);
            s.update(data);
            return s.verify(sig);
        } catch (GeneralSecurityException | RuntimeException e) { return false; }
    }

    public static byte[] aesSeal(byte[] key, byte[] nonce, byte[] aad, byte[] plain) throws GeneralSecurityException {
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, nonce));
        if (aad != null) c.updateAAD(aad);
        return c.doFinal(plain);
    }

    public static byte[] aesOpen(byte[] key, byte[] nonce, byte[] aad, byte[] sealed) throws GeneralSecurityException {
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.DECRYPT_MODE, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, nonce));
        if (aad != null) c.updateAAD(aad);
        return c.doFinal(sealed);
    }

    private static byte[] nonce(long n) {
        byte[] b = new byte[12];
        for (int i = 0; i < 8; i++) b[4 + i] = (byte) (n >>> (56 - 8 * i));
        return b;
    }

    private static byte[] len4(int n) {
        return new byte[]{(byte) (n >>> 24), (byte) (n >>> 16), (byte) (n >>> 8), (byte) n};
    }

    /** One direction of an encrypted session: strictly increasing counters in both directions. */
    public static final class FrameCipher {
        private final byte[] key;
        private long tx, rx;

        public FrameCipher(byte[] key) { this.key = key; }

        public synchronized byte[] seal(byte[] plain) throws GeneralSecurityException {
            if (plain.length > MAX_PAYLOAD - 16) throw new GeneralSecurityException("too big");
            byte[] body = aesSeal(key, nonce(tx), len4(plain.length + 16), plain);
            tx++;
            return body;
        }

        public synchronized byte[] open(byte[] sealed) throws GeneralSecurityException {
            if (sealed == null || sealed.length < 16 || sealed.length > MAX_PAYLOAD) throw new GeneralSecurityException("bad frame");
            byte[] plain;
            try {
                plain = aesOpen(key, nonce(rx), len4(sealed.length), sealed);
            } catch (GeneralSecurityException e) {
                rx = -1;
                throw e;
            }
            rx++;
            if (rx == 0) throw new GeneralSecurityException("counter");
            return plain;
        }
    }

    public static void writeFrame(OutputStream out, byte[] payload) throws IOException {
        if (payload == null || payload.length > MAX_PAYLOAD) throw new IOException("frame too large");
        out.write(len4(payload.length));
        out.write(payload);
        out.flush();
    }

    public static byte[] readFrame(InputStream in) throws IOException {
        byte[] h = new byte[4];
        int p = 0;
        while (p < 4) {
            int n = in.read(h, p, 4 - p);
            if (n < 0) {
                if (p == 0) return null;
                throw new IOException("truncated frame");
            }
            p += n;
        }
        long len = ((long) (h[0] & 0xFF) << 24) | ((h[1] & 0xFF) << 16) | ((h[2] & 0xFF) << 8) | (h[3] & 0xFF);
        if (len < 0 || len > MAX_PAYLOAD) throw new IOException("frame too large");
        byte[] out = new byte[(int) len];
        int o = 0;
        while (o < out.length) {
            int n = in.read(out, o, out.length - o);
            if (n < 0) throw new IOException("truncated frame");
            o += n;
        }
        return out;
    }

    public static byte[] clipInner(byte[] id, long ts, String text) throws GeneralSecurityException {
        if (id == null || id.length != 8 || text == null) throw new GeneralSecurityException("bad clip");
        byte[] tb = text.getBytes(StandardCharsets.UTF_8);
        if (tb.length > MAX_TEXT) throw new GeneralSecurityException("clip too long");
        byte[] out = new byte[17 + tb.length];
        out[0] = TYPE_CLIP;
        System.arraycopy(id, 0, out, 1, 8);
        for (int i = 0; i < 8; i++) out[9 + i] = (byte) (ts >>> (56 - 8 * i));
        System.arraycopy(tb, 0, out, 17, tb.length);
        return out;
    }

    public static byte[] ackInner(byte[] id) throws GeneralSecurityException {
        if (id == null || id.length != 8) throw new GeneralSecurityException("bad ack");
        byte[] out = new byte[9];
        out[0] = TYPE_ACK;
        System.arraycopy(id, 0, out, 1, 8);
        return out;
    }

    public static final class Message {
        public final byte type;
        public final byte[] id = new byte[8];
        public final long ts;
        public final String text;

        private Message(byte type, byte[] src, int idOff, long ts, String text) {
            this.type = type;
            System.arraycopy(src, idOff, id, 0, 8);
            this.ts = ts;
            this.text = text;
        }
    }

    public static Message parseInner(byte[] p) throws GeneralSecurityException {
        if (p == null || p.length < 1) throw new GeneralSecurityException("bad message");
        if (p[0] == TYPE_CLIP) {
            if (p.length < 17 || p.length - 17 > MAX_TEXT) throw new GeneralSecurityException("bad clip");
            long ts = 0;
            for (int i = 0; i < 8; i++) ts = (ts << 8) | (p[9 + i] & 0xFF);
            return new Message(TYPE_CLIP, p, 1, ts, new String(p, 17, p.length - 17, StandardCharsets.UTF_8));
        }
        if (p[0] == TYPE_ACK) {
            if (p.length != 9) throw new GeneralSecurityException("bad ack");
            return new Message(TYPE_ACK, p, 1, 0L, null);
        }
        throw new GeneralSecurityException("bad type");
    }

    public static byte[] random(int n) {
        byte[] b = new byte[n];
        new SecureRandom().nextBytes(b);
        return b;
    }
}
