package com.rauaap.applauncher;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;

/**
 * Frecency: exponential-decay usage scores, two numbers per app.
 *
 * <pre>
 * on launch at t:   score = score · 2^(−(t − tLast)/H) + 1 ;  tLast = t
 * when ranking:     effective = score · 2^(−(now − tLast)/H)
 * </pre>
 *
 * N launches close together sum to ~N (frequency); everything decays
 * continuously (recency). The half-life is the single recency-vs-frequency
 * dial. Decay is applied lazily at read, so an app that is never launched
 * again never needs to be touched.
 */
final class UsageStore {

    /** How long until a launch counts half as much. */
    static final long HALF_LIFE_MS = 7L * 24 * 60 * 60 * 1000;

    /** Entries decayed below this are dropped on load. */
    private static final double MIN_SCORE = 0.01;

    private static final String PREFS = "usage";

    private final SharedPreferences prefs;
    private final Map<String, Record> records = new HashMap<>();

    UsageStore(Context context) {
        this.prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        load();
    }

    private void load() {
        long now = System.currentTimeMillis();
        boolean dirty = false;
        for (Map.Entry<String, ?> stored : prefs.getAll().entrySet()) {
            Record record = Record.parse(String.valueOf(stored.getValue()));
            if (record == null || decay(record.score, now - record.lastMillis) < MIN_SCORE) {
                dirty = true;
                continue;
            }
            records.put(stored.getKey(), record);
        }
        if (dirty) {
            flush();
        }
    }

    /**
     * Drops scores with nothing behind them any more — an uninstalled app, or
     * a file that was unpinned.
     *
     * @param live every entry currently in the index, apps and files together
     */
    void prune(Collection<Entry> live) {
        Set<String> keys = new HashSet<>(live.size());
        for (Entry entry : live) {
            keys.add(entry.key());
        }
        boolean dirty = false;
        for (Iterator<String> it = records.keySet().iterator(); it.hasNext(); ) {
            if (!keys.contains(it.next())) {
                it.remove();
                dirty = true;
            }
        }
        if (dirty) {
            flush();
        }
    }

    void recordLaunch(Entry entry) {
        long now = System.currentTimeMillis();
        String key = entry.key();
        Record previous = records.get(key);
        double score = previous == null
                ? 1.0
                : decay(previous.score, now - previous.lastMillis) + 1.0;
        records.put(key, new Record(score, now));
        prefs.edit().putString(key, score + "|" + now).apply();
    }

    /** Effective score, with decay applied as of {@code now}. */
    double score(Entry entry, long now) {
        Record record = records.get(entry.key());
        return record == null ? 0.0 : decay(record.score, now - record.lastMillis);
    }

    private static double decay(double score, long elapsedMillis) {
        if (elapsedMillis <= 0) {
            return score;
        }
        return score * Math.pow(2.0, -(double) elapsedMillis / HALF_LIFE_MS);
    }

    private void flush() {
        SharedPreferences.Editor editor = prefs.edit().clear();
        for (Map.Entry<String, Record> entry : records.entrySet()) {
            Record record = entry.getValue();
            editor.putString(entry.getKey(), record.score + "|" + record.lastMillis);
        }
        editor.apply();
    }

    private static final class Record {
        final double score;
        final long lastMillis;

        Record(double score, long lastMillis) {
            this.score = score;
            this.lastMillis = lastMillis;
        }

        static Record parse(String value) {
            int separator = value.indexOf('|');
            if (separator <= 0) {
                return null;
            }
            try {
                return new Record(
                        Double.parseDouble(value.substring(0, separator)),
                        Long.parseLong(value.substring(separator + 1)));
            } catch (NumberFormatException e) {
                return null;
            }
        }
    }
}
