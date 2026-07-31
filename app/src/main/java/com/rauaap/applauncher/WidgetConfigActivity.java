package com.rauaap.applauncher;

import android.app.Activity;
import android.appwidget.AppWidgetManager;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.widget.EditText;
import android.widget.TextView;

/**
 * Widget configuration, shown when the widget is placed and again whenever it
 * is reconfigured (the provider declares {@code widgetFeatures="reconfigurable"}).
 */
public class WidgetConfigActivity extends Activity {

    private int widgetId = AppWidgetManager.INVALID_APPWIDGET_ID;
    private WidgetSettings settings;

    private View previewBar;
    private TextView previewLabel;
    private View backgroundSwatch;
    private View textColorSwatch;
    private EditText labelInput;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_widget_config);

        widgetId = getIntent().getIntExtra(
                AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID);
        // A cancelled configuration tells the launcher not to place the widget,
        // so this stays the result until the user actually saves.
        setResult(RESULT_CANCELED, resultIntent());
        if (widgetId == AppWidgetManager.INVALID_APPWIDGET_ID) {
            finish();
            return;
        }

        settings = WidgetSettings.load(this, widgetId);

        previewBar = findViewById(R.id.widget_bar);
        previewLabel = findViewById(R.id.widget_label);
        backgroundSwatch = findViewById(R.id.swatch_background);
        textColorSwatch = findViewById(R.id.swatch_text_color);
        labelInput = findViewById(R.id.label_input);

        labelInput.setText(settings.label);
        labelInput.addTextChangedListener(new LabelWatcher());

        findViewById(R.id.row_background).setOnClickListener(v -> ColorPickerDialog.show(
                this, getText(R.string.config_background), settings.background, color -> {
                    settings.background = color;
                    updatePreview();
                }));
        findViewById(R.id.row_text_color).setOnClickListener(v -> ColorPickerDialog.show(
                this, getText(R.string.config_text_color), settings.textColor, color -> {
                    settings.textColor = color;
                    updatePreview();
                }));

        findViewById(R.id.cancel).setOnClickListener(v -> finish());
        findViewById(R.id.save).setOnClickListener(v -> save());

        updatePreview();
    }

    private void updatePreview() {
        previewBar.setBackgroundTintList(ColorStateList.valueOf(settings.background));
        previewLabel.setTextColor(settings.textColor);
        previewLabel.setText(settings.label);
        backgroundSwatch.setBackgroundTintList(ColorStateList.valueOf(settings.background));
        textColorSwatch.setBackgroundTintList(ColorStateList.valueOf(settings.textColor));
    }

    private void save() {
        settings.label = labelInput.getText().toString();
        settings.save(this, widgetId);
        SearchWidgetProvider.render(this, AppWidgetManager.getInstance(this), widgetId);
        setResult(RESULT_OK, resultIntent());
        finish();
    }

    private Intent resultIntent() {
        return new Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId);
    }

    private final class LabelWatcher implements TextWatcher {
        @Override
        public void beforeTextChanged(CharSequence s, int start, int count, int after) {
        }

        @Override
        public void onTextChanged(CharSequence s, int start, int before, int count) {
            settings.label = s.toString();
            previewLabel.setText(settings.label);
        }

        @Override
        public void afterTextChanged(Editable s) {
        }
    }
}
