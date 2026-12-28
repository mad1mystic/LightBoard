package com.mysticlight.keyboard;

final class AutoPair {
    private AutoPair() { }

    static boolean opener(char c) { return c == '(' || c == '[' || c == '{' || c == '"'; }

    static boolean closer(char c) { return c == ')' || c == ']' || c == '}' || c == '"'; }

    static char closerFor(char c) { return c == '(' ? ')' : c == '[' ? ']' : c == '{' ? '}' : '"'; }

    static char openerFor(char c) { return c == ')' ? '(' : c == ']' ? '[' : c == '}' ? '{' : '"'; }

    static boolean shouldPair(char c, boolean insideQuote) {
        if (c == '(' || c == '[' || c == '{') return true;
        if (c == '"') return !insideQuote;
        return false;
    }
}
