package com.mysticlight.keyboard;

import android.content.Context;
import android.content.SharedPreferences;

final class Ui {
    private Ui() { }

    static boolean appBold, karui;
    static String appFont = "sans-serif";

    static float panelR = 18f;

    static final String[] GLOBAL_KEYS = {"swipe", "trail", "autocorrect", "autocaps", "autoperiod", "autospace", "clip", "spacecursor", "langswipe", "langswipedir", "langswipedist", "clearall", "clearhold", "haptic", "hapticpct", "slidervib", "lpms", "autopair", "sound", "soundvol2", "sound_style",
            "theme", "height", "panelround", "botpad", "font", "bold", "keyPct", "panelPct", "panelHue", "panelInt", "keyHue", "keyInt", "round", "keybg", "padw", "padh", "popup", "digits", "hintnum", "hintsym", "hintdia", "words", "toolsauto", "mic", "menuswap", "langkey", "globe", "commakey", "bottombar", "swapicons", "blur", "blurDp", "logo", "micpos", "kfont",
            "neon_shift", "neon_tab", "neon_enter", "neon_space", "neon_page", "neon_comma", "neon_period", "neon_back",
            "bd_shift", "bd_tab", "bd_enter", "bd_space", "bd_page", "bd_comma", "bd_period", "bd_back", "bd_other", "bd_all",
            "sym_all", "sym_hint", "sym_page", "neon_glow", "neon_bw", "neon_sign", "currency", "dotpos", "karui_palette"};

    static final String[] NEON_IDS = {"shift", "tab", "enter", "space", "page", "comma", "period", "back"};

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
        if (sp.getBoolean("mig3", false)) return;
        java.util.Map<String, ?> all = sp.getAll();
        boolean cup = cupertinoId(sp.getString("design", "material"));
        String pre = cup ? "i_" : "g_";
        SharedPreferences.Editor ed = sp.edit();
        if (!sp.contains("design")) ed.putString("design", "karui");
        java.util.LinkedHashMap<String, Object> norm = OldPrefs.normalize(all);
        for (java.util.Map.Entry<String, Object> e : norm.entrySet()) {
            String k = e.getKey();
            if (k.equals("mig3")) continue;
            Object v = e.getValue();
            if (v == null) ed.remove(k);
            else copy(ed, k, v);
        }
        for (String k : all.keySet()) {
            if (!k.startsWith("a:")) continue;
            int i = k.lastIndexOf(':') + 1;
            String n = k.substring(i);
            if (n.length() < 3 || n.charAt(1) != '_' || (n.charAt(0) != 'g' && n.charAt(0) != 'i') || !isGlobalKey(n.substring(2))) continue;
            String nk = k.substring(0, i) + n.substring(2);
            if (n.startsWith(pre) && !all.containsKey(nk)) copy(ed, nk, all.get(k));
            ed.remove(k);
        }
        ed.putBoolean("glob2", true).putBoolean("mig3", true).apply();
    }

    static boolean tablet(Context c) { return c.getResources().getConfiguration().smallestScreenWidthDp >= 600; }

    static boolean cupertinoId(String v) { return v != null && (v.equals("cupertino") || (v.length() == 3 && !v.equals("karui"))); }

    static boolean karuiId(String v) { return "karui".equals(v); }

    static String designId(String v) { return "material".equals(v) ? "material" : cupertinoId(v) ? "cupertino" : "karui"; }

    static int defRound(Context c, boolean cupertino) { return cupertino && tablet(c) ? 65 : Shape.DEFAULT; }

    static float heightMul(Context c) { return tablet(c) ? 1.3f : 1f; }
    static float textMul(Context c) { return tablet(c) ? 1.25f : 1f; }

    static void box(android.graphics.Canvas c, android.graphics.RectF r, float rx, float ry, android.graphics.Paint p) { c.drawRect(r, p); }

    static void box(android.graphics.Canvas c, float l, float t, float r, float b, float rx, float ry, android.graphics.Paint p) { c.drawRect(l, t, r, b, p); }

    static void dot(android.graphics.Canvas c, float x, float y, float r, android.graphics.Paint p) { c.drawRect(x - r, y - r, x + r, y + r, p); }
}
