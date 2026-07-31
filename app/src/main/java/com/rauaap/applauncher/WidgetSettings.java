package com.rauaap.applauncher;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * Per-instance widget appearance, keyed by appWidgetId — two widgets on the
 * home screen can look completely different.
 */
final class WidgetSettings {

    static final int DEFAULT_BACKGROUND = 0xF21E1F22;
    static final int DEFAULT_TEXT_COLOR = 0x8AFFFFFF;

    private static final String PREFS = "widgets";
    private static final String KEY_BACKGROUND = "background_";
    private static final String KEY_TEXT_COLOR = "text_color_";
    private static final String KEY_LABEL = "label_";

    int background;
    int textColor;
    String label;

    private WidgetSettings(int background, int textColor, String label) {
        this.background = background;
        this.textColor = textColor;
        this.label = label;
    }

    static WidgetSettings load(Context context, int widgetId) {
        SharedPreferences prefs = prefs(context);
        return new WidgetSettings(
                prefs.getInt(KEY_BACKGROUND + widgetId, DEFAULT_BACKGROUND),
                prefs.getInt(KEY_TEXT_COLOR + widgetId, DEFAULT_TEXT_COLOR),
                prefs.getString(KEY_LABEL + widgetId, context.getString(R.string.search_hint)));
    }

    void save(Context context, int widgetId) {
        prefs(context).edit()
                .putInt(KEY_BACKGROUND + widgetId, background)
                .putInt(KEY_TEXT_COLOR + widgetId, textColor)
                .putString(KEY_LABEL + widgetId, label)
                .apply();
    }

    /** Called from {@link SearchWidgetProvider#onDeleted} so ids can't leak. */
    static void delete(Context context, int widgetId) {
        prefs(context).edit()
                .remove(KEY_BACKGROUND + widgetId)
                .remove(KEY_TEXT_COLOR + widgetId)
                .remove(KEY_LABEL + widgetId)
                .apply();
    }

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }
}
