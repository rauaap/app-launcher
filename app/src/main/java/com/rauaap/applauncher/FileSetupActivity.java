package com.rauaap.applauncher;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ResolveInfo;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.provider.OpenableColumns;
import android.widget.Toast;

import java.util.List;

/**
 * Everything that needs the system file picker: pinning a new file, and
 * choosing a picture for one already pinned.
 *
 * <p>Deliberately opaque. It returns from a fullscreen picker, and a translucent
 * activity in that position makes the system wait — visibly, for seconds — on
 * the window behind it to redraw first. {@link SearchActivity} therefore closes
 * itself and hands over rather than running the picker inside the overlay.
 */
public class FileSetupActivity extends Activity {

    /** Set to the file being re-iconed; absent means "pin a new file". */
    private static final String EXTRA_FILE_ID = "com.rauaap.applauncher.FILE_ID";
    private static final int NO_FILE = -1;

    private static final int REQUEST_PICK_FILE = 1;
    private static final int REQUEST_PICK_IMAGE = 2;

    private FileStore fileStore;
    private int fileId = NO_FILE;

    /** An intent that opens this screen to replace one file's icon. */
    static Intent iconIntent(Context context, int fileId) {
        return new Intent(context, FileSetupActivity.class)
                .putExtra(EXTRA_FILE_ID, fileId);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        fileStore = new FileStore(this);
        fileId = getIntent().getIntExtra(EXTRA_FILE_ID, NO_FILE);

        // On a configuration change the picker is already up the stack; opening
        // a second one would strand the first.
        if (savedInstanceState == null) {
            if (fileId == NO_FILE) {
                pick("*/*", REQUEST_PICK_FILE);
            } else {
                pick("image/*", REQUEST_PICK_IMAGE);
            }
        }
    }

    private void pick(String mime, int request) {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE)
                .setType(mime)
                // Ask for access we can keep across reboots.
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                        | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        try {
            startActivityForResult(intent, request);
        } catch (android.content.ActivityNotFoundException e) {
            // No document provider on the device at all.
            toastAndReturn(R.string.no_file_picker);
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);

        if (resultCode != RESULT_OK || data == null || data.getData() == null) {
            // Backing out of the picker undoes the tap that got here, so it
            // lands back on the overlay rather than on the home screen.
            returnToSearch();
            return;
        }
        if (requestCode == REQUEST_PICK_FILE) {
            pinFile(data.getData());
        } else if (requestCode == REQUEST_PICK_IMAGE) {
            saveIcon(data.getData());
        } else {
            returnToSearch();
        }
    }

    /**
     * Persists the read grant, reads the file's name and type, stores it, then
     * asks which app should open it. The provider calls all go over Binder and
     * can block, so they run off the UI thread.
     */
    private void pinFile(final Uri uri) {
        new Thread(() -> {
            try {
                getContentResolver().takePersistableUriPermission(
                        uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
            } catch (SecurityException e) {
                // Some providers don't support persistable grants. The file is
                // still pinned; opening it may stop working after a reboot.
            }

            final String label = displayName(uri);
            final String mime = getContentResolver().getType(uri);
            final List<ResolveInfo> candidates = AppPicker.handlers(this, uri, mime);

            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                final int id = fileStore.add(uri, label, mime, null);
                chooseApp(id, label, candidates);
            });
        }, "PinFile").start();
    }

    /**
     * Picks the opening app up front so the first search result already goes
     * straight to it. Dismissing leaves it unset, and the first open asks.
     *
     * <p>Every path out carries {@code label} back to the overlay: the file is
     * pinned by this point whatever the user does with the chooser.
     */
    private void chooseApp(final int id, final String label, List<ResolveInfo> candidates) {
        if (candidates.isEmpty()) {
            // Nothing can open it today; it stays pinned and asks again later.
            toastAndReturn(R.string.no_app_found, label);
            return;
        }
        if (candidates.size() == 1) {
            fileStore.setComponent(id, AppPicker.toComponent(candidates.get(0)));
            returnToSearch(label);
            return;
        }
        AppPicker.showDialog(this, R.string.open_with, candidates, new AppPicker.Listener() {
            @Override
            public void onPicked(ComponentName component) {
                fileStore.setComponent(id, component);
                returnToSearch(label);
            }

            @Override
            public void onCancelled() {
                returnToSearch(label);
            }
        });
    }

    /** Crops the chosen picture to a circle and makes it this file's icon. */
    private void saveIcon(final Uri image) {
        final int id = fileId;
        new Thread(() -> {
            final boolean saved = IconImage.saveCircular(
                    this, image, FileStore.iconFile(this, id));

            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                // Back to the file itself either way, so the new icon — or the
                // unchanged one — is on screen.
                FileEntry entry = fileStore.get(id);
                String label = entry == null ? null : entry.label;
                if (saved) {
                    fileStore.setCustomIcon(id, true);
                    returnToSearch(label);
                } else {
                    toastAndReturn(R.string.icon_failed, label);
                }
            });
        }, "SaveIcon").start();
    }

    private String displayName(Uri uri) {
        String name = null;
        try (Cursor cursor = getContentResolver().query(
                uri, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (cursor != null && cursor.moveToFirst()) {
                int column = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (column >= 0) {
                    name = cursor.getString(column);
                }
            }
        } catch (Exception e) {
            // Fall through to the URI's own last segment.
        }
        if (name == null || name.trim().isEmpty()) {
            name = uri.getLastPathSegment();
        }
        // Never blank: the name is the only thing this file can be found by.
        return name == null || name.trim().isEmpty() ? uri.toString() : name;
    }

    /**
     * Hands the user back to the overlay they started from, rather than to the
     * home screen. This is a fresh launch of {@link SearchActivity}, not a
     * resume of the one that closed on the way in — so it costs exactly what
     * tapping the widget costs, and none of what §4.2 of the design is about.
     */
    private void returnToSearch() {
        returnToSearch(null);
    }

    /** @param query the file's name, to show it in the results, or null */
    private void returnToSearch(String query) {
        startActivity(SearchActivity.openWith(this, query));
        finish();
        overridePendingTransition(0, 0);
    }

    private void toastAndReturn(int messageRes) {
        toastAndReturn(messageRes, null);
    }

    private void toastAndReturn(int messageRes, String query) {
        Toast.makeText(this, messageRes, Toast.LENGTH_SHORT).show();
        returnToSearch(query);
    }
}
