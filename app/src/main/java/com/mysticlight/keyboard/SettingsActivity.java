package com.mysticlight.keyboard;

import android.Manifest;
import android.app.Activity;
import android.app.Dialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Process;
import android.provider.Settings;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.content.DialogInterface;
import android.view.Window;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import org.json.JSONException;
import org.json.JSONObject;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.Map;

public final class SettingsActivity extends Activity {
    private static final int MATCH = ViewGroup.LayoutParams.MATCH_PARENT, WRAP = ViewGroup.LayoutParams.WRAP_CONTENT, REQ_EXPORT = 41, REQ_IMPORT = 42, REQ_DICT = 43, REQ_BG = 44, REQ_THEME = 45, REQ_THEME_OUT = 46, REQ_ABDIR = 47, REQ_GIFDIR = 48;

    private SharedPreferences prefs;
    private float d;
    private boolean dark, wordsOpen, colorsOpen, resetOpen;
    private SharedPreferences gprefs;
    private String scopePkg, scopeName;
    private int bg, card, tonal, text, muted, line, accent, onAccent, tab;
    private String wordsFilter = "";
    private String pendingScroll;
    private TextView status, lastTitle;
    private volatile boolean busy;
    private ScrollView sv;
    private LinearLayout content;
    private final Handler hd = new Handler(android.os.Looper.getMainLooper());
    private static int started;
    private boolean picking, stopped;
    private final Runnable killR = () -> { die(); };

    private void die() {
        if (busy || picking || started > 0) return;
        prefs.edit().commit();
        Process.killProcess(Process.myPid());
    }

    private String t(String ru) { return L10n.t(ru); }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        gprefs = prefs = new RemotePrefs(this, "lb");
        d = getResources().getDisplayMetrics().density;
        if (b != null) tab = b.getInt("tab", 0);
        Ui.migrateGlobal(prefs);
        Haptic.pct = Math.max(10, Math.min(100, prefs.getInt("hapticpct", 60)));
        Haptic.sliders = prefs.getBoolean("slidervib", true);
        buildShell();
    }

    @Override protected void onSaveInstanceState(Bundle o) { super.onSaveInstanceState(o); o.putInt("tab", tab); }

    @Override protected void onStart() { super.onStart(); started++; stopped = false; hd.removeCallbacks(killR); }

    @Override protected void onStop() { super.onStop(); started--; stopped = true; hd.postDelayed(killR, 400); }

    @Override protected void onDestroy() {
        stopSample();
        super.onDestroy();
        if (isFinishing()) die();
    }

    @Override protected void onResume() {
        super.onResume();
        boolean synced = syncFromKeyboard(), revoked = revokePerms();
        if ((synced || revoked) && content != null) showTab(false);
    }

    private boolean revokePerms() {
        boolean changed = false;
        if (prefs.getBoolean("sms", false) && checkSelfPermission(Manifest.permission.RECEIVE_SMS) != PackageManager.PERMISSION_GRANTED) {
            prefs.edit().putBoolean("sms", false).apply();
            changed = true;
        }
        if (prefs.getBoolean("shots", false) && checkSelfPermission(Pics.imagesPermission()) != PackageManager.PERMISSION_GRANTED) {
            prefs.edit().putBoolean("shots", false).apply();
            changed = true;
        }
        return changed;
    }

    private boolean syncFromKeyboard() {
        SharedPreferences st = keyboardState();
        long ks = st.getLong("mode_t", 0L);
        if (prefs.getLong("mode_t", 0L) > ks) return false;
        int oh = st.getInt("onehand", 0);
        String ohs = oh == 1 ? "left" : oh == 2 ? "right" : "off";
        boolean sp = st.getBoolean("split", false), fl = st.getBoolean("floating", false);
        if (ohs.equals(prefs.getString("onehand", "off")) && sp == prefs.getBoolean("split", false) && fl == prefs.getBoolean("floating", false)) return false;
        prefs.edit().putString("onehand", ohs).putBoolean("split", sp).putBoolean("floating", fl).putLong("mode_t", ks).apply();
        return true;
    }

    private void palette() {
        String at = prefs.getString("app_theme", "auto");
        dark = at.equals("dark") || (at.equals("auto") && (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES);
        setTheme(dark ? R.style.AppThemeDark : R.style.AppTheme);
        Theme th = new Theme();
        th.setMaterial(this, dark, prefs.getString("app_palette", "auto"));
        bg = th.panelTop; card = th.key; tonal = th.spec; text = th.text; muted = th.muted; line = th.div; accent = th.accent; onAccent = th.onAccent;
    }

    private boolean isMaterial() { return !Ui.cupertinoId(prefs.getString("design", "material")); }

    private Dlg dlg() { return new Dlg(); }

    interface Pick { void on(int i); }

    private final class Dlg {
        private final Dialog d = new Dialog(SettingsActivity.this);
        private final LinearLayout box = new LinearLayout(SettingsActivity.this), items = new LinearLayout(SettingsActivity.this), btns = new LinearLayout(SettingsActivity.this);
        private final TextView tt = label("", 20, text, 1);
        private ScrollView sv;

        Dlg() {
            d.requestWindowFeature(Window.FEATURE_NO_TITLE);
            box.setOrientation(LinearLayout.VERTICAL);
            box.setPadding(px(8), px(22), px(8), px(8));
            GradientDrawable g = new GradientDrawable();
            g.setColor(card); g.setStroke(px(2), edge());
            box.setBackground(g);
            tt.setPadding(px(16), 0, px(16), px(8));
            box.addView(tt);
            items.setOrientation(LinearLayout.VERTICAL);
            sv = new ScrollView(SettingsActivity.this) {
                @Override protected void onMeasure(int w, int h) {
                    int cap = (int) (getResources().getDisplayMetrics().heightPixels * 0.6f);
                    super.onMeasure(w, MeasureSpec.makeMeasureSpec(MeasureSpec.getMode(h) == MeasureSpec.UNSPECIFIED ? cap : Math.min(MeasureSpec.getSize(h), cap), MeasureSpec.AT_MOST));
                }
            };
            sv.addView(items);
            box.addView(sv);
            btns.setGravity(Gravity.END);
            box.addView(btns);
            d.setContentView(box);
        }

        Dlg setTitle(String s) { tt.setText(s); return this; }

        Dlg setMessage(String s) {
            TextView m = label(s, 14, muted, 0);
            m.setPadding(px(16), px(4), px(16), px(12));
            items.addView(m);
            return this;
        }

        Dlg addView(View v) { items.addView(v); return this; }

        Dlg setPositiveButton(String s, DialogInterface.OnClickListener l) { btn(s, true, l); return this; }

        Dlg setNegativeButton(String s, DialogInterface.OnClickListener l) { btn(s, false, l); return this; }

        private void btn(String s, boolean main, final DialogInterface.OnClickListener l) {
            TextView b = label(s, 15, accent, main ? 2 : 1);
            b.setPadding(px(18), px(12), px(18), px(12));
            pressableRound(b, Color.TRANSPARENT, Theme.fade(accent, 0.14f), 16, new View.OnClickListener() { @Override public void onClick(View v) { d.dismiss(); if (l != null) l.onClick(d, 0); } });
            btns.addView(b, main ? btns.getChildCount() : 0);
        }

            Dlg setSingleChoice(String[] names, int checked, final Pick pick) {
            for (int i = 0; i < names.length; i++) {
                final int idx = i;
                TextView r = label(names[i], 16, i == checked ? accent : text, i == checked ? 1 : 0);
                r.setSelected(i == checked);
                r.setPadding(px(16), px(14), px(16), px(14));
                pressableRound(r, Color.TRANSPARENT, Theme.fade(accent, 0.14f), 12, v -> { d.dismiss(); pick.on(idx); });
                items.addView(r);
            }
            return this;
        }

        void dismiss() { d.dismiss(); }

        private void reveal() {
            for (int i = 0; i < items.getChildCount(); i++) {
                View v = items.getChildAt(i);
                if (v.isSelected()) { sv.scrollTo(0, Math.max(0, v.getTop() - (sv.getHeight() - v.getHeight()) / 2)); return; }
            }
        }

        void show() {
            d.show();
            sv.post(this::reveal);
            Window w = d.getWindow();
            if (w != null) {
                w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
                w.setLayout(Math.min(px(360), getResources().getDisplayMetrics().widthPixels - px(40)), WRAP);
            }
        }
    }

    private boolean can(Intent i) { return getPackageManager().resolveActivity(i, 0) != null; }

    private FrameLayout host;

    private void buildShell() { buildShell(false); }

    private void buildShell(boolean fade) {
        final View old = fade && host != null && host.getChildCount() > 0 ? host.getChildAt(host.getChildCount() - 1) : null;
        final int sy = fade && sv != null ? sv.getScrollY() : 0;
        migrateDesign();
        L10n.set(prefs.getString("app_lang", "auto"));
        Ui.appBold = prefs.getBoolean("app_bold", false);
        Ui.appFont = prefs.getString("app_font", "sans-serif");
        palette();
        LinearLayout shell = new LinearLayout(this);
        shell.setOrientation(LinearLayout.VERTICAL);
        shell.setBackgroundColor(bg);
        sv = new ScrollView(this);
        sv.setFillViewport(true);
        sv.setVerticalScrollBarEnabled(false);
        content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(px(16), px(12), px(16), px(24));
        final boolean wide = getResources().getConfiguration().screenWidthDp >= 600;
        final int cap = px(960);
        final FrameLayout box = new FrameLayout(this) {
            @Override protected void onMeasure(int w, int h) {
                if (wide && MeasureSpec.getSize(w) > cap) w = MeasureSpec.makeMeasureSpec(cap, MeasureSpec.EXACTLY);
                super.onMeasure(w, h);
            }
        };
        if (wide) content.setPadding(px(28), px(20), px(28), px(32));
        box.addView(content, new FrameLayout.LayoutParams(MATCH, WRAP));
        sv.addView(box, new FrameLayout.LayoutParams(MATCH, WRAP, Gravity.CENTER_HORIZONTAL));
        final NavBarView nav = new NavBarView(this, new String[]{t("Начало"), t("Вид"), t("Ввод"), t("Данные"), t("Ещё")}, card, text, muted, tonal, wide ? (getResources().getConfiguration().screenWidthDp >= 840 ? 232 : 200) : 0);
        nav.select(tab);
        navBar = nav;
        sIndex = null;
        nav.setListener(new NavBarView.Listener() { @Override public void onTab(int i) {
            if (i == tab) { sv.smoothScrollTo(0, 0); return; }
            tab = i; neonOpen = bordersOpen = symbolsOpen = false; showTab(true);
        } });
        final FrameLayout navWrap = new FrameLayout(this);
        navWrap.setBackgroundColor(card);
        if (wide) {
            navWrap.addView(nav, new FrameLayout.LayoutParams(WRAP, MATCH));
            shell.setOrientation(LinearLayout.HORIZONTAL);
            shell.addView(navWrap, new LinearLayout.LayoutParams(WRAP, MATCH));
            shell.addView(sv, new LinearLayout.LayoutParams(0, MATCH, 1f));
        } else {
            navWrap.addView(nav, new FrameLayout.LayoutParams(MATCH, WRAP));
            shell.addView(sv, new LinearLayout.LayoutParams(MATCH, 0, 1f));
            shell.addView(navWrap, new LinearLayout.LayoutParams(MATCH, WRAP));
        }
        shell.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
            @SuppressWarnings("deprecation")
            @Override public android.view.WindowInsets onApplyWindowInsets(View v, android.view.WindowInsets in) {
                int l, t, r, nb, ime = 0;
                if (Build.VERSION.SDK_INT >= 30) {
                    android.graphics.Insets bars = in.getInsets(android.view.WindowInsets.Type.systemBars() | android.view.WindowInsets.Type.displayCutout());
                    l = bars.left; t = bars.top; r = bars.right; nb = bars.bottom;
                    ime = in.getInsets(android.view.WindowInsets.Type.ime()).bottom;
                } else { l = in.getSystemWindowInsetLeft(); t = in.getSystemWindowInsetTop(); r = in.getSystemWindowInsetRight(); nb = in.getSystemWindowInsetBottom(); }
                if (wide) {
                    v.setPadding(l, 0, r, ime > nb ? ime : 0);
                    navWrap.setPadding(0, 0, 0, ime > nb ? 0 : nb);
                    box.setPadding(0, t, 0, ime > nb ? 0 : nb);
                    nav.setRailTop(t);
                } else {
                    v.setPadding(l, t, r, ime > nb ? ime : 0);
                    navWrap.setPadding(0, 0, 0, ime > nb ? 0 : nb);
                }
                return Build.VERSION.SDK_INT >= 30 ? android.view.WindowInsets.CONSUMED : in.consumeSystemWindowInsets();
            }
        });
        getWindow().setStatusBarColor(bg);
        getWindow().setNavigationBarColor(card);
        int fl = getWindow().getDecorView().getSystemUiVisibility();
        fl = dark ? (fl & ~View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR) : (fl | View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR);
        if (Build.VERSION.SDK_INT >= 26) fl = dark ? (fl & ~View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR) : (fl | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        getWindow().getDecorView().setSystemUiVisibility(fl);
        final FrameLayout outer = new FrameLayout(this);
        outer.addView(shell, new FrameLayout.LayoutParams(MATCH, MATCH));
        setContentView(outer);
        shell.requestApplyInsets();
        showTab(false);
        if (old != null) {
            shell.setAlpha(0f);
            shell.animate().alpha(1f).setDuration(220).withEndAction(() -> host.removeView(old)).start();
            sv.post(() -> sv.scrollTo(0, sy));
        }
    }

    private int tabGen;

    private void buildTab() {
        content.removeAllViews();
        status = null;
        switch (tab) {
            case 0: tabHome(); break;
            case 1: tabLook(); break;
            case 2: tabInput(); break;
            case 3: tabData(); break;
            default: tabAbout(); break;
        }
        final String ps = pendingScroll;
        pendingScroll = null;
        if (ps != null) sv.postDelayed(new Runnable() { @Override public void run() { scrollToTag(ps); } }, 90);
    }

    private void showTab(boolean animate) {
        final int gen = ++tabGen;
        sv.animate().cancel();
        if (!animate) {
            sv.setAlpha(1f); sv.setScaleX(1f); sv.setScaleY(1f);
            buildTab();
            return;
        }
        sv.animate().alpha(0f).setDuration(80).setInterpolator(new android.view.animation.AccelerateInterpolator()).withLayer()
                .withEndAction(() -> {
                    if (gen != tabGen) return;
                    buildTab();
                    sv.scrollTo(0, 0);
                    sv.setScaleX(0.94f); sv.setScaleY(0.94f);
                    sv.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(200)
                            .setInterpolator(new android.view.animation.DecelerateInterpolator(1.6f)).withLayer().start();
                }).start();
    }

    private void tabHome() {
        content.addView(title(t("Начало")));
        content.addView(section(t("Подключение")));
        LinearLayout c1 = card();
        row(c1, step(1, t("Включить в настройках"), v -> { try { startActivity(new Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)); } catch (RuntimeException e) { toast(t("Не получилось открыть системные настройки")); } }));
        row(c1, step(2, t("Выбрать клавиатуру"), v -> {
            InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
            if (imm != null) imm.showInputMethodPicker();
        }));
        row(c1, step(3, t("Выбрать раскладку") + ": " + SysLangs.names(this), v -> { openSystemLanguages(); }));
        boolean vi = false, alt = false;
        for (Layouts.L l : SysLangs.enabled(this, null)) { vi |= l.id.equals("vi"); alt |= Ui.altLayout(l.id); }
        if (vi) row(c1, toggle(t("Телекс для вьетнамского"), null, "telex", true, null));
        if (alt) row(c1, segment(t("Раскладка латиницы"), "layvar", "auto", null, "auto", t("Авто"), "qwerty", "QWERTY", "azerty", "AZERTY", "qwertz", "QWERTZ"));
        content.addView(c1);
        status = label("", 13, muted, 0);
        status.setPadding(px(20), px(12), px(20), 0);
        status.setVisibility(View.GONE);
        content.addView(status);

        content.addView(section(t("Проверка ввода")));
        LinearLayout c2 = card();
        EditText test = new EditText(this);
        test.setElegantTextHeight(false);
        test.setHint(t("Нажмите и наберите текст"));
        test.setHintTextColor(muted); test.setTextColor(text);
        test.setBackground(null);
        test.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        test.setMinLines(3);
        test.setGravity(Gravity.TOP);
        test.setPadding(px(20), px(16), px(20), px(16));
        c2.addView(test);
        content.addView(c2);

        if (can(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"))) {
            content.addView(section(t("Словари")));
            LinearLayout cl = card();
            row(cl, step(1, t("Загрузить словарь"), t("Выберите язык: браузер скачает файл словаря"), v -> { downloadDicts(); }));
            row(cl, step(2, t("Импортировать словарь"), t("Подойдёт любой словарь. После импорта исходный файл можно удалить: приложение хранит копию"), v -> { importDict(); }));
            for (String id : dictIds()) row(cl, dictRow(id));
            content.addView(cl);
        }
    }

    private void tabLook() {
        syncFromKeyboard();
        final boolean app = scopePkg != null, material = isMaterial();
        final String p = "";
        final Runnable again = () -> { showTab(false); };
        content.addView(title(t("Вид")));
        if (app) {
            LinearLayout h = card();
            LinearLayout hr = new LinearLayout(this);
            hr.setGravity(Gravity.CENTER_VERTICAL);
            hr.addView(action(scopeName, t("Для отдельных приложений"), v -> { scope(null, null); showTab(true); }), new LinearLayout.LayoutParams(0, WRAP, 1f));
            if (hasOvr(scopePkg)) addRed(hr, t("Сбросить"), v -> { resetKeys("a:" + scopePkg + ":"); showTab(false); });
            row(h, hr);
            content.addView(h);
        }

        content.addView(section(t("Клавиатура")));
        LinearLayout c1 = card();
        final String designNow = Ui.cupertinoId(prefs.getString("design", "material")) ? "cupertino" : "material";
        row(c1, segment(t("Дизайн"), "design", "material", () -> {
            String now = Ui.cupertinoId(prefs.getString("design", "material")) ? "cupertino" : "material";
            Ui.swapDesign(gprefs, designNow, now);
            showTab(false);
        }, "material", "Material", "cupertino", "Cupertino"));
        row(c1, segment(t("Тема"), p + "theme", "auto", null, "auto", t("Авто"), "light", t("Светлая"), "dark", t("Тёмная")));
        row(c1, slider(t("Высота клавиатуры"), p + "height", 100, 80, 160, " %"));
        row(c1, slider(t("Закругление клавиатуры"), p + "panelround", 18, 0, 32, " dp"));
        row(c1, slider(t("Нижний отступ"), p + "botpad", 0, 0, 40, " dp"));
        row(c1, slider(t("Размер шрифта"), p + "font", 100, 70, 140, " %"));
        row(c1, fontRow(t("Шрифт клавиатуры"), p + "kfont", null));
        row(c1, toggle(t("Жирный шрифт"), null, p + "bold", false, null));
        content.addView(c1);

        content.addView(section(material ? t("Оформление Material") : t("Оформление Cupertino")));
        LinearLayout c2 = card();
        row(c2, segment(t("Тема"), p + "theme", "auto", null, "auto", t("Авто"), "light", t("Светлая"), "dark", t("Тёмная")));
        if (material) {
            row(c2, colorRow(t("Цвета клавиатуры"), "g_material", "auto", again));
            colorsSection(c2, "g_");
        } else {
            if (Build.VERSION.SDK_INT >= 31) {
                row(c2, toggle(t("Размытие подложки"), null, "i_blur", false, null));
                row(c2, slider(t("Сила размытия"), "i_blurDp", 20, 0, 40, " dp"));
            }
            row(c2, slider(t("Непрозрачность подложки"), "i_panelPct", 80, 30, 100, " %"));
            colorsSection(c2, "i_");
        }
        row(c2, slider(t("Высота клавиатуры"), "height", 100, 80, 160, " %", false, true));
        row(c2, slider(t("Ширина клавиатуры"), "width", 100, 50, 100, " %", false, true));
        row(c2, segment(t("Валюта"), "currency", "", null, "", t("Авто"), "$", "$", "₹", "₹", "€", "€", "£", "£"));
        row(c2, segment(t("Клавиша точки"), p + "dotpos", "right", null, "right", t("Обычная"), "beforecomma", t("Слева от запятой"), "left", t("Справа от запятой")));
        row(c2, slider(t("Закругление клавиш"), p + "round", Ui.defRound(this, !material), 0, 100, " %"));
        row(c2, slider(t("Закругление клавиатуры"), p + "panelround", material ? 18 : 16, 0, 32, " dp"));
        row(c2, slider(t("Нижний отступ"), p + "botpad", 0, 0, 40, " dp"));
        row(c2, slider(t("Нижний зазор (жесты)"), "gesturegap", 8, 0, 32, " dp"));
        row(c2, toggle(t("Скрыть системную панель клавиатуры"), null, "hidesysbar", false, null));
        row(c2, slider(t("Размер шрифта"), p + "font", 100, 70, 140, " %"));
        row(c2, toggle(t("Жирный шрифт"), null, p + "bold", false, null));
        content.addView(c2);

        if (pendingScroll != null) {
            if (pendingScroll.equals(t("Неоновые клавиши")) || pendingScroll.equals(t("Рамки клавиш")) || pendingScroll.equals(t("Цвета символов"))) neonOpen = true;
        }
        // One consolidated block for neon keys, key borders and symbol colours.
        content.addView(foldHeader(t("Неон, рамки и цвета символов"), 0, again));
        if (neonOpen) {
            LinearLayout cn = card();
            row(cn, neonRow("Shift", p + "neon_shift", again));
            row(cn, neonRow("Tab", p + "neon_tab", again));
            row(cn, neonRow("Enter", p + "neon_enter", again));
            row(cn, neonRow(t("Пробел"), p + "neon_space", again));
            row(cn, neonRow("123", p + "neon_page", again));
            row(cn, neonRow(t("Запятая"), p + "neon_comma", again));
            row(cn, neonRow(t("Точка"), p + "neon_period", again));
            row(cn, neonRow("Backspace", p + "neon_back", again));
            row(cn, slider(t("Свечение"), p + "neon_glow", 60, 0, 100, " %"));
            row(cn, toggle(t("Неоновая вывеска"), null, p + "neon_sign", false, null));
            row(cn, slider(t("Толщина рамки"), p + "neon_bw", 2, 1, 4, " dp"));
            row(cn, neonRow(t("Все клавиши"), p + "bd_all", again));
            for (int i = 0; i < Theme.NEON_KINDS; i++) row(cn, neonRow(NEON_TITLES[i], p + "bd_" + Ui.NEON_IDS[i], again));
            row(cn, neonRow(t("Все остальные клавиши"), p + "bd_other", again));
            row(cn, neonRow(t("Все символы"), p + "sym_all", again));
            row(cn, neonRow(t("Подсказки на клавишах"), p + "sym_hint", again));
            row(cn, neonRow(t("Клавиши страницы ?123"), p + "sym_page", again));
            content.addView(cn);
        }

        content.addView(section(t("Приложения")));
        LinearLayout cApps = card();
        appsSection(cApps);
        content.addView(cApps);

        content.addView(section(t("Клавиши")));
        LinearLayout c3 = card();
        row(c3, slider(t("Закругление клавиш"), p + "round", Ui.defRound(this, !material), 0, 100, " %"));
        toggleGroup(c3, t("Подложки клавиш"), null, p + "keybg", true, slider(t("Ширина подложек"), p + "padw", 100, 60, 120, " %"), slider(t("Высота подложек"), p + "padh", 100, 60, 120, " %"));
        row(c3, toggle(t("Увеличивать при нажатии"), t("Миниатюра буквы над нажатой клавишей"), p + "popup", true, null));
        row(c3, toggle(t("Значок L на пробеле"), null, "logo", false, null));
        row(c3, toggle(t("Показывать ряд цифр"), null, p + "digits", false, null));
        if (!prefs.getBoolean(p + "digits", false)) row(c3, toggle(t("Цифры на клавишах верхнего ряда"), t("Вместе с символами цифры видны, а символ — по удержанию"), p + "hintnum", false, null));
        toggleGroup(c3, t("Символы на клавишах с буквами"), null, p + "hintsym", false, toggle(t("Диакритика при удержании"), t("При удержании буквы сразу выбран диакритический знак, а не символ; символ выбирается сдвигом пальца"), p + "hintdia", true, null));
        content.addView(c3);

        content.addView(section(t("Панель подсказок и меню")));
        LinearLayout c5 = card();
        row(c5, toggle(t("Показывать подсказки"), t("Если выключить, пропадёт и меню над клавишами (кнопка слева на верхней панели)"), p + "words", true, null));
        row(c5, toggle(t("Открывать меню перед набором"), t("Значки видны, пока ничего не набрано"), p + "toolsauto", true, null));
        row(c5, action(t("Порядок кнопок меню"), null, v -> { askMenuOrder(); }));
        if (micInstalled()) toggleGroup(c5, t("Показывать микрофон"), null, p + "mic", true, toggle(t("Поменять местами меню и микрофон"), null, p + "menuswap", false, null));
        row(c5, toggle(t("Отдельная клавиша языка"), t("Рядом с эмодзи, забирает часть пробела"), p + "langkey", false, null));
        row(c5, toggle(t("Глобус вместо смайла"), t("Смайлы — долгим нажатием"), p + "globe", false, () -> {
            if (prefs.getBoolean(p + "globe", false)) prefs.edit().putBoolean(p + "commakey", false).apply();
            showTab(false);
        }));
        row(c5, toggle(t("Запятая вместо смайла"), t("Нажатие — запятая, удержание — смайлы"), p + "commakey", false, () -> {
            if (prefs.getBoolean(p + "commakey", false)) prefs.edit().putBoolean(p + "globe", false).apply();
            showTab(false);
        } }));
        if (!prefs.getBoolean(p + "digits", false)) row(c3, toggle(t("Цифры на клавишах верхнего ряда"), t("Мелкая цифра в углу букв верхнего ряда; вместе с символами цифры видны, а символ — по удержанию"), p + "hintnum", false, null));
        row(c3, toggle(t("Символы на клавишах с буквами"), null, p + "hintsym", false, null));
        row(c3, toggle(t("Увеличивать при нажатии"), t("Миниатюра буквы над нажатой клавишей"), p + "popup", true, null));
        if (material) row(c3, toggle(t("Значок L на пробеле"), null, "g_logo", false, null));
        if (micInstalled()) row(c3, toggle(t("Показывать микрофон"), null, p + "mic", true, again));
        row(c3, toggle(t("Нижняя панель"), t("Смайл/глобус и микрофон под клавишами"), p + "bottombar", false, again));
        if (prefs.getBoolean(p + "bottombar", false)) {
            if (micInstalled() && prefs.getBoolean(p + "mic", true)) row(c3, segment(t("Кнопка микрофона"), "g_micpos", "top", null, "top", t("Сверху"), "bottom", t("Снизу"), "both", t("Везде")));
            row(c3, toggle(t("Поменять местами значки"), null, p + "swapicons", false, null));
        }
        row(c3, toggle(t("Поменять местами меню и микрофон"), null, p + "menuswap", false, null));
        row(c3, toggle(t("Буфер справа от микрофона"), null, "clipright", false, null));
        row(c3, toggle(t("Закреплять буфер в подсказках"), null, "clippin", false, null));
        row(c3, toggle(t("Открывать меню перед набором"), t("Значки видны, пока ничего не набрано"), p + "toolsauto", true, null));
        row(c3, action(t("Порядок кнопок меню"), null, new View.OnClickListener() { @Override public void onClick(View v) { askMenuOrder(); } }));
        content.addView(c3);

        if (app) return;
        content.addView(section(t("Режимы")));
        LinearLayout c4 = card();
        String oh = prefs.getString("onehand", "off");
        plainGroup(c4, t("Режим одной руки"), oh.equals("left") ? t("Слева") : oh.equals("right") ? t("Справа") : t("Выкл"), "onehand",
                segment(t("Режим одной руки"), "onehand", "off", null, "off", t("Выкл"), "left", t("Слева"), "right", t("Справа")), slider(t("Ширина в режиме одной руки"), "onehand_w", 80, 55, 85, " %"));
        row(c4, toggle(t("Разделённая клавиатура"), null, "split", false, null));
        toggleGroup(c4, t("Плавающая клавиатура"), null, "floating", false, slider(t("Размер плавающей клавиатуры"), "float_s", 100, 55, 100, " %"));
        content.addView(c4);

        content.addView(section(t("Приложения")));
        LinearLayout cA = card();
        LinearLayout ar = new LinearLayout(this);
        ar.setGravity(Gravity.CENTER_VERTICAL);
        int n = ovrCount();
        ar.addView(action(t("Для отдельных приложений"), n > 0 ? String.valueOf(n) : null, v -> { askApps(); }), new LinearLayout.LayoutParams(0, WRAP, 1f));
        if (n > 0) addRed(ar, t("Сбросить"), v -> {
            dlg().setTitle(t("Сбросить настройки всех приложений?"))
                    .setPositiveButton(t("Сбросить"), (d, w) -> { resetKeys("a:"); showTab(false); })
                    .setNegativeButton(t("Отмена"), null).show();
        });
        row(cA, ar);
        content.addView(cA);
        themeCard();
    }

    private void scope(String pkg, String name) {
        scopePkg = pkg; scopeName = name;
        prefs = pkg == null ? gprefs : new Scoped(gprefs, "a:" + pkg + ":", true);
    }

    private boolean hasOvr(String pkg) { return gprefs.contains("a:" + pkg + ":_"); }

    private int ovrCount() {
        int n = 0;
        for (String k : gprefs.getAll().keySet()) if (k.startsWith("a:") && k.endsWith(":_")) n++;
        return n;
    }

    private void resetKeys(String prefix) {
        SharedPreferences.Editor ed = gprefs.edit();
        for (String k : gprefs.getAll().keySet()) if (k.startsWith(prefix)) ed.remove(k);
        ed.apply();
    }

    private void askApps() {
        PackageManager pm = getPackageManager();
        final ArrayList<String[]> apps = new ArrayList<>();
        HashSet<String> seen = new HashSet<>();
        for (android.content.pm.ResolveInfo r : pm.queryIntentActivities(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)) {
            String pkg = r.activityInfo.packageName;
            if (!pkg.equals(getPackageName()) && seen.add(pkg)) apps.add(new String[]{String.valueOf(r.loadLabel(pm)), pkg});
        }
        Collections.sort(apps, new java.util.Comparator<String[]>() { @Override public int compare(String[] a, String[] b) { return a[0].compareToIgnoreCase(b[0]); } });
        String[] names = new String[apps.size()];
        for (int i = 0; i < names.length; i++) names[i] = apps.get(i)[0] + (hasOvr(apps.get(i)[1]) ? "  \u2022" : "");
        dlg().setTitle(t("Для отдельных приложений")).setSingleChoice(names, -1, new Pick() { @Override public void on(int i) { scope(apps.get(i)[1], apps.get(i)[0]); showTab(true); } })
                .setNegativeButton(t("Отмена"), null).show();
    }

    private void tabInput() {
        revokePerms();
        content.addView(title(t("Ввод")));

        content.addView(section(t("Текст")));
        LinearLayout c2 = card();
        row(c2, toggle(t("Непрерывный ввод"), null, "swipe", true, null));
        row(c2, toggle(t("Рисовать линию"), null, "trail", true, null));
        row(c2, toggle(t("Автоисправление"), null, "autocorrect", true, null));
        row(c2, toggle(t("Заглавные автоматически"), null, "autocaps", true, null));
        row(c2, toggle(t("Точки автоматически"), t("Двойной пробел ставит точку"), "autoperiod", true, null));
        row(c2, toggle(t("Пробел после . и ,"), null, "autospace", true, null));
        row(c2, toggle(t("Автопарные скобки и кавычки"), null, "autopair", true, null));
        row(c2, toggle(t("Умное тире"), null, "smartdash", false, null));
        row(c2, toggle(t("Цифровая панель по удержанию «123»"), null, "numlong", true, null));
        row(c2, segment(t("Открывать панель эмодзи в"), "gif_start", "e", null, "e", t("Смайлы"), "g", "GIF", "l", t("Последнее")));
        row(c2, toggle(t("Режим инкогнито"), t("Включается удержанием пробела"), "incognito", true, null));
        if (autofillOk())
            row(c2, toggle(t("Автозаполнение"), t("Данные из автозаполнения появляются на панели подсказок"), "autofill", true, null));
        row(c2, toggle(t("Кнопка «Отменить»"), t("Появляется на панели подсказок после стирания и вставки"), "undobtn", true, null));
        row(c2, toggle(t("Приложения в строке подсказок"), t("Кружки приложений вместо подсказок, пока вы не начали печатать"), "appstrip", false, null));
        row(c2, action(t("Выбрать приложения"), t("Последние приложения добавляются сами, до шести кружков"), new View.OnClickListener() { @Override public void onClick(View v) { askApps(); } }));
        if (getPackageManager().hasSystemFeature(PackageManager.FEATURE_TELEPHONY))
            row(c2, toggle(t("Коды из СМС"), t("Код подтверждения из СМС появляется на панели подсказок. Нужен доступ к СМС"), "sms", false, () -> { smsToggled(); }));
        row(c2, toggle(t("Недавние скриншоты в подсказках"), t("Нужен доступ к фото"), "shots", false, () -> { if (prefs.getBoolean("shots", false)) askShots(); }));
        row(c2, toggle(t("Калькулятор"), t("Наберите выражение и «=»: ответ появится сразу, например 12+3*4="), "calc", true, null));
        row(c2, toggle(t("Буфер обмена в подсказках"), null, "clip", true, null));
        if (micInstalled()) row(c2, action(t("Движок голосового ввода"), voiceName(), v -> { askVoiceEngine(); }));
        row(c2, toggle(t("Курсор свайпом по пробелу"), t("Вправо-влево по строке, вверх-вниз по строкам"), "spacecursor", true, null));
        toggleGroup(c2, t("Язык свайпом по пробелу"), t("Свайп по пробелу переключает язык; курсор работает в другом направлении"), "langswipe", false, segment(t("Направление свайпа"), "langswipedir", "v", null, "h", t("Горизонтально"), "v", t("Вертикально")), slider(t("Расстояние переключения"), "langswipedist", 50, 20, 100, " dp"));
        row(c2, toggle(t("Удаление слов свайпом"), t("Свайп влево по «стереть» выделяет и удаляет слова"), "delslide", true, null));
        row(c2, toggle(t("Стереть всё"), t("Свайп вверх по «стереть» и удержание"), "clearall", true, null));
        row(c2, slider(t("Время удержания"), "clearhold", 600, 300, 1500, t(" мс")));
        row(c2, slider(t("Задержка долгого нажатия"), "lpms", 350, 50, 500, t(" мс")));
        content.addView(c2);

        content.addView(section(t("Отклик")));
        LinearLayout c3 = card();
        row(c3, toggle(t("Вибрация"), null, "haptic", true, null));
        row(c3, slider(t("Сила вибрации"), "hapticpct", 60, 10, 100, " %"));
        row(c3, toggle(t("Вибрация на ползунках"), null, "slidervib", true, new Runnable() { @Override public void run() { Haptic.sliders = prefs.getBoolean("slidervib", true); } }));
        row(c3, toggle(t("Звук нажатий"), t("Не звучат в беззвучном режиме"), "sound", false, null));
        row(c3, slider(t("Громкость звука нажатий"), "soundvol2", 30, 0, 100, " %"));
        content.addView(c3);
    }

    private KeySounds preview;

    private String soundName(int i) { return t(ClickSynth.STYLES[i < 0 || i >= ClickSynth.STYLES.length ? 0 : i]); }

    private View soundRow() {
        return action(t("Вариант звука"), soundName(prefs.getInt("sound_style", 0)), v -> {
            final Dlg d = dlg().setTitle(t("Вариант звука"));
            int cur = prefs.getInt("sound_style", 0);
            for (int i = 0; i < ClickSynth.STYLES.length; i++) {
                final int style = i;
                TextView r = label(soundName(i), 16, i == cur ? accent : text, i == cur ? 1 : 0);
                r.setSelected(i == cur);
                r.setPadding(px(16), px(12), px(16), px(12));
                pressableRound(r, i == cur ? Theme.fade(accent, 0.14f) : Color.TRANSPARENT, Theme.fade(accent, 0.24f), 12, x -> {
                    prefs.edit().putInt("sound_style", style).apply();
                    playSample(style);
                    showTab(false);
                    d.dismiss();
                });
                d.addView(r);
            }
            d.show();
        }, false);
    }

    private void playSample(int style) {
        stopSample();
        final KeySounds k = new KeySounds(getApplicationContext(), style);
        preview = k;
        hd.postDelayed(() -> { if (preview == k) k.play(KeySounds.KEY, prefs.getInt("soundvol2", 30) / 100f * KeySounds.MAX_GAIN); }, 200);
    }

    private void stopSample() {
        if (preview != null) { preview.release(); preview = null; }
    }

    private String voiceName() {
        ComponentName cn = ComponentName.unflattenFromString(prefs.getString("voice_engine", ""));
        PackageManager pm = getPackageManager();
        if (cn != null) try { return pm.getServiceInfo(cn, 0).loadLabel(pm).toString(); } catch (PackageManager.NameNotFoundException ignored) { }
        return t("Системный");
    }

    private void askVoiceEngine() {
        PackageManager pm = getPackageManager();
        final java.util.List<android.content.pm.ResolveInfo> l = pm.queryIntentServices(new Intent(android.speech.RecognitionService.SERVICE_INTERFACE), 0);
        String cur = prefs.getString("voice_engine", "");
        String[] names = new String[l.size() + 1];
        names[0] = t("Системный");
        int sel = 0;
        for (int k = 0; k < l.size(); k++) {
            android.content.pm.ServiceInfo si = l.get(k).serviceInfo;
            names[k + 1] = si.loadLabel(pm).toString();
            if (new ComponentName(si.packageName, si.name).flattenToString().equals(cur)) sel = k + 1;
        }
        dlg().setTitle(t("Движок голосового ввода")).setSingleChoice(names, sel, new Pick() { @Override public void on(int k) {
            android.content.pm.ServiceInfo si = k == 0 ? null : l.get(k - 1).serviceInfo;
            prefs.edit().putString("voice_engine", si == null ? "" : new ComponentName(si.packageName, si.name).flattenToString()).apply();
            showTab(false);
        } }).setNegativeButton(t("Отмена"), null).show();
    }

    private boolean micInstalled() { return android.speech.SpeechRecognizer.isRecognitionAvailable(this); }

    private boolean autofillOk() {
        if (Build.VERSION.SDK_INT < 30) return false;
        android.view.autofill.AutofillManager am = getSystemService(android.view.autofill.AutofillManager.class);
        return am != null && am.isAutofillSupported();
    }

    private static final String[] LANG_IDS = {"auto", "en", "uk", "de", "es", "pt", "fr", "it", "tr", "pl", "id", "vi"};
    private static final String[] LANG_NAMES = {null, "English", "Українська", "Deutsch", "Español", "Português", "Français", "Italiano", "Türkçe", "Polski", "Bahasa Indonesia", "Tiếng Việt"};

    private String langName(String id) {
        for (int i = 1; i < LANG_IDS.length; i++) if (LANG_IDS[i].equals(id)) return LANG_NAMES[i];
        return t("Авто");
    }

    private void appLangDialog() {
        String[] names = new String[LANG_IDS.length];
        int cur = 0;
        String c = prefs.getString("app_lang", "auto");
        for (int i = 0; i < names.length; i++) { names[i] = i == 0 ? t("Авто") : LANG_NAMES[i]; if (LANG_IDS[i].equals(c)) cur = i; }
        dlg().setTitle(t("Язык приложения")).setSingleChoice(names, cur, new Pick() { @Override public void on(int i) { prefs.edit().putString("app_lang", LANG_IDS[i]).apply(); buildShell(true); } })
                .setNegativeButton(t("Отмена"), null).show();
    }

    private HashMap<String, String[]> readApps() {
        HashMap<String, String[]> m = new HashMap<>();
        String raw = prefs.getString("apps", "");
        if (!raw.isEmpty()) for (String e : raw.split(";")) {
            String[] f = e.split(":");
            if (f.length == 4) m.put(f[0], new String[]{f[1], f[2], f[3], "-", "-", "-", "-"});
            else if (f.length == 8) m.put(f[0], new String[]{f[1], f[2], f[3], f[4], f[5], f[6], f[7]});
        }
        return m;
    }

    private void writeApps(HashMap<String, String[]> m) {
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, String[]> e : m.entrySet()) {
            String[] f = e.getValue();
            boolean col = false;
            for (int i = 3; i < 7; i++) if (!f[i].equals("-")) col = true;
            if (!col && f[0].equals("-") && f[1].equals("-") && f[2].equals("-")) continue;
            sb.append(e.getKey()).append(':').append(f[0]).append(':').append(f[1]).append(':').append(f[2]);
            if (col) for (int i = 3; i < 7; i++) sb.append(':').append(f[i]);
            sb.append(';');
        }
        prefs.edit().putString("apps", sb.toString()).apply();
    }

    /** Picks the apps pinned to the suggestion strip; the free slots fill with recently used apps. */
    private void askApps() {
        PackageManager pm = getPackageManager();
        Intent main = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        ArrayList<String[]> apps = new ArrayList<>();
        HashSet<String> seen = new HashSet<>();
        for (android.content.pm.ResolveInfo r : pm.queryIntentActivities(main, 0)) {
            if (r.activityInfo == null) continue;
            String p = r.activityInfo.packageName;
            if (p.equals(getPackageName()) || !seen.add(p)) continue;
            apps.add(new String[]{String.valueOf(r.loadLabel(pm)), p});
        }
        Collections.sort(apps, new java.util.Comparator<String[]>() {
            @Override public int compare(String[] a, String[] b) { return a[0].compareToIgnoreCase(b[0]); }
        });
        Dlg d = dlg().setTitle(t("Приложения в подсказках"))
                .setMessage(t("Закреплённые показываются первыми, свободные места занимают приложения, где вы недавно печатали."));
        for (String[] a : apps) d.addView(appSwitch(a[1], a[0]));
        d.setPositiveButton(t("Готово"), null).show();
    }

    private View appSwitch(final String pkg, String name) {
        LinearLayout r = new LinearLayout(this);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(px(16), px(6), px(16), px(6));
        r.addView(label(name, 15, text, 0), new LinearLayout.LayoutParams(0, WRAP, 1f));
        final SwitchView sw = new SwitchView(this, pinned(pkg), accent, onAccent, tonal, muted);
        sw.setListener(new SwitchView.Listener() { @Override public void onChanged(boolean on) {
            StringBuilder sb = new StringBuilder();
            for (String p : readPins()) {
                if (p.equals(pkg)) continue;
                if (sb.length() > 0) sb.append(';');
                sb.append(p);
            }
            if (on) { if (sb.length() > 0) sb.append(';'); sb.append(pkg); }
            prefs.edit().putString("apppins", sb.toString()).apply();
        } });
        r.addView(sw, new LinearLayout.LayoutParams(WRAP, WRAP));
        pressable(r, new View.OnClickListener() { @Override public void onClick(View v) { sw.toggle(); } });
        return r;
    }

    private boolean pinned(String pkg) {
        for (String p : readPins()) if (p.equals(pkg)) return true;
        return false;
    }

    private ArrayList<String> readPins() {
        ArrayList<String> l = new ArrayList<>();
        for (String p : prefs.getString("apppins", "").split(";")) if (!p.isEmpty()) l.add(p);
        return l;
    }

    private void animateOpen(final View v, final boolean open) {
        final ViewGroup.LayoutParams lp = v.getLayoutParams();
        int h0 = v.getHeight();
        if (open) {
            ViewGroup par = (ViewGroup) v.getParent();
            int w = par.getWidth() - par.getPaddingLeft() - par.getPaddingRight();
            if (lp instanceof ViewGroup.MarginLayoutParams) w -= ((ViewGroup.MarginLayoutParams) lp).leftMargin + ((ViewGroup.MarginLayoutParams) lp).rightMargin;
            lp.height = WRAP;
            v.setVisibility(View.VISIBLE);
            v.measure(View.MeasureSpec.makeMeasureSpec(Math.max(1, w), View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
            h0 = v.getMeasuredHeight();
            lp.height = 0;
            v.setLayoutParams(lp);
        }
        final int h = h0;
        final int[] last = {-1};
        v.setLayerType(View.LAYER_TYPE_HARDWARE, null);
        android.animation.ValueAnimator a = android.animation.ValueAnimator.ofFloat(open ? 0f : 1f, open ? 1f : 0f);
        a.setDuration(240);
        a.setInterpolator(new android.view.animation.DecelerateInterpolator(1.6f));
        a.addUpdateListener(va -> {
                float f = (Float) va.getAnimatedValue();
                int nh = (int) (h * f);
                v.setAlpha(f);
                if (nh != last[0]) { last[0] = nh; lp.height = nh; v.setLayoutParams(lp); }
            });
        a.addListener(new android.animation.AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(android.animation.Animator an) {
                v.setLayerType(View.LAYER_TYPE_NONE, null);
                lp.height = open ? h : WRAP;
                v.setAlpha(1f);
                if (!open) v.setVisibility(View.GONE);
                v.setLayoutParams(lp);
                if (open) v.post(() -> { lp.height = WRAP; v.setLayoutParams(lp); });
            }
        });
        a.start();
    }

    private void appsSection(final LinearLayout card) {
        final LinearLayout head = (LinearLayout) action(t("Для отдельных приложений"), null, null, false);
        final ChevronView cv = chevron(head, appsOpen);
        row(card, head);
        final LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        card.addView(body);
        body.setVisibility(appsOpen ? View.VISIBLE : View.GONE);
        if (appsOpen) buildApps(body);
        head.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) {
            appsOpen = !appsOpen;
            cv.setOpen(appsOpen);
            if (appsOpen && body.getChildCount() == 0) buildApps(body);
            animateOpen(body, appsOpen);
        } });
    }

    private void buildApps(final LinearLayout body) {
        body.removeAllViews();
        final HashMap<String, String[]> m = readApps();
        body.addView(action(t("Сброс для всех приложений"), null, new View.OnClickListener() { @Override public void onClick(View v) {
            dlg().setTitle(t("Сбросить настройки всех приложений?"))
                .setPositiveButton(t("Сбросить"), new DialogInterface.OnClickListener() { @Override public void onClick(DialogInterface d, int w) { prefs.edit().remove("apps").apply(); buildApps(body); } })
                .setNegativeButton(t("Отмена"), null).show();
        } }));
        PackageManager pm = getPackageManager();
        ArrayList<String[]> apps = new ArrayList<>();
        HashSet<String> seen = new HashSet<>();
        for (android.content.pm.ResolveInfo r : pm.queryIntentActivities(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)) {
            String pkg = r.activityInfo.packageName;
            if (pkg.equals(getPackageName()) || !seen.add(pkg)) continue;
            apps.add(new String[]{String.valueOf(r.loadLabel(pm)), pkg});
        }
        Collections.sort(apps, new java.util.Comparator<String[]>() { @Override public int compare(String[] a, String[] b) { return a[0].compareToIgnoreCase(b[0]); } });
        for (String[] a : apps) body.addView(appItem(a[1], a[0], m));
    }

    private String appSummary(String[] f) {
        StringBuilder sb = new StringBuilder();
        if (!f[0].equals("-")) sb.append(Ui.cupertinoId(f[0]) ? "Cupertino" : "Material");
        if (!f[1].equals("-")) sb.append(sb.length() > 0 ? " · " : "").append(f[1].equals("dark") ? t("Тёмная") : t("Светлая"));
        if (!f[2].equals("-") || !f[3].equals("-")) sb.append(sb.length() > 0 ? " · " : "").append("●");
        return sb.toString();
    }

    private View appItem(final String pkg, String name, final HashMap<String, String[]> m) {
        final String[] f = m.containsKey(pkg) ? m.get(pkg) : new String[]{"-", "-", "-", "-", "-", "-", "-"};
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        LinearLayout r = new LinearLayout(this);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(px(20), px(12), px(20), px(12));
        r.addView(label(name, 15, text, 0), new LinearLayout.LayoutParams(0, WRAP, 1f));
        final TextView sum = label(appSummary(f), 12, muted, 0);
        r.addView(sum);
        box.addView(r);
        final LinearLayout opts = new LinearLayout(this);
        opts.setOrientation(LinearLayout.VERTICAL);
        opts.setPadding(px(20), 0, px(20), px(10));
        opts.setVisibility(View.GONE);
        box.addView(opts);
        pressable(r, new View.OnClickListener() { @Override public void onClick(View v) {
            boolean open = opts.getVisibility() != View.VISIBLE;
            if (open && opts.getChildCount() == 0) appOptions(opts, pkg, f, m, sum);
            animateOpen(opts, open);
        } });
        return box;
    }

    private void saveApp(String pkg, String[] f, HashMap<String, String[]> m, TextView sum) {
        m.put(pkg, f);
        writeApps(m);
        sum.setText(appSummary(f));
    }

    private void appOptions(LinearLayout opts, final String pkg, final String[] f, final HashMap<String, String[]> m, final TextView sum) {
        final String[] dIds = {"-", "material", "cupertino"}, tIds = {"-", "light", "dark"};
        opts.addView(label(t("Дизайн"), 13, muted, 0));
        SegmentView sd = new SegmentView(this, new String[]{t("Общие"), "Material", "Cupertino"}, Math.max(0, java.util.Arrays.asList(dIds).indexOf(f[0])), accent, onAccent, tonal, text);
        final LinearLayout box = opts;
        sd.setListener(new SegmentView.Listener() { @Override public void onSelect(int i) {
            f[0] = dIds[i];
            saveApp(pkg, f, m, sum);
            box.post(new Runnable() { @Override public void run() { box.removeAllViews(); appOptions(box, pkg, f, m, sum); } });
        } });
        opts.addView(sd, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, WRAP));
        TextView t2 = label(t("Тема"), 13, muted, 0);
        t2.setPadding(0, px(10), 0, 0);
        opts.addView(t2);
        SegmentView st = new SegmentView(this, new String[]{t("Общие"), t("Светлая"), t("Тёмная")}, Math.max(0, java.util.Arrays.asList(tIds).indexOf(f[1])), accent, onAccent, tonal, text);
        st.setListener(new SegmentView.Listener() { @Override public void onSelect(int i) { f[1] = tIds[i]; saveApp(pkg, f, m, sum); } });
        opts.addView(st, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, WRAP));
        boolean cup = Ui.cupertinoId(f[0].equals("-") ? prefs.getString("design", "material") : f[0]);
        final String pre = cup ? "i_" : "g_";
        if (!cup) {
            TextView t3 = label(t("Цвета клавиатуры"), 13, muted, 0);
            t3.setPadding(0, px(10), 0, px(4));
            opts.addView(t3);
            HorizontalScrollView hs = new HorizontalScrollView(this);
            hs.setHorizontalScrollBarEnabled(false);
            final LinearLayout chips = new LinearLayout(this);
            String[] all = new String[Theme.SCHEMES.length + 1];
            all[0] = "-";
            System.arraycopy(Theme.SCHEMES, 0, all, 1, Theme.SCHEMES.length);
            for (final String sch : all) {
                TextView c = label(sch.equals("-") ? "\u2715" : sch.equals("auto") ? "A" : "", 14, Color.WHITE, 2);
                c.setGravity(Gravity.CENTER);
                GradientDrawable g = new GradientDrawable();
                g.setShape(GradientDrawable.RECTANGLE);
                int seed = sch.equals("-") ? 0 : Theme.seedOf(sch);
                g.setColor(seed != 0 ? seed : Color.rgb(120, 124, 134));
                if (sch.equals(f[2])) g.setStroke(px(3), text);
                c.setBackground(g);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(px(38), px(38));
                lp.rightMargin = px(10);
                c.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) {
                    f[2] = sch; saveApp(pkg, f, m, sum);
                    for (int i = 0; i < chips.getChildCount(); i++) {
                        GradientDrawable gd = new GradientDrawable();
                        gd.setShape(GradientDrawable.RECTANGLE);
                        String s2 = i == 0 ? "-" : Theme.SCHEMES[i - 1];
                        int sd2 = s2.equals("-") ? 0 : Theme.seedOf(s2);
                        gd.setColor(sd2 != 0 ? sd2 : Color.rgb(120, 124, 134));
                        if (s2.equals(f[2])) gd.setStroke(px(3), text);
                        chips.getChildAt(i).setBackground(gd);
                    }
                } });
                chips.addView(c, lp);
            }
            hs.addView(chips);
            opts.addView(hs);
        }
        {
            IntStore[] colorStores = new IntStore[4];
            for (int i = 0; i < 4; i++) {
                final int idx = i;
                colorStores[i] = new IntStore() {
                    @Override public int get() {
                        if (f[3 + idx].equals("-")) return prefs.getInt(pre + COLOR_SUFFIX[idx], COLOR_DEFS[idx]);
                        try { return Integer.parseInt(f[3 + idx]); } catch (NumberFormatException e) { return COLOR_DEFS[idx]; }
                    }
                    @Override public void set(int v) {
                        for (int j = 0; j < 4; j++) if (f[3 + j].equals("-")) f[3 + j] = String.valueOf(prefs.getInt(pre + COLOR_SUFFIX[j], COLOR_DEFS[j]));
                        f[3 + idx] = String.valueOf(v);
                        saveApp(pkg, f, m, sum);
                    }
                };
            }
            colorSliders(opts, colorStores, true);
        }
    }

    private void openSystemLanguages() {
        try {
            Intent i = new Intent(android.provider.Settings.ACTION_INPUT_METHOD_SUBTYPE_SETTINGS);
            i.putExtra(android.provider.Settings.EXTRA_INPUT_METHOD_ID, new android.content.ComponentName(getPackageName(), MysticLightIme.class.getName()).flattenToShortString());
            startActivity(i);
        } catch (RuntimeException e) { toast(t("Не получилось открыть системные настройки")); }
    }

    private void askShots() {
        if (checkSelfPermission(Pics.imagesPermission()) != PackageManager.PERMISSION_GRANTED) {
            picking = true;
            requestPermissions(new String[]{Pics.imagesPermission()}, 8);
        }
    }

    private void smsToggled() {
        if (prefs.getBoolean("sms", false) && checkSelfPermission(Manifest.permission.RECEIVE_SMS) != PackageManager.PERMISSION_GRANTED) {
            picking = true;
            requestPermissions(new String[]{Manifest.permission.RECEIVE_SMS}, 7);
        }
    }

    @Override public void onRequestPermissionsResult(int code, String[] perms, int[] res) {
        picking = false;
        if ((code == 7 || code == 8) && !(res.length > 0 && res[0] == PackageManager.PERMISSION_GRANTED)) {
            prefs.edit().putBoolean(code == 7 ? "sms" : "shots", false).apply();
            toast(t(code == 7 ? "Без доступа к СМС функция не работает" : "Без доступа к фото функция не работает"));
            showTab(false);
        }
    }

    private void tabData() {
        content.addView(title(t("Данные")));

        content.addView(section(t("Личные слова (самообучение)")));
        LinearLayout c2 = card();
        personalWords(c2);
        content.addView(c2);

        content.addView(section(t("Буфер обмена")));
        LinearLayout c3 = card();
        row(c3, toggle(t("История буфера обмена"), null, "clip_hist", true, null));
        row(c3, toggle(t("Закрывать буфер обмена после вставки"), null, "clip_close", true, null));
        toggleGroup(c3, t("Свайпы в истории буфера"), t("Одна сторона — удалить, другая — закрепить"), "clip_swipe", true, segment(t("Удалять свайпом"), "clip_swipedir", "l", null, "l", t("Влево"), "r", t("Вправо")));
        row(c3, slider(t("Хранить обычные записи, дней"), "clip_days", ClipStore.DEFAULT_DAYS, 1, 30, ""));
        row(c3, action(t("Очистить историю буфера"), null, v -> {
            prefs.edit().putLong("clip_clear", System.currentTimeMillis()).apply();
            setStatus(t("История буфера будет очищена при следующем открытии клавиатуры"));
        }));
        content.addView(c3);

        content.addView(section("GIF"));
        LinearLayout cg = card();
        String gifDir = prefs.getString("gif_dir", null);
        View gifRow = action(t("Папка с GIF"), gifDir == null ? t("Не выбрана") : folderName(gifDir), v ->
            pick(new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION), REQ_GIFDIR), false);
        if (gifDir != null) addRed((LinearLayout) gifRow, t("Убрать"), v -> { dropGifDir(); showTab(false); });
        row(cg, gifRow);
        content.addView(cg);

        content.addView(section(t("Резервная копия")));
        LinearLayout c4 = card();
        row(c4, toggle(t("Настройки приложения"), null, "bk_settings", true, null));
        row(c4, toggle(t("Словарь самообучения"), null, "bk_learn", true, null));
        row(c4, toggle(t("История буфера обмена"), null, "bk_clips", true, null));
        row(c4, toggle(t("Защитить паролем"), t("Копия со словарём самообучения или буфером защищается всегда"), "bk_enc", true, null));
        if (can(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("application/json")))
            row(c4, action(t("Экспорт в файл"), null, v -> { doExport(); }));
        if (can(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")))
            row(c4, action(t("Импорт из файла"), null, v -> { doImport(); }));
        View dirRow = action(t("Папка автокопии"), prefs.getString("ab_dir", null) == null ? t("Не выбрана") : (prefs.getString("ab_pw", null) == null ? t("Пароль копии") + ": " + t("Не задан") : null), v -> {
            pick(new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION), REQ_ABDIR);
        }, false);
        addChip((LinearLayout) dirRow, t("Пароль копии"), v -> askNewPassword(pw -> { savePw(pw); }));
        toggleGroup(c4, t("Автокопия в папку"), t("Только при открытой клавиатуре"), "ab_on", false, dirRow, slider(t("Интервал, дней"), "ab_days", 3, 1, 30, ""));
        content.addView(c4);
    }

    private void tabAbout() {
        final Runnable shell = () -> { buildShell(true); };
        content.addView(title(t("Ещё")));
        content.addView(section("MysticLight"));
        LinearLayout cHead = card();
        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(px(20), px(16), px(20), px(8));
        head.addView(logo(64));
        LinearLayout tt = new LinearLayout(this);
        tt.setOrientation(LinearLayout.VERTICAL);
        tt.setPadding(px(18), 0, 0, 0);
        tt.addView(label("MysticLight", 28, text, 2));
        tt.addView(label("mad1mystic", 14, muted, 0));
        head.addView(tt);
        cHead.addView(head);
        TextView credit = label(t("Основано на LightBoard от anlocky · Apache-2.0"), 12, muted, 0);
        credit.setPadding(px(20), 0, px(20), px(16));
        cHead.addView(credit);
        content.addView(cHead);

        content.addView(section(t("Поддержать автора LightBoard")));
        LinearLayout cDon = card();
        TextView thanks = label(t("MysticLight основан на LightBoard — отличной свободной клавиатуре от anlocky. Если она вам нравится, поддержите её автора донатом: это напрямую помогает проекту развиваться."), 13, text, 0);
        thanks.setPadding(px(20), px(14), px(20), px(6));
        cDon.addView(thanks);
        row(cDon, action(t("Пожертвовать автору LightBoard"), "boosty.to/anlocky/donate", new View.OnClickListener() { @Override public void onClick(View v) { openUrl("https://boosty.to/anlocky/donate"); } }));
        row(cDon, action(t("LightBoard на GitHub"), "github.com/anlocky/LightBoard", new View.OnClickListener() { @Override public void onClick(View v) { openUrl("https://github.com/anlocky/LightBoard"); } }));
        row(cDon, copyRow(t("USDT (TRC-20)"), "TVTsixvbheZMNhD46SJELECFEw1ba5xknh"));
        row(cDon, copyRow(t("TON / USDT (TON)"), "UQBKbiajQEHpBDEnwa9KRLcUs8mcl9fQpMA4xukmCCLqSXgn"));
        content.addView(cDon);

        content.addView(section(t("Приложение")));
        LinearLayout c1 = card();
        row(c1, action(t("Язык приложения") + ": " + langName(prefs.getString("app_lang", "auto")), null, v -> { appLangDialog(); }));
        row(c1, segment(t("Тема"), "app_theme", "auto", shell, "auto", t("Авто"), "light", t("Светлая"), "dark", t("Тёмная")));
        row(c1, colorRow(t("Цвета приложения"), "app_palette", "auto", shell));
        row(c1, fontRow(t("Шрифт настроек"), "app_font", shell));
        row(c1, toggle(t("Жирный шрифт"), null, "app_bold", false, shell));
        resetGroup(c1);
        content.addView(c1);
        TextView cap = label(t("Это касается только настроек"), 12, muted, 0);
        cap.setGravity(Gravity.CENTER_HORIZONTAL);
        content.addView(cap, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, WRAP));

        content.addView(section(t("Значок")));
        LinearLayout c2 = card();
        final ComponentName alias = new ComponentName(getPackageName(), "com.mysticlight.keyboard.LauncherAlias");
        LinearLayout r = new LinearLayout(this);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(px(20), px(12), px(20), px(12));
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.addView(label(t("Иконка на рабочем столе"), 16, text, 0));
        col.addView(label(t("Настройки можно открыть удержанием клавиши Enter"), 12, muted, 0));
        r.addView(col, new LinearLayout.LayoutParams(0, WRAP, 1f));
        boolean on = getPackageManager().getComponentEnabledSetting(alias) != PackageManager.COMPONENT_ENABLED_STATE_DISABLED;
        final SwitchView sw = new SwitchView(this, on, accent, onAccent, tonal, muted);
        sw.setListener(enable -> {
            getPackageManager().setComponentEnabledSetting(alias, enable ? PackageManager.COMPONENT_ENABLED_STATE_ENABLED : PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP);
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(WRAP, WRAP);
        lp.leftMargin = px(12);
        r.addView(sw, lp);
        pressable(r, v -> { sw.toggle(); });
        c2.addView(r);
        if (Build.VERSION.SDK_INT < 35) content.addView(c2);

        content.addView(section(t("Правовая информация")));
        LinearLayout cLaw = card();
        legalItem(cLaw, t("Лицензия"), R.raw.license_en);
        legalItem(cLaw, t("Политика конфиденциальности"), R.raw.privacy_en);
        legalItem(cLaw, t("Сторонние компоненты и словари"), R.raw.notices_en);
        legalItem(cLaw, t("Лицензия Apache 2.0"), R.raw.apache);
        content.addView(cLaw);
    }

    private void legalItem(LinearLayout card, final String title, final int res) {
        final LinearLayout head = (LinearLayout) action(title, null, null, false);
        final ChevronView cv = chevron(head, false);
        row(card, head);
        final TextView tv = label("", 12, muted, 0);
        tv.setPadding(px(20), px(4), px(20), px(14));
        tv.setTextIsSelectable(true);
        tv.setVisibility(View.GONE);
        card.addView(tv);
        head.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) {
            boolean open = tv.getVisibility() != View.VISIBLE;
            if (open && tv.length() == 0) tv.setText(Legal.text(SettingsActivity.this, res));
            cv.setOpen(open);
            animateOpen(tv, open);
        } });
    }

    private void openUrl(String url) {
        try { startActivity(new Intent(Intent.ACTION_VIEW, android.net.Uri.parse(url))); }
        catch (RuntimeException e) { toast(url); }
    }

    /** Donation address row: tap copies it, since the crypto addresses are long to retitle by hand. */
    private View copyRow(String title, final String addr) {
        LinearLayout r = new LinearLayout(this);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(px(20), px(12), px(16), px(12));
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.addView(label(title, 16, text, 0));
        TextView a = label(addr, 11, muted, 0);
        a.setTypeface(Typeface.MONOSPACE);
        col.addView(a);
        r.addView(col, new LinearLayout.LayoutParams(0, WRAP, 1f));
        r.addView(label("›", 22, muted, 0));
        pressable(r, new View.OnClickListener() { @Override public void onClick(View v) {
            ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("address", addr));
            toast(t("Скопировано"));
        } });
        return r;
    }

    /** The Mystify lotus exactly as in the Mystify app: neon-yellow filled lotus with its glow, on dark. */
    private android.graphics.Bitmap lotusBmp;
    private View logo(int sizeDp) {
        if (lotusBmp == null) lotusBmp = android.graphics.BitmapFactory.decodeResource(getResources(), R.drawable.mystify_lotus);
        final android.graphics.Bitmap bmp = lotusBmp;
        View v = new View(this) {
            private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
            private final android.graphics.RectF rf = new android.graphics.RectF();
            @Override protected void onDraw(Canvas c) {
                // Pure lotus only: the Mystify artwork itself (transparent background,
                // neon-yellow filled lotus with its glow), no tile or squircle behind it.
                float s = getWidth();
                if (bmp != null) {
                    float inset = s * 0.04f;
                    rf.set(inset, inset, s - inset, s - inset);
                    c.drawBitmap(bmp, null, rf, p);
                }
            }
        };
        v.setLayoutParams(new LinearLayout.LayoutParams(px(sizeDp), px(sizeDp)));
        return v;
    }

    private void doExport() {
        if (!prefs.getBoolean("bk_settings", true) && !prefs.getBoolean("bk_learn", true) && !prefs.getBoolean("bk_clips", true)) { toast(t("Выберите, что сохранить")); return; }
        boolean personal = prefs.getBoolean("bk_learn", true) || prefs.getBoolean("bk_clips", true);
        boolean enc = prefs.getBoolean("bk_enc", true) || personal;
        if (enc && !prefs.getBoolean("bk_enc", true)) toast(t("Копия с личными данными защищается паролем"));
        if (enc) askNewPassword(pw -> { pendingPw = pw; launchExport(true); });
        else launchExport(false);
    }

    private void launchExport(boolean enc) {
        Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType(enc ? "application/octet-stream" : "application/json")
                .putExtra(Intent.EXTRA_TITLE, enc ? "mysticlight-backup.lbk" : "mysticlight-backup.json");
        pick(i, REQ_EXPORT);
    }

    private void pick(Intent i, int req) {
        picking = true;
        try { startActivityForResult(i, req); }
        catch (RuntimeException e) { picking = false; if (req == REQ_EXPORT) wipePw(); toast(t("нет доступа к файлу")); }
    }

    private static boolean themeKey(String k) {
        if (k.equals("design") || k.equals("menu_order") || k.equals("onehand_w") || k.equals("float_s") || k.equals("bg_blur") || k.equals("g_material") || Ui.isLookKey(k)) return true;
        return k.length() > 2 && k.charAt(1) == '_' && (k.charAt(0) == 'g' || k.charAt(0) == 'i') && Ui.isLookKey(k.substring(2));
    }


    private java.io.File bgFile() { return new java.io.File(getFilesDir(), "bg.jpg"); }

    private byte[] readUri(Uri u, int max) throws IOException {
        try (InputStream in = getContentResolver().openInputStream(u)) {
            if (in == null) throw new IOException(t("нет доступа к файлу"));
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] b = new byte[8192];
            int n;
            while ((n = in.read(b)) > 0) { bo.write(b, 0, n); if (bo.size() > max) throw new IOException(t("файл слишком большой")); }
            return bo.toByteArray();
        }
    }

    private void applyLook(JSONObject s, byte[] bg) throws JSONException {
        JSONObject dj = s.optJSONObject("design");
        String lp = Ui.cupertinoId(dj != null ? dj.optString("v") : prefs.getString("design", "material")) ? "i_" : "g_";
        SharedPreferences.Editor ed = prefs.edit();
        for (String k : prefs.getAll().keySet()) if (themeKey(k) && !s.has(k) && !s.has(lp + k)) ed.remove(k);
        java.util.Iterator<String> it = s.keys();
        while (it.hasNext()) {
            String k = it.next();
            JSONObject x = s.optJSONObject(k);
            if (x != null && themeKey(k)) putChecked(ed, k, x.optString("t"), x, lp);
        }
        if (bg != null && bg.length > 0) {
            try { writeAll(bgFile(), bg); ed.putLong("bg_ts", System.currentTimeMillis()); } catch (IOException e) { ed.remove("bg_ts"); }
        } else { bgFile().delete(); ed.remove("bg_ts"); }
        ed.apply();
        showTab(false);
    }

    private static void writeAll(java.io.File f, byte[] b) throws IOException {
        java.io.File tmp = new java.io.File(f.getPath() + ".tmp");
        try (java.io.FileOutputStream o = new java.io.FileOutputStream(tmp)) { o.write(b); }
        if (!tmp.renameTo(f)) { tmp.delete(); throw new IOException("rename"); }
    }

    private byte[] buildTheme(String name) throws JSONException, IOException {
        JSONObject o = new JSONObject(), s = new JSONObject();
        o.put("app", "LightBoardTheme"); o.put("n", name);
        for (Map.Entry<String, ?> e : prefs.getAll().entrySet()) if (themeKey(e.getKey())) s.put(e.getKey(), Backup.typed(e.getValue()));
        o.put("s", s);
        java.io.File f = bgFile();
        if (f.exists() && f.length() < 300_000) {
            byte[] b = new byte[(int) f.length()];
            try (java.io.FileInputStream in = new java.io.FileInputStream(f)) { if (in.read(b) == b.length) o.put("bg", android.util.Base64.encodeToString(b, android.util.Base64.NO_WRAP)); }
        }
        return o.toString().getBytes(StandardCharsets.UTF_8);
    }

    private void setBg(final Uri uri) {
        busy = true;
        new Thread(() -> {
            String err = null;
            try {
                android.graphics.BitmapFactory.Options o = new android.graphics.BitmapFactory.Options();
                o.inJustDecodeBounds = true;
                try (InputStream in = getContentResolver().openInputStream(uri)) { android.graphics.BitmapFactory.decodeStream(in, null, o); }
                int sm = 1;
                while (Math.max(o.outWidth, o.outHeight) / (sm * 2) >= 720) sm *= 2;
                o = new android.graphics.BitmapFactory.Options();
                o.inSampleSize = sm;
                android.graphics.Bitmap bm;
                try (InputStream in = getContentResolver().openInputStream(uri)) { bm = android.graphics.BitmapFactory.decodeStream(in, null, o); }
                if (bm == null) throw new IOException(t("нет доступа к файлу"));
                float k = Math.min(1f, 720f / Math.max(bm.getWidth(), bm.getHeight()));
                if (k < 1f) bm = android.graphics.Bitmap.createScaledBitmap(bm, Math.round(bm.getWidth() * k), Math.round(bm.getHeight() * k), true);
                ByteArrayOutputStream bo = new ByteArrayOutputStream();
                bm.compress(android.graphics.Bitmap.CompressFormat.JPEG, 75, bo);
                bm.recycle();
                writeAll(bgFile(), bo.toByteArray());
            } catch (IOException | RuntimeException e) { err = e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName(); }
            final String fe = err;
            runOnUiThread(() -> {
                busy = false;
                if (fe != null) toast(t("Ошибка: ") + fe); else { prefs.edit().putLong("bg_ts", System.currentTimeMillis()).apply(); showTab(false); }
                if (stopped && !busy) hd.postDelayed(killR, 400);
            });
        }, "bg-set").start();
    }

    private String themeName;

    private void askThemeName() {
        final EditText e = field(t("Название темы"), false);
        dlg().setTitle(t("Экспорт темы в файл")).addView(pwRow(e, false))
                .setNegativeButton(t("Отмена"), null)
                .setPositiveButton(t("Сохранить"), (d, w) -> {
                    String n = e.getText().toString().replaceAll("[^\\p{L}\\p{N} _-]", "").trim();
                    themeName = n.isEmpty() ? t("Тема") : n.length() > 24 ? n.substring(0, 24) : n;
                    pick(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("application/json").putExtra(Intent.EXTRA_TITLE, themeName + ".lbtheme.json"), REQ_THEME_OUT);
                }).show();
    }

    private void importTheme(Uri u) throws IOException, JSONException {
        JSONObject o = new JSONObject(new String(readUri(u, 700_000), StandardCharsets.UTF_8));
        if (!"LightBoardTheme".equals(o.optString("app")) || o.optJSONObject("s") == null) throw new IOException(t("это не тема LightBoard"));
        applyLook(o.getJSONObject("s"), o.has("bg") ? android.util.Base64.decode(o.getString("bg"), android.util.Base64.DEFAULT) : null);
    }

    private void themeCard() {
        content.addView(section(t("Экспорт и импорт тем")));
        LinearLayout c = card();
        row(c, action(t("Экспорт темы в файл"), null, v -> { askThemeName(); }));
        row(c, action(t("Импорт темы из файла"), null, v -> {
            pick(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), REQ_THEME);
        }));
        content.addView(c);
    }

    private void askMenuOrder() {
        final int[] cur = MenuOrder.parse(prefs.getString("menu_order", MenuOrder.DEFAULT));
        final int[] ord = new int[MenuOrder.N];
        final boolean[] on = new boolean[MenuOrder.N];
        int n = 0;
        for (int v : cur) { ord[n++] = v; on[v] = true; }
        for (int v = 0; v < MenuOrder.N; v++) if (!on[v]) ord[n++] = v;
        final String[] names = {t("Настройки"), t("Одна рука"), t("Разделение"), t("Буфер обмена"), t("Копировать"), t("Выделить"), t("Плавающая клавиатура"), L10n.t("Отменить"), L10n.t("Вернуть")};
        final LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        final Runnable[] fill = new Runnable[1];
        fill[0] = new Runnable() { @Override public void run() {
            list.removeAllViews();
            for (int i = 0; i < ord.length; i++) {
                final int pos = i, id = ord[i];
                LinearLayout row = new LinearLayout(SettingsActivity.this);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(px(20), px(2), px(8), px(2));
                SwitchView sw = new SwitchView(SettingsActivity.this, on[id], accent, onAccent, tonal, muted);
                sw.setListener(v -> { on[id] = v; });
                row.addView(sw, new LinearLayout.LayoutParams(WRAP, WRAP));
                TextView nm = label(names[id], 16, text, 0);
                nm.setPadding(px(14), 0, 0, 0);
                row.addView(nm, new LinearLayout.LayoutParams(0, WRAP, 1f));
                row.addView(orderArrow(true, pos > 0, v -> { ord[pos] = ord[pos - 1]; ord[pos - 1] = id; fill[0].run(); }));
                row.addView(orderArrow(false, pos < ord.length - 1, v -> { ord[pos] = ord[pos + 1]; ord[pos + 1] = id; fill[0].run(); }));
                list.addView(row);
            }
            TextView reset = label(t("По умолчанию"), 15, accent, 1);
            reset.setPadding(px(20), px(12), px(20), px(8));
            reset.setOnClickListener(v -> {
                for (int k = 0; k < ord.length; k++) { ord[k] = k; on[k] = k < 4; }
                fill[0].run();
            });
            list.addView(reset);
        } };
        fill[0].run();
        dlg().setTitle(t("Порядок кнопок меню")).addView(list)
                .setNegativeButton(t("Отмена"), null)
                .setPositiveButton(t("Сохранить"), new DialogInterface.OnClickListener() { @Override public void onClick(DialogInterface d, int w) {
                    StringBuilder sb = new StringBuilder();
                    for (int v : ord) if (on[v]) sb.append((char) ('0' + v));
                    prefs.edit().putString("menu_order", sb.length() == 0 ? MenuOrder.DEFAULT : sb.toString()).apply();
                } }).show();
    }

    private void askBan() {
        final EditText e = field(t("Скрытые слова"), false);
        e.setSingleLine(false); e.setMinLines(3); e.setGravity(Gravity.TOP);
        e.setText(prefs.getString("ban", ""));
        dlg().setTitle(t("Скрытые слова")).setMessage(t("Слова через пробел: они не предлагаются и не исправляются")).addView(pwRow(e, false))
                .setNegativeButton(t("Отмена"), null)
                .setPositiveButton(t("Сохранить"), (d, w) -> {
                    prefs.edit().putString("ban", e.getText().toString().toLowerCase(java.util.Locale.ROOT).trim().replaceAll("\\s+", " ")).apply();
                }).show();
    }

    private ChevronView orderArrow(boolean up, boolean on, View.OnClickListener l) {
        ChevronView v = new ChevronView(this, on ? text : muted, px(1));
        v.setOpen(up);
        v.setAlpha(on ? 1f : 0.35f);
        v.setLayoutParams(new LinearLayout.LayoutParams(px(40), px(40)));
        if (on) v.setOnClickListener(l);
        return v;
    }

    private void toggleGroup(LinearLayout card, String title, String sub, final String key, boolean def, View... kids) {
        final LinearLayout head = (LinearLayout) toggle(title, sub, key, def, null);
        boolean o = openGroups.contains(key);
        final ChevronView cv = chevron(head, o);
        View sw = head.getChildAt(1);
        head.removeViewAt(1);
        head.addView(sw, sw.getLayoutParams());
        row(card, head);
        final LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        card.addView(body);
        body.setVisibility(o ? View.VISIBLE : View.GONE);
        for (View k : kids) if (k != null) row(body, k);
        head.setOnClickListener(v -> {
            boolean now = openGroups.add(key);
            if (!now) openGroups.remove(key);
            cv.setOpen(now);
            animateOpen(body, now);
        });
    }

    private final java.util.HashSet<String> openGroups = new java.util.HashSet<>();

    private void plainGroup(LinearLayout card, String title, String sub, final String key, View... kids) {
        final LinearLayout head = (LinearLayout) action(title, sub, null, false);
        boolean o = openGroups.contains(key);
        final ChevronView cv = chevron(head, o);
        row(card, head);
        final LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        card.addView(body);
        body.setVisibility(o ? View.VISIBLE : View.GONE);
        for (View k : kids) row(body, k);
        pressable(head, v -> {
            boolean now = openGroups.add(key);
            if (!now) openGroups.remove(key);
            cv.setOpen(now);
            animateOpen(body, now);
        });
    }

    private ChevronView chevron(LinearLayout head, boolean open) {
        ChevronView v = new ChevronView(this, muted, px(1));
        v.setOpen(open);
        head.addView(v, new LinearLayout.LayoutParams(px(28), px(28)));
        return v;
    }

    private void migrateDesign() {
        SharedPreferences.Editor ed = null;
        String d = prefs.getString("design", "material");
        String nd = Ui.cupertinoId(d) ? "cupertino" : "material";
        if (!nd.equals(d)) { ed = prefs.edit(); ed.putString("design", nd); }
        if (ed != null) ed.apply();
    }

    private char[] pendingPw;

    private void wipePw() { if (pendingPw != null) { java.util.Arrays.fill(pendingPw, '\0'); pendingPw = null; } }

    interface PwCb { void on(char[] pw); }

    private EditText field(String hint, boolean pw) {
        EditText e = new EditText(this);
        e.setElegantTextHeight(false);
        e.setSingleLine(true);
        if (pw) {
            e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
            e.setTransformationMethod(android.text.method.PasswordTransformationMethod.getInstance());
        }
        e.setHint(hint); e.setHintTextColor(muted); e.setTextColor(text);
        GradientDrawable g = new GradientDrawable();
        g.setColor(tonal); g.setStroke(px(2), edge());
        e.setBackground(g);
        e.setPadding(px(16), px(12), px(pw ? 52 : 16), px(12));
        return e;
    }

    private View pwRow(final EditText e, boolean eye) {
        android.widget.FrameLayout f = new android.widget.FrameLayout(this);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(MATCH, WRAP);
        lp.setMargins(px(16), px(4), px(16), px(8));
        f.setLayoutParams(lp);
        f.addView(e, new android.widget.FrameLayout.LayoutParams(MATCH, WRAP));
        if (!eye) return f;
        final android.widget.ImageView b = new android.widget.ImageView(this);
        final boolean[] shown = {false};
        b.setImageResource(R.drawable.ic_eye);
        b.setColorFilter(muted);
        b.setPadding(px(8), px(8), px(8), px(8));
        b.setContentDescription(t("Показать пароль"));
        android.widget.FrameLayout.LayoutParams bp = new android.widget.FrameLayout.LayoutParams(px(40), px(40), android.view.Gravity.END | android.view.Gravity.CENTER_VERTICAL);
        bp.setMargins(0, 0, px(6), 0);
        b.setOnClickListener(v -> {
            shown[0] = !shown[0];
            e.setTransformationMethod(shown[0] ? android.text.method.HideReturnsTransformationMethod.getInstance() : android.text.method.PasswordTransformationMethod.getInstance());
            e.setSelection(e.length());
            b.setImageResource(shown[0] ? R.drawable.ic_eye_off : R.drawable.ic_eye);
            b.setContentDescription(t(shown[0] ? "Скрыть пароль" : "Показать пароль"));
        });
        f.addView(b, bp);
        return f;
    }

    private static char[] chars(EditText e) { char[] c = new char[e.length()]; e.getText().getChars(0, c.length, c, 0); return c; }

    private static String folderName(String tree) {
        String s = Uri.parse(tree).getLastPathSegment();
        return s == null ? "" : s.substring(s.lastIndexOf(':') + 1);
    }

    private void dropGifDir() {
        String old = prefs.getString("gif_dir", null);
        if (old == null) return;
        if (!old.equals(prefs.getString("ab_dir", null))) {
            try { getContentResolver().releasePersistableUriPermission(Uri.parse(old), Intent.FLAG_GRANT_READ_URI_PERMISSION); }
            catch (RuntimeException ignored) { }
        }
        prefs.edit().remove("gif_dir").apply();
    }

    private void setGifDir(Uri u) {
        if (!u.toString().equals(prefs.getString("gif_dir", null))) dropGifDir();
        try { getContentResolver().takePersistableUriPermission(u, Intent.FLAG_GRANT_READ_URI_PERMISSION); }
        catch (RuntimeException e) { toast(t("нет доступа к файлу")); return; }
        prefs.edit().putString("gif_dir", u.toString()).apply();
        showTab(false);
    }

    private void setAutoDir(Uri u) {
        String old = prefs.getString("ab_dir", null);
        try {
            getContentResolver().takePersistableUriPermission(u, Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
            if (old != null && !old.equals(u.toString()) && !old.equals(prefs.getString("gif_dir", null))) getContentResolver().releasePersistableUriPermission(Uri.parse(old), Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
        } catch (RuntimeException e) { toast(t("нет доступа к файлу")); return; }
        prefs.edit().putString("ab_dir", u.toString()).remove("ab_doc").apply();
        showTab(false);
    }

    private void savePw(char[] pw) {
        java.nio.ByteBuffer bb = StandardCharsets.UTF_8.encode(java.nio.CharBuffer.wrap(pw));
        byte[] raw = new byte[bb.remaining()];
        bb.get(raw);
        java.util.Arrays.fill(pw, '\0');
        byte[] sealed = Vault.seal(raw, getFilesDir());
        java.util.Arrays.fill(raw, (byte) 0);
        if (sealed == null) { toast(t("нет доступа к файлу")); return; }
        prefs.edit().putString("ab_pw", android.util.Base64.encodeToString(sealed, android.util.Base64.NO_WRAP)).apply();
        showTab(false);
    }

    private void askNewPassword(final PwCb cb) {
        final EditText p1 = field(t("Пароль"), true), p2 = field(t("Повторите пароль"), true);
        dlg().setTitle(t("Пароль копии")).setMessage(t("Придумайте пароль. Он понадобится при импорте; забыв его, копию не восстановить."))
                .addView(pwRow(p1, true)).addView(pwRow(p2, true))
                .setNegativeButton(t("Отмена"), null)
                .setPositiveButton(t("Сохранить"), (d, w) -> {
                    char[] a = chars(p1), b = chars(p2);
                    if (a.length < 10) { java.util.Arrays.fill(a, '\0'); java.util.Arrays.fill(b, '\0'); toast(t("Пароль слишком короткий: минимум 10 символов")); askNewPassword(cb); return; }
                    if (!java.util.Arrays.equals(a, b)) { java.util.Arrays.fill(a, '\0'); java.util.Arrays.fill(b, '\0'); toast(t("Пароли не совпадают")); askNewPassword(cb); return; }
                    java.util.Arrays.fill(b, '\0');
                    cb.on(a);
                }).show();
    }

    private void askPassword(final byte[] raw) {
        final EditText p = field(t("Пароль"), true);
        dlg().setTitle(t("Пароль копии")).setMessage(t("Копия зашифрована. Введите пароль.")).addView(pwRow(p, true))
                .setNegativeButton(t("Отмена"), null)
                .setPositiveButton(t("Расшифровать"), new DialogInterface.OnClickListener() { @Override public void onClick(DialogInterface d, int w) {
                    final char[] pw = chars(p);
                    toast(t("Проверяю пароль…"));
                    busy = true;
                    new Thread(new Runnable() { @Override public void run() {
                        try {
                            final byte[] plain = BackupCrypt.decrypt(raw, pw);
                            runOnUiThread(new Runnable() { @Override public void run() {
                                try { applyBackup(plain); } catch (IOException | JSONException | RuntimeException e) { toast(t("Ошибка: ") + e.getMessage()); }
                                finally { busy = false; if (stopped) hd.postDelayed(killR, 400); }
                            } });
                        } catch (Exception e) {
                            runOnUiThread(() -> {
                                toast(t("Неверный пароль или файл повреждён"));
                                busy = false; if (stopped) hd.postDelayed(killR, 400);
                            });
                        } finally { java.util.Arrays.fill(pw, '\0'); }
                    } }, "backup-dec").start();
                } }).show();
    }

    private void doImport() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*");
        pick(i, REQ_IMPORT);
    }

    @Override protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        picking = false;
        if (res != RESULT_OK || data == null || data.getData() == null) { if (req == REQ_EXPORT) wipePw(); return; }
        try {
            Uri u = data.getData();
            if (req == REQ_ABDIR) setAutoDir(u);
            else if (req == REQ_GIFDIR) setGifDir(u);
            else if (req == REQ_EXPORT) writeBackup(u); else if (req == REQ_IMPORT) readBackup(u); else if (req == REQ_DICT) buildDict(u);
            else if (req == REQ_BG) setBg(u); else if (req == REQ_THEME) importTheme(u);
            else if (req == REQ_THEME_OUT) { putBytes(u, buildTheme(themeName)); toast(t("Сохранено")); }
        } catch (IOException | JSONException | RuntimeException e) { toast(t("Ошибка: ") + e.getMessage()); }
    }


    private void writeBackup(final Uri uri) {
        final char[] pw = pendingPw;
        pendingPw = null;
        if (pw != null) toast(t("Шифрую…"));
        busy = true;
        new Thread(() -> {
            try {
                byte[] plain = buildBackup();
                putBytes(uri, pw == null ? plain : BackupCrypt.encrypt(plain, pw));
                runOnUiThread(() -> { toast(t("Сохранено")); });
            } catch (final Exception e) {
                runOnUiThread(() -> { toast(t("Ошибка: ") + e.getMessage()); });
            } finally {
                if (pw != null) java.util.Arrays.fill(pw, '\0');
                busy = false;
                if (stopped) hd.postDelayed(killR, 400);
            }
        } }, "backup-enc").start();
    }

    private byte[] buildBackup() throws IOException, JSONException {
        JSONObject o = new JSONObject();
        o.put("app", "MysticLight"); o.put("v", 1);
        if (prefs.getBoolean("bk_settings", true)) {
            JSONObject s = new JSONObject();
            for (Map.Entry<String, ?> e : prefs.getAll().entrySet()) {
                if (transientKey(e.getKey())) continue;
                Object v = e.getValue();
                JSONObject x = new JSONObject();
                x.put("t", v instanceof Boolean ? "b" : v instanceof Integer ? "i" : v instanceof Long ? "l" : v instanceof Float ? "f" : "s");
                x.put("v", v instanceof Float ? (double) (Float) v : v);
                s.put(e.getKey(), x);
            }
            o.put("settings", s);
        }
        if (prefs.getBoolean("bk_learn", true)) {
            String[] ld = learnData();
            if (ld == null) throw new IOException(t("Не удалось прочитать буфер обмена или данные обучения"));
            JSONObject l = new JSONObject();
            l.put("learned", ld[0]); l.put("pairs", ld[1]); l.put("user_words", ld[2]); l.put("own", ld[3]);
            o.put("learn", l);
        }
        if (prefs.getBoolean("bk_clips", false)) {
            ClipStore cs = new ClipStore();
            cs.loadFrom(new java.io.File(getFilesDir(), "clips.dat"));
            if (cs.locked) throw new IOException(t("Не удалось прочитать буфер обмена или данные обучения"));
            o.put("clips", cs.save());
        }
        return o.toString().getBytes(StandardCharsets.UTF_8);
    }

    private byte[] buildBackup() throws IOException, JSONException { return Backup.build(this, prefs, keyboardState()); }

    private void putBytes(Uri uri, byte[] b) throws IOException {
        OutputStream os = getContentResolver().openOutputStream(uri, "wt");
        if (os == null) throw new IOException(t("нет доступа к файлу"));
        try { os.write(b); } finally { os.close(); }
    }

    private void readBackup(final Uri uri) throws IOException, JSONException {
        busy = true;
        new Thread(new Runnable() { @Override public void run() {
            byte[] got = null;
            String err = null;
            try (InputStream in = getContentResolver().openInputStream(uri)) {
                if (in == null) throw new IOException("no access");
                ByteArrayOutputStream bo = new ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0) {
                    bo.write(buf, 0, n);
                    if (bo.size() > 4_000_000) throw new IOException("big");
                }
                got = bo.toByteArray();
            } catch (IOException | RuntimeException e) {
                err = "no access".equals(e.getMessage()) ? t("нет доступа к файлу") : "big".equals(e.getMessage()) ? t("файл слишком большой") : String.valueOf(e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName());
            }
            final byte[] raw = got;
            final String fe = err;
            runOnUiThread(new Runnable() { @Override public void run() {
                busy = false;
                try {
                    if (fe != null) toast(t("Ошибка: ") + fe);
                    else if (BackupCrypt.isEncrypted(raw)) askPassword(raw);
                    else applyBackup(raw);
                } catch (IOException | JSONException | RuntimeException e) { toast(t("Ошибка: ") + e.getMessage()); }
                if (stopped && !busy) hd.postDelayed(killR, 400);
            } });
        } }, "backup-read").start();
    }

    private void applyBackup(byte[] json) throws IOException, JSONException {
        JSONObject o = new JSONObject(new String(json, StandardCharsets.UTF_8));
        String appTag = o.optString("app");
        if (!"MysticLight".equals(appTag) && !"LightBoard".equals(appTag)) throw new IOException(t("это не копия MysticLight"));
        SharedPreferences.Editor ed = prefs.edit();
        StringBuilder got = new StringBuilder();
        if (o.has("settings")) {
            JSONObject s = o.getJSONObject("settings");
            JSONObject dj = s.optJSONObject("design");
            String lp = Ui.cupertinoId(dj != null ? dj.optString("v") : prefs.getString("design", "material")) ? "i_" : "g_";
            java.util.Iterator<String> it = s.keys();
            while (it.hasNext()) {
                String k = it.next();
                if (Backup.transientKey(k)) continue;
                JSONObject x = s.optJSONObject(k);
                if (x != null) putChecked(ed, k, x.optString("t"), x, lp);
            }
            ed.putLong("mode_t", System.currentTimeMillis());
            got.append(t("настройки")).append(' ');
        }
        boolean later = false;
        JSONObject imp = new JSONObject();
        if (o.optJSONObject("learn") != null) { imp.put("learn", o.getJSONObject("learn")); got.append(t("словарь")).append(' '); later = true; }
        if (o.has("clips") && !o.isNull("clips")) { imp.put("clips", o.getString("clips")); got.append(t("буфер")).append(' '); later = true; }
        if (later) writeImport(imp.toString());
        ed.apply();
        toast(got.length() == 0 ? t("В файле нет выбранного") : t("Импортировано: ") + got.toString().trim() + (later ? t(". Словарь и буфер применятся при следующем открытии клавиатуры") : ""));
        buildShell();
    }

    private void writeImport(String json) throws IOException {
        try { Vault.writeFile(new java.io.File(getFilesDir(), "import.json"), json.getBytes(StandardCharsets.UTF_8), 0L); }
        catch (IOException e) { throw new IOException(t("Не удалось записать данные: хранилище ключей недоступно")); }
    }


    private static boolean in(String v, String... ok) { for (String s : ok) if (s.equals(v)) return true; return false; }

    private static int clampInt(JSONObject x, int lo, int hi) throws JSONException { return Math.max(lo, Math.min(hi, x.getInt("v"))); }

    private static void putChecked(SharedPreferences.Editor ed, String k, String type, JSONObject x, String lp) throws JSONException {
        if (k.length() > 2 && k.charAt(1) == '_' && (k.charAt(0) == 'g' || k.charAt(0) == 'i') && Ui.isGlobalKey(k.substring(2))) {
            if (!k.startsWith(lp)) return;
            k = k.substring(2);
        }
        boolean b = type.equals("b"), i = type.equals("i"), s = type.equals("s");
        switch (k) {
            case "telex": case "numlong": case "undobtn": case "autofill": case "calc": case "clip_hist": case "split": case "floating": case "sms": case "shots": case "incognito": case "smartdash": case "app_bold": case "clip_close": case "clip_swipe": case "blur": case "logo":
                if (b) ed.putBoolean(k, x.getBoolean("v")); return;
            case "menu_order": if (s && x.getString("v").matches("(?!.*(.).*\\1)[0-8]{1,9}")) ed.putString(k, x.getString("v")); return;
            case "ban": if (s && x.getString("v").length() < 6000) ed.putString(k, x.getString("v").replaceAll("[^\\p{L}\\p{M}' -]", "")); return;
            case "gif_start": if (s && in(x.getString("v"), "e", "g", "l")) ed.putString(k, x.getString("v")); return;
            case "clip_days": if (i) ed.putInt(k, clampInt(x, 1, 30)); return;
            case "voice_engine": if (s && x.getString("v").matches("[\\w.$]*/?[\\w.$]*")) ed.putString(k, x.getString("v")); return;
            case "clip_swipedir": if (s && in(x.getString("v"), "l", "r")) ed.putString(k, x.getString("v")); return;
            case "swipe": case "trail": case "autocorrect": case "autocaps": case "autoperiod": case "autospace": case "clip": case "spacecursor": case "langswipe": case "clearall": case "haptic": case "slidervib": case "clipright": case "clippin": case "autopair": case "hidesysbar": case "sound": case "delslide":
                if (b) ed.putBoolean(k, x.getBoolean("v")); return;
            case "soundvol2": if (i) ed.putInt(k, clampInt(x, 0, 100)); return;
            case "hapticpct": if (i) ed.putInt(k, clampInt(x, 10, 100)); return;
            case "lpms": if (i) ed.putInt(k, clampInt(x, 50, 500)); return;
            case "gesturegap": if (i) ed.putInt(k, clampInt(x, 0, 32)); return;
            case "clearhold": if (i) ed.putInt(k, clampInt(x, 300, 1500)); return;
            case "langswipedist": if (i) ed.putInt(k, clampInt(x, 20, 100)); return;
            case "langswipedir": if (s && in(x.getString("v"), "h", "v")) ed.putString(k, x.getString("v")); return;
            case "currency": if (s && in(x.getString("v"), "", "₹", "$", "€", "£")) ed.putString(k, x.getString("v")); return;
            case "width": if (i) ed.putInt(k, clampInt(x, 50, 100)); return;
            case "padl0": case "padr0": case "padl1": case "padr1": case "padl2": case "padr2": if (i) ed.putInt(k, clampInt(x, 0, 500)); return;
            case "height": if (i) ed.putInt(k, clampInt(x, 80, 160)); return;
            case "i_blurDp": if (i) ed.putInt(k, clampInt(x, 0, 40)); return;
            case "i_panelPct": if (i) ed.putInt(k, clampInt(x, 30, 100)); return;
            case "i_panelHue": case "i_keyHue": case "g_panelHue": case "g_keyHue": if (i) ed.putInt(k, clampInt(x, 0, Theme.HUE_MAX)); return;
            case "i_panelInt": case "i_keyInt": case "g_panelInt": case "g_keyInt": if (i) ed.putInt(k, clampInt(x, 0, 100)); return;
            case "g_micpos": if (s && in(x.getString("v"), "top", "bottom", "both")) ed.putString(k, x.getString("v")); return;
            case "design": if (s && x.getString("v").matches("[a-z]{3,9}")) ed.putString(k, Ui.cupertinoId(x.getString("v")) ? "cupertino" : "material"); return;
            case "onehand": if (s && in(x.getString("v"), "off", "left", "right")) ed.putString(k, x.getString("v")); return;
            case "onehand_w": if (i) ed.putInt(k, clampInt(x, 55, 85)); return;
            case "bg_blur": if (i) ed.putInt(k, clampInt(x, 0, 25)); return;
            case "float_s": if (i) ed.putInt(k, clampInt(x, 55, 100)); return;
            case "app_lang": if (s && in(x.getString("v"), LANG_IDS)) ed.putString(k, x.getString("v")); return;
            case "app_theme": if (s && in(x.getString("v"), "auto", "light", "dark")) ed.putString(k, x.getString("v")); return;
            case "keybg": case "digits": case "words": case "langkey": case "globe": case "commakey": case "bold":
            case "popup": case "hintnum": case "hintsym": case "bottombar": case "swapicons": case "menuswap": case "toolsauto": case "mic":
                if (b) ed.putBoolean(k, x.getBoolean("v")); break;
            case "height": if (i) ed.putInt(k, clampInt(x, 80, 160)); break;
            case "round": if (i) ed.putInt(k, clampInt(x, 0, 100)); break;
            case "botpad": if (i) ed.putInt(k, clampInt(x, 0, 40)); break;
            case "panelround": if (i) ed.putInt(k, clampInt(x, 0, 32)); break;
            case "font": if (i) ed.putInt(k, clampInt(x, 70, 140)); break;
            case "dotpos": if (s && in(x.getString("v"), "right", "left", "beforecomma")) ed.putString(k, x.getString("v")); break;
            case "neon_shift": case "neon_tab": case "neon_enter": case "neon_space": case "neon_page": case "neon_comma": case "neon_period": case "neon_back":
            case "bd_shift": case "bd_tab": case "bd_enter": case "bd_space": case "bd_page": case "bd_comma": case "bd_period": case "bd_back": case "bd_other":
            case "bd_all": case "sym_all":
            case "sym_hint": case "sym_page":
                if (i) ed.putInt(k, clampInt(x, 0, Theme.NEON_COLORS.length - 1)); break;
            case "neon_glow": if (i) ed.putInt(k, clampInt(x, 0, 100)); break;
            case "neon_bw": if (i) ed.putInt(k, clampInt(x, 1, 4)); break;
            case "neon_sign": if (b) ed.putBoolean(k, x.getBoolean("v")); break;
            case "theme": if (s && in(x.getString("v"), "auto", "light", "dark")) ed.putString(k, x.getString("v")); break;
            default: break;
        }
    }

    private void toast(String s) { Toast.makeText(this, t(s), Toast.LENGTH_LONG).show(); }

    private int px(float dp) { return Math.round(dp * d); }

    private TextView label(String s, float sp, int color, int weight) {
        TextView tv = new TextView(this);
        tv.setElegantTextHeight(false);
        tv.setText(s); tv.setTextSize(sp); tv.setTextColor(color);
        boolean base = "sans-serif".equals(Ui.appFont);
        if (weight == 2 || Ui.appBold) tv.setTypeface(Ui.tf(Ui.appFont, Typeface.BOLD));
        else if (weight == 1) tv.setTypeface(Ui.tf(base ? "sans-serif-medium" : Ui.appFont, Typeface.NORMAL));
        else if (!base) tv.setTypeface(Ui.tf(Ui.appFont, Typeface.NORMAL));
        return tv;
    }

    private View title(String s) {
        TextView tv = label(s, 32, text, 2);
        tv.setPadding(px(4), px(8), 0, px(4));
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.addView(tv, new LinearLayout.LayoutParams(0, WRAP, 1f));
        SearchFabView sv = new SearchFabView(this);
        sv.setContentDescription(t("Поиск настроек"));
        sv.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { openSearch(); } });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(px(36), px(36));
        lp.rightMargin = px(8);
        lp.leftMargin = px(8);
        row.addView(sv, lp);
        return row;
    }

    private TextView section(String s) {
        TextView tv = label(s, 14, accent, 1);
        tv.setPadding(px(20), px(22), 0, px(8));
        return tv;
    }

    private static void roundClip(View v) {
        v.setOutlineProvider(android.view.ViewOutlineProvider.BACKGROUND);
        v.setClipToOutline(true);
    }

    private LinearLayout card() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setBackground(hardShadow(card));
        return l;
    }

    private void row(LinearLayout c, View v) {
        if (c.getChildCount() > 0) {
            View dv = new View(this);
            dv.setBackgroundColor(Theme.fade(line, 0.6f));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(MATCH, 1);
            lp.leftMargin = px(20); lp.rightMargin = px(20);
            c.addView(dv, lp);
        }
        c.addView(v);
    }

    private TextView rowText() {
        TextView tv = label("", 15, text, 0);
        tv.setPadding(px(20), px(14), px(20), px(14));
        return tv;
    }

    private void pressableRound(View v, int base, int pressed, float radiusDp, View.OnClickListener l) {
        StateListDrawable sl = new StateListDrawable();
        GradientDrawable p = new GradientDrawable(), n = new GradientDrawable();
        p.setColor(pressed); p.setStroke(px(2), accent);
        n.setColor(base); n.setStroke(px(2), edge());
        sl.addState(new int[]{android.R.attr.state_pressed}, p);
        sl.addState(new int[]{}, n);
        v.setBackground(sl);
        v.setClickable(true);
        v.setOnClickListener(l);
        shiftOnPress(v);
    }

    /** Karui-style edge colour: a solid 2dp outline in a muted text tone. */
    private int edge() { return Theme.mix(card, text, 0.58f); }

    /** Press feedback: the control moves 2dp toward its hard shadow while held. */
    private void shiftOnPress(final View v) {
        final float s = px(2);
        v.setOnTouchListener(new View.OnTouchListener() { @Override public boolean onTouch(View x, MotionEvent e) {
            int a = e.getActionMasked();
            if (a == MotionEvent.ACTION_DOWN) { x.setTranslationX(s); x.setTranslationY(s); }
            else if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) { x.setTranslationX(0f); x.setTranslationY(0f); }
            return false;
        } });
    }

    /** Flat filled block with a 2dp border and a hard 3dp offset shadow, no blur. */
    private android.graphics.drawable.Drawable hardShadow(int fill) {
        GradientDrawable sh = new GradientDrawable(), top = new GradientDrawable();
        sh.setColor(Theme.mix(bg, text, 0.42f));
        top.setColor(fill); top.setStroke(px(2), edge());
        android.graphics.drawable.LayerDrawable ld = new android.graphics.drawable.LayerDrawable(new android.graphics.drawable.Drawable[]{sh, top});
        ld.setLayerInset(0, px(3), px(3), 0, 0);
        ld.setLayerInset(1, 0, 0, px(3), px(3));
        return ld;
    }

    private void pressable(View v, View.OnClickListener l) {
        StateListDrawable sl = new StateListDrawable();
        sl.addState(new int[]{android.R.attr.state_pressed}, new ColorDrawable(Theme.fade(accent, 0.14f)));
        sl.addState(new int[]{}, new ColorDrawable(Color.TRANSPARENT));
        v.setBackground(sl);
        v.setClickable(true);
        v.setOnClickListener(l);
    }

    private View action(String title, String sub, View.OnClickListener l) { return action(title, sub, l, true); }

    private View action(String title, String sub, View.OnClickListener l, boolean arrow) {
        LinearLayout r = new LinearLayout(this);
        r.setTag(title);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(px(20), px(14), px(16), px(14));
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        TextView tv = label(title, 16, text, 0);
        col.addView(tv);
        if (sub != null) col.addView(label(sub, 12, muted, 0));
        r.addView(col, new LinearLayout.LayoutParams(0, WRAP, 1f));
        if (arrow) r.addView(label("›", 22, muted, 0));
        lastTitle = tv;
        pressable(r, l);
        return r;
    }

    private View step(int n, String title, View.OnClickListener l) { return step(n, title, null, l); }

    private View step(int n, String title, String sub, View.OnClickListener l) {
        LinearLayout r = new LinearLayout(this);
        r.setTag(title);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(px(16), px(12), px(16), px(12));
        TextView b = label(String.valueOf(n), 15, onAccent, 2);
        b.setGravity(Gravity.CENTER);
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.RECTANGLE); g.setColor(accent);
        b.setBackground(g);
        r.addView(b, new LinearLayout.LayoutParams(px(32), px(32)));
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(px(14), 0, 0, 0);
        col.addView(label(title, 16, text, 0));
        if (sub != null) col.addView(label(sub, 12, muted, 0));
        r.addView(col, new LinearLayout.LayoutParams(0, WRAP, 1f));
        r.addView(label("›", 22, muted, 0));
        pressable(r, l);
        return r;
    }

    private View toggle(String title, String sub, final String key, boolean def, final Runnable after) {
        LinearLayout r = new LinearLayout(this);
        r.setTag(title);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(px(20), px(12), px(20), px(12));
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.addView(label(title, 16, text, 0));
        if (sub != null) col.addView(label(sub, 12, muted, 0));
        r.addView(col, new LinearLayout.LayoutParams(0, WRAP, 1f));
        final SwitchView sw = new SwitchView(this, prefs.getBoolean(key, def), accent, onAccent, tonal, muted);
        sw.setListener(on -> { SharedPreferences.Editor ed = prefs.edit().putBoolean(key, on); if (key.equals("split") || key.equals("floating")) ed.putLong("mode_t", System.currentTimeMillis()); ed.apply(); if (after != null) hd.postDelayed(after, 230); });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(WRAP, WRAP);
        lp.leftMargin = px(12);
        r.addView(sw, lp);
        pressable(r, v -> { sw.toggle(); });
        return r;
    }

    private View slider(String title, final String key, int def, final int min, int max, final String unit) {
        return slider(title, key, def, min, max, unit, false, false);
    }

    private interface IntStore { int get(); void set(int v); }

    private View slider(String title, final String key, int def, int min, int max, String unit, boolean hue) {
        return slider(title, key, def, min, max, unit, hue, false);
    }

    private View slider(String title, final String key, final int def, int min, int max, String unit, boolean hue, boolean reset) {
        return slider(title, min, max, reset ? def : -1, unit, hue, new IntStore() {
            @Override public int get() { return prefs.getInt(key, def); }
            @Override public void set(int v) { prefs.edit().putInt(key, v).apply(); if (key.equals("hapticpct")) Haptic.pct = v; if (key.equals("width")) { SharedPreferences.Editor pe = prefs.edit(); for (String pk : new String[]{"padl0", "padr0", "padl1", "padr1", "padl2", "padr2"}) pe.remove(pk); pe.apply(); } }
        });
    }

    private View slider(String title, int min, int max, final String unit, boolean hue, final IntStore st) {
        return slider(title, min, max, -1, unit, hue, st);
    }

    private View slider(String title, int min, int max, final int def, final String unit, boolean hue, final IntStore st) {
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(px(20), px(12), px(20), px(6));
        col.setTag(title);
        LinearLayout top = new LinearLayout(this);
        final TextView val = label("", 15, muted, 0);
        final TextView reset = def >= min ? label(t("Сбросить"), 13, accent, 1) : null;
        top.addView(label(title, 16, text, 0), new LinearLayout.LayoutParams(0, WRAP, 1f));
        if (reset != null) {
            reset.setPadding(px(10), px(4), px(10), px(4));
            LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(WRAP, WRAP);
            rp.rightMargin = px(10);
            top.addView(reset, rp);
        }
        top.addView(val);
        col.addView(top);
        int cur = st.get();
        val.setText(cur + t(unit));
        final SliderView sb = new SliderView(this, min, max, cur, accent, tonal, hue);
        sb.setListener(new SliderView.Listener() {
            @Override public void onValue(int v) {
                val.setText(v + t(unit));
                if (reset != null) reset.setVisibility(def >= min && v != def ? View.VISIBLE : View.GONE);
            }
            @Override public void onStop(int v) { st.set(v); }
        });
        if (reset != null) {
            reset.setVisibility(cur != def ? View.VISIBLE : View.GONE);
            pressableRound(reset, Color.TRANSPARENT, Theme.fade(accent, 0.14f), 14, new View.OnClickListener() { @Override public void onClick(View v) {
                sb.setValue(def);
                val.setText(def + t(unit));
                st.set(def);
                reset.setVisibility(View.GONE);
            } });
        }
        col.addView(sb, new LinearLayout.LayoutParams(MATCH, WRAP));
        return col;
    }

    private static final int[] COLOR_DEFS = {210, 0, 210, 0};

    private void colorSliders(LinearLayout body, IntStore[] st, boolean inset) {
        String[] titles = {t("Цвет подложки"), t("Интенсивность подложки"), t("Цвет кнопок"), t("Интенсивность кнопок")};
        for (int i = 0; i < 4; i++) {
            boolean hue = i % 2 == 0;
            View v = slider(titles[i], 0, hue ? Theme.HUE_MAX : 100, hue ? "°" : " %", hue, COLOR_DEFS[i], st[i]);
            if (inset) v.setPadding(0, px(12), 0, px(6));
            row(body, v);
        }
    }

    private static final String[] COLOR_SUFFIX = {"panelHue", "panelInt", "keyHue", "keyInt"};

    private void colorsSection(final LinearLayout card, final String pre) {
        final LinearLayout head = (LinearLayout) action(t("Цвета"), null, null, false);
        final ChevronView cv = chevron(head, colorsOpen);
        row(card, head);
        final LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        card.addView(body);
        body.setVisibility(colorsOpen ? View.VISIBLE : View.GONE);
        final IntStore[] st = new IntStore[4];
        for (int i = 0; i < 4; i++) {
            final String key = pre + COLOR_SUFFIX[i];
            final int def = COLOR_DEFS[i];
            st[i] = new IntStore() {
                @Override public int get() { return prefs.getInt(key, def); }
                @Override public void set(int v) { prefs.edit().putInt(key, v).apply(); }
            };
        }
        if (colorsOpen) colorSliders(body, st, false);
        head.setOnClickListener(v -> {
            colorsOpen = !colorsOpen;
            cv.setOpen(colorsOpen);
            if (colorsOpen && body.getChildCount() == 0) colorSliders(body, st, false);
            animateOpen(body, colorsOpen);
        });
    }

    private View segment(String title, final String key, final String def, final Runnable after, final String... pairs) {
        LinearLayout col = new LinearLayout(this);
        col.setTag(title);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(px(20), px(12), px(20), px(14));
        col.addView(label(title, 16, text, 0));
        int n = pairs.length / 2, sel = 0;
        String cur = prefs.getString(key, def);
        String[] labs = new String[n];
        for (int i = 0; i < n; i++) { labs[i] = pairs[2 * i + 1]; if (pairs[2 * i].equals(cur)) sel = i; }
        SegmentView seg = new SegmentView(this, labs, sel, accent, onAccent, tonal, text);
        seg.setListener(new SegmentView.Listener() { @Override public void onSelect(int i) { SharedPreferences.Editor ed = prefs.edit().putString(key, pairs[2 * i]); if (key.equals("onehand")) ed.putLong("mode_t", System.currentTimeMillis()); ed.apply(); if (after != null) hd.postDelayed(after, 280); } });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(MATCH, WRAP);
        lp.topMargin = px(10);
        col.addView(seg, lp);
        return col;
    }

    private boolean neonOpen, bordersOpen, symbolsOpen;

    private static final String[] NEON_TITLES = {"Shift", "Tab", "Enter", "Space", "123", ",", ".", "Backspace"};

    private boolean folded(int which) { return which == 0 ? neonOpen : which == 1 ? bordersOpen : symbolsOpen; }

    /** Collapsible section header; a section stays shut until tapped and stays open while its settings change. */
    private View foldHeader(final String title, final int which, final Runnable again) {
        TextView tv = section(title + (folded(which) ? "   \u25B4" : "   \u25BE"));
        tv.setPadding(px(20), px(22), px(20), px(8));
        tv.setMinHeight(px(48));
        tv.setTag(title);
        tv.setClickable(true);
        tv.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (which == 0) neonOpen = !neonOpen; else if (which == 1) bordersOpen = !bordersOpen; else symbolsOpen = !symbolsOpen;
                again.run();
            }
        });
        return tv;
    }

    private View neonRow(String title, final String key, final Runnable after) {
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setTag(title);
        col.setPadding(px(20), px(12), 0, px(14));
        col.addView(label(title, 16, text, 0));
        HorizontalScrollView hs = new HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        hs.setOverScrollMode(View.OVER_SCROLL_NEVER);
        LinearLayout chips = new LinearLayout(this);
        chips.setPadding(0, px(10), px(20), 0);
        final int cur = prefs.getInt(key, 0);
        for (int i = 0; i < Theme.NEON_COLORS.length; i++) {
            final int idx = i;
            TextView c = label(i == 0 ? "A" : "", 14, Color.WHITE, 2);
            c.setGravity(Gravity.CENTER);
            GradientDrawable g = new GradientDrawable();
            g.setShape(GradientDrawable.RECTANGLE);
            g.setColor(i == 0 ? Color.rgb(120, 124, 134) : Theme.NEON_COLORS[i]);
            if (i == cur) g.setStroke(px(3), text);
            c.setBackground(g);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(px(40), px(40));
            lp.rightMargin = px(10);
            c.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) {
                prefs.edit().putInt(key, idx).apply();
                after.run();
            } });
            chips.addView(c, lp);
        }
        hs.addView(chips);
        col.addView(hs);
        return col;
    }

    private View colorRow(String title, final String key, String def, final Runnable after) {
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(px(20), px(12), 0, px(14));
        col.addView(label(title, 16, text, 0));
        HorizontalScrollView hs = new HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        hs.setOverScrollMode(View.OVER_SCROLL_NEVER);
        LinearLayout chips = new LinearLayout(this);
        chips.setPadding(0, px(10), px(20), 0);
        String cur = prefs.getString(key, def);
        for (final String sch : Theme.SCHEMES) {
            TextView c = label(sch.equals("auto") ? "A" : "", 14, Color.WHITE, 2);
            c.setGravity(Gravity.CENTER);
            GradientDrawable g = new GradientDrawable();
            g.setShape(GradientDrawable.RECTANGLE);
            int seed = Theme.seedOf(sch);
            g.setColor(seed != 0 ? seed : Color.rgb(120, 124, 134));
            if (sch.equals(cur)) g.setStroke(px(3), text);
            c.setBackground(g);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(px(40), px(40));
            lp.rightMargin = px(10);
            c.setOnClickListener(v -> { prefs.edit().putString(key, sch).apply(); after.run(); });
            chips.addView(c, lp);
        }
        hs.addView(chips);
        col.addView(hs);
        return col;
    }

    @SuppressWarnings("deprecation")
    private SharedPreferences keyboardState() { return new RemotePrefs(this, "lbs"); }

    private void personalWords(final LinearLayout c2) {
        SharedPreferences st = keyboardState();
        long done = st.getLong("forget_done", 0L), stamp = prefs.getLong("forget_stamp", 0L);
        HashSet<String> pending = new HashSet<>();
        if (stamp > done) { for (String w : prefs.getString("forget", "").split(" ")) if (!w.isEmpty()) pending.add(w); }
        else if (!prefs.getString("forget", "").isEmpty()) prefs.edit().remove("forget").apply();
        String[] ld = Backup.learnData(this, keyboardState());
        if (ld == null) ld = new String[]{"", "", "", ""};
        HashSet<String> own = new HashSet<>();
        for (String w : ld[3].split(" ")) if (!w.isEmpty()) own.add(w);
        final ArrayList<String[]> items = new ArrayList<>();
        ArrayList<String[]> counted = new ArrayList<>();
        HashSet<String> seen = new HashSet<>();
        for (String w : ld[2].split(" ")) if (!w.isEmpty() && !pending.contains(w) && seen.add(w)) items.add(new String[]{w, "0"});
        for (String e : ld[0].split(" ")) {
            int i = e.lastIndexOf(':');
            if (i < 1) continue;
            String w = e.substring(0, i);
            if (pending.contains(w) || !own.contains(w)) continue;
            int n;
            try { n = Integer.parseInt(e.substring(i + 1)); } catch (NumberFormatException ex) { continue; }
            if (n >= 2 && seen.add(w)) counted.add(new String[]{w, String.valueOf(n)});
        }
        Collections.sort(counted, new java.util.Comparator<String[]>() { @Override public int compare(String[] a, String[] b) { return Integer.parseInt(b[1]) - Integer.parseInt(a[1]); } });
        items.addAll(counted);

        final LinearLayout head = (LinearLayout) action(t("Личные слова") + ": " + items.size(), null, null, false);
        addRed(head, t("Сбросить"), v -> { askResetWords(); });
        final ChevronView cv = chevron(head, wordsOpen);
        final int total = items.size();
        row(c2, head);
        final LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        c2.addView(body);
        body.setVisibility(wordsOpen ? View.VISIBLE : View.GONE);
        if (wordsOpen) buildWords(body, items);
        head.setOnClickListener(v -> {
            wordsOpen = !wordsOpen;
            cv.setOpen(wordsOpen);
            if (wordsOpen && body.getChildCount() == 0) buildWords(body, items);
            animateOpen(body, wordsOpen);
        });
    }

    private boolean hasVib() {
        android.os.Vibrator vb = getSystemService(android.os.Vibrator.class);
        return vb != null && vb.hasVibrator();
    }


    private String fontName(String name) {
        int st = Fonts.style(name);
        return Fonts.title(name) + (st == 2 ? " · " + t("курсив") : st == 1 ? " · " + t("жирный") : "");
    }

    private View fontRow(final String title, final String key, final Runnable cb) {
        final String cur = prefs.getString(key, "sans-serif");
        return action(title, fontName(cur), v -> {
            final Dlg d = dlg().setTitle(title);
            for (final String name : Fonts.list()) {
                boolean on = name.equals(cur);
                TextView r = label(fontName(name), 16, on ? accent : text, on ? 1 : 0);
                r.setSelected(on);
                r.setTypeface(Ui.tf(name, Typeface.NORMAL));
                r.setPadding(px(16), px(14), px(16), px(14));
                pressableRound(r, Color.TRANSPARENT, Theme.fade(accent, 0.14f), 12, x -> {
                    d.dismiss();
                    prefs.edit().putString(key, name).apply();
                    if (key.equals("app_font")) Ui.appFont = name;
                    if (cb != null) cb.run(); else showTab(false);
                });
                d.addView(r);
            }
            d.show();
        });
    }

    private static final String[] RESET_INPUT = {"swipe", "trail", "autocorrect", "autocaps", "autoperiod", "autospace", "smartdash", "numlong", "incognito", "autofill", "undobtn", "sms", "shots", "calc", "clip", "spacecursor", "langswipe", "langswipedir", "langswipedist", "delslide", "clearall", "clearhold", "haptic", "sound", "soundvol2", "sound_style", "telex", "layvar", "voice_engine", "gif_start"};
    private static final String[] RESET_DATA = {"clip_hist", "clip_close", "clip_swipe", "clip_swipedir", "clip_days", "bk_settings", "bk_learn", "bk_clips", "bk_enc", "ab_on", "ab_days", "ab_dir", "ab_pw", "ab_doc", "ab_last"};
    private static final String[] RESET_MORE = {"app_theme", "app_palette", "app_font", "app_bold", "app_lang"};

    private void resetGroup(LinearLayout card) {
        final LinearLayout head = (LinearLayout) action(t("Сброс настроек"), null, null, false);
        final ChevronView cv = chevron(head, resetOpen);
        row(card, head);
        final LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setVisibility(resetOpen ? View.VISIBLE : View.GONE);
        String[] names = {t("Вид"), t("Ввод"), t("Данные"), t("Ещё")};
        for (int i = 0; i < 4; i++) {
            final int tab = i;
            LinearLayout r = new LinearLayout(this);
            r.setGravity(Gravity.CENTER_VERTICAL);
            r.setPadding(px(20), px(6), px(16), px(6));
            r.addView(label(names[i], 16, text, 0), new LinearLayout.LayoutParams(0, WRAP, 1f));
            addRed(r, t("Сбросить"), v -> resetTab(tab));
            body.addView(r);
        }
        LinearLayout all = new LinearLayout(this);
        all.setGravity(Gravity.CENTER_VERTICAL);
        all.setPadding(px(12), px(8), px(8), px(8));
        android.graphics.drawable.GradientDrawable mark = new android.graphics.drawable.GradientDrawable();
        mark.setColor(Theme.fade(0xFFE5484D, 0.10f));
        mark.setCornerRadius(px(16));
        all.setBackground(mark);
        all.addView(label(t("Все настройки"), 16, 0xFFE5484D, 1), new LinearLayout.LayoutParams(0, WRAP, 1f));
        addRed(all, t("Сбросить"), v -> askResetAll());
        LinearLayout.LayoutParams allLp = new LinearLayout.LayoutParams(MATCH, WRAP);
        allLp.setMargins(px(8), px(2), px(8), px(8));
        body.addView(all, allLp);
        card.addView(body);
        head.setOnClickListener(v -> { resetOpen = !resetOpen; cv.setOpen(resetOpen); animateOpen(body, resetOpen); });
    }

    private void resetTab(int tab) {
        SharedPreferences.Editor ed = prefs.edit();
        if (tab == 0) {
            for (String k : prefs.getAll().keySet()) if (k.startsWith("dz:")) ed.remove(k);
            for (int i = Ui.LOOK_FROM; i < Ui.GLOBAL_KEYS.length; i++) ed.remove(Ui.GLOBAL_KEYS[i]);
            for (String k : Ui.DESIGN_EXTRA) ed.remove(k);
            ed.remove("design").remove("bg_ts");
            bgFile().delete();
            ed.putLong("mode_t", System.currentTimeMillis());
        } else {
            if (tab == 2) dropGifDir();
            for (String k : tab == 1 ? RESET_INPUT : tab == 2 ? RESET_DATA : RESET_MORE) ed.remove(k);
        }
        ed.apply();
        Ui.appFont = prefs.getString("app_font", "sans-serif");
        if (tab == 3) buildShell(true); else showTab(false);
        toast(t("Сброшено"));
    }

    private void askResetAll() {
        final boolean[] wipe = {false};
        final LinearLayout r = new LinearLayout(this);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(px(16), px(12), px(16), px(12));
        r.addView(label(t("Также удалить личные данные"), 16, text, 0), new LinearLayout.LayoutParams(0, WRAP, 1f));
        final SwitchView sw = new SwitchView(this, false, accent, onAccent, tonal, muted);
        sw.setListener(on -> wipe[0] = on);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(WRAP, WRAP);
        lp.leftMargin = px(12);
        r.addView(sw, lp);
        pressableRound(r, Color.TRANSPARENT, Theme.fade(accent, 0.14f), 12, v -> sw.toggle());
        final Dlg d = dlg().setTitle(t("Сбросить все настройки?")).setMessage(t("Это действие нельзя отменить"));
        d.addView(r);
        d.setPositiveButton(t("Сбросить"), (dd, w) -> {
            dropGifDir();
            SharedPreferences.Editor ed = prefs.edit();
            for (String k : prefs.getAll().keySet()) {
                if (k.equals("glob2") || k.equals("mode_t") || !wipe[0] && (k.equals("ban") || k.startsWith("forget"))) continue;
                ed.remove(k);
            }
            bgFile().delete();
            long now = System.currentTimeMillis();
            ed.putLong("mode_t", now);
            if (wipe[0]) ed.putLong("reset_words", now).putLong("clip_clear", now);
            ed.apply();
            Ui.appFont = "sans-serif";
            buildShell(true);
            toast(t("Сброшено"));
        });
        d.setNegativeButton(t("Отмена"), null);
        d.show();
    }

    private void askResetWords() {
        dlg().setTitle(t("Сбросить все личные слова?"))
            .setMessage(t("Будут удалены все запомненные слова и сочетания. Это произойдёт при следующем открытии клавиатуры."))
            .setPositiveButton(t("Сбросить"), (dd, x) -> {
                prefs.edit().putLong("reset_words", System.currentTimeMillis()).apply();
                setStatus(t("Личные слова будут сброшены при следующем открытии клавиатуры"));
            })
            .setNegativeButton(t("Отмена"), null).show();
    }

    private void buildWords(LinearLayout body, final ArrayList<String[]> items) {
        final LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        EditText q = field(t("Поиск слова"), false);
        q.setText(wordsFilter);
        q.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void afterTextChanged(Editable e) { wordsFilter = e.toString(); fillWords(box, items); }
        });
        row(body, pwRow(q, false));
        row(body, action(t("Скрытые слова"), null, v -> { askBan(); }));
        body.addView(box);
        fillWords(box, items);
    }

    private void fillWords(LinearLayout box, ArrayList<String[]> items) {
        box.removeAllViews();
        String f = wordsFilter.trim().toLowerCase(java.util.Locale.ROOT);
        int shown = 0, total = 0;
        for (String[] it : items) {
            if (!f.isEmpty() && !it[0].contains(f)) continue;
            total++;
            if (shown >= 200) continue;
            shown++;
            final String w = it[0];
            LinearLayout r = new LinearLayout(this);
            r.setGravity(Gravity.CENTER_VERTICAL);
            r.setPadding(px(20), px(12), px(20), px(12));
            r.addView(label(w, 16, text, 0), new LinearLayout.LayoutParams(0, WRAP, 1f));
            r.addView(label(it[1].equals("0") ? t("не исправлять") : "×" + it[1], 13, muted, 0));
            pressable(r, v -> {
                dlg().setTitle(t("Забыть «") + w + "»?")
                    .setMessage(t("Слово перестанет считаться вашим, пропадёт из запомненных сочетаний."))
                    .setPositiveButton(t("Забыть"), (dd, x) -> { forget(w); })
                    .setNegativeButton(t("Отмена"), null).show();
            });
            box.addView(r);
        }
        if (total > shown) { TextView more = rowText(); more.setText(t("…и ещё ") + (total - shown)); more.setTextColor(muted); box.addView(more); }
    }

    private void forget(String w) {
        SharedPreferences st = keyboardState();
        String cur = prefs.getLong("forget_stamp", 0L) > st.getLong("forget_done", 0L) ? prefs.getString("forget", "") : "";
        if (cur.length() > 3000) cur = "";
        prefs.edit().putString("forget", (cur + " " + w).trim()).putLong("forget_stamp", System.currentTimeMillis()).apply();
        showTab(false);
    }

    private void setStatus(final String s) {
        runOnUiThread(() -> { if (status != null && status.getParent() != null) { status.setText(s); status.setVisibility(s == null || s.isEmpty() ? View.GONE : View.VISIBLE); } else Toast.makeText(this, s, Toast.LENGTH_LONG).show(); });
    }

    private void importDict() {
        if (busy) return;
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        pick(i, REQ_DICT);
    }

    private void buildDict(final Uri uri) {
        String name = "";
        try (android.database.Cursor c = getContentResolver().query(uri, new String[]{android.provider.OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst()) name = c.getString(0);
        } catch (RuntimeException ignored) { }
        String low = name == null ? "" : name.toLowerCase(java.util.Locale.ROOT);
        if (low.startsWith("hinglish_") || low.startsWith("hi-latn_") || low.startsWith("hi_latn_")) { startBuild(uri, Layouts.HINGLISH); return; }
        java.util.regex.Matcher mm = java.util.regex.Pattern.compile("^([a-z]{2,3}(?:_[a-z]{2})?)[_-]").matcher(low);
        String code = mm.find() ? dictCode(mm.group(1)) : null;
        if (code != null) {
            Layouts.L l = Layouts.byLang(code);
            if (l != null) { startBuild(uri, l); return; }
        }
        detectAndAsk(uri);
    }

    private static final String[] FW = {"af", "ar", "bg", "bn", "br", "bs", "ca", "cs", "da", "de", "el", "en", "eo", "es", "et", "eu", "fa", "fi", "fr", "gl", "he", "hr", "hu", "hy", "id", "is", "it", "ka", "kk", "lt", "lv", "mk", "ml", "ms", "nl", "no", "pl", "pt", "pt_br", "ro", "si", "sk", "sl", "sq", "sr", "sv", "ta", "te", "th", "tl", "tr", "uk", "ur", "vi", "ze_en"};

    private static final String DICT_PAGE = "<!doctype html><meta charset=utf-8><meta name=viewport content='width=device-width,initial-scale=1'><meta name=color-scheme content='light dark'>"
            + "<style>@keyframes r{to{transform:rotate(360deg)}}#s{width:34px;height:34px;margin:22px auto;border:4px solid #8884;border-top-color:#6D7FEA;border-radius:50%;animation:r .8s linear infinite}</style>"
            + "<body style='font:18px sans-serif;margin:0;padding:32px 20px;text-align:center'><p id=m></p><div id=s></div><button id=b style='font:inherit;padding:12px 28px;display:none'></button><script>"
            + "var U=@U,N=[@F,@G],m=document.getElementById('m'),b=document.getElementById('b'),s=document.getElementById('s'),T=@A;"
            + "function rd(r){var L=+r.headers.get('content-length')||0,q=r.body&&r.body.getReader?r.body.getReader():null,c=[],g=0;if(!q)return r.blob();"
            + "function p(){return q.read().then(function(d){if(d.done)return new Blob(c);c.push(d.value);g+=d.value.length;if(L)m.textContent=T+' '+Math.min(99,Math.round(100*g/L))+'%';return p()})}return p()}"
            + "function load(i){fetch(U+N[i]).then(function(r){if(!r.ok)throw 0;return rd(r)}).then(function(x){s.style.display='none';m.textContent='';b.textContent=@S;b.style.display='inline-block';"
            + "b.onclick=function(){var a=document.createElement('a');a.href=URL.createObjectURL(x);a.download=N[i];document.body.appendChild(a);a.click();b.style.display='none';m.textContent=@D}})"
            + ".catch(function(){if(i+1<N.length)load(i+1);else{s.style.display='none';m.textContent=@E;b.textContent=@R;b.onclick=go;b.style.display='inline-block'}})}"
            + "function go(){m.textContent=T;s.style.display='block';b.style.display='none';load(0)}go()</script>";

    private String fwName(String code) {
        String base = code.equals("ze_en") ? "en" : code;
        int u = base.indexOf('_');
        java.util.Locale loc = u > 0 ? new java.util.Locale(base.substring(0, u), base.substring(u + 1).toUpperCase(java.util.Locale.ROOT)) : new java.util.Locale(base);
        String n = loc.getDisplayName(loc);
        if (n.isEmpty() || n.equalsIgnoreCase(code)) n = loc.getDisplayName(java.util.Locale.ENGLISH);
        return n.substring(0, 1).toUpperCase(loc) + n.substring(1) + " (" + code + ")";
    }

    private void downloadDicts() {
        final String[] names = new String[FW.length];
        for (int k = 0; k < FW.length; k++) names[k] = fwName(FW[k]);
        dlg().setTitle(t("Загрузить словарь")).setSingleChoice(names, -1, new Pick() { @Override public void on(int k) { openDictPage(FW[k]); } })
                .setNegativeButton(t("Отмена"), null).show();
    }

    private void openDictPage(String code) {
        String base = "https://raw.githubusercontent.com/hermitdave/FrequencyWords/master/content/2018/" + code + "/";
        String html = DICT_PAGE.replace("@U", org.json.JSONObject.quote(base)).replace("@F", org.json.JSONObject.quote(code + "_full.txt")).replace("@G", org.json.JSONObject.quote(code + "_50k.txt"))
                .replace("@R", org.json.JSONObject.quote(t("Повторить"))).replace("@A", org.json.JSONObject.quote(t("Скачиваю словарь…")))
                .replace("@D", org.json.JSONObject.quote(t("Готово. Теперь импортируйте файл в MysticLight")))
                .replace("@E", org.json.JSONObject.quote(t("Не получилось скачать")));
        try {
            java.io.File dir = new java.io.File(getCacheDir(), "dict");
            if (!dir.isDirectory() && !dir.mkdirs()) throw new java.io.IOException();
            java.io.File f = new java.io.File(dir, "dict_" + code + ".html");
            try (java.io.FileOutputStream o = new java.io.FileOutputStream(f)) { o.write(html.getBytes(java.nio.charset.StandardCharsets.UTF_8)); }
            Intent i = new Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse("content://" + getPackageName() + ".dictpage/dict_" + code + ".html"), "text/html").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(i);
            return;
        } catch (java.io.IOException | RuntimeException ignored) { }
        try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/hermitdave/FrequencyWords/tree/master/content/2018/" + code))); }
        catch (RuntimeException e) { toast(t("Не получилось открыть браузер")); }
    }

    private static String dictCode(String c) {
        if (c.equals("ze_en")) return "en";
        if (c.equals("hi") || c.equals("hi_in")) return "hinglish";
        int u = c.indexOf('_');
        return u > 0 ? c.substring(0, u) : c;
    }

    private void detectAndAsk(final Uri uri) {
        busy = true;
        setStatus(t("Определяю язык словаря…"));
        new Thread(() -> {
            final java.util.ArrayList<String> w = new java.util.ArrayList<>(400);
            try (java.io.BufferedReader br = new java.io.BufferedReader(new java.io.InputStreamReader(getContentResolver().openInputStream(uri), StandardCharsets.UTF_8), 1 << 14)) {
                String line;
                while (w.size() < 400 && (line = LexBuilder.readLine(br)) != null) {
                    int sp = line.indexOf(' ');
                    String x = (sp < 0 ? line : line.substring(0, sp)).trim().toLowerCase(java.util.Locale.ROOT);
                    if (!x.isEmpty() && x.length() <= 40) w.add(x);
                }
            } catch (Exception | OutOfMemoryError ignored) { }
            final String g = LangDetect.detect(w);
            runOnUiThread(() -> {
                busy = false;
                setStatus("");
                final Layouts.L l = g == null ? null : Layouts.byLang(g.equals("hi") ? "hinglish" : g);
                if (l == null) { pickLang(uri); return; }
                dlg().setTitle(l.name).setMessage(t("Похоже, это словарь этого языка. Верно?"))
                        .setPositiveButton(t("Да"), (d, x) -> { startBuild(uri, l); })
                        .setNegativeButton(t("Другой язык"), (d, x) -> { pickLang(uri); }).show();
            });
        }, "lex-detect").start();
    }

    private void pickLang(final Uri uri) {
        final String[] ids = Layouts.supportedIds(), nm = new String[ids.length];
        Integer[] ord = new Integer[ids.length];
        for (int k = 0; k < ids.length; k++) { Layouts.L x = Layouts.byLang(ids[k]); nm[k] = x != null ? x.name : ids[k]; ord[k] = k; }
        java.util.Arrays.sort(ord, new java.util.Comparator<Integer>() { @Override public int compare(Integer a, Integer b) { return nm[a].compareToIgnoreCase(nm[b]); } });
        final String[] names = new String[ids.length], sid = new String[ids.length];
        for (int k = 0; k < ord.length; k++) { names[k] = nm[ord[k]]; sid[k] = ids[ord[k]]; }
        dlg().setTitle(t("Для какого языка этот словарь?")).setSingleChoice(names, -1, new Pick() { @Override public void on(int k) { Layouts.L l = Layouts.byLang(sid[k]); if (l != null) startBuild(uri, l); } })
                .setNegativeButton(t("Отмена"), null).show();
    }

    private void startBuild(final Uri uri, final Layouts.L l) {
        busy = true;
        setStatus(t("Строю словарь…"));
        new Thread(new Runnable() { @Override public void run() {
            try (InputStream in = getContentResolver().openInputStream(uri)) {
                final int cnt = LexBuilder.build(l.id, in, 150000, Lexicon.file(SettingsActivity.this, l.id));
                Lexicon.restore(SettingsActivity.this, l.id);
                prefs.edit().putLong("lex_ver", System.currentTimeMillis()).apply();
                runOnUiThread(new Runnable() { @Override public void run() {
                    setStatus(l.name + ": " + cnt + " " + t("слов"));
                    showTab(false);
                    if (!SysLangs.enabled(SettingsActivity.this, null).contains(l)) offerEnable(l);
                } });
            } catch (Exception | OutOfMemoryError e) {
                String em = e.getMessage();
                if (em == null) em = e.getClass().getSimpleName();
                if (em.equals("big")) em = t("файл слишком большой");
                else if (em.startsWith("few ")) em = t("Слишком мало слов в файле") + " (" + em.substring(4) + ")";
                setStatus(t("Не получилось: ") + em);
            } finally {
                busy = false;
                if (stopped) hd.postDelayed(killR, 400);
            }
        } }, "lex-import").start();
    }

    private void offerEnable(Layouts.L l) {
        dlg().setTitle(l.name).setMessage(t("Раскладка не включена в системе. Включить?"))
            .setPositiveButton(t("Включить"), (d, w) -> { openSystemLanguages(); })
            .setNegativeButton(t("Позже"), null).show();
    }

    private ArrayList<String> dictIds() { return new ArrayList<>(Lexicon.ids(this)); }

    private void deleteDict(String id) {
        Lexicon.remove(this, id);
        prefs.edit().putLong("lex_ver", System.currentTimeMillis()).apply();
    }

    private View dictRow(final String id) {
        Layouts.L l = Layouts.byLang(id);
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        TextView tv = label((l != null ? l.name : id) + " \u2014 " + Lexicon.count(this, id) + " " + t("слов"), 15, text, 0);
        tv.setPadding(px(20), px(14), px(8), px(14));
        r.addView(tv, new LinearLayout.LayoutParams(0, WRAP, 1f));
        addRed(r, t("Удалить"), v -> { askDeleteDict(id); });
        return r;
    }

    private void addChip(LinearLayout r, String text, View.OnClickListener l) {
        TextView bt = label(text, 14, accent, 1);
        bt.setGravity(Gravity.CENTER);
        bt.setPadding(px(14), px(8), px(14), px(8));
        pressableRound(bt, Theme.fade(accent, 0.14f), Theme.fade(accent, 0.30f), 16, l);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(WRAP, WRAP);
        lp.setMargins(px(8), 0, px(16), 0);
        r.addView(bt, lp);
    }

    private void addRed(LinearLayout r, String text, View.OnClickListener l) {
        final int red = 0xFFE5484D;
        TextView bt = label(text, 14, red, 1);
        bt.setGravity(Gravity.CENTER);
        bt.setPadding(px(14), px(8), px(14), px(8));
        pressableRound(bt, Theme.fade(red, 0.14f), Theme.fade(red, 0.30f), 16, l);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(WRAP, WRAP);
        lp.setMargins(0, 0, px(16), 0);
        r.addView(bt, lp);
    }

    private void askDeleteDict(final String id) {
        dlg().setTitle(t("Удалить словарь?")).setMessage(t("Подсказки и исправления для этого языка перестанут работать, пока вы не импортируете словарь снова."))
                .setNegativeButton(t("Отмена"), null)
                .setPositiveButton(t("Удалить"), (d, w) -> {
                    deleteDict(id);
                    setStatus(t("Словарь удалён"));
                    showTab(false);
                }).show();
    }

    private static final String[][] SEARCH = {
        {"Включить в настройках", "0"}, {"Выбрать клавиатуру", "0"}, {"Выбрать раскладку", "0"}, {"Проверка ввода", "0"},
        {"Дизайн", "1"}, {"Тема", "1"}, {"Цвета клавиатуры", "1"}, {"Размытие подложки", "1"}, {"Сила размытия", "1"},
        {"Непрозрачность подложки", "1"}, {"Цвета", "1"}, {"Высота клавиатуры", "1"}, {"Ширина клавиатуры", "1"},
        {"Валюта", "1"}, {"Закругление клавиш", "1"}, {"Закругление клавиатуры", "1"}, {"Нижний отступ", "1"}, {"Нижний зазор (жесты)", "1"}, {"Скрыть системную панель клавиатуры", "1"}, {"Автопарные скобки и кавычки", "2"},
        {"Размер шрифта", "1"}, {"Жирный шрифт", "1"}, {"Приложения", "1"}, {"Подложки клавиш", "1"},
        {"Показывать ряд цифр", "1"}, {"Показывать подсказки", "1"}, {"Отдельная клавиша языка", "1"},
        {"Глобус вместо смайла", "1"}, {"Запятая вместо смайла", "1"}, {"Увеличивать при нажатии", "1"},
        {"Значок L на пробеле", "1"}, {"Показывать микрофон", "1"}, {"Нижняя панель", "1"}, {"Режим одной руки", "1"},
        {"Разделённая клавиатура", "1"},
        {"Непрерывный ввод", "2"}, {"Рисовать линию", "2"}, {"Автоисправление", "2"}, {"Заглавные автоматически", "2"},
        {"Точки автоматически", "2"}, {"Пробел после . и ,", "2"}, {"Умное тире", "2"}, {"Режим инкогнито", "2"},
        {"Автозаполнение", "2"}, {"Кнопка «Отменить»", "2"}, {"Коды из СМС", "2"}, {"Недавние скриншоты в подсказках", "2"},
        {"Калькулятор", "2"}, {"Буфер обмена в подсказках", "2"}, {"Курсор свайпом по пробелу", "2"},
        {"Язык свайпом по пробелу", "2"}, {"Удаление слов свайпом", "2"}, {"Стереть всё", "2"}, {"Время удержания", "2"},
        {"Вибрация", "2"}, {"Сила вибрации", "2"}, {"Вибрация на ползунках", "2"}, {"Задержка долгого нажатия", "2"}, {"Звук нажатий", "2"}, {"Громкость звука нажатий", "2"},
        {"Словари", "3"}, {"Загрузить словарь", "3"}, {"Импортировать словарь", "3"}, {"Личные слова (самообучение)", "3"},
        {"Буфер обмена", "3"}, {"История буфера обмена", "3"}, {"Резервная копия", "3"},
        {"Настройки приложения", "4"}, {"Клавиша точки", "1"}, {"Неоновые клавиши", "1"}, {"Рамки клавиш", "1"}, {"Цвета символов", "1"}, {"Буфер справа от микрофона", "2"}, {"Язык приложения", "4"}, {"Цвета приложения", "4"}, {"Значок", "4"},
        {"Поддержать проект", "4"}, {"Правовая информация", "4"}
    };

    private void openSearch() {
        final Dlg d = dlg().setTitle(t("Поиск настроек"));
        final EditText input = new EditText(this);
        input.setSingleLine(true);
        input.setHint(t("Поиск"));
        input.setTextSize(16);
        input.setTextColor(text);
        input.setHintTextColor(muted);
        input.setBackgroundColor(Color.TRANSPARENT);
        input.setPadding(px(20), px(10), px(20), px(10));
        d.addView(input);
        final LinearLayout results = new LinearLayout(this);
        results.setOrientation(LinearLayout.VERTICAL);
        d.addView(results);
        input.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void afterTextChanged(Editable e) { fillSearch(results, d, e.toString()); }
        });
        fillSearch(results, d, "");
        d.setNegativeButton(t("Отмена"), null);
        d.show();
        input.requestFocus();
    }

    private void fillSearch(LinearLayout box, final Dlg d, String q) {
        box.removeAllViews();
        String query = q == null ? "" : q.trim().toLowerCase(java.util.Locale.ROOT);
        int shown = 0;
        for (final String[] e : SEARCH) {
            String label = t(e[0]);
            if (!query.isEmpty() && !label.toLowerCase(java.util.Locale.ROOT).contains(query)) continue;
            final int target = Integer.parseInt(e[1]);
            TextView r = label(label, 16, text, 0);
            r.setPadding(px(20), px(14), px(20), px(14));
            pressable(r, new View.OnClickListener() { @Override public void onClick(View v) {
                d.dismiss();
                pendingScroll = t(e[0]);
                tab = target;
                showTab(false);
            } });
            box.addView(r);
            shown++;
        }
        if (shown == 0) {
            TextView r = label(t("Ничего не найдено"), 15, muted, 0);
            r.setPadding(px(20), px(16), px(20), px(16));
            box.addView(r);
        }
    }

    private void scrollToTag(String tag) {
        View v = findTagged(content, tag);
        if (v == null) return;
        int y = 0;
        View cur = v;
        while (cur != null && cur != content) { y += cur.getTop(); cur = (View) cur.getParent(); }
        sv.smoothScrollTo(0, Math.max(0, y - px(12)));
    }

    private static View findTagged(View root, String tag) {
        if (root == null) return null;
        if (tag.equals(root.getTag())) return root;
        if (root instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) root;
            for (int i = 0; i < g.getChildCount(); i++) {
                View r = findTagged(g.getChildAt(i), tag);
                if (r != null) return r;
            }
        }
        return null;
    }

    private final class SearchFabView extends View {
        private final Paint sp = new Paint(Paint.ANTI_ALIAS_FLAG), sf = new Paint(Paint.ANTI_ALIAS_FLAG);
        private android.graphics.Shader glass;
        SearchFabView(Context c) { super(c); }
        @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
            super.onSizeChanged(w, h, ow, oh);
            float discR = Math.min(w, h) / 2f - px(2);
            glass = new android.graphics.LinearGradient(w / 2f, h / 2f - discR, w / 2f, h / 2f + discR,
                    Color.argb(64, 255, 255, 255), Theme.fade(accent, 0.16f), android.graphics.Shader.TileMode.CLAMP);
        }
        @Override protected void onDraw(Canvas cv) {
            // Glass disc with a short-handled magnifier: a translucent vertical sheen over
            // the accent tint, a hairline rim, and a compact lens — the shared search glyph
            // had a handle nearly as long as the lens diameter, which looked straggly here.
            // The gradient is built once per size (onSizeChanged), never per frame.
            float w = getWidth(), h = getHeight(), cx = w / 2f, cy = h / 2f;
            float discR = Math.min(w, h) / 2f - px(2);
            sf.setStyle(Paint.Style.FILL);
            sf.setShader(glass);
            cv.drawCircle(cx, cy, discR, sf);
            sf.setShader(null);
            sp.setStyle(Paint.Style.STROKE);
            sp.setStrokeWidth(px(1));
            sp.setColor(Theme.fade(accent, 0.30f));
            cv.drawCircle(cx, cy, discR - px(0.5f), sp);
            float lr = discR * 0.44f, lx = cx - discR * 0.10f, ly = cy - discR * 0.10f;
            sp.setStrokeWidth(px(2.1f));
            sp.setStrokeCap(Paint.Cap.ROUND);
            sp.setStrokeJoin(Paint.Join.ROUND);
            sp.setColor(accent);
            cv.drawCircle(lx, ly, lr, sp);
            cv.drawLine(lx + lr * 0.72f, ly + lr * 0.72f, lx + lr * 1.30f, ly + lr * 1.30f, sp);
        }
    }
}
