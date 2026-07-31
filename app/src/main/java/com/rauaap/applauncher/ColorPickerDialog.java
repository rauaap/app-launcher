package com.rauaap.applauncher;

import android.app.AlertDialog;
import android.content.Context;
import android.content.res.ColorStateList;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;

/** The HSV picker, wrapped in a dialog with a live swatch and a hex field. */
final class ColorPickerDialog {

    interface OnColorSelected {
        void onColorSelected(int color);
    }

    private final ColorPickerView picker;
    private final HexEditText hex;
    private final View swatch;

    /** Guards the picker <-> hex field loop: each updates the other. */
    private boolean syncing;

    private ColorPickerDialog(View root, int initialColor) {
        picker = root.findViewById(R.id.picker);
        hex = root.findViewById(R.id.hex);
        swatch = root.findViewById(R.id.swatch);

        picker.setColor(initialColor);
        hex.setColor(initialColor);
        showSwatch(initialColor);

        picker.setOnColorChangedListener(color -> {
            showSwatch(color);
            if (!syncing) {
                syncing = true;
                hex.setColor(color);
                syncing = false;
            }
        });

        hex.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                if (syncing) {
                    return;
                }
                long parsed = hex.parseColor();
                if (parsed == HexEditText.NO_COLOR) {
                    return;
                }
                syncing = true;
                int color = (int) parsed;
                picker.setColor(color);
                showSwatch(color);
                syncing = false;
            }
        });
    }

    private void showSwatch(int color) {
        swatch.setBackgroundTintList(ColorStateList.valueOf(color));
    }

    static void show(Context context, CharSequence title, int initialColor,
                     OnColorSelected callback) {
        View root = LayoutInflater.from(context).inflate(R.layout.dialog_color_picker, null);
        ColorPickerDialog dialog = new ColorPickerDialog(root, initialColor);
        new AlertDialog.Builder(context)
                .setTitle(title)
                .setView(root)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(android.R.string.ok,
                        (d, which) -> callback.onColorSelected(dialog.picker.getColor()))
                .show();
    }
}
