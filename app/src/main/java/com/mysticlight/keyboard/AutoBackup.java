package com.mysticlight.keyboard;

import android.content.ContentResolver;
import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;
import android.provider.DocumentsContract;
import android.util.Base64;

import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

final class AutoBackup {
    private AutoBackup() { }

    private static volatile boolean busy;

    static void maybeRun(final Context c, final SharedPreferences p, final SharedPreferences st) {
        final long every = Math.max(1, p.getInt("ab_days", 3)) * 86_400_000L;
        if (busy || !p.getBoolean("ab_on", false) || p.getString("ab_dir", null) == null || p.getString("ab_pw", null) == null
                || System.currentTimeMillis() - p.getLong("ab_last", 0L) < every) return;
        busy = true;
        new Thread(new Runnable() { @Override public void run() { try { AutoBackup.run(c, p, st, every); } finally { busy = false; } } }, "lb-ab").start();
    }

    private static void run(Context c, SharedPreferences p, SharedPreferences st, long every) {
        char[] pw = null;
        boolean ok = false;
        try {
            byte[] raw = Vault.open(Base64.decode(p.getString("ab_pw", ""), Base64.NO_WRAP));
            if (raw == null) return;
            pw = new String(raw, StandardCharsets.UTF_8).toCharArray();
            Arrays.fill(raw, (byte) 0);
            byte[] data = BackupCrypt.encrypt(Backup.build(c, p, st), pw);
            ContentResolver cr = c.getContentResolver();
            Uri tree = Uri.parse(p.getString("ab_dir", ""));
            Uri doc = null;
            OutputStream os = null;
            String s = p.getString("ab_doc", null);
            if (s != null) {
                doc = Uri.parse(s);
                try { os = cr.openOutputStream(doc, "wt"); } catch (Exception e) { os = null; }
            }
            if (os == null) {
                doc = DocumentsContract.createDocument(cr, DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree)), "application/octet-stream", "mysticlight-auto.lbk");
                if (doc == null) return;
                os = cr.openOutputStream(doc, "wt");
            }
            try (OutputStream o = os) { o.write(data); }
            p.edit().putString("ab_doc", doc.toString()).apply();
            ok = true;
        } catch (Exception | OutOfMemoryError ignored) {
        } finally {
            if (pw != null) Arrays.fill(pw, '\0');
            p.edit().putLong("ab_last", ok ? System.currentTimeMillis() : System.currentTimeMillis() - every + 3_600_000L).apply();
        }
    }
}
