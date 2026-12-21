package com.mysticlight.keyboard;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.Manifest;
import android.content.ComponentName;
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
import java.util.HashMap;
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

    private Thread clipLoader;
    private ClipStore clipLoaded;
    private int clipGen, clipLoadGen;
    private boolean clipMigrate;

    private ClipStore cs() {
        if (!clipsLoaded) {
            clipsLoaded = true;
            clipStore.locked = true;
            String oldClips = state.getString("clips", null);
            if (oldClips != null) { clipStore.load(oldClips); clipMigrate = true; state.edit().remove("clips").apply(); }
            startClipLoad();
        } else {
            collectClips(0);
            if (clipStore.locked && clipLoader == null && SystemClock.uptimeMillis() >= lockRetryAt) startClipLoad();
        }
        return clipStore;
    }

    private void startClipLoad() {
        if (clipLoader != null) return;
        final File f = clipFile();
        final ClipStore o = new ClipStore();
        clipLoaded = o; clipLoadGen = clipGen;
        Thread t = new Thread(new Runnable() { @Override public void run() {
            try { o.loadFrom(f); } catch (RuntimeException e) { o.locked = true; }
        } }, "lb-clips");
        t.setPriority(Thread.MIN_PRIORITY);
        clipLoader = t;
        t.start();
    }

    private void collectClips(long waitMs) {
        Thread t = clipLoader;
        if (t == null) return;
        if (t.isAlive()) {
            if (waitMs <= 0) return;
            try { t.join(waitMs); } catch (InterruptedException e) { Thread.currentThread().interrupt(); return; }
            if (t.isAlive()) return;
        }
        clipLoader = null;
        ClipStore o = clipLoaded; clipLoaded = null;
        if (o == null || clipLoadGen != clipGen) return;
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
    /** Width of the slim rail beside a one-handed keyboard, in dp. */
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
    /** A width change was saved while the board was still gliding; the layout is fixed up once it arrives. */
    private boolean commitPending;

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

    private SharedPreferences cfg, state;
    private final Runnable trimR = new Runnable() { @Override public void run() { trimMemory(); } };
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

    /** Voice permission came back while the keyboard is already on screen: start listening now. */
    static void pokeVoice() {
        MysticLightIme s = live;
        if (s == null) return;
        s.h.removeCallbacks(s.startListenR);
        s.h.postDelayed(s.startListenR, 500);
    }
    private final Runnable refreshR = new Runnable() { @Override public void run() { refresh(); } };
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
    private final StringBuilder wordBuf = new StringBuilder();
    private final Touch tt = new Touch();
    private View navFill;
    private LinearLayout inputRoot;
    private final char[] tmpCh = new char[4];
    private final float[] tmpD2 = new float[4];

    private void clearWord() { wordBuf.setLength(0); tt.clear(); }
    private boolean suggestOn, acOn, autoSpace, clipOk, fieldOk = true;
    private Layouts.L lay = Layouts.EN;
    private final Runnable scheduleR = new Runnable() { @Override public void run() { schedule(); } };
    private int shift = OFF;
    private boolean shiftManual;
    private long lastShiftTap, lastSpace;

    private String prefix = "", lastCorrFor, lastCorr;
    private final String[] shown = new String[3], commit = new String[3], match = new String[3];
    private boolean swipeAlt, swipeAwait;
    private int swipeEnd = -1, swipeLen, swipeInsLen;
    private String clipText, recentClip;
    private long recentClipUntil;
    private boolean clipFgShort;

    private char afterPunct;
    private boolean trailAutoSpace, glueDash;
    private boolean acArmed;
    private String acOrig, acNew, acTrig;
    private KeySounds sounds;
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
    private String curPkg, appsRaw = "";

    // App shortcuts in the suggestion strip.
    private boolean appStripOn, appsTyped;
    private int appShowRetries;
    private String[] appPkg = new String[0], appLbl = new String[0];
    private float[] appFrac = new float[0];
    private android.graphics.Bitmap[] appIco = new android.graphics.Bitmap[0];
    private final HashMap<String, android.graphics.Bitmap> appIcoCache = new HashMap<>();
    private final Runnable appShow = new Runnable() { @Override public void run() { showApps(); } };
    private final java.util.HashMap<String, String[]> appsMap = new java.util.HashMap<>();
    private android.net.Uri imgUri;
    private android.graphics.Bitmap imgThumb;
    private String imgLabel;
    private final Runnable imgHide = new Runnable() { @Override public void run() { clearImage(); schedule(); } };
    private boolean autoCaps = true, autoPeriod = true;
    private static final long SMS_TTL = 300_000L;
    private long lexVer;
    private boolean lexScanned, soundsLoading;

    private SharedPreferences settingsPrefs() { return new SafePrefs(getSharedPreferences("lb", MODE_PRIVATE)); }

    @Override public void onCreate() {
        live = this;
        super.onCreate();
        state = getSharedPreferences("lbs", MODE_PRIVATE);
        if (state.contains("sms_code")) state.edit().remove("sms_code").remove("sms_time").apply();
        Ui.migrateGlobal(getSharedPreferences("lb", MODE_PRIVATE));
        cfg = settingsPrefs();
        Layouts.L sl = Layouts.byLang(state.getString("lay", null));
        if (sl == null) sl = Layouts.EN;
        lay = sl;
        swipe = new SwipeDecoder();
        swipe.setLearner(learner);
        loadLearned();
        SmsReceiver.sink = new SmsReceiver.Sink() { @Override public void onCode(String code) { smsShow(code, SMS_TTL); applyStrip(); schedule(); } };
        oneHand = state.getInt("onehand", 0);
        split = state.getBoolean("split", false);
        Window w = getWindow().getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            w.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
        }
        cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
        if (cm != null) cm.addPrimaryClipChangedListener(clipListener);

    }

    @Override public boolean onEvaluateFullscreenMode() { return false; }

    @Override public View onCreateInputView() {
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
        root.addView(kvView, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM));
        applyHead();
        emoji = null; emojiShown = false; clipPanel = null; clipShown = false; side = null; resizer = null; ohApplied = -1; ohMode = 0; autofill = null;
        kv.setSplit(split);
        applyOneHand(false);
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.addView(root, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        navFill = new View(this);
        navFill.setBackgroundColor(activeTheme().panelBot);
        wrap.addView(navFill, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0));
        inputRoot = wrap;
        if (Build.VERSION.SDK_INT >= 35) {
            wrap.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
                @Override public android.view.WindowInsets onApplyWindowInsets(View v, android.view.WindowInsets in) { fitBottom(in); return in; }
            });
            wrap.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
                @Override public void onLayoutChange(View v, int l, int t, int r, int b, int ol, int ot, int or, int ob) { fitBottom(null); }
            });
        }
        return wrap;
    }

    /** Android 16+ in gesture navigation: ask the system to drop its own bar under the keys (hide-keyboard and switcher buttons). */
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
        if (r == null || fill == null || Build.VERSION.SDK_INT < 35 || r.getHeight() <= 0 || resizeHeadroomPx > 0) return;
        android.view.WindowInsets wi = r.getRootWindowInsets();
        if (wi == null) return;
        android.graphics.Insets nav = wi.getInsets(android.view.WindowInsets.Type.navigationBars());
        android.graphics.Insets tap = wi.getInsets(android.view.WindowInsets.Type.tappableElement());
        int nb = Math.max(nav.bottom, tap.bottom), nl = Math.max(nav.left, tap.left), nr = Math.max(nav.right, tap.right);
        if (cfg.getInt("gesturegap", 8) == 0) nb = 0;
        if (tap.bottom == 0 && nav.bottom > 0) {
            // Gesture navigation: reserve only the gap the user chose under the keys.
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
        r.post(new Runnable() {
            @Override public void run() {
                r.setPadding(l, 0, rr, 0);
                lp.height = b;
                fill.setLayoutParams(lp);
            }
        });
    }

    private String[] appEntry() {
        String raw = cfg.getString("apps", "");
        if (raw.isEmpty() || curPkg == null) return null;
        if (!raw.equals(appsRaw)) {
            appsRaw = raw; appsMap.clear();
            for (String e : raw.split(";")) { String[] f = e.split(":"); if (f.length == 4 || f.length == 8) appsMap.put(f[0], f); }
        }
        return appsMap.get(curPkg);
    }

    private String ovr(int part) {
        String[] f = appEntry();
        return f == null ? "-" : f[part + 1];
    }

    private int colorOf(int idx) {
        String[] f = appEntry();
        if (f != null && f.length == 8) {
            try { return Integer.parseInt(f[4 + idx]); } catch (NumberFormatException ignored) { }
        }
        return cfg.getInt((material ? "g_" : "i_") + COLOR_SUFFIX[idx], 0);
    }

    private static final String[] COLOR_SUFFIX = {"panelHue", "panelInt", "keyHue", "keyInt"};

    private String schemeNow() { String o = ovr(2); return o.equals("-") ? cfg.getString("g_material", "auto") : o; }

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
        android.widget.Toast.makeText(this, KbText.t(incoOn ? "Инкогнито включён" : "Инкогнито выключен"), android.widget.Toast.LENGTH_SHORT).show();
        schedule();
    }

    private boolean designMaterial() {
        String o = ovr(0);
        if (o.equals("material")) return true;
        if (Ui.cupertinoId(o)) return false;
        try { return !Ui.cupertinoId(cfg.getString("design", "material")); } catch (ClassCastException e) { return true; }
    }

    private Theme activeTheme() { return material ? gtheme : theme; }

    private String P() { return material ? "g_" : "i_"; }

    private PopupWindow popWin;
    private PopOverlay popView;

    private void hideOverlay() {
        if (popWin != null && popWin.isShowing()) { try { popWin.dismiss(); } catch (RuntimeException ignored) { } }
        if (kv != null) kv.setOverlay(null);
    }

    private void applyHead() {
        int need = kv == null || kvView == null || kvView.getWidth() == 0 || kvView.getWindowToken() == null || !isInputViewShown() ? 0 : kv.headNeeded();
        if (need <= 0) { hideOverlay(); return; }
        int h = need + Math.round(4 * getResources().getDisplayMetrics().density), w = kvView.getWidth();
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
        kv = material ? new MaterialView(this, gtheme) : new KeyboardView(this, theme);
        savedTx = state.getFloat("tbx", 0f); savedTy = state.getFloat("tby", 0f);
        kv.setTouchBias(savedTx, savedTy);
        kvView = kv.view();
        kvView.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
            @Override public void onLayoutChange(View v, int l, int t, int r, int b, int ol, int ot, int or, int ob) { applyHead(); }
        });
        kv.setListener(this);
        kv.setSwipe(swipe);
        kv.setLayout(lay);
        kv.setBottomBar(bottomBar);
    }

    private void swapBoard(boolean toMaterial) {
        if (root == null) return;
        if (emoji != null) { root.removeView(emoji); emoji = null; }
        clipSearchLayout = false;
        if (clipPanel != null) { Glide.cancel(clipPanel); root.removeView(clipPanel); clipPanel = null; }
        emojiShown = false; clipShown = false;
        root.removeView(kvView);
        material = toMaterial;
        newBoard();
        root.addView(kvView, 0, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM));
        kv.setSplit(split);
        ohApplied = -1; applyOneHand(false);
        theme.set(!darkNow, false, -1);
    }

    @Override public void onWindowShown() {
        super.onWindowShown();
        applySystemBar();
        h.removeCallbacks(trimR);
        lastChip = null;
        hideUndo();
        if (kv != null) { kv.playEntrance(); kv.setToolsOpen(cfg.getBoolean(P() + "toolsauto", true)); }
    }

    @Override public void onWindowHidden() {
        hideOverlay();
        saveTouch();
        super.onWindowHidden();
        if (listening) stopListening();
        saveLearned();
        flushClips();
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
        if (clipPanel != null && root != null) { Glide.cancel(clipPanel); root.removeView(clipPanel); clipPanel = null; clipShown = false; }
        if (sounds != null) { sounds.release(); sounds = null; }
        Lexicon.invalidate();
        lastCorrFor = null; lastCorr = null;
        clearImage();
        stopCorr();
    }

    private void applyTheme() {
        if (kv == null) return;
        boolean changed;
        if (material) { gtheme.setMaterial(this, darkNow, schemeNow(), colorOf(0), colorOf(1), colorOf(2), colorOf(3)); changed = true; }
        else changed = theme.set(darkNow, blurNow, cfg.getInt("i_panelPct", 80), colorOf(0), colorOf(1), colorOf(2), colorOf(3));
        boolean neon = false;
        for (int i = 0; i < Theme.NEON_KINDS; i++) {
            neon |= Theme.setNeon(i, cfg.getInt(P() + "neon_" + Ui.NEON_IDS[i], 0));
            neon |= Theme.setBorder(i, cfg.getInt(P() + "bd_" + Ui.NEON_IDS[i], 0));
        }
        neon |= Theme.setBorder(Theme.BORDER_OTHER, cfg.getInt(P() + "bd_other", 0));
        neon |= Theme.setBorder(Theme.BORDER_ALL, cfg.getInt(P() + "bd_all", 0));
        neon |= Theme.setSym(Theme.SYM_ALL, cfg.getInt(P() + "sym_all", 0));
        neon |= Theme.setSym(Theme.SYM_HINT, cfg.getInt(P() + "sym_hint", 0));
        neon |= Theme.setSym(Theme.SYM_PAGE, cfg.getInt(P() + "sym_page", 0));
        neon |= Theme.setFx(cfg.getInt(P() + "neon_glow", 60), cfg.getInt(P() + "neon_bw", 2) * 2, cfg.getBoolean(P() + "neon_sign", false));
        if (changed || neon) {
            kv.themeChanged();
            if (emoji != null) emoji.themeChanged();
            if (clipPanel != null) clipPanel.themeChanged();
            if (side != null) { side.setTheme(activeTheme()); side.themeChanged(); }
            applyNavBar(darkNow);
        }
    }

    @Override public void onStartInputView(EditorInfo info, boolean restarting) {
        super.onStartInputView(info, restarting);
        try { startInputViewImpl(info); } catch (RuntimeException e) { Diag.save(this, e); }
    }

    private void startInputViewImpl(EditorInfo info) {
        applySystemBar();
        String prevPkg = curPkg;
        curPkg = info.packageName;
        ei = info;
        KbText.set(cfg.getString("app_lang", "auto"));
        boolean wantG = designMaterial();
        if (kv != null && wantG != material) swapBoard(wantG);
        if (cfg.getBoolean("sms", false) && checkSelfPermission(Manifest.permission.RECEIVE_SMS) != PackageManager.PERMISSION_GRANTED) cfg.edit().putBoolean("sms", false).apply();
        if (cfg.getBoolean("shots", false) && checkSelfPermission(Pics.imagesPermission()) != PackageManager.PERMISSION_GRANTED) cfg.edit().putBoolean("shots", false).apply();
        collectLearn(learnFirst ? 1000L : 0L);
        collectClips(0);
        long rs = cfg.getLong("reset_words", 0L);
        if (rs > state.getLong("reset_done", 0L)) {
            learnGen++; learnLoader = null; learnRaw = null;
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
        if (learnLocked && learnLoader == null && SystemClock.uptimeMillis() >= learnRetryAt) startLearnLoad();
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
        String ot = ovr(1);
        if (!ot.equals("-")) tp = ot;
        darkNow = tp.equals("dark") || (tp.equals("auto") && sysDark);
        if (blur != null) blur.setWanted(!material && cfg.getBoolean("i_blur", false), cfg.getInt("i_blurDp", 20));
        applyTheme();
        applyNavBar(darkNow);

        boolean wantBar = cfg.getBoolean(P() + "bottombar", false);
        if (wantBar != bottomBar) {
            bottomBar = wantBar;
            kv.setBottomBar(bottomBar);
            if (emoji != null) { root.removeView(emoji); emoji = null; emojiShown = false; kvView.setVisibility(View.VISIBLE); kvView.setAlpha(1f); }
        }
        boolean punctLeftOn = "left".equals(cfg.getString(P() + "dotpos", "right"));
        KeyPlan.punctLeft = punctLeftOn;
        KeyPlan.punctBeforeComma = "beforecomma".equals(cfg.getString(P() + "dotpos", "right"));
        kv.setPunctLeft(punctLeftOn);
        kv.setPunctBeforeComma("beforecomma".equals(cfg.getString(P() + "dotpos", "right")));
        boolean langKeyOn = cfg.getBoolean(P() + "langkey", false);
        kv.setLangKey(langKeyOn);
        commaKeyOn = cfg.getBoolean(P() + "commakey", false);
        kv.setCommaKey(commaKeyOn);
        kv.setGlobeMode(!commaKeyOn && !langKeyOn && cfg.getBoolean(P() + "globe", false));
        if (emojiShown) hideEmoji(false);
        if (clipShown) hideClips(false);
        settleBoard();
        syncModes();
        kv.setHaptic(cfg.getBoolean("haptic", true));
        Haptic.pct = Math.max(10, Math.min(100, cfg.getInt("hapticpct", 60)));
        kv.setClipRight(cfg.getBoolean("clipright", false));
        kv.setClipPin(cfg.getBoolean("clippin", false));
        kv.setLongPressMs(cfg.getInt("lpms", 350));
        soundOn = cfg.getBoolean("sound", false);
        soundVol = cfg.getInt("soundvol2", 30) / 100f * KeySounds.MAX_GAIN;
        if (soundOn) warmSounds();
        boolean langSwipe = cfg.getBoolean("langswipe", false);
        kv.setSpaceLang(langSwipe, "v".equals(cfg.getString("langswipedir", "h")), Math.max(20, Math.min(100, cfg.getInt("langswipedist", 40))));
        kv.setSpaceCursor(!langSwipe && cfg.getBoolean("spacecursor", true));
        kv.setClearAll(cfg.getBoolean("clearall", true), cfg.getInt("clearhold", 600));
        kv.setHeightScale(cfg.getInt("height", cfg.getInt(P() + "height", 100)) / 100f * Ui.heightMul(this));
        Layouts.curOverride = cfg.getString("currency", "");
        kv.setTextScale(Ui.textMul(this));
        kv.setBottomPad(Math.max(0, Math.min(40, cfg.getInt(P() + "botpad", 0) + 36)));
        kv.setFontScale(cfg.getInt(P() + "font", 100) / 100f);
        kv.setBold(cfg.getBoolean(P() + "bold", false));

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
        checkSms();
        findShot();

        kv.setLayout(lay);
        int npad = 0;
        if (cls == InputType.TYPE_CLASS_PHONE) npad = 2;
        else if (cls == InputType.TYPE_CLASS_DATETIME) npad = 3;
        else if (cls == InputType.TYPE_CLASS_NUMBER) npad = (info.inputType & (InputType.TYPE_NUMBER_FLAG_DECIMAL | InputType.TYPE_NUMBER_FLAG_SIGNED)) == 0 ? 1 : 4;
        kv.setNumpad(npad);
        kv.setTablet(getResources().getConfiguration().smallestScreenWidthDp >= 600);
        kv.setRound(cfg.getInt(P() + "round", Ui.defRound(this, !material)));
        Ui.panelR = Math.max(0, Math.min(32, cfg.getInt(P() + "panelround", material ? 18 : 16)));
        if (kvView != null) kvView.invalidate();
        if (blur != null) blur.refresh();
        kv.setNumRow(showDigits && !numeric);
        npadNow = npad;
        applyStrip();
        setupApps(curPkg);
        kv.setKeyBg(cfg.getBoolean(P() + "keybg", true));
        kv.setSwapIcons(cfg.getBoolean(P() + "swapicons", false));
        kv.setDelSlide(cfg.getBoolean("delslide", true));
        boolean popOn = cfg.getBoolean(P() + "popup", true) && !password;
        kv.setPopup(popOn);
        applyHead();
        kv.setHints(cfg.getBoolean(P() + "hintnum", false), cfg.getBoolean(P() + "hintsym", false));
        kv.setLine(cfg.getBoolean("trail", true));
        kv.setLogo(cfg.getBoolean("g_logo", false));
        String mp = cfg.getString("g_micpos", "top");
        kv.setMicPos(mp.equals("bottom") ? 1 : mp.equals("both") ? 2 : 0);
        kv.setMenuSwap(cfg.getBoolean(P() + "menuswap", false));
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
        schedule();
    }

    /** Moving to another app: the short foreground-copy banner switches back to the
     *  default clipboard behaviour (restoring recent text whose default window is open). */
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

    @Override public void onFinishInputView(boolean finishingInput) {
        super.onFinishInputView(finishingInput);
        if (clipPanel != null) clipPanel.resetSearch();
        h.removeCallbacks(refreshR);
        h.removeCallbacks(appShow);
        if (kv != null) kv.setAppsShown(false);
        hideUndo();
        if (autofill != null) autofill.clear();
        if (kv != null) kv.cancelTouches();
    }

    private int curSs, curSe;
    private String delBase;
    private int delCur = -1;
    private float savedTx, savedTy;

    @Override public void onDelSel(int words) {
        InputConnection ic = getCurrentInputConnection();
        if (ic == null) return;
        if (words <= 0) {
            if (delCur >= 0) { ic.setSelection(delCur, delCur); delCur = -1; delBase = null; }
            return;
        }
        if (delCur < 0) {
            if (curSs != curSe) return;
            delBase = tb(ic, 300).toString();
            if (delBase.isEmpty()) { delBase = null; return; }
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
        if (newSs != newSe || Math.abs(newSs - oldSs) != 1) capsNeed = true;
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
        if (kv != null) {
            fitBottom(null);
            if (resizeHeadroomPx > 0) {
                // Resizing: the app stays laid out for the keyboard's size at entry, and the whole frame takes touches.
                out.contentTopInsets = resizeHeadroomPx;
                out.visibleTopInsets = resizeHeadroomPx;
                out.touchableInsets = InputMethodService.Insets.TOUCHABLE_INSETS_FRAME;
            } else {
                out.contentTopInsets = 0;
                out.visibleTopInsets = 0;
                out.touchableInsets = InputMethodService.Insets.TOUCHABLE_INSETS_CONTENT;
            }
        }
    }

    @Override public void onDestroy() {
        hideOverlay();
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
        if (navFill != null) navFill.setBackgroundColor(activeTheme().panelBot);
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
        if (cm == null) return;
        boolean chip = cfg.getBoolean("clip", true), hist = cfg.getBoolean("clip_hist", true);
        if (!chip && !hist) return;
        try {
            ClipData d = cm.getPrimaryClip();
            if (d == null || d.getItemCount() == 0) return;
            if (d.getDescription() != null && d.getDescription().getExtras() != null
                    && d.getDescription().getExtras().getBoolean("android.content.extra.IS_SENSITIVE")) return;
            final android.net.Uri iu = d.getItemAt(0).getUri();
            if (iu != null && d.getDescription().hasMimeType("image/*")) {
                if (imgAllowed()) bg().post(new Runnable() { @Override public void run() { showImage(iu, KbText.t("Изображение")); } });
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
            if (u != null) showImage(u, KbText.t("Скриншот"));
        } });
    }

    private void showImage(final android.net.Uri u, final String label) {
        final android.graphics.Bitmap b = Pics.thumb(this, u);
        if (b == null) return;
        h.post(new Runnable() { @Override public void run() {
            imgUri = u; imgThumb = b; imgLabel = label;
            h.removeCallbacks(imgHide); h.postDelayed(imgHide, 120000L);
            applyStrip(); schedule();
        } });
    }

    private void clearImage() { imgUri = null; imgThumb = null; h.removeCallbacks(imgHide); }

    private File clipFile() { return new File(getFilesDir(), "clips.dat"); }

    private volatile boolean clipsDirty;
    private static final long UNDO_MS = 2000L;
    private String undoText;
    private boolean undoInserted, undoRedo, undoArm;
    private int undoCur;
    private long undoGuard, lastDelAt;
    private int delRun;
    private final StringBuilder delBuf = new StringBuilder();
    private final Runnable undoHide = new Runnable() { @Override public void run() { hideUndo(); } };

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
        kv.setUndo(KbText.t(undoRedo ? "Вернуть" : "Отменить"), undoRedo);
    }

    private void hideUndo() {
        h.removeCallbacks(undoHide);
        delBuf.setLength(0);
        delRun = 0;
        if (undoText == null) return;
        undoText = null;
        if (kv != null) kv.setUndo(null, false);
        // Every dismiss path (2s timeout, selection moved, chip tapped) returns the
        // strip to its default idle view: pinned apps and recents until the next key.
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
    private final Runnable saveClipsR = new Runnable() { @Override public void run() { flushClips(); } };

    private void saveClips() { if (clipStore.locked) return; clipsDirty = true; h.removeCallbacks(saveClipsR); h.postDelayed(saveClipsR, 1000); }

    private void wipeClips() {
        clipGen++; clipLoader = null; clipLoaded = null; clipMigrate = false;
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

    private static String preview(String s) { return s.length() > 160 ? s.substring(0, 160) : s; }

    private void applyStrip() {
        if (kv == null) return;
        kv.setShowWords(showWords && (npadNow == 0 || (smsShown && !pwdField)));
        applyHead();
    }

    // ---- App shortcuts in the suggestion strip ------------------------------------------

    /** The user started typing: hide the app icons and keep them away for this field. */
    private void typed() {
        if (appsTyped) return;
        appsTyped = true;
        h.removeCallbacks(appShow);
        if (kv != null) kv.setAppsShown(false);
    }

    /** Arms the delayed reveal of the app shortcuts for the field that just opened. */
    private void setupApps(String pkg) {
        h.removeCallbacks(appShow);
        appShowRetries = 0;
        appsTyped = false;
        appStripOn = showWords && !pwdField && npadNow == 0 && cfg.getBoolean("appstrip", false);
        rememberApp(pkg);
        if (kv == null) return;
        kv.setApps(new String[0], new String[0], new android.graphics.Bitmap[0], new float[0]);
        kv.setAppsShown(false);
        if (appStripOn) h.postDelayed(appShow, 800);
    }

    /** Moves the package to the front of the recency list (front = most recently used). */
    private void rememberApp(String pkg) {
        if (pkg == null || pkg.isEmpty() || pkg.equals(getPackageName())) return;
        String cur = cfg.getString("apprec", "");
        if (cur.equals(pkg) || cur.startsWith(pkg + ";")) return;
        if (getPackageManager().getLaunchIntentForPackage(pkg) == null) return;
        ArrayList<String> l = new ArrayList<>();
        l.add(pkg);
        for (String p : cfg.getString("apprec", "").split(";"))
            if (!p.isEmpty() && !p.equals(pkg) && l.size() < 10) l.add(p);
        StringBuilder sb = new StringBuilder();
        for (String p : l) { if (sb.length() > 0) sb.append(';'); sb.append(p); }
        cfg.edit().putString("apprec", sb.toString()).apply();
    }

    private void showApps() {
        if (!appStripOn || appsTyped || kv == null) return;
        if (!isInputViewShown()) {
            // Re-showing after an app switch can lag the window state by a beat; retry a
            // few times instead of dropping the reveal until the next field.
            if (++appShowRetries <= 4) h.postDelayed(appShow, 300);
            return;
        }
        appShowRetries = 0;
        PackageManager pm = getPackageManager();
        ArrayList<String> out = new ArrayList<>();
        ArrayList<Float> slot = new ArrayList<>();
        // Six slots between the menu button and the pinned mic/clipboard (which never
        // move): slots 1-3 are the user's pinned apps, slots 4-6 are the third, second
        // and most recently used apps, next to the clipboard — taken literally from
        // recency even if that app is also pinned (it then also appears in its pin
        // slot; the recent slots always mirror actual recent use).
        // The foreground app itself is never a recent slot: inside WhatsApp typing a
        // message, WhatsApp must not appear in slots 4-6 of its own strip.
        for (String p : cfg.getString("apppins", "").split(";"))
            if (!p.isEmpty() && !out.contains(p) && out.size() < 3) { slot.add(out.size() / 5f); out.add(p); }
        ArrayList<String> rec = new ArrayList<>();
        for (String p : cfg.getString("apprec", "").split(";"))
            if (!p.isEmpty() && !rec.contains(p) && !p.equals(curPkg)) rec.add(p);
        if (rec.size() > 2) { slot.add(0.6f); out.add(rec.get(2)); }
        if (rec.size() > 1) { slot.add(0.8f); out.add(rec.get(1)); }
        if (!rec.isEmpty()) { slot.add(1f); out.add(rec.get(0)); }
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
            frac[i] = f != null ? f : slot.get(i);
            try {
                android.content.pm.ApplicationInfo ai = pm.getApplicationInfo(p, 0);
                lbl[i] = String.valueOf(pm.getApplicationLabel(ai));
                ico[i] = appIcon(pm, p);
            } catch (PackageManager.NameNotFoundException ignored) {
                lbl[i] = p;
            }
        }
        appPkg = pkg; appLbl = lbl; appIco = ico; appFrac = frac;
        // The auto-opened tools menu (toolsauto) covers the strip; the apps own the idle
        // strip, so close the menu first or the icons would wait behind it unseen.
        if (kv != null) kv.setToolsOpen(false);
        kv.setApps(pkg, lbl, ico, frac);
        kv.setAppsShown(true);
    }

    private android.graphics.Bitmap appIcon(PackageManager pm, String pkg) {
        android.graphics.Bitmap hit = appIcoCache.get(pkg);
        if (hit != null) return hit;
        try {
            android.graphics.drawable.Drawable d = pm.getApplicationIcon(pkg);
            // Full original icon, background layer included: colours exactly as the
            // app ships them, never tinted toward the keyboard theme.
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
        for (String e : cfg.getString("apppos", "").split(";")) {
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

    /** Launcher icons open the app drawer only when the default launcher actually
     *  handles the standard ALL_APPS action; every other launcher keeps opening
     *  home, never a different launcher's drawer. */
    private Intent appLaunchIntent(String pkg) {
        PackageManager pm = getPackageManager();
        android.content.pm.ResolveInfo home = pm.resolveActivity(
                new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), PackageManager.MATCH_DEFAULT_ONLY);
        String launcherPkg = home != null && home.activityInfo != null ? home.activityInfo.packageName : null;
        if (launcherPkg != null && launcherPkg.equals(pkg)) {
            Intent all = new Intent("android.intent.action.ALL_APPS")
                    .addCategory(Intent.CATEGORY_DEFAULT).setPackage(pkg);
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
        cfg.edit().putString("apppos", sb.toString()).apply();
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

    private void resetFlags() { capsNeed = true; swipeAlt = false; acArmed = false; afterPunct = 0; trailAutoSpace = false; glueDash = false; clearWord(); }

    @Override public void onChar(String s) {
        if (clipShown && clipPanel != null && clipPanel.isSearching()) { clipPanel.typeQuery(s); return; }
        typed(); try { onCharImpl(s); } catch (RuntimeException e) { Diag.save(this, e); }
    }

    private void onCharImpl(String s) {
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
            if (pb == null || pb.length() == 0 || pb.charAt(0) == ' ' || pb.charAt(0) == '\n') out = "-";
        }
        char c0 = out.charAt(0);
        swipeAlt = false;
        boolean isPunct = out.length() == 1 && PUNCT.indexOf(c0) >= 0;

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
            if (!pairCommit(ic, out)) ic.commitText(out, 1);
            afterPunct = 0; trailAutoSpace = false; glueDash = false; acArmed = false;
        }
        if (calcOn && out.equals("=")) {
            CharSequence cb = tb(ic, 81);
            String res = cb == null || cb.length() < 2 ? null : Calc.solve(cb.subSequence(0, cb.length() - 1));
            if (res != null) ic.commitText(res, 1);
        }
        if (!pwdField && !isPunct && out.length() == 1 && Character.isLetter(out.charAt(0))) {
            wordBuf.append(out);
            tt.push(Character.toLowerCase(out.charAt(0)), tmpCh, tmpD2, kv.lastTouch(tmpCh, tmpD2));
        } else clearWord();
        if (shift == ON && letters) { shift = OFF; kv.setShift(OFF); }
        shiftManual = false;
        if (out.length() != 1 || !Character.isLetterOrDigit(out.charAt(0))) capsNeed = true;
        glueDash = glued;
        schedule();
    }

    private static char pairOpen(char close) {
        return close == ')' ? '(' : close == ']' ? '[' : close == '}' ? '{' : '"';
    }

    /** Auto-pairs ( [ { and quotes, and steps over an auto-inserted closer. Returns true when it handled the character. */
    private boolean pairCommit(InputConnection ic, String out) {
        if (!autoPair || out.length() != 1) return false;
        char c = out.charAt(0);
        boolean opener = c == '(' || c == '[' || c == '{' || c == '"';
        boolean closer = c == ')' || c == ']' || c == '}' || c == '"';
        if (!opener && !closer) return false;
        CharSequence sel = selected(ic);
        if (sel != null && sel.length() > 0) return false;
        CharSequence nx = after(ic, 1);
        // A null read (slow editor) must not kill pairing: it is the common case at the end
        // of the field, where there is nothing after the cursor anyway.
        char n = nx != null && nx.length() == 1 ? nx.charAt(0) : 0;
        if (pairClose.length() > 0 && n != pairClose.charAt(0)) pairClose.setLength(0);
        if (pairClose.length() > 0 && n == c && pairClose.charAt(0) == c) {
            pairClose.deleteCharAt(0);
            sendDownUpKeyEvents(KeyEvent.KEYCODE_DPAD_RIGHT);
            return true;
        }
        if (!opener) return false;
        // No guard on the preceding character: a quote typed right after a word is exactly
        // where the cursor-inside-quotes pairing is wanted (say "hi"). Closing an already
        // open auto-quote is handled by the step-over above, and a quote in front of a
        // letter is rejected by the next-character guard below.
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
        boolean doIt;
        if (b == null) {
            // The editor was too slow to answer, which used to silently drop the space.
            // afterPunct is only set by the punctuation just committed into this field,
            // so the cursor is known to sit right after it.
            doIt = true;
        } else {
            if (b.length() < 2 || b.charAt(b.length() - 1) != p) return out;
            char before = b.charAt(b.length() - 2);
            if (p == ',') {
                doIt = !Character.isDigit(before) && before != ' ';
            } else {
                // A letter right before the sentence punctuation is enough. The dictionary check used to
                // gate this, which made the space disappear whenever the lexicon was not loaded yet.
                doIt = Character.isLetter(before);
            }
        }
        if (!doIt) return out;
        ic.commitText(" ", 1);
        if (autoCaps && SENTENCE_END.indexOf(p) >= 0 && ei != null && (ei.inputType & InputType.TYPE_TEXT_FLAG_CAP_SENTENCES) != 0)
            out = out.toUpperCase(Locale.ROOT);
        return out;
    }

    @Override public void onBack() {
        if (clipShown && clipPanel != null && clipPanel.isSearching()) { clipPanel.backQuery(); return; }
        typed(); try { onBackImpl(); } catch (RuntimeException e) { Diag.save(this, e); }
    }

    private void onBackImpl() {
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
                learn(acOrig.toLowerCase(Locale.ROOT));
                schedule();
                return;
            }
        }
        if (swipeAlt && swipeInsLen > 0) {
            CharSequence sw = tb(ic, swipeInsLen);
            ic.deleteSurroundingText(swipeInsLen, 0);
            if (sw != null && sw.length() == swipeInsLen) showUndo(sw.toString(), false);
            swipeAlt = false; swipeInsLen = 0; afterPunct = 0; trailAutoSpace = false; glueDash = false;
            schedule();
            return;
        }
        swipeAlt = false; afterPunct = 0; trailAutoSpace = false; glueDash = false;
        if (wordBuf.length() > 0) { wordBuf.setLength(wordBuf.length() - 1); tt.pop(); }
        CharSequence sel = selected(ic);
        if (sel != null && sel.length() > 0) {
            String removed = sel.toString();
            ic.commitText("", 1);
            showUndo(removed, false);
        } else {
            CharSequence b = tb(ic, 2);
            if (autoPair && pairClose.length() > 0 && b != null && b.length() > 0) {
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
            if (b == null) { sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL); }
            else {
                int n = (b.length() == 2 && Character.isHighSurrogate(b.charAt(0)) && Character.isLowSurrogate(b.charAt(1))) ? 2 : 1;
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

    @Override public void onSpace() {
        if (clipShown && clipPanel != null && clipPanel.isSearching()) { clipPanel.typeQuery(" "); return; }
        typed(); try { onSpaceImpl(); } catch (RuntimeException e) { Diag.save(this, e); }
    }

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
                ic.commitText(" - ", 1);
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

    @Override public void onEnter() {
        // In search Enter must not leave search; only the search icon/chevron collapses it.
        if (clipShown && clipPanel != null && clipPanel.isSearching()) return;
        typed(); try { onEnterImpl(); } catch (RuntimeException e) { Diag.save(this, e); }
    }

    private void onEnterImpl() {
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
    }

    private boolean tryAutocorrect(InputConnection ic, String trigger) { return tryAutocorrect(ic, trigger, true); }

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
            s = e;
            while (s > 0 && Learner.wordChar(b.charAt(s - 1))) s--;
            if (s == e) return false;
            if (e - s < 3) { finish(b.subSequence(s, e).toString().toLowerCase(Locale.ROOT), b, s); return false; }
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
        if (learner.known(low) || !canCorrect || !replace) { finish(low, ctx ? b : null, s); return false; }
        String corr = "en".equals(lay.id) ? Lexicon.contraction(low) : null;
        if (corr == null) corr = lex.autoCorrect(low, 8_000_000L, tt, ctxFor(ctx ? Learner.prevWord(b, s, 32) : null));
        if (corr == null) { finish(low, ctx ? b : null, s); return false; }
        String out = cap ? cap(corr) : corr;
        ic.beginBatchEdit();
        boolean cut = ic.deleteSurroundingText(w.length(), 0);
        if (cut) ic.commitText(out, 1);
        ic.endBatchEdit();
        if (!cut) return false;
        acOrig = w; acNew = out;
        finish(corr, ctx ? b : null, s);
        return true;
    }

    @Override public void onSwipe(String[] words, int n) {
        if (clipShown && clipPanel != null && clipPanel.isSearching()) {
            if (words != null && n > 0 && words[0] != null) clipPanel.typeQuery(words[0] + " ");
            return;
        }
        typed(); try { onSwipeImpl(words, n); } catch (RuntimeException e) { Diag.save(this, e); }
    }

    private void onSwipeImpl(String[] words, int n) {
        if (toolsOn && kv != null) kv.setToolsOpen(false);
        InputConnection ic = getCurrentInputConnection();
        if (ic == null || n <= 0) return;
        String w = words[0];
        if (shift == LOCK) w = w.toUpperCase(Locale.ROOT);
        else if (shift == ON) w = cap(w);
        CharSequence b = tb(ic, 32);
        char lc = b != null && b.length() > 0 ? b.charAt(b.length() - 1) : ' ';
        boolean sp = Character.isLetterOrDigit(lc) || PUNCT.indexOf(lc) >= 0;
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
        // A swipe only cycles this keyboard's own layouts; it never hands the field to another IME.
        boolean other = !needTwo && SysLangs.otherIme(this);
        if (el.isEmpty()) { if (other) switchIme(dir); return; }
        if (el.size() < 2 && (needTwo || !other)) return;
        int n = el.size(), i = el.indexOf(lay);
        boolean known = i >= 0;
        if (!known) i = dir > 0 ? -1 : 0;
        int j = ((i + dir) % n + n) % n;
        // Moving past the last (or before the first) own layout hands over to the next installed keyboard.
        if (other && known && ((dir > 0 && j == 0) || (dir < 0 && j == n - 1))) {
            switchTo(el.get(dir > 0 ? 0 : n - 1)); // coming back starts at the end we just left
            switchIme(dir);
            return;
        }
        switchTo(el.get(j));
        if (Build.VERSION.SDK_INT >= 28 && j < subs.size()) {
            try { switchInputMethod(new ComponentName(this, MysticLightIme.class).flattenToShortString(), subs.get(j)); } catch (RuntimeException ignored) { }
        }
    }

    /** Hands the field to the next keyboard IME the system has enabled. */
    private void switchIme(int dir) {
        try {
            boolean ok = dir > 0 ? switchToNextInputMethod(false) : switchToPreviousInputMethod();
            if (!ok) {
                InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
                if (imm != null) imm.showInputMethodPicker();
            }
        } catch (RuntimeException ignored) { }
    }

    private void applyFlags() {
        suggestOn = fieldOk && lay.own();
        acOn = suggestOn && cfg.getBoolean("autocorrect", true);
        // Auto-space after . and , is a plain typing aid: it must not depend on the dictionary
        // being loaded, otherwise it silently stops working when suggestions are unavailable.
        autoSpace = fieldOk && !addrField && cfg.getBoolean("autospace", true);
        autoPair = !pwdField && !addrField && cfg.getBoolean("autopair", true);
        pairClose.setLength(0);
        if (kv != null) kv.setSwipeEnabled(suggestOn && cfg.getBoolean("swipe", true));
    }

    private void switchTo(Layouts.L l) {
        if (l == null || kv == null) return;
        if (l.id.equals(lay.id)) { if (l != lay) { lay = l; kv.setLayout(l); } return; }
        lay = l;
        state.edit().putString("lay", l.id).apply();
        kv.setLayout(l); lastCorrFor = null; clearWord();
        applyFlags();
        if (l.own()) Lexicon.preload(this, lay.id, scheduleR); else Lexicon.invalidate();
        schedule();
    }

    private boolean commaKeyOn;

    /** The collapse key: hide the keyboard, like the system's own hide button. */
    @Override public void onHide() { requestHideSelf(0); }

    @Override public void onEmojiKey(boolean longPress) {
        if (commaKeyOn) {
            // On the symbol pages the key is a smiley, not the comma: always open emoji there.
            if (kv != null && kv.getPage() != 0) { showEmoji(); return; }
            if (longPress) showEmoji();
            return;
        }
        boolean globe = cfg.getBoolean(P() + "globe", false);
        if (longPress == globe) showEmoji(); else onLang();
    }

    private SpeechRecognizer sr;
    private boolean listening;
    private final Runnable startListenR = new Runnable() { @Override public void run() { if (!pwdField) startListening(); } };

    private long lastStopT;
    private int srRetry;
    private boolean noOnDevice;

    @Override public void onMic() {
        srRetry = 0;
        if (listening) { stopListening(); return; }
        ComponentName voice = voiceIme();
        // A voice keyboard takes over when one is installed. Without it, keep the built-in recogniser; with
        // neither, the press is simply ignored.
        if (voice != null && Build.VERSION.SDK_INT >= 28) {
            try { switchInputMethod(voice.flattenToShortString()); return; } catch (RuntimeException ignored) { }
        }
        startListening();
    }

    /** The first enabled input method with a subtype in voice mode, or null when none is installed. */
    private ComponentName voiceIme() {
        try {
            InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
            if (imm == null) return null;
            for (InputMethodInfo imi : imm.getEnabledInputMethodList()) {
                if (imi.getPackageName().equals(getPackageName())) continue;
                for (int i = 0; i < imi.getSubtypeCount(); i++) {
                    if ("voice".equals(imi.getSubtypeAt(i).getMode())) {
                        return new ComponentName(imi.getPackageName(), imi.getServiceName());
                    }
                }
            }
        } catch (RuntimeException ignored) { }
        return null;
    }

    private void startListeningLater(final int mode, long delay) {
        h.postDelayed(new Runnable() { @Override public void run() { startListening(mode); } }, delay);
    }

    private void openMicPermission() {
        try {
            Intent i = new Intent(this, VoiceActivity.class);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION);
            startActivity(i);
        } catch (RuntimeException e) { Diag.save(this, e); }
    }

    private void startListening() {
        startListening(!noOnDevice && Build.VERSION.SDK_INT >= 31 && SpeechRecognizer.isOnDeviceRecognitionAvailable(this) ? 0 : 1);
    }

    private void startListening(final int mode) {
        if (kv == null) return;
        if (sr != null) stopListening();
        long wait = 450L - (SystemClock.uptimeMillis() - lastStopT);
        if (lastStopT != 0L && wait > 0L) { startListeningLater(mode, wait); return; }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) { openMicPermission(); return; }
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            Toast.makeText(this, KbText.t("Распознавание речи недоступно"), Toast.LENGTH_SHORT).show();
            return;
        }
        try {
            sr = mode == 0 ? SpeechRecognizer.createOnDeviceSpeechRecognizer(this) : SpeechRecognizer.createSpeechRecognizer(this);
            sr.setRecognitionListener(new RecognitionListener() {
                @Override public void onReadyForSpeech(Bundle p) { }
                @Override public void onBeginningOfSpeech() { }
                @Override public void onRmsChanged(float rms) { }
                @Override public void onBufferReceived(byte[] b) { }
                @Override public void onEndOfSpeech() { }
                @Override public void onEvent(int t, Bundle p) { }
                @Override public void onPartialResults(Bundle b) {
                    ArrayList<String> r = b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                    if (r != null && !r.isEmpty() && showWords) kv.setSuggestions(null, r.get(0), null);
                }
                @Override public void onResults(Bundle b) {
                    ArrayList<String> r = b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                    String v = r == null || r.isEmpty() ? null : r.get(0);
                    srRetry = 0;
                    stopListening();
                    if (v != null) commitSpoken(v);
                }
                @Override public void onError(int code) {
                    stopListening();
                    if ((code == SpeechRecognizer.ERROR_TOO_MANY_REQUESTS || code == 12 || code == 13) && mode < 2) { if (mode == 0) noOnDevice = true; startListeningLater(mode + 1, 450L); return; }
                    if (code == SpeechRecognizer.ERROR_TOO_MANY_REQUESTS && srRetry < 1) { srRetry++; startListeningLater(mode, 900L); return; }
                    if (code == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) openMicPermission();
                    else if (code == 12 || code == 13) Toast.makeText(MysticLightIme.this, KbText.t("Распознаватель речи не поддерживает этот язык"), Toast.LENGTH_SHORT).show();
                    else if (code != SpeechRecognizer.ERROR_NO_MATCH && code != SpeechRecognizer.ERROR_SPEECH_TIMEOUT)
                        Toast.makeText(MysticLightIme.this, String.format(KbText.t("Ошибка распознавания: %d"), code), Toast.LENGTH_SHORT).show();
                }
            });
            Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
            i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
            if (mode < 2) i.putExtra(RecognizerIntent.EXTRA_LANGUAGE, lay.tag);
            i.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true);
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
        // Record recency the moment an app's editor becomes current — including apps
        // opened from the drawer/launcher whose fields it may never show a keyboard for.
        if (attribute != null && attribute.packageName != null) rememberApp(attribute.packageName);
        // Belt and braces for app-switch returns: the view-start path re-arms the strip
        // reveal again with fresh field flags, this call only ensures a reveal is queued.
        if (restarting && attribute != null && attribute.packageName != null) setupApps(attribute.packageName);
        if (VoiceActivity.takeGranted()) pokeVoice();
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

    @Override public void onSpecial(int keyCode) {
        resetFlags();
        sendDownUpKeyEvents(keyCode);
        schedule();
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
        h.post(new Runnable() { @Override public void run() { swapBoard(material); refresh(); } });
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
        return AutofillBar.request(kv.strip()[2], getResources().getDisplayMetrics().density, at.text, at.muted);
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
        if (!soundOn) return;
        KeySounds s = sounds;
        if (s == null) { warmSounds(); return; }
        s.play(kind, soundVol);
    }

    private void warmSounds() {
        if (sounds != null || soundsLoading) return;
        soundsLoading = true;
        final android.content.Context app = getApplicationContext();
        bg().post(new Runnable() { @Override public void run() {
            final KeySounds ks = new KeySounds(app);
            h.post(new Runnable() { @Override public void run() {
                soundsLoading = false;
                if (soundOn && sounds == null) sounds = ks; else ks.release();
            } });
        } });
    }

    @Override public void onMenu(int id) {
        switch (id) {
            case Board.MENU_CLIP: showClips(); break;
            case Board.MENU_ONEHAND: setOneHandMode(oneHand == 0 ? state.getInt("onehand_side", 2) : 0); break;
            case Board.MENU_SPLIT: setSplitMode(!split); break;
            default: onOpenSettings(); break;
        }
    }

    private void setSplitMode(boolean on) { setSplitMode(on, true); }

    private void setSplitMode(boolean on, boolean byUser) {
        split = on;
        SharedPreferences.Editor ed = state.edit().putBoolean("split", on);
        if (byUser) ed.putLong("mode_t", System.currentTimeMillis());
        ed.apply();
        if (kv != null) kv.setSplit(on);
    }

    private void setOneHandMode(int m) { setOneHandMode(m, true); }

    private void setOneHandMode(int m, boolean byUser) {
        oneHand = m;
        SharedPreferences.Editor ed = state.edit().putInt("onehand", m);
        if (m != 0) ed.putInt("onehand_side", m);
        if (byUser) ed.putLong("mode_t", System.currentTimeMillis());
        ed.apply();
        applyOneHand(true);
    }

    /** The mode that is really shown: portrait phones follow the one-hand setting, landscape phones stay normal. */
    private int curMode() {
        boolean land = getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE;
        return (land && !Ui.tablet(this)) ? 0 : oneHand;
    }

    /** Width of the one-hand rail in percent of the screen. */
    private float railPct() { return 100f - oneHandFrac() * 100f; }

    private float[] defaultPads(int mode) {
        return mode == 1 ? new float[]{0f, railPct()} : mode == 2 ? new float[]{railPct(), 0f} : new float[]{0f, 0f};
    }

    /** Left and right padding of the board, in percent of the screen width, for a mode (0 normal, 1 rail right, 2 rail left). */
    private float[] padsFor(int mode) {
        float[] p;
        if (cfg.contains("padl" + mode) && cfg.contains("padr" + mode)) p = new float[]{cfg.getInt("padl" + mode, 0) / 10f, cfg.getInt("padr" + mode, 0) / 10f};
        else p = ResizeMath.fromWidth(mode, boardWidthPct());
        return ResizeMath.enforce(mode, p[0], p[1], railPct());
    }

    /** Sets the board's left and right padding directly, and the rail beside it. Used for every frame of a drag. */
    private void applyPads(float l, float r) {
        if (kvView == null) return;
        int total = Math.max(1, getResources().getDisplayMetrics().widthPixels);
        int lm = Math.round(total * l / 100f), rm = Math.round(total * r / 100f);
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) kvView.getLayoutParams();
        if (lp.leftMargin != lm || lp.rightMargin != rm || lp.width != ViewGroup.LayoutParams.MATCH_PARENT) {
            lp.width = ViewGroup.LayoutParams.MATCH_PARENT;
            lp.leftMargin = lm; lp.rightMargin = rm;
            lp.gravity = Gravity.BOTTOM;
            kvView.setLayoutParams(lp);
        }
        if (side != null && oneHand != 0) {
            FrameLayout.LayoutParams sp = (FrameLayout.LayoutParams) side.getLayoutParams();
            int sw = oneHand == 2 ? lm : rm;
            if (sp.width != sw) { sp.width = sw; sp.gravity = (oneHand == 2 ? Gravity.START : Gravity.END) | Gravity.BOTTOM; side.setLayoutParams(sp); }
        }
        if (resizer != null) resizer.postInvalidateOnAnimation();
    }

    private int boardWidthPct() {
        int v = cfg.getInt("width", 100);
        return Math.max(50, Math.min(100, v));
    }

    private int heightPct() {
        return Math.max(80, Math.min(160, cfg.getInt("height", cfg.getInt(P() + "height", 100))));
    }

    private void openResizer() {
        if (root == null || kvView == null) return;
        if (clipShown) return;
        if (resizer != null) { resizer.bringToFront(); return; }
        dragTotalW = Math.max(1, getResources().getDisplayMetrics().widthPixels);
        float mul = Ui.heightMul(this);
        dragPctH = heightPct();
        float[] pd0 = padsFor(curMode());
        dragL = pd0[0]; dragR = pd0[1];
        dragPad = Math.max(0, Math.min(40, cfg.getInt(P() + "botpad", 0) + 36));
        dragH = Math.max(1, kvView.getHeight());
        dragWidthChanged = dragHeightChanged = dragPadChanged = resizeDirty = false;
        // Reserve the room the keyboard can grow into, once. The window then stays one size for the whole
        // session and the app behind it is not laid out again on every frame of the drag.
        float den = getResources().getDisplayMetrics().density;
        int entryH = Math.max(1, kvView.getHeight());
        int maxH = Math.round(entryH * (160f / Math.max(80f, dragPctH))) + Math.round(40f * den);
        int screenH = getResources().getDisplayMetrics().heightPixels;
        resizeHeadroomPx = Math.max(0, Math.min(maxH, Math.round(screenH * 0.6f)) - entryH);
        root.setMinimumHeight(entryH + resizeHeadroomPx);
        resizer = new ResizeOverlay(this, activeTheme(), kvView);
        resizer.setBadge(resizeBadge());
        resizer.setBottomInset(Math.round(dragPad) * den);
        resizer.setListener(new ResizeOverlay.Listener() {
            @Override public boolean onResize(int handle, float dx, float dy) { return resizeBy(handle, dx, dy); }
            @Override public void onResizeEnd() { commitResize(); }
            @Override public void onReset() { resetResize(); }
            @Override public void onApply() { commitResize(); closeResizer(); }
        });
        snapShown();
        resizer.setAlpha(0f);
        resizer.setScaleX(0.97f);
        resizer.setScaleY(0.97f);
        root.addView(resizer, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.BOTTOM));
        resizer.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(Glide.IN_MS).setInterpolator(Glide.overshoot()).withLayer().start();
    }

    /** Writes where the keyboard sits to the log: kv top, bottom, root and window heights, fill under the keys. */
    private void logGeometry(String tag) {
        try {
            if (kvView == null || root == null || inputRoot == null || navFill == null) return;
            int[] loc = new int[2], kl = new int[2];
            inputRoot.getLocationOnScreen(loc);
            kvView.getLocationOnScreen(kl);
            Diag.geo(tag, Build.VERSION.SDK_INT, getResources().getDisplayMetrics().heightPixels, loc[1], inputRoot.getHeight(),
                    root.getHeight(), kvView.getTop(), kvView.getBottom(), kl[1], kvView.getHeight(), navFill.getLayoutParams().height,
                    resizeHeadroomPx, Math.round(dragPctH), Math.round(dragPad));
        } catch (RuntimeException ignored) { }
    }

    private void closeResizer() {
        if (resizeAnim != null) { resizeAnim.cancel(); resizeAnim = null; }
        final ResizeOverlay r = resizer;
        resizer = null;
        resizeHeadroomPx = 0;
        if (root != null) { root.setMinimumHeight(0); root.requestLayout(); }
        if (r == null || root == null) return;
        final FrameLayout rt = root;
        r.animate().alpha(0f).scaleX(0.98f).scaleY(0.98f).setDuration(Glide.FADE_OUT_MS).setInterpolator(Glide.decel()).withLayer()
                .withEndAction(new Runnable() { @Override public void run() { rt.removeView(r); } }).start();
    }

    /** Applies one edge drag. Returns false when a limit clamped the requested delta. */
    private boolean resizeBy(int handle, float dx, float dy) {
        if (kv == null || kvView == null) return false;
        if (resizeAnim != null && resizeAnim.isRunning()) resizeAnim.cancel();
        boolean ok = true;

        float mul = Ui.heightMul(this);
        float den = getResources().getDisplayMetrics().density;
        if (handle == ResizeOverlay.TOP) {
            // The top edge follows the finger. The bottom edge and the bottom padding stay where they are.
            float[] t = ResizeMath.topDrag(heightFn, dragH, Math.round(dragPad), dy, mul, 80f, 160f);
            if (!Float.isNaN(t[0])) {
                if (t[2] != 0f) ok = false;
                if (Float.compare(t[0], dragPctH) != 0) {
                    dragPctH = t[0];
                    dragH = t[1];
                    dragHeightChanged = resizeDirty = true;
                    requestFrame(false);
                }
            }
        } else if (handle == ResizeOverlay.BOTTOM) {
            // The bottom edge follows the finger. The top edge stays: the padding under the keys takes or gives the
            // room, and the keys rescale to fit, so this is a bottom resize and not a second top handle.
            float[] bd = ResizeMath.bottomDrag(heightFn, dragH, dragPad, dy, den, mul, 80f, 160f, 40f);
            if (!Float.isNaN(bd[1])) {
                if (bd[2] != 0f) ok = false;
                if (bd[0] != dragPad || bd[1] != dragPctH) {
                    dragPad = bd[0];
                    dragPctH = bd[1];
                    dragHeightChanged = dragPadChanged = resizeDirty = true;
                    requestFrame(false);
                }
            }
        }

        if (handle == ResizeOverlay.LEFT || handle == ResizeOverlay.RIGHT) {
            // Each side moves on its own. The board keeps at least half the screen, and a one-hand rail keeps its width.
            int mode = curMode();
            float step = dx / dragTotalW * 100f;
            if (handle == ResizeOverlay.LEFT) {
                float want = dragL + step;
                float cl = ResizeMath.clampSide(want, mode == 2 ? railPct() : 0f, dragR);
                if (cl != want) ok = false;
                if (Float.compare(cl, dragL) != 0) { dragL = cl; dragWidthChanged = resizeDirty = true; requestFrame(true); }
            } else {
                float want = dragR - step;
                float cl = ResizeMath.clampSide(want, mode == 1 ? railPct() : 0f, dragL);
                if (cl != want) ok = false;
                if (Float.compare(cl, dragR) != 0) { dragR = cl; dragWidthChanged = resizeDirty = true; requestFrame(true); }
            }
        }
        if (resizer != null) resizer.setBadge(resizeBadge());
        return ok;
    }

    /** The key scale that makes the board exactly targetPx tall with the given bottom padding. */
    private float scaleForHeight(float targetPx, int padDp) {
        float s = ResizeMath.solveScale(targetPx, kv.heightFor(1f, padDp), kv.heightFor(2f, padDp));
        return Float.isNaN(s) ? dragPctH / 100f * Ui.heightMul(this) : s;
    }

    /** Applies pending size changes once per display frame instead of once per touch event. */
    private void requestFrame(boolean width) {
        if (width) frameWidth = true;
        if (!framePending && kvView != null) { framePending = true; kvView.postOnAnimation(frameRun); }
    }

    /** Persists the size reached by the last drag. The surface stays open until Apply. */
    private void commitResize() {
        logGeometry("resize");
        if (resizeDirty) {
            SharedPreferences.Editor ed = cfg.edit();
            if (dragHeightChanged) ed.putInt("height", Math.round(dragPctH));
            if (dragWidthChanged) {
                int mode = curMode();
                ed.putInt("padl" + mode, Math.round(dragL * 10f)).putInt("padr" + mode, Math.round(dragR * 10f));
                ed.putInt("width", Math.max(50, Math.min(100, Math.round(100f - dragL - dragR))));
            }
            if (dragPadChanged) ed.putInt(P() + "botpad", Math.round(dragPad) - 36);
            ed.apply();
            if (dragHeightChanged && kv != null) kv.setHeightScale(dragPctH / 100f * Ui.heightMul(this));
            if (dragPadChanged && kv != null) kv.setBottomPad(Math.round(dragPad));
            if (dragWidthChanged) {
                boolean arrived = dragShow[0] == dragPctH && dragShow[1] == dragPad && dragShow[2] == dragL && dragShow[3] == dragR;
                if (arrived) { ohApplied = -1; applyOneHand(false); } else commitPending = true;
            }
            dragWidthChanged = dragHeightChanged = dragPadChanged = false;
            resizeDirty = false;
        }
        if (resizer != null) resizer.setBadge(resizeBadge());
    }

    private void resetResize() {
        if (resizeAnim != null) { resizeAnim.cancel(); resizeAnim = null; }
        if (kv == null || kvView == null) return;
        final int ol = kvView.getLeft(), ot = kvView.getTop(), ow = kvView.getWidth(), oh = kvView.getHeight();
        final int sl = side != null ? side.getLeft() : 0, st = side != null ? side.getTop() : 0;
        final int sw = side != null ? side.getWidth() : 0, sh = side != null ? side.getHeight() : 0;
        float[] def = defaultPads(curMode());
        dragPctH = 100f; dragL = def[0]; dragR = def[1]; dragPad = 0f;
        dragH = kv.heightFor(Ui.heightMul(this), 0);
        int mode = curMode();
        cfg.edit().putInt("height", 100).putInt("padl" + mode, Math.round(dragL * 10f)).putInt("padr" + mode, Math.round(dragR * 10f))
                .putInt("width", Math.max(50, Math.min(100, Math.round(100f - dragL - dragR)))).putInt(P() + "botpad", 0).apply();
        snapShown();
        applyShown();
        ohApplied = -1;
        applyOneHand(false);
        dragWidthChanged = dragHeightChanged = dragPadChanged = resizeDirty = false;
        // The final layout is in place; the old look glides away like the one-hand transition does.
        ohAnimEnd = SystemClock.uptimeMillis() + 500L;
        final Runnable tick = new Runnable() { @Override public void run() { if (resizer != null) resizer.invalidate(); } };
        Glide.flip(kvView, ol, ot, ow, oh, tick);
        if (side != null) Glide.flip(side, sl, st, sw, sh, null);
        if (resizer != null) resizer.setBadge(resizeBadge());
    }

    /** Back to the normal keyboard: leaves one-handed mode and keeps the user's own height, width and padding. */
    private void restoreNormal() {
        closeResizer();
        setOneHandMode(0);
    }

    private String resizeBadge() {
        return Math.round(dragPctH) + "% \u00D7 " + Math.round(100f - dragL - dragR) + "%";
    }

    private FrameLayout.LayoutParams panelParams() {
        float[] pd = padsFor(curMode());
        int total = Math.max(1, getResources().getDisplayMetrics().widthPixels);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.BOTTOM);
        lp.leftMargin = Math.round(total * pd[0] / 100f);
        lp.rightMargin = Math.round(total * pd[1] / 100f);
        return lp;
    }

    private void applyOneHand(boolean animate) {
        if (root == null || kv == null) return;
        int total = getResources().getDisplayMetrics().widthPixels;
        int mode = curMode();
        float[] pd = padsFor(mode);
        kv.setOneHand(oneHand);
        if (!animate && SystemClock.uptimeMillis() > ohAnimEnd) settleOneHand(mode);
        final int lm = Math.round(total * pd[0] / 100f), rm = Math.round(total * pd[1] / 100f);
        long key = ((long) mode << 56) ^ ((long) Math.round(pd[0] * 10f) << 40) ^ ((long) Math.round(pd[1] * 10f) << 24) ^ total;
        if (key == ohApplied) return;
        int prev = ohMode;
        ohApplied = key; ohMode = mode;
        final int kw = total - lm - rm, free = mode == 2 ? lm : mode == 1 ? rm : 0;
        // Where the board and the rail are drawn right now, transforms included, so an exit can start from exactly
        // that look, even when Reset is tapped in the middle of another glide.
        final float osx = kvView.getScaleX();
        final float oldL = kvView.getLeft() + kvView.getTranslationX() + kvView.getPivotX() * (1f - osx);
        final float oldW = kvView.getWidth() * osx;
        final float oldRail = side != null ? side.getWidth() : 0f;
        final float oldRailTx = side != null ? side.getTranslationX() : 0f;
        final float kf = kw / (float) total;
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) kvView.getLayoutParams();
        lp.width = ViewGroup.LayoutParams.MATCH_PARENT; lp.leftMargin = lm; lp.rightMargin = rm; lp.gravity = Gravity.BOTTOM;
        if (mode != 0) {
            if (side == null) {
                side = new SideBar(this, activeTheme());
                side.setMate(kvView);
                side.setListener(new SideBar.Listener() {
                    @Override public void onResizeOpen() { openResizer(); }
                    @Override public void onNormal() { restoreNormal(); }
                });
                root.addView(side, new FrameLayout.LayoutParams(free, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.BOTTOM));
            }
            FrameLayout.LayoutParams sp = (FrameLayout.LayoutParams) side.getLayoutParams();
            sp.width = free; sp.gravity = (mode == 2 ? Gravity.START : Gravity.END) | Gravity.BOTTOM;
            side.setLayoutParams(sp);
            side.setVisibility(View.VISIBLE);
        }
        kvView.setLayoutParams(lp);
        kvView.animate().cancel(); kvView.setScaleX(1f); kvView.setTranslationX(0f);
        dropLayers();
        if (side != null) {
            side.animate().cancel(); side.setAlpha(1f); side.setTranslationX(0f);
            if (mode == 0 && !(animate && prev != 0)) side.setVisibility(View.GONE);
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
            kvView.setScaleX(1f / kf);
            kvView.animate().scaleX(1f).setDuration(340).setInterpolator(new OvershootInterpolator(0.8f)).start();
            // Glide only, no fade: the rail slides in from its own side like the board itself.
            side.setTranslationX(mode == 2 ? -dist * 0.6f : dist * 0.6f);
            side.animate().translationX(0f).setStartDelay(60).setDuration(300).setInterpolator(dec).start();
        } else if (mode == 0) {
            // Leaving one-handed mode. The normal layout is already applied, so the board starts from the exact
            // rectangle it was drawn in a moment ago and glides out to its normal bounds, and the rail glides
            // fully off its own side at the same time. Same duration and layers as the entrance, with a plain
            // decelerate: an overshoot here would push the board past the screen edge, where it is clipped and
            // reads as a jitter.
            final float nw = Math.max(1, kw);
            final boolean known = oldW > 0f;
            final float fromW = known ? oldW : total * oneHandFrac();
            final float fromL = known ? oldL : (prev == 2 ? total - fromW : 0f);
            kvView.setPivotX(0f);
            kvView.setScaleX(fromW / nw);
            kvView.setTranslationX(fromL - lm);
            kvView.animate().scaleX(1f).translationX(0f).setDuration(Glide.IN_MS).setInterpolator(Glide.decel()).start();
            if (side != null) {
                final float rail = oldRail > 0f ? oldRail : total * (1f - oneHandFrac());
                side.setVisibility(View.VISIBLE);
                side.setTranslationX(oldRailTx);
                side.animate().translationX(prev == 2 ? -rail : rail).setDuration(Glide.IN_MS).setInterpolator(Glide.decel()).withEndAction(new Runnable() {
                    @Override public void run() { if (ohMode == 0 && side != null) { side.setVisibility(View.GONE); side.setAlpha(1f); side.setTranslationX(0f); } }
                }).start();
            }
        } else {
            kvView.setTranslationX(mode == 2 ? -dist : dist);
            kvView.animate().translationX(0f).setDuration(380).setInterpolator(new OvershootInterpolator(0.7f)).start();
            side.setTranslationX(mode == 2 ? dist : -dist);
            side.animate().translationX(0f).setDuration(380).setInterpolator(new OvershootInterpolator(0.7f)).start();
        }
    }

    private void dropLayers() {
        if (kvView != null && kvView.getLayerType() != View.LAYER_TYPE_NONE) kvView.setLayerType(View.LAYER_TYPE_NONE, null);
        if (side != null && side.getLayerType() != View.LAYER_TYPE_NONE) side.setLayerType(View.LAYER_TYPE_NONE, null);
    }

    private final Runnable settleR = new Runnable() { @Override public void run() { dropLayers(); repairOneHand(); } };

    private void repairOneHand() {
        if (root == null || kv == null || kvView == null || resizer != null || SystemClock.uptimeMillis() <= ohAnimEnd) return;
        int mode = curMode();
        float[] pd = padsFor(mode);
        int total = Math.max(1, getResources().getDisplayMetrics().widthPixels);
        int lm = Math.round(total * pd[0] / 100f), rm = Math.round(total * pd[1] / 100f);
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) kvView.getLayoutParams();
        if (lp.leftMargin != lm || lp.rightMargin != rm || lp.width != ViewGroup.LayoutParams.MATCH_PARENT || (mode != 0 && side == null)) { ohApplied = -1; applyOneHand(false); return; }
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

    /** Normal clipboard panel: full keyboard height at the bottom, side margins from
     *  the one-hand mode insets. Height is explicit px (never MATCH_PARENT) so the
     *  panel can never inflate the IME window. */
    private FrameLayout.LayoutParams clipPanelParams() {
        float[] pd = padsFor(curMode());
        int total = Math.max(1, getResources().getDisplayMetrics().widthPixels);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, clipH), Gravity.BOTTOM);
        lp.leftMargin = Math.round(total * pd[0] / 100f);
        lp.rightMargin = Math.round(total * pd[1] / 100f);
        return lp;
    }

    private void applyClipLp(float f) {
        if (clipPanel == null) return;
        ViewGroup.LayoutParams cur = clipPanel.getLayoutParams();
        FrameLayout.LayoutParams lp = cur instanceof FrameLayout.LayoutParams ? (FrameLayout.LayoutParams) cur : clipPanelParams();
        lp.height = Math.round(clipH * (1f - 0.42f * f));
        lp.bottomMargin = Math.round(clipH * f);
        clipPanel.setLayoutParams(lp);
    }


    /** Search mode (FUTO-style): panel shrinks to a block directly above the keyboard;
     *  the keyboard below keeps its exact size and bottom position throughout. */
    private void enterSearchLayout() {
        if (clipSearchLayout || clipPanel == null || kvView == null) return;
        clipSearchLayout = true;
        applyClipLp(1f);
        float dy = 20 * getResources().getDisplayMetrics().density;
        Glide.in(clipPanel, dy);
    }

    /** Collapse from search straight to the keyboard typing view with the same
     *  spring curve and speed as entering search; the clipboard overlay goes away. */
    private void collapseSearchToKeyboard() {
        if (!clipShown || clipPanel == null) return;
        if (side != null && oneHand != 0) side.setVisibility(View.VISIBLE);
        clipShown = false;
        clipSearchLayout = false;
        Glide.cancel(clipPanel);
        clipPanel.setTouchable(false);
        if (kvView != null) { kvView.animate().cancel(); kvView.setVisibility(View.VISIBLE); kvView.setAlpha(1f); }
        float dy = 20 * getResources().getDisplayMetrics().density;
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

    private void showClips() {
        if (clipShown || root == null || kv == null) return;
        if (side != null) side.setVisibility(View.GONE);
        if (emojiShown) hideEmoji(false);
        if (clipPanel != null && clipH != kvView.getHeight()) { root.removeView(clipPanel); clipPanel = null; }
        if (clipPanel == null) {
            clipH = kvView.getHeight();
            clipPanel = new ClipView(this, activeTheme(), clipH);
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
        if (clipSearchLayout) { clipSearchLayout = false; applyClipLp(0f); }
        clipPanel.setSwipe(cfg.getBoolean("clip_swipe", true), !"r".equals(cfg.getString("clip_swipedir", "l")));
        clipPanel.open(clipStore, cfg.getBoolean("clip_hist", true));
        clipSearchLayout = false;
        applyClipLp(0f);
        float dy = 20 * getResources().getDisplayMetrics().density;
        Glide.in(clipPanel, dy);
        kv.cancelTouches();
        clipShown = true;
    }

    private void hideClips(boolean animate) {
        if (!clipShown || clipPanel == null) return;
        if (side != null && oneHand != 0) side.setVisibility(View.VISIBLE);
        clipSearchLayout = false;
        clipShown = false;
        clipPanel.resetSearch();
        Glide.cancel(clipPanel);
        if (kvView != null) { kvView.animate().cancel(); kvView.setVisibility(View.VISIBLE); kvView.setAlpha(1f); }
        if (!animate) {
            applyClipLp(0f);
            clipPanel.setVisibility(View.GONE);
            return;
        }
        float dy = 20 * getResources().getDisplayMetrics().density;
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
        if (!ownPruned) { ownPruned = true; learner.pruneOwn(new Learner.Has() { @Override public boolean has(String x) { return lx.contains(x); } }); }
        if (lx.contains(w)) return 0;
        if (lx.n < 15000 || w.length() < 3) return 1;
        int odd = lx.unseenTriples(w);
        if (odd >= 2) return 5;
        boolean[] cut = new boolean[1];
        String c = w.equals(lastCorrFor) ? lastCorr : lx.correct(w, 15_000_000L, cut);
        if (cut[0]) return 5;
        return c != null || odd == 1 ? 2 : 1;
    }

    private void spellRefresh(InputConnection ic) {
        CharSequence b = tb(ic, 32);
        int e = b == null ? 0 : b.length(), st = e;
        while (st > 0 && Learner.wordChar(b.charAt(st - 1))) st--;
        prefix = b == null ? "" : b.subSequence(st, e).toString();
        for (int i = 0; i < 3; i++) { shown[i] = null; commit[i] = null; }
        kv.setSuggestions(null, null, null);
        if (prefix.length() < 2) return;
        if (spell == null) spell = new SysSpell();
        spell.ask(this, lay.tag, prefix, new SysSpell.Cb() {
            @Override public void got(final String word, final String[] sug) {
                h.post(new Runnable() {
                    @Override public void run() {
                        if (kv == null || !word.equals(prefix)) return;
                        boolean up = Character.isUpperCase(word.charAt(0));
                        for (int i = 0; i < 3; i++) { String w = i < sug.length ? sug[i] : null; shown[i] = w == null ? null : (up ? cap(w) : w); commit[i] = shown[i]; }
                        kv.setSuggestions(shown[0], shown[1], shown[2]);
                    }
                });
            }
        });
    }

    private void applyImport() {
        File f = new File(getFilesDir(), "import.json");
        if (!f.exists()) return;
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
                saveLearned();
            }
            if (c != null) { ClipStore store = cs(); store.load(c); store.touchAll(nowMin()); saveClips(); }
        } catch (IOException | JSONException | RuntimeException ignored) { }
        f.delete();
    }

    private File learnFile() { return new File(getFilesDir(), LearnStore.FILE); }

    private Thread learnLoader;
    private volatile String[] learnRaw;
    private int learnGen, learnLoadGen;
    private boolean learnFirst;
    private long learnRetryAt;

    private void loadLearned() {
        if (!learnFile().exists()) { applyLearned(null, true); return; }
        learnLocked = true;
        learnFirst = true;
        startLearnLoad();
    }

    private void startLearnLoad() {
        if (learnLoader != null) return;
        final File f = learnFile();
        learnRaw = null; learnLoadGen = learnGen;
        Thread t = new Thread(new Runnable() { @Override public void run() {
            String[] v;
            try { v = LearnStore.read(f); } catch (RuntimeException e) { v = LearnStore.LOCKED; }
            learnRaw = v;
        } }, "lb-learn");
        t.setPriority(Thread.MIN_PRIORITY);
        learnLoader = t;
        t.start();
    }

    private void collectLearn(long waitMs) {
        Thread t = learnLoader;
        if (t == null) return;
        if (t.isAlive()) {
            if (waitMs <= 0) return;
            try { t.join(waitMs); } catch (InterruptedException e) { Thread.currentThread().interrupt(); return; }
            if (t.isAlive()) return;
        }
        learnLoader = null;
        String[] v = learnRaw; learnRaw = null;
        boolean first = learnFirst; learnFirst = false;
        if (learnLoadGen != learnGen) return;
        applyLearned(v, first);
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
        bg().post(new Runnable() { @Override public void run() {
            try { LearnStore.write(f, snap, q); }
            catch (IOException | RuntimeException e) { h.post(new Runnable() { @Override public void run() { learner.markAllDirty(); } }); }
        } });
    }

    private void showEmoji() {
        if (emojiShown || root == null || kv == null) return;
        if (clipShown) hideClips(false);
        if (emoji != null && emojiH != kvView.getHeight()) { root.removeView(emoji); emoji = null; }
        if (emoji == null) {
            emojiH = kvView.getHeight();
            emoji = new EmojiView(this, activeTheme(), emojiH);
            emoji.setListener(new EmojiView.Listener() {
                @Override public void onEmoji(String e) { pickEmoji(e); }
                @Override public void onBack() { MysticLightIme.this.onBack(); }
                @Override public void onAbc() { hideEmoji(true); }
            });
            root.addView(emoji, panelParams());
        }
        emoji.open(state.getString("recent", ""));
        float dy = 20 * getResources().getDisplayMetrics().density;
        kvView.animate().cancel();
        Glide.in(emoji, dy);
        kv.cancelTouches();
        Glide.fade(kvView, 0f, Glide.FADE_OUT_MS, new Runnable() {
            @Override public void run() { if (emojiShown) kvView.setVisibility(View.INVISIBLE); }
        });
        emojiShown = true;
    }

    private void hideEmoji(boolean animate) {
        if (!emojiShown || emoji == null) return;
        emojiShown = false;
        emoji.animate().cancel(); kvView.animate().cancel();
        kvView.setVisibility(View.VISIBLE);
        if (!animate) { emoji.setVisibility(View.GONE); kvView.setAlpha(1f); return; }
        float dy = 20 * getResources().getDisplayMetrics().density;
        kvView.setAlpha(0f);
        Glide.fade(kvView, 1f, Glide.FOLLOW_MS, null);
        Glide.out(emoji, dy, new Runnable() {
            @Override public void run() { if (!emojiShown) emoji.setVisibility(View.GONE); }
        });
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

    @Override public void onSuggest(int i) { typed(); try { onSuggestImpl(i); } catch (RuntimeException e) { Diag.save(this, e); } }

    private void onSuggestImpl(int i) {
        if ((!suggestOn && !(fieldOk && !lay.own())) || i < 0 || i > 2 || commit[i] == null) return;
        InputConnection ic = getCurrentInputConnection();
        String t = commit[i];
        if (ic == null || t == null || t.isEmpty()) return;
        if (swipeAlt) { ic.deleteSurroundingText(swipeLen, 0); swipeAlt = false; }
        else if (!prefix.isEmpty()) {
            ic.deleteSurroundingText(prefix.length(), 0);
            if (t.equalsIgnoreCase(prefix) || (i == 0 && t.equals(prefix))) learn(prefix.toLowerCase(Locale.ROOT));
        }
        observe(tb(ic, 32), t.toLowerCase(Locale.ROOT));
        ic.commitText(t + " ", 1);
        afterPunct = 0; acArmed = false; trailAutoSpace = true; clearWord(); capsNeed = true;
        shiftManual = false;
        schedule();
    }

    private String enterLabel() {
        if (ei == null || (ei.imeOptions & EditorInfo.IME_FLAG_NO_ENTER_ACTION) != 0) return null;
        return (ei.imeOptions & EditorInfo.IME_MASK_ACTION) == EditorInfo.IME_ACTION_SEARCH ? KbText.t("Найти") : null;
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
        if (ic == null || kv == null) return;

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

        setChip(clipNow && prefix.isEmpty() ? chipTxt : null);
        for (int i = 0; i < 3; i++) { shown[i] = null; commit[i] = null; }
        final String pvw = b == null ? null : Learner.prevWord(b, b.length(), 32);
        final String pvp = b == null || b.length() < prefix.length() ? null : Learner.prevWord(b, b.length() - prefix.length(), 32);
        swipe.setPrev(pvw);
        if (prefix.isEmpty()) {

            int n = 0;
            String pv = pvw;
            if (pv != null) n = learner.next(pv, nxt, 0);
            n = learner.frequent(nxt, n, 3);
            boolean latin = lay.id.equals("en") || lay.id.equals("hinglish");
            String[] d = latin ? DEF_EN : new String[0];
            for (int i = 0; n < 3 && i < d.length; i++) {
                boolean dup = false;
                for (int j = 0; j < n; j++) if (nxt[j].equals(d[i])) dup = true;
                if (!dup) nxt[n++] = d[i];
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
                int m = lex.suggest(low, cand);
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
        corrJob = new Runnable() {
            @Override public void run() {
                final String r = lex.correct(low, 150_000_000L, snap, cx);
                h.post(new Runnable() {
                    @Override public void run() {
                        lastCorrFor = low; lastCorr = r;
                        if (low.equals(prefix.toLowerCase(Locale.ROOT))) schedule();
                    }
                });
            }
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
