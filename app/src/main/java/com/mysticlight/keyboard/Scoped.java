package com.mysticlight.keyboard;

import android.content.SharedPreferences;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;

final class Scoped implements SharedPreferences {
    private final SharedPreferences b;
    private final String pre;
    private final boolean write;

    Scoped(SharedPreferences b, String pre, boolean write) { this.b = b; this.pre = pre; this.write = write; }

    private String k(String key) { return b.contains(pre + key) ? pre + key : key; }

    @Override public Map<String, ?> getAll() {
        HashMap<String, Object> m = new HashMap<>(b.getAll());
        for (Map.Entry<String, ?> e : b.getAll().entrySet()) if (e.getKey().startsWith(pre)) m.put(e.getKey().substring(pre.length()), e.getValue());
        return m;
    }

    @Override public String getString(String key, String d) { return b.getString(k(key), d); }
    @Override public Set<String> getStringSet(String key, Set<String> d) { return b.getStringSet(k(key), d); }
    @Override public int getInt(String key, int d) { return b.getInt(k(key), d); }
    @Override public long getLong(String key, long d) { return b.getLong(k(key), d); }
    @Override public float getFloat(String key, float d) { return b.getFloat(k(key), d); }
    @Override public boolean getBoolean(String key, boolean d) { return b.getBoolean(k(key), d); }
    @Override public boolean contains(String key) { return b.contains(pre + key) || b.contains(key); }
    @Override public void registerOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener l) { b.registerOnSharedPreferenceChangeListener(l); }
    @Override public void unregisterOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener l) { b.unregisterOnSharedPreferenceChangeListener(l); }

    @Override public Editor edit() {
        final Editor e = b.edit();
        if (!write) return e;
        return new Editor() {
            @Override public Editor putString(String key, String v) { e.putString(pre + key, v); return this; }
            @Override public Editor putStringSet(String key, Set<String> v) { e.putStringSet(pre + key, v); return this; }
            @Override public Editor putInt(String key, int v) { e.putInt(pre + key, v); return this; }
            @Override public Editor putLong(String key, long v) { e.putLong(pre + key, v); return this; }
            @Override public Editor putFloat(String key, float v) { e.putFloat(pre + key, v); return this; }
            @Override public Editor putBoolean(String key, boolean v) { e.putBoolean(pre + key, v); return this; }
            @Override public Editor remove(String key) { e.remove(pre + key); return this; }
            @Override public Editor clear() { return this; }
            @Override public boolean commit() { e.putBoolean(pre + "_", true); return e.commit(); }
            @Override public void apply() { e.putBoolean(pre + "_", true); e.apply(); }
        };
    }
}
