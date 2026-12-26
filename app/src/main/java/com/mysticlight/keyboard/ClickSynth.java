package com.mysticlight.keyboard;

import java.util.Random;

final class ClickSynth {
    private ClickSynth() { }

    static final int RATE = 48000;
    private static final float SECONDS = 0.06f;

    private static final float[] FREQ = {2100f, 1500f, 1150f}, TAU = {0.0085f, 0.011f, 0.013f};

    static final String[] STYLES = {"Классический", "Мягкий", "Дерево", "Механика", "Машинка", "Капля", "Пузырёк", "Стекло", "Барабан", "Ретро", "Щелчок", "Короткий"};

    private static final float[][] SHAPE = {
        {1f, 1f, 2.7f, 0.45f, 0.5f, 0.7f, 0f}, {0.55f, 1.1f, 2f, 0.2f, 0.1f, 0.7f, 0f}, {0.38f, 0.7f, 3.9f, 0.5f, 0.25f, 1.2f, 0f},
        {1.25f, 0.6f, 1.53f, 0.8f, 1.4f, 2f, 0f}, {0.9f, 0.8f, 2.1f, 0.6f, 2.2f, 3.5f, 0f}, {0.45f, 1.3f, 2f, 0f, 0f, 0.7f, 1.2f},
        {0.3f, 1f, 2f, 0.1f, 0f, 0.7f, 2.5f}, {1.7f, 1.8f, 2.76f, 0.55f, 0.05f, 0.5f, 0f}, {0.16f, 1.2f, 1.6f, 0.3f, 0.15f, 1.5f, -0.3f},
        {0.5f, 0.7f, 3f, 0.33f, 0f, 0.7f, 0f}, {2.2f, 0.25f, 1.5f, 0.3f, 1.6f, 0.6f, 0f}, {0.7f, 0.35f, 2.7f, 0.2f, 0.1f, 0.7f, 0f}};

    static byte[] wav(int kind) { return wav(kind, 0); }

    static byte[] wav(int kind, int style) { return wav(kind, style, RATE); }

    static byte[] wav(int kind, int style, int rate) {
        float[] s = SHAPE[style < 0 || style >= SHAPE.length ? 0 : style];
        int k = Math.max(0, Math.min(2, kind));
        int n = (int) (rate * SECONDS);
        float[] x = new float[n];
        Random r = new Random(7 + k);
        float f = FREQ[k] * s[0], t0 = TAU[k] * s[1], peak = 0f;
        for (int i = 0; i < n; i++) {
            double t = i / (double) rate;
            double u = t + s[6] * t * t / 0.1;
            double body = Math.exp(-t / t0) * (Math.sin(2 * Math.PI * f * u) + s[3] * Math.sin(2 * Math.PI * f * s[2] * u) * Math.exp(-t / (t0 * 0.4)));
            double tick = Math.exp(-t / (s[5] / 1000.0)) * (r.nextDouble() * 2 - 1) * s[4];
            double fade = Math.min(1.0, t / 0.0003);
            x[i] = (float) ((body * 0.7 + tick) * fade);
            peak = Math.max(peak, Math.abs(x[i]));
        }
        float g = peak > 0f ? 0.85f / peak : 1f;
        byte[] out = new byte[44 + 2 * n];
        put(out, 0, "RIFF"); le32(out, 4, 36 + 2 * n); put(out, 8, "WAVE"); put(out, 12, "fmt ");
        le32(out, 16, 16); le16(out, 20, 1); le16(out, 22, 1); le32(out, 24, rate); le32(out, 28, rate * 2); le16(out, 32, 2); le16(out, 34, 16);
        put(out, 36, "data"); le32(out, 40, 2 * n);
        for (int i = 0; i < n; i++) le16(out, 44 + 2 * i, (int) (x[i] * g * 32767f));
        return out;
    }

    private static void put(byte[] b, int o, String s) { for (int i = 0; i < s.length(); i++) b[o + i] = (byte) s.charAt(i); }
    private static void le16(byte[] b, int o, int v) { b[o] = (byte) v; b[o + 1] = (byte) (v >> 8); }
    private static void le32(byte[] b, int o, int v) { le16(b, o, v); le16(b, o + 2, v >> 16); }
}
