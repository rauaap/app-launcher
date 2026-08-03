package com.rauaap.applauncher;

import android.content.ComponentName;
import android.content.Context;
import android.content.pm.LauncherActivityInfo;
import android.graphics.drawable.Drawable;
import android.os.UserHandle;

/**
 * One launchable activity in one profile.
 *
 * <p>The same app can appear twice — once personal, once work — so identity is
 * the component <em>and</em> the profile, never the component alone.
 */
final class AppEntry extends Entry {

    /** 0 means "the current display density". */
    private static final int DEFAULT_DENSITY = 0;

    /** Retained for its badged icon; the repository is rebuilt on every open. */
    final LauncherActivityInfo info;
    final ComponentName component;
    final UserHandle user;
    final long userSerial;

    AppEntry(LauncherActivityInfo info, long userSerial) {
        super(labelOf(info),
                TextNormalizer.normalize(info.getComponentName().getPackageName()),
                TextNormalizer.packageWords(info.getComponentName().getPackageName()));
        this.info = info;
        this.component = info.getComponentName();
        this.user = info.getUser();
        this.userSerial = userSerial;
    }

    private static String labelOf(LauncherActivityInfo info) {
        CharSequence raw = info.getLabel();
        return raw == null || raw.length() == 0
                ? info.getComponentName().getPackageName()
                : raw.toString();
    }

    /**
     * The personal profile's serial is 0 and is left off the key, so usage
     * scores written before work profile support still resolve.
     */
    @Override
    String key() {
        String flat = component.flattenToShortString();
        return userSerial == 0 ? flat : flat + "#" + userSerial;
    }

    @Override
    Drawable loadIcon(Context context) {
        try {
            // Badged, so work apps carry the briefcase the system draws.
            return info.getBadgedIcon(DEFAULT_DENSITY);
        } catch (SecurityException e) {
            // Profile went away underneath us.
            return null;
        }
    }
}
