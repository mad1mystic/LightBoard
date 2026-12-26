package com.mysticlight.keyboard.sync;

import static org.junit.Assert.*;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.FilterOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.PipedInputStream;
import java.io.PipedOutputStream;
import java.net.InetAddress;
import java.security.KeyPair;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.Timeout;

public class PeerTest {
    @Rule public Timeout globalTimeout = Timeout.seconds(15);

    private static KeyPair[] keys() throws Exception { return new KeyPair[]{Wire.generateEc(), Wire.generateEc()}; }

    private static final class Tee extends FilterOutputStream {
        final ByteArrayOutputStream buf = new ByteArrayOutputStream();
        Tee(OutputStream o) { super(o); }
        @Override public void write(int b) throws IOException { buf.write(b); out.write(b); }
        @Override public void write(byte[] b, int o, int n) throws IOException { buf.write(b, o, n); out.write(b, o, n); }
    }

    private static final class Flip extends FilterOutputStream {
        private int n;
        Flip(OutputStream o) { super(o); }
        @Override public void write(int b) throws IOException {
            n++;
            out.write(n == 20 ? b ^ 1 : b);
        }
        @Override public void write(byte[] b, int o, int len) throws IOException {
            for (int i = 0; i < len; i++) write(b[o + i]);
        }
    }

    private static final class Result {
        Peer.Session a, b;
        Exception ea, eb;
    }

    private static Result run(KeyPair a, KeyPair b, boolean flipB) throws Exception {
        final PipedInputStream ai = new PipedInputStream(), bi = new PipedInputStream();
        final PipedOutputStream ao = new PipedOutputStream(bi), bo = new PipedOutputStream(ai);
        final OutputStream bOut = flipB ? new Flip(bo) : bo;
        ExecutorService ex = Executors.newSingleThreadExecutor();
        final KeyPair fa = a, fb = b;
        Future<Peer.Session> f = ex.submit(new Callable<Peer.Session>() {
            @Override public Peer.Session call() {
                try {
                    return Peer.accept(bi, bOut, fb.getPrivate(), Wire.ecPublicBytes(fb.getPublic()), fa.getPublic());
                } catch (Exception e) {
                    try { bo.close(); } catch (IOException ignored) { }
                    throw new RuntimeException(e);
                }
            }
        });
        Result r = new Result();
        try {
            r.a = Peer.connect(ai, ao, a.getPrivate(), Wire.ecPublicBytes(a.getPublic()), b.getPublic());
        } catch (Exception e) {
            r.ea = e;
            try { ao.close(); } catch (IOException ignored) { }
        }
        try {
            r.b = f.get(5, TimeUnit.SECONDS);
        } catch (Exception e) {
            Throwable c = e.getCause();
            r.eb = c instanceof Exception ? (Exception) c : e;
        }
        ex.shutdownNow();
        try { ai.close(); bi.close(); ao.close(); bo.close(); } catch (IOException ignored) { }
        return r;
    }

    @Test public void validKeysCompleteHandshakeAndExchange() throws Exception {
        KeyPair[] k = keys();
        Result r = run(k[0], k[1], false);
        assertNull(r.ea);
        assertNotNull(r.b);
        byte[] id = Wire.random(8);
        byte[] inner = Wire.clipInner(id, 99L, "hello peer");
        byte[] frame = r.a.seal(inner);
        Wire.Message m = Wire.parseInner(r.b.open(frame));
        assertEquals("hello peer", m.text);
        assertArrayEquals(id, m.id);
        byte[] ack = r.b.seal(Wire.ackInner(m.id));
        assertEquals(Wire.TYPE_ACK, Wire.parseInner(r.a.open(ack)).type);
    }

    @Test public void wrongPeerKeyFails() throws Exception {
        KeyPair[] k = keys();
        KeyPair wrong = keys()[0];
        final PipedInputStream ai = new PipedInputStream(), bi = new PipedInputStream();
        final PipedOutputStream ao = new PipedOutputStream(bi), bo = new PipedOutputStream(ai);
        ExecutorService ex = Executors.newSingleThreadExecutor();
        final KeyPair fa = k[0], fb = k[1], fc = wrong;
        Future<Peer.Session> f = ex.submit(new Callable<Peer.Session>() {
            @Override public Peer.Session call() {
                try { return Peer.accept(bi, bo, fb.getPrivate(), Wire.ecPublicBytes(fb.getPublic()), fa.getPublic()); }
                catch (Exception e) {
                    try { bo.close(); } catch (IOException ignored) { }
                    throw new RuntimeException(e);
                }
            }
        });
        try {
            Peer.connect(ai, ao, fa.getPrivate(), Wire.ecPublicBytes(fa.getPublic()), fc.getPublic());
            fail("wrong peer key accepted");
        } catch (Exception expected) { }
        try { ao.close(); } catch (IOException ignored) { }
        try { f.get(5, TimeUnit.SECONDS); } catch (Exception ignored) { }
        ex.shutdownNow();
        try { ai.close(); bi.close(); bo.close(); } catch (IOException ignored) { }
    }

    @Test public void tamperedTranscriptFails() throws Exception {
        KeyPair[] k = keys();
        Result r = run(k[0], k[1], true);
        assertNotNull(r.ea != null ? r.ea : r.eb);
    }

    @Test public void replayedHandshakeFails() throws Exception {
        KeyPair[] k = keys();
        final KeyPair fa = k[0], fb = k[1];
        PipedInputStream ai = new PipedInputStream(), bi = new PipedInputStream();
        PipedOutputStream ao = new PipedOutputStream(bi), bo = new PipedOutputStream(ai);
        final Tee bTee = new Tee(bo);
        ExecutorService ex = Executors.newSingleThreadExecutor();
        final InputStream fbi = bi;
        final OutputStream fbo = bTee;
        Future<Peer.Session> f = ex.submit(new Callable<Peer.Session>() {
            @Override public Peer.Session call() {
                try { return Peer.accept(fbi, fbo, fb.getPrivate(), Wire.ecPublicBytes(fb.getPublic()), fa.getPublic()); }
                catch (Exception e) { throw new RuntimeException(e); }
            }
        });
        Peer.Session aOk = Peer.connect(ai, ao, fa.getPrivate(), Wire.ecPublicBytes(fa.getPublic()), fb.getPublic());
        assertNotNull(aOk);
        assertNotNull(f.get(5, TimeUnit.SECONDS));
        byte[] oldB = bTee.buf.toByteArray();
        ex.shutdownNow();
        try { ai.close(); bi.close(); ao.close(); bo.close(); } catch (IOException ignored) { }

        InputStream in = new ByteArrayInputStream(oldB);
        OutputStream sink = new OutputStream() { @Override public void write(int b) { } };
        try {
            Peer.connect(in, sink, fa.getPrivate(), Wire.ecPublicBytes(fa.getPublic()), fb.getPublic());
            fail("replayed B reply accepted");
        } catch (Exception expected) { }
    }

    private static InetAddress v4(int a, int b, int c, int d) throws Exception {
        return InetAddress.getByAddress(new byte[]{(byte) a, (byte) b, (byte) c, (byte) d});
    }

    private static InetAddress v6(int... n) throws Exception {
        byte[] b = new byte[16];
        for (int i = 0; i < n.length; i++) b[i] = (byte) n[i];
        return InetAddress.getByAddress(b);
    }

    @Test public void lanGuardTable() throws Exception {
        InetAddress[] ok = {
            v4(10, 0, 0, 1), v4(10, 255, 1, 1), v4(172, 16, 0, 1), v4(172, 31, 255, 254),
            v4(192, 168, 0, 1), v4(192, 168, 255, 1), v4(169, 254, 1, 1),
            v6(0xfe, 0x80, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 1),
            v6(0xfc, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 1),
            v6(0xfd, 0x12, 0x34, 0x56, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 1),
            v6(0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0xff, 0xff, 0xc0, 0xa8, 1, 2)
        };
        for (InetAddress a : ok) assertTrue(a.getHostAddress(), Peer.isPrivateAddress(a));
        InetAddress[] bad = {
            v4(8, 8, 8, 8), v4(172, 15, 0, 1), v4(172, 32, 0, 1), v4(192, 169, 1, 1),
            v4(127, 0, 0, 1), v4(0, 0, 0, 0), v4(100, 64, 0, 1),
            v6(1, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 1),
            v6(0x20, 0x01, 0x48, 0x60, 0x48, 0x60, 0, 0, 0, 0, 0, 0, 0, 0, 0x88, 0x88),
            v6(0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0xff, 0xff, 8, 8, 8, 8)
        };
        for (InetAddress a : bad) assertFalse(a.getHostAddress(), Peer.isPrivateAddress(a));
        assertFalse(Peer.isPrivateAddress(null));
    }

    @Test public void serviceNameIsDeterministicAndOrderIndependent() throws Exception {
        byte[] a = Wire.ecPublicBytes(keys()[0].getPublic());
        byte[] b = Wire.ecPublicBytes(keys()[1].getPublic());
        String n1 = Peer.serviceName(a, b), n2 = Peer.serviceName(b, a);
        assertEquals(n1, n2);
        assertTrue(n1.matches("mc-[0-9a-f]{12}"));
    }
}
