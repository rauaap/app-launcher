package com.rauaap.applauncher;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.widget.RemoteViews;

/**
 * The home screen bar. RemoteViews cannot inflate an EditText, so this is a
 * TextView styled as an input field; tapping anywhere on it opens
 * {@link SearchActivity}, which has the real one.
 *
 * The bar shows no dynamic content, so it is rendered at onUpdate and only
 * needs re-rendering when {@link WidgetConfigActivity} changes its appearance.
 */
public class SearchWidgetProvider extends AppWidgetProvider {

    @Override
    public void onUpdate(Context context, AppWidgetManager manager, int[] widgetIds) {
        for (int widgetId : widgetIds) {
            render(context, manager, widgetId);
        }
    }

    @Override
    public void onDeleted(Context context, int[] widgetIds) {
        for (int widgetId : widgetIds) {
            WidgetSettings.delete(context, widgetId);
        }
    }

    static void render(Context context, AppWidgetManager manager, int widgetId) {
        WidgetSettings settings = WidgetSettings.load(context, widgetId);
        RemoteViews views = new RemoteViews(context.getPackageName(), R.layout.widget_search);

        views.setTextViewText(R.id.widget_label, settings.label);
        views.setTextColor(R.id.widget_label, settings.textColor);
        // The bar's shape drawable is solid white, so a SRC_IN tint reproduces
        // the chosen color exactly, alpha included, without losing the corners.
        views.setColorStateList(R.id.widget_bar, "setBackgroundTintList",
                ColorStateList.valueOf(settings.background));

        Intent intent = new Intent(context, SearchActivity.class)
                .setFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        views.setOnClickPendingIntent(R.id.widget_bar, PendingIntent.getActivity(
                context, 0, intent,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT));

        manager.updateAppWidget(widgetId, views);
    }
}
