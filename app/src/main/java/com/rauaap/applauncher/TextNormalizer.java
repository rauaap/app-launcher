package com.rauaap.applauncher;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Accent stripping, case folding and word splitting. Pure Java — no Android
 * types — so the matching core can be exercised off-device.
 */
final class TextNormalizer {

    private TextNormalizer() {
    }

    /** NFD decompose, drop combining marks, lowercase. {@code Änkkä} -> {@code ankka}. */
    static String normalize(String s) {
        if (s == null || s.isEmpty()) {
            return "";
        }
        String decomposed = Normalizer.normalize(s, Normalizer.Form.NFD);
        StringBuilder out = new StringBuilder(decomposed.length());
        for (int i = 0; i < decomposed.length(); i++) {
            char c = decomposed.charAt(i);
            if (!isCombiningMark(c)) {
                out.append(c);
            }
        }
        return out.toString().toLowerCase(Locale.ROOT);
    }

    private static boolean isCombiningMark(char c) {
        int type = Character.getType(c);
        return type == Character.NON_SPACING_MARK
                || type == Character.COMBINING_SPACING_MARK
                || type == Character.ENCLOSING_MARK;
    }

    /**
     * Splits a label into normalized words on whitespace, punctuation and
     * camelCase boundaries. {@code WhatsApp} -> {@code ["whats", "app"]}.
     * Takes the raw label, not the normalized one, because lowercasing would
     * destroy the case boundaries.
     */
    static String[] words(String label) {
        List<String> words = new ArrayList<>();
        if (label == null) {
            return new String[0];
        }
        StringBuilder current = new StringBuilder();
        for (int i = 0; i < label.length(); i++) {
            char c = label.charAt(i);
            if (!Character.isLetterOrDigit(c)) {
                flush(words, current);
                continue;
            }
            boolean camelBoundary = current.length() > 0
                    && Character.isUpperCase(c)
                    && Character.isLowerCase(label.charAt(i - 1));
            if (camelBoundary) {
                flush(words, current);
            }
            current.append(c);
        }
        flush(words, current);
        return words.toArray(new String[0]);
    }

    /** Splits a package id into normalized words on its dots. */
    static String[] packageWords(String packageName) {
        List<String> words = new ArrayList<>();
        for (String part : packageName.split("\\.")) {
            String normalized = normalize(part);
            if (!normalized.isEmpty()) {
                words.add(normalized);
            }
        }
        return words.toArray(new String[0]);
    }

    /** First character of each word, concatenated. {@code ["whats","app"]} -> {@code wa}. */
    static String initials(String[] words) {
        StringBuilder out = new StringBuilder(words.length);
        for (String word : words) {
            if (!word.isEmpty()) {
                out.append(word.charAt(0));
            }
        }
        return out.toString();
    }

    private static void flush(List<String> words, StringBuilder current) {
        if (current.length() == 0) {
            return;
        }
        String normalized = normalize(current.toString());
        if (!normalized.isEmpty()) {
            words.add(normalized);
        }
        current.setLength(0);
    }
}
