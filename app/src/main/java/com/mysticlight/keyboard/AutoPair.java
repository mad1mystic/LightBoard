package com.mysticlight.keyboard;

/**
 * Pure auto-pair decisions. Kept free of Android APIs so the behaviour can be
 * exercised on a plain JVM.
 */
final class AutoPair {
    private AutoPair() {}

    static boolean opener(char c) { return c == '(' || c == '[' || c == '{' || c == '"'; }

    static boolean closer(char c) { return c == ')' || c == ']' || c == '}' || c == '"'; }

    static char closerFor(char c) { return c == '(' ? ')' : c == '[' ? ']' : c == '{' ? '}' : '"'; }

    static char openerFor(char c) { return c == ')' ? '(' : c == ']' ? '[' : c == '}' ? '{' : '"'; }

    /**
     * Whether pressing {@code c} should insert the opener and its closer with the
     * cursor in between. Quotes are also used as closers, so a quote pressed while
     * an auto-opened quote is still open is committed on its own (the caller first
     * steps over the existing closer when it can see one).
     */
    static boolean shouldPair(char c, boolean insideQuote) {
        if (c == '(' || c == '[' || c == '{') return true;
        if (c == '"') return !insideQuote;
        return false;
    }
}

}