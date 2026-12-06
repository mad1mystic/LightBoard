package com.mysticlight.keyboard;

import android.content.SharedPreferences;
import android.os.Bundle;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;

final class PrefsDelta {
    static final Object REMOVE = new Object();

    /** Reserved serialisation keys; preference names never collide with these. */
    private static final String CLEAR = "clear", RM = "rm";

    private boolean clear;
    private final LinkedHashMap<String, Object> ops = new LinkedHashMap<>();

    void put(String key, Object value) { ops.put(key, value == null ? REMOVE : value); }

    void remove(String key) { ops.put(key, REMOVE); }

    void clear() { clear = true; ops.clear(); }

    boolean isEmpty() { return !clear && ops.isEmpty(); }

    void merge(PrefsDelta later) {
        if (later.clear) { clear = true; ops.clear(); }
        ops.putAll(later.ops);
    }

    void applyTo(Map<String, Object> m) {
        if (clear) m.clear();
        for (Map.Entry<String, Object> e : ops.entrySet()) {
            if (e.getValue() == REMOVE) m.remove(e.getKey()); else m.put(e.getKey(), e.getValue());
        }
    }

    void applyTo(SharedPreferences.Editor ed) {
        if (clear) ed.clear();
        for (Map.Entry<String, Object> e : ops.entrySet()) {
            String k = e.getKey();
            Object v = e.getValue();
            if (v == REMOVE) ed.remove(k);
            else if (v instanceof String) ed.putString(k, (String) v);
            else if (v instanceof Boolean) ed.putBoolean(k, (Boolean) v);
            else if (v instanceof Integer) ed.putInt(k, (Integer) v);
            else if (v instanceof Long) ed.putLong(k, (Long) v);
            else if (v instanceof Float) ed.putFloat(k, (Float) v);
        }
    }

    /**
     * Flat, Bundle-compatible form of the delta. Kept separate from {@link #toBundle()}
     * so the serialisation logic can be unit-tested on a plain JVM.
     */
    Map<String, Object> toMap() {
        LinkedHashMap<String, Object> out = new LinkedHashMap<>();
        if (clear) out.put(CLEAR, Boolean.TRUE);
        ArrayList<String> rm = new ArrayList<>();
        for (Map.Entry<String, Object> e : ops.entrySet()) {
            if (e.getValue() == REMOVE) rm.add(e.getKey());
            else out.put(e.getKey(), e.getValue());
        }
        out.put(RM, rm.toArray(new String[0]));
        return out;
    }

    static PrefsDelta fromMap(Map<String, Object> state) {
        PrefsDelta d = new PrefsDelta();
        if (state == null) return d;
        if (Boolean.TRUE.equals(state.get(CLEAR))) d.clear();
        Object rm = state.get(RM);
        if (rm instanceof String[]) for (String k : (String[]) rm) d.remove(k);
        for (Map.Entry<String, Object> e : state.entrySet()) {
            String k = e.getKey();
            if (CLEAR.equals(k) || RM.equals(k)) continue;
            Object v = e.getValue();
            if (v instanceof String || v instanceof Boolean || v instanceof Integer || v instanceof Long || v instanceof Float) d.put(k, v);
        }
        return d;
    }

    Bundle toBundle() {
        Bundle b = new Bundle();
        Map<String, Object> state = toMap();
        if (Boolean.TRUE.equals(state.get(CLEAR))) b.putBoolean(CLEAR, true);
        Bundle put = new Bundle();
        for (Map.Entry<String, Object> e : state.entrySet()) {
            String k = e.getKey();
            Object v = e.getValue();
            if (CLEAR.equals(k) || RM.equals(k)) continue;
            else if (v instanceof String) put.putString(k, (String) v);
            else if (v instanceof Boolean) put.putBoolean(k, (Boolean) v);
            else if (v instanceof Integer) put.putInt(k, (Integer) v);
            else if (v instanceof Long) put.putLong(k, (Long) v);
            else if (v instanceof Float) put.putFloat(k, (Float) v);
        }
        b.putBundle("put", put);
        Object rm = state.get(RM);
        b.putStringArray(RM, rm instanceof String[] ? (String[]) rm : new String[0]);
        return b;
    }

    @SuppressWarnings("deprecation")
    static PrefsDelta fromBundle(Bundle b) {
        if (b == null) return new PrefsDelta();
        LinkedHashMap<String, Object> state = new LinkedHashMap<>();
        if (b.getBoolean(CLEAR)) state.put(CLEAR, Boolean.TRUE);
        String[] rm = b.getStringArray(RM);
        state.put(RM, rm == null ? new String[0] : rm);
        Bundle put = b.getBundle("put");
        if (put != null) for (String k : put.keySet()) {
            Object v = put.get(k);
            if (v != null) state.put(k, v);
        }
        return fromMap(state);
    }
}
