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
import android.view.inputmethod.InputMethodInfo;
import android.view.inputmethod.InputMethodManager;
import android.view.inputmethod.InputMethodSubtype;
import android.widget.FrameLayout;
import android.widget.PopupWindow;
import android.widget.LinearLayout;
import android.widget.Toast;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Locale;
import org.json.JSONException;
import org.json.JSONObject;

public final class MysticLightIme extends InputMethodService implements KeyboardView.Listener {

    private static final int OFF = 0, ON = 1, LOCK = 2;
    private static final String[] DEF_EN = {"i", "hello", "how", "the", "not", "yes"};
    private static final String SENTENCE_END = ".!?", PUNCT = ".,!?;:";
    private static final long CLIP_TTL = 60_000L, FOREGROUND_CLIP_TTL = 3_000L;

    private Board kv;
    private View kvView;
    private boolean material;
    private final Theme gtheme = new Theme();
    private FrameLayout root;
    private EmojiView emoji;
    private ClipView clipPanel;
    private boolean clipSearchLayout;
    private boolean clipShown;
    private int clipH;
    private long ohApplied = -1;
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
    private int oneHand;
    private boolean split;
    private static final int RAIL_DP = 52;

    /** Largest share of the screen the one-handed keyboard may take: everything except the slim rail. */
    private float oneHandFrac() {
        int total = Math.max(1, getResources().getDisplayMetrics().widthPixels);
        return Math.max(0.5f, 1f - RAIL_DP * getResources().getDisplayMetrics().density / total);
    }
    private ResizeOverlay resizer;
    private float dragL, dragR, dragPctH, dragTotalW = 1f, dragPad;
    private final ResizeMath.HeightFn heightFn = new ResizeMath.HeightFn() {
        @Override public float at(float scale, int padDp) { return kv == null ? 0f : kv.heightFor(scale, padDp); }
    };
    /** The keyboard's total height in px while the resize tool is open. The top handle changes it, the bottom handle does not. */
    private float dragH;
    private boolean dragWidthChanged, dragHeightChanged, dragPadChanged, resizeDirty, framePending, frameWidth;
    private android.animation.ValueAnimator resizeAnim;
    private boolean autoPair;
    /** Extra height reserved above the keyboard while the resize tool is open, so the window never resizes under the drag. */
    private int resizeHeadroomPx;
    private final StringBuilder pairClose = new StringBuilder();
    /** What the board shows while a handle is dragged: it chases the finger's target with a spring, so it glides. */
    private final float[] dragShow = new float[4], dragVel = new float[4];
    private long lastFrameMs;

    private final Runnable frameRun = new Runnable() {
        @Override public void run() {
            framePending = false;
            if (kv == null) return;
            long now = SystemClock.uptimeMillis();
            float dt = lastFrameMs == 0L ? 16f : now - lastFrameMs;
            lastFrameMs = now;
            float[] tgt = {dragPctH, dragPad, dragL, dragR};
            boolean settled = true;
            for (int i = 0; i < 4; i++) if (!Glide.chase(dragShow, dragVel, i, tgt[i], dt)) settled = false;
            applyShown();
            if (settled) {
                lastFrameMs = 0L;
                if (commitPending) { commitPending = false; ohApplied = -1; applyOneHand(false); }
            } else requestFrame(false);
        }
    };

    private void snapShown() {
        dragShow[0] = dragPctH; dragShow[1] = dragPad; dragShow[2] = dragL; dragShow[3] = dragR;
        dragVel[0] = dragVel[1] = dragVel[2] = dragVel[3] = 0f;
        lastFrameMs = 0L;
    }

    /** Puts the displayed size on the board, the rail and the resize layer. */
    private void applyShown() {
        if (kv == null) return;
        kv.setHeightScale(dragShow[0] / 100f * Ui.heightMul(this));
        kv.setBottomPad(Math.round(dragShow[1]));
        applyPads(dragShow[2], dragShow[3]);
        // The window is a fixed size now, so siblings are not re-measured on their own. Do it explicitly.
        if (side != null) side.requestLayout();
        if (resizer != null) {
            resizer.setBottomInset(Math.round(dragShow[1]) * getResources().getDisplayMetrics().density);
            resizer.requestLayout();
            resizer.invalidate();
        }
    }

    private void syncBg() {
        if (bgView == null || kvView == null) return;
        FrameLayout.LayoutParams k = (FrameLayout.LayoutParams) kvView.getLayoutParams(), b = (FrameLayout.LayoutParams) bgView.getLayoutParams();
        if (b.width == k.width && b.gravity == k.gravity) return;
        b.width = k.width;
        b.gravity = k.gravity;
        bgView.setLayoutParams(b);
    }

    private void applyBg() {
        long ts = bootLocked || holder == null ? 0L : cfg.getLong("bg_ts", 0L);
        java.io.File f = new java.io.File(getFilesDir(), "bg.jpg");
        if (ts == 0L || !f.exists()) {
            if (bgView != null) { ((FrameLayout) holder).removeView(bgView); bgView = null; bgLoaded = 0L; }
            backdrop(false);
            navFill.setBackgroundColor(activeTheme().panelBot);
            return;
        }
        if (bgView == null) {
            bgView = new android.widget.ImageView(this);
            bgView.setScaleType(android.widget.ImageView.ScaleType.CENTER_CROP);
            bgView.setClipToOutline(true);
            bgView.setOutlineProvider(new android.view.ViewOutlineProvider() {
                @Override public void getOutline(View v, android.graphics.Outline o) {
                    float r = Ui.panelR * dn();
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
            float r = cfg.getInt("bg_blur", material ? 0 : 8) * dn();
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

    @Override public void onSuggestLong(int i) {
        if (emojiSearch || i < 0 || i > 2 || commit[i] == null || ban.size() >= 500 || (clipText != null && prefix.isEmpty())) return;
        String w = commit[i].toLowerCase(Locale.ROOT).trim();
        if (w.isEmpty() || w.indexOf(' ') >= 0) return;
        ban.add(w);
        learner.forget(w);
        lastCorrFor = lastCorr = null;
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
        inputRoot.setLayoutParams(floating ? new FrameLayout.LayoutParams(fw(), ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL) : new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        final float s = floating ? fs() : 1f;
        inputRoot.setScaleX(s);
        inputRoot.setScaleY(s);
        inputRoot.setAlpha(1f);
        if (floating) moveFloat(state.getFloat("flx", 0f), state.getFloat("fly", 0f));
        else { inputRoot.setTranslationX(0f); inputRoot.setTranslationY(0f); }
        if (blur != null) blur.setWanted(!floating && cfg.getBoolean("blur", !material), cfg.getInt("blurDp", 20));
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
    private final Runnable trimR = () -> { trimMemory(); };
    private SwipeDecoder swipe;
    private Blur blur;
    private ClipboardManager cm;
    private final Theme theme = new Theme();
    private final Handler h = new Handler(Looper.getMainLooper());
    private static volatile MysticLightIme live;

    private final Runnable refreshR = () -> { refresh(); };
    private boolean suggestOn, acOn, autoSpace, clipOk, fieldOk = true;
    private Layouts.L lay = Layouts.EN;
    private String layVar = "auto";
    private boolean telexPref = true;
    private final Runnable scheduleR = () -> { schedule(); };
    private String curPkg, appsRaw = "";

    // App shortcuts in the suggestion strip.
    private boolean appStripOn, appsTyped;
    private int appShowRetries;
    private String[] appPkg = new String[0], appLbl = new String[0];
    private float[] appFrac = new float[0];
    private android.graphics.Bitmap[] appIco = new android.graphics.Bitmap[0];
    private android.graphics.Bitmap[] appIcoCache = new android.graphics.Bitmap[0];
    private final Runnable appShow = new Runnable() { @Override public void run() { showApps(); } };
    private final java.util.HashMap<String, String[]> appsMap = new java.util.HashMap<>();
    private android.net.Uri imgUri;
    private android.net.Uri shotDone;
    {
        state = getSharedPreferences("lbs", MODE_PRIVATE);
        if (state.contains("sms_code")) state.edit().remove("sms_code").remove("sms_time").apply();
        Ui.migrateGlobal(getSharedPreferences("lb", MODE_PRIVATE));
        cfg = settingsPrefs();
        Layouts.L sl = Layouts.byLang(state.getString("lay", null));
        if (sl == null) sl = Layouts.EN;
        lay = sl;
        oneHand = state.getInt("onehand", 0);
        split = state.getBoolean("split", false);
    floating = state.getBoolean("floating", false);
        if (bootLocked) learnLocked = true; else loadLearned();
        if (!bootLocked) AutoBackup.maybeRun(this, cfg, state);
        swipe = new SwipeDecoder();
        swipe.setLearner(learner);
        emoji = null; emojiShown = false; emojiSearch = false; clipPanel = null; clipShown = false; side = null; num = null; numOpen = false; ohApplied = -1; ohMode = 0; autofill = null; bgView = null; bgLoaded = 0L;
    }
        if (r == null || fill == null || Build.VERSION.SDK_INT < 35 || r.getHeight() <= 0) return;
        int pp = cfg.getInt("panelPct", Ui.defPanelPct(material)), kp = cfg.getInt("keyPct", 100);
        if (material) { gtheme.setMaterial(this, darkNow, schemeNow(), colorOf(0), colorOf(1), colorOf(2), colorOf(3), pp, kp); changed = true; }