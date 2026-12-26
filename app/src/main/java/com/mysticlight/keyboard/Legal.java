package com.mysticlight.keyboard;

import android.content.Context;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;

final class Legal {
    private Legal() { }

<<<<<<< HEAD:app/src/main/java/com/mysticlight/keyboard/Legal.java
    static String text(Context c, int res) {
        try (InputStream in = c.getResources().openRawResource(res)) {
            ByteArrayOutputStream o = new ByteArrayOutputStream(4096);
=======
    static final int APACHE = 0, LICENSE_EN = 1, NOTICES_EN = 2, PRIVACY_EN = 3, LICENSE_RU = 4, NOTICES_RU = 5, PRIVACY_RU = 6;

    static String text(Context c, int ru, int en, int li) {
        try (InputStream in = c.getResources().openRawResource(R.raw.legal)) {
            ByteArrayOutputStream o = new ByteArrayOutputStream(1 << 15);
>>>>>>> upstream/main:app/src/main/java/com/lightboard/keyboard/Legal.java
            byte[] b = new byte[4096];
            for (int n; (n = in.read(b)) > 0; ) o.write(b, 0, n);
            return part(o.toString("UTF-8"), li == 0 ? ru : en);
        } catch (IOException e) {
            return "";
        }
    }

    static String part(String all, int index) {
        int from = 0;
        for (int i = 0; i < index; i++) from = all.indexOf('\u0001', from) + 1;
        int to = all.indexOf('\u0001', from);
        return all.substring(from, to < 0 ? all.length() : to);
    }
}
