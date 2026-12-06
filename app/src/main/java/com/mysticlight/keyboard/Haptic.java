package com.mysticlight.keyboard;

import android.content.Context;
import android.os.Build;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.os.VibratorManager;
import android.os.SystemClock;
import android.view.View;

/** Vibration with an adjustable strength. At 100 % keys use the system keyboard haptic; below that the motor is driven directly. */
final class Haptic {
    /** Strength 10..100 and whether settings sliders tick. Set by the keyboard service and the settings screen. */
    static volatile int pct = 60;
    static volatile boolean sliders = true;

    private static Vibrator vib;
    private static boolean looked;
    private static long lastTick;

    private Haptic() {}

    private static Vibrator get(Context c) {
        if (!looked) {
            looked = true;
            try {
                Context a = c.getApplicationContext();
                if (Build.VERSION.SDK_INT >= 31) {
                    VibratorManager m = (VibratorManager) a.getSystemService(Context.VIBRATOR_MANAGER_SERVICE);
                    vib = m == null ? null : m.getDefaultVibrator();
                } else {
                    vib = (Vibrator) a.getSystemService(Context.VIBRATOR_SERVICE);
                }
            } catch (Throwable ignored) { vib = null; }
        }
        return vib != null && vib.hasVibrator() ? vib : null;
    }

    /** A key press or long press. */
    static void tap(View v, int systemConstant) {
        if (pct >= 100) { v.performHapticFeedback(systemConstant); return; }
        if (!pulse(v.getContext(), 11 + pct / 8, pct)) v.performHapticFeedback(systemConstant);
    }

    /** A light tick for a settings slider step. Rate limited so fast drags do not buzz continuously. */
    static void tick(View v) {
        if (!sliders) return;
        long now = SystemClock.uptimeMillis();
        if (now - lastTick < 28) return;
        lastTick = now;
        if (!pulse(v.getContext(), 6, Math.max(25, pct * 3 / 4))) v.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK);
    }

    private static boolean pulse(Context c, int ms, int strength) {
        Vibrator vb = get(c);
        if (vb == null) return false;
        try {
            int amp = Math.max(1, Math.min(255, Math.round(255f * strength / 100f)));
            if (Build.VERSION.SDK_INT >= 26) {
                if (vb.hasAmplitudeControl()) vb.vibrate(VibrationEffect.createOneShot(ms, amp));
                else if (Build.VERSION.SDK_INT >= 29) vb.vibrate(VibrationEffect.createPredefined(strength < 35 ? VibrationEffect.EFFECT_TICK : strength < 70 ? VibrationEffect.EFFECT_CLICK : VibrationEffect.EFFECT_HEAVY_CLICK));
                else vb.vibrate(VibrationEffect.createOneShot(Math.max(4, ms * strength / 60), VibrationEffect.DEFAULT_AMPLITUDE));
            } else {
                vb.vibrate(Math.max(4, ms * strength / 60));
            }
            return true;
        } catch (Throwable t) {
            return false;
        }
    }
}
