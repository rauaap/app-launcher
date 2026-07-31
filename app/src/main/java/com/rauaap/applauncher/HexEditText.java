package com.rauaap.applauncher;

import android.content.Context;
import android.text.InputFilter;
import android.text.Spanned;
import android.util.AttributeSet;
import android.widget.EditText;

import java.util.Locale;

/**
 * An AARRGGBB field holding hex digits only — anything else is dropped
 * silently as it is typed.
 *
 * <p>The '#' is a separate TextView in the layout, not part of the editable.
 * Keeping it out of the text is what makes it impossible to backspace, and it
 * avoids having to defend index 0 against an IME that replaces the whole field
 * range while composing.
 */
public class HexEditText extends EditText {

    private static final int DIGITS = 8;
    private static final int RGB_DIGITS = 6;

    /** Returned by {@link #parseColor} when the field does not hold a complete color. */
    static final long NO_COLOR = -1;

    public HexEditText(Context context, AttributeSet attrs) {
        super(context, attrs);
        setFilters(new InputFilter[]{new HexFilter(), new InputFilter.LengthFilter(DIGITS)});
    }

    /**
     * @return the ARGB value, or {@link #NO_COLOR}. Six digits are read as RGB
     * at full opacity, so a pasted {@code FF0000} works as well as {@code FFFF0000}.
     */
    long parseColor() {
        String text = getText().toString();
        if (text.length() != DIGITS && text.length() != RGB_DIGITS) {
            return NO_COLOR;
        }
        try {
            long value = Long.parseLong(text, 16);
            return text.length() == RGB_DIGITS ? (value | 0xFF000000L) : value;
        } catch (NumberFormatException e) {
            return NO_COLOR;
        }
    }

    void setColor(int color) {
        setText(String.format(Locale.ROOT, "%08X", color));
    }

    private static final class HexFilter implements InputFilter {
        @Override
        public CharSequence filter(CharSequence source, int start, int end,
                                   Spanned dest, int dstart, int dend) {
            StringBuilder kept = new StringBuilder(end - start);
            for (int i = start; i < end; i++) {
                char c = source.charAt(i);
                if (isHexDigit(c)) {
                    kept.append(Character.toUpperCase(c));
                }
            }
            // null means "accept unchanged" — returning a new String on every
            // keystroke would fight the IME's composing region.
            return kept.toString().contentEquals(source.subSequence(start, end))
                    ? null
                    : kept.toString();
        }

        private static boolean isHexDigit(char c) {
            return (c >= '0' && c <= '9') || (c >= 'a' && c <= 'f') || (c >= 'A' && c <= 'F');
        }
    }
}
