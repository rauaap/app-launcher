package com.rauaap.applauncher;

import android.content.ComponentName;
import android.content.Context;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.net.Uri;

import java.io.File;

/**
 * A file the user pinned: it is searched by its name and opened, on Enter, in
 * the app chosen for it.
 *
 * <p>Read access to {@link #uri} is a persisted grant taken when the file was
 * picked ({@link FileSetupActivity}). That grant belongs to this app alone,
 * which is why a file has to be pinned from inside the launcher rather than
 * adopted from somewhere else.
 */
final class FileEntry extends Entry {

    final int id;
    final Uri uri;
    /** May be null: some providers don't report one, and it is re-read at launch. */
    final String mime;
    /** The app that opens this file, or null to ask on the next launch. */
    final ComponentName component;
    /** Whether a user-chosen icon was saved for this file. */
    final boolean customIcon;

    FileEntry(int id, String label, Uri uri, String mime,
              ComponentName component, boolean customIcon) {
        super(label);
        this.id = id;
        this.uri = uri;
        this.mime = mime;
        this.component = component;
        this.customIcon = customIcon;
    }

    @Override
    String key() {
        // Distinct from AppEntry's flattened components, which always contain a
        // slash, so app and file scores can share one preferences file.
        return "file:" + id;
    }

    /**
     * The user's own icon if there is one, otherwise the icon of the app that
     * opens the file — which is enough to tell a PDF from a spreadsheet at a
     * glance — falling back to a generic document when no app is chosen yet.
     */
    @Override
    Drawable loadIcon(Context context) {
        if (customIcon) {
            File saved = FileStore.iconFile(context, id);
            if (saved.exists()) {
                Bitmap bitmap = BitmapFactory.decodeFile(saved.getPath());
                if (bitmap != null) {
                    return new BitmapDrawable(context.getResources(), bitmap);
                }
            }
        }
        if (component != null) {
            try {
                return context.getPackageManager().getActivityIcon(component);
            } catch (PackageManager.NameNotFoundException e) {
                // Uninstalled since it was chosen; fall through to the document.
            }
        }
        return context.getDrawable(R.drawable.ic_file);
    }
}
