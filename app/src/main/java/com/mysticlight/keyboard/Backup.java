package com.mysticlight.keyboard;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;

final class Backup {
    private Backup() { }

    static JSONObject typed(Object v) throws JSONException {
        JSONObject x = new JSONObject();
        x.put("t", v instanceof Boolean ? "b" : v instanceof Integer ? "i" : v instanceof Long ? "l" : v instanceof Float ? "f" : "s");
        x.put("v", v instanceof Float ? (double) (Float) v : v);
        return x;
    }

    static boolean transientKey(String k) {
        return k.startsWith("a:") || k.startsWith("dz:") || k.startsWith("import_") || k.startsWith("forget") || k.startsWith("bk_") || k.startsWith("ab_")
                || k.equals("bg_ts") || k.equals("gif_dir") || k.equals("splitrej") || k.equals("reset_words") || k.equals("clip_clear") || k.equals("mode_t");
    }

    static String[] learnData(Context c, SharedPreferences st) {
        String[] v = LearnStore.read(new File(c.getFilesDir(), LearnStore.FILE));
        if (v == LearnStore.LOCKED) return null;
        if (v != null) return v;
        return new String[]{st.getString("learned", ""), st.getString("pairs", ""), st.getString("user_words", ""), st.getString("own", "")};
    }

    static byte[] build(Context c, SharedPreferences prefs, SharedPreferences st) throws IOException, JSONException {
        JSONObject o = new JSONObject();
        o.put("app", "LightBoard"); o.put("v", 1);
        if (prefs.getBoolean("bk_settings", true)) {
            JSONObject s = new JSONObject();
            for (Map.Entry<String, ?> e : prefs.getAll().entrySet()) {
                if (!transientKey(e.getKey())) s.put(e.getKey(), typed(e.getValue()));
            }
            o.put("settings", s);
        }
        if (prefs.getBoolean("bk_learn", true)) {
            String[] ld = learnData(c, st);
            if (ld == null) throw new IOException(L10n.t("Не удалось прочитать буфер обмена или данные обучения"));
            JSONObject l = new JSONObject();
            l.put("learned", ld[0]); l.put("pairs", ld[1]); l.put("user_words", ld[2]); l.put("own", ld[3]);
            o.put("learn", l);
        }
        if (prefs.getBoolean("bk_clips", true)) {
            ClipStore cs = new ClipStore();
            cs.loadFrom(new File(c.getFilesDir(), "clips.dat"));
            if (cs.locked) throw new IOException(L10n.t("Не удалось прочитать буфер обмена или данные обучения"));
            o.put("clips", cs.save());
        }
        return o.toString().getBytes(StandardCharsets.UTF_8);
    }
}
