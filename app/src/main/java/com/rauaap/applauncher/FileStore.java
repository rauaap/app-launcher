package com.rauaap.applauncher;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.text.TextUtils;

import java.io.File;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * The pinned files, in {@code SharedPreferences}: per file a content URI, the
 * name it is searched by, its MIME type, and the app chosen to open it.
 *
 * <p>Ids are this app's own counter rather than the appWidgetIds File Launcher
 * keys on, because a file here is a search result, not a home screen widget —
 * nothing external hands us an identifier.
 */
final class FileStore {

    private static final String PREFS = "files";

    private static final String KEY_IDS = "ids";
    private static final String KEY_NEXT_ID = "next_id";
    private static final String KEY_URI = "uri_";
    private static final String KEY_LABEL = "label_";
    private static final String KEY_MIME = "mime_";
    private static final String KEY_COMPONENT = "component_";
    private static final String KEY_CUSTOM_ICON = "custom_icon_";

    private final Context context;
    private final SharedPreferences prefs;

    FileStore(Context context) {
        // The application context: a FileStore outlives the activity that made
        // it only through the icon files it points at, but holding an activity
        // for that is needless.
        this.context = context.getApplicationContext();
        this.prefs = this.context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    /** Every pinned file, in insertion order. */
    List<FileEntry> load() {
        List<FileEntry> entries = new ArrayList<>();
        for (int id : ids()) {
            FileEntry entry = get(id);
            if (entry != null) {
                entries.add(entry);
            }
        }
        return entries;
    }

    FileEntry get(int id) {
        String uri = prefs.getString(KEY_URI + id, null);
        String label = prefs.getString(KEY_LABEL + id, null);
        if (TextUtils.isEmpty(uri) || TextUtils.isEmpty(label)) {
            return null;
        }
        String flat = prefs.getString(KEY_COMPONENT + id, null);
        return new FileEntry(
                id,
                label,
                Uri.parse(uri),
                prefs.getString(KEY_MIME + id, null),
                flat == null ? null : ComponentName.unflattenFromString(flat),
                prefs.getBoolean(KEY_CUSTOM_ICON + id, false));
    }

    /** @return the id of the new entry */
    int add(Uri uri, String label, String mime, ComponentName component) {
        int id = prefs.getInt(KEY_NEXT_ID, 1);
        Set<String> ids = new HashSet<>(rawIds());
        ids.add(String.valueOf(id));

        SharedPreferences.Editor editor = prefs.edit()
                .putInt(KEY_NEXT_ID, id + 1)
                .putStringSet(KEY_IDS, ids)
                .putString(KEY_URI + id, uri.toString())
                .putString(KEY_LABEL + id, label)
                .putString(KEY_MIME + id, mime);
        if (component != null) {
            editor.putString(KEY_COMPONENT + id, component.flattenToString());
        }
        editor.apply();
        return id;
    }

    /** Empty names are rejected: a result you cannot type is a result you cannot reach. */
    void setLabel(int id, String label) {
        if (label == null || label.trim().isEmpty()) {
            return;
        }
        prefs.edit().putString(KEY_LABEL + id, label.trim()).apply();
    }

    /** Pass null to forget the choice, so the next launch asks again. */
    void setComponent(int id, ComponentName component) {
        SharedPreferences.Editor editor = prefs.edit();
        if (component == null) {
            editor.remove(KEY_COMPONENT + id);
        } else {
            editor.putString(KEY_COMPONENT + id, component.flattenToString());
        }
        editor.apply();
    }

    void setCustomIcon(int id, boolean custom) {
        if (custom) {
            prefs.edit().putBoolean(KEY_CUSTOM_ICON + id, true).apply();
        } else {
            prefs.edit().remove(KEY_CUSTOM_ICON + id).apply();
            iconFile(context, id).delete();
        }
    }

    void remove(int id) {
        FileEntry entry = get(id);

        Set<String> ids = new HashSet<>(rawIds());
        ids.remove(String.valueOf(id));
        prefs.edit()
                .putStringSet(KEY_IDS, ids)
                .remove(KEY_URI + id)
                .remove(KEY_LABEL + id)
                .remove(KEY_MIME + id)
                .remove(KEY_COMPONENT + id)
                .remove(KEY_CUSTOM_ICON + id)
                .apply();
        iconFile(context, id).delete();

        if (entry != null) {
            releaseUri(entry.uri);
        }
    }

    /**
     * Hands back the persisted read grant, unless the same file is still pinned
     * under another id — the system keeps a limited number of these per app, so
     * they are worth returning rather than hoarding.
     */
    private void releaseUri(Uri uri) {
        for (FileEntry remaining : load()) {
            if (remaining.uri.equals(uri)) {
                return;
            }
        }
        try {
            context.getContentResolver().releasePersistableUriPermission(
                    uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
        } catch (SecurityException e) {
            // Never held one (the provider didn't support it); nothing to undo.
        }
    }

    /** Where a file's custom icon lives; may not exist. */
    static File iconFile(Context context, int id) {
        return new File(context.getFilesDir(), "file_icon_" + id + ".png");
    }

    private Set<String> rawIds() {
        Set<String> stored = prefs.getStringSet(KEY_IDS, null);
        // getStringSet's result must not be mutated, and may be null.
        return stored == null ? new HashSet<>() : stored;
    }

    private List<Integer> ids() {
        List<Integer> ids = new ArrayList<>();
        for (String raw : rawIds()) {
            try {
                ids.add(Integer.parseInt(raw));
            } catch (NumberFormatException e) {
                // Not one of ours; skip it.
            }
        }
        ids.sort(Integer::compareTo);
        return ids;
    }
}
