package com.mysticlight.keyboard;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Map;

final class Learner {
    private static final int WORDS_MAX = 1500, WORDS_KEEP = 1200, PAIRS_MAX = 3000, PAIRS_KEEP = 2400, USER_MAX = 800, COUNT_MAX = 60;
    static final int OWN_AT = 3, OWN_AT_TYPO = 6;
    static final String END = ".!?";

    private final HashMap<String, Integer> words = new HashMap<>();
    private final HashMap<String, Integer> pairs = new HashMap<>();
    private final HashSet<String> user = new HashSet<>();
    private final HashSet<String> own = new HashSet<>();
    private boolean wordsDirty, pairsDirty, userDirty, ownDirty;

    interface Has { boolean has(String w); }

    private static final String VOWELS = "aeiouyаеёиоуыэюя";
    private static final String[] ROWS = {"йцукенгшщзхъ", "фывапролджэ", "ячсмитьбю", "qwertyuiop", "asdfghjkl", "zxcvbnm"};
    private static final String[] ROWS_REV = new String[ROWS.length];
    static { for (int i = 0; i < ROWS.length; i++) ROWS_REV[i] = new StringBuilder(ROWS[i]).reverse().toString(); }

    static boolean wordChar(char c) {
        if ((c >= 0x2E80 && c <= 0x9FFF) || (c >= 0xAC00 && c <= 0xD7AF) || (c >= 0xF900 && c <= 0xFAFF) || (c >= 0xFF00 && c <= 0xFFEF)) return false;
        return Character.isLetter(c) || LexBuilder.mark(c);
    }

    static boolean closer(char c, CharSequence head) {
        if (")]}\u00bb\u2026\u201d".indexOf(c) >= 0) return true;
        if (c != '"' && c != '\'' && c != '\u201c') return false;
        int open = 0, n = head.length();
        for (int i = 0; i < n; i++) {
            char x = head.charAt(i);
            if (c == '\u201c') { if (x == '\u201e') open++; else if (x == c) open--; }
            else if (x == c && !(i > 0 && i < n - 1 && Character.isLetter(head.charAt(i - 1)) && Character.isLetter(head.charAt(i + 1)))) open ^= 1;
        }
        return open > 0;
    }

    static int lastGlyph(CharSequence b) {
        int n = b.length();
        if (n == 0) return 1;
        int cp = Character.codePointBefore(b, n), i = n - Character.charCount(cp);
        if (regional(cp)) {
            int run = 1;
            for (int j = i; j >= 2 && regional(Character.codePointBefore(b, j)); j -= 2) run++;
            return run % 2 == 0 ? n - i + 2 : n - i;
        }
        while (i > 0) {
            int p = Character.codePointBefore(b, i);
            boolean tone = cp >= 0x1F3FB && cp <= 0x1F3FF;
            boolean mod = (cp >= 0xFE00 && cp <= 0xFE0F) || cp == 0x20E3 || (cp >= 0xE0020 && cp <= 0xE007F) || (tone && p >= 0x261D);
            if (mod) { cp = p; i -= Character.charCount(p); }
            else if (p == 0x200D && cp >= 0x2600 && i > 1) {
                cp = Character.codePointBefore(b, i - 1);
                i -= 1 + Character.charCount(cp);
            } else break;
        }
        return n - i;
    }

    private static boolean regional(int cp) { return cp >= 0x1F1E6 && cp <= 0x1F1FF; }

    static boolean wordOk(String w) {
        int n = w.length();
        if (n < 1 || n > 24) return false;
        for (int i = 0; i < n; i++) { char c = w.charAt(i); if (!wordChar(c) && c != '\'' && c != '-') return false; }
        return true;
    }

    private static boolean rowRun(String w) {
        for (int i = 0; i + 5 <= w.length(); i++) {
            String s = w.substring(i, i + 5);
            for (int k = 0; k < ROWS.length; k++) if (ROWS[k].contains(s) || ROWS_REV[k].contains(s)) return true;
        }
        return false;
    }

    static boolean plausible(String w) {
        int n = w.length(), run = 1, cons = 0;
        boolean vowel = false, lat = false, cyr = false;
        for (int i = 0; i < n; i++) {
            char c = w.charAt(i);
            if (!wordChar(c) && c != '\'' && c != '-') return false;
            if (i > 0 && c == w.charAt(i - 1)) { if (++run >= 3) return false; } else run = 1;
            if (c >= 'a' && c <= 'z') lat = true; else if (c >= 0x400 && c <= 0x4FF) cyr = true;
            if (VOWELS.indexOf(c) >= 0) { vowel = true; cons = 0; } else if (((c >= 'a' && c <= 'z') || (c >= 0xC0 && c <= 0x24F) || (c >= 0x400 && c <= 0x4FF)) && ++cons > 5) return false;
        }
        return !(lat && cyr) && (n < 3 || vowel || !(lat || cyr)) && !rowRun(w);
    }

    synchronized void bump(String low, int kind) {
        if (kind == 5 || low.length() < 2 || !wordOk(low)) return;
        if ((kind == 1 || kind == 2) && !plausible(low)) return;
        Integer c = words.get(low);
        int n = c == null ? 1 : Math.min(c + 1, COUNT_MAX);
        words.put(low, n);
        wordsDirty = true;
        if ((kind == 1 || (kind == 2 && n >= OWN_AT_TYPO)) && own.add(low)) ownDirty = true;
        trim(words, WORDS_MAX, WORDS_KEEP);
    }

    synchronized boolean known(String low) {
        if (user.contains(low)) return true;
        Integer c = words.get(low);
        return c != null && c >= OWN_AT && own.contains(low);
    }

    synchronized int pairCount(String prev, String next) {
        if (prev == null) return 0;
        Integer c = pairs.get(prev + '>' + next);
        return c == null ? 0 : c;
    }

    synchronized int count(String low) { Integer c = words.get(low); return c == null ? 0 : c; }

    synchronized int own(String[] w, int[] cnt) { return pick(w, cnt, own, false); }

    synchronized int swipeOwn(String[] w, int[] cnt) {
        java.util.ArrayList<String> all = new java.util.ArrayList<>(own);
        for (String s : user) if (!own.contains(s)) all.add(s);
        return pick(w, cnt, all, true);
    }

    private int count(String s, boolean all) {
        Integer c = words.get(s);
        return c != null ? c : all && !own.contains(s) ? 1 : 0;
    }

    private int pick(String[] w, int[] cnt, java.util.Collection<String> src, boolean all) {
        final int cap = w.length;
        int total = 0;
        int[] hist = new int[COUNT_MAX + 1];
        for (String s : src) {
            int v = count(s, all);
            if (v < 1) continue;
            hist[Math.min(v, COUNT_MAX)]++;
            total++;
        }
        int min = 1;
        if (total > cap) {
            int acc = 0;
            min = COUNT_MAX + 1;
            for (int t = COUNT_MAX; t >= 1 && acc + hist[t] <= cap; t--) { acc += hist[t]; min = t; }
        }
        int n = 0;
        for (String s : src) {
            if (n == cap) break;
            int v = count(s, all);
            if (v < min || v < 1) continue;
            w[n] = s; cnt[n] = v; n++;
        }
        if (min > 1) {
            for (String s : src) {
                if (n == cap) break;
                int v = count(s, all);
                if (v != min - 1) continue;
                w[n] = s; cnt[n] = v; n++;
            }
        }
        return n;
    }

    synchronized void pruneOwn(Has dict) {
        java.util.Iterator<String> it = own.iterator();
        while (it.hasNext()) if (dict.has(it.next())) { it.remove(); ownDirty = true; }
    }

    synchronized boolean isUser(String low) { return user.contains(low); }

    synchronized void demote(String low) {
        Integer c = words.get(low);
        if (c == null) return;
        wordsDirty = true;
        if (c <= 2) { words.remove(low); if (own.remove(low)) ownDirty = true; }
        else words.put(low, c - 2);
    }

    synchronized boolean learnUser(String low) {
        if (low.length() < 2 || !wordOk(low) || rowRun(low) || user.size() >= USER_MAX || !user.add(low)) return false;
        userDirty = true;
        return true;
    }

    synchronized boolean learnUserForce(String low) {
        if (low.length() < 2 || !wordOk(low) || user.size() >= USER_MAX || !user.add(low)) return false;
        userDirty = true;
        return true;
    }

    synchronized String best(String prefixLow) {
        String best = null;
        int bc = OWN_AT - 1;
        for (Map.Entry<String, Integer> e : words.entrySet()) {
            String k = e.getKey();
            if (e.getValue() > bc && k.length() > prefixLow.length() && k.startsWith(prefixLow)) { best = k; bc = e.getValue(); }
        }
        return best;
    }

    private static boolean contextOk(String c) {
        int p = c.indexOf('+');
        if (p < 0) return c.isEmpty() || wordOk(c);
        return (p == 0 || wordOk(c.substring(0, p))) && wordOk(c.substring(p + 1));
    }

    static String twoBack(CharSequence b, int s, int window) {
        String near = prevWord(b, s, window);
        if (near == null || near.isEmpty()) return null;
        int k = s - 1;
        while (k >= 0 && b.charAt(k) == ' ') k--;
        while (k >= 0 && wordChar(b.charAt(k))) k--;
        String far = prevWord(b, k + 1, window);
        if (far == null) return null;
        if (!far.isEmpty() && b.length() >= window) {
            int i = k;
            while (i >= 0 && b.charAt(i) == ' ') i--;
            while (i >= 0 && wordChar(b.charAt(i))) i--;
            if (i < 0) return null;
        }
        return far + '+' + near;
    }

    synchronized void pair(String prev, String next) {
        if (prev == null || !wordOk(next) || !contextOk(prev)) return;
        String k = prev + '>' + next;
        Integer c = pairs.get(k);
        pairs.put(k, c == null ? 1 : Math.min(c + 1, COUNT_MAX));
        pairsDirty = true;
        trim(pairs, PAIRS_MAX, PAIRS_KEEP);
    }

    synchronized int next(String prev, String[] out, int from) {
        int n = from;
        int[] cnt = new int[out.length];
        String pre = prev + '>';
        for (Map.Entry<String, Integer> e : pairs.entrySet()) {
            String k = e.getKey();
            if (e.getValue() < 2 || !k.startsWith(pre)) continue;
            String nw = k.substring(pre.length());
            Integer wc = words.get(nw);
            if (!user.contains(nw) && (wc == null || wc < 2)) continue;
            n = insert(out, cnt, n, from, nw, e.getValue());
        }
        return n;
    }

    synchronized int frequent(String[] out, int from, int minCount) {
        int n = from;
        if (n >= out.length) return n;
        int[] cnt = new int[out.length];
        for (int i = 0; i < from; i++) cnt[i] = Integer.MAX_VALUE;
        for (Map.Entry<String, Integer> e : words.entrySet()) {
            if (e.getValue() < minCount) continue;
            n = insert(out, cnt, n, from, e.getKey(), e.getValue());
        }
        return n;
    }

    private static int insert(String[] out, int[] cnt, int n, int from, String w, int c) {
        for (int i = 0; i < n; i++) if (out[i].equals(w)) return n;
        int pos = n < out.length ? n : out.length;
        while (pos > from && cnt[pos - 1] < c) pos--;
        if (pos >= out.length) return n;
        int last = n < out.length ? n : out.length - 1;
        for (int i = last; i > pos; i--) { out[i] = out[i - 1]; cnt[i] = cnt[i - 1]; }
        out[pos] = w; cnt[pos] = c;
        return n < out.length ? n + 1 : n;
    }

    static String prevWord(CharSequence b, int s, int window) {
        int k = s - 1;
        while (k >= 0 && b.charAt(k) == ' ') k--;
        if (k < 0) return b.length() < window ? "" : null;
        char c = b.charAt(k);
        if (END.indexOf(c) >= 0 || c == '\n') return "";
        int e = k + 1, st = e;
        while (st > 0 && Learner.wordChar(b.charAt(st - 1))) st--;
        if (st == e) return null;
        if (st > 0) { char pc = b.charAt(st - 1); if (pc == '\'' || pc == '@' || pc == '-' || pc == '_' || pc == '/' || pc == '.' || pc == '#' || Character.isDigit(pc)) return null; }
        return b.subSequence(st, e).toString().toLowerCase(java.util.Locale.ROOT);
    }

    private static void trim(HashMap<String, Integer> m, int max, int keep) {
        if (m.size() <= max) return;
        for (int lim = 1; lim <= 3 && m.size() > keep; lim++) {
            Iterator<Map.Entry<String, Integer>> it = m.entrySet().iterator();
            while (it.hasNext() && m.size() > keep) if (it.next().getValue() <= lim) it.remove();
        }
        Iterator<Map.Entry<String, Integer>> it = m.entrySet().iterator();
        while (it.hasNext() && m.size() > keep) { it.next(); it.remove(); }
    }

    synchronized void loadWords(String t) { load(words, t, WORDS_MAX, false); }
    synchronized void loadPairs(String t) { load(pairs, t, PAIRS_MAX, true); }

    synchronized void loadOwn(String t) {
        if (t == null) { for (java.util.Map.Entry<String, Integer> e : words.entrySet()) if (e.getValue() >= 2 && plausible(e.getKey())) own.add(e.getKey()); ownDirty = true; return; }
        if (!t.isEmpty()) for (String w : t.split(" ")) if (wordOk(w) && own.size() < WORDS_MAX) own.add(w);
    }

    synchronized String saveOwn() {
        if (!ownDirty) return null;
        ownDirty = false;
        StringBuilder sb = new StringBuilder();
        for (String w : own) if (words.containsKey(w)) sb.append(w).append(' ');
        return sb.toString().trim();
    }

    synchronized void loadUser(String t) { if (!t.isEmpty()) for (String w : t.split(" ")) if (wordOk(w) && user.size() < USER_MAX) user.add(w); }

    private static void load(HashMap<String, Integer> m, String t, int max, boolean pair) {
        if (t.isEmpty()) return;
        for (String e : t.split(" ")) {
            if (m.size() >= max) break;
            int i = e.lastIndexOf(':');
            if (i < 1 || i > 74) continue;
            String key = e.substring(0, i);
            if (pair) { int gt = key.indexOf('>'); if (gt < 0 || !wordOk(key.substring(gt + 1)) || !contextOk(key.substring(0, gt))) continue; }
            else if (!wordOk(key)) continue;
            try { m.put(key, Math.max(1, Math.min(COUNT_MAX, Integer.parseInt(e.substring(i + 1))))); } catch (NumberFormatException ignored) { }
        }
    }

    private static String dump(HashMap<String, Integer> m) {
        StringBuilder sb = new StringBuilder(m.size() * 12);
        for (Map.Entry<String, Integer> e : m.entrySet()) sb.append(e.getKey()).append(':').append(e.getValue()).append(' ');
        return sb.toString().trim();
    }

    synchronized String saveWords() { if (!wordsDirty) return null; wordsDirty = false; return dump(words); }
    synchronized String savePairs() { if (!pairsDirty) return null; pairsDirty = false; return dump(pairs); }
    synchronized String saveUser() {
        if (!userDirty) return null;
        userDirty = false;
        StringBuilder sb = new StringBuilder();
        for (String w : user) sb.append(w).append(' ');
        return sb.toString().trim();
    }

    synchronized void forget(String low) {
        if (words.remove(low) != null) wordsDirty = true;
        if (own.remove(low)) ownDirty = true;
        if (user.remove(low)) userDirty = true;
        Iterator<String> it = pairs.keySet().iterator();
        while (it.hasNext()) {
            String k = it.next();
            int i = k.indexOf('>');
            if (i < 0) continue;
            int p = k.indexOf('+');
            boolean left = p >= 0 && p < i ? k.substring(0, p).equals(low) || k.substring(p + 1, i).equals(low) : k.substring(0, i).equals(low);
            if (left || k.substring(i + 1).equals(low)) { it.remove(); pairsDirty = true; }
        }
    }

    synchronized void markAllDirty() { wordsDirty = pairsDirty = userDirty = ownDirty = true; }

    synchronized boolean isDirty() { return wordsDirty || pairsDirty || userDirty || ownDirty; }

    synchronized String[] snapshot() {
        markAllDirty();
        String[] r = {saveWords(), savePairs(), saveUser(), saveOwn()};
        for (int i = 0; i < r.length; i++) if (r[i] == null) r[i] = "";
        return r;
    }

    synchronized void clear() { words.clear(); pairs.clear(); user.clear(); own.clear(); wordsDirty = pairsDirty = userDirty = ownDirty = false; }
}
