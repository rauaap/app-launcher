package com.rauaap.applauncher;

import android.content.ComponentName;
import android.content.pm.LauncherActivityInfo;
import android.os.UserHandle;

/**
 * One launchable activity in one profile, with everything {@link Matcher}
 * needs precomputed so that matching allocates nothing per keystroke.
 *
 * <p>The same app can appear twice — once personal, once work — so identity is
 * the component <em>and</em> the profile, never the component alone.
 */
final class AppEntry {

    /** Retained for its badged icon; the repository is rebuilt on every open. */
    final LauncherActivityInfo info;
    final ComponentName component;
    final UserHandle user;
    final long userSerial;
    final String label;

    /** Normalized label, spaces intact: {@code Google Maps} -> {@code google maps}. */
    final String normalizedLabel;
    /** Label split on punctuation and camelCase boundaries. */
    final String[] words;
    /** First letter of each of {@link #words}. */
    final String initials;

    final String normalizedPackage;
    final String[] packageWords;
    final String packageInitials;

    AppEntry(LauncherActivityInfo info, long userSerial) {
        this.info = info;
        this.component = info.getComponentName();
        this.user = info.getUser();
        this.userSerial = userSerial;

        CharSequence rawLabel = info.getLabel();
        this.label = rawLabel == null || rawLabel.length() == 0
                ? component.getPackageName()
                : rawLabel.toString();
        this.normalizedLabel = TextNormalizer.normalize(label);
        this.words = TextNormalizer.words(label);
        this.initials = TextNormalizer.initials(words);

        String packageName = component.getPackageName();
        this.normalizedPackage = TextNormalizer.normalize(packageName);
        this.packageWords = TextNormalizer.packageWords(packageName);
        this.packageInitials = TextNormalizer.initials(packageWords);
    }

    /**
     * Stable identity for persistence and caching. The personal profile's
     * serial is 0 and is left off the key, so usage scores written before work
     * profile support still resolve.
     */
    String key() {
        String flat = component.flattenToShortString();
        return userSerial == 0 ? flat : flat + "#" + userSerial;
    }
}
