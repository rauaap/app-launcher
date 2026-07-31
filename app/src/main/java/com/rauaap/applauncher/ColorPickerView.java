package com.rauaap.applauncher;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;

/**
 * Saturation/value square with hue and alpha bars beneath it. Framework
 * drawing only — no dependencies.
 *
 * <p>State is kept as HSV plus a separate alpha rather than as a packed int,
 * so that dragging value down to black or saturation to white does not lose
 * the hue you had picked.
 */
public class ColorPickerView extends View {

    interface OnColorChangedListener {
        void onColorChanged(int color);
    }

    private static final int[] HUE_STOPS = {
            0xFFFF0000, 0xFFFFFF00, 0xFF00FF00, 0xFF00FFFF,
            0xFF0000FF, 0xFFFF00FF, 0xFFFF0000,
    };

    private static final float SQUARE_ASPECT = 0.68f;
    private static final float BAR_HEIGHT_DP = 26f;
    private static final float GAP_DP = 18f;
    private static final float CHECKER_DP = 7f;
    private static final float THUMB_RADIUS_DP = 11f;

    private static final int REGION_NONE = 0;
    private static final int REGION_SQUARE = 1;
    private static final int REGION_HUE = 2;
    private static final int REGION_ALPHA = 3;

    private final float[] hsv = {0f, 1f, 1f};
    private int alpha = 255;

    private final RectF square = new RectF();
    private final RectF hueBar = new RectF();
    private final RectF alphaBar = new RectF();

    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint checkerLight = new Paint();
    private final Paint checkerDark = new Paint();
    private final Paint thumbInner = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint thumbOuter = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path barClip = new Path();

    private Shader saturationShader;
    private Shader valueShader;
    private Shader hueShader;
    private Shader alphaShader;

    private final float barHeight;
    private final float gap;
    private final float checker;
    private final float thumbRadius;

    private int activeRegion = REGION_NONE;
    private OnColorChangedListener listener;

    public ColorPickerView(Context context, AttributeSet attrs) {
        super(context, attrs);
        float density = getResources().getDisplayMetrics().density;
        barHeight = BAR_HEIGHT_DP * density;
        gap = GAP_DP * density;
        checker = CHECKER_DP * density;
        thumbRadius = THUMB_RADIUS_DP * density;

        checkerLight.setColor(0xFFBDBDBD);
        checkerDark.setColor(0xFF8A8A8A);

        thumbInner.setStyle(Paint.Style.STROKE);
        thumbInner.setColor(Color.WHITE);
        thumbInner.setStrokeWidth(2f * density);

        thumbOuter.setStyle(Paint.Style.STROKE);
        thumbOuter.setColor(0x66000000);
        thumbOuter.setStrokeWidth(4f * density);
    }

    void setOnColorChangedListener(OnColorChangedListener listener) {
        this.listener = listener;
    }

    int getColor() {
        return Color.HSVToColor(alpha, hsv);
    }

    /** Sets the current color without notifying the listener. */
    void setColor(int color) {
        alpha = Color.alpha(color);
        Color.colorToHSV(color, hsv);
        updateShaders();
        invalidate();
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int width = MeasureSpec.getSize(widthMeasureSpec);
        int height = Math.round(width * SQUARE_ASPECT + 2 * (barHeight + gap));
        setMeasuredDimension(width, height);
    }

    @Override
    protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
        float squareBottom = height - 2 * (barHeight + gap);
        square.set(0, 0, width, squareBottom);
        hueBar.set(0, squareBottom + gap, width, squareBottom + gap + barHeight);
        alphaBar.set(0, hueBar.bottom + gap, width, hueBar.bottom + gap + barHeight);

        valueShader = new LinearGradient(0, square.top, 0, square.bottom,
                Color.TRANSPARENT, Color.BLACK, Shader.TileMode.CLAMP);
        hueShader = new LinearGradient(hueBar.left, 0, hueBar.right, 0,
                HUE_STOPS, null, Shader.TileMode.CLAMP);
        updateShaders();
    }

    /** Rebuilds the two shaders that depend on the current color, not just on size. */
    private void updateShaders() {
        if (square.width() <= 0) {
            return;
        }
        int opaque = Color.HSVToColor(hsv);
        saturationShader = new LinearGradient(square.left, 0, square.right, 0,
                Color.WHITE, Color.HSVToColor(new float[]{hsv[0], 1f, 1f}), Shader.TileMode.CLAMP);
        alphaShader = new LinearGradient(alphaBar.left, 0, alphaBar.right, 0,
                opaque & 0x00FFFFFF, opaque, Shader.TileMode.CLAMP);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        fill.setShader(saturationShader);
        canvas.drawRect(square, fill);
        fill.setShader(valueShader);
        canvas.drawRect(square, fill);

        fill.setShader(hueShader);
        canvas.drawRoundRect(hueBar, barHeight / 2, barHeight / 2, fill);

        drawCheckerboard(canvas, alphaBar);
        fill.setShader(alphaShader);
        canvas.drawRoundRect(alphaBar, barHeight / 2, barHeight / 2, fill);
        fill.setShader(null);

        drawThumb(canvas,
                square.left + hsv[1] * square.width(),
                square.top + (1f - hsv[2]) * square.height());
        drawThumb(canvas, hueBar.left + (hsv[0] / 360f) * hueBar.width(), hueBar.centerY());
        drawThumb(canvas, alphaBar.left + (alpha / 255f) * alphaBar.width(), alphaBar.centerY());
    }

    /** The grey grid that makes partial alpha legible. */
    private void drawCheckerboard(Canvas canvas, RectF bar) {
        canvas.save();
        barClip.reset();
        barClip.addRoundRect(bar, barHeight / 2, barHeight / 2, Path.Direction.CW);
        canvas.clipPath(barClip);
        int row = 0;
        for (float y = bar.top; y < bar.bottom; y += checker, row++) {
            int column = row;
            for (float x = bar.left; x < bar.right; x += checker, column++) {
                canvas.drawRect(x, y, x + checker, y + checker,
                        (column & 1) == 0 ? checkerLight : checkerDark);
            }
        }
        canvas.restore();
    }

    private void drawThumb(Canvas canvas, float x, float y) {
        canvas.drawCircle(x, y, thumbRadius, thumbOuter);
        canvas.drawCircle(x, y, thumbRadius, thumbInner);
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        float x = event.getX();
        float y = event.getY();
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                activeRegion = regionAt(x, y);
                if (activeRegion == REGION_NONE) {
                    return false;
                }
                if (getParent() != null) {
                    getParent().requestDisallowInterceptTouchEvent(true);
                }
                applyTouch(x, y);
                return true;
            case MotionEvent.ACTION_MOVE:
                if (activeRegion == REGION_NONE) {
                    return false;
                }
                applyTouch(x, y);
                return true;
            case MotionEvent.ACTION_UP:
                if (activeRegion != REGION_NONE) {
                    performClick();
                }
                activeRegion = REGION_NONE;
                return true;
            case MotionEvent.ACTION_CANCEL:
                activeRegion = REGION_NONE;
                return true;
            default:
                return false;
        }
    }

    @Override
    public boolean performClick() {
        return super.performClick();
    }

    private int regionAt(float x, float y) {
        if (y <= square.bottom) {
            return REGION_SQUARE;
        }
        // Generous vertical slop: the bars are thin targets for a fingertip.
        float slop = gap / 2;
        if (y < hueBar.bottom + slop) {
            return REGION_HUE;
        }
        return REGION_ALPHA;
    }

    private void applyTouch(float x, float y) {
        switch (activeRegion) {
            case REGION_SQUARE:
                hsv[1] = fraction(x, square.left, square.right);
                hsv[2] = 1f - fraction(y, square.top, square.bottom);
                break;
            case REGION_HUE:
                // 360 and 0 are the same hue; clamping below 360 keeps the
                // thumb from jumping to the far left at the end of the bar.
                hsv[0] = Math.min(fraction(x, hueBar.left, hueBar.right) * 360f, 359.99f);
                break;
            case REGION_ALPHA:
                alpha = Math.round(fraction(x, alphaBar.left, alphaBar.right) * 255f);
                break;
            default:
                return;
        }
        updateShaders();
        invalidate();
        if (listener != null) {
            listener.onColorChanged(getColor());
        }
    }

    private static float fraction(float value, float start, float end) {
        return Math.max(0f, Math.min(1f, (value - start) / (end - start)));
    }
}
