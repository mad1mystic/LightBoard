package com.mysticlight.keyboard;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.Manifest;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.inputmethodservice.InputMethodService;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.SystemClock;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.text.InputType;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.OvershootInterpolator;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InlineSuggestionsRequest;
import android.view.inputmethod.InlineSuggestionsResponse;
import android.view.inputmethod.InputConnection;
import android.view.inputmethod.InputMethodManager;
import android.view.inputmethod.InputMethodSubtype;
import android.widget.FrameLayout;
import android.widget.PopupWindow;
import android.widget.LinearLayout;
import android.widget.Toast;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Locale;
import org.json.JSONException;
import org.json.JSONObject;

public final class MysticLightIme extends InputMethodService implements KeyboardView.Listener {

    private static final int OFF = 0, ON = 1, LOCK = 2;
    private static final String[] DEF_EN = {"i", "hello", "how", "the", "not", "yes"};
    private static final String SENTENCE_END = ".!?", PUNCT = ".,!?;:";
    private static final long CLIP_TTL = 60_000L, FOREGROUND_CLIP_TTL = 1_000L;

    private Board kv;
    private View kvView;
    private boolean material;
    private final Theme gtheme = new Theme();
    private FrameLayout root;
    private EmojiView emoji;
    private ClipView clipPanel;
    private boolean clipShown, clipSearchLayout;
    private int clipH, ohApplied = -1;
    private SideBar side;
    private int ohMode;
    private AutofillBar autofill;
    private boolean toolsOn;
    private final ClipStore clipStore = new ClipStore();
    private boolean clipsLoaded;
    private long slowUntil, lockRetryAt;
    private int lockTries, learnTries;
    private boolean learnLocked;

    private abstract class Loader<T> {
        Thread t;
        T res;
        int gen, loadGen;

        abstract T read();

        void start(String name) {
            if (t != null || bootLocked) return;
            res = null; loadGen = gen;
            Thread th = new Thread(() -> { res = read(); }, name);
            th.setPriority(Thread.MIN_PRIORITY);
            t = th;
            th.start();
        }

        boolean done(long waitMs) {
            Thread x = t;
            if (x == null) return false;
            if (x.isAlive()) {
                if (waitMs <= 0) return false;
                try { x.join(waitMs); } catch (InterruptedException e) { Thread.currentThread().interrupt(); return false; }
                if (x.isAlive()) return false;
            }
            t = null;
            return true;
        }

        void reset() { gen++; t = null; res = null; }
    }

    private final Loader<ClipStore> clipLd = new Loader<ClipStore>() {
        @Override ClipStore read() {
            ClipStore o = new ClipStore();
            try { o.loadFrom(clipFile()); } catch (RuntimeException e) { o.locked = true; }
            return o;
        }
    };
    private final Loader<String[]> learnLd = new Loader<String[]>() {
        @Override String[] read() {
            try { return LearnStore.read(learnFile()); } catch (RuntimeException e) { return LearnStore.LOCKED; }
        }
    };
    private boolean clipMigrate;

    private ClipStore cs() {
        if (!clipsLoaded) {
            clipsLoaded = true;
            clipStore.locked = true;
            String oldClips = state.getString("clips", null);
            if (oldClips != null) { clipStore.load(oldClips); clipMigrate = true; state.edit().remove("clips").apply(); }
            clipLd.start("lb-clips");
        } else {
            collectClips(0);
            if (clipStore.locked && clipLd.t == null && SystemClock.uptimeMillis() >= lockRetryAt) clipLd.start("lb-clips");
        }
        return clipStore;
    }

    private void collectClips(long waitMs) {
        if (!clipLd.done(waitMs)) return;
        ClipStore o = clipLd.res;
        clipLd.res = null;
        if (o == null || clipLd.loadGen != clipLd.gen) return;
        boolean had = clipStore.size() > 0 || clipMigrate;
        if (clipStore.mergeLoaded(o)) {
            lockTries = 0;
            boolean dirty = o.wasLegacy || had;
            if (clipStore.expire(nowMin(), clipTtl())) dirty = true;
            clipMigrate = false;
            if (dirty) saveClips();
        } else {
            if (lockTries < 40) lockTries++;
            lockRetryAt = SystemClock.uptimeMillis() + Math.min(60_000L, 1500L * lockTries);
        }
    }
    private int oneHand;
    private boolean split;
    private int ohKw, ohStart, ohPct;
    private boolean ohDrag;

    private android.animation.ValueAnimator ohAnim;

    private void setOhWidth(int kw, int total) {
        FrameLayout.LayoutParams a = (FrameLayout.LayoutParams) kvView.getLayoutParams();
        if (a.width == kw) return;
        a.width = kw;
        kvView.setLayoutParams(a);
        if (side != null) {
            FrameLayout.LayoutParams b = (FrameLayout.LayoutParams) side.getLayoutParams();
            b.width = total - kw;
            side.setLayoutParams(b);
        }
        syncBg();
    }

    private void syncBg() {
        if (bgView == null || kvView == null) return;
        FrameLayout.LayoutParams k = (FrameLayout.LayoutParams) kvView.getLayoutParams(), b = (FrameLayout.LayoutParams) bgView.getLayoutParams();
        if (b.width == k.width && b.gravity == k.gravity) return;
        b.width = k.width;
        b.gravity = k.gravity;
        bgView.setLayoutParams(b);
    }

    private void resizeOneHand(float dx) {
        if (kvView == null || ohKw <= 0) return;
        int total = floating ? fw() : sw();
        if (!ohDrag) { ohDrag = true; ohStart = ohKw; if (ohAnim != null) ohAnim.cancel(); }
        ohPct = OneHand.clampPct(Math.round((ohStart + (oneHand == 1 ? dx : -dx)) * 100f / total), total, dn());
        setOhWidth((int) (total * ohPct / 100f), total);
    }

    private void endResizeOneHand() {
        if (!ohDrag) return;
        ohDrag = false;
        int total = floating ? fw() : sw();
        cfg.edit().putInt("onehand_w", ohPct).apply();
        ohKw = (int) (total * ohPct / 100f);
        ohApplied = -1;
        applyOneHand(false);
    }
    private ResizeOverlay resizer;
    private float dragL, dragR, dragPctH, dragTotalW = 1f, dragPad, dragH;
    private boolean dragWidthChanged, dragHeightChanged, dragPadChanged, resizeDirty;
    private int resizeHeadroomPx;
    private final ResizeMath.HeightFn heightFn = (scale, padDp) -> kv == null ? 0f : kv.heightFor(scale * Ui.heightMul(this), padDp);

    private int curMode() {
        boolean land = getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE;
        return (land && !Ui.tablet(this)) ? 0 : oneHand;
    }

    private float oneHandFrac() {
        if (oneHand == 0) return 0f;
        int total = Math.max(1, floating ? fw() : sw());
        int pct = OneHand.clampPct(cfg.getInt("onehand_w", 80), total, dn());
        return pct / 100f;
    }

    private float railPct() { return 100f - oneHandFrac() * 100f; }

    private int heightPct() { return Math.max(80, Math.min(160, cfg.getInt("height", 100))); }

    private int boardWidthPct() {
        if (curMode() != 0) return cfg.getInt("onehand_w", 80);
        if (cfg.contains("padl0") && cfg.contains("padr0"))
            return Math.round(100f - cfg.getInt("padl0", 0) / 10f - cfg.getInt("padr0", 0) / 10f);
        return Math.max(50, Math.min(100, cfg.getInt("width", 100)));
    }

    private float[] defaultPads(int mode) {
        if (mode == 1) return new float[]{0f, railPct()};
        if (mode == 2) return new float[]{railPct(), 0f};
        return new float[]{0f, 0f};
    }

    private float[] padsFor(int mode) {
        if (mode == 1 || mode == 2) {
            float rail = railPct();
            return mode == 1 ? new float[]{0f, rail} : new float[]{rail, 0f};
        }
        if (cfg.contains("padl0") && cfg.contains("padr0"))
            return new float[]{cfg.getInt("padl0", 0) / 10f, cfg.getInt("padr0", 0) / 10f};
        return ResizeMath.fromWidth(0, boardWidthPct());
    }

    private String resizeBadge() {
        return Math.round(dragPctH) + "% \u00D7 " + Math.round(100f - dragL - dragR) + "%";
    }

    private void applyLive() {
        if (kv == null || kvView == null) return;
        kv.setHeightScale(dragPctH / 100f * Ui.heightMul(this));
        kv.setBottomPad(Math.round(dragPad));
        int total = Math.max(1, floating ? fw() : sw());
        int lm = Math.round(total * dragL / 100f), rm = Math.round(total * dragR / 100f);
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) kvView.getLayoutParams();
        lp.width = ViewGroup.LayoutParams.MATCH_PARENT;
        lp.leftMargin = lm; lp.rightMargin = rm;
        lp.gravity = Gravity.BOTTOM;
        kvView.setLayoutParams(lp);
        if (side != null && oneHand != 0) {
            FrameLayout.LayoutParams sp = (FrameLayout.LayoutParams) side.getLayoutParams();
            int sideW = oneHand == 2 ? lm : rm;
            sp.width = sideW;
            sp.gravity = (oneHand == 2 ? Gravity.START : Gravity.END) | Gravity.TOP;
            side.setLayoutParams(sp);
        }
        if (resizer != null) resizer.setBottomInset(Math.round(dragPad) * getResources().getDisplayMetrics().density);
    }

    private boolean resizeBy(int handle, float dx, float dy) {
        if (kv == null || kvView == null) return false;
        boolean ok = true;
        float mul = Ui.heightMul(this);
        float den = getResources().getDisplayMetrics().density;
        if (handle == ResizeOverlay.TOP) {
            float[] t = ResizeMath.topDrag(heightFn, dragH, Math.round(dragPad), dy, mul, 80f, 160f);
            if (!Float.isNaN(t[0])) {
                if (t[2] != 0f) ok = false;
                if (Float.compare(t[0], dragPctH) != 0) {
                    dragPctH = t[0]; dragH = t[1]; dragHeightChanged = resizeDirty = true;
                    applyLive();
                }
            }
        } else if (handle == ResizeOverlay.BOTTOM) {
            float[] bd = ResizeMath.bottomDrag(heightFn, dragH, dragPad, dy, den, mul, 80f, 160f, 40f);
            if (!Float.isNaN(bd[1])) {
                if (bd[2] != 0f) ok = false;
                if (bd[0] != dragPad || bd[1] != dragPctH) {
                    dragPad = bd[0]; dragPctH = bd[1]; dragHeightChanged = dragPadChanged = resizeDirty = true;
                    applyLive();
                }
            }
        }
        if (handle == ResizeOverlay.LEFT || handle == ResizeOverlay.RIGHT) {
            int mode = curMode();
            float step = dx / dragTotalW * 100f;
            if (mode == 0) {
                if (handle == ResizeOverlay.LEFT) {
                    float want = dragL + step;
                    float cl = ResizeMath.clampSide(want, 0f, dragR);
                    if (cl != want) ok = false;
                    if (cl != dragL) { dragL = cl; dragWidthChanged = resizeDirty = true; applyLive(); }
                } else {
                    float want = dragR - step;
                    float cl = ResizeMath.clampSide(want, 0f, dragL);
                    if (cl != want) ok = false;
                    if (cl != dragR) { dragR = cl; dragWidthChanged = resizeDirty = true; applyLive(); }
                }
            } else {
                int total = Math.max(1, floating ? fw() : sw());
                int delta = Math.round(handle == ResizeOverlay.LEFT ? -step : step);
                int cur = cfg.getInt("onehand_w", 80);
                int req = cur + delta;
                int pct = OneHand.clampPct(req, total, dn());
                if (pct != req) ok = false;
                if (pct != cur) {
                    cfg.edit().putInt("onehand_w", pct).apply();
                    float rail = 100f - pct;
                    float[] np = mode == 1 ? new float[]{0f, rail} : new float[]{rail, 0f};
                    dragL = np[0]; dragR = np[1];
                    dragWidthChanged = resizeDirty = true;
                    applyLive();
                }
            }
        }
        if (resizer != null) resizer.setBadge(resizeBadge());
        return ok;
    }

    private void commitResize() {
        if (resizeDirty) {
            SharedPreferences.Editor ed = cfg.edit();
            if (dragHeightChanged) ed.putInt("height", Math.round(dragPctH));
            if (dragPadChanged) ed.putInt("botpad", Math.round(dragPad));
            if (dragWidthChanged) {
                int mode = curMode();
                if (mode == 0) {
                    ed.putInt("padl0", Math.round(dragL * 10f)).putInt("padr0", Math.round(dragR * 10f));
                    ed.putInt("width", Math.max(50, Math.min(100, Math.round(100f - dragL - dragR))));
                } else {
                    int total = Math.max(1, floating ? fw() : sw());
                    int w = OneHand.clampPct(Math.round(100f - dragL - dragR), total, dn());
                    ed.putInt("onehand_w", w);
                }
            }
            ed.apply();
            dragWidthChanged = dragHeightChanged = dragPadChanged = false;
            resizeDirty = false;
        }
        if (resizer != null) resizer.setBadge(resizeBadge());
    }

    private void resetResize() {
        if (kv == null || kvView == null) return;
        int mode = curMode();
        int total = Math.max(1, floating ? fw() : sw());
        SharedPreferences.Editor ed = cfg.edit();
        ed.putInt("height", 100).putInt("botpad", 0);
        if (mode == 0) ed.putInt("padl0", 0).putInt("padr0", 0).putInt("width", 100);
        else ed.putInt("onehand_w", OneHand.clampPct(80, total, dn()));
        ed.apply();
        dragPctH = 100f; dragPad = 0f;
        float[] def = padsFor(mode);
        dragL = def[0]; dragR = def[1];
        dragH = kvView.getHeight();
        dragWidthChanged = dragHeightChanged = dragPadChanged = resizeDirty = true;
        applyLive();
        if (resizer != null) resizer.setBadge(resizeBadge());
    }

    private void openResizer() {
        if (root == null || kvView == null) return;
        if (clipShown) return;
        if (resizer != null) { resizer.bringToFront(); return; }
        dragTotalW = Math.max(1, sw());
        dragPctH = heightPct();
        float[] pd0 = padsFor(curMode());
        dragL = pd0[0]; dragR = pd0[1];
        dragPad = Math.max(0, Math.min(40, cfg.getInt("botpad", 0)));
        dragH = Math.max(1, kvView.getHeight());
        dragWidthChanged = dragHeightChanged = dragPadChanged = resizeDirty = false;
        int entryH = Math.max(1, kvView.getHeight());
        int maxH = Math.round(entryH * (160f / Math.max(80f, dragPctH))) + Math.round(40f * getResources().getDisplayMetrics().density);
        int screenH = getResources().getDisplayMetrics().heightPixels;
        resizeHeadroomPx = Math.max(0, Math.min(maxH, Math.round(screenH * 0.6f)) - entryH);
        root.setMinimumHeight(entryH + resizeHeadroomPx);
        resizer = new ResizeOverlay(this, activeTheme(), kvView);
        resizer.setBadge(resizeBadge());
        resizer.setBottomInset(Math.round(dragPad) * getResources().getDisplayMetrics().density);
        resizer.setListener(new ResizeOverlay.Listener() {
            @Override public boolean onResize(int handle, float dx, float dy) { return resizeBy(handle, dx, dy); }
            @Override public void onResizeEnd() { commitResize(); }
            @Override public void onReset() { resetResize(); }
            @Override public void onApply() { commitResize(); closeResizer(); }
        });
        resizer.setAlpha(0f);
        resizer.setScaleX(0.97f);
        resizer.setScaleY(0.97f);
        root.addView(resizer, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.BOTTOM));
        resizer.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(200).setInterpolator(new OvershootInterpolator(0.8f)).start();
    }

    private void closeResizer() {
        final ResizeOverlay r = resizer;
        resizer = null;
        resizeHeadroomPx = 0;
        if (root != null) { root.setMinimumHeight(0); root.requestLayout(); }
        if (r == null || root == null) return;
        r.animate().alpha(0f).scaleX(0.98f).scaleY(0.98f).setDuration(160).setInterpolator(new DecelerateInterpolator(1.2f))
                .withEndAction(() -> { if (root != null) root.removeView(r); }).start();
    }

    private void restoreNormal() {
        closeResizer();
        setOneHandMode(0);
    }

    private android.widget.ImageView bgView;
    private long bgLoaded;

    private void applyBg() {
        long ts = bootLocked || holder == null ? 0L : cfg.getLong("bg_ts", 0L);
        java.io.File f = new java.io.File(getFilesDir(), "bg.jpg");
        if (ts == 0L || !f.exists()) {
            if (bgView != null) { ((FrameLayout) holder).removeView(bgView); bgView = null; bgLoaded = 0L; }
            backdrop(false);
            navFill.setBackgroundColor(activeTheme().panelBot);
            return;
        }
        boolean karuiBg = designKarui();
        if (bgView == null) {
            bgView = new android.widget.ImageView(this);
            bgView.setScaleType(android.widget.ImageView.ScaleType.CENTER_CROP);
            bgView.setClipToOutline(true);
            bgView.setOutlineProvider(new android.view.ViewOutlineProvider() {
                @Override public void getOutline(View v, android.graphics.Outline o) {
                    float r = (karuiBg ? 0f : Ui.panelR) * dn();
                    o.setRoundRect(0, 0, v.getWidth(), v.getHeight() + (floating ? 0 : (int) r), r);
                }
            });
            ((FrameLayout) holder).addView(bgView, 0, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        }
        if (bgLoaded != ts || bgView.getDrawable() == null) {
            android.graphics.BitmapFactory.Options o = new android.graphics.BitmapFactory.Options();
            o.inPreferredConfig = android.graphics.Bitmap.Config.RGB_565;
            bgView.setImageBitmap(android.graphics.BitmapFactory.decodeFile(f.getPath(), o));
            bgLoaded = ts;
        }
        if (Build.VERSION.SDK_INT >= 31) {
            float r = karuiBg ? 0f : cfg.getInt("bg_blur", material ? 0 : 8) * dn();
            bgView.setRenderEffect(r > 0f ? android.graphics.RenderEffect.createBlurEffect(r, r, android.graphics.Shader.TileMode.CLAMP) : null);
        }
        bgView.invalidateOutline();
        syncBg();
        backdrop(true);
        navFill.setBackgroundColor(Theme.fade(activeTheme().panelBot, Board.BACKDROP));
    }

    private void backdrop(boolean on) {
        kv.setBackdrop(on);
        if (emoji != null) emoji.setBackdrop(on);
        if (clipPanel != null) clipPanel.setBackdrop(on);
    }

    private final java.util.HashSet<String> ban = new java.util.HashSet<>();

    private final java.util.HashMap<String, Integer> rej = new java.util.HashMap<>();

    private long rsalt;

    private String rk(String w) {
        if (rsalt == 0L) {
            rsalt = state.getLong("rsalt", 0L);
            if (rsalt == 0L) { rsalt = new java.security.SecureRandom().nextLong() | 1L; state.edit().putLong("rsalt", rsalt).apply(); }
        }
        long x = rsalt;
        for (int i = 0; i < w.length(); i++) x = (x ^ w.charAt(i)) * 0x100000001b3L;
        x ^= x >>> 29; x *= 0xbf58476d1ce4e5b9L; x ^= x >>> 32;
        return "#" + Long.toHexString(x);
    }

    private int rejN(String w) { Integer n = rej.get(rk(w)); return n == null ? 0 : n; }

    private void rejectSplit(String w) {
        if (noLearn) return;
        String k = rk(w);
        if (rej.size() >= 300 && !rej.containsKey(k)) return;
        rej.put(k, rej.getOrDefault(k, 0) + 1);
        StringBuilder sb = new StringBuilder();
        for (java.util.Map.Entry<String, Integer> e : rej.entrySet()) sb.append(sb.length() > 0 ? " " : "").append(e.getKey()).append('=').append(e.getValue());
        cfg.edit().putString("splitrej", sb.toString()).apply();
    }

    private void loadBan() {
        rej.clear();
        for (String e : cfg.getString("splitrej", "").split(" ")) {
            int i = e.indexOf('=');
            if (i > 0) try { String k = e.substring(0, i); rej.put(k.charAt(0) == '#' ? k : rk(k), Integer.parseInt(e.substring(i + 1))); } catch (NumberFormatException ignored) { }
        }
        ban.clear();
        String[] a = cfg.getString("ban", "").split(" ");
        for (int i = 0; i < a.length && i < 500; i++) if (!a[i].isEmpty()) ban.add(a[i]);
    }

    private boolean banned(String w) { return !ban.isEmpty() && ban.contains(w.toLowerCase(Locale.ROOT)); }

    private int unban(String[] a, int n) {
        if (ban.isEmpty()) return n;
        int k = 0;
        for (int i = 0; i < n; i++) if (!banned(a[i])) a[k++] = a[i];
        return k;
    }


    @Override public void onSuggestSwipe(int i, boolean right) {
        if (emojiSearch || i < 0 || i > 2 || commit[i] == null) return;
        if (autofill != null) return;
        String w = commit[i].toLowerCase(Locale.ROOT).trim();
        if (w.isEmpty() || w.indexOf(' ') >= 0) return;
        if (pwdField || incoOn) {
            if (right) android.widget.Toast.makeText(this, L10n.t("Нельзя сохранять в этом поле"), android.widget.Toast.LENGTH_SHORT).show();
            return;
        }
        if (right) {
            boolean ok = learner.learnUserForce(w);
            if (ok) {
                ban.remove(w);
                cfg.edit().putString("ban", android.text.TextUtils.join(" ", ban)).apply();
                saveLearned();
                android.widget.Toast.makeText(this, L10n.t("Добавлено"), android.widget.Toast.LENGTH_SHORT).show();
            } else {
                android.widget.Toast.makeText(this, L10n.t("Не удалось добавить"), android.widget.Toast.LENGTH_SHORT).show();
            }
        } else {
            if (ban.size() >= 500) {
                android.widget.Toast.makeText(this, L10n.t("Список блокировок полон"), android.widget.Toast.LENGTH_SHORT).show();
                return;
            }
            ban.add(w);
            learner.forget(w);
            cfg.edit().putString("ban", android.text.TextUtils.join(" ", ban)).apply();
            saveLearned();
            android.widget.Toast.makeText(this, L10n.t("Заблокировано"), android.widget.Toast.LENGTH_SHORT).show();
        }
        schedule();
    }
    private boolean floating;
    private View spacer, grip, holder;

    private float dn() { return getResources().getDisplayMetrics().density; }

    private int sw() { return getResources().getDisplayMetrics().widthPixels; }

    private int floatRoom() {
        int h = getResources().getDisplayMetrics().heightPixels, kh = kvView != null && kvView.getHeight() > 0 ? kvView.getHeight() : (int) (h * 0.4f);
        return Math.max(0, Math.min((int) (h * 0.6f), h - kh - (grip != null ? grip.getHeight() : 0)));
    }

    private int fw() {
        return (int) (sw() * (getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE ? 0.6f : 0.94f));
    }

    private float fs() { return Math.max(55, Math.min(100, cfg.getInt("float_s", 100))) / 100f; }

    private void fixPivot() {
        inputRoot.setPivotX(inputRoot.getWidth() / 2f);
        inputRoot.setPivotY(inputRoot.getHeight());
    }

    private void moveFloat(float x, float y) {
        android.util.DisplayMetrics dm = getResources().getDisplayMetrics();
        float mx = (dm.widthPixels - fw() * inputRoot.getScaleX()) / 2f;
        inputRoot.setTranslationX(Math.max(-mx, Math.min(mx, x)));
        inputRoot.setTranslationY(Math.max(-(float) floatRoom(), Math.min(0f, y)));
    }

    private void applyFloating(boolean animate) {
        if (inputRoot == null || spacer == null || kv == null) return;
        kv.setFloating(floating);
        android.util.DisplayMetrics dm = getResources().getDisplayMetrics();
        LinearLayout.LayoutParams sp = (LinearLayout.LayoutParams) spacer.getLayoutParams();
        sp.height = floating ? floatRoom() : 0;
        spacer.setLayoutParams(sp);
        grip.setVisibility(floating ? View.VISIBLE : View.GONE);
        navFill.setVisibility(floating ? View.GONE : View.VISIBLE);
        if (floating) inputRoot.setPadding(0, 0, 0, 0);
        inputRoot.animate().cancel();
        inputRoot.setLayoutParams(floating ? new FrameLayout.LayoutParams(fw(), ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL) : new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        final float s = floating ? fs() : 1f;
        inputRoot.setScaleX(s);
        inputRoot.setScaleY(s);
        inputRoot.setAlpha(1f);
        if (floating) moveFloat(state.getFloat("flx", 0f), state.getFloat("fly", 0f));
        else { inputRoot.setTranslationX(0f); inputRoot.setTranslationY(0f); }
        if (blur != null) blur.setWanted(!floating && !designKarui() && cfg.getBoolean("blur", !material), cfg.getInt("blurDp", 20));
        ohApplied = -1;
        applyOneHand(false);
        if (bgView != null) bgView.invalidateOutline();
        if (animate) {
            inputRoot.setAlpha(0f);
            inputRoot.post(() -> {
                fixPivot();
                inputRoot.setScaleX(s * 0.9f);
                inputRoot.setScaleY(s * 0.9f);
                inputRoot.animate().alpha(1f).scaleX(s).scaleY(s).setDuration(320).setInterpolator(new OvershootInterpolator(0.8f)).start();
            });
        }
        inputRoot.requestLayout();
        if (floating) inputRoot.post(() -> { if (floating && spacer != null && spacer.getLayoutParams().height != floatRoom()) applyFloating(false); });
    }

    private void setFloating(boolean on) { setFloating(on, true); }

    private void setFloating(final boolean on, final boolean byUser) {
        if (on && numFirst(() -> { setFloating(on, byUser); })) return;
        floating = on;
        SharedPreferences.Editor ed = state.edit().putBoolean("floating", on);
        if (byUser) ed.putLong("mode_t", System.currentTimeMillis());
        ed.apply();
        applyFloating(true);
    }

    private void copySel() {
        InputConnection ic = getCurrentInputConnection();
        CharSequence s = ic == null || pwdField ? null : ic.getSelectedText(0);
        if (s != null && s.length() > 0 && cm != null) cm.setPrimaryClip(ClipData.newPlainText(null, s));
    }

    private void selectWord() {
        InputConnection ic = getCurrentInputConnection();
        CharSequence b = ic == null ? null : tb(ic, 64);
        if (b == null) return;
        int e = b.length();
        while (e > 0 && !Learner.wordChar(b.charAt(e - 1))) e--;
        int s = e;
        while (s > 0 && Learner.wordChar(b.charAt(s - 1))) s--;
        if (s == e) return;
        ic.setSelection(curSs - (b.length() - s), curSs != curSe ? curSe : curSs - (b.length() - e));
    }
    private SharedPreferences cfg, state;
    private String curPkg;
    private boolean appStripOn, appsTyped;
    private int appShowRetries;
    private String[] appPkg = new String[0], appLbl = new String[0];
    private float[] appFrac = new float[0];
    private android.graphics.Bitmap[] appIco = new android.graphics.Bitmap[0];
    private final HashMap<String, android.graphics.Bitmap> appIcoCache = new HashMap<>();
    private final Runnable appShow = new Runnable() { @Override public void run() { showApps(); } };
    private final HashMap<String, String[]> appsMap = new HashMap<>();

    private final Runnable trimR = () -> { trimMemory(); };
    private SwipeDecoder swipe;
    private Blur blur;
    private ClipboardManager cm;
    private final Theme theme = new Theme();
    private final Handler h = new Handler(Looper.getMainLooper());
    private static volatile MysticLightIme live;
    private final Runnable liveR = new Runnable() { @Override public void run() {
        if (!isInputViewShown() || ei == null) return;
        String keep = wordBuf.toString();
        Touch tk = tt.copy();
        try { startInputViewImpl(ei); } catch (RuntimeException e) { Diag.save(MysticLightIme.this, e); }
        if (!keep.isEmpty() && wordBuf.length() == 0) { wordBuf.append(keep); tt.assign(tk); }
    } };

    static void pokeLive() {
        MysticLightIme s = live;
        if (s == null) return;
        s.h.removeCallbacks(s.liveR);
        s.h.postDelayed(s.liveR, 120);
    }
    private final Runnable refreshR = () -> { refresh(); };
    private final Runnable clipHide = new Runnable() { @Override public void run() {
        clipText = null;
        clipFgShort = false;
        if (smsShown) { smsShown = false; clearSmsStore(); applyStrip(); }
        schedule();
    } };
    private final ClipboardManager.OnPrimaryClipChangedListener clipListener = new ClipboardManager.OnPrimaryClipChangedListener() {
        @Override public void onPrimaryClipChanged() { readClip(); }
    };

    private EditorInfo ei;
    private boolean emojiShown, bottomBar, darkNow, blurNow, showDigits, showWords = true, addrField;
    private int emojiH;
    private boolean emojiSearch;
    private final StringBuilder wordBuf = new StringBuilder();
    private final Touch tt = new Touch();
    private View navFill;
    private LinearLayout inputRoot;
    private final char[] tmpCh = new char[4];
    private final float[] tmpD2 = new float[4];

    private void clearWord() { wordBuf.setLength(0); tt.clear(); }
    private boolean suggestOn, acOn, autoSpace, autoPair, clipOk, fieldOk = true;
    private final StringBuilder pairClose = new StringBuilder();
    private Layouts.L lay = Layouts.EN;
    private String layVar = "auto";
    private boolean telexPref = true;
    private final Runnable scheduleR = () -> { schedule(); };
    private int shift = OFF;
    private boolean shiftManual;
    private long lastShiftTap, lastSpace;

    private String prefix = "", lastCorrFor, lastCorr, lastAuto;
    private boolean lastAutoOk;
    private boolean tapSel;
    private int tailLen;
    private final String[] shown = new String[3], commit = new String[3], match = new String[3];
    private boolean swipeAlt, swipeAwait;
    private String swipeWord, swipeDeny;
    private int swipeEnd = -1, swipeLen, swipeInsLen;
    private String clipText, recentClip;
    private long recentClipUntil;
    private boolean clipFgShort;

    private char afterPunct;
    private boolean trailAutoSpace, glueDash;
    private boolean acArmed;
    private String acOrig, acNew, acTrig;
    private KeySounds sounds;
    private int soundStyle;
    private boolean soundOn;
    private float soundVol = 0.5f;
    private final Learner learner = new Learner();
    private final String[] nxt = new String[3];
    private boolean ownPruned, calcOn;
    private long ohAnimEnd, lastHeal;
    private SysSpell spell;
    private Runnable corrJob;
    private HandlerThread corrThread; private Handler corrH;
    private boolean noLearn, capsNeed = true, smsShown, pwdField, noPers;
    private int npadNow;
    private boolean fieldNoLearn, incoOn, smartDash;
    private Boolean micAvail;
    private SharedPreferences cfgBase;
    private android.net.Uri imgUri, shotDone;
    private android.graphics.Bitmap imgThumb;
    private String imgLabel;
    private final Runnable imgHide = () -> { clearImage(); schedule(); };
    private boolean autoCaps = true, autoPeriod = true;
    private static final long SMS_TTL = 300_000L;
    private long lexVer;
    private boolean lexScanned, soundsLoading, soundSuspended;

    private boolean bootLocked;
    private android.content.BroadcastReceiver unlockR, screenOffR;

    private boolean userUnlocked() {
        android.os.UserManager um = (android.os.UserManager) getSystemService(USER_SERVICE);
        return um == null || um.isUserUnlocked();
    }

    private Context storageCtx() { return bootLocked ? createDeviceProtectedStorageContext() : this; }

    private SharedPreferences settingsPrefs() { return new SafePrefs(storageCtx().getSharedPreferences("lb", MODE_PRIVATE)); }

    private void initStorage() {
        L10n.set(getSharedPreferences("lb", MODE_PRIVATE).getString("app_lang", "auto"));
        bootLocked = !userUnlocked();
        state = storageCtx().getSharedPreferences("lbs", MODE_PRIVATE);
        if (!bootLocked) {
            if (state.contains("sms_code")) state.edit().remove("sms_code").remove("sms_time").apply();
            Ui.migrateGlobal(getSharedPreferences("lb", MODE_PRIVATE));
        }
        cfgBase = cfg = settingsPrefs();
        String layId = state.getString("lay", null);
        Layouts.L sl = Layouts.byLang(layId);
        if (sl == null) sl = (layId != null && layId.toLowerCase(Locale.ROOT).startsWith("ru")) || state.contains("ru") ? Layouts.EN : Layouts.system();
        lay = sl;
        oneHand = state.getInt("onehand", 0);
        split = state.getBoolean("split", false);
        floating = state.getBoolean("floating", false);
        if (bootLocked) learnLocked = true; else loadLearned();
    }

    private void onUnlocked() {
        if (unlockR != null) {
            try { unregisterReceiver(unlockR); } catch (RuntimeException ignored) { }
            unlockR = null;
        }
        learnLocked = false;
        clipsLoaded = false;
        if (sounds != null) { sounds.release(); sounds = null; }
        initStorage();
        Lexicon.invalidate();
        if (kv != null) kv.setLayout(lay);
        if (lay.own()) Lexicon.preload(this, lay.id, scheduleR);
        pokeLive();
    }

    @Override public void onCreate() {
        live = this;
        super.onCreate();
        dropGifCache(getApplicationContext());
        swipe = new SwipeDecoder();
        swipe.setLearner(learner);
        initStorage();
        if (bootLocked) {
            unlockR = new android.content.BroadcastReceiver() {
                @Override public void onReceive(Context c, Intent i) { onUnlocked(); }
            };
            registerReceiver(unlockR, new android.content.IntentFilter(Intent.ACTION_USER_UNLOCKED));
        }
        SmsReceiver.sink = new SmsReceiver.Sink() { @Override public void onCode(String code) { smsShow(code, SMS_TTL); applyStrip(); schedule(); } };
        Window w = getWindow().getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            w.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
        }
        cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
        if (cm != null) cm.addPrimaryClipChangedListener(clipListener);

        screenOffR = new android.content.BroadcastReceiver() {
            @Override public void onReceive(Context c, Intent i) {
                soundSuspended = true;
                if (sounds != null) { sounds.autoPause(); sounds.release(); sounds = null; }
            }
        };
        try { registerReceiver(screenOffR, new android.content.IntentFilter(Intent.ACTION_SCREEN_OFF)); } catch (RuntimeException ignored) { }
    }

    @Override public boolean onEvaluateFullscreenMode() { return false; }

    @Override public View onCreateInputView() {
        L10n.set(cfg != null ? cfg.getString("app_lang", "auto") : getSharedPreferences("lb", MODE_PRIVATE).getString("app_lang", "auto"));
        Ui.karui = designKarui();
        material = designMaterial();
        newBoard();
        if (Build.VERSION.SDK_INT >= 31) {
            try {
                if (blur != null) blur.detach();
                blur = new Blur(this, new Blur.Callback() {
                    @Override public void onBlur(boolean on) { blurNow = on; applyTheme(); }
                });
                blur.attach();
            } catch (RuntimeException e) { Diag.save(this, e); blur = null; }
        }
        root = new FrameLayout(this);
        root.addView(kvView, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        applyHead();
        emoji = null; emojiShown = false; emojiSearch = false; clipPanel = null; clipShown = false; side = null; num = null; numOpen = false; ohApplied = -1; ohMode = 0; autofill = null; bgView = null; bgLoaded = 0L;
        kv.setSplit(split);
        kv.setFloating(floating);
        applyOneHand(false);
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        spacer = new View(this);
        wrap.addView(spacer, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0));
        grip = new View(this) {
            private final android.graphics.Paint gp = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
            @Override protected void onDraw(android.graphics.Canvas c) {
                float d = dn(), cx = getWidth() / 2f, cy = getHeight() / 2f, rx = getWidth() - 22 * d;
                Theme t = activeTheme();
                gp.setColor(t.panelTop);
                c.drawRoundRect(cx - 30 * d, cy - 8 * d, cx + 30 * d, cy + 8 * d, 8 * d, 8 * d, gp);
                c.drawCircle(rx, cy, 10 * d, gp);
                gp.setColor(t.muted);
                c.drawRoundRect(cx - 13 * d, cy - 1.5f * d, cx + 13 * d, cy + 1.5f * d, 1.5f * d, 1.5f * d, gp);
                gp.setStrokeWidth(1.6f * d);
                c.drawLine(rx - 4 * d, cy + 4 * d, rx + 4 * d, cy - 4 * d, gp);
                c.drawLine(rx, cy + 4 * d, rx + 4 * d, cy, gp);
            }
        };
        grip.setVisibility(View.GONE);
        grip.setOnTouchListener(new View.OnTouchListener() {
            private float dx, dy, s0, x0, y0;
            private boolean size, reset, moved;
            private final int slop = android.view.ViewConfiguration.get(MysticLightIme.this).getScaledTouchSlop();
            private final Runnable resetR = () -> {
                reset = true;
                grip.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS);
                setFloating(false);
            };
            @Override public boolean onTouch(View v, android.view.MotionEvent e) {
                switch (e.getActionMasked()) {
                    case android.view.MotionEvent.ACTION_DOWN:
                        size = e.getX() > v.getWidth() - 44 * dn();
                        reset = false; moved = false;
                        x0 = e.getRawX(); y0 = e.getRawY();
                        h.postDelayed(resetR, 600);
                        s0 = inputRoot.getScaleX();
                        dx = e.getRawX() - (size ? 0f : inputRoot.getTranslationX());
                        dy = e.getRawY() - inputRoot.getTranslationY();
                        return true;
                    case android.view.MotionEvent.ACTION_MOVE:
                        if (reset) return true;
                        if (!moved) {
                            if (Math.abs(e.getRawX() - x0) <= slop && Math.abs(e.getRawY() - y0) <= slop) return true;
                            moved = true;
                            h.removeCallbacks(resetR);
                        }
                        if (size) {
                            float s = Math.max(0.55f, Math.min(1f, s0 + 2f * (e.getRawX() - dx) / fw()));
                            inputRoot.setScaleX(s);
                            inputRoot.setScaleY(s);
                        }
                        moveFloat(size ? inputRoot.getTranslationX() : e.getRawX() - dx, size ? inputRoot.getTranslationY() : e.getRawY() - dy);
                        return true;
                    case android.view.MotionEvent.ACTION_UP: case android.view.MotionEvent.ACTION_CANCEL:
                        h.removeCallbacks(resetR);
                        if (reset) { inputRoot.requestLayout(); return true; }
                        state.edit().putFloat("flx", inputRoot.getTranslationX()).putFloat("fly", inputRoot.getTranslationY()).apply();
                        if (size) cfg.edit().putInt("float_s", Math.round(inputRoot.getScaleX() * 100)).apply();
                        inputRoot.requestLayout();
                        return true;
                    default: return false;
                }
            }
        });
        wrap.addView(grip, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (int) (18 * dn())));
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.addView(root, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        navFill = new View(this);
        col.addView(navFill, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0));
        holder = new FrameLayout(this);
        ((FrameLayout) holder).addView(col, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        wrap.addView(holder, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        inputRoot = wrap;
        wrap.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> { if (floating) fixPivot(); });
        applyBg();
        applyFloating(false);
        if (Build.VERSION.SDK_INT >= 35) {
            wrap.setOnApplyWindowInsetsListener((v, in) -> { fitBottom(in); return in; });
            wrap.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> { fitBottom(null); });
        }
        return wrap;
    }

    private void applySystemBar() {
        if (Build.VERSION.SDK_INT < 36 || cfg == null) return;
        try {
            android.view.Window w = getWindow() == null ? null : getWindow().getWindow();
            android.view.WindowInsetsController c = w == null ? null : w.getInsetsController();
            if (c == null) return;
            if (cfg.getBoolean("hidesysbar", false)) c.hide(android.view.WindowInsets.Type.captionBar());
            else c.show(android.view.WindowInsets.Type.captionBar());
        } catch (Throwable ignored) { }
    }

    private void fitBottom(android.view.WindowInsets unused) {
        final LinearLayout r = inputRoot;
        final View fill = navFill;
        if (r == null || fill == null || floating || Build.VERSION.SDK_INT < 35 || r.getHeight() <= 0 || resizeHeadroomPx > 0) return;
        android.view.WindowInsets wi = r.getRootWindowInsets();
        if (wi == null) return;
        android.graphics.Insets nav = wi.getInsets(android.view.WindowInsets.Type.navigationBars());
        android.graphics.Insets tap = wi.getInsets(android.view.WindowInsets.Type.tappableElement());
        int nb = Math.max(nav.bottom, tap.bottom), nl = Math.max(nav.left, tap.left), nr = Math.max(nav.right, tap.right);
        if (cfg.getInt("gesturegap", 8) == 0) nb = 0;
        if (tap.bottom == 0 && nav.bottom > 0) {
            int gap = Math.round(Math.max(0, Math.min(32, cfg.getInt("gesturegap", 8))) * getResources().getDisplayMetrics().density);
            nb = Math.min(nb, gap);
        }
        int pb = nb, pl = nl, pr = nr;
        if (nb > 0 || nl > 0 || nr > 0) {
            try {
                int[] loc = new int[2];
                r.getLocationOnScreen(loc);
                android.graphics.Rect screen = ((WindowManager) getSystemService(WINDOW_SERVICE)).getMaximumWindowMetrics().getBounds();
                pb = Math.max(0, Math.min(nb, loc[1] + r.getHeight() - (screen.height() - nb)));
                pl = Math.max(0, Math.min(nl, nl - loc[0]));
                pr = Math.max(0, Math.min(nr, loc[0] + r.getWidth() - (screen.width() - nr)));
            } catch (RuntimeException ignored) { }
        }
        final ViewGroup.LayoutParams lp = fill.getLayoutParams();
        if (lp.height == pb && r.getPaddingLeft() == pl && r.getPaddingRight() == pr) return;
        final int b = pb, l = pl, rr = pr;
        r.post(() -> {
                r.setPadding(l, 0, rr, 0);
                lp.height = b;
                fill.setLayoutParams(lp);
            });
    }

    private int colorOf(int idx) { return cfg.getInt(COLOR_SUFFIX[idx], 0); }

    private static final String[] COLOR_SUFFIX = {"panelHue", "panelInt", "keyHue", "keyInt"};

    private String schemeNow() { return cfg.getString("g_material", "auto"); }

    private boolean micAvailable() {
        if (micAvail == null) micAvail = SpeechRecognizer.isRecognitionAvailable(this);
        return micAvail;
    }

    private boolean slow() { return SystemClock.uptimeMillis() < slowUntil; }

    private CharSequence tb(InputConnection ic, int n) {
        if (slow()) return null;
        long t0 = SystemClock.uptimeMillis();
        CharSequence r;
        try { r = ic.getTextBeforeCursor(n, 0); }
        catch (RuntimeException e) { slowUntil = t0 + 3000L; return null; }
        long t1 = SystemClock.uptimeMillis();
        if (t1 - t0 > 120L) slowUntil = t1 + 3000L;
        return r;
    }

    private CharSequence after(InputConnection ic, int n) {
        if (slow()) return null;
        long t0 = SystemClock.uptimeMillis();
        CharSequence r;
        try { r = ic.getTextAfterCursor(n, 0); }
        catch (RuntimeException e) { slowUntil = t0 + 3000L; return null; }
        long t1 = SystemClock.uptimeMillis();
        if (t1 - t0 > 120L) slowUntil = t1 + 3000L;
        return r;
    }

    private CharSequence selected(InputConnection ic) {
        if (slow()) return null;
        long t0 = SystemClock.uptimeMillis();
        CharSequence r;
        try { r = ic.getSelectedText(0); }
        catch (RuntimeException e) { slowUntil = t0 + 3000L; return null; }
        long t1 = SystemClock.uptimeMillis();
        if (t1 - t0 > 120L) slowUntil = t1 + 3000L;
        return r;
    }

    private void updNoLearn() { noLearn = fieldNoLearn || incoOn; }

    @Override public void onIncognito() {
        if (!cfg.getBoolean("incognito", true)) return;
        incoOn = !incoOn;
        updNoLearn();
        if (kv != null) kv.setIncognito(true, incoOn);
        android.widget.Toast.makeText(this, L10n.t(incoOn ? "Инкогнито включён" : "Инкогнито выключен"), android.widget.Toast.LENGTH_SHORT).show();
        schedule();
    }

    private String designNow() {
        try { return Ui.designId(cfg.getString("design", "karui")); } catch (ClassCastException e) { return "karui"; }
    }

    private boolean designKarui() { return "karui".equals(designNow()); }

    private boolean designMaterial() { return !"cupertino".equals(designNow()); }

    private Theme activeTheme() { return material ? gtheme : theme; }

    private String P() { return ""; }

    private PopupWindow popWin;
    private PopOverlay popView;

    private void hideOverlay() {
        if (popWin != null && popWin.isShowing()) { try { popWin.dismiss(); } catch (RuntimeException ignored) { } }
        if (kv != null) kv.setOverlay(null);
    }

    private void applyHead() {
        int need = kv == null || kvView == null || kvView.getWidth() == 0 || kvView.getWindowToken() == null || !isInputViewShown() ? 0 : kv.headNeeded();
        if (need <= 0) { hideOverlay(); return; }
        int h = need + Math.round(4 * dn()), w = kvView.getWidth();
        int[] loc = new int[2];
        kvView.getLocationOnScreen(loc);
        try {
            if (popWin == null) {
                popView = new PopOverlay(this);
                popWin = new PopupWindow(popView, w, h);
                popWin.setClippingEnabled(false);
                popWin.setTouchable(false);
                popWin.setFocusable(false);
                popWin.setBackgroundDrawable(null);
                popWin.setInputMethodMode(PopupWindow.INPUT_METHOD_NOT_NEEDED);
            }
            popView.set(kv, h);
            kv.setOverlay(popView);
            if (popWin.isShowing()) popWin.update(loc[0], loc[1] - h, w, h);
            else popWin.showAtLocation(kvView, Gravity.NO_GRAVITY, loc[0], loc[1] - h);
        } catch (RuntimeException e) { Diag.save(this, e); popWin = null; }
    }

    private void newBoard() {
        Ui.karui = designKarui();
        kv = material ? new MaterialView(this, gtheme) : new KeyboardView(this, theme);
        kv.setRound(Ui.karui ? 0 : cfg.getInt(P() + "round", Ui.defRound(this, !material)));
        Ui.panelR = Ui.karui ? 0f : Math.max(0, Math.min(32, cfg.getInt("panelround", 18)));
        kv.setFontFamily(Ui.karui ? "monospace" : cfg.getString(P() + "kfont", "sans-serif"));
        savedTx = state.getFloat("tbx", 0f); savedTy = state.getFloat("tby", 0f);
        kv.setTouchBias(savedTx, savedTy);
        kvView = kv.view();
        kvView.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> { applyHead(); });
        kv.setListener(this);
        kv.setSwipe(swipe);
        kv.setLayout(lay);
        kv.setBottomBar(bottomBar);
    }

    private void swapBoard(boolean toMaterial) {
        if (root == null) return;
        hideNum(false);
        if (num != null) { root.removeView(num); num = null; }
        if (side != null) { root.removeView(side); side = null; }
        if (emoji != null) { root.removeView(emoji); emoji = null; }
        if (clipPanel != null) { root.removeView(clipPanel); clipPanel = null; }
        emojiShown = false; clipShown = false;
        root.removeView(kvView);
        material = toMaterial;
        newBoard();
        root.addView(kvView, 0, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        kv.setSplit(split);
        ohApplied = -1; applyOneHand(false);
        theme.set(!darkNow, false, -1);
        applyBg();
    }

    @Override public void onWindowShown() {
        super.onWindowShown();
        applySystemBar();
        soundSuspended = false;
        h.removeCallbacks(trimR);
        lastChip = null;
        hideUndo();
        if (kv != null) { kv.playEntrance(); kv.setToolsOpen(cfg.getBoolean(P() + "toolsauto", true)); }
        schedule();
    }

    @Override public void onWindowHidden() {
        hideOverlay();
        saveTouch();
        super.onWindowHidden();
        cancelVoice();
        hideNum(false);
        saveLearned();
        flushClips();
        soundSuspended = true;
        if (sounds != null) { sounds.autoPause(); sounds.release(); sounds = null; }
        h.removeCallbacks(trimR);
        h.postDelayed(trimR, 8000);
    }

    @Override public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        if (level >= TRIM_MEMORY_BACKGROUND && !isInputViewShown()) trimMemory();
    }

    private void trimMemory() {
        if (isInputViewShown()) return;
        if (spell != null) { spell.close(); spell = null; }
        if (emoji != null && root != null) { root.removeView(emoji); emoji = null; emojiShown = false; }
        if (clipPanel != null && root != null) { root.removeView(clipPanel); clipPanel = null; clipShown = false; }
        if (sounds != null) { sounds.release(); sounds = null; }
        if (bgView != null) { bgView.setImageDrawable(null); bgLoaded = 0L; }
        Lexicon.invalidate();
        lastCorrFor = null; lastCorr = null;
        clearImage();
        stopCorr();
    }

    private void applyTheme() {
        if (kv == null) return;
        boolean changed;
        boolean karui = designKarui();
        int pp = cfg.getInt("panelPct", Ui.defPanelPct(material)), kp = cfg.getInt("keyPct", 100);
        if (karui) changed = gtheme.setKarui(darkNow, cfg.getString("karui_palette", "gruvbox"), 100, kp);
        else if ("material".equals(designNow())) changed = gtheme.setMaterial(this, darkNow, schemeNow(), colorOf(0), colorOf(1), colorOf(2), colorOf(3), pp, kp);
        else changed = theme.set(darkNow, blurNow, pp, colorOf(0), colorOf(1), colorOf(2), colorOf(3), kp);
        boolean neon = false;
        for (int i = 0; i < Theme.NEON_KINDS; i++) {
            neon |= Theme.setNeon(i, cfg.getInt("neon_" + Ui.NEON_IDS[i], 0));
            neon |= Theme.setBorder(i, cfg.getInt("bd_" + Ui.NEON_IDS[i], 0));
        }
        neon |= Theme.setBorder(Theme.BORDER_OTHER, cfg.getInt("bd_other", 0));
        neon |= Theme.setBorder(Theme.BORDER_ALL, cfg.getInt("bd_all", 0));
        neon |= Theme.setSym(Theme.SYM_ALL, cfg.getInt("sym_all", 0));
        neon |= Theme.setSym(Theme.SYM_HINT, cfg.getInt("sym_hint", 0));
        neon |= Theme.setSym(Theme.SYM_PAGE, cfg.getInt("sym_page", 0));
        neon |= Theme.setFx(cfg.getInt("neon_glow", 60), cfg.getInt("neon_bw", 2) * 2, cfg.getBoolean("neon_sign", false));
        if (changed || neon) {
            kv.themeChanged();
            if (emoji != null) emoji.themeChanged();
            if (clipPanel != null) clipPanel.themeChanged();
            if (side != null) { side.setTheme(activeTheme()); side.themeChanged(); }
            if (num != null) { num.setTheme(activeTheme()); num.themeChanged(); }
            applyNavBar(darkNow);
        }
    }

    @Override public void onStartInputView(EditorInfo info, boolean restarting) {
        super.onStartInputView(info, restarting);
        soundSuspended = false;
        applySystemBar();
        try {
            if (restarting && sameField(info)) { ei = info; resetFlags(); schedule(); if (soundOn && sounds == null) warmSounds(); }
            else startInputViewImpl(info);
        } catch (RuntimeException e) { Diag.save(this, e); }
    }

    @Override public void onConfigurationChanged(Configuration c) {
        initKv = null;
        hideNum(false);
        super.onConfigurationChanged(c);
    }

    private Object initKv;
    private SmsReceiver smsR;

    private boolean sameField(EditorInfo i) {
        return ei != null && kv != null && kv == initKv && i.fieldId == ei.fieldId && i.inputType == ei.inputType
                && i.imeOptions == ei.imeOptions && i.actionId == ei.actionId
                && android.text.TextUtils.equals(i.packageName, ei.packageName) && android.text.TextUtils.equals(i.actionLabel, ei.actionLabel);
    }

    private void syncSms() {
        boolean want = cfg.getBoolean("sms", false);
        if (want == (smsR != null)) return;
        if (!want) {
            try { unregisterReceiver(smsR); } catch (RuntimeException ignored) { }
            smsR = null;
            return;
        }
        smsR = new SmsReceiver();
        android.content.IntentFilter f = new android.content.IntentFilter("android.provider.Telephony.SMS_RECEIVED");
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(smsR, f, Manifest.permission.BROADCAST_SMS, null, RECEIVER_EXPORTED);
        else registerReceiver(smsR, f, Manifest.permission.BROADCAST_SMS, null);
    }

    private void startInputViewImpl(EditorInfo info) {
        String prevPkg = curPkg;
        String pkg = info.packageName;
        curPkg = pkg;
        cfg = pkg != null && cfgBase.contains("a:" + pkg + ":_") ? new Scoped(cfgBase, "a:" + pkg + ":", false) : cfgBase;
        ei = info;
        Ui.karui = designKarui();
        L10n.set(cfg.getString("app_lang", "auto"));
        boolean wantG = designMaterial();
        if (kv != null && wantG != material) swapBoard(wantG);
        if (cfg.getBoolean("sms", false) && checkSelfPermission(Manifest.permission.RECEIVE_SMS) != PackageManager.PERMISSION_GRANTED) cfg.edit().putBoolean("sms", false).apply();
        if (cfg.getBoolean("shots", false) && checkSelfPermission(Pics.imagesPermission()) != PackageManager.PERMISSION_GRANTED) cfg.edit().putBoolean("shots", false).apply();
        collectLearn(learnFirst ? 1000L : 0L);
        collectClips(0);
        long rs = cfg.getLong("reset_words", 0L);
        if (rs > state.getLong("reset_done", 0L)) {
            learnLd.reset();
            learner.clear();
            Vault.barrier(learnFile(), Vault.nextSeq());
            learnFile().delete();
            state.edit().remove("learned").remove("pairs").remove("user_words").remove("own").putLong("reset_done", rs).apply();
        }
        long fs = cfg.getLong("forget_stamp", 0L);
        if (fs > state.getLong("forget_done", 0L)) {
            for (String fw : cfg.getString("forget", "").split(" ")) if (!fw.isEmpty()) learner.forget(fw);
            state.edit().putLong("forget_done", fs).apply();
            cfg.edit().remove("forget").apply();
        }
        if (learnLocked && learnLd.t == null && SystemClock.uptimeMillis() >= learnRetryAt) learnLd.start("lb-learn");
        applyImport();
        long lv = cfg.getLong("lex_ver", 0L);
        if (!lexScanned || lv != lexVer) { lexScanned = true; lexVer = lv; Lexicon.refreshIfChanged(this); }
        Layouts.L fresh = Layouts.byLang(lay.id);
        if (fresh != null && fresh != lay) lay = fresh;
        if (kv == null) return;
        try {
            InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
            if (imm != null) adoptSubtype(imm.getCurrentInputMethodSubtype());
        } catch (RuntimeException ignored) { }
        boolean sysDark = (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        String tp = cfg.getString(P() + "theme", "auto");
        darkNow = tp.equals("dark") || (tp.equals("auto") && sysDark);
        if (blur != null) blur.setWanted(!floating && !designKarui() && cfg.getBoolean("blur", !material), cfg.getInt("blurDp", 20));
        applyTheme();
        applyNavBar(darkNow);

        boolean wantBar = cfg.getBoolean(P() + "bottombar", false);
        if (wantBar != bottomBar) {
            bottomBar = wantBar;
            kv.setBottomBar(bottomBar);
            if (emoji != null) { root.removeView(emoji); emoji = null; emojiShown = false; kvView.setVisibility(View.VISIBLE); kvView.setAlpha(1f); }
        }
        boolean langKeyOn = cfg.getBoolean(P() + "langkey", false);
        kv.setLangKey(langKeyOn);
        commaKeyOn = cfg.getBoolean(P() + "commakey", false);
        kv.setCommaKey(commaKeyOn);
        boolean punctLeftOn = "left".equals(cfg.getString(P() + "dotpos", "right"));
        kv.setPunctLeft(punctLeftOn);
        kv.setPunctBeforeComma("beforecomma".equals(cfg.getString(P() + "dotpos", "right")));
        KeyPlan.punctLeft = punctLeftOn;
        KeyPlan.punctBeforeComma = "beforecomma".equals(cfg.getString(P() + "dotpos", "right"));
        kv.setGlobeMode(!commaKeyOn && !langKeyOn && cfg.getBoolean(P() + "globe", false));
        if (emojiShown) hideEmoji(false);
        if (clipShown) hideClips(false);
        settleBoard();
        syncModes();
        kv.setHaptic(cfg.getBoolean("haptic", true));
        Haptic.pct = Math.max(10, Math.min(100, cfg.getInt("hapticpct", 60)));
        Haptic.sliders = cfg.getBoolean("slidervib", true);
        kv.setLongPressMs(cfg.getInt("lpms", 350));
        soundSuspended = false;
        soundOn = cfg.getBoolean("sound", false);
        int style = cfg.getInt("sound_style", 0);
        if (style != soundStyle) {
            soundStyle = style;
            if (sounds != null) { sounds.autoPause(); sounds.release(); sounds = null; }
        }
        soundVol = cfg.getInt("soundvol2", 30) / 100f * KeySounds.MAX_GAIN;
        if (!soundOn) {
            if (sounds != null) { sounds.autoPause(); sounds.release(); sounds = null; }
            soundsLoading = false;
        } else warmSounds();
        boolean langSwipe = cfg.getBoolean("langswipe", false);
        kv.setSpaceLang(langSwipe, !"h".equals(cfg.getString("langswipedir", "v")), Math.max(20, Math.min(100, cfg.getInt("langswipedist", 50))));
        kv.setSpaceCursor(cfg.getBoolean("spacecursor", true));
        kv.setClearAll(cfg.getBoolean("clearall", true), cfg.getInt("clearhold", 600));
        kv.setHeightScale(cfg.getInt(P() + "height", 100) / 100f * Ui.heightMul(this));
        kv.setTextScale(Ui.textMul(this));
        kv.setBottomPad(cfg.getInt(P() + "botpad", 0));
        kv.setFontScale(cfg.getInt(P() + "font", 100) / 100f);
        kv.setBold(cfg.getBoolean(P() + "bold", false));
        kv.setFontFamily(designKarui() ? "monospace" : cfg.getString(P() + "kfont", "sans-serif"));

        int cls = info.inputType & InputType.TYPE_MASK_CLASS, var = info.inputType & InputType.TYPE_MASK_VARIATION;
        boolean numeric = cls == InputType.TYPE_CLASS_NUMBER || cls == InputType.TYPE_CLASS_PHONE || cls == InputType.TYPE_CLASS_DATETIME;
        boolean isText = cls == InputType.TYPE_CLASS_TEXT;
        boolean password = (isText && (var == InputType.TYPE_TEXT_VARIATION_PASSWORD || var == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
                || var == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD))
                || (cls == InputType.TYPE_CLASS_NUMBER && var == InputType.TYPE_NUMBER_VARIATION_PASSWORD);

        addrField = isText && (var == InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS
                || var == InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS || var == InputType.TYPE_TEXT_VARIATION_URI);

        fieldOk = !password && !numeric;
        pwdField = password;
        noPers = (info.imeOptions & EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING) != 0;
        if (password && listening) stopListening();
        kv.setMic(cfg.getBoolean(P() + "mic", true) && micAvailable() && !password);
        fieldNoLearn = (info.imeOptions & EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING) != 0 || addrField
                || password || numeric
                || (isText && (info.inputType & InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS) != 0 && (info.imeOptions & EditorInfo.IME_MASK_ACTION) != EditorInfo.IME_ACTION_SEARCH)
                || (isText && var == InputType.TYPE_TEXT_VARIATION_PERSON_NAME);
        boolean incoAllowed = cfg.getBoolean("incognito", true);
        if (!incoAllowed) incoOn = false;
        updNoLearn();
        kv.setIncognito(incoAllowed, incoOn);
        smartDash = cfg.getBoolean("smartdash", false);
        capsNeed = true;
        applyFlags();
        clipOk = !password && cfg.getBoolean("clip", true);
        kv.setClipPin(cfg.getBoolean("clippin", false) && clipOk);
        showDigits = cfg.getBoolean(P() + "digits", false);
        showWords = cfg.getBoolean(P() + "words", true);
        clearWord();
        syncSms();
        checkSms();
        findShot();
        if (!bootLocked) AutoBackup.maybeRun(this, cfgBase, state);

        layVar = cfg.getString("layvar", "auto");
        telexPref = cfg.getBoolean("telex", true);
        numPref = cfg.getBoolean(P() + "numlong", true);
        kv.setNumLong(numPref);
        lay = Layouts.variant(lay, layVar);
        kv.setLayout(lay);
        int npad = 0;
        if (cls == InputType.TYPE_CLASS_PHONE) npad = 2;
        else if (cls == InputType.TYPE_CLASS_DATETIME) npad = 3;
        else if (cls == InputType.TYPE_CLASS_NUMBER) npad = (info.inputType & (InputType.TYPE_NUMBER_FLAG_DECIMAL | InputType.TYPE_NUMBER_FLAG_SIGNED)) == 0 ? 1 : 4;
        kv.setNumpad(npad);
        kv.setTablet(getResources().getConfiguration().smallestScreenWidthDp >= 600);
        boolean karuiUi = designKarui();
        kv.setRound(karuiUi ? 0 : cfg.getInt(P() + "round", Ui.defRound(this, !material)));
        Ui.panelR = karuiUi ? 0f : Math.max(0, Math.min(32, cfg.getInt("panelround", 18)));
        if (kvView != null) kvView.invalidate();
        if (blur != null) blur.refresh();
        numRowOn = showDigits && !numeric;
        kv.setNumRow(numRowOn);
        npadNow = npad;
        applyStrip();
        setupApps(curPkg);
        kv.setKeyBg(cfg.getBoolean(P() + "keybg", true));
        kv.setPad(cfg.getInt(P() + "padw", 100), cfg.getInt(P() + "padh", 100));
        kv.setSwapIcons(cfg.getBoolean(P() + "swapicons", false));
        kv.setDelSlide(cfg.getBoolean("delslide", true));
        boolean popOn = cfg.getBoolean(P() + "popup", true) && !password;
        kv.setPopup(popOn);
        applyHead();
        kv.setHints(cfg.getBoolean(P() + "hintnum", false), cfg.getBoolean(P() + "hintsym", false));
        kv.setHintDia(cfg.getBoolean(P() + "hintdia", true));
        Layouts.curOverride = cfg.getString("currency", "");
        kv.setLine(cfg.getBoolean("trail", true));
        kv.setLogo(cfg.getBoolean("logo", false));
        String mp = cfg.getString("micpos", "top");
        kv.setMicPos(mp.equals("bottom") ? 1 : mp.equals("both") ? 2 : 0);
        kv.setMenuSwap(cfg.getBoolean(P() + "menuswap", false));
        kv.setClipRight(cfg.getBoolean("clipright", false));
        kv.setClipPin(cfg.getBoolean("clippin", false));
        MenuBar.setOrder(cfg.getString("menu_order", MenuOrder.DEFAULT));
        autoCaps = cfg.getBoolean("autocaps", true);
        autoPeriod = cfg.getBoolean("autoperiod", true);
        calcOn = cfg.getBoolean("calc", true) && !password;
        kv.setPage(numeric ? 1 : 0);
        if (lay.own()) Lexicon.preload(this, lay.id, scheduleR); else Lexicon.invalidate();
        applyClipOnAppSwitch(prevPkg);
        if (clipText != null && !chipOk()) { clipText = null; clipFgShort = false; }
        swipeAlt = false; afterPunct = 0; trailAutoSpace = false; glueDash = false; acArmed = false;
        kv.setEnterLabel(enterLabel());
        shift = OFF; shiftManual = false; kv.setShift(OFF);
        initKv = kv;
        loadBan();
        applyBg();
        if (floating) applyFloating(false);
        schedule();
    }

    @Override public void onFinishInputView(boolean finishingInput) {
        super.onFinishInputView(finishingInput);
        if (clipPanel != null) clipPanel.resetSearch();
        h.removeCallbacks(refreshR);
        h.removeCallbacks(appShow);
        if (kv != null) kv.setAppsShown(false);
        hideUndo();
        if (autofill != null) autofill.clear();
        if (kv != null) kv.cancelTouches();
        cancelVoice();
        hideNum(false);
        soundSuspended = true;
        if (sounds != null) { sounds.autoPause(); sounds.release(); sounds = null; }
    }

    private int curSs, curSe;
    private String delBase;
    private int delCur = -1;
    private float savedTx, savedTy;

    @Override public void onDelSel(int words) {
        if (emojiSearch) return;
        InputConnection ic = getCurrentInputConnection();
        if (ic == null) return;
        if (words <= 0) {
            if (delCur >= 0) { ic.setSelection(delCur, delCur); delCur = -1; delBase = null; }
            return;
        }
        if (delCur < 0) {
            if (curSs != curSe) return;
            CharSequence base = tb(ic, 300);
            if (base == null || base.length() == 0) return;
            delBase = base.toString();
            delCur = curSe;
        }
        int pos = delBase.length();
        for (int n = 0; n < words && pos > 0; n++) {
            while (pos > 0 && Character.isWhitespace(delBase.charAt(pos - 1))) pos--;
            while (pos > 0 && !Character.isWhitespace(delBase.charAt(pos - 1))) pos--;
        }
        ic.setSelection(delCur - (delBase.length() - pos), delCur);
    }

    @Override public void onDelCommit() {
        InputConnection ic = getCurrentInputConnection();
        if (ic != null && delCur >= 0) { ic.commitText("", 1); capsNeed = true; }
        delCur = -1; delBase = null;
        clearWord();
        schedule();
    }

    private void saveTouch() {
        if (kv == null) return;
        float x = kv.touchBiasX(), y = kv.touchBiasY();
        if (Math.abs(x - savedTx) > 0.005f || Math.abs(y - savedTy) > 0.005f) {
            state.edit().putFloat("tbx", x).putFloat("tby", y).apply();
            savedTx = x; savedTy = y;
        }
    }

    @Override public void onUpdateSelection(int oldSs, int oldSe, int newSs, int newSe, int cs, int ce) {
        super.onUpdateSelection(oldSs, oldSe, newSs, newSe, cs, ce);
        curSs = newSs; curSe = newSe;
        tapSel = newSs != newSe || Math.abs(newSs - oldSs) != 1;
        if (tapSel) capsNeed = true;
        if (undoText != null) {
            if (undoArm) { undoArm = false; undoCur = newSe; }
            else if ((newSs != undoCur || newSe != undoCur) && android.os.SystemClock.uptimeMillis() - undoGuard > 450L) hideUndo();
        }
        if (swipeAlt) {
            if (swipeAwait) { swipeEnd = newSs; swipeAwait = false; }
            else if (newSs != swipeEnd || newSe != swipeEnd) swipeAlt = false;
        }
        schedule();
    }

    @Override public void onComputeInsets(InputMethodService.Insets out) {
        super.onComputeInsets(out);
        if (kv != null && floating && root != null) {
            fitBottom(null);
            int[] loc = new int[2];
            root.getLocationInWindow(loc);
            out.contentTopInsets = out.visibleTopInsets = getWindow().getWindow().getDecorView().getHeight();
            out.touchableInsets = InputMethodService.Insets.TOUCHABLE_INSETS_REGION;
            float sc = inputRoot.getScaleX();
            out.touchableRegion.set(loc[0], (int) (loc[1] - grip.getHeight() * sc), (int) (loc[0] + root.getWidth() * sc), (int) (loc[1] + root.getHeight() * sc));
        } else if (kv != null) {
            fitBottom(null);
            out.contentTopInsets = 0;
            out.visibleTopInsets = 0;
            out.touchableInsets = InputMethodService.Insets.TOUCHABLE_INSETS_CONTENT;
        }
    }

    @Override public void onDestroy() {
        hideOverlay();
        if (unlockR != null) { try { unregisterReceiver(unlockR); } catch (RuntimeException ignored) { } unlockR = null; }
        if (smsR != null) { try { unregisterReceiver(smsR); } catch (RuntimeException ignored) { } smsR = null; }
        if (screenOffR != null) { try { unregisterReceiver(screenOffR); } catch (RuntimeException ignored) { } screenOffR = null; }
        if (live == this) live = null;
        flushClipsNow();
        SmsReceiver.sink = null;
        stopCorr();
        stopListening();
        if (sounds != null) { sounds.release(); sounds = null; }
        saveLearnedNow();
        if (spell != null) { spell.close(); spell = null; }
        if (blur != null) blur.detach();
        if (cm != null) cm.removePrimaryClipChangedListener(clipListener);
        h.removeCallbacksAndMessages(null);
        super.onDestroy();
    }

    private void applyNavBar(boolean dark) {
        Window w = getWindow().getWindow();
        if (w == null) return;
        w.setNavigationBarColor(activeTheme().panelBot);
        if (navFill != null) navFill.setBackgroundColor(Theme.fade(activeTheme().panelBot, bgView != null ? Board.BACKDROP : 1f));
        if (Build.VERSION.SDK_INT >= 28) w.setNavigationBarDividerColor(Color.TRANSPARENT);
        if (Build.VERSION.SDK_INT >= 29) w.setNavigationBarContrastEnforced(false);
        if (Build.VERSION.SDK_INT >= 30) {
            android.view.WindowInsetsController wc = w.getInsetsController();
            if (wc != null) wc.setSystemBarsAppearance(dark ? 0 : android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS, android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS);
        } else if (Build.VERSION.SDK_INT >= 26) legacyNavIcons(w.getDecorView(), dark);
    }

    @SuppressWarnings("deprecation")
    private static void legacyNavIcons(View dv, boolean dark) {
        int ui = dv.getSystemUiVisibility();
        dv.setSystemUiVisibility(dark ? (ui & ~View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR) : (ui | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR));
    }

    private void readClip() {
        if (cm == null || bootLocked) return;
        boolean chip = cfg.getBoolean("clip", true), hist = cfg.getBoolean("clip_hist", true);
        if (!chip && !hist) return;
        try {
            ClipData d = cm.getPrimaryClip();
            if (d == null || d.getItemCount() == 0) return;
            if (d.getDescription() != null && d.getDescription().getExtras() != null
                    && d.getDescription().getExtras().getBoolean("android.content.extra.IS_SENSITIVE")) return;
            final android.net.Uri iu = d.getItemAt(0).getUri();
            if (iu != null && d.getDescription().hasMimeType("image/*")) {
                if (imgAllowed()) bg().post(() -> { showImage(iu, L10n.t("Изображение")); });
                return;
            }
            CharSequence t = d.getItemAt(0).getText();
            if (t == null || t.length() > 200_000) return;
            String s = t.toString().trim();
            if (s.isEmpty()) return;
            ClipStore store = cs();
            if (hist && !incoOn && !pwdField && !noPers && !looksSecret(s) && store.add(s, nowMin())) { store.expire(nowMin(), clipTtl()); saveClips(); }
            if (!chip || s.length() > 200_000) return;
            smsShown = false;
            long nowMs = SystemClock.uptimeMillis();
            recentClip = s;
            recentClipUntil = nowMs + CLIP_TTL;
            clipFgShort = isInputViewShown();
            clipText = s;
            h.removeCallbacks(clipHide);
            h.postDelayed(clipHide, clipFgShort ? FOREGROUND_CLIP_TTL : CLIP_TTL);
            schedule();
        } catch (RuntimeException ignored) { }
    }

    private static final java.util.regex.Pattern JWT = java.util.regex.Pattern.compile("[A-Za-z0-9_-]{8,}\\.[A-Za-z0-9_-]{8,}\\.[A-Za-z0-9_-]*");

    private static boolean looksSecret(String s) {
        int n = s.length();
        if (n >= 20 && (s.contains("PRIVATE KEY") || s.contains("-----BEGIN"))) return true;
        if (n >= 30 && n <= 4000 && JWT.matcher(s).matches()) return true;
        if (n >= 35 && n <= 300 && seedPhrase(s)) return true;
        if (n < 4 || n > 64) return false;
        boolean lo = false, up = false, dg = false, sy = false;
        for (int i = 0; i < n; i++) {
            char c = s.charAt(i);
            if (Character.isWhitespace(c) || c == '@' || c == '/') return false;
            if (Character.isDigit(c)) dg = true; else if (Character.isLowerCase(c)) lo = true; else if (Character.isUpperCase(c)) up = true; else sy = true;
        }
        if (dg && !lo && !up && !sy) return n <= 8;
        return n >= 6 && ((lo ? 1 : 0) + (up ? 1 : 0) + (dg ? 1 : 0) + (sy ? 1 : 0)) >= 3;
    }

    private static boolean seedPhrase(String s) {
        String[] w = s.split(" ", -1);
        if (w.length < 12 || w.length > 24 || w.length % 3 != 0) return false;
        for (String x : w) {
            if (x.length() < 3 || x.length() > 8) return false;
            for (int i = 0; i < x.length(); i++) { char c = x.charAt(i); if (c < 'a' || c > 'z') return false; }
        }
        return true;
    }

    private static long nowMin() { return System.currentTimeMillis() / 60000L; }

    private int clipTtl() { return Math.max(1, cfg.getInt("clip_days", ClipStore.DEFAULT_DAYS)) * 1440; }

    private boolean imgAllowed() {
        return cfg.getBoolean("shots", false) && !pwdField && Pics.accepts(ei)
                && checkSelfPermission(Pics.imagesPermission()) == android.content.pm.PackageManager.PERMISSION_GRANTED;
    }

    private void findShot() {
        if (imgUri != null || !imgAllowed()) return;
        bg().post(new Runnable() { @Override public void run() {
            android.net.Uri u = Pics.latestScreenshot(MysticLightIme.this);
            if (u != null && !u.equals(shotDone)) showImage(u, L10n.t("Скриншот"));
        } });
    }

    private void showImage(final android.net.Uri u, final String label) {
        final android.graphics.Bitmap b = Pics.thumb(this, u);
        if (b == null) return;
        h.post(() -> {
            imgUri = u; imgThumb = b; imgLabel = label;
            h.removeCallbacks(imgHide); h.postDelayed(imgHide, 120000L);
            applyStrip(); schedule();
        });
    }

    private void clearImage() { if (imgUri != null) shotDone = imgUri; imgUri = null; imgThumb = null; h.removeCallbacks(imgHide); }

    private File clipFile() { return new File(getFilesDir(), "clips.dat"); }

    private volatile boolean clipsDirty;
    private static final long UNDO_MS = 10000L;
    private String undoText;
    private boolean undoInserted, undoRedo, undoArm;
    private int undoCur;
    private long undoGuard, lastDelAt;
    private int delRun;
    private final StringBuilder delBuf = new StringBuilder();
    private final Runnable undoHide = () -> { hideUndo(); };

    private void showUndo(String text, boolean inserted) {
        if (kv == null || text == null || text.isEmpty() || pwdField || incoOn || !cfg.getBoolean("undobtn", true)) return;
        undoText = text; undoInserted = inserted; undoRedo = false; undoArm = true; undoCur = -1;
        undoGuard = android.os.SystemClock.uptimeMillis();
        publishUndo();
        h.removeCallbacks(undoHide);
        h.postDelayed(undoHide, UNDO_MS);
    }

    private void publishUndo() {
        if (kv == null) return;
        if (toolsOn) kv.setToolsOpen(false);
        kv.setUndo(L10n.t(undoRedo ? "Вернуть" : "Отменить"), undoRedo);
    }

    private void hideUndo() {
        h.removeCallbacks(undoHide);
        delBuf.setLength(0);
        delRun = 0;
        if (undoText == null) return;
        undoText = null;
        if (kv != null) kv.setUndo(null, false);
        if (appStripOn && isInputViewShown()) { appsTyped = false; showApps(); }
    }

    private void noteDeleted(String s) {
        if (pwdField || incoOn) return;
        long now = android.os.SystemClock.uptimeMillis();
        if (now - lastDelAt > 130L) { delBuf.setLength(0); delRun = 0; }
        lastDelAt = now;
        delBuf.insert(0, s);
        delRun++;
        if (delRun >= 4) showUndo(delBuf.toString(), false);
    }

    @Override public void onUndo() {
        InputConnection ic = getCurrentInputConnection();
        String t = undoText;
        if (ic == null || t == null) { hideUndo(); return; }
        boolean ok = true;
        ic.beginBatchEdit();
        if (undoInserted) {
            CharSequence b = tb(ic, t.length());
            if (b != null && t.contentEquals(b)) ic.deleteSurroundingText(t.length(), 0); else ok = false;
        } else ic.commitText(t, 1);
        ic.endBatchEdit();
        if (!ok) { hideUndo(); return; }
        resetFlags();
        undoInserted = !undoInserted; undoRedo = !undoRedo; undoArm = true; undoCur = -1;
        undoGuard = android.os.SystemClock.uptimeMillis();
        publishUndo();
        h.removeCallbacks(undoHide);
        h.postDelayed(undoHide, UNDO_MS);
        schedule();
    }
    private String lastChip;

    private void setChip(String chip) {
        if (kv == null) return;
        if (chip != null && !chip.equals(lastChip) && toolsOn) kv.setToolsOpen(false);
        lastChip = chip;
        kv.setClip(chip);
    }
    private final Runnable saveClipsR = () -> { flushClips(); };

    private void saveClips() { if (clipStore.locked) return; clipsDirty = true; h.removeCallbacks(saveClipsR); h.postDelayed(saveClipsR, 1000); }

    private void wipeClips() {
        clipLd.reset(); clipMigrate = false;
        clipStore.clearAll();
        clipStore.locked = false;
        clipsLoaded = true;
        clipsDirty = false;
        h.removeCallbacks(saveClipsR);
        File f = clipFile();
        Vault.barrier(f, Vault.nextSeq());
        f.delete();
        new File(f.getPath() + ".tmp").delete();
    }

    private void flushClips() {
        h.removeCallbacks(saveClipsR);
        if (!clipsDirty || clipStore.locked) return;
        clipsDirty = false;
        try {
            final byte[] snap = clipStore.snapshot();
            final File f = clipFile();
            final long q = Vault.nextSeq();
            bg().post(new Runnable() { @Override public void run() { try { ClipStore.write(f, snap, q); } catch (IOException ignored) { clipsDirty = true; } } });
        } catch (IOException ignored) { }
    }

    private void flushClipsNow() {
        h.removeCallbacks(saveClipsR);
        if (!clipsDirty || clipStore.locked) return;
        clipsDirty = false;
        try { ClipStore.write(clipFile(), clipStore.snapshot(), Vault.nextSeq()); } catch (IOException ignored) { }
    }

    private boolean chipOk() { return clipOk || (smsShown && !pwdField); }

    private String preview(String s) {
        if (!smsShown && looksSecret(s)) { StringBuilder d = new StringBuilder(); for (int i = Math.min(s.length(), 12); i > 0; i--) d.append('\u2022'); return d.toString(); }
        return s.length() > 160 ? s.substring(0, 160) : s;
    }

    private void applyStrip() {
        if (kv == null) return;
        applyShowWords();
        applyHead();
    }

    private void typed() {
        if (appsTyped) return;
        appsTyped = true;
        h.removeCallbacks(appShow);
        if (kv != null) kv.setAppsShown(false);
    }

    private void setupApps(String pkg) {
        h.removeCallbacks(appShow);
        appShowRetries = 0;
        appsTyped = false;
        appStripOn = showWords && !pwdField && npadNow == 0 && cfgBase.getBoolean("appstrip", false);
        rememberApp(pkg);
        if (kv == null) return;
        kv.setApps(new String[0], new String[0], new android.graphics.Bitmap[0], new float[0]);
        kv.setAppsShown(false);
        if (appStripOn) h.postDelayed(appShow, 800);
    }

    private void rememberApp(String pkg) {
        if (pkg == null || pkg.isEmpty() || pkg.equals(getPackageName())) return;
        String cur = cfgBase.getString("apprec", "");
        if (cur.equals(pkg) || cur.startsWith(pkg + ";")) return;
        if (getPackageManager().getLaunchIntentForPackage(pkg) == null) return;
        ArrayList<String> l = new ArrayList<>();
        l.add(pkg);
        for (String p : cfgBase.getString("apprec", "").split(";"))
            if (!p.isEmpty() && !p.equals(pkg) && l.size() < 10) l.add(p);
        StringBuilder sb = new StringBuilder();
        for (String p : l) { if (sb.length() > 0) sb.append(';'); sb.append(p); }
        cfgBase.edit().putString("apprec", sb.toString()).apply();
    }

    private void showApps() {
        if (!appStripOn || appsTyped || kv == null) return;
        if (!isInputViewShown()) {
            if (++appShowRetries <= 4) h.postDelayed(appShow, 300);
            return;
        }
        appShowRetries = 0;
        PackageManager pm = getPackageManager();
        String pins = cfgBase.getString("apppins", ""), recent = cfgBase.getString("apprec", "");
        String[] planned = AppStrip.packages(pins, recent, curPkg);
        float[] slot = AppStrip.fractions(pins, recent, curPkg);
        ArrayList<String> out = new ArrayList<>();
        for (String p : planned) out.add(p);
        int n = out.size();
        if (n == 0) return;
        String[] pkg = new String[n];
        String[] lbl = new String[n];
        android.graphics.Bitmap[] ico = new android.graphics.Bitmap[n];
        float[] frac = new float[n];
        HashMap<String, Float> pos = appPositions();
        for (int i = 0; i < n; i++) {
            String p = out.get(i);
            pkg[i] = p;
            Float f = pos.get(p);
            frac[i] = f != null ? f : slot[i];
            try {
                android.content.pm.ApplicationInfo ai = pm.getApplicationInfo(p, 0);
                lbl[i] = String.valueOf(pm.getApplicationLabel(ai));
                ico[i] = appIcon(pm, p);
            } catch (PackageManager.NameNotFoundException ignored) {
                lbl[i] = p;
            }
        }
        appPkg = pkg; appLbl = lbl; appIco = ico; appFrac = frac;
        if (kv != null) kv.setToolsOpen(false);
        kv.setApps(pkg, lbl, ico, frac);
        kv.setAppsShown(true);
    }

    private android.graphics.Bitmap appIcon(PackageManager pm, String pkg) {
        android.graphics.Bitmap hit = appIcoCache.get(pkg);
        if (hit != null) return hit;
        try {
            android.graphics.drawable.Drawable d = pm.getApplicationIcon(pkg);
            int px = Math.round(48 * getResources().getDisplayMetrics().density);
            android.graphics.Bitmap b = android.graphics.Bitmap.createBitmap(px, px, android.graphics.Bitmap.Config.ARGB_8888);
            d.setBounds(0, 0, px, px);
            d.draw(new android.graphics.Canvas(b));
            if (appIcoCache.size() >= 8) appIcoCache.clear();
            appIcoCache.put(pkg, b);
            return b;
        } catch (Exception e) {
            return null;
        }
    }

    private HashMap<String, Float> appPositions() {
        HashMap<String, Float> m = new HashMap<>();
        for (String e : cfgBase.getString("apppos", "").split(";")) {
            int c = e.lastIndexOf(':');
            if (c <= 0) continue;
            try { m.put(e.substring(0, c), Float.parseFloat(e.substring(c + 1))); } catch (NumberFormatException ignored) { }
        }
        return m;
    }

    @Override public void onApp(int i) {
        if (i < 0 || i >= appPkg.length || appPkg[i] == null) return;
        h.removeCallbacks(appShow);
        rememberApp(appPkg[i]);
        if (kv != null) kv.setAppsShown(false);
        Intent it = appLaunchIntent(appPkg[i]);
        if (it == null) return;
        it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
        try { startActivity(it); requestHideSelf(0); } catch (RuntimeException e) { Diag.save(this, e); }
    }

    private Intent appLaunchIntent(String pkg) {
        PackageManager pm = getPackageManager();
        android.content.pm.ResolveInfo home = pm.resolveActivity(
                new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), PackageManager.MATCH_DEFAULT_ONLY);
        String launcherPkg = home != null && home.activityInfo != null ? home.activityInfo.packageName : null;
        if (launcherPkg != null && launcherPkg.equals(pkg)) {
            Intent all = new Intent("android.intent.action.ALL_APPS").addCategory(Intent.CATEGORY_DEFAULT);
            android.content.pm.ResolveInfo ar = pm.resolveActivity(all, 0);
            if (ar != null && ar.activityInfo != null && pkg.equals(ar.activityInfo.packageName)) return all;
        }
        return pm.getLaunchIntentForPackage(pkg);
    }

    @Override public void onAppMoved(int i, float frac) {
        if (i < 0 || i >= appPkg.length || appPkg[i] == null || frac < 0f) return;
        HashMap<String, Float> m = appPositions();
        m.put(appPkg[i], frac);
        StringBuilder sb = new StringBuilder();
        for (HashMap.Entry<String, Float> e : m.entrySet()) {
            if (sb.length() > 0) sb.append(';');
            sb.append(e.getKey()).append(':').append(e.getValue());
        }
        cfgBase.edit().putString("apppos", sb.toString()).apply();
        if (i < appFrac.length) appFrac[i] = frac;
    }

    private void smsShow(String code, long ttl) {
        if (!cfg.getBoolean("sms", false)) return;
        recentClip = null; recentClipUntil = 0L; clipFgShort = false;
        clipText = code; smsShown = true;
        h.removeCallbacks(clipHide);
        h.postDelayed(clipHide, ttl);
    }

    private void checkSms() {
        String code = SmsReceiver.fresh(SMS_TTL);
        if (code != null && !smsShown) smsShow(code, SMS_TTL - SmsReceiver.age());
    }

    private void clearSmsStore() { SmsReceiver.clear(); }

    @Override public void onClipTap(boolean dismiss) {
        if (imgUri != null) {
            InputConnection pic = getCurrentInputConnection();
            if (!dismiss && pic != null) Pics.commit(this, pic, imgUri);
            clearImage(); schedule();
            return;
        }
        String t = clipText;
        clipText = null;
        clipFgShort = false;
        recentClip = null;
        recentClipUntil = 0L;
        h.removeCallbacks(clipHide);
        if (smsShown) { smsShown = false; clearSmsStore(); applyStrip(); }
        if (!dismiss && t != null) {
            InputConnection ic = getCurrentInputConnection();
            if (ic != null) { resetFlags(); ic.commitText(t, 1); showUndo(t, true); }
        }
        schedule();
    }

    private void applyClipOnAppSwitch(String prevPkg) {
        if (smsShown || prevPkg == null || curPkg == null || prevPkg.equals(curPkg)) return;
        if (!chipOk()) return;
        if (clipText != null && !clipFgShort) return;
        long left = recentClipUntil - SystemClock.uptimeMillis();
        if (left <= 0L) return;
        if (clipText == null) {
            if (recentClip == null) return;
            clipText = recentClip;
        }
        clipFgShort = false;
        h.removeCallbacks(clipHide);
        h.postDelayed(clipHide, left);
        schedule();
    }

    private void resetFlags() { capsNeed = true; swipeAlt = false; acArmed = false; afterPunct = 0; trailAutoSpace = false; glueDash = false; clearWord(); }

    @Override public void onChar(String s) { if (emojiSearch) { emoji.searchChar(s); return; } if (clipShown && clipPanel != null && clipPanel.isSearching()) { clipPanel.typeQuery(s); return; } typed(); try { onCharImpl(s); } catch (RuntimeException e) { Diag.save(this, e); } }

    private boolean telex(InputConnection ic, char c) {
        CharSequence b = tb(ic, 24);
        if (b == null) return false;
        int e = b.length(), s = e;
        while (s > 0 && Character.isLetter(b.charAt(s - 1))) s--;
        String w = b.subSequence(s, e).toString(), r = Telex.apply(w, c);
        if (r == null) return false;
        ic.deleteSurroundingText(w.length(), 0);
        ic.commitText(r, 1);
        return true;
    }

    private void onCharImpl(String s) {
        if (voiceLive) endVoiceLive(null);
        lastFin = null;
        if (toolsOn && kv != null) kv.setToolsOpen(false);
        InputConnection ic = getCurrentInputConnection();
        if (ic == null) return;
        boolean letters = kv.getPage() == 0;
        String out = (shift != OFF && letters) ? lay.upperKeep(s) : s;
        boolean hyphen = out.length() == 1 && out.charAt(0) == '-';
        boolean glued = false;
        if (smartDash && hyphen && trailAutoSpace) {
            CharSequence sb = tb(ic, 1);
            if (sb != null && sb.length() == 1 && sb.charAt(0) == ' ') { ic.deleteSurroundingText(1, 0); glued = true; }
        } else if (smartDash && hyphen) {
            CharSequence pb = tb(ic, 1);
            if (pb == null || pb.length() == 0 || pb.charAt(0) == ' ' || pb.charAt(0) == '\n') out = "\u2014";
        }
        char c0 = out.charAt(0);
        swipeAlt = false;
        boolean isPunct = out.length() == 1 && PUNCT.indexOf(c0) >= 0, tx = false;

        if (isPunct) {
            boolean corrected = !addrField && tryAutocorrect(ic, out);
            if (trailAutoSpace) {
                CharSequence b = tb(ic, 1);
                if (b != null && b.length() == 1 && b.charAt(0) == ' ') ic.deleteSurroundingText(1, 0);
            }
            ic.commitText(out, 1);
            trailAutoSpace = false; glueDash = false;
            afterPunct = autoSpace ? c0 : 0;
            acArmed = corrected;
            if (corrected) acTrig = out;
        } else {
            if (afterPunct != 0 && Character.isLetter(c0)) out = autoSpaceBefore(ic, out);
            tx = telexPref && !pwdField && out.length() == 1 && Character.isLetter(c0) && "vi".equals(lay.id) && telex(ic, out.charAt(0));
            if (trailAutoSpace && out.length() == 1) {
                CharSequence tail = tb(ic, 512);
                int len = tail == null ? 0 : tail.length();
                if (len > 0 && tail.charAt(len - 1) == ' ' && Learner.closer(c0, tail.subSequence(0, len - 1))) ic.deleteSurroundingText(1, 0);
            }
            if (!tx && !pairCommit(ic, out)) ic.commitText(out, 1);
            afterPunct = 0; trailAutoSpace = false; glueDash = false; acArmed = false;
        }
        if (calcOn && out.equals("=")) {
            CharSequence cb = tb(ic, 81);
            String res = cb == null || cb.length() < 2 ? null : Calc.solve(cb.subSequence(0, cb.length() - 1));
            if (res != null) ic.commitText(res, 1);
        }
        if (!pwdField && !isPunct && !tx && out.length() == 1 && Character.isLetter(out.charAt(0))) {
            wordBuf.append(out);
            tt.push(Character.toLowerCase(out.charAt(0)), tmpCh, tmpD2, kv.lastTouch(tmpCh, tmpD2));
        } else clearWord();
        if (shift == ON && letters) { shift = OFF; kv.setShift(OFF); }
        shiftManual = false;
        if (out.length() != 1 || !Character.isLetterOrDigit(out.charAt(0))) capsNeed = true;
        glueDash = glued;
        schedule();
    }

    private static char pairOpen(char close) { return close == ')' ? '(' : close == ']' ? '[' : close == '}' ? '{' : '"'; }

    private boolean pairCommit(InputConnection ic, String out) {
        if (!autoPair || out.length() != 1) return false;
        char c = out.charAt(0);
        boolean opener = c == '(' || c == '[' || c == '{' || c == '"';
        boolean closer = c == ')' || c == ']' || c == '}' || c == '"';
        if (!opener && !closer) return false;
        CharSequence sel = selected(ic);
        if (sel != null && sel.length() > 0) return false;
        CharSequence nx = after(ic, 1);
        char n = nx != null && nx.length() == 1 ? nx.charAt(0) : 0;
        if (pairClose.length() > 0 && n != pairClose.charAt(0)) pairClose.setLength(0);
        if (pairClose.length() > 0 && n == c && pairClose.charAt(0) == c) {
            pairClose.deleteCharAt(0);
            sendDownUpKeyEvents(KeyEvent.KEYCODE_DPAD_RIGHT);
            return true;
        }
        if (!opener) return false;
        if (n != 0 && !Character.isWhitespace(n) && ")]}\",.;:!?".indexOf(n) < 0) return false;
        char close = c == '(' ? ')' : c == '[' ? ']' : c == '{' ? '}' : '"';
        ic.beginBatchEdit();
        ic.commitText(out, 1);
        ic.commitText(String.valueOf(close), 0);
        ic.endBatchEdit();
        pairClose.insert(0, close);
        return true;
    }

    private String autoSpaceBefore(InputConnection ic, String out) {
        char p = afterPunct;
        afterPunct = 0;
        CharSequence b = tb(ic, 3);
        if (b == null || b.length() < 2 || b.charAt(b.length() - 1) != p) return out;
        char before = b.charAt(b.length() - 2);
        boolean doIt;
        if (p == ',') {
            doIt = !Character.isDigit(before) && before != ' ';
        } else {

            boolean longWord = b.length() >= 3 && Learner.wordChar(b.charAt(b.length() - 3));
            doIt = Character.isLetter(before) && longWord && wordBeforeIsKnown(ic);
        }
        if (!doIt) return out;
        ic.commitText(" ", 1);
        if (autoCaps && SENTENCE_END.indexOf(p) >= 0 && ei != null && (ei.inputType & InputType.TYPE_TEXT_FLAG_CAP_SENTENCES) != 0)
            out = out.toUpperCase(Locale.ROOT);
        return out;
    }

    private boolean wordBeforeIsKnown(InputConnection ic) {
        Lexicon lex = Lexicon.peek(lay.id);
        if (lex == null || lex.n < 15000) return false;
        CharSequence b = tb(ic, 34);
        if (b == null) return false;
        int e = b.length() - 1, s = e;
        while (s > 0 && Learner.wordChar(b.charAt(s - 1))) s--;
        if (e - s < 2) return false;
        String w = b.subSequence(s, e).toString().toLowerCase(Locale.ROOT);
        return lex.contains(w) || learner.isUser(w);
    }

    @Override public void onBack() { if (emojiSearch) { emoji.searchBack(); return; } if (clipShown && clipPanel != null && clipPanel.isSearching()) { clipPanel.backQuery(); return; } typed(); try { onBackImpl(); } catch (RuntimeException e) { Diag.save(this, e); } }

    private void onBackImpl() {
        if (voiceLive) endVoiceLive(null);
        InputConnection ic = getCurrentInputConnection();
        if (ic == null) return;
        capsNeed = true;
        if (lastFin != null) {
            if (SystemClock.uptimeMillis() - lastFinAt > 8000L) lastFin = null;
            else if (++delSince >= lastFin.length() + 1) { learner.demote(lastFin); lastFin = null; }
        }
        if (acArmed && acNew != null) {
            acArmed = false;
            String was = acNew + acTrig;
            CharSequence tail = tb(ic, was.length());
            if (tail != null && was.contentEquals(tail)) {
                ic.beginBatchEdit();
                ic.deleteSurroundingText(was.length(), 0);
                ic.commitText(acOrig + acTrig, 1);
                ic.endBatchEdit();
                if (acNew.indexOf(' ') >= 0 && acOrig.indexOf(' ') < 0) rejectSplit(acOrig.toLowerCase(Locale.ROOT));
                learn(acOrig.toLowerCase(Locale.ROOT));
                schedule();
                return;
            }
        }
        if (swipeAlt && swipeInsLen > 0) {
            CharSequence sw = tb(ic, swipeInsLen);
            ic.deleteSurroundingText(swipeInsLen, 0);
            swipeDeny = swipeWord;
            if (sw != null && sw.length() == swipeInsLen) showUndo(sw.toString(), false);
            swipeAlt = false; swipeInsLen = 0; afterPunct = 0; trailAutoSpace = false; glueDash = false;
            schedule();
            return;
        }
        swipeAlt = false; afterPunct = 0; trailAutoSpace = false; glueDash = false;
        if (wordBuf.length() > 0) { wordBuf.setLength(wordBuf.length() - 1); tt.pop(); }
        if (!tapSel && autoPair && pairClose.length() > 0) {
            CharSequence b = tb(ic, 64);
            if (b != null && b.length() > 0) {
                CharSequence nx = after(ic, 1);
                char cl = pairClose.charAt(0);
                if (nx != null && nx.length() == 1 && nx.charAt(0) == cl && pairOpen(cl) == b.charAt(b.length() - 1)) {
                    ic.deleteSurroundingText(1, 1);
                    pairClose.deleteCharAt(0);
                    schedule();
                    return;
                }
                if (nx == null || nx.length() == 0 || nx.charAt(0) != cl) pairClose.setLength(0);
            }
        }
        if (tapSel) { ic.finishComposingText(); tapSel = false; }
        CharSequence sel = selected(ic);
        if (sel != null && sel.length() > 0) {
            String removed = sel.toString();
            ic.commitText("", 1);
            showUndo(removed, false);
        } else {
            CharSequence b = tb(ic, 64);
            if (b == null) { sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL); }
            else {
                int n = Learner.lastGlyph(b);
                ic.deleteSurroundingText(n, 0);
                if (b.length() >= n) noteDeleted(b.subSequence(b.length() - n, b.length()).toString());
            }
        }
        schedule();
    }

    @Override public void onShift() {
        long now = SystemClock.uptimeMillis();
        if (shift == LOCK) shift = OFF;
        else if (shift == ON && now - lastShiftTap < 350) shift = LOCK;
        else if (shift == ON) shift = OFF;
        else shift = ON;
        shiftManual = true;
        lastShiftTap = now;
        kv.setShift(shift);
    }

    @Override public void onSpace() { if (emojiSearch) { emoji.searchChar(" "); return; } if (clipShown && clipPanel != null && clipPanel.isSearching()) { clipPanel.typeQuery(" "); return; } typed(); try { onSpaceImpl(); } catch (RuntimeException e) { Diag.save(this, e); } }

    private void onSpaceImpl() {
        InputConnection ic = getCurrentInputConnection();
        if (ic == null) return;
        capsNeed = true;
        long now = SystemClock.uptimeMillis();
        boolean dbl = now - lastSpace < 400;
        lastSpace = now;
        boolean glued = glueDash, hadAuto = trailAutoSpace;
        swipeAlt = false; afterPunct = 0; trailAutoSpace = false; glueDash = false;
        if (dbl && autoPeriod) {
            CharSequence b = tb(ic, 2);
            if (b != null && b.length() == 2 && b.charAt(1) == ' ' && Character.isLetterOrDigit(b.charAt(0))) {
                ic.beginBatchEdit();
                ic.deleteSurroundingText(1, 0);
                ic.commitText(". ", 1);
                ic.endBatchEdit();
                acArmed = false; shiftManual = false;
                schedule();
                return;
            }
        }
        if (glued && smartDash) {
            CharSequence gb = tb(ic, 2);
            if (gb != null && gb.length() == 2 && gb.charAt(1) == '-' && Character.isLetterOrDigit(gb.charAt(0))) {
                ic.beginBatchEdit();
                ic.deleteSurroundingText(1, 0);
                ic.commitText(" \u2014 ", 1);
                ic.endBatchEdit();
                acArmed = false; shiftManual = false;
                schedule();
                return;
            }
        }
        if (hadAuto) {
            CharSequence ab = tb(ic, 1);
            if (ab != null && ab.length() == 1 && ab.charAt(0) == ' ') {
                acArmed = false; shiftManual = false;
                schedule();
                return;
            }
        }
        boolean corrected = tryAutocorrect(ic, " ");
        clearWord();
        ic.commitText(" ", 1);
        acArmed = corrected;
        if (corrected) acTrig = " ";
        shiftManual = false;
        schedule();
    }

    @Override public void onEnter() { if (emojiSearch) return; if (clipShown && clipPanel != null && clipPanel.isSearching()) return; typed(); try { onEnterImpl(); } catch (RuntimeException e) { Diag.save(this, e); } }

    private void onEnterImpl() {
        if (voiceLive) endVoiceLive(null);
        InputConnection ic = getCurrentInputConnection();
        if (ic == null) return;
        capsNeed = true;
        swipeAlt = false; afterPunct = 0; trailAutoSpace = false; glueDash = false; acArmed = false;
        if (ei != null) {
            int a = ei.imeOptions & EditorInfo.IME_MASK_ACTION;
            boolean noAction = (ei.imeOptions & EditorInfo.IME_FLAG_NO_ENTER_ACTION) != 0;
            if (!noAction && a != EditorInfo.IME_ACTION_NONE && a != EditorInfo.IME_ACTION_UNSPECIFIED) {
                tryAutocorrect(ic, "", false);
                clearWord();
                ic.performEditorAction(a);
                return;
            }
        }
        tryAutocorrect(ic, "\n", false);
        clearWord();
        sendDownUpKeyEvents(KeyEvent.KEYCODE_ENTER);
        acArmed = false;
    }

    private void learn(String low) { if (!noLearn) learner.learnUser(low); }

    private void finish(String fin, CharSequence b, int s) {
        if (noLearn) return;
        int k = kindOf(fin);
        learner.bump(fin, k);
        lastFin = fin; lastFinAt = SystemClock.uptimeMillis(); delSince = 0;
        if (b == null || !pairable(k, fin)) return;
        String pv = Learner.prevWord(b, s, 32);
        if (pv != null && (pv.isEmpty() || pairable(-1, pv))) learner.pair(pv, fin);
        learnTriple(Learner.twoBack(b, s, 32), fin);
    }

    private void learnTriple(String two, String word) {
        if (two == null) return;
        int p = two.indexOf('+');
        if ((p == 0 || pairable(-1, two.substring(0, p))) && pairable(-1, two.substring(p + 1))) learner.pair(two, word);
    }

    private boolean tryAutocorrect(InputConnection ic, String trigger) { return tryAutocorrect(ic, trigger, true); }

    private boolean fixDigits(InputConnection ic, CharSequence b, int s, int e, Lexicon lex) {
        String r1 = lay.r1;
        if (r1.length() < 10 || e - s < 4) return false;
        StringBuilder m = new StringBuilder(e - s);
        int nd = 0;
        for (int i = s; i < e; i++) {
            char c = b.charAt(i);
            if (c >= '0' && c <= '9') { nd++; m.append(r1.charAt((c - '0' + 9) % 10)); } else m.append(Character.toLowerCase(c));
        }
        if (nd == 0 || nd > 2 || e - s - nd < 3) return false;
        String low = m.toString();
        String fix = lex.find(low) >= 0 ? low : lex.autoCorrect(low, 8_000_000L, tt, ctxFor(null));
        if (fix == null || banned(fix)) return false;
        String w = b.subSequence(s, e).toString();
        String out = Character.isUpperCase(w.charAt(0)) ? cap(fix) : fix;
        ic.beginBatchEdit();
        boolean cut = ic.deleteSurroundingText(w.length(), 0);
        if (cut) ic.commitText(out, 1);
        ic.endBatchEdit();
        if (!cut) return false;
        acOrig = w; acNew = out;
        return true;
    }

    private boolean tryAutocorrect(InputConnection ic, String trigger, boolean replace) {
        if (!suggestOn || slow()) return false;
        Lexicon lex = Lexicon.peek(lay.id);
        boolean canCorrect = acOn && lex != null && lex.n >= 15000;
        CharSequence b = tb(ic, 32);
        String w;
        boolean ctx = b != null && b.length() > 0;
        int s = 0;
        if (ctx) {
            int e = b.length();
            if (replace && canCorrect) {
                int ds = e;
                while (ds > 0 && (Learner.wordChar(b.charAt(ds - 1)) || Character.isDigit(b.charAt(ds - 1)))) ds--;
                if (ds < e && fixDigits(ic, b, ds, e, lex)) return true;
            }
            s = e;
            while (s > 0 && Learner.wordChar(b.charAt(s - 1))) s--;
            if (s == e) return false;
            if (e - s < 3) {
                String sh = b.subSequence(s, e).toString();
                String fx = replace && acOn && "en".equals(lay.id) ? (sh.equals("i") ? "I" : sh.equals("im") ? "I'm" : null) : null;
                if (fx != null && (s == 0 || b.charAt(s - 1) != '\'')) {
                    ic.beginBatchEdit();
                    boolean cut = ic.deleteSurroundingText(sh.length(), 0);
                    if (cut) ic.commitText(fx, 1);
                    ic.endBatchEdit();
                    if (cut) { acOrig = sh; acNew = fx; return true; }
                }
                finish(sh.toLowerCase(Locale.ROOT), b, s);
                return false;
            }
            if (s > 0) {
                char pc = b.charAt(s - 1);
                if (pc == '\u0301' || pc == '\'' || pc == '@' || pc == '-' || pc == '_' || pc == '/' || pc == '.' || pc == '#' || Character.isDigit(pc)) return false;
            }
            w = b.subSequence(s, e).toString();
        } else {
            if (wordBuf.length() < 3) return false;
            w = wordBuf.toString();
        }
        if (w.length() > 1 && w.equals(w.toUpperCase(Locale.ROOT))) return false;
        boolean cap = Character.isUpperCase(w.charAt(0));
        if (cap) {
            if (!ctx) return false;
            int k = s - 1;
            while (k >= 0 && b.charAt(k) == ' ') k--;
            boolean start = (k < 0 && b.length() < 32) || (k >= 0 && (SENTENCE_END.indexOf(b.charAt(k)) >= 0 || b.charAt(k) == '\n'));
            if (!start) { finish(w.toLowerCase(Locale.ROOT), b, s); return false; }
        }
        String low = w.toLowerCase(Locale.ROOT);
        if (canCorrect && replace && rejN(low) >= 2) { finish(low, ctx ? b : null, s); return false; }
        int wi = canCorrect && replace && low.length() >= 6 ? lex.find(low) : -2;
        String sp = wi == -1 ? lex.split(low, low.length() < 8 ? 110 : 90, 6) : null;
        if (learner.known(low) || !canCorrect || !replace) { finish(low, ctx ? b : null, s); return false; }
        boolean glued = sp != null;
        String corr = sp;
        if (!glued) {
            corr = "en".equals(lay.id) ? Lexicon.contraction(low) : null;
            if (corr == null) corr = lastAutoOk && low.equals(lastCorrFor) ? lastAuto : lex.autoCorrect(low, 8_000_000L, tt, ctxFor(ctx ? Learner.prevWord(b, s, 32) : null));
            if (corr != null && banned(corr)) corr = null;
        }
        if (corr == null) { finish(low, ctx ? b : null, s); return false; }
        String out = cap ? cap(corr) : corr;
        ic.beginBatchEdit();
        boolean cut = ic.deleteSurroundingText(w.length(), 0);
        if (cut) ic.commitText(out, 1);
        ic.endBatchEdit();
        if (!cut) return false;
        acOrig = w; acNew = out;
        if (!glued) finish(corr, ctx ? b : null, s);
        return true;
    }

    @Override public void onSwipe(String[] words, int n) { if (emojiSearch) { if (n > 0) emoji.searchChar(words[0]); return; } if (clipShown && clipPanel != null && clipPanel.isSearching()) { if (words != null && n > 0 && words[0] != null) clipPanel.typeQuery(words[0] + " "); return; } typed(); try { onSwipeImpl(words, n); } catch (RuntimeException e) { Diag.save(this, e); } }

    @Override public void onSwipeLive(String[] words, int n) {
        if (emojiSearch || !suggestOn) return;
        if (words == null || n <= 0) { schedule(); return; }
        String[] v = new String[3];
        for (int i = 0; i < Math.min(n, 3); i++) {
            String a = shift == LOCK ? words[i].toUpperCase(Locale.ROOT) : (shift == ON ? cap(words[i]) : words[i]);
            v[i == 0 ? 1 : (i == 1 ? 0 : 2)] = a;
        }
        kv.setSuggestions(v[0], v[1], v[2]);
    }

    private void onSwipeImpl(String[] words, int n) {
        if (voiceLive) endVoiceLive(null);
        if (toolsOn && kv != null) kv.setToolsOpen(false);
        InputConnection ic = getCurrentInputConnection();
        n = unban(words, n);
        if (swipeDeny != null && n > 1) {
            int k = 0;
            for (int i = 0; i < n; i++) if (!swipeDeny.equalsIgnoreCase(words[i])) words[k++] = words[i];
            n = k;
        }
        swipeDeny = null;
        if (ic == null || n <= 0) return;
        String w = words[0];
        swipeWord = w;
        if (shift == LOCK) w = w.toUpperCase(Locale.ROOT);
        else if (shift == ON) w = cap(w);
        CharSequence b = tb(ic, 32);
        char lc = b != null && b.length() > 0 ? b.charAt(b.length() - 1) : ' ';
        CharSequence wide = "\"'\u201c".indexOf(lc) >= 0 ? tb(ic, 512) : null;
        boolean sp = Character.isLetterOrDigit(lc) || PUNCT.indexOf(lc) >= 0 || Learner.closer(lc, wide == null || wide.length() == 0 ? "" : wide.subSequence(0, wide.length() - 1));
        ic.commitText((sp ? " " : "") + w + " ", 1);
        afterPunct = 0; acArmed = false; trailAutoSpace = true; clearWord(); capsNeed = true;
        swipeLen = w.length() + 1;
        swipeInsLen = (sp ? 1 : 0) + w.length() + 1;
        observe(b, w.toLowerCase(Locale.ROOT));
        swipe.setPrev(w.toLowerCase(Locale.ROOT));

        for (int i = 0; i < 3; i++) { shown[i] = null; commit[i] = null; }
        for (int i = 0; i < n; i++) {
            String a = i == 0 ? w : (shift == LOCK ? words[i].toUpperCase(Locale.ROOT) : (shift == ON ? cap(words[i]) : words[i]));
            int slot = i == 0 ? 1 : (i == 1 ? 0 : 2);
            shown[slot] = a; commit[slot] = a;
        }
        swipeAlt = true; swipeAwait = true;
        if (shift == ON) { shift = OFF; kv.setShift(OFF); }
        shiftManual = false;
        setChip(null);
        kv.setSuggestions(shown[0], shown[1], shown[2]);
        schedule();
    }

    @Override public void onLang() { stepLang(1, false); }

    @Override public void onLangStep(int dir) { stepLang(dir, true); }

    private void stepLang(int dir, boolean needTwo) {
        ArrayList<InputMethodSubtype> subs = new ArrayList<>();
        ArrayList<Layouts.L> el = SysLangs.enabled(this, subs);
        if (el.isEmpty() || (needTwo && el.size() < 2)) return;
        int n = el.size(), i = el.indexOf(lay);
        if (i < 0) i = dir > 0 ? -1 : 0;
        int j = ((i + dir) % n + n) % n;
        switchTo(el.get(j));
        if (Build.VERSION.SDK_INT >= 28 && j < subs.size()) {
            try { switchInputMethod(new ComponentName(this, MysticLightIme.class).flattenToShortString(), subs.get(j)); } catch (RuntimeException ignored) { }
        }
    }

    private void applyFlags() {
        suggestOn = fieldOk && lay.own();
        acOn = suggestOn && cfg.getBoolean("autocorrect", true);
        autoPair = !pwdField && !addrField && cfg.getBoolean("autopair", true);
        pairClose.setLength(0);
        autoSpace = suggestOn && !addrField && cfg.getBoolean("autospace", true);
        if (kv != null) kv.setSwipeEnabled(suggestOn && cfg.getBoolean("swipe", true));
    }

    private void switchTo(Layouts.L l) {
        if (l == null || kv == null) return;
        l = Layouts.variant(l, layVar);
        if (l.id.equals(lay.id)) { if (l != lay) { lay = l; kv.setLayout(l); } return; }
        lay = l;
        state.edit().putString("lay", l.id).apply();
        kv.setLayout(l); lastCorrFor = null; clearWord();
        applyFlags();
        if (l.own()) Lexicon.preload(this, lay.id, scheduleR); else Lexicon.invalidate();
        schedule();
    }

    private boolean commaKeyOn;

    @Override public void onEmojiKey(boolean longPress) {
        boolean open = commaKeyOn ? longPress : longPress == cfg.getBoolean(P() + "globe", false);
        if (open) { if (emojiSearch) hideEmoji(false); else showEmoji(); }
        else if (!commaKeyOn) onLang();
    }

    private SpeechRecognizer sr;
    private boolean listening, voiceLive, voiceCap;
    private String voiceLead = "";
    private final Runnable voiceStopR = () -> { if (listening) stopListening(); };
    private final Runnable startListenR = () -> { if (!pwdField) startListening(); };

    private long lastStopT;
    private int srRetry;
    private boolean noOnDevice;

    @Override public void onMic() {
        srRetry = 0;
        if (!listening) { startListening(); return; }
        if (sr == null) { stopListening(); return; }
        try { sr.stopListening(); h.removeCallbacks(voiceStopR); h.postDelayed(voiceStopR, 1200L); }
        catch (RuntimeException e) { stopListening(); }
    }

    private void livePartial(String t) {
        InputConnection ic = getCurrentInputConnection();
        if (ic == null || t == null || t.isEmpty()) return;
        if (!voiceLive) {
            CharSequence b = tb(ic, 1);
            voiceLead = b != null && b.length() == 1 && (Character.isLetterOrDigit(b.charAt(0)) || PUNCT.indexOf(b.charAt(0)) >= 0) ? " " : "";
            voiceCap = autoCaps && ei != null && !slow() && ic.getCursorCapsMode(ei.inputType) != 0;
            resetFlags();
            voiceLive = true;
        }
        ic.setComposingText(voiceLead + (voiceCap ? cap(t) : t), 1);
    }

    private void endVoiceLive(String fin) {
        if (!voiceLive) return;
        voiceLive = false;
        InputConnection ic = getCurrentInputConnection();
        if (ic == null) return;
        if (fin != null && !fin.isEmpty()) ic.setComposingText(voiceLead + (voiceCap ? cap(fin) : fin), 1);
        ic.finishComposingText();
    }

    private int laterMode;
    private final Runnable startLaterR = () -> { startListening(laterMode); };

    private void startListeningLater(int mode, long delay) {
        laterMode = mode;
        h.removeCallbacks(startLaterR);
        h.postDelayed(startLaterR, delay);
    }

    private void cancelVoice() {
        h.removeCallbacks(startListenR);
        h.removeCallbacks(startLaterR);
        if (listening) stopListening();
    }

    private void openMicPermission() {
        try {
            Intent i = new Intent(this, VoiceActivity.class);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION);
            VoiceActivity.ask();
            startActivity(i);
        } catch (RuntimeException e) { Diag.save(this, e); }
    }

    private void startListening() {
        startListening(voiceEngine() == null && !noOnDevice && Build.VERSION.SDK_INT >= 31 && SpeechRecognizer.isOnDeviceRecognitionAvailable(this) ? 0 : 1);
    }

    private ComponentName voiceEngine() {
        ComponentName cn = ComponentName.unflattenFromString(cfg.getString("voice_engine", ""));
        return cn != null && !getPackageManager().queryIntentServices(new Intent(android.speech.RecognitionService.SERVICE_INTERFACE).setComponent(cn), 0).isEmpty() ? cn : null;
    }

    private void startListening(final int mode) {
        if (kv == null) return;
        if (sr != null) stopListening();
        long wait = 450L - (SystemClock.uptimeMillis() - lastStopT);
        if (lastStopT != 0L && wait > 0L) { startListeningLater(mode, wait); return; }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) { openMicPermission(); return; }
        final ComponentName ve = voiceEngine();
        if (ve == null && !SpeechRecognizer.isRecognitionAvailable(this)) {
            Toast.makeText(this, L10n.t("Распознавание речи недоступно"), Toast.LENGTH_SHORT).show();
            return;
        }
        try {
            sr = ve != null ? SpeechRecognizer.createSpeechRecognizer(this, ve) : mode == 0 ? SpeechRecognizer.createOnDeviceSpeechRecognizer(this) : SpeechRecognizer.createSpeechRecognizer(this);
            sr.setRecognitionListener(new RecognitionListener() {
                @Override public void onReadyForSpeech(Bundle p) { }
                @Override public void onBeginningOfSpeech() { }
                @Override public void onRmsChanged(float rms) { }
                @Override public void onBufferReceived(byte[] b) { }
                @Override public void onEndOfSpeech() { }
                @Override public void onEvent(int t, Bundle p) { }
                @Override public void onPartialResults(Bundle b) {
                    ArrayList<String> r = b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                    if (r != null && !r.isEmpty()) livePartial(r.get(0));
                }
                @Override public void onResults(Bundle b) {
                    ArrayList<String> r = b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                    String v = r == null || r.isEmpty() ? null : r.get(0);
                    srRetry = 0;
                    boolean live = voiceLive;
                    if (live) endVoiceLive(v);
                    stopListening();
                    if (v != null && !live) commitSpoken(v);
                }
                @Override public void onError(int code) {
                    stopListening();
                    if ((code == SpeechRecognizer.ERROR_TOO_MANY_REQUESTS || code == 12 || code == 13) && mode < 2) { if (mode == 0) noOnDevice = true; startListeningLater(mode + 1, 450L); return; }
                    if (code == SpeechRecognizer.ERROR_TOO_MANY_REQUESTS && srRetry < 1) { srRetry++; startListeningLater(mode, 900L); return; }
                    if (code == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) openMicPermission();
                    else if (code == 12 || code == 13) Toast.makeText(MysticLightIme.this, L10n.t("Распознаватель речи не поддерживает этот язык"), Toast.LENGTH_SHORT).show();
                    else if (code != SpeechRecognizer.ERROR_NO_MATCH && code != SpeechRecognizer.ERROR_SPEECH_TIMEOUT)
                        Toast.makeText(MysticLightIme.this, String.format(L10n.t("Ошибка распознавания: %d"), code), Toast.LENGTH_SHORT).show();
                }
            });
            Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
            i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
            if (mode < 2) i.putExtra(RecognizerIntent.EXTRA_LANGUAGE, lay.tag);
            i.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true);
            if (ve == null) {
                i.putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 700L);
                i.putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 500L);
            }
            i.putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1);
            i.putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, getPackageName());
            sr.startListening(i);
            if (toolsOn) kv.setToolsOpen(false);
            listening = true;
            kv.setListening(true);
        } catch (RuntimeException e) { Diag.save(this, e); stopListening(); }
    }

    private void stopListening() {
        listening = false;
        h.removeCallbacks(voiceStopR);
        endVoiceLive(null);
        if (kv != null) kv.setListening(false);
        if (sr != null) { try { sr.cancel(); sr.destroy(); } catch (RuntimeException ignored) { } sr = null; lastStopT = SystemClock.uptimeMillis(); }
        schedule();
    }

    private void commitSpoken(String v) {
        InputConnection ic = getCurrentInputConnection();
        if (ic == null || v.isEmpty()) return;
        CharSequence b = tb(ic, 1);
        boolean sp = b != null && b.length() == 1 && (Character.isLetterOrDigit(b.charAt(0)) || PUNCT.indexOf(b.charAt(0)) >= 0);
        if (autoCaps && ei != null && !slow() && ic.getCursorCapsMode(ei.inputType) != 0) v = cap(v);
        resetFlags();
        ic.commitText((sp ? " " : "") + v, 1);
        schedule();
    }

    @Override public void onStartInput(EditorInfo attribute, boolean restarting) {
        super.onStartInput(attribute, restarting);
        if (attribute != null) ei = attribute;
        if (attribute != null && attribute.packageName != null) rememberApp(attribute.packageName);
        if (restarting && attribute != null && attribute.packageName != null) setupApps(attribute.packageName);
        if (VoiceActivity.takeGranted()) { h.removeCallbacks(startListenR); h.postDelayed(startListenR, 500); }
    }

    private void adoptSubtype(InputMethodSubtype st) {
        if (st == null || st.getLocale() == null) return;
        String loc = st.getLocale();
        if (loc.equals(state.getString("sys_subtype", ""))) return;
        state.edit().putString("sys_subtype", loc).apply();
        switchTo(Layouts.byLang(loc));
    }

    @Override public void onCurrentInputMethodSubtypeChanged(InputMethodSubtype st) {
        super.onCurrentInputMethodSubtypeChanged(st);
        adoptSubtype(st);
    }

    @Override public void onCaps() {
        shift = shift == LOCK ? OFF : LOCK;
        shiftManual = true;
        kv.setShift(shift);
    }

    @Override public void onCursorV(int dir) {
        resetFlags();
        sendDownUpKeyEvents(dir < 0 ? KeyEvent.KEYCODE_DPAD_UP : KeyEvent.KEYCODE_DPAD_DOWN);
        schedule();
    }

    @Override public void onCursor(int dir) {
        typed();
        resetFlags();
        sendDownUpKeyEvents(dir < 0 ? KeyEvent.KEYCODE_DPAD_LEFT : KeyEvent.KEYCODE_DPAD_RIGHT);
        schedule();
    }

    @Override public void onClearAll() {
        InputConnection ic = getCurrentInputConnection();
        if (ic == null) return;
        resetFlags();
        ic.beginBatchEdit();
        ic.performContextMenuAction(android.R.id.selectAll);
        CharSequence all = selected(ic);
        String gone = all != null && all.length() > 0 ? all.toString() : null;
        ic.commitText("", 1);
        CharSequence b = tb(ic, 1), a = after(ic, 1);
        if (slow() || (b != null && b.length() > 0) || (a != null && a.length() > 0)) {
            if (gone == null && !slow()) {
                CharSequence pb = tb(ic, 5000), pa = after(ic, 5000);
                gone = (pb == null ? "" : pb.toString()) + (pa == null ? "" : pa.toString());
            }
            ic.deleteSurroundingText(1000000, 1000000);
        }
        ic.endBatchEdit();
        if (gone != null && !gone.isEmpty()) showUndo(gone, false);
        schedule();
    }

    @Override public void onOpenSettings() {
        try {
            Intent i = new Intent(this, SettingsActivity.class);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
        } catch (RuntimeException e) { Diag.save(this, e); }
    }

    @Override public void onBroken() {
        long now = SystemClock.uptimeMillis();
        if (now - lastHeal < 3000) return;
        lastHeal = now;
        h.post(() -> { swapBoard(material); refresh(); });
    }

    private void settleBoard() {
        if (kvView == null) return;
        if (!kv.healthy() && kvView.getWidth() > 0) { swapBoard(material); return; }
        if (emojiShown || clipShown) return;
        kvView.animate().cancel();
        kvView.setAlpha(1f); kvView.setVisibility(View.VISIBLE);
        if (emoji != null) emoji.setVisibility(View.GONE);
        if (clipPanel != null) clipPanel.setVisibility(View.GONE);
    }

    @Override public void onToolsToggle(boolean open) {
        toolsOn = open;
        if (autofill != null) { autofill.setHidden(open); if (kv != null) kv.setStripHidden(autofill.has() && !open); }
    }

    @Override public InlineSuggestionsRequest onCreateInlineSuggestionsRequest(Bundle uiExtras) {
        if (Build.VERSION.SDK_INT < 30 || cfg == null || kv == null || !cfg.getBoolean("autofill", true)) return null;
        Theme at = activeTheme();
        return AutofillBar.request(kv.strip()[2], dn(), at.text, at.muted);
    }

    @Override public boolean onInlineSuggestionsResponse(InlineSuggestionsResponse response) {
        if (Build.VERSION.SDK_INT < 30 || root == null || kv == null || kvView == null) return false;
        if (autofill == null) autofill = new AutofillBar(this, root, new AutofillBar.Cb() {
            @Override public void shown(boolean on) {
                if (kv == null) return;
                if (on && toolsOn) kv.setToolsOpen(false);
                kv.setStripHidden(on && !toolsOn);
            }
        });
        autofill.show(response.getInlineSuggestions(), kv.strip(), (FrameLayout.LayoutParams) kvView.getLayoutParams());
        return true;
    }

    @Override public void onKeySound(int kind) {
        if (!soundOn || soundSuspended) return;
        KeySounds s = sounds;
        if (s == null) { warmSounds(); return; }
        s.play(kind, soundVol);
    }

    private void warmSounds() {
        if (sounds != null || soundsLoading) return;
        soundsLoading = true;
        final android.content.Context app = getApplicationContext();
        final int style = soundStyle;
        bg().post(() -> {
            final KeySounds ks = new KeySounds(app, style);
            h.post(() -> {
                soundsLoading = false;
                if (soundOn && sounds == null && style == soundStyle && !soundSuspended) sounds = ks; else ks.release();
            });
        });
    }

    @Override public void onMenu(int id) {
        switch (id) {
            case Board.MENU_CLIP: showClips(); break;
            case Board.MENU_ONEHAND: setOneHandMode(oneHand == 0 ? state.getInt("onehand_side", 2) : 0); break;
            case Board.MENU_SPLIT: setSplitMode(!split); break;
            case Board.MENU_COPY: copySel(); break;
            case Board.MENU_SELECT: selectWord(); break;
            case Board.MENU_SELECT_ALL: { InputConnection ic = getCurrentInputConnection(); if (ic != null) ic.performContextMenuAction(android.R.id.selectAll); break; }
            case Board.MENU_FLOAT: setFloating(!floating); break;
            case Board.MENU_UNDO: case Board.MENU_REDO: {
                InputConnection ic = getCurrentInputConnection();
                if (ic != null) ic.performContextMenuAction(id == Board.MENU_UNDO ? android.R.id.undo : android.R.id.redo);
                schedule();
                break;
            }
            default: onOpenSettings(); break;
        }
    }

    private void setSplitMode(boolean on) { setSplitMode(on, true); }

    private void setSplitMode(final boolean on, final boolean byUser) {
        if (on && numFirst(() -> { setSplitMode(on, byUser); })) return;
        split = on;
        SharedPreferences.Editor ed = state.edit().putBoolean("split", on);
        if (byUser) ed.putLong("mode_t", System.currentTimeMillis());
        ed.apply();
        if (kv != null) kv.setSplit(on);
    }

    private void setOneHandMode(int m) { setOneHandMode(m, true); }

    private void setOneHandMode(final int m, final boolean byUser) {
        if (m != 0 && numFirst(() -> { setOneHandMode(m, byUser); })) return;
        oneHand = m;
        SharedPreferences.Editor ed = state.edit().putInt("onehand", m);
        if (m != 0) ed.putInt("onehand_side", m);
        if (byUser) ed.putLong("mode_t", System.currentTimeMillis());
        ed.apply();
        applyOneHand(true);
    }

    private void applyOneHand(boolean animate) {
        if (root == null || kv == null) return;
        hideNum(false);
        int total = floating ? fw() : sw();
        boolean land = getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE;
        int mode = (land && !Ui.tablet(this)) ? 0 : oneHand;
        kv.setOneHand(oneHand);
        if (!animate && SystemClock.uptimeMillis() > ohAnimEnd) settleOneHand(mode);
        final int pct = OneHand.clampPct(cfg.getInt("onehand_w", 80), total, dn());
        final float frac = pct / 100f;
        int key = mode == 0 ? 0 : (pct << 24) | (mode << 20) | total;
        if (key == ohApplied) return;
        if (ohAnim != null) ohAnim.cancel();
        int prev = ohMode;
        ohApplied = key; ohMode = mode;
        final int kw = (int) (total * frac), free = total - kw, oldKw = ohKw;
        ohKw = mode == 0 ? 0 : kw;
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) kvView.getLayoutParams();
        if (mode == 0) {
            float[] pd = padsFor(0);
            int lm = Math.round(total * pd[0] / 100f), rm = Math.round(total * pd[1] / 100f);
            lp.width = ViewGroup.LayoutParams.MATCH_PARENT;
            lp.leftMargin = lm; lp.rightMargin = rm;
            lp.gravity = Gravity.BOTTOM;
        } else {
            lp.width = kw; lp.gravity = (mode == 2 ? Gravity.END : Gravity.START) | Gravity.TOP;
            if (side == null) {
                side = new SideBar(this, activeTheme());
                side.setMate(kvView);
                side.setListener(new SideBar.Listener() {
                    @Override public void onResizeOpen() { openResizer(); }
                    @Override public void onNormal() { restoreNormal(); }
                });
                root.addView(side, new FrameLayout.LayoutParams(free, ViewGroup.LayoutParams.MATCH_PARENT));
            }
            FrameLayout.LayoutParams sp = (FrameLayout.LayoutParams) side.getLayoutParams();
            sp.width = free; sp.gravity = (mode == 2 ? Gravity.START : Gravity.END) | Gravity.TOP;
            side.setLayoutParams(sp);
            side.setLeftSide(mode == 2);
            side.setVisibility(View.VISIBLE);
        }
        kvView.setLayoutParams(lp);
        kvView.animate().cancel(); kvView.setScaleX(1f); kvView.setTranslationX(0f);
        dropLayers();
        if (side != null) {
            side.animate().cancel(); side.setAlpha(1f); side.setTranslationX(0f);
            if (mode == 0 && !(animate && prev != 0)) side.setVisibility(View.GONE);
        }
        syncBg();
        if (prev == mode && mode != 0 && oldKw > 0 && oldKw != kw) {
            setOhWidth(oldKw, total);
            ohAnim = android.animation.ValueAnimator.ofInt(oldKw, kw);
            ohAnim.setDuration(200);
            ohAnim.setInterpolator(new DecelerateInterpolator(1.6f));
            final int tot = total;
            ohAnim.addUpdateListener(a -> { setOhWidth((Integer) a.getAnimatedValue(), tot); });
            ohAnim.start();
        }
        if (!animate || prev == mode) return;
        kvView.setLayerType(View.LAYER_TYPE_HARDWARE, null);
        if (side != null) side.setLayerType(View.LAYER_TYPE_HARDWARE, null);
        final float dist = free;
        ohAnimEnd = SystemClock.uptimeMillis() + 500;
        h.removeCallbacks(settleR);
        h.postDelayed(settleR, 560);
        DecelerateInterpolator dec = new DecelerateInterpolator(1.6f);
        if (prev == 0) {
            kvView.setPivotX(mode == 2 ? kw : 0f);
            kvView.setScaleX(1f / frac);
            kvView.animate().scaleX(1f).setDuration(340).setInterpolator(new OvershootInterpolator(0.8f)).start();
            side.setAlpha(0f); side.setTranslationX(mode == 2 ? -dist * 0.6f : dist * 0.6f);
            side.animate().alpha(1f).translationX(0f).setStartDelay(60).setDuration(300).setInterpolator(dec).start();
        } else if (mode == 0) {
            kvView.setPivotX(prev == 2 ? total : 0f);
            kvView.setScaleX(frac);
            kvView.animate().scaleX(1f).setDuration(280).setInterpolator(dec).start();
            if (side != null) {
                side.setVisibility(View.VISIBLE);
                side.animate().alpha(0f).translationX(prev == 2 ? -dist * 0.6f : dist * 0.6f).setDuration(200).withEndAction(() -> { if (ohMode == 0 && side != null) { side.setVisibility(View.GONE); side.setAlpha(1f); side.setTranslationX(0f); } }).start();
            }
        } else {
            kvView.setTranslationX(mode == 2 ? -dist : dist);
            kvView.animate().translationX(0f).setDuration(380).setInterpolator(new OvershootInterpolator(0.7f)).start();
            side.setTranslationX(mode == 2 ? dist : -dist);
            side.animate().translationX(0f).setDuration(380).setInterpolator(new OvershootInterpolator(0.7f)).start();
        }
    }

    private NumPad num;
    private boolean numOpen, numPref = true;
    private static final float NUM_FRAC = 0.72f;

    private boolean numFirst(Runnable r) {
        if (!numOpen) return false;
        hideNum(true);
        h.postDelayed(r, 300);
        return true;
    }

    @Override public void onNumPad() { if (numOpen) hideNum(true); else showNum(); }

    private boolean numTab;

    private void showNum() {
        boolean land = getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE;
        numTab = Ui.tablet(this);
        if (!numPref || root == null || kvView == null || oneHand != 0 || split || floating || (land && !numTab)) return;
        numOpen = true;
        int total = sw(), free = numTab ? total - (int) (total * NUM_FRAC) : (int) (total * 0.42f);
        kvView.animate().cancel();
        if (numTab) {
            FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) kvView.getLayoutParams();
            lp.width = total - free; lp.gravity = Gravity.START | Gravity.TOP;
            kvView.setLayoutParams(lp);
        }
        if (num == null) {
            num = new NumPad(this, activeTheme());
            num.setMate(kvView);
            num.setListener(new NumPad.Listener() {
                @Override public void onKey(String s) { onChar(s); }
                @Override public void onClose() { hideNum(true); }
            });
            root.addView(num, new FrameLayout.LayoutParams(free, ViewGroup.LayoutParams.MATCH_PARENT));
        }
        num.setTheme(activeTheme());
        num.themeChanged();
        num.setHapticFeedbackEnabled(cfg.getBoolean("haptic", true));
        num.animate().cancel();
        FrameLayout.LayoutParams np = (FrameLayout.LayoutParams) num.getLayoutParams();
        np.width = free; np.gravity = Gravity.END | Gravity.TOP;
        num.setLayoutParams(np);
        num.setVisibility(View.VISIBLE);
        kvView.setLayerType(View.LAYER_TYPE_HARDWARE, null);
        Runnable end = () -> dropLayers();
        if (numTab) {
            syncBg();
            kvView.setPivotX(0f); kvView.setScaleX(1f / NUM_FRAC);
            kvView.animate().scaleX(1f).setDuration(340).setInterpolator(new OvershootInterpolator(0.8f)).withEndAction(end).start();
        } else {
            kvView.animate().translationX(-free).setDuration(340).setInterpolator(new OvershootInterpolator(0.8f)).withEndAction(end).start();
        }
        num.setAlpha(0f); num.setTranslationX(free * 0.6f);
        num.animate().alpha(1f).translationX(0f).setStartDelay(60).setDuration(300).setInterpolator(new DecelerateInterpolator(1.6f)).start();
    }

    private void hideNum(boolean animate) {
        if (!numOpen) return;
        numOpen = false;
        if (kvView == null || num == null) return;
        kvView.animate().cancel(); num.animate().cancel();
        float dist = num.getWidth();
        if (numTab) {
            FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) kvView.getLayoutParams();
            lp.width = ViewGroup.LayoutParams.MATCH_PARENT; lp.gravity = -1;
            kvView.setLayoutParams(lp);
            syncBg();
        }
        if (!animate) { kvView.setScaleX(1f); kvView.setTranslationX(0f); num.setVisibility(View.GONE); num.setAlpha(1f); num.setTranslationX(0f); return; }
        if (numTab) {
            kvView.setPivotX(0f); kvView.setScaleX(NUM_FRAC);
            kvView.animate().scaleX(1f).setDuration(280).setInterpolator(new DecelerateInterpolator(1.6f)).start();
        } else {
            kvView.animate().translationX(0f).setDuration(280).setInterpolator(new DecelerateInterpolator(1.6f)).start();
        }
        num.animate().alpha(0f).translationX(dist * 0.6f).setStartDelay(0).setDuration(200).withEndAction(() -> {
            if (!numOpen && num != null) { num.setVisibility(View.GONE); num.setAlpha(1f); num.setTranslationX(0f); }
        }).start();
    }

    private void dropLayers() {
        if (kvView != null && kvView.getLayerType() != View.LAYER_TYPE_NONE) kvView.setLayerType(View.LAYER_TYPE_NONE, null);
        if (side != null && side.getLayerType() != View.LAYER_TYPE_NONE) side.setLayerType(View.LAYER_TYPE_NONE, null);
    }

    private final Runnable settleR = () -> { dropLayers(); repairOneHand(); };

    private void repairOneHand() {
        if (root == null || kv == null || kvView == null || SystemClock.uptimeMillis() <= ohAnimEnd) return;
        boolean land = getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE;
        int mode = (land && !Ui.tablet(this)) ? 0 : oneHand;
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) kvView.getLayoutParams();
        boolean wide = lp.width == ViewGroup.LayoutParams.MATCH_PARENT;
        if ((mode == 0) != wide || (mode != 0 && side == null)) { ohApplied = -1; applyOneHand(false); return; }
        if (kvView.getScaleX() != 1f || kvView.getTranslationX() != 0f) { kvView.setScaleX(1f); kvView.setTranslationX(0f); }
        if (mode != 0 && side != null && (side.getAlpha() != 1f || side.getTranslationX() != 0f || side.getVisibility() != View.VISIBLE)) {
            side.setAlpha(1f); side.setTranslationX(0f); side.setVisibility(View.VISIBLE);
        }
        if (mode == 0 && side != null) { root.removeView(side); side = null; }
    }

    private void settleOneHand(int mode) {
        if (kvView == null) return;
        kvView.setScaleX(1f); kvView.setTranslationX(0f);
        if (side == null) return;
        if (mode == 0) { root.removeView(side); side = null; return; }
        side.animate().cancel(); side.setAlpha(1f); side.setTranslationX(0f); side.setVisibility(View.VISIBLE);
    }

    private void syncModes() {
        long cs = cfg.getLong("mode_t", 0L);
        if (cs > state.getLong("mode_t", 0L)) {
            String oh = cfg.getString("onehand", "off");
            int m = "left".equals(oh) ? 1 : "right".equals(oh) ? 2 : 0;
            boolean sp = cfg.getBoolean("split", false);
            state.edit().putLong("mode_t", cs).apply();
            if (m != oneHand) setOneHandMode(m, false);
            if (sp != split) setSplitMode(sp, false);
            boolean fl = cfg.getBoolean("floating", false);
            if (fl != floating) setFloating(fl, false);
        }
        kv.setSplit(split);
        applyOneHand(false);
        repairOneHand();
        long cc = cfg.getLong("clip_clear", 0L);
        if (cc > state.getLong("clip_clear_done", 0L)) { wipeClips(); state.edit().putLong("clip_clear_done", cc).apply(); }
        else if (!cfg.getBoolean("clip_hist", true)) { if (clipFile().exists()) wipeClips(); }
        else if (clipsLoaded && clipStore.expire(nowMin(), clipTtl())) saveClips();
        else if (!clipsLoaded && clipFile().exists() && System.currentTimeMillis() - clipFile().lastModified() > clipTtl() * 60_000L) {
            if (cs().expire(nowMin(), clipTtl())) saveClips();
        }
    }

    private void showClips() {
        if (clipShown || root == null || kv == null) return;
        if (side != null) side.setVisibility(View.GONE);
        if (emojiShown) hideEmoji(false);
        if (clipPanel != null && clipH != kvView.getHeight()) { root.removeView(clipPanel); clipPanel = null; }
        if (clipPanel == null) {
            clipH = kvView.getHeight();
            clipPanel = new ClipView(this, activeTheme(), clipH);
            clipPanel.setBackdrop(bgView != null);
            clipPanel.setListener(new ClipView.Listener() {
                @Override public void onPaste(String t) {
                    InputConnection ic = getCurrentInputConnection();
                    if (ic != null) { resetFlags(); ic.commitText(t, 1); showUndo(t, true); }
                    if (cfg.getBoolean("clip_close", true)) hideClips(true);
                }
                @Override public void onAbc() { hideClips(true); }
                @Override public void onChanged() { saveClips(); }
                @Override public void onEnable() {
                    cfg.edit().putBoolean("clip_hist", true).apply();
                    if (clipPanel != null) clipPanel.open(cs(), true);
                }
                @Override public void onSearchMode(boolean on) {
                    if (on) enterSearchLayout();
                    else { clipSearchLayout = false; if (clipShown) applyClipLp(0f); }
                }
                @Override public void onCollapseSearch() { collapseSearchToKeyboard(); }
            });
            root.addView(clipPanel, clipPanelParams());
        }
        cs();
        collectClips(600);
        if (cs().expire(nowMin(), clipTtl())) saveClips();
        clipPanel.setHapticFeedbackEnabled(cfg.getBoolean("haptic", true));
        clipPanel.setSwipe(cfg.getBoolean("clip_swipe", true), !"r".equals(cfg.getString("clip_swipedir", "l")));
        clipPanel.open(clipStore, cfg.getBoolean("clip_hist", true));
        clipSearchLayout = false; applyClipLp(0f);
        float dy = 20 * dn();
        kvView.animate().cancel();
        Glide.in(clipPanel, dy);
        kv.cancelTouches();
        clipShown = true;
    }

    private FrameLayout.LayoutParams clipPanelParams() {
        FrameLayout.LayoutParams kp = kvView != null && kvView.getLayoutParams() instanceof FrameLayout.LayoutParams ? (FrameLayout.LayoutParams) kvView.getLayoutParams() : null;
        int w = ViewGroup.LayoutParams.MATCH_PARENT, gravity = Gravity.BOTTOM;
        if (kp != null && kp.width != ViewGroup.LayoutParams.MATCH_PARENT) {
            w = kp.width;
            int hg = kp.gravity & Gravity.HORIZONTAL_GRAVITY_MASK;
            if (hg == Gravity.START) hg = Gravity.LEFT;
            else if (hg == Gravity.END) hg = Gravity.RIGHT;
            if (hg != 0) gravity |= hg;
        }
        return new FrameLayout.LayoutParams(w, Math.max(1, clipH), gravity);
    }

    private void applyClipLp(float f) {
        if (clipPanel == null) return;
        ViewGroup.LayoutParams cur = clipPanel.getLayoutParams();
        FrameLayout.LayoutParams lp = cur instanceof FrameLayout.LayoutParams ? (FrameLayout.LayoutParams) cur : clipPanelParams();
        lp.height = Math.round(clipH * (1f - 0.42f * f));
        lp.bottomMargin = Math.round(clipH * f);
        clipPanel.setLayoutParams(lp);
    }

    private void enterSearchLayout() {
        if (clipSearchLayout || clipPanel == null || kvView == null) return;
        clipSearchLayout = true;
        applyClipLp(1f);
        Glide.in(clipPanel, 20 * dn());
    }

    private void collapseSearchToKeyboard() {
        if (!clipShown || clipPanel == null) return;
        if (side != null && oneHand != 0) side.setVisibility(View.VISIBLE);
        clipShown = false;
        clipSearchLayout = false;
        clipPanel.animate().cancel(); kvView.animate().cancel();
        if (kvView != null) { kvView.setVisibility(View.VISIBLE); kvView.setAlpha(1f); }
        float dy = 20 * dn();
        Glide.outSpring(clipPanel, dy, new Runnable() {
            @Override public void run() {
                if (!clipShown && clipPanel != null) {
                    clipPanel.resetSearch();
                    applyClipLp(0f);
                    clipPanel.setVisibility(View.GONE);
                }
            }
        });
    }

    private void hideClips(boolean animate) {
        if (!clipShown || clipPanel == null) return;
        if (side != null && oneHand != 0) side.setVisibility(View.VISIBLE);
        clipSearchLayout = false;
        clipShown = false;
        clipPanel.resetSearch();
        clipPanel.animate().cancel(); kvView.animate().cancel();
        if (kvView != null) { kvView.setVisibility(View.VISIBLE); kvView.setAlpha(1f); }
        if (!animate) { applyClipLp(0f); clipPanel.setVisibility(View.GONE); return; }
        float dy = 20 * dn();
        Glide.out(clipPanel, dy, new Runnable() {
            @Override public void run() {
                if (!clipShown && clipPanel != null) {
                    clipPanel.setVisibility(View.GONE);
                    applyClipLp(0f);
                }
            }
        });
    }

    private void observe(CharSequence before, String low) {
        if (noLearn) return;
        int k = kindOf(low);
        learner.bump(low, k);
        lastFin = low; lastFinAt = SystemClock.uptimeMillis(); delSince = 0;
        if (before == null || !pairable(k, low)) return;
        String pv = Learner.prevWord(before, before.length(), 32);
        if (pv != null && (pv.isEmpty() || pairable(-1, pv))) learner.pair(pv, low);
        learnTriple(Learner.twoBack(before, before.length(), 32), low);
    }

    private String lastFin;
    private long lastFinAt;
    private int delSince;

    private boolean pairable(int kind, String w) {
        if (kind == 0 || kind == 3 || learner.known(w)) return true;
        if (kind >= 0) return false;
        Lexicon lx = lay.own() ? Lexicon.peek(lay.id) : null;
        return lx == null || lx.contains(w);
    }

    private int kindOf(String w) {
        final Lexicon lx = lay.own() ? Lexicon.peek(lay.id) : null;
        if (addrField || lx == null) return 3;
        if (!ownPruned) { ownPruned = true; learner.pruneOwn(new Learner.Has() { @Override public boolean has(String x) { return lx.contains(x) || (x.length() >= 6 && rejN(x) < 2 && lx.split(x, 90, 6) != null); } }); }
        if (lx.contains(w)) return 0;
        if (lx.n < 15000 || w.length() < 3) return 1;
        if (w.length() >= 6 && rejN(w) < 2 && lx.split(w, 90, 6) != null) return 5;
        int odd = lx.unseenTriples(w);
        if (odd >= 2) return 5;
        boolean[] cut = new boolean[1];
        String c = w.equals(lastCorrFor) ? lastCorr : lx.correct(w, 8_000_000L, cut);
        if (cut[0]) return 5;
        return c != null || odd == 1 ? 2 : 1;
    }

    private String tailOf(InputConnection ic) {
        if (!tapSel || curSs != curSe) return "";
        CharSequence a = after(ic, 24);
        int n = 0;
        if (a != null) while (n < a.length() && Learner.wordChar(a.charAt(n))) n++;
        return n == 0 ? "" : a.subSequence(0, n).toString();
    }

    private void spellRefresh(InputConnection ic) {
        CharSequence b = tb(ic, 32);
        int e = b == null ? 0 : b.length(), st = e;
        while (st > 0 && Learner.wordChar(b.charAt(st - 1))) st--;
        String tl = tailOf(ic);
        tailLen = tl.length();
        prefix = (b == null ? "" : b.subSequence(st, e).toString()) + tl;
        for (int i = 0; i < 3; i++) { shown[i] = null; commit[i] = null; }
        kv.setSuggestions(null, null, null);
        if (prefix.length() < 2) return;
        if (spell == null) spell = new SysSpell();
        spell.ask(this, lay.tag, prefix, new SysSpell.Cb() {
            @Override public void got(final String word, final String[] sug) {
                h.post(() -> {
                        if (kv == null || !word.equals(prefix)) return;
                        boolean up = Character.isUpperCase(word.charAt(0));
                        for (int i = 0; i < 3; i++) { String w = i < sug.length ? sug[i] : null; shown[i] = w == null ? null : (up ? cap(w) : w); commit[i] = shown[i]; }
                        kv.setSuggestions(shown[0], shown[1], shown[2]);
                    });
            }
        });
    }

    private void applyImport() {
        File f = new File(getFilesDir(), "import.json");
        if (!f.exists()) return;
        boolean keep = false;
        try {
            byte[] b = Vault.readFile(f);
            if (b == Vault.LOCKED) return;
            if (b == null) { f.delete(); return; }
            JSONObject o = new JSONObject(new String(b, "UTF-8"));
            JSONObject l = o.optJSONObject("learn");
            String c = o.has("clips") && !o.isNull("clips") ? o.getString("clips") : null;
            if ((l != null && learnLocked) || (c != null && cs().locked)) return;
            if (l != null) {
                learner.clear();
                learner.loadUser(l.optString("user_words", ""));
                learner.loadWords(l.optString("learned", ""));
                learner.loadPairs(l.optString("pairs", ""));
                learner.loadOwn(l.has("own") ? l.optString("own", "") : null);
                learner.markAllDirty();
                try { LearnStore.write(learnFile(), learner.snapshot(), Vault.nextSeq()); }
                catch (IOException | RuntimeException e) { learner.markAllDirty(); keep = true; }
            }
            if (c != null) {
                ClipStore store = cs();
                store.load(c);
                store.touchAll(nowMin());
                h.removeCallbacks(saveClipsR);
                try { ClipStore.write(clipFile(), store.snapshot(), Vault.nextSeq()); clipsDirty = false; }
                catch (IOException | RuntimeException e) { clipsDirty = true; keep = true; }
            }
        } catch (IOException | JSONException | RuntimeException ignored) { }
        if (!keep) f.delete();
    }

    private File learnFile() { return new File(getFilesDir(), LearnStore.FILE); }

    private boolean learnFirst;
    private long learnRetryAt;

    private void loadLearned() {
        if (!learnFile().exists()) { applyLearned(null, true); return; }
        learnLocked = true;
        learnFirst = true;
        learnLd.start("lb-learn");
    }

    private void collectLearn(long waitMs) {
        if (!learnLd.done(waitMs)) return;
        String[] v = learnLd.res;
        learnLd.res = null;
        boolean first = learnFirst;
        learnFirst = false;
        if (learnLd.loadGen == learnLd.gen) applyLearned(v, first);
    }

    private void applyLearned(String[] v, boolean first) {
        if (v == LearnStore.LOCKED) {
            learnLocked = true;
            if (learnTries < 1000) learnTries++;
            learnRetryAt = SystemClock.uptimeMillis() + Math.min(60_000L, 1500L * learnTries);
            return;
        }
        learnTries = 0;
        if (first) {
            boolean legacy = false;
            if (v == null) {
                legacy = state.contains("learned") || state.contains("pairs") || state.contains("user_words");
                v = legacy ? new String[]{state.getString("learned", ""), state.getString("pairs", ""), state.getString("user_words", ""), state.getString("own", null)}
                           : new String[]{"", "", "", ""};
            }
            learner.loadUser(v[2]); learner.loadWords(v[0]); learner.loadPairs(v[1]); learner.loadOwn(v[3]);
            learnLocked = false;
            if (legacy) {
                learner.markAllDirty();
                if (saveLearnedNow()) state.edit().remove("learned").remove("pairs").remove("user_words").remove("own").apply();
            }
            return;
        }
        learnLocked = false;
        if (v != null) { learner.loadUser(v[2]); learner.loadWords(v[0]); learner.loadPairs(v[1]); learner.loadOwn(v[3]); }
        learner.markAllDirty();
    }

    private boolean saveLearnedNow() {
        if (learnLocked || !learner.isDirty()) return true;
        try { LearnStore.write(learnFile(), learner.snapshot(), Vault.nextSeq()); return true; }
        catch (IOException | RuntimeException e) { learner.markAllDirty(); return false; }
    }

    private void saveLearned() {
        if (learnLocked || !learner.isDirty()) return;
        final String[] snap = learner.snapshot();
        final long q = Vault.nextSeq();
        final File f = learnFile();
        bg().post(() -> {
            try { LearnStore.write(f, snap, q); }
            catch (IOException | RuntimeException e) { h.post(() -> { learner.markAllDirty(); }); }
        });
    }

    private static void dropGifCache(final android.content.Context app) {
        new Thread(() -> {
            try {
                java.io.File dir = new java.io.File(app.getCacheDir(), "gifs");
                java.io.File[] all = dir.listFiles();
                if (all != null) for (java.io.File f : all) f.delete();
                dir.delete();
            } catch (RuntimeException ignored) { }
        }).start();
    }

    private void pickGif(android.net.Uri u) {
        InputConnection ic = getCurrentInputConnection();
        if (ic == null) return;
        String type = getContentResolver().getType(u);
        boolean video = type != null && type.startsWith("video/");
        if (Pics.accepts(ei, video ? type : "image/gif")) { Pics.commit(this, ic, u); return; }
        if (video && ei != null && ei.packageName != null) try {
            Intent send = new Intent(Intent.ACTION_SEND).setType(type).setPackage(ei.packageName)
                    .putExtra(Intent.EXTRA_STREAM, u).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_GRANT_READ_URI_PERMISSION);
            send.setClipData(android.content.ClipData.newRawUri("", u));
            startActivity(send);
            return;
        } catch (RuntimeException ignored) { }
        android.widget.Toast.makeText(this, L10n.t(video ? "Это приложение не принимает видео с клавиатуры" : "Это поле не принимает GIF"), android.widget.Toast.LENGTH_SHORT).show();
    }

    private void showEmoji() {
        if (emojiShown || root == null || kv == null) return;
        if (emoji != null && emojiH != kvView.getHeight()) { root.removeView(emoji); emoji = null; }
        if (emoji == null) {
            emojiH = kvView.getHeight();
            emoji = new EmojiView(this, activeTheme(), emojiH);
            emoji.setBackdrop(bgView != null);
            emoji.setListener(new EmojiView.Listener() {
                @Override public void onEmoji(String e) { pickEmoji(e); }
                @Override public void onBack() { MysticLightIme.this.onBack(); }
                @Override public void onAbc() { hideEmoji(true); }
                @Override public void onSearch(boolean on) { setEmojiSearch(on, true); }
                @Override public void onGif(android.net.Uri u) { pickGif(u); }
                @Override public void onTab(boolean gif) { state.edit().putBoolean("gif_last", gif).apply(); }
                @Override public void onRemove(String e) {
                    StringBuilder sb = new StringBuilder();
                    for (String t : state.getString("recent", "").trim().split("\\s+")) if (!t.isEmpty() && !t.equals(e)) sb.append(sb.length() > 0 ? " " : "").append(t);
                    state.edit().putString("recent", sb.toString()).apply();
                    emoji.setRecent(sb.toString());
                }
            });
            root.addView(emoji, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        }
        emoji.setHapticFeedbackEnabled(cfg.getBoolean("haptic", true));
        String start = cfg.getString("gif_start", "e");
        emoji.open(state.getString("recent", ""), "g".equals(start) || ("l".equals(start) && state.getBoolean("gif_last", false)), cfg.getString("gif_dir", null));
        float dy = 20 * dn();
        emoji.animate().cancel(); kvView.animate().cancel();
        emoji.setVisibility(View.VISIBLE); emoji.setAlpha(0f); emoji.setTranslationY(dy);
        emoji.animate().alpha(1f).translationY(0f).setDuration(220).setInterpolator(new DecelerateInterpolator()).start();
        kv.cancelTouches();
        kvView.animate().alpha(0f).setDuration(150).withEndAction(() -> { if (emojiShown) kvView.setVisibility(View.INVISIBLE); }).start();
        emojiShown = true;
    }

    private boolean numRowOn;

    private boolean stripOn() { return showWords && (npadNow == 0 || (smsShown && !pwdField)); }

    private void applyShowWords() { kv.setShowWords(stripOn() || (emojiSearch && kv.digitBand() == null)); }

    private void setEmojiSearch(boolean on, boolean animate) {
        if (emoji == null || kvView == null || emojiSearch == on) return;
        emojiSearch = on;
        emoji.setSearch(on);
        applyShowWords();
        emoji.animate().cancel(); kvView.animate().cancel();
        if (on) {
            kv.setToolsOpen(false);
            int[] band = !stripOn() ? kv.digitBand() : null;
            int[] st = kv.strip();
            FrameLayout.LayoutParams bl = (FrameLayout.LayoutParams) kvView.getLayoutParams();
            FrameLayout.LayoutParams el = new FrameLayout.LayoutParams(bl.width, band != null ? band[1] - band[0] : st[2]);
            el.gravity = (bl.gravity == -1 ? Gravity.START : bl.gravity) | Gravity.TOP;
            if (band != null) el.topMargin = band[0];
            emoji.setLayoutParams(el);
            kv.setBareDigits(band != null);
            kv.setBare(true);
            kvView.setVisibility(View.VISIBLE);
        } else {
            emoji.setLayoutParams(new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            kv.setBare(false);
            kv.setBareDigits(false);
        }
        if (autofill != null) autofill.setHidden(on || toolsOn);
        if (!animate) return;
        DecelerateInterpolator di = new DecelerateInterpolator(1.6f);
        if (on) {
            kvView.setAlpha(0f);
            kvView.animate().alpha(1f).setDuration(160).setInterpolator(di).start();
        } else {
            kvView.animate().alpha(0f).setDuration(150).withEndAction(() -> { if (emojiShown && !emojiSearch) kvView.setVisibility(View.INVISIBLE); }).start();
        }
    }

    private void hideEmoji(boolean animate) {
        if (!emojiShown || emoji == null) return;
        if (emojiSearch) setEmojiSearch(false, false);
        emojiShown = false;
        emoji.releaseGifs();
        emoji.animate().cancel(); kvView.animate().cancel();
        kvView.setVisibility(View.VISIBLE);
        if (!animate) { emoji.setVisibility(View.GONE); kvView.setAlpha(1f); return; }
        float dy = 20 * dn();
        kvView.setAlpha(0f);
        kvView.animate().alpha(1f).setDuration(200).start();
        emoji.animate().alpha(0f).translationY(dy).setDuration(170).withEndAction(() -> { if (!emojiShown) emoji.setVisibility(View.GONE); }).start();
    }

    private void pickEmoji(String e) {
        InputConnection ic = getCurrentInputConnection();
        if (ic == null) return;
        resetFlags();
        ic.commitText(e, 1);
        StringBuilder sb = new StringBuilder(e);
        String old = state.getString("recent", "");
        int n = 1;
        if (!old.isEmpty()) {
            for (String o : old.split(" ")) {
                if (o.equals(e) || n >= 24) continue;
                sb.append(' ').append(o); n++;
            }
        }
        state.edit().putString("recent", sb.toString()).apply();
        schedule();
    }

    @Override public void onSuggest(int i) { if (emojiSearch) return; typed(); try { onSuggestImpl(i); } catch (RuntimeException e) { Diag.save(this, e); } }

    private void onSuggestImpl(int i) {
        if (voiceLive) endVoiceLive(null);
        if ((!suggestOn && !(fieldOk && !lay.own())) || i < 0 || i > 2 || commit[i] == null) return;
        InputConnection ic = getCurrentInputConnection();
        String t = commit[i];
        if (ic == null || t == null || t.isEmpty()) return;
        if (swipeAlt) { ic.deleteSurroundingText(swipeLen, 0); swipeAlt = false; }
        else if (!prefix.isEmpty()) {
            ic.deleteSurroundingText(prefix.length() - tailLen, tailLen);
            if (t.equalsIgnoreCase(prefix) || (i == 0 && t.equals(prefix))) learn(prefix.toLowerCase(Locale.ROOT));
        }
        observe(tb(ic, 32), t.toLowerCase(Locale.ROOT));
        String lw = t.toLowerCase(Locale.ROOT);
        Lexicon lx = lay.own() ? Lexicon.peek(lay.id) : null;
        if (lx != null && !lx.contains(lw)) learn(lw);
        String lead = "";
        if (autoSpace && prefix.isEmpty()) {
            CharSequence pc = tb(ic, 1);
            if (pc != null && pc.length() == 1 && PUNCT.indexOf(pc.charAt(0)) >= 0) lead = " ";
        }
        ic.commitText(lead + (tailLen > 0 ? t : t + " "), 1);
        afterPunct = 0; acArmed = false; trailAutoSpace = tailLen == 0; clearWord(); capsNeed = true;
        shiftManual = false;
        schedule();
    }

    private String enterLabel() {
        if (ei == null || (ei.imeOptions & EditorInfo.IME_FLAG_NO_ENTER_ACTION) != 0) return null;
        return (ei.imeOptions & EditorInfo.IME_MASK_ACTION) == EditorInfo.IME_ACTION_SEARCH ? L10n.t("Найти") : null;
    }

    private void schedule() {
        h.removeCallbacks(refreshR);
        h.post(refreshR);
    }

    private void refresh() {
        try { refreshImpl(); } catch (RuntimeException e) { Diag.save(this, e); }
    }

    private void refreshImpl() {
        InputConnection ic = getCurrentInputConnection();
        if (ic == null || kv == null || !isInputViewShown()) return;

        if (autoCaps && capsNeed && ei != null && shift != LOCK && !shiftManual && !slow()) {
            capsNeed = false;
            int ns = ic.getCursorCapsMode(ei.inputType) != 0 ? ON : OFF;
            if (ns != shift) { shift = ns; kv.setShift(ns); }
        }
        kv.setEnterLabel(enterLabel());
        if (listening) return;
        if (!showWords) { setChip(null); kv.setSuggestions(null, null, null); return; }
        boolean imgNow = imgUri != null && !pwdField;
        boolean clipNow = (clipText != null && chipOk()) || imgNow;
        String chipTxt = imgNow ? imgLabel : (clipNow ? preview(clipText) : null);
        kv.setClipImage(imgNow ? imgThumb : null);
        if (swipeAlt) { setChip(null); kv.setSuggestions(shown[0], shown[1], shown[2]); return; }
        if (!suggestOn) { setChip(chipTxt); if (fieldOk && !noLearn && !lay.own()) spellRefresh(ic); else kv.setSuggestions(null, null, null); return; }

        CharSequence b = tb(ic, 32);
        if ((b == null || b.length() == 0) && wordBuf.length() > 0) {
            prefix = wordBuf.toString();
        } else {
            int e = b == null ? 0 : b.length(), s = e;
            while (s > 0 && Learner.wordChar(b.charAt(s - 1))) s--;
            prefix = b == null ? "" : b.subSequence(s, e).toString();
        }
        String tl = tailOf(ic);
        tailLen = tl.length();
        prefix += tl;

        setChip(clipNow && prefix.isEmpty() ? chipTxt : null);
        for (int i = 0; i < 3; i++) { shown[i] = null; commit[i] = null; }
        final String pvw = b == null ? null : Learner.prevWord(b, b.length(), 32);
        final int bl = prefix.length() - tailLen;
        final String pvp = b == null || b.length() < bl ? null : Learner.prevWord(b, b.length() - bl, 32);
        swipe.setPrev(pvw);
        if (prefix.isEmpty()) {

            int n = 0;
            String pv = pvw;
            String two = b == null ? null : Learner.twoBack(b, b.length(), 32);
            if (two != null) n = learner.next(two, nxt, 0);
            if (pv != null) n = learner.next(pv, nxt, n);
            n = unban(nxt, learner.frequent(nxt, n, 3));
            boolean latin = lay.id.equals("en") || lay.id.equals("hinglish");
            String[] d = latin ? DEF_EN : new String[0];
            for (int i = 0; n < 3 && i < d.length; i++) {
                boolean dup = false;
                for (int j = 0; j < n; j++) if (nxt[j].equals(d[i])) dup = true;
                if (!dup && !banned(d[i])) nxt[n++] = d[i];
            }
            for (int i = 0; i < 3; i++) {
                String w = shift != OFF ? cap(nxt[i]) : (latin && nxt[i].equals("i") ? "I" : nxt[i]);
                shown[i] = w; commit[i] = w;
            }
        } else {
            Lexicon lex = Lexicon.peek(lay.id);
            String low = prefix.toLowerCase(Locale.ROOT);
            int n = 0;
            if (lex != null) {
                int m = unban(cand, lex.suggest(low, cand));
                for (int i = 0; i < m; i++) candS[i] = i * 0.08f - ctxBonus(pvp, cand[i]);
                n = Math.min(3, m);
                for (int i = 0; i < n; i++) {
                    int bi = i;
                    for (int j = i + 1; j < m; j++) if (candS[j] < candS[bi]) bi = j;
                    String tw = cand[bi];
                    float ts = candS[bi];
                    cand[bi] = cand[i]; candS[bi] = candS[i];
                    cand[i] = tw; candS[i] = ts;
                    match[i] = tw;
                }
            }
            String pb = learner.best(low);
            if (pb != null && banned(pb)) pb = null;
            if (pb != null && !(n > 0 && pb.equals(match[0])) && !(n > 1 && pb.equals(match[1]))) {
                match[2] = match[1]; match[1] = match[0]; match[0] = pb; n = Math.min(3, n + 1);
            }
            String corr = null;
            if (acOn && lex != null && lex.n >= 15000 && prefix.length() >= 3 && !learner.known(low)) {
                if (low.equals(lastCorrFor)) corr = lastCorr;
                else askCorrect(lex, low, tt.matches(low) ? tt.copy() : null, ctxFor(pvp));
            }
            String quoted = "\u201C" + prefix + "\u201D";
            shown[0] = quoted; commit[0] = prefix;
            if (corr != null) {
                shown[1] = commit[1] = caseLike(corr);
                if (n > 0) shown[2] = commit[2] = caseLike(match[0]);
            } else if (n > 0) {
                shown[1] = commit[1] = caseLike(match[0]);
                if (n > 1) shown[2] = commit[2] = caseLike(match[1]);
            } else {
                shown[0] = null; commit[0] = null;
                shown[1] = quoted; commit[1] = prefix;
                if (lex != null && lex.n >= 15000 && prefix.length() >= 5 && !learner.known(low)) {
                    String sp = lex.split(low);
                    if (sp != null) { shown[2] = commit[2] = caseLike(sp); }
                }
            }
        }
        kv.setSuggestions(shown[0], shown[1], shown[2]);
    }

    private void askCorrect(final Lexicon lex, final String low, final Touch snap, final Lexicon.Ctx cx) {
        if (corrJob != null) bg().removeCallbacks(corrJob);
        corrJob = () -> {
                final String[] both = new String[2];
                final boolean[] cut = new boolean[1];
                lex.correctBoth(low, 150_000_000L, snap, cx, cut, both);
                h.post(() -> {
                        if (lex != Lexicon.peek(lay.id)) return;
                        lastCorrFor = low; lastCorr = both[0]; lastAuto = both[1]; lastAutoOk = !cut[0];
                        if (low.equals(prefix.toLowerCase(Locale.ROOT))) schedule();
                    });
            };
        bg().postDelayed(corrJob, 70);
    }

    private final String[] cand = new String[6];
    private final float[] candS = new float[6];

    private float ctxBonus(String pv, String w) {
        float b = 0f;
        int pc = learner.pairCount(pv, w);
        if (pc >= 2) b += Math.min(0.2f, 0.05f * (float) (Math.log(pc) / Math.log(2) + 1d));
        int c = learner.count(w);
        if (c > 0) b += Math.min(0.15f, 0.03f * (float) (Math.log(1 + c) / Math.log(2)));
        return b;
    }

    private Lexicon.Ctx ctxFor(final String pv) {
        return new Lexicon.Ctx() {
            @Override public float bonus(String w) { return ctxBonus(pv, w); }
            @Override public int own(String[] w, int[] cnt) { return learner.own(w, cnt); }
        };
    }

    private Handler bg() {
        if (corrH == null) {
            corrThread = new HandlerThread("lb-bg", android.os.Process.THREAD_PRIORITY_BACKGROUND);
            corrThread.start();
            corrH = new Handler(corrThread.getLooper());
        }
        return corrH;
    }

    private void stopCorr() {
        soundsLoading = false;
        if (corrThread != null) { corrThread.quitSafely(); corrThread = null; corrH = null; corrJob = null; }
    }

    private static String cap(String w) {
        return w.isEmpty() ? w : w.substring(0, 1).toUpperCase(Locale.ROOT) + w.substring(1);
    }

    private String caseLike(String w) {
        if (prefix.length() > 1 && prefix.equals(prefix.toUpperCase(Locale.ROOT))) return w.toUpperCase(Locale.ROOT);
        if (Character.isUpperCase(prefix.charAt(0))) return cap(w);
        return w;
    }
}
