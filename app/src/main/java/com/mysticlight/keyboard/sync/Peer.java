package com.mysticlight.keyboard.sync;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.nsd.NsdManager;
import android.net.nsd.NsdServiceInfo;
import android.os.Handler;
import android.os.Looper;
import com.mysticlight.keyboard.Vault;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.channels.SelectionKey;
import java.nio.channels.Selector;
import java.nio.channels.ServerSocketChannel;
import java.nio.channels.SocketChannel;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyPair;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Iterator;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;

/** One-peer ClipSync transport: NSD discovery, LAN-only TCP, handshake and encrypted session. */
public final class Peer {
    public static final String SERVICE_TYPE = "_mysticclip._tcp";
    private static final int CONNECT_MS = 3000, READ_MS = 10000, IDLE_MS = 60000, RETRY_MS = 30000, MAX_Q = 20, MAX_IDS = 64;
    private static final byte[] TAG_B = "mc-B".getBytes(StandardCharsets.UTF_8), TAG_A = "mc-A".getBytes(StandardCharsets.UTF_8);
    private static final byte[] LBL_A2B = "mc a2b".getBytes(StandardCharsets.UTF_8), LBL_B2A = "mc b2a".getBytes(StandardCharsets.UTF_8);

    public interface Listener {
        boolean isCurrentClip(String text);
        void onRemoteClip(String text);
    }

    private static final ExecutorService NET = Executors.newSingleThreadExecutor(new ThreadFactory() {
        @Override public Thread newThread(Runnable r) { Thread t = new Thread(r, "mc-sync"); t.setDaemon(true); return t; }
    });

    private final Context app;
    private final Listener lis;
    private final PrivateKey idPriv;
    private final byte[] idPub, peerPubBytes;
    private final PublicKey peerPub;
    private final String serviceName;
    private final File queueFile;
    private final SharedPreferences prefs;
    private final List<Item> queue = new ArrayList<>();
    private final ArrayList<byte[]> seenIds = new ArrayList<>();
    private volatile ServerSocketChannel server;
    private volatile Selector selector;
    private NsdManager nsd;
    private NsdManager.RegistrationListener reg;
    private NsdManager.DiscoveryListener disc;
    private volatile boolean stopped = true, wantConnect, resolving;
    private volatile InetAddress peerHost;
    private volatile int peerPort;
    private volatile Socket active;
    private long lastAttempt;
    private boolean sessionBusy;

    private static final class Item {
        final byte[] id;
        final long ts;
        final String text;
        Item(byte[] id, long ts, String text) { this.id = id; this.ts = ts; this.text = text; }
    }

    public Peer(Context ctx, Listener l, PrivateKey localIdPriv, byte[] localIdPub, PublicKey peerIdPub) throws GeneralSecurityException {
        app = ctx.getApplicationContext() != null ? ctx.getApplicationContext() : ctx;
        lis = l;
        idPriv = localIdPriv;
        idPub = localIdPub.clone();
        peerPub = peerIdPub;
        peerPubBytes = Wire.ecPublicBytes(peerIdPub);
        serviceName = serviceName(idPub, peerPubBytes);
        queueFile = new File(app.getFilesDir(), "sync.q");
        prefs = app.getSharedPreferences("lb", Context.MODE_PRIVATE);
        loadQueue();
    }

    /** Deterministic NSD instance name from the two paired identity public keys. */
    public static String serviceName(byte[] a, byte[] b) {
        byte[] lo = Arrays.copyOf(a, a.length), hi = Arrays.copyOf(b, b.length);
        if (cmp(lo, hi) > 0) { byte[] t = lo; lo = hi; hi = t; }
        byte[] h = Wire.sha256("mc nsd".getBytes(StandardCharsets.UTF_8), lo, hi);
        StringBuilder s = new StringBuilder("mc-");
        for (int i = 0; i < 6; i++) s.append(String.format("%02x", h[i] & 0xFF));
        return s.toString();
    }

    private static void onMain(Runnable r) { new Handler(Looper.getMainLooper()).post(r); }

    private static int cmp(byte[] a, byte[] b) {
        int n = Math.min(a.length, b.length);
        for (int i = 0; i < n; i++) {
            int d = (a[i] & 0xFF) - (b[i] & 0xFF);
            if (d != 0) return d;
        }
        return a.length - b.length;
    }

    // ---- pure handshake / session core (unit tested) -----------------------------------

    public static final class Session {
        private final Wire.FrameCipher tx, rx;
        Session(byte[] txKey, byte[] rxKey) { tx = new Wire.FrameCipher(txKey); rx = new Wire.FrameCipher(rxKey); }
        public byte[] seal(byte[] inner) throws GeneralSecurityException { return tx.seal(inner); }
        public byte[] open(byte[] frame) throws GeneralSecurityException { return rx.open(frame); }
    }

    private static byte[] cat(byte[]... parts) {
        int n = 0;
        for (byte[] p : parts) n += p.length;
        byte[] out = new byte[n];
        int o = 0;
        for (byte[] p : parts) { System.arraycopy(p, 0, out, o, p.length); o += p.length; }
        return out;
    }

    private static byte[] handshakeMsg(byte[] eph, byte[] nonce) { return cat(new byte[]{1}, eph, nonce); }

    private static void checkVer(byte[] msg, int exact) throws GeneralSecurityException {
        if (msg == null || msg.length != exact || msg[0] != 1) throw new GeneralSecurityException("bad handshake");
    }

    private static byte[] derive(byte[] z, byte[] nonceA, byte[] nonceB, byte[] label, byte[] idPubA, byte[] idPubB) throws GeneralSecurityException {
        byte[] prk = Wire.hkdfExtract(cat(nonceA, nonceB), z);
        byte[] info = cat(label, Wire.sha256(idPubA), Wire.sha256(idPubB));
        return Wire.hkdfExpand(prk, info, 32);
    }

    private static Session makeSession(byte[] z, byte[] nonceA, byte[] nonceB, byte[] idPubA, byte[] idPubB, boolean connector) throws GeneralSecurityException {
        byte[] a2b = derive(z, nonceA, nonceB, LBL_A2B, idPubA, idPubB);
        byte[] b2a = derive(z, nonceA, nonceB, LBL_B2A, idPubA, idPubB);
        return connector ? new Session(a2b, b2a) : new Session(b2a, a2b);
    }

    /** Connector A side of the mutually authenticated ephemeral ECDH handshake. */
    public static Session connect(InputStream in, OutputStream out, PrivateKey aPriv, byte[] aIdPub, PublicKey bIdPub) throws GeneralSecurityException, IOException {
        KeyPair eA = Wire.generateEc();
        byte[] nonceA = Wire.random(16), eA_pub = Wire.ecPublicBytes(eA.getPublic());
        byte[] aMsg = handshakeMsg(eA_pub, nonceA);
        Wire.writeFrame(out, aMsg);
        byte[] bMsg = Wire.readFrame(in);
        if (bMsg == null || bMsg.length < 84 || bMsg[0] != 1) throw new GeneralSecurityException("bad handshake");
        int sigLen = bMsg[82] & 0xFF;
        if (sigLen < 1 || bMsg.length != 83 + sigLen) throw new GeneralSecurityException("bad handshake");
        byte[] eB_pub = Arrays.copyOfRange(bMsg, 1, 66);
        byte[] nonceB = Arrays.copyOfRange(bMsg, 66, 82);
        byte[] bPrefix = Arrays.copyOfRange(bMsg, 0, 82);
        byte[] sigB = Arrays.copyOfRange(bMsg, 83, bMsg.length);
        PublicKey eB = Wire.parseEcPublic(eB_pub);
        if (!Wire.verifyEc(bIdPub, cat(TAG_B, aMsg, bPrefix), sigB)) throw new GeneralSecurityException("bad signature");
        byte[] sigA = Wire.signEc(aPriv, cat(TAG_A, aMsg, bMsg));
        if (sigA.length > 255) throw new GeneralSecurityException("signature too long");
        Wire.writeFrame(out, cat(new byte[]{(byte) sigA.length}, sigA));
        byte[] z = Wire.ecdh(eA.getPrivate(), eB);
        return makeSession(z, nonceA, nonceB, aIdPub, Wire.ecPublicBytes(bIdPub), true);
    }

    /** Acceptor B side of the handshake. */
    public static Session accept(InputStream in, OutputStream out, PrivateKey bPriv, byte[] bIdPub, PublicKey aIdPub) throws GeneralSecurityException, IOException {
        byte[] aMsg = Wire.readFrame(in);
        checkVer(aMsg, 82);
        byte[] eA_pub = Arrays.copyOfRange(aMsg, 1, 66);
        byte[] nonceA = Arrays.copyOfRange(aMsg, 66, 82);
        PublicKey eA = Wire.parseEcPublic(eA_pub);
        KeyPair eB = Wire.generateEc();
        byte[] nonceB = Wire.random(16), eB_pub = Wire.ecPublicBytes(eB.getPublic());
        byte[] bPrefix = handshakeMsg(eB_pub, nonceB);
        byte[] sigB = Wire.signEc(bPriv, cat(TAG_B, aMsg, bPrefix));
        if (sigB.length > 255) throw new GeneralSecurityException("signature too long");
        byte[] bMsg = cat(bPrefix, new byte[]{(byte) sigB.length}, sigB);
        Wire.writeFrame(out, bMsg);
        byte[] aSig = Wire.readFrame(in);
        if (aSig == null || aSig.length < 2 || aSig.length != 1 + (aSig[0] & 0xFF)) throw new GeneralSecurityException("bad handshake");
        byte[] sigA = Arrays.copyOfRange(aSig, 1, aSig.length);
        if (!Wire.verifyEc(aIdPub, cat(TAG_A, aMsg, bMsg), sigA)) throw new GeneralSecurityException("bad signature");
        byte[] z = Wire.ecdh(eB.getPrivate(), eA);
        return makeSession(z, nonceA, nonceB, Wire.ecPublicBytes(aIdPub), bIdPub, false);
    }

    /** LAN-only guard for connect and accept; loopback and public addresses are rejected. */
    public static boolean isPrivateAddress(InetAddress a) {
        if (a == null) return false;
        byte[] b = a.getAddress();
        if (b.length == 4) {
            int b0 = b[0] & 0xFF, b1 = b[1] & 0xFF;
            return b0 == 10 || (b0 == 172 && b1 >= 16 && b1 <= 31) || (b0 == 192 && b1 == 168) || (b0 == 169 && b1 == 254);
        }
        if (b.length == 16) {
            boolean mapped = true;
            for (int i = 0; i < 10; i++) if (b[i] != 0) { mapped = false; break; }
            if (mapped && b[10] == (byte) 0xFF && b[11] == (byte) 0xFF) {
                try { return isPrivateAddress(InetAddress.getByAddress(new byte[]{b[12], b[13], b[14], b[15]})); }
                catch (IOException e) { return false; }
            }
            return (b[0] & 0xFE) == 0xFC || (b[0] == (byte) 0xFE && (b[1] & 0xC0) == 0x80);
        }
        return false;
    }

    // ---- Android transport ----------------------------------------------------------

    public void start() {
        if (!stopped) return;
        stopped = false;
        NET.execute(new Runnable() { @Override public void run() { netLoop(); } });
    }

    public void stop() {
        if (stopped) return;
        stopped = true;
        try { Socket s = active; if (s != null) s.close(); } catch (IOException ignored) { }
        Selector sel = selector;
        if (sel != null) sel.wakeup();
        onMain(new Runnable() { @Override public void run() { stopNsd(); } });
    }

    /** New clip after the privacy filters: queue and try to deliver. */
    public void noteClip(String text) {
        if (text == null) return;
        byte[] tb = text.getBytes(StandardCharsets.UTF_8);
        if (tb.length == 0 || tb.length > Wire.MAX_TEXT) return;
        Item it = new Item(Wire.random(8), System.currentTimeMillis(), text);
        synchronized (queue) {
            while (queue.size() >= MAX_Q) queue.remove(0);
            queue.add(it);
            saveQueue();
        }
        trigger();
    }

    /** Session trigger; attempts are rate-limited to once per 30 s. */
    public void trigger() {
        wantConnect = true;
        Selector sel = selector;
        if (sel != null) sel.wakeup();
    }

    private void netLoop() {
        ServerSocketChannel srv = null;
        Selector sel = null;
        try {
            srv = ServerSocketChannel.open();
            srv.configureBlocking(false);
            srv.socket().bind(new InetSocketAddress(0));
            sel = Selector.open();
            srv.register(sel, SelectionKey.OP_ACCEPT);
            server = srv;
            selector = sel;
            final int port = srv.socket().getLocalPort();
            onMain(new Runnable() { @Override public void run() { startNsd(port); } });
            while (!stopped) {
                if (wantConnect) {
                    wantConnect = false;
                    InetAddress h = peerHost;
                    int p = peerPort;
                    long now = System.currentTimeMillis();
                    if (h != null && p > 0 && !sessionBusy && (lastAttempt == 0 || now - lastAttempt >= RETRY_MS)) {
                        lastAttempt = now;
                        tryConnect(h, p);
                    }
                }
                if (stopped) break;
                sel.select();
                if (stopped) break;
                Iterator<SelectionKey> it = sel.selectedKeys().iterator();
                while (it.hasNext()) {
                    SelectionKey k = it.next();
                    it.remove();
                    if (k.isAcceptable()) {
                        SocketChannel sc = srv.accept();
                        if (sc != null) accepted(sc);
                    }
                }
            }
        } catch (Exception ignored) {
        } finally {
            try { if (srv != null) srv.close(); } catch (IOException ignored) { }
            try { if (sel != null) sel.close(); } catch (IOException ignored) { }
            selector = null; server = null;
            onMain(new Runnable() { @Override public void run() { stopNsd(); } });
        }
    }

    private void tryConnect(InetAddress h, int p) {
        if (!isPrivateAddress(h)) return;
        Socket s = null;
        try {
            s = new Socket();
            s.connect(new InetSocketAddress(h, p), CONNECT_MS);
            s.setSoTimeout(READ_MS);
            active = s;
            sessionBusy = true;
            Session ses = connect(s.getInputStream(), s.getOutputStream(), idPriv, idPub, peerPub);
            runSession(s, ses);
        } catch (Exception ignored) {
        } finally {
            closeQuiet(s);
            active = null;
            sessionBusy = false;
        }
    }

    private void accepted(SocketChannel sc) {
        Socket s = null;
        try {
            if (sessionBusy) { sc.close(); return; }
            s = sc.socket();
            if (!isPrivateAddress(s.getInetAddress())) { closeQuiet(s); return; }
            s.setSoTimeout(READ_MS);
            active = s;
            sessionBusy = true;
            Session ses = accept(s.getInputStream(), s.getOutputStream(), idPriv, idPub, peerPub);
            runSession(s, ses);
        } catch (Exception ignored) {
        } finally {
            closeQuiet(s);
            active = null;
            sessionBusy = false;
        }
    }

    private static void closeQuiet(Socket s) { if (s != null) try { s.close(); } catch (IOException ignored) { } }

    private void runSession(Socket s, Session ses) throws IOException, GeneralSecurityException {
        InputStream in = s.getInputStream();
        OutputStream out = s.getOutputStream();
        List<Item> initial;
        synchronized (queue) { initial = new ArrayList<>(queue); }
        for (Item it : initial) sendInner(ses, out, Wire.clipInner(it.id, it.ts, it.text));
        markSync();
        long last = System.currentTimeMillis();
        while (!stopped) {
            byte[] frame;
            try {
                frame = Wire.readFrame(in);
            } catch (SocketTimeoutException te) {
                if (System.currentTimeMillis() - last >= IDLE_MS) break;
                continue;
            }
            if (frame == null) break;
            last = System.currentTimeMillis();
            Wire.Message m = Wire.parseInner(ses.open(frame));
            if (m.type == Wire.TYPE_ACK) {
                boolean removed;
                synchronized (queue) {
                    removed = false;
                    for (int i = 0; i < queue.size(); i++) {
                        if (Arrays.equals(queue.get(i).id, m.id)) { queue.remove(i); removed = true; break; }
                    }
                    if (removed) saveQueue();
                }
            } else if (m.type == Wire.TYPE_CLIP) {
                boolean dup;
                synchronized (seenIds) {
                    dup = false;
                    for (byte[] id : seenIds) if (Arrays.equals(id, m.id)) { dup = true; break; }
                    if (!dup) {
                        seenIds.add(m.id.clone());
                        if (seenIds.size() > MAX_IDS) seenIds.remove(0);
                    }
                }
                if (!dup) {
                    boolean cur = false;
                    try { cur = lis.isCurrentClip(m.text); } catch (RuntimeException ignored) { }
                    if (!cur) {
                        try { lis.onRemoteClip(m.text); } catch (RuntimeException ignored) { }
                    }
                }
                sendInner(ses, out, Wire.ackInner(m.id));
                markSync();
            }
        }
    }

    private static void sendInner(Session ses, OutputStream out, byte[] inner) throws GeneralSecurityException, IOException {
        Wire.writeFrame(out, ses.seal(inner));
    }

    private void markSync() {
        prefs.edit().putLong("sync_last", System.currentTimeMillis()).apply();
    }

    private void loadQueue() {
        byte[] plain = Vault.readFile(queueFile);
        if (plain == null || plain.length == 0) return;
        try (DataInputStream in = new DataInputStream(new ByteArrayInputStream(plain))) {
            int n = in.readInt();
            if (n < 0 || n > MAX_Q * 2) return;
            for (int i = 0; i < n && queue.size() < MAX_Q; i++) {
                byte[] id = new byte[8];
                in.readFully(id);
                long ts = in.readLong();
                int len = in.readInt();
                if (len < 0 || len > Wire.MAX_TEXT * 4) return;
                byte[] tb = new byte[len];
                in.readFully(tb);
                if (len <= Wire.MAX_TEXT) queue.add(new Item(id, ts, new String(tb, StandardCharsets.UTF_8)));
            }
        } catch (IOException ignored) { }
    }

    private void saveQueue() {
        try {
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            try (DataOutputStream out = new DataOutputStream(bo)) {
                out.writeInt(queue.size());
                for (Item it : queue) {
                    out.write(it.id);
                    out.writeLong(it.ts);
                    byte[] tb = it.text.getBytes(StandardCharsets.UTF_8);
                    out.writeInt(tb.length);
                    out.write(tb);
                }
            }
            Vault.writeFile(queueFile, bo.toByteArray(), 0L);
        } catch (IOException ignored) { }
    }

    private void startNsd(int port) {
        if (stopped) return;
        nsd = (NsdManager) app.getSystemService(Context.NSD_SERVICE);
        if (nsd == null) return;
        NsdServiceInfo info = new NsdServiceInfo();
        info.setServiceName(serviceName);
        info.setServiceType(SERVICE_TYPE);
        info.setPort(port);
        reg = new NsdManager.RegistrationListener() {
            @Override public void onServiceRegistered(NsdServiceInfo i) { startDiscovery(); }
            @Override public void onRegistrationFailed(NsdServiceInfo i, int err) { }
            @Override public void onServiceUnregistered(NsdServiceInfo i) { }
            @Override public void onUnregistrationFailed(NsdServiceInfo i, int err) { }
        };
        try { nsd.registerService(info, NsdManager.PROTOCOL_DNS_SD, reg); } catch (RuntimeException ignored) { }
    }

    private void startDiscovery() {
        if (stopped || nsd == null || disc != null) return;
        disc = new NsdManager.DiscoveryListener() {
            @Override public void onDiscoveryStarted(String type) { }
            @Override public void onServiceFound(NsdServiceInfo i) {
                if (i == null || stopped) return;
                if (SERVICE_TYPE.equals(i.getServiceType()) || (i.getServiceType() != null && i.getServiceType().startsWith(SERVICE_TYPE))) resolve(i);
            }
            @Override public void onServiceLost(NsdServiceInfo i) { }
            @Override public void onDiscoveryStopped(String type) { }
            @Override public void onStartDiscoveryFailed(String type, int err) { }
            @Override public void onStopDiscoveryFailed(String type, int err) { }
        };
        try { nsd.discoverServices(SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, disc); } catch (RuntimeException ignored) { }
    }

    private void resolve(NsdServiceInfo info) {
        if (resolving || stopped || nsd == null) return;
        resolving = true;
        try {
            nsd.resolveService(info, new NsdManager.ResolveListener() {
                @Override public void onResolveFailed(NsdServiceInfo i, int err) { resolving = false; }
                @Override public void onServiceResolved(NsdServiceInfo i) {
                    resolving = false;
                    if (i == null) return;
                    peerHost = i.getHost();
                    peerPort = i.getPort();
                    trigger();
                }
            });
        } catch (RuntimeException e) { resolving = false; }
    }

    private void stopNsd() {
        NsdManager n = nsd;
        NsdManager.RegistrationListener r = reg;
        NsdManager.DiscoveryListener d = disc;
        nsd = null; reg = null; disc = null;
        if (n == null) return;
        try { if (r != null) n.unregisterService(r); } catch (RuntimeException ignored) { }
        try { if (d != null) n.stopServiceDiscovery(d); } catch (RuntimeException ignored) { }
    }
}
