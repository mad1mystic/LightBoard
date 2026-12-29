package com.mysticlight.keyboard;

import android.content.Context;
import android.graphics.Color;
import android.os.Build;

final class Theme {
    static final int ACCENT = Color.rgb(0, 122, 255), ACCENT_DOWN = Color.rgb(0, 98, 214);

    boolean dark, blur, karui;
    String karuiPalette = "gruvbox";
    int panelPct = 60, keyPct = 100;
    int key, keyDown, spec, specDown, space, text, muted, div, shadow, pop, panelTop, panelBot;
    int accent = ACCENT, onAccent = Color.WHITE;
    int panelHue, panelInt, keyHue, keyInt, keyText, keyMuted;

    private static final int DARK_TEXT = Color.rgb(28, 29, 34), DARK_MUTED = Color.rgb(104, 108, 120),
            LIGHT_TEXT = Color.rgb(244, 245, 250), LIGHT_MUTED = Color.rgb(160, 164, 178);

    Theme() { update(); }

    boolean set(boolean dark, boolean blur, int panelPct) { return set(dark, blur, panelPct, 0, 0, 0, 0, 100); }

    boolean set(boolean dark, boolean blur, int panelPct, int pHue, int pInt, int kHue, int kInt, int keyPct) {
        if (!this.karui && this.dark == dark && this.blur == blur && this.panelPct == panelPct && this.keyPct == keyPct && panelHue == pHue && panelInt == pInt && keyHue == kHue && keyInt == kInt) return false;
        this.dark = dark; this.blur = blur; this.karui = false; this.panelPct = panelPct; this.keyPct = keyPct;
        panelHue = pHue; panelInt = pInt; keyHue = kHue; keyInt = kInt;
        update();
        return true;
    }

    static final int HUE_MAX = 380;

    static final int[] NEON_COLORS = {
        0,
        Color.rgb(34, 245, 255),
        Color.rgb(255, 59, 212),
        Color.rgb(124, 255, 79),
        Color.rgb(255, 200, 61),
        Color.rgb(164, 107, 255),
        Color.rgb(255, 77, 94),
        Color.rgb(61, 139, 255),
        Color.rgb(43, 255, 176),
    };

    static final int NEON_SHIFT = 0, NEON_TAB = 1, NEON_ENTER = 2, NEON_SPACE = 3,
            NEON_PAGE = 4, NEON_COMMA = 5, NEON_PERIOD = 6, NEON_BACK = 7, NEON_KINDS = 8;

    static final int BORDER_OTHER = NEON_KINDS, BORDER_ALL = NEON_KINDS + 1, BORDER_KINDS = NEON_KINDS + 2;

    static final int SYM_HINT = 0, SYM_PAGE = 1, SYM_ALL = 2, SYM_KINDS = 3;

    private static final int[] neonIdx = new int[NEON_KINDS];
    private static final int[] borderIdx = new int[BORDER_KINDS];
    private static final int[] symIdx = new int[SYM_KINDS];

    static volatile int glow = 60, borderHalfDp = 4;
    static volatile boolean sign;

    static boolean setBorder(int kind, int idx) {
        if (kind < 0 || kind >= BORDER_KINDS) return false;
        if (idx < 0 || idx >= NEON_COLORS.length) idx = 0;
        if (borderIdx[kind] == idx) return false;
        borderIdx[kind] = idx;
        return true;
    }

    static int border(int kind) {
        if (kind < 0 || kind >= BORDER_KINDS) return 0;
        return NEON_COLORS[borderIdx[kind]];
    }

    static boolean setSym(int kind, int idx) {
        if (kind < 0 || kind >= SYM_KINDS) return false;
        if (idx < 0 || idx >= NEON_COLORS.length) idx = 0;
        if (symIdx[kind] == idx) return false;
        symIdx[kind] = idx;
        return true;
    }

    static int sym(int kind) {
        if (kind < 0 || kind >= SYM_KINDS) return 0;
        int own = NEON_COLORS[symIdx[kind]];
        return own != 0 || kind == SYM_ALL ? own : NEON_COLORS[symIdx[SYM_ALL]];
    }

    static boolean setFx(int glowPct, int borderHalf, boolean signStyle) {
        int g = Math.max(0, Math.min(100, glowPct)), b = Math.max(2, Math.min(6, borderHalf));
        boolean ch = g != glow || b != borderHalfDp || signStyle != sign;
        glow = g; borderHalfDp = b; sign = signStyle;
        return ch;
    }

    static boolean setNeon(int kind, int idx) {
        if (kind < 0 || kind >= NEON_KINDS) return false;
        if (idx < 0 || idx >= NEON_COLORS.length) idx = 0;
        if (neonIdx[kind] == idx) return false;
        neonIdx[kind] = idx;
        return true;
    }

    static int neon(int kind) {
        if (kind < 0 || kind >= NEON_KINDS) return 0;
        return NEON_COLORS[neonIdx[kind]];
    }

    static int onColor(int c) { return light(c) ? Color.rgb(18, 20, 26) : Color.rgb(250, 250, 255); }

    static int hueColor(int h) { return hue(h, 1f); }

    private static int hue(int h, float v) {
        if (h > 360) {
            int k = Math.max(0, Math.round(255f * v * (HUE_MAX - Math.min(h, HUE_MAX)) / (HUE_MAX - 360)));
            return Color.rgb(k, 0, 0);
        }
        return Color.HSVToColor(new float[]{h % 360, 1f, v});
    }

    private static int tintTo(int base, int target, float t) {
        float u = 1f - t;
        return Color.argb(Color.alpha(base), Math.round(Color.red(base) * u + Color.red(target) * t),
                Math.round(Color.green(base) * u + Color.green(target) * t), Math.round(Color.blue(base) * u + Color.blue(target) * t));
    }

    private static boolean light(int c) { return 0.299f * Color.red(c) + 0.587f * Color.green(c) + 0.114f * Color.blue(c) > 148f; }

    private void tint() {
        if (panelInt > 0) {
            int tp = hue(panelHue, 1f);
            float t = panelInt / 100f;
            panelTop = tintTo(panelTop, tp, t);
            panelBot = tintTo(panelBot, tp, t);
            boolean lt = light(panelBot);
            text = lt ? DARK_TEXT : LIGHT_TEXT;
            muted = lt ? DARK_MUTED : LIGHT_MUTED;
            div = lt ? Color.argb(50, 70, 78, 110) : Color.argb(60, 255, 255, 255);
        }
        if (keyInt > 0) {
            int tk = hue(keyHue, 1f), ts = hue(keyHue, 0.86f);
            float t = keyInt / 100f;
            key = tintTo(key, tk, t);
            space = tintTo(space, tk, t);
            pop = tintTo(pop, tk, t);
            spec = tintTo(spec, ts, t);
            keyDown = tintTo(keyDown, dark ? mix(key, Color.WHITE, 0.18f) : mix(key, Color.BLACK, 0.12f), t);
            specDown = tintTo(specDown, dark ? mix(spec, Color.WHITE, 0.18f) : mix(spec, Color.BLACK, 0.12f), t);
            boolean lt = light(key);
            keyText = lt ? DARK_TEXT : LIGHT_TEXT;
            keyMuted = lt ? DARK_MUTED : LIGHT_MUTED;
        }
    }

    private void update() {
        int pa = Math.round(255f * panelPct / 100f);
        if (dark) {
            panelTop = Color.argb(pa, 46, 48, 60);
            panelBot = Color.argb(Math.min(255, pa + 10), 36, 38, 48);
            key = Color.argb(blur ? 236 : 250, 98, 100, 112);
            keyDown = Color.rgb(132, 134, 148);
            spec = Color.argb(blur ? 226 : 244, 68, 70, 82);
            specDown = Color.rgb(104, 106, 120);
            space = Color.argb(blur ? 236 : 250, 98, 100, 112);
            text = Color.rgb(244, 245, 250); muted = Color.rgb(160, 164, 178);
            div = Color.argb(60, 255, 255, 255); shadow = Color.argb(70, 0, 0, 0);
            pop = Color.rgb(124, 126, 140);
        } else {
            panelTop = Color.argb(pa, 238, 241, 252);
            panelBot = Color.argb(Math.min(255, pa + 10), 230, 234, 248);
            key = Color.argb(blur ? 240 : 250, 251, 252, 255);
            keyDown = Color.rgb(203, 208, 225);
            spec = Color.argb(blur ? 226 : 244, 237, 240, 250);
            specDown = Color.rgb(203, 208, 225);
            space = Color.argb(blur ? 236 : 248, 246, 248, 254);
            text = Color.rgb(28, 29, 34); muted = Color.rgb(104, 108, 120);
            div = Color.argb(50, 70, 78, 110); shadow = Color.argb(24, 40, 50, 90);
            pop = Color.rgb(255, 255, 255);
        }
        keyText = text; keyMuted = muted;
        if (panelInt > 0 || keyInt > 0) tint();
        fadeKeys();
    }

    private void fadeKeys() {
        if (keyPct >= 100) return;
        float f = keyPct / 100f;
        key = fade(key, f); space = fade(space, f); spec = fade(spec, f); keyDown = fade(keyDown, f); specDown = fade(specDown, f);
    }

    static int fade(int c, float f) {
        if (f >= 0.999f) return c;
        if (f <= 0f) return c & 0x00FFFFFF;
        return (Math.round((c >>> 24) * f) << 24) | (c & 0x00FFFFFF);
    }

    static int mix(int a, int b, float t) {
        if (t <= 0f) return a;
        if (t >= 1f) return b;
        float u = 1f - t;
        int aa = (a >>> 24) & 255, ar = (a >>> 16) & 255, ag = (a >>> 8) & 255, ab = a & 255;
        int ba = (b >>> 24) & 255, br = (b >>> 16) & 255, bg = (b >>> 8) & 255, bb = b & 255;
        int ca = Math.round(aa * u + ba * t), cr = Math.round(ar * u + br * t), cg = Math.round(ag * u + bg * t), cb = Math.round(ab * u + bb * t);
        return (ca << 24) | (cr << 16) | (cg << 8) | cb;
    }

    static final String[] SCHEMES = {"auto", "blue", "green", "purple", "red", "orange", "teal", "yellow", "pink", "indigo", "cyan", "lime", "brown", "grey"};

    static final String[] KARUI_PALETTES = {"gruvbox", "everforest", "tokyo_night", "catppuccin", "nord", "dracula"};
    static final String[] KARUI_NAMES = {"Gruvbox", "Everforest", "Tokyo Night", "Catppuccin", "Nord", "Dracula"};

    private static final int[][] KARUI_DARK = {
        {0xFF282828, 0xFF3C3836, 0xFF504945, 0xFFEBDBB2, 0xFFA89984, 0xFF665C54, 0xFFFE8019},
        {0xFF2D353B, 0xFF343F44, 0xFF3D484D, 0xFFD3C6AA, 0xFF859289, 0xFF475258, 0xFFA7C080},
        {0xFF1A1B26, 0xFF24283B, 0xFF292E42, 0xFFC0CAF5, 0xFF565F89, 0xFF3B4261, 0xFF7AA2F7},
        {0xFF1E1E2E, 0xFF313244, 0xFF45475A, 0xFFCDD6F4, 0xFFA6ADC8, 0xFF585B70, 0xFFCBA6F7},
        {0xFF2E3440, 0xFF3B4252, 0xFF434C5E, 0xFFECEFF4, 0xFFD8DEE9, 0xFF4C566A, 0xFF88C0D0},
        {0xFF282A36, 0xFF343746, 0xFF44475A, 0xFFF8F8F2, 0xFFA4A8B8, 0xFF6272A4, 0xFFBD93F9}
    };

    private static final int[][] KARUI_LIGHT = {
        {0xFFFBF1C7, 0xFFF2E5BC, 0xFFEBDBB2, 0xFF3C3836, 0xFF7C6F64, 0xFFBDAE93, 0xFFAF3A03},
        {0xFFFDF6E3, 0xFFF4F0D9, 0xFFEFEBD4, 0xFF5C6A72, 0xFF829181, 0xFFD8D3BA, 0xFF8DA101},
        {0xFFE1E2E7, 0xFFD0D5E3, 0xFFC4C8DA, 0xFF3760BF, 0xFF6172B0, 0xFFA8AECB, 0xFF2E7DE9},
        {0xFFEFF1F5, 0xFFE6E9EF, 0xFFCCD0DA, 0xFF4C4F69, 0xFF6C6F85, 0xFFBCC0CC, 0xFF8839EF},
        {0xFFECEFF4, 0xFFE5E9F0, 0xFFD8DEE9, 0xFF2E3440, 0xFF4C566A, 0xFFB8C0CC, 0xFF5E81AC},
        {0xFFFFFBEB, 0xFFF5F0E1, 0xFFEBE5D4, 0xFF1F1F1F, 0xFF6C664B, 0xFFCFC9B8, 0xFF644AC9}
    };

    static int karuiIndex(String palette) {
        if (palette != null) for (int i = 0; i < KARUI_PALETTES.length; i++) if (KARUI_PALETTES[i].equals(palette)) return i;
        return 0;
    }

    static boolean isKaruiPalette(String p) {
        if (p == null) return false;
        for (String x : KARUI_PALETTES) if (x.equals(p)) return true;
        return false;
    }

    static int karuiColor(String palette, boolean dark, int role) {
        int idx = karuiIndex(palette);
        int[] row = dark ? KARUI_DARK[idx] : KARUI_LIGHT[idx];
        return row[Math.max(0, Math.min(row.length - 1, role))];
    }

    static int seedOf(String s) {
        switch (s == null ? "auto" : s) {
            case "blue": return Color.rgb(52, 87, 181);
            case "green": return Color.rgb(46, 125, 84);
            case "purple": return Color.rgb(103, 80, 164);
            case "red": return Color.rgb(179, 38, 30);
            case "orange": return Color.rgb(176, 96, 0);
            case "teal": return Color.rgb(0, 109, 119);
            case "yellow": return Color.rgb(140, 115, 0);
            case "pink": return Color.rgb(170, 45, 110);
            case "indigo": return Color.rgb(62, 70, 170);
            case "cyan": return Color.rgb(0, 100, 150);
            case "lime": return Color.rgb(95, 125, 20);
            case "brown": return Color.rgb(121, 85, 72);
            case "grey": return Color.rgb(96, 106, 115);
            default: return 0;
        }
    }

    boolean setMaterial(Context c, boolean dark, String scheme) { return setMaterial(c, dark, scheme, 0, 0, 0, 0, 100, 100); }

    private int sig() { return java.util.Arrays.hashCode(new int[]{karui ? 1 : 0, dark ? 1 : 0, panelPct, keyPct, panelTop, panelBot, key, spec, text, muted, div, accent, onAccent, panelHue, panelInt, keyHue, keyInt}); }

    boolean setKarui(boolean dark, String palette, int panelPct, int keyPct) {
        int h0 = sig();
        String pal = isKaruiPalette(palette) ? palette : KARUI_PALETTES[0];
        this.karui = true; this.karuiPalette = pal;
        this.dark = dark; this.blur = false; this.panelPct = panelPct; this.keyPct = keyPct;
        int bgC = karuiColor(pal, dark, 0), keyC = karuiColor(pal, dark, 1), specC = karuiColor(pal, dark, 2);
        int txt = karuiColor(pal, dark, 3), mut = karuiColor(pal, dark, 4), dv = karuiColor(pal, dark, 5), acc = karuiColor(pal, dark, 6);
        panelTop = panelBot = bgC; key = keyC; space = keyC; spec = specC;
        keyDown = mix(keyC, txt, 0.14f); specDown = mix(specC, txt, 0.14f);
        text = txt; muted = mut; div = dv; shadow = 0; pop = keyC;
        accent = acc; onAccent = light(acc) ? DARK_TEXT : LIGHT_TEXT;
        keyText = txt; keyMuted = mut;
        panelHue = 0; panelInt = 0; keyHue = 0; keyInt = 0;
        if (panelPct < 100) { panelTop = fade(panelTop, panelPct / 100f); panelBot = fade(panelBot, panelPct / 100f); }
        fadeKeys();
        return sig() != h0;
    }

    boolean setMaterial(Context c, boolean dark, String scheme, int pHue, int pInt, int kHue, int kInt, int panelPct, int keyPct) {
        int h0 = sig();
        this.dark = dark; this.blur = false; this.karui = false; this.panelPct = panelPct; this.keyPct = keyPct;
        int panel, keyC, specC, txt, mut, dv, acc, onAcc;
        if (dark) {
            panel = Color.rgb(27, 28, 32); keyC = Color.rgb(52, 54, 59); specC = Color.rgb(68, 71, 78);
            txt = Color.rgb(228, 230, 236); mut = Color.rgb(160, 164, 176); dv = Color.rgb(80, 83, 90);
            acc = Color.rgb(168, 199, 250); onAcc = Color.rgb(6, 46, 111);
        } else {
            panel = Color.rgb(241, 244, 249); keyC = Color.WHITE; specC = Color.rgb(221, 226, 222);
            txt = Color.rgb(30, 30, 30); mut = Color.rgb(96, 100, 112); dv = Color.rgb(198, 202, 205);
            acc = Color.rgb(52, 87, 181); onAcc = Color.WHITE;
        }
        int seed = seedOf(scheme);
        if (seed != 0) {
            int W = Color.WHITE;
            if (dark) {
                panel = mix(Color.rgb(24, 25, 28), seed, 0.12f); keyC = mix(Color.rgb(48, 50, 55), seed, 0.14f);
                specC = mix(Color.rgb(62, 65, 70), seed, 0.30f); dv = mix(Color.rgb(70, 72, 78), seed, 0.25f);
                acc = mix(seed, W, 0.55f); onAcc = mix(seed, Color.BLACK, 0.75f);
                txt = Color.rgb(230, 232, 238); mut = Color.rgb(160, 164, 176);
            } else {
                panel = mix(W, seed, 0.07f); keyC = W; specC = mix(W, seed, 0.20f); dv = mix(W, seed, 0.28f);
                acc = seed; onAcc = W; txt = Color.rgb(28, 28, 30); mut = Color.rgb(96, 100, 112);
            }
        } else if (Build.VERSION.SDK_INT >= 31) {
            try {
                panel = c.getColor(dark ? android.R.color.system_neutral1_900 : android.R.color.system_neutral1_50);
                specC = c.getColor(dark ? android.R.color.system_accent2_700 : android.R.color.system_accent2_100);
                keyC = c.getColor(dark ? android.R.color.system_neutral1_700 : android.R.color.system_neutral1_0);
                txt = c.getColor(dark ? android.R.color.system_neutral1_100 : android.R.color.system_neutral1_900);
                mut = c.getColor(dark ? android.R.color.system_neutral2_300 : android.R.color.system_neutral2_600);
                dv = c.getColor(dark ? android.R.color.system_neutral2_600 : android.R.color.system_neutral2_200);
                acc = c.getColor(dark ? android.R.color.system_accent1_200 : android.R.color.system_accent1_600);
                onAcc = c.getColor(dark ? android.R.color.system_accent1_800 : android.R.color.system_accent1_0);
            } catch (RuntimeException ignored) { }
        }
        panelTop = panelBot = panel; key = keyC; space = keyC; spec = specC;
        keyDown = mix(keyC, txt, 0.14f); specDown = mix(specC, txt, 0.14f);
        text = txt; muted = mut; div = dv; shadow = Color.argb(40, 0, 0, 0); pop = keyC;
        accent = acc; onAccent = onAcc;
        keyText = txt; keyMuted = mut;
        panelHue = pHue; panelInt = pInt; keyHue = kHue; keyInt = kInt;
        if (pInt > 0 || kInt > 0) tint();
        if (panelPct < 100) { panelTop = fade(panelTop, panelPct / 100f); panelBot = fade(panelBot, panelPct / 100f); }
        fadeKeys();
        return sig() != h0;
    }
}
