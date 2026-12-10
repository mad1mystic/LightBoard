package com.mysticlight.keyboard;

import android.animation.ValueAnimator;
import android.view.View;
import android.view.ViewTreeObserver;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.OvershootInterpolator;

/**
 * The one-hand mode glide, as the original keyboard does it, packaged so every transition moves the same way:
 * the final layout is applied at once and only transforms (scale, translation, alpha) animate to it, on a GPU layer.
 * Curves and timings are the original's: overshoot 0.8 for arrivals, overshoot 0.7 for side switches, decelerate 1.6
 * for the follower and for exits.
 */
final class Glide {
    static final int IN_MS = 340, SWITCH_MS = 380, FOLLOW_MS = 300, FOLLOW_DELAY_MS = 60, OUT_MS = 280, FADE_OUT_MS = 200;
    static final float OVERSHOOT = 0.8f, OVERSHOOT_SWITCH = 0.7f, DECEL = 1.6f;

    /** Spring used while a finger drags: stiff and well damped, so the board follows without wobbling. */
    private static final float SPRING_K = 900f, SPRING_ZETA = 0.9f, SETTLE = 0.02f;

    private Glide() { }

    static OvershootInterpolator overshoot() { return new OvershootInterpolator(OVERSHOOT); }

    static DecelerateInterpolator decel() { return new DecelerateInterpolator(DECEL); }

    /** A layer arriving: it slides up from dy and fades in with the arrival overshoot. */
    static void in(View v, float dy) {
        v.animate().cancel();
        v.setVisibility(View.VISIBLE);
        v.setAlpha(0f);
        v.setTranslationY(dy);
        v.animate().alpha(1f).translationY(0f).setDuration(IN_MS).setInterpolator(overshoot()).withLayer().start();
    }

    /** A layer leaving: it slides down by dy and fades out, decelerating. */
    static void out(final View v, float dy, final Runnable end) {
        v.animate().cancel();
        v.animate().alpha(0f).translationY(dy).setDuration(OUT_MS).setInterpolator(decel()).withLayer()
                .withEndAction(new Runnable() { @Override public void run() { if (end != null) end.run(); } }).start();
    }

    /** A view fading to a value, decelerating, for the board behind a panel. */
    static void fade(View v, float to, int ms, Runnable end) {
        v.animate().cancel();
        android.view.ViewPropertyAnimator a = v.animate().alpha(to).setDuration(ms).setInterpolator(decel()).withLayer();
        if (end != null) a.withEndAction(end);
        a.start();
    }

    /**
     * Glides a view whose layout has just changed from its old bounds to the new ones. Call it right after applying
     * the new layout, passing the bounds the view had before. The view jumps to its new layout at once and animates
     * the old look away, anchored at its bottom-left corner, so nothing is laid out again during the glide.
     */
    static void flip(final View v, final int ol, final int ot, final int ow, final int oh, final Runnable perFrame) {
        flip(v, ol, ot, ow, oh, IN_MS, overshoot(), perFrame);
    }

    /**
     * The same glide with an explicit duration and curve. Leaving one-handed mode must not overshoot: the board
     * is already full width, and any value over 1 draws it past the screen edge (clipped and blurred), which
     * looks like a wash-out rather than a glide. Arrivals can overshoot because they end below their start.
     */
    static void flip(final View v, final int ol, final int ot, final int ow, final int oh,
                     final int ms, final android.animation.TimeInterpolator curve, final Runnable perFrame) {
        if (v == null || ow <= 0 || oh <= 0) return;
        v.animate().cancel();
        v.getViewTreeObserver().addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener() {
            @Override public boolean onPreDraw() {
                v.getViewTreeObserver().removeOnPreDrawListener(this);
                int nw = v.getWidth(), nh = v.getHeight();
                android.util.Log.i("MLB_OH", "flip new=[" + v.getLeft() + "," + v.getTop() + "," + nw + "," + nh
                        + "] old=[" + ol + "," + ot + "," + ow + "," + oh + "] ms=" + ms);
                if (nw <= 0 || nh <= 0 || (nw == ow && nh == oh && v.getLeft() == ol && v.getTop() == ot)) return true;
                v.setPivotX(0f);
                v.setPivotY(nh);
                v.setScaleX(ow / (float) nw);
                v.setScaleY(oh / (float) nh);
                v.setTranslationX(ol - v.getLeft());
                v.setTranslationY((ot + oh) - (v.getTop() + nh));
                android.view.ViewPropertyAnimator a = v.animate().scaleX(1f).scaleY(1f).translationX(0f).translationY(0f)
                        .setDuration(ms).setInterpolator(curve).withLayer();
                if (perFrame != null) a.setUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
                    @Override public void onAnimationUpdate(ValueAnimator animation) { perFrame.run(); }
                });
                a.start();
                return true;
            }
        });
        v.requestLayout();
    }

    /** Moves x[i] one frame toward target with a damped spring. Returns true once it has settled on the target. */
    static boolean chase(float[] x, float[] vel, int i, float target, float dtMs) {
        float dt = Math.min(dtMs, 40f) / 1000f;
        float c = 2f * SPRING_ZETA * (float) Math.sqrt(SPRING_K);
        int steps = 2;
        float h = dt / steps;
        for (int s = 0; s < steps; s++) {
            float a = SPRING_K * (target - x[i]) - c * vel[i];
            vel[i] += a * h;
            x[i] += vel[i] * h;
        }
        if (Math.abs(target - x[i]) < SETTLE && Math.abs(vel[i]) < SETTLE * 20f) {
            x[i] = target;
            vel[i] = 0f;
            return true;
        }
        return false;
    }
}
