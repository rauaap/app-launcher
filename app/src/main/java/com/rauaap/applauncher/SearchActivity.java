package com.rauaap.applauncher;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.LauncherApps;
import android.content.pm.ResolveInfo;
import android.graphics.Insets;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowInsets;
import android.widget.AdapterView;
import android.widget.EditText;
import android.widget.ListView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * The translucent overlay: a real EditText over the dimmed wallpaper, with the
 * results listed upward from it.
 */
public class SearchActivity extends Activity {

    private static final int MAX_RESULTS = 8;

    /** Prefills the query box; see {@link #openWith}. */
    private static final String EXTRA_QUERY = "com.rauaap.applauncher.QUERY";

    /**
     * Opens the overlay with {@code query} already typed. Used on the way back
     * from {@link FileSetupActivity}: a file pinned a moment ago has no usage
     * score yet, so an empty query would rank it below eight apps and leave the
     * user with no sign that anything happened.
     *
     * @param query text to prefill, or null for the usual empty box
     */
    static Intent openWith(Context context, String query) {
        Intent intent = new Intent(context, SearchActivity.class);
        if (query != null) {
            intent.putExtra(EXTRA_QUERY, query);
        }
        return intent;
    }

    /** How a file's opening app is chosen: to open it now, or just to remember. */
    private enum ChoiceOutcome { OPEN, REMEMBER }

    /** Why opening a file did or did not work. */
    private enum LaunchResult { OPENED, NO_APP, UNAVAILABLE }

    private List<Entry> entries;
    private FileStore fileStore;
    private LauncherApps launcherApps;
    private UsageStore usageStore;
    private IconLoader iconLoader;
    private ResultAdapter adapter;
    private EditText input;
    private int contentBottomInset = -1;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_search);

        fileStore = new FileStore(this);
        launcherApps = getSystemService(LauncherApps.class);
        usageStore = new UsageStore(this);
        iconLoader = new IconLoader(this);
        adapter = new ResultAdapter(this, iconLoader);
        reloadEntries();

        ListView results = findViewById(R.id.results);
        results.setAdapter(adapter);
        results.setOnItemClickListener(this::onResultClicked);
        results.setOnItemLongClickListener(this::onResultLongClicked);
        // Taps on the empty area above the results dismiss, like taps on the scrim.
        results.setOnTouchListener(this::onResultsTouched);

        input = findViewById(R.id.query);
        input.addTextChangedListener(new QueryWatcher());
        input.setOnEditorActionListener((v, actionId, event) -> {
            launch(adapter.topResult());
            return true;
        });

        findViewById(R.id.add_file).setOnClickListener(v -> addFile());
        findViewById(R.id.root).setOnClickListener(v -> finish());
        applyImeInsets();
        applyQuery(getIntent());
    }

    /** Fills the box from {@link #EXTRA_QUERY}, or clears it, and re-ranks. */
    private void applyQuery(Intent intent) {
        String query = intent == null ? null : intent.getStringExtra(EXTRA_QUERY);
        if (query == null) {
            input.setText("");
            // setText only notifies the watcher if the query was non-empty;
            // ranking here keeps frecency fresh when the overlay is reopened
            // as-is.
            updateResults("");
            return;
        }
        input.setText(query);
        // Selected, not appended to: a prefilled query is a confirmation of
        // what just happened, so the next keystroke should replace it.
        input.setSelectAllOnFocus(true);
        input.selectAll();
        updateResults(query);
    }

    /** Installed apps and pinned files, ranked as one list. */
    private void reloadEntries() {
        entries = new ArrayList<>(AppRepository.load(this));
        entries.addAll(fileStore.load());
        usageStore.prune(entries);
    }

    /**
     * adjustResize is silently ignored on translucent windows, so the panel is
     * padded by hand from the IME and system bar insets.
     */
    private void applyImeInsets() {
        View content = findViewById(R.id.content);
        getWindow().setDecorFitsSystemWindows(false);
        findViewById(R.id.root).setOnApplyWindowInsetsListener((v, insets) -> {
            Insets bars = insets.getInsets(WindowInsets.Type.systemBars());
            Insets ime = insets.getInsets(WindowInsets.Type.ime());
            int bottom = Math.max(bars.bottom, ime.bottom);
            content.setPadding(bars.left, bars.top, bars.right, bottom);
            if (bottom != contentBottomInset) {
                contentBottomInset = bottom;
                // The list shrinks when the IME opens, and ListView keeps its
                // scroll offset — which would leave the best match, at the
                // bottom, hidden behind the keyboard.
                scrollToBestMatch();
            }
            return insets;
        });
    }

    /** Re-anchors the bottom-up list so the top-ranked row sits above the input. */
    private void scrollToBestMatch() {
        ListView results = findViewById(R.id.results);
        results.post(() -> {
            int last = adapter.getCount() - 1;
            if (last >= 0) {
                results.setSelection(last);
            }
        });
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        applyQuery(intent);
    }

    @Override
    protected void onResume() {
        super.onResume();
        input.requestFocus();
        input.post(() -> {
            if (input.getWindowInsetsController() != null) {
                input.getWindowInsetsController().show(WindowInsets.Type.ime());
            }
        });
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        iconLoader.shutdown();
    }

    private void updateResults(String rawQuery) {
        String query = TextNormalizer.normalize(rawQuery.trim());
        adapter.setResults(rank(query, System.currentTimeMillis()));
        scrollToBestMatch();
    }

    /** Re-runs the current query after the pinned files changed underneath it. */
    private void refresh() {
        reloadEntries();
        updateResults(input.getText().toString());
    }

    /**
     * Sorted by (tier asc, effective frecency desc, label asc) — frecency only
     * ever decides between candidates that matched equally well.
     *
     * <p>An empty query puts every entry in one tier, which is exactly the "most
     * recent and most frequently launched" view: entries that have never been
     * launched score 0 and tie, so the alphabetical tie-break pads the list on
     * a fresh install without a separate code path.
     */
    private List<Entry> rank(String query, long now) {
        List<Scored> scored = new ArrayList<>();
        for (Entry entry : entries) {
            int tier = query.isEmpty() ? 0 : Matcher.tier(entry, query);
            if (tier != Matcher.NO_MATCH) {
                scored.add(new Scored(entry, tier, usageStore.score(entry, now)));
            }
        }
        Collections.sort(scored, (a, b) -> {
            if (a.tier != b.tier) {
                return Integer.compare(a.tier, b.tier);
            }
            int byFrecency = Double.compare(b.frecency, a.frecency);
            if (byFrecency != 0) {
                return byFrecency;
            }
            return a.entry.normalizedLabel.compareTo(b.entry.normalizedLabel);
        });

        List<Entry> ranked = new ArrayList<>(Math.min(MAX_RESULTS, scored.size()));
        for (int i = 0; i < scored.size() && i < MAX_RESULTS; i++) {
            ranked.add(scored.get(i).entry);
        }
        return ranked;
    }

    private void onResultClicked(AdapterView<?> parent, View view, int position, long id) {
        launch(adapter.getItem(position));
    }

    /** Files can be managed in place; apps have nothing to configure. */
    private boolean onResultLongClicked(AdapterView<?> parent, View view, int position, long id) {
        Entry entry = adapter.getItem(position);
        if (!(entry instanceof FileEntry)) {
            return false;
        }
        showFileMenu((FileEntry) entry);
        return true;
    }

    private boolean onResultsTouched(View view, MotionEvent event) {
        ListView results = (ListView) view;
        boolean onEmptySpace = results.pointToPosition((int) event.getX(), (int) event.getY())
                == AdapterView.INVALID_POSITION;
        if (event.getAction() == MotionEvent.ACTION_UP && onEmptySpace) {
            finish();
            return true;
        }
        return false;
    }

    private void launch(Entry entry) {
        if (entry instanceof AppEntry) {
            launchApp((AppEntry) entry);
        } else if (entry instanceof FileEntry) {
            openFile((FileEntry) entry);
        }
    }

    private void launchApp(AppEntry entry) {
        try {
            // Not startActivity: only LauncherApps can cross a profile
            // boundary, and it applies the right task flags itself.
            launcherApps.startMainActivity(entry.component, entry.user, null, null);
            usageStore.recordLaunch(entry);
        } catch (ActivityNotFoundException | SecurityException e) {
            // Uninstalled, disabled, or the work profile was turned off
            // between building the list and this tap.
            return;
        }
        dismiss();
    }

    // ---- Files ----------------------------------------------------------

    /**
     * Pinning a file leaves the overlay: the system file picker is a fullscreen
     * activity, and returning from one <em>into</em> a translucent window makes
     * the system wait on whatever is behind it to redraw. Handing off to an
     * opaque {@link FileSetupActivity} avoids that return trip entirely.
     */
    private void addFile() {
        startActivity(new Intent(this, FileSetupActivity.class));
        dismiss();
    }

    private void openFile(FileEntry file) {
        if (file.component == null) {
            chooseAppFor(file, ChoiceOutcome.OPEN);
            return;
        }
        switch (open(file, file.component)) {
            case OPENED:
                usageStore.recordLaunch(file);
                dismiss();
                break;
            case NO_APP:
                // The remembered app is gone. Forget it and ask again.
                fileStore.setComponent(file.id, null);
                refresh();
                chooseAppFor(file, ChoiceOutcome.OPEN);
                break;
            case UNAVAILABLE:
                // Already reported; leave the overlay up so another result can
                // be picked instead.
                break;
        }
    }

    private LaunchResult open(FileEntry file, ComponentName component) {
        Intent intent = AppPicker.viewIntent(file.uri, file.mime);
        intent.setComponent(component);
        try {
            startActivity(intent);
            return LaunchResult.OPENED;
        } catch (ActivityNotFoundException e) {
            return LaunchResult.NO_APP;
        } catch (SecurityException e) {
            // The grant is gone: the file was deleted, or its provider was.
            toast(R.string.file_unavailable);
            return LaunchResult.UNAVAILABLE;
        }
    }

    /**
     * Asks which app should open a file and remembers the answer for this file
     * only — the system-wide default for the type is left alone.
     */
    private void chooseAppFor(final FileEntry file, final ChoiceOutcome outcome) {
        List<ResolveInfo> candidates = AppPicker.handlers(this, file.uri, file.mime);
        if (candidates.isEmpty()) {
            toast(R.string.no_app_found);
            return;
        }
        if (candidates.size() == 1 && outcome == ChoiceOutcome.OPEN) {
            // Only one option — nothing worth asking about.
            remember(file, AppPicker.toComponent(candidates.get(0)), outcome);
            return;
        }
        AppPicker.showDialog(this, R.string.open_with, candidates, new AppPicker.Listener() {
            @Override
            public void onPicked(ComponentName component) {
                remember(file, component, outcome);
            }

            @Override
            public void onCancelled() {
            }
        });
    }

    private void remember(FileEntry file, ComponentName component, ChoiceOutcome outcome) {
        fileStore.setComponent(file.id, component);
        // The row's icon is the opening app's, so the cached one is now wrong.
        iconLoader.evict(file);
        refresh();

        if (outcome == ChoiceOutcome.OPEN && open(file, component) == LaunchResult.OPENED) {
            usageStore.recordLaunch(file);
            dismiss();
        }
    }

    private void showFileMenu(final FileEntry file) {
        CharSequence[] items = {
                getString(R.string.file_rename),
                getString(R.string.file_open_with),
                getString(R.string.file_change_icon),
                getString(R.string.file_remove),
        };
        new AlertDialog.Builder(this, R.style.PickerDialog)
                .setTitle(file.label)
                .setItems(items, (dialog, which) -> {
                    switch (which) {
                        case 0:
                            showRenameDialog(file);
                            break;
                        case 1:
                            chooseAppFor(file, ChoiceOutcome.REMEMBER);
                            break;
                        case 2:
                            showIconMenu(file);
                            break;
                        default:
                            fileStore.remove(file.id);
                            iconLoader.evict(file);
                            refresh();
                            toast(R.string.file_removed);
                            break;
                    }
                })
                .show();
    }

    private void showRenameDialog(final FileEntry file) {
        final EditText field = new EditText(this);
        field.setText(file.label);
        field.setSelectAllOnFocus(true);
        field.setSingleLine(true);
        int padding = Math.round(24 * getResources().getDisplayMetrics().density);
        field.setPadding(padding, padding / 2, padding, padding / 2);

        new AlertDialog.Builder(this, R.style.PickerDialog)
                .setTitle(R.string.file_rename)
                .setView(field)
                .setPositiveButton(android.R.string.ok, (dialog, which) -> {
                    // A blank name is ignored: a result you cannot type is a
                    // result you cannot reach.
                    fileStore.setLabel(file.id, field.getText().toString());
                    refresh();
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void showIconMenu(final FileEntry file) {
        CharSequence[] items = {
                getString(R.string.icon_choose_image),
                getString(R.string.icon_use_app),
        };
        new AlertDialog.Builder(this, R.style.PickerDialog)
                .setTitle(R.string.file_change_icon)
                .setItems(items, (dialog, which) -> {
                    if (which == 0) {
                        // Leaves the overlay, for the same reason addFile does.
                        startActivity(FileSetupActivity.iconIntent(this, file.id));
                        dismiss();
                    } else {
                        fileStore.setCustomIcon(file.id, false);
                        iconLoader.evict(file);
                        refresh();
                    }
                })
                .show();
    }

    private void toast(int messageRes) {
        Toast.makeText(this, messageRes, Toast.LENGTH_SHORT).show();
    }

    /** Closes the overlay without the system's activity transition. */
    private void dismiss() {
        finish();
        overridePendingTransition(0, 0);
    }

    private static final class Scored {
        final Entry entry;
        final int tier;
        final double frecency;

        Scored(Entry entry, int tier, double frecency) {
            this.entry = entry;
            this.tier = tier;
            this.frecency = frecency;
        }
    }

    /**
     * Matching runs on the UI thread: a few hundred entries of precomputed
     * normalized strings is well under a frame, so no debounce is needed.
     */
    private final class QueryWatcher implements TextWatcher {
        @Override
        public void beforeTextChanged(CharSequence s, int start, int count, int after) {
        }

        @Override
        public void onTextChanged(CharSequence s, int start, int before, int count) {
            updateResults(s.toString());
        }

        @Override
        public void afterTextChanged(Editable s) {
        }
    }
}
