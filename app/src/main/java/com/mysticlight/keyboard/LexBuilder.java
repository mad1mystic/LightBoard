package com.mysticlight.keyboard;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.Locale;

final class LexBuilder {
    private LexBuilder() { }

    static final int MAGIC = 0x4C455835, MAGIC_V4 = 0x4C455834;

    static int sc(char c) {
        if ((c >= 'a' && c <= 'z') || (c >= 0xC0 && c <= 0x24F) || (c >= 0x1E00 && c <= 0x1EFF)) return 1;
        if (c >= 0x400 && c <= 0x52F) return 2;
        if ((c >= 0x370 && c <= 0x3FF) || (c >= 0x1F00 && c <= 0x1FFF)) return 3;
        if (c >= 0x5D0 && c <= 0x5EA) return 4;
        if ((c >= 0x600 && c <= 0x6FF) || (c >= 0x750 && c <= 0x77F)) return 5;
        if (c >= 0x531 && c <= 0x58F) return 6;
        if (c >= 0x10A0 && c <= 0x10FF) return 7;
        if (c >= 0xE01 && c <= 0xE5B) return 8;
        if (c >= 0x900 && c <= 0x97F) return 9;
        if (c >= 0x980 && c <= 0x9FF) return 10;
        if (c >= 0xB80 && c <= 0xBFF) return 11;
        if (c >= 0xC00 && c <= 0xC7F) return 12;
        if (c >= 0xD00 && c <= 0xD7F) return 13;
        if (c >= 0xD80 && c <= 0xDFF) return 14;
        return 0;
    }

    static boolean mark(char c) {
        if (c < 0x900) return false;
        int t = Character.getType(c);
        return t == Character.NON_SPACING_MARK || t == Character.COMBINING_SPACING_MARK;
    }

    static boolean joiner(char c) { return c == '-' || c == '\''; }

    private static boolean ok(String w, int script, int rank) {
        int n = w.length();
        if (n < 1 || n > 24 || (n == 1 && rank > 300)) return false;
        for (int i = 0; i < n; i++) { char c = w.charAt(i); if (joiner(c) && i > 0 && i < n - 1 && !joiner(w.charAt(i - 1))) continue; if (c >= 0x2000 || !(Character.isLetter(c) || (script >= 8 && mark(c))) || sc(c) != script) return false; }
        return true;
    }

    private static final int MAX_LINES = 5_000_000, MAX_LINE = 256;

    static String readLine(BufferedReader br) throws IOException {
        StringBuilder sb = new StringBuilder(32);
        int c;
        boolean any = false;
        while ((c = br.read()) >= 0) {
            any = true;
            if (c == '\n') break;
            if (c == '\r') { br.mark(1); if (br.read() != '\n') br.reset(); break; }
            if (sb.length() < MAX_LINE) sb.append((char) c);
        }
        return any ? sb.toString() : null;
    }

    static int build(String lang, InputStream txt, int top, File out) throws IOException {
        return build(Layouts.script(lang), txt, top, out);
    }

    static int build(final int script, InputStream txt, int top, File out) throws IOException {
        final long[] left = {96L << 20};
        InputStream lim = new java.io.FilterInputStream(txt) {
            @Override public int read() throws IOException { if (--left[0] < 0) throw new IOException("big"); return super.read(); }
            @Override public int read(byte[] b, int o, int l) throws IOException {
                int r = super.read(b, o, l);
                if (r > 0 && (left[0] -= r) < 0) throw new IOException("big");
                return r;
            }
        };
        BufferedReader br = new BufferedReader(new InputStreamReader(lim, "UTF-8"), 1 << 16);
        ArrayList<String> words = new ArrayList<>(top + 1024);
        ArrayList<Long> cn = new ArrayList<>(top + 1024);
        long prevC = Long.MAX_VALUE;
        boolean unsorted = false, allCnt = true;
        int cap = top;
        HashSet<String> seen = new HashSet<>(top * 2);
        String line;
        int rank = 0, lines = 0;
        while (words.size() < cap && lines++ < MAX_LINES && (line = readLine(br)) != null) {
            if (lines == 1 && !line.isEmpty() && line.charAt(0) == '\uFEFF') line = line.substring(1);
            int sp = -1;
            for (int q = 0; q < line.length() && sp < 0; q++) { char ch = line.charAt(q); if (ch == ' ' || ch == '\t' || ch == ',' || ch == ';' || ch == '/') sp = q; }
            String w = (sp < 0 ? line : line.substring(0, sp)).replace("\"", "").trim().toLowerCase(Locale.ROOT).replace('\u2019', '\'').replace('\u02BC', '\'');
            long cv = -1L;
            if (sp > 0) { try { cv = Long.parseLong(line.substring(sp + 1).replace("\"", "").trim()); } catch (NumberFormatException e) { cv = -1L; } }
            rank++;
            if (ok(w, script, rank) && seen.add(w)) {
                words.add(w); cn.add(cv);
                if (cv < 0L) allCnt = false;
                else { if (cv > prevC) { unsorted = true; cap = 500_000; } prevC = cv; }
            }
        }
        if (allCnt && unsorted) {
            final ArrayList<Long> cc = cn;
            Integer[] ord = new Integer[words.size()];
            for (int i = 0; i < ord.length; i++) ord[i] = i;
            Arrays.sort(ord, new Comparator<Integer>() { @Override public int compare(Integer a, Integer b) { return cc.get(b).compareTo(cc.get(a)); } });
            ArrayList<String> sorted = new ArrayList<>(Math.min(top, ord.length));
            for (int i = 0; i < ord.length && i < top; i++) sorted.add(words.get(ord[i]));
            words = sorted;
        }
        int[] cnt = new int[0x2000];
        for (String w : words) for (int i = 0; i < w.length(); i++) cnt[w.charAt(i)]++;
        ArrayList<Integer> letters = new ArrayList<>();
        for (int c = 0; c < cnt.length; c++) if (cnt[c] > 0) letters.add(c);
        if (letters.size() > 254) {
            final int[] cc = cnt;
            java.util.Collections.sort(letters, new Comparator<Integer>() { @Override public int compare(Integer a, Integer b) { return cc[b] - cc[a]; } });
            boolean[] drop = new boolean[cnt.length];
            for (int i = 254; i < letters.size(); i++) drop[letters.get(i)] = true;
            ArrayList<String> keep = new ArrayList<>(words.size());
            outer:
            for (String w : words) { for (int i = 0; i < w.length(); i++) if (drop[w.charAt(i)]) continue outer; keep.add(w); }
            words = keep;
            letters = new ArrayList<>(letters.subList(0, 254));
            java.util.Collections.sort(letters);
        }
        final int n = words.size();
        if (n < 1000) throw new IOException("few " + n);
        final int m = letters.size();
        int[] idx = new int[cnt.length];
        char[] alpha = new char[m];
        for (int i = 0; i < m; i++) { alpha[i] = (char) (int) letters.get(i); idx[alpha[i]] = i + 1; }
        final String[] arr = words.toArray(new String[0]);
        Integer[] order = new Integer[n];
        for (int i = 0; i < n; i++) order[i] = i;
        Arrays.sort(order, new Comparator<Integer>() { @Override public int compare(Integer a, Integer b) { return arr[a].compareTo(arr[b]); } });
        ByteArrayOutputStream pl = new ByteArrayOutputStream(n * 4);
        byte[] fr = new byte[n];
        int total = 0;
        String prev = "";
        for (int k = 0; k < n; k++) {
            int i = order[k];
            String w = arr[i];
            fr[k] = (byte) Math.max(1, 255 - (int) Math.round(14 * Math.log(i + 1) / Math.log(2)));
            int p = 0, mm = Math.min(w.length(), prev.length());
            while (p < mm && w.charAt(p) == prev.charAt(p)) p++;
            int tail = w.length() - p;
            pl.write((Math.min(p, 15) << 4) | (tail < 16 ? tail : 0));
            if (p >= 15) pl.write(p - 15);
            if (tail >= 16) pl.write(tail);
            for (int j = p; j < w.length(); j++) pl.write(idx[w.charAt(j)]);
            total += w.length();
            prev = w;
        }
        File tmp = new File(out.getPath() + ".tmp");
        boolean done = false;
        try {
            try (DataOutputStream o = new DataOutputStream(new java.io.BufferedOutputStream(new java.util.zip.GZIPOutputStream(new FileOutputStream(tmp), 1 << 14), 1 << 15))) {
                o.writeInt(MAGIC); o.writeInt(n); o.writeInt(total); o.writeInt(pl.size());
                o.writeByte(m);
                for (char c : alpha) o.writeChar(c);
                o.write(fr);
                pl.writeTo(o);
            }
            done = true;
        } finally { if (!done) tmp.delete(); }
        if (!tmp.renameTo(out)) { tmp.delete(); throw new IOException("cannot rename"); }
        return n;
    }
}
