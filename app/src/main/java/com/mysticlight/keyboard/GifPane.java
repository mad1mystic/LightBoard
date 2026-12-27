package com.mysticlight.keyboard;

import android.content.Context;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.provider.DocumentsContract;
import android.util.LruCache;
import android.view.View;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashSet;

final class GifPane {
    private static final int LIMIT = 200, SCAN = 3000, CACHE_BYTES = 3 << 20, QUEUE = 8, BATCH = 12, PROBES = 300;
    private static final long CLIP_MS = 30_000L, CLIP_BYTES = 15L << 20;

    private final View host;
    private final Handler h = new Handler(Looper.getMainLooper());
    private final LruCache<Uri, Bitmap> cache = new LruCache<Uri, Bitmap>(CACHE_BYTES) {
        @Override protected int sizeOf(Uri k, Bitmap v) { return v.getByteCount(); }
    };
    private final HashSet<Uri> pending = new HashSet<>(), failed = new HashSet<>();
    private java.util.concurrent.ThreadPoolExecutor exec;
    private volatile int gen;

    Uri[] items = new Uri[0];
    String dir;
    boolean loading;

    GifPane(View host) { this.host = host; }

    private void run(Runnable r) {
        if (exec == null) {
            exec = new java.util.concurrent.ThreadPoolExecutor(1, 1, 5L, java.util.concurrent.TimeUnit.SECONDS, new java.util.concurrent.LinkedBlockingQueue<Runnable>());
            exec.allowCoreThreadTimeOut(true);
        }
        exec.execute(r);
    }

    private final HashSet<Uri> clips = new HashSet<>();
    private static final java.util.concurrent.ConcurrentHashMap<String, Boolean> VERDICTS = new java.util.concurrent.ConcurrentHashMap<>();

    void open(String tree, Runnable ready) {
        release();
        dir = tree;
        if (tree == null) return;
        loading = true;
        final int g = gen;
        final Context c = host.getContext().getApplicationContext();
        new Thread(() -> {
            final ArrayList<Uri> found = new ArrayList<>();
            final ArrayList<Uri> videos = new ArrayList<>();
            int probes = 0, sent = 0;
            for (Entry e : list(c, tree)) {
                if (found.size() >= LIMIT || g != gen) break;
                if (e.video) {
                    Boolean ok = VERDICTS.get(e.key);
                    if (ok == null) {
                        if (probes++ >= PROBES) continue;
                        ok = silentClip(c, e.uri);
                        VERDICTS.put(e.key, ok);
                    }
                    if (!ok) continue;
                    videos.add(e.uri);
                }
                found.add(e.uri);
                if (found.size() - sent >= BATCH) { sent = found.size(); publish(g, found, videos, true, ready); }
            }
            publish(g, found, videos, false, ready);
        }, "gifs").start();
    }

    private void publish(int g, ArrayList<Uri> found, ArrayList<Uri> videos, boolean more, Runnable ready) {
        final Uri[] now = found.toArray(new Uri[0]);
        final ArrayList<Uri> v = new ArrayList<>(videos);
        h.post(() -> {
            if (g != gen) return;
            clips.addAll(v);
            items = now;
            loading = more;
            ready.run();
        });
    }

    private static final class Entry {
        final Uri uri;
        final boolean video;
        final long time;
        final String key;
        Entry(Uri uri, boolean video, long time, String key) { this.uri = uri; this.video = video; this.time = time; this.key = key; }
    }

    private static ArrayList<Entry> list(Context c, String tree) {
        ArrayList<Entry> out = new ArrayList<>();
        try {
            Uri root = Uri.parse(tree);
            Uri kids = DocumentsContract.buildChildDocumentsUriUsingTree(root, DocumentsContract.getTreeDocumentId(root));
            try (Cursor cur = c.getContentResolver().query(kids, new String[]{DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                    DocumentsContract.Document.COLUMN_MIME_TYPE, DocumentsContract.Document.COLUMN_LAST_MODIFIED,
                    DocumentsContract.Document.COLUMN_SIZE}, null, null, null)) {
                while (cur != null && out.size() < SCAN && cur.moveToNext()) {
                    String type = cur.getString(1);
                    boolean video = "video/mp4".equals(type) && cur.getLong(3) <= CLIP_BYTES;
                    if (!video && !"image/gif".equals(type)) continue;
                    String id = cur.getString(0);
                    out.add(new Entry(DocumentsContract.buildDocumentUriUsingTree(root, id), video, cur.getLong(2), id + '|' + cur.getLong(2)));
                }
            }
            java.util.Collections.sort(out, (a, b) -> Long.compare(b.time, a.time));
        } catch (RuntimeException ignored) { }
        return out;
    }

    private static boolean silentClip(Context c, Uri u) {
        android.media.MediaMetadataRetriever m = new android.media.MediaMetadataRetriever();
        try {
            m.setDataSource(c, u);
            String ms = m.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION);
            return m.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO) == null && ms != null && Long.parseLong(ms) <= CLIP_MS;
        } catch (RuntimeException e) { return false; }
        finally {
            try { m.release(); } catch (Exception ignored) { }
        }
    }

    private static Bitmap frame(Context c, Uri u, int size) {
        android.media.MediaMetadataRetriever m = new android.media.MediaMetadataRetriever();
        try {
            m.setDataSource(c, u);
            Bitmap b = android.os.Build.VERSION.SDK_INT >= 27 ? m.getScaledFrameAtTime(0, android.media.MediaMetadataRetriever.OPTION_CLOSEST_SYNC, size * 2, size * 2) : m.getFrameAtTime(0);
            return b == null ? null : square(b, size);
        } catch (RuntimeException | OutOfMemoryError e) { return null; }
        finally {
            try { m.release(); } catch (Exception ignored) { }
        }
    }

    private static Bitmap square(Bitmap b, int size) {
        int side = Math.min(b.getWidth(), b.getHeight());
        android.graphics.Matrix scale = new android.graphics.Matrix();
        float k = Math.min(1f, size / (float) side);
        scale.setScale(k, k);
        return Bitmap.createBitmap(b, (b.getWidth() - side) / 2, (b.getHeight() - side) / 2, side, side, scale, true);
    }

    Bitmap thumb(Uri u, int size) {
        Bitmap b = cache.get(u);
        if (b != null || failed.contains(u) || pending.size() >= QUEUE || !pending.add(u)) return b;
        final int g = gen;
        final Context c = host.getContext().getApplicationContext();
        final boolean video = clips.contains(u);
        run(() -> {
            final Bitmap made = g != gen ? null : video ? frame(c, u, size) : decode(c, u, size);
            h.post(() -> {
                if (g != gen) return;
                pending.remove(u);
                if (made == null) failed.add(u); else cache.put(u, made);
                host.invalidate();
            });
        });
        return null;
    }

    private static Bitmap decode(Context c, Uri u, int size) {
        try {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            try (InputStream in = c.getContentResolver().openInputStream(u)) { BitmapFactory.decodeStream(in, null, o); }
            if (o.outWidth <= 0 || o.outHeight <= 0 || o.outWidth > 4096 || o.outHeight > 4096) return null;
            int s = 1, m = Math.min(o.outWidth, o.outHeight);
            while (m / (s * 2) >= size) s *= 2;
            o = new BitmapFactory.Options();
            o.inSampleSize = s;
            o.inPreferredConfig = Bitmap.Config.RGB_565;
            Bitmap b;
            try (InputStream in = c.getContentResolver().openInputStream(u)) { b = BitmapFactory.decodeStream(in, null, o); }
            if (b == null) return null;
            return square(b, size);
        } catch (Exception | OutOfMemoryError e) { return null; }
    }

    void release() {
        gen++;
        if (exec != null) exec.getQueue().clear();
        cache.evictAll();
        pending.clear();
        failed.clear();
        clips.clear();
        items = new Uri[0];
        loading = false;
    }
}
