package com.mysticlight.keyboard;

import android.content.Context;
import android.content.SharedPreferences;

final class Ui {
    private Ui() { }

    static boolean appBold;
    static String appFont = "sans-serif";

    static float panelR = 18f;

    /** Preference id suffixes of the neon key kinds, in Theme.NEON_* order. */
    static final String[] NEON_IDS = {"shift", "tab", "enter", "space", "page", "comma", "period", "back"};

    static final String[] GLOBAL_KEYS = {"swipe", "trail", "autocorrect", "autocaps", "autoperiod", "autospace", "clip", "spacecursor", "langswipe", "langswipedir", "langswipedist", "clearall", "clearhold", "haptic", "hapticpct", "padl0", "padr0", "padl1", "padr1", "padl2", "padr2", "slidervib", "lpms", "autopair", "clipright", "clippin", "hidesysbar", "gesturegap", "sound", "soundvol2", "height", "width"};

    static boolean isGlobalKey(String b) {
        for (String g : GLOBAL_KEYS) if (g.equals(b)) return true;
        return false;
    }

    private static void copy(SharedPreferences.Editor ed, String k, Object v) {
        if (v instanceof Boolean) ed.putBoolean(k, (Boolean) v);
        else if (v instanceof Integer) ed.putInt(k, (Integer) v);
        else if (v instanceof Long) ed.putLong(k, (Long) v);
        else if (v instanceof Float) ed.putFloat(k, (Float) v);
        else if (v instanceof String) ed.putString(k, (String) v);
    }

    static void migrateGlobal(SharedPreferences sp) {
        if (sp.getBoolean("glob1", false)) { migrateHeightWidth(sp); return; }
        java.util.Map<String, ?> all = sp.getAll();
        boolean cup = cupertinoId(sp.getString("design", "material"));
        String pre = cup ? "i_" : "g_", other = cup ? "g_" : "i_";
        SharedPreferences.Editor ed = sp.edit();
        for (String k : GLOBAL_KEYS) {
            Object v = all.get(pre + k);
            if (v == null) v = all.get(other + k);
            if (v != null && !all.containsKey(k)) copy(ed, k, v);
            ed.remove("g_" + k).remove("i_" + k);
        }
        ed.putBoolean("glob1", true).apply();
        migrateHeightWidth(sp);
    }

    private static void migrateHeightWidth(SharedPreferences sp) {
        if (sp.getBoolean("glob2", false)) return;
        java.util.Map<String, ?> all = sp.getAll();
        SharedPreferences.Editor ed = sp.edit();
        for (String k : new String[]{"height", "width"}) {
            if (all.containsKey(k)) continue;
            Object v = all.get("g_" + k);
            if (v == null) v = all.get("i_" + k);
            if (v instanceof Integer) ed.putInt(k, (Integer) v);
        }
        ed.putBoolean("glob2", true).apply();
    }

    static boolean tablet(Context c) { return c.getResources().getConfiguration().smallestScreenWidthDp >= 600; }

    static boolean cupertinoId(String v) { return v != null && (v.equals("cupertino") || v.length() == 3); }

    static int defRound(Context c, boolean cupertino) { return cupertino && tablet(c) ? 65 : Shape.DEFAULT; }

    static float heightMul(Context c) { return tablet(c) ? 1.3f : 1f; }
    static float textMul(Context c) { return tablet(c) ? 1.25f : 1f; }
}
