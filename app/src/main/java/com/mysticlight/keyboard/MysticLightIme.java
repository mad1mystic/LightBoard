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
    private static final long CLIP_TTL = 60_000L, FOREGROUND_CLIP_TTL = 1_000L;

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
        swipe = new SwipeDecoder();
        swipe.setLearner(learner);
        emoji = null; emojiShown = false; emojiSearch = false; clipPanel = null; clipShown = false; side = null; num = null; numOpen = false; ohApplied = -1; ohMode = 0; autofill = null; bgView = null; bgLoaded = 0L;
        if (r == null || fill == null || Build.VERSION.SDK_INT < 35 || r.getHeight() <= 0) return;
        int pp = cfg.getInt("panelPct", Ui.defPanelPct(material)), kp = cfg.getInt("keyPct", 100);
        if (material) { gtheme.setMaterial(this, darkNow, schemeNow(), colorOf(0), colorOf(1), colorOf(2), colorOf(3), pp, kp); changed = true; }
        else changed = theme.set(darkNow, blurNow, pp, colorOf(0), colorOf(1), colorOf(2), colorOf(3), kp);
        if (changed) {
        if (blur != null) blur.setWanted(!floating && cfg.getBoolean("blur", !material), cfg.getInt("blurDp", 20));
            android.net.Uri u = Pics.latestScreenshot(LightBoardIme.this);
            if (u != null && !u.equals(shotDone)) showImage(u, L10n.t("Скриншот"));
    @Override public void onChar(String s) { if (emojiSearch) { emoji.searchChar(s); return; } try { onCharImpl(s); } catch (RuntimeException e) { Diag.save(this, e); } }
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
    @Override public void onBack() { if (emojiSearch) { emoji.searchBack(); return; } try { onBackImpl(); } catch (RuntimeException e) { Diag.save(this, e); } }
    private void onEnterImpl() {
        if (voiceLive) endVoiceLive(null);
        InputConnection ic = getCurrentInputConnection();
        if (ic == null) return;
        capsNeed = true;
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
    }    @Override public void onEnter() { if (emojiSearch) return; try { onEnterImpl(); } catch (RuntimeException e) { Diag.save(this, e); } }
    @Override public void onSwipe(String[] words, int n) { if (emojiSearch) { if (n > 0) emoji.searchChar(words[0]); return; } try { onSwipeImpl(words, n); } catch (RuntimeException e) { Diag.save(this, e); } }
    @Override public void onHide() { requestHideSelf(0); }
    @Override public void onMic() {
        srRetry = 0;
        if (!listening) { startListening(); return; }
        if (sr == null) { stopListening(); return; }
        try { sr.stopListening(); h.removeCallbacks(voiceStopR); h.postDelayed(voiceStopR, 1200L); }
        catch (RuntimeException e) { stopListening(); }
    }                    else if (code == 12 || code == 13) Toast.makeText(LightBoardIme.this, L10n.t("Распознаватель речи не поддерживает этот язык"), Toast.LENGTH_SHORT).show();
    private void applyOneHand(boolean animate) {
        if (root == null || kv == null) return;
        hideNum(false);
        int total = floating ? fw() : sw();
        boolean land = getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE;
        int mode = (land && !Ui.tablet(this)) ? 0 : oneHand;
        kv.setOneHand(oneHand);
        if (!animate && SystemClock.uptimeMillis() > ohAnimEnd) settleOneHand(mode);
        final int pct = Math.max(55, Math.min(85, cfg.getInt("onehand_w", 80)));
        final float frac = pct / 100f;
        int key = mode == 0 ? 0 : (pct << 24) | (mode << 20) | total;
        if (key == ohApplied) return;
        if (ohAnim != null) ohAnim.cancel();
        int prev = ohMode;
        ohApplied = key; ohMode = mode;
        final int kw = (int) (total * frac), free = total - kw, oldKw = ohKw;
        ohKw = mode == 0 ? 0 : kw;
            FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) kvView.getLayoutParams();
        lp.width = ViewGroup.LayoutParams.MATCH_PARENT; lp.leftMargin = lm; lp.rightMargin = rm; lp.gravity = Gravity.BOTTOM;
        if (mode != 0) {
            if (side == null) {
                side = new SideBar(this, activeTheme());
                side.setMate(kvView);
                side.setListener(new SideBar.Listener() {
                    @Override public void onExpand() { setOneHandMode(0); }
                    @Override public void onFlip() { setOneHandMode(oneHand == 1 ? 2 : 1); }
                    @Override public void onResize(float dx) { resizeOneHand(dx); }
                    @Override public void onResizeEnd() { endResizeOneHand(); }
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
            kvView.setScaleX(1f / frac);
            kvView.animate().scaleX(1f).setDuration(340).setInterpolator(new OvershootInterpolator(0.8f)).start();
            // Glide only, no fade: the rail slides in from its own side like the board itself.
            side.setTranslationX(mode == 2 ? -dist * 0.6f : dist * 0.6f);
            side.animate().translationX(0f).setStartDelay(60).setDuration(300).setInterpolator(dec).start();
        } else if (mode == 0) {
            kvView.setPivotX(prev == 2 ? total : 0f);
            kvView.setScaleX(frac);
            kvView.animate().scaleX(1f).setDuration(280).setInterpolator(dec).start();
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


            if (prev == 0) {
            kvView.setPivotX(mode == 2 ? kw : 0f);
            kvView.setScaleX(1f / kf);
            kvView.animate().scaleX(1f).setDuration(340).setInterpolator(new OvershootInterpolator(0.8f)).start();
            // Glide only, no fade: the rail slides in from its own side like the board itself.
            side.setTranslationX(mode == 2 ? -dist * 0.6f : dist * 0.6f);
            side.animate().translationX(0f).setStartDelay(60).setDuration(300).setInterpolator(dec).start();
        } else if (mode == 0) {
            kvView.setPivotX(prev == 2 ? total : 0f);
            kvView.setScaleX(frac);
            kvView.animate().scaleX(1f).setDuration(280).setInterpolator(dec).start();
            kvView.animate().scaleX(1f).setDuration(340).setInterpolator(new OvershootInterpolator(0.8f)).start();
            // Glide only, no fade: the rail slides in from its own side like the board itself.
            side.setTranslationX(mode == 2 ? -dist * 0.6f : dist * 0.6f);
            side.animate().translationX(0f).setStartDelay(60).setDuration(300).setInterpolator(dec).start();
        } else if (mode == 0) {
            kvView.setPivotX(prev == 2 ? total : 0f);
            kvView.setScaleX(frac);
            kvView.animate().scaleX(1f).setDuration(280).setInterpolator(dec).start();
        clipPanel.setHapticFeedbackEnabled(cfg.getBoolean("haptic", true));
        clipPanel.setSwipe(cfg.getBoolean("clip_swipe", true), !"r".equals(cfg.getString("clip_swipedir", "l")));
    private void hideClips(boolean animate) {
        if (!clipShown || clipPanel == null) return;
        clipShown = false;
        clipPanel.animate().cancel(); kvView.animate().cancel();
        kvView.setVisibility(View.VISIBLE);
        if (!animate) { clipPanel.setVisibility(View.GONE); kvView.setAlpha(1f); return; }
        float dy = 20 * dn();
        kvView.setAlpha(0f);
        kvView.animate().alpha(1f).setDuration(200).start();
        clipPanel.animate().alpha(0f).translationY(dy).setDuration(170).withEndAction(() -> { if (!clipShown && clipPanel != null) clipPanel.setVisibility(View.GONE); }).start();
    }        emoji.setHapticFeedbackEnabled(cfg.getBoolean("haptic", true));
        String start = cfg.getString("gif_start", "e");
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
    }    @Override public void onSuggest(int i) { if (emojiSearch) return; try { onSuggestImpl(i); } catch (RuntimeException e) { Diag.save(this, e); } }
            String two = b == null ? null : Learner.twoBack(b, b.length(), 32);
            if (two != null) n = learner.next(two, nxt, 0);
            if (pv != null) n = learner.next(pv, nxt, n);
            n = unban(nxt, learner.frequent(nxt, n, 3));
            String[] d = lay.id.equals("en") ? DEF_EN : ru ? DEF_RU : new String[0];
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
            String quoted = "“" + prefix + "”";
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
