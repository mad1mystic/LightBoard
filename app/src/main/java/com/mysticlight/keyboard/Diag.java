package com.mysticlight.keyboard;

import android.content.Context;
import android.util.Log;

final class Diag {
    private Diag() { }

    private static boolean saved;

    static void saveOnce(Context c, Throwable t) {
        if (saved) return;
        saved = true;
        save(c, t);
    }

    /** Layout numbers only, no text or personal data, so a stuck resize can be diagnosed from a log. */
    static void geo(String what, int... v) {
        StringBuilder b = new StringBuilder(what);
        for (int x : v) b.append(' ').append(x);
        Log.i("MysticLight", b.toString());
    }

    static void save(Context c, Throwable t) {
        StackTraceElement[] st = t.getStackTrace();
        Log.e("MysticLight", t.getClass().getName() + (st.length > 0 ? " at " + st[0] : ""));
    }
}
