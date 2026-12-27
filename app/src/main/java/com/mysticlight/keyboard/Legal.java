package com.mysticlight.keyboard;

import android.content.Context;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;

final class Legal {
    private Legal() { }

    static final int APACHE = 0, LICENSE_EN = 1, NOTICES_EN = 2, PRIVACY_EN = 3;

    static String text(Context c, int res) {
        try (InputStream in = c.getResources().openRawResource(R.raw.legal)) {
            ByteArrayOutputStream o = new ByteArrayOutputStream(1 << 15);
            byte[] b = new byte[4096];
            for (int n; (n = in.read(b)) > 0; ) o.write(b, 0, n);
            return part(o.toString("UTF-8"), res);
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
