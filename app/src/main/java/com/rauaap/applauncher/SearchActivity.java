package com.rauaap.applauncher;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.pm.LauncherApps;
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

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * The translucent overlay: a real EditText over the dimmed wallpaper, with the
 * results listed upward from it.
 */
public class SearchActivity extends Activity {

    private static final int MAX_RESULTS = 8;

    private List<AppEntry> apps;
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

        apps = AppRepository.load(this);
        launcherApps = getSystemService(LauncherApps.class);
        usageStore = new UsageStore(this);
        usageStore.prune(apps);
        iconLoader = new IconLoader(this);
        adapter = new ResultAdapter(this, iconLoader);

        ListView results = findViewById(R.id.results);
        results.setAdapter(adapter);
        results.setOnItemClickListener(this::onResultClicked);
        // Taps on the empty area above the results dismiss, like taps on the scrim.
        results.setOnTouchListener(this::onResultsTouched);

        input = findViewById(R.id.query);
        input.addTextChangedListener(new QueryWatcher());
        input.setOnEditorActionListener((v, actionId, event) -> {
            launch(adapter.topResult());
            return true;
        });

        findViewById(R.id.root).setOnClickListener(v -> finish());
        applyImeInsets();
        updateResults("");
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
        input.setText("");
        // setText only notifies the watcher if the query was non-empty; reranking
        // here keeps frecency fresh when the overlay is reopened as-is.
        updateResults("");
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

    /**
     * Sorted by (tier asc, effective frecency desc, label asc) — frecency only
     * ever decides between candidates that matched equally well.
     *
     * <p>An empty query puts every app in one tier, which is exactly the "most
     * recent and most frequently launched" view: apps that have never been
     * launched score 0 and tie, so the alphabetical tie-break pads the list on
     * a fresh install without a separate code path.
     */
    private List<AppEntry> rank(String query, long now) {
        List<Scored> scored = new ArrayList<>();
        for (AppEntry entry : apps) {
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

        List<AppEntry> ranked = new ArrayList<>(Math.min(MAX_RESULTS, scored.size()));
        for (int i = 0; i < scored.size() && i < MAX_RESULTS; i++) {
            ranked.add(scored.get(i).entry);
        }
        return ranked;
    }

    private void onResultClicked(AdapterView<?> parent, View view, int position, long id) {
        launch(adapter.getItem(position));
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

    private void launch(AppEntry entry) {
        if (entry == null) {
            return;
        }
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
        finish();
        overridePendingTransition(0, 0);
    }

    private static final class Scored {
        final AppEntry entry;
        final int tier;
        final double frecency;

        Scored(AppEntry entry, int tier, double frecency) {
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
