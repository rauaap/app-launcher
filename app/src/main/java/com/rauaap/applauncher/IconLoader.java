package com.rauaap.applauncher;

import android.content.Context;
import android.content.pm.PackageManager;
import android.graphics.drawable.Drawable;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;
import android.widget.ImageView;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Lazy icon loading: an LruCache in front of a small thread pool. */
final class IconLoader {

    private static final int CACHE_ENTRIES = 128;
    private static final int THREADS = 2;
    /** 0 means "the current display density". */
    private static final int DEFAULT_DENSITY = 0;

    private final PackageManager packageManager;
    private final LruCache<String, Drawable> cache = new LruCache<>(CACHE_ENTRIES);
    private final ExecutorService pool = Executors.newFixedThreadPool(THREADS);
    private final Handler main = new Handler(Looper.getMainLooper());

    IconLoader(Context context) {
        this.packageManager = context.getPackageManager();
    }

    void load(AppEntry entry, ImageView view) {
        // Keyed by component *and* profile: work and personal copies of an app
        // share a component but must not share an icon.
        final String key = entry.key();
        // The tag identifies which row this view currently represents, so a
        // recycled view never gets the icon it was asked for two rows ago.
        view.setTag(key);

        Drawable cached = cache.get(key);
        if (cached != null) {
            view.setImageDrawable(cached);
            return;
        }
        view.setImageDrawable(null);

        pool.execute(() -> {
            Drawable icon = null;
            try {
                // Badged, so work apps carry the briefcase the system draws.
                icon = entry.info.getBadgedIcon(DEFAULT_DENSITY);
            } catch (SecurityException e) {
                // Profile went away underneath us.
            }
            if (icon == null) {
                icon = packageManager.getDefaultActivityIcon();
            }
            final Drawable loaded = icon;
            cache.put(key, loaded);
            main.post(() -> {
                if (key.equals(view.getTag())) {
                    view.setImageDrawable(loaded);
                }
            });
        });
    }

    void shutdown() {
        pool.shutdownNow();
    }
}
