package com.mysticlight.keyboard;

import android.content.Context;
import android.content.SharedPreferences;

final class Ui {
    private Ui() { }

    static boolean appBold;
    static String appFont = "sans-serif";

    static float panelR = 18f;

<<<<<<< HEAD:app/src/main/java/com/mysticlight/keyboard/Ui.java
    /** Preference id suffixes of the neon key kinds, in Theme.NEON_* order. */
    static final String[] NEON_IDS = {"shift", "tab", "enter", "space", "page", "comma", "period", "back"};

    static final String[] GLOBAL_KEYS = {"swipe", "trail", "autocorrect", "autocaps", "autoperiod", "autospace", "clip", "spacecursor", "langswipe", "langswipedir", "langswipedist", "clearall", "clearhold", "haptic", "hapticpct", "padl0", "padr0", "padl1", "padr1", "padl2", "padr2", "slidervib", "lpms", "autopair", "clipright", "clippin", "hidesysbar", "gesturegap", "sound", "soundvol2", "height", "width"};
=======
    static final String[] GLOBAL_KEYS = {"swipe", "trail", "autocorrect", "autocaps", "autoperiod", "autospace", "clip", "spacecursor", "langswipe", "langswipedir", "langswipedist", "clearall", "clearhold", "haptic", "sound", "soundvol2", "sound_style",
            "theme", "height", "panelround", "botpad", "font", "bold", "keyPct", "panelPct", "panelHue", "panelInt", "keyHue", "keyInt", "round", "keybg", "padw", "padh", "popup", "digits", "hintnum", "hintsym", "hintdia", "words", "toolsauto", "mic", "menuswap", "langkey", "globe", "commakey", "bottombar", "swapicons", "blur", "blurDp", "logo", "micpos", "kfont"};

    static final int LOOK_FROM = 16;
    static String kFont = "sans-serif";

    static boolean altLayout(String id) { return " nl fr de cs sk hu hr sl bs ".contains(" " + id + " "); }

    static boolean fontOk(String s) { return s != null && s.matches("[\\w .+-]{1,48}"); }

    static android.graphics.Typeface appTf(boolean bold) {
        return tf(bold || !"sans-serif".equals(appFont) ? appFont : "sans-serif-medium", bold ? android.graphics.Typeface.BOLD : android.graphics.Typeface.NORMAL);
    }

    static android.graphics.Typeface kBold() { return tf(kFont, android.graphics.Typeface.BOLD); }

    private static final java.util.HashMap<String, android.graphics.Typeface> FACES = new java.util.HashMap<>();

    static synchronized android.graphics.Typeface tf(String name, int style) {
        String key = name + '|' + style;
        android.graphics.Typeface t = FACES.get(key);
        if (t != null) return t;
        String n = Fonts.family(name);
        android.graphics.Typeface base = null;
        if (n.startsWith("+")) {
            java.io.File f = Fonts.file(n.substring(1));
            if (f != null) try { base = android.graphics.Typeface.createFromFile(f); } catch (RuntimeException ignored) { }
            n = "sans-serif";
        }
        if (base == null) base = android.graphics.Typeface.create(n, android.graphics.Typeface.NORMAL);
        t = android.graphics.Typeface.create(base, style | Fonts.style(name));
        FACES.put(key, t);
        return t;
    }

    static final String[] DESIGN_EXTRA = {"g_material", "bg_blur", "onehand", "onehand_w", "split", "floating", "float_s", "menu_order"};

    static void swapDesign(SharedPreferences sp, String from, String to) {
        if (from.equals(to)) return;
        java.util.Map<String, ?> all = sp.getAll();
        SharedPreferences.Editor ed = sp.edit();
        int n = GLOBAL_KEYS.length - LOOK_FROM + DESIGN_EXTRA.length;
        for (int i = 0; i < n; i++) {
            String k = LOOK_FROM + i < GLOBAL_KEYS.length ? GLOBAL_KEYS[LOOK_FROM + i] : DESIGN_EXTRA[LOOK_FROM + i - GLOBAL_KEYS.length];
            Object v = all.get(k);
            String so = "dz:" + from + ":" + k;
            if (v != null) copy(ed, so, v); else ed.remove(so);
            Object nv = all.get("dz:" + to + ":" + k);
            if (nv != null) copy(ed, k, nv); else ed.remove(k);
        }
        ed.putLong("mode_t", System.currentTimeMillis()).apply();
    }

    static int defPanelPct(boolean material) { return material || android.os.Build.VERSION.SDK_INT < 31 ? 100 : 80; }

    static boolean isLookKey(String b) {
        for (int i = LOOK_FROM; i < GLOBAL_KEYS.length; i++) if (GLOBAL_KEYS[i].equals(b)) return true;
        return false;
    }
>>>>>>> upstream/main:app/src/main/java/com/lightboard/keyboard/Ui.java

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
<<<<<<< HEAD:app/src/main/java/com/mysticlight/keyboard/Ui.java
        if (sp.getBoolean("glob1", false)) { migrateHeightWidth(sp); return; }
=======
        if (sp.getBoolean("glob2", false)) return;
>>>>>>> upstream/main:app/src/main/java/com/lightboard/keyboard/Ui.java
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
<<<<<<< HEAD:app/src/main/java/com/mysticlight/keyboard/Ui.java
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
=======
        for (String k : all.keySet()) {
            if (!k.startsWith("a:")) continue;
            int i = k.lastIndexOf(':') + 1;
            String n = k.substring(i);
            if (n.length() < 3 || n.charAt(1) != '_' || (n.charAt(0) != 'g' && n.charAt(0) != 'i') || !isGlobalKey(n.substring(2))) continue;
            String nk = k.substring(0, i) + n.substring(2);
            if (n.startsWith(pre) && !all.containsKey(nk)) copy(ed, nk, all.get(k));
            ed.remove(k);
>>>>>>> upstream/main:app/src/main/java/com/lightboard/keyboard/Ui.java
        }
        ed.putBoolean("glob2", true).apply();
    }

    static boolean tablet(Context c) { return c.getResources().getConfiguration().smallestScreenWidthDp >= 600; }

    static boolean cupertinoId(String v) { return v != null && (v.equals("cupertino") || v.length() == 3); }

    static int defRound(Context c, boolean cupertino) { return cupertino && tablet(c) ? 65 : Shape.DEFAULT; }

    static float heightMul(Context c) { return tablet(c) ? 1.3f : 1f; }
    static float textMul(Context c) { return tablet(c) ? 1.25f : 1f; }
}
