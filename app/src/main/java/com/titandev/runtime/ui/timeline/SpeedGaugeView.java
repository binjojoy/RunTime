package com.titandev.runtime.ui.timeline;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.view.View;
import android.view.animation.LinearInterpolator;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.core.content.res.ResourcesCompat;

import com.titandev.runtime.R;

/**
 * Custom Material 3 Expressive live speedometer for UI-02.
 *
 * <p>Renders the authoritative 72dp-equivalent gauge (r=26, 5dp track, 240-degree arc) with
 * a center needle and overlaid tabular speed value. Only real snapshot speed is displayed;
 * unavailable/paused/GPS-lost states render "-- km/h" with the arc empty and needle parked.</p>
 */
public class SpeedGaugeView extends View {

    private final Paint trackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint arcPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint needlePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint hubPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint valuePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint unitPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF arcBounds = new RectF();

    private boolean speedAvailable = false;
    private float targetSpeedKmh = 0f;
    private float displayedSpeedKmh = 0f;
    private static final float SPEED_SMOOTHING_TAU_SEC = 0.22f;
    private static final float SPEED_SETTLE_EPSILON = 0.05f;
    @Nullable
    private ValueAnimator frameTicker;
    private long lastFrameMillis = 0L;
    private boolean hasRenderedOnce = false;

    public SpeedGaugeView(Context context) {
        this(context, null);
    }

    public SpeedGaugeView(Context context, @Nullable AttributeSet attrs) {
        this(context, attrs, 0);
    }

    public SpeedGaugeView(Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init();
    }

    private void init() {
        trackPaint.setStyle(Paint.Style.STROKE);
        trackPaint.setStrokeCap(Paint.Cap.ROUND);
        trackPaint.setColor(ContextCompat.getColor(getContext(), R.color.rt_track_muted));

        arcPaint.setStyle(Paint.Style.STROKE);
        arcPaint.setStrokeCap(Paint.Cap.ROUND);
        arcPaint.setColor(ContextCompat.getColor(getContext(), R.color.rt_primary));

        needlePaint.setStyle(Paint.Style.STROKE);
        needlePaint.setStrokeCap(Paint.Cap.ROUND);
        needlePaint.setColor(ContextCompat.getColor(getContext(), R.color.rt_error_text));

        hubPaint.setStyle(Paint.Style.FILL);
        hubPaint.setColor(ContextCompat.getColor(getContext(), R.color.rt_on_surface));

        valuePaint.setColor(ContextCompat.getColor(getContext(), R.color.rt_on_surface));
        valuePaint.setTextAlign(Paint.Align.CENTER);
        valuePaint.setTypeface(loadFont(R.font.ibm_plex_sans_medium, Typeface.DEFAULT_BOLD));
        valuePaint.setFontFeatureSettings("tnum");

        unitPaint.setColor(ContextCompat.getColor(getContext(), R.color.rt_on_surface_variant));
        unitPaint.setTextAlign(Paint.Align.CENTER);
        unitPaint.setTypeface(loadFont(R.font.dm_sans_medium, Typeface.DEFAULT));
    }

    @NonNull
    private Typeface loadFont(int fontRes, @NonNull Typeface fallback) {
        try {
            Typeface typeface = ResourcesCompat.getFont(getContext(), fontRes);
            return typeface != null ? typeface : fallback;
        } catch (RuntimeException e) {
            return fallback;
        }
    }

    /**
     * Applies a real speed snapshot. Passing available=false parks the gauge at "-- km/h" and
     * never shows a stale speed as current.
     */
    public void setSpeed(boolean available, double speedKmh) {
        float target = available && Double.isFinite(speedKmh) && speedKmh >= 0.0
                ? (float) Math.max(0.0, Math.min(SpeedGaugeMath.MAX_DISPLAY_KMH, speedKmh))
                : 0f;
        boolean availabilityChanged = available != speedAvailable;
        boolean targetChanged = Math.abs(target - targetSpeedKmh) > 0.05f;
        speedAvailable = available;
        targetSpeedKmh = target;
        hasRenderedOnce = true;
        if (!available) {
            // Unavailable/GPS-lost states show "--" with an empty arc immediately.
            stopFrameTicker();
            if (availabilityChanged || displayedSpeedKmh != 0f) {
                displayedSpeedKmh = 0f;
                invalidate();
            }
            return;
        }
        if (!availabilityChanged && !targetChanged && frameTicker != null) {
            return;
        }
        if (Math.abs(target - displayedSpeedKmh) <= SPEED_SETTLE_EPSILON) {
            stopFrameTicker();
            if (displayedSpeedKmh != target) {
                displayedSpeedKmh = target;
            }
            invalidate();
            return;
        }
        ensureFrameTicker();
        invalidate();
    }

    private void ensureFrameTicker() {
        if (frameTicker != null) {
            // Retarget the running smoother; never cancel/restart and freeze mid-move.
            return;
        }
        lastFrameMillis = 0L;
        ValueAnimator ticker = ValueAnimator.ofFloat(0f, 1f);
        ticker.setDuration(1000L);
        ticker.setRepeatCount(ValueAnimator.INFINITE);
        ticker.setInterpolator(new LinearInterpolator());
        ticker.addUpdateListener(animation -> onFrame());
        ticker.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                if (frameTicker == animation) {
                    frameTicker = null;
                }
            }

            @Override
            public void onAnimationCancel(Animator animation) {
                if (frameTicker == animation) {
                    frameTicker = null;
                }
            }
        });
        frameTicker = ticker;
        ticker.start();
    }

    private void onFrame() {
        if (!speedAvailable) {
            stopFrameTicker();
            if (displayedSpeedKmh != 0f) {
                displayedSpeedKmh = 0f;
                invalidate();
            }
            return;
        }
        long now = SystemClock.uptimeMillis();
        if (lastFrameMillis == 0L) {
            lastFrameMillis = now;
            return;
        }
        float dt = Math.max(0f, (now - lastFrameMillis) / 1000f);
        lastFrameMillis = now;
        float next = SpeedGaugeMath.smoothApproach(
                displayedSpeedKmh, targetSpeedKmh, dt, SPEED_SMOOTHING_TAU_SEC);
        if (Math.abs(targetSpeedKmh - next) <= SPEED_SETTLE_EPSILON) {
            displayedSpeedKmh = targetSpeedKmh;
            invalidate();
            stopFrameTicker();
            return;
        }
        displayedSpeedKmh = next;
        invalidate();
    }

    private void stopFrameTicker() {
        ValueAnimator ticker = frameTicker;
        frameTicker = null;
        lastFrameMillis = 0L;
        if (ticker != null) {
            ticker.cancel();
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        stopFrameTicker();
        super.onDetachedFromWindow();
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int defaultSize = (int) (76f * getResources().getDisplayMetrics().density + 0.5f);
        int width = resolveSize(defaultSize, widthMeasureSpec);
        int height = resolveSize(defaultSize, heightMeasureSpec);
        int size = Math.min(width, height);
        setMeasuredDimension(size, size);
    }

    @Override
    protected void onDraw(@NonNull Canvas canvas) {
        super.onDraw(canvas);
        float size = Math.min(getWidth(), getHeight());
        if (size <= 0f) {
            return;
        }
        float center = size / 2f;
        float scale = size / 72f;
        float radius = 26f * scale;
        float stroke = 5f * scale;

        trackPaint.setStrokeWidth(stroke);
        arcPaint.setStrokeWidth(stroke);
        needlePaint.setStrokeWidth(2.2f * scale);

        arcBounds.set(center - radius, center - radius, center + radius, center + radius);
        // Matches SVG transform="rotate(150 36 36)" with a 240-degree 108.91/163.36 dash.
        canvas.drawArc(arcBounds, 150f, 240f, false, trackPaint);

        double speedForGauge = speedAvailable ? displayedSpeedKmh : 0.0;
        if (speedAvailable && speedForGauge > 0.0) {
            float sweep = (float) (240.0 * SpeedGaugeMath.clampSpeed(speedForGauge)
                    / SpeedGaugeMath.MAX_DISPLAY_KMH);
            canvas.drawArc(arcBounds, 150f, sweep, false, arcPaint);
        }

        double needleDeg = SpeedGaugeMath.needleAngleDeg(speedForGauge);
        double canvasRad = Math.toRadians(-90.0 + needleDeg);
        float needleLength = 21f * scale; // 36 -> 15 in the 72 viewBox
        float endX = center + (float) (Math.cos(canvasRad) * needleLength);
        float endY = center + (float) (Math.sin(canvasRad) * needleLength);
        canvas.drawLine(center, center, endX, endY, needlePaint);
        canvas.drawCircle(center, center, 3.2f * scale, hubPaint);

        float density = getResources().getDisplayMetrics().scaledDensity;
        float valuePx = 13f * density;
        float unitPx = 9f * density;
        valuePaint.setTextSize(valuePx);
        unitPaint.setTextSize(unitPx);

        Paint.FontMetrics valueMetrics = valuePaint.getFontMetrics();
        Paint.FontMetrics unitMetrics = unitPaint.getFontMetrics();
        float valueHeight = valueMetrics.descent - valueMetrics.ascent;
        float unitHeight = unitMetrics.descent - unitMetrics.ascent;
        float bottomPadding = 8f * getResources().getDisplayMetrics().density;
        float unitBaseline = size - bottomPadding - unitMetrics.descent;
        float valueBaseline = unitBaseline - unitHeight + valueMetrics.descent;
        // Optical nudge so the two compact lines sit centered like the HTML overlay.
        if (valueBaseline - valueHeight < 0f) {
            valueBaseline += valueHeight;
            unitBaseline += valueHeight;
        }

        String value = SpeedGaugeMath.valueText(speedAvailable, displayedSpeedKmh);
        canvas.drawText(value, center, valueBaseline, valuePaint);
        canvas.drawText("km/h", center, unitBaseline, unitPaint);
    }
}
