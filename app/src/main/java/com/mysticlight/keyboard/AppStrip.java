package com.mysticlight.keyboard;

import java.util.ArrayList;

final class AppStrip {
    private AppStrip() { }

    static ArrayList<String> pinned(String pins) {
        ArrayList<String> out = new ArrayList<>();
        if (pins != null) for (String p : pins.split(";"))
            if (!p.isEmpty() && !out.contains(p) && out.size() < 3) out.add(p);
        return out;
    }

    static ArrayList<String> recent(String recent, String foreground) {
        ArrayList<String> rec = new ArrayList<>();
        if (recent != null) for (String p : recent.split(";"))
            if (!p.isEmpty() && !rec.contains(p) && !p.equals(foreground)) rec.add(p);
        return rec;
    }

    static String[] packages(String pins, String recent, String foreground) {
        ArrayList<String> out = pinned(pins);
        ArrayList<String> rec = recent(recent, foreground);
        if (rec.size() > 2) out.add(rec.get(2));
        if (rec.size() > 1) out.add(rec.get(1));
        if (!rec.isEmpty()) out.add(rec.get(0));
        return out.toArray(new String[0]);
    }

    static float[] fractions(String pins, String recent, String foreground) {
        ArrayList<Float> out = new ArrayList<>();
        int pn = pinned(pins).size();
        for (int i = 0; i < pn; i++) out.add(i / 5f);
        ArrayList<String> rec = recent(recent, foreground);
        if (rec.size() > 2) out.add(0.6f);
        if (rec.size() > 1) out.add(0.8f);
        if (!rec.isEmpty()) out.add(1f);
        float[] r = new float[out.size()];
        for (int i = 0; i < r.length; i++) r[i] = out.get(i);
        return r;
    }
}
