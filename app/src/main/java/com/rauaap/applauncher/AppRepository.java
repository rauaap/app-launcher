package com.rauaap.applauncher;

import android.content.Context;
import android.content.pm.LauncherActivityInfo;
import android.content.pm.LauncherApps;
import android.os.UserHandle;
import android.os.UserManager;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/**
 * Enumerates launchable apps across every profile of this user — personal and
 * work. Rebuilt on every {@link SearchActivity#onCreate}; a package-change
 * receiver would be pointless because the widget process is not necessarily
 * alive to receive one.
 *
 * <p>{@link LauncherApps} rather than {@code PackageManager}: it is the only
 * API that enumerates and launches across profile boundaries.
 */
final class AppRepository {

    private AppRepository() {
    }

    static List<AppEntry> load(Context context) {
        LauncherApps launcherApps = context.getSystemService(LauncherApps.class);
        UserManager userManager = context.getSystemService(UserManager.class);
        String ownPackage = context.getPackageName();

        List<AppEntry> entries = new ArrayList<>();
        for (UserHandle user : userManager.getUserProfiles()) {
            long serial = userManager.getSerialNumberForUser(user);
            List<LauncherActivityInfo> activities;
            try {
                activities = launcherApps.getActivityList(null, user);
            } catch (SecurityException e) {
                // A profile can stop being accessible between being listed and
                // being queried — removed, or quiet mode toggling underneath us.
                continue;
            }
            for (LauncherActivityInfo info : activities) {
                if (ownPackage.equals(info.getComponentName().getPackageName())) {
                    continue;
                }
                entries.add(new AppEntry(info, serial));
            }
        }

        Collections.sort(entries, Comparator
                .comparing((AppEntry e) -> e.normalizedLabel)
                // Work and personal copies share a label; keep their order fixed.
                .thenComparingLong(e -> e.userSerial));
        return entries;
    }
}
