package com.rauaap.applauncher;

import android.content.Context;
import android.graphics.drawable.Drawable;

/**
 * One searchable, launchable thing: an installed app ({@link AppEntry}) or a
 * file the user pinned ({@link FileEntry}). Everything {@link Matcher} needs is
 * precomputed here, so that matching allocates nothing per keystroke.
 */
abstract class Entry {

    private static final String[] NO_WORDS = new String[0];

    final String label;

    /** Normalized label, spaces intact: {@code Google Maps} -> {@code google maps}. */
    final String normalizedLabel;
    /** Label split on punctuation and camelCase boundaries. */
    final String[] words;
    /** First letter of each of {@link #words}. */
    final String initials;

    /**
     * Secondary text, matched only at {@link Matcher#PACKAGE} — the package id
     * for an app; null for a file, which has nothing behind its name to match
     * on.
     */
    final String aliasText;
    final String[] aliasWords;
    final String aliasInitials;

    Entry(String label) {
        this(label, null, null);
    }

    Entry(String label, String aliasText, String[] aliasWords) {
        this.label = label;
        this.normalizedLabel = TextNormalizer.normalize(label);
        this.words = TextNormalizer.words(label);
        this.initials = TextNormalizer.initials(words);

        this.aliasText = aliasText;
        this.aliasWords = aliasWords == null ? NO_WORDS : aliasWords;
        this.aliasInitials = aliasWords == null ? "" : TextNormalizer.initials(aliasWords);
    }

    /** Stable identity for {@link UsageStore} and the icon cache. */
    abstract String key();

    /**
     * The icon for this entry's row, or null to fall back to the system's
     * default. Called on {@link IconLoader}'s background pool, never on the UI
     * thread: an app's badged icon and a package lookup both go over Binder,
     * and a custom file icon has to be read off disk.
     */
    abstract Drawable loadIcon(Context context);
}
