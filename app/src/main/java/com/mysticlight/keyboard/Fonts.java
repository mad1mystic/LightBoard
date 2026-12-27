package com.mysticlight.keyboard;

import java.io.BufferedReader;
import java.io.File;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.io.FileReader;
import java.io.IOException;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class Fonts {
    private Fonts() { }

    private static String[] list;

    private static final String[] DIRS = {"/system/fonts", "/product/fonts", "/system_ext/fonts"};
    private static final String[] BOLD_TOO = {"sans-serif", "sans-serif-condensed", "serif", "monospace", "serif-monospace", "casual", "cursive"};

    static String family(String n) { return n.endsWith(" +i") || n.endsWith(" +b") ? n.substring(0, n.length() - 3) : n; }

    static int style(String n) { return n.endsWith(" +i") ? 2 : n.endsWith(" +b") ? 1 : 0; }

    static String title(String n) {
        String f = family(n);
        if (!f.startsWith("+")) return f;
        int dot = f.lastIndexOf('.');
        String s = f.substring(1, dot > 1 ? dot : f.length());
        return s.endsWith("-Regular") ? s.substring(0, s.length() - 8) : s;
    }

    static File file(String name) {
        for (String d : DIRS) {
            File f = new File(d, name);
            if (f.isFile()) return f;
        }
        return null;
    }

    static boolean candidate(String name) {
        if (!(name.endsWith(".ttf") || name.endsWith(".otf")) || !Ui.fontOk("+" + name + " +i")) return false;
        if (name.contains("Emoji") || name.contains("Symbol")) return false;
        return name.indexOf('-') < 0 || name.contains("-Regular.");
    }

    static boolean covers(File file, int... cps) {
        try (RandomAccessFile r = new RandomAccessFile(file, "r")) {
            int tag = r.readInt();
            if (tag == 0x74746366) {
                r.skipBytes(8);
                r.seek(r.readInt() & 0xffffffffL);
                tag = r.readInt();
            }
            if (tag != 0x00010000 && tag != 0x4F54544F && tag != 0x74727565) return false;
            int tables = Math.min(r.readUnsignedShort(), 256);
            r.skipBytes(6);
            for (int i = 0; i < tables; i++) {
                int name = r.readInt();
                r.skipBytes(4);
                long off = r.readInt() & 0xffffffffL;
                int len = r.readInt();
                if (name != 0x636D6170) continue;
                if (len < 4 || len > 1 << 20) return false;
                byte[] b = new byte[len];
                r.seek(off);
                r.readFully(b);
                return mapped(ByteBuffer.wrap(b), cps);
            }
        } catch (IOException | RuntimeException ignored) { }
        return false;
    }

    private static boolean mapped(ByteBuffer b, int[] cps) {
        int subs = b.getShort(2) & 0xffff;
        for (int i = 0; i < subs; i++) {
            int off = b.getInt(8 + i * 8), format = b.getShort(off) & 0xffff;
            if (format != 4 && format != 12) continue;
            int found = 0;
            for (int cp : cps) {
                if (format == 4) {
                    int x2 = b.getShort(off + 6) & 0xffff;
                    for (int s = 0; s < x2; s += 2)
                        if (cp <= (b.getShort(off + 14 + s) & 0xffff) && cp >= (b.getShort(off + 16 + x2 + s) & 0xffff)) { found++; break; }
                } else {
                    int groups = Math.min(b.getInt(off + 12), b.limit() / 12);
                    for (int g = 0; g < groups; g++)
                        if (cp >= b.getInt(off + 16 + g * 12) && cp <= b.getInt(off + 20 + g * 12)) { found++; break; }
                }
            }
            if (found == cps.length) return true;
        }
        return false;
    }

    static synchronized String[] list() {
        if (list == null) {
            TreeSet<String> s = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
            Pattern p = Pattern.compile("<(?:family|alias)\\b[^>]*?\\bname=\"([^\"]+)\"");
            for (String f : new String[]{"/system/etc/fonts.xml", "/product/etc/fonts_customization.xml", "/system/etc/fonts_customization.xml", "/vendor/etc/fonts_customization.xml"}) {
                try (BufferedReader r = new BufferedReader(new FileReader(f))) {
                    for (String l = r.readLine(); l != null; l = r.readLine()) {
                        Matcher m = p.matcher(l);
                        while (m.find()) if (Ui.fontOk(m.group(1))) s.add(m.group(1));
                    }
                } catch (IOException | RuntimeException ignored) { }
            }
            s.add("sans-serif"); s.add("serif"); s.add("monospace");
            for (String d : DIRS) {
                String[] names = new File(d).list();
                if (names != null) for (String n : names)
                    if (candidate(n) && covers(new File(d, n), 'a', 'z', 0x0416, 0x0436)) s.add("+" + n);
            }
            for (String n : s.toArray(new String[0])) s.add(n + " +i");
            for (String n : BOLD_TOO) if (s.contains(n)) s.add(n + " +b");
            list = s.toArray(new String[0]);
        }
        return list;
    }
}
