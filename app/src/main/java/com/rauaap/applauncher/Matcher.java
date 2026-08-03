package com.rauaap.applauncher;

/**
 * Match quality as strict tiers — lower is better. Frecency never crosses a
 * tier boundary, so the same keystrokes always produce the same top result.
 */
final class Matcher {

    static final int EXACT = 1;
    static final int PREFIX = 2;
    static final int WORD_PREFIX = 3;
    static final int INITIALS = 4;
    static final int SUBSTRING = 5;
    static final int SUBSEQUENCE = 6;
    /** Matched on the entry's alias text — an app's package id. */
    static final int PACKAGE = 7;
    static final int NO_MATCH = Integer.MAX_VALUE;

    /** Subsequence matching on one or two characters matches nearly everything. */
    private static final int MIN_SUBSTRING_QUERY = 2;
    private static final int MIN_SUBSEQUENCE_QUERY = 3;

    private Matcher() {
    }

    /**
     * @param query already normalized via {@link TextNormalizer#normalize} and non-empty
     * @return the best tier this entry matches at, or {@link #NO_MATCH}
     */
    static int tier(Entry entry, String query) {
        int tier = tierOf(entry.normalizedLabel, entry.words, entry.initials, query);
        if (tier != NO_MATCH) {
            return tier;
        }
        if (entry.aliasText == null) {
            return NO_MATCH;
        }
        boolean aliasMatch = tierOf(entry.aliasText, entry.aliasWords,
                entry.aliasInitials, query) != NO_MATCH;
        return aliasMatch ? PACKAGE : NO_MATCH;
    }

    private static int tierOf(String text, String[] words, String initials, String query) {
        if (text.equals(query)) {
            return EXACT;
        }
        if (text.startsWith(query)) {
            return PREFIX;
        }
        for (String word : words) {
            if (word.startsWith(query)) {
                return WORD_PREFIX;
            }
        }
        if (initials.startsWith(query)) {
            return INITIALS;
        }
        if (query.length() >= MIN_SUBSTRING_QUERY && text.contains(query)) {
            return SUBSTRING;
        }
        if (query.length() >= MIN_SUBSEQUENCE_QUERY && isSubsequence(text, query)) {
            return SUBSEQUENCE;
        }
        return NO_MATCH;
    }

    /** True if every character of {@code query} appears in {@code text}, in order. */
    private static boolean isSubsequence(String text, String query) {
        int q = 0;
        for (int i = 0; i < text.length() && q < query.length(); i++) {
            if (text.charAt(i) == query.charAt(q)) {
                q++;
            }
        }
        return q == query.length();
    }
}
