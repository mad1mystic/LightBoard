package com.mysticlight.keyboard;

import java.util.LinkedHashMap;
import java.util.Map;

final class OldPrefs {
    private OldPrefs() { }

    private static final String[] EXTRA_PREFIXED = {"width", "padl0", "padr0", "padl1", "padr1", "padl2", "padr2",
            "hidesysbar", "gesturegap", "clipright", "clippin"};

    private static String str(Object v) { return v instanceof String ? (String) v : null; }

    private static boolean isScalar(Object v) {
        return v instanceof String || v instanceof Boolean || v instanceof Integer || v instanceof Long || v instanceof Float;
    }

    private static boolean supported(Object v) {
        if (v == null) return true;
        return isScalar(v);
    }

    private static boolean isScheme(String s) {
        for (String x : Theme.SCHEMES) if (x.equals(s)) return true;
        return false;
    }

    private static boolean pkgOk(String p) {
        return p != null && p.length() <= 200 && p.matches("[A-Za-z0-9_]+(\\.[A-Za-z0-9_]+)+");
    }

    private static int clampInt(String s, int lo, int hi) {
        try {
            long v = Long.parseLong(s);
            if (v < lo) return lo;
            if (v > hi) return hi;
            return (int) v;
        } catch (NumberFormatException e) {
            return Integer.MIN_VALUE;
        }
    }

    private static void parseApps(String raw, Map<String, Object> out) {
        if (raw == null || raw.length() > 12000) return;
        for (String e : raw.split(";")) {
            if (e.isEmpty()) continue;
            String[] f = e.split(":");
            if (f.length != 4 && f.length != 8) continue;
            String pkg = f[0];
            if (!pkgOk(pkg)) continue;
            String pre = "a:" + pkg + ":";
            boolean any = false;
            if (!"-".equals(f[1]) && f[1].matches("[a-z]{3,12}")) {
                out.put(pre + "design", Ui.cupertinoId(f[1]) ? "cupertino" : "material");
                any = true;
            }
            if ("light".equals(f[2]) || "dark".equals(f[2]) || "auto".equals(f[2])) {
                out.put(pre + "theme", f[2]);
                any = true;
            }
            if (isScheme(f[3])) {
                out.put(pre + "g_material", f[3]);
                any = true;
            }
            if (f.length == 8) {
                String[] names = {"panelHue", "panelInt", "keyHue", "keyInt"};
                int[] lo = {0, 0, 0, 0}, hi = {Theme.HUE_MAX, 100, Theme.HUE_MAX, 100};
                for (int i = 0; i < 4; i++) {
                    if ("-".equals(f[4 + i])) continue;
                    int v = clampInt(f[4 + i], lo[i], hi[i]);
                    if (v == Integer.MIN_VALUE) continue;
                    out.put(pre + names[i], v);
                    any = true;
                }
            }
            if (any) out.put(pre + "_", true);
        }
    }

    static LinkedHashMap<String, Object> normalize(Map<String, ?> in) {
        LinkedHashMap<String, Object> out = new LinkedHashMap<>();
        if (in == null) return out;
        for (Map.Entry<String, ?> e : in.entrySet()) {
            if (!supported(e.getValue())) continue;
            out.put(e.getKey(), e.getValue());
        }
        boolean cup = Ui.cupertinoId(str(in.get("design")));
        String pre = cup ? "i_" : "g_", other = cup ? "g_" : "i_";
        String[][] prefixed = new String[Ui.GLOBAL_KEYS.length + EXTRA_PREFIXED.length][];
        int n = 0;
        for (String k : Ui.GLOBAL_KEYS) prefixed[n++] = new String[]{k};
        for (String k : EXTRA_PREFIXED) prefixed[n++] = new String[]{k};
        for (String[] row : prefixed) {
            String k = row[0];
            if (!in.containsKey(k)) {
                Object v = in.get(pre + k);
                if (v == null) v = in.get(other + k);
                if (v != null) out.put(k, v);
            }
            if (in.containsKey("g_" + k)) out.put("g_" + k, null);
            if (in.containsKey("i_" + k)) out.put("i_" + k, null);
        }
        Object apps = in.get("apps");
        if (apps instanceof String) {
            parseApps((String) apps, out);
            out.put("apps", null);
        }
        return out;
    }
}
