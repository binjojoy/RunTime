package com.titandev.runtime.ui.history;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Typeface;
import android.util.AttributeSet;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.core.content.res.ResourcesCompat;

import com.titandev.runtime.R;
import com.titandev.runtime.domain.SpeedProfileBuilder;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Telemetry-backed speed profile chart matching the Journey Summary design tokens. It plots only
 * the accepted stored telemetry samples supplied by {@link SpeedProfileBuilder}; it never
 * interpolates, smooths, extends or synthesizes points. When no valid profile exists the view
 * draws nothing and callers show an unavailable message.
 */
public class SpeedProfileView extends View {

    private static final float VIEW_WIDTH = 340f;
    private static final float VIEW_HEIGHT = 120f;
    private static final float AXIS_LEFT = 28f;
    private static final float AXIS_RIGHT = 332f;
    private static final float AXIS_TOP = 14f;
    private static final float AXIS_MIDDLE = 54f;
    private static final float AXIS_BOTTOM = 94f;
    private static final float LABEL_START_X = 36f;
    private static final float LABEL_END_X = 324f;

    /** One categorical stop marker rendered below the chart. */
    public static final class StopMarker {
        public final String label;
        public final boolean highlighted;

        public StopMarker(@NonNull String label, boolean highlighted) {
            this.label = label;
            this.highlighted = highlighted;
        }
    }

    private final Paint gridPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint baselinePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint linePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pointPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint axisLabelPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint stopLabelPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint stopHighlightPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private final List<SpeedProfileBuilder.Point> points = new ArrayList<>();
    private final List<StopMarker> stopMarkers = new ArrayList<>();
    private boolean hasProfile = false;

    public SpeedProfileView(@NonNull Context context) {
        super(context);
        init(context);
    }

    public SpeedProfileView(@NonNull Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        init(context);
    }

    public SpeedProfileView(
            @NonNull Context context,
            @Nullable AttributeSet attrs,
            int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init(context);
    }

    private void init(@NonNull Context context) {
        int track = ContextCompat.getColor(context, R.color.rt_track_muted);
        int variant = ContextCompat.getColor(context, R.color.rt_on_surface_variant);

        gridPaint.setStyle(Paint.Style.STROKE);
        gridPaint.setStrokeWidth(1f);
        gridPaint.setColor(track);
        gridPaint.setPathEffect(new DashPathEffect(new float[]{3f, 3f}, 0f));

        baselinePaint.setStyle(Paint.Style.STROKE);
        baselinePaint.setStrokeWidth(1f);
        baselinePaint.setColor(track);
        baselinePaint.setPathEffect(null);

        linePaint.setStyle(Paint.Style.STROKE);
        linePaint.setStrokeWidth(2f);
        linePaint.setStrokeCap(Paint.Cap.ROUND);
        linePaint.setStrokeJoin(Paint.Join.ROUND);
        linePaint.setColor(ContextCompat.getColor(context, R.color.rt_primary));
        linePaint.setPathEffect(null);

        pointPaint.setStyle(Paint.Style.FILL);
        pointPaint.setColor(ContextCompat.getColor(context, R.color.rt_error));

        Typeface regular = ResourcesCompat.getFont(context, R.font.ibm_plex_sans_regular);
        Typeface medium = ResourcesCompat.getFont(context, R.font.ibm_plex_sans_medium);

        axisLabelPaint.setColor(variant);
        axisLabelPaint.setTextSize(10f);
        if (regular != null) {
            axisLabelPaint.setTypeface(regular);
        }

        stopLabelPaint.setColor(variant);
        stopLabelPaint.setTextSize(11f);
        stopLabelPaint.setTextAlign(Paint.Align.CENTER);
        if (regular != null) {
            stopLabelPaint.setTypeface(regular);
        }

        stopHighlightPaint.setColor(ContextCompat.getColor(context, R.color.rt_error_text));
        stopHighlightPaint.setTextSize(11f);
        stopHighlightPaint.setTextAlign(Paint.Align.CENTER);
        if (medium != null) {
            stopHighlightPaint.setTypeface(medium);
        }
    }

    /**
     * Supply an accepted profile. Empty or unavailable profiles clear the chart.
     */
    public void setProfile(@Nullable SpeedProfileBuilder.Profile profile) {
        setProfile(profile, null);
    }

    /**
     * Supply an accepted profile and the categorical stop markers for the x-axis.
     */
    public void setProfile(@Nullable SpeedProfileBuilder.Profile profile,
                           @Nullable List<StopMarker> markers) {
        points.clear();
        stopMarkers.clear();
        hasProfile = false;
        if (profile != null && profile.isAvailable()) {
            points.addAll(profile.points);
            hasProfile = !points.isEmpty();
            if (markers != null) {
                for (StopMarker marker : markers) {
                    if (marker != null && marker.label != null && !marker.label.trim().isEmpty()) {
                        stopMarkers.add(marker);
                    }
                }
            }
            setContentDescription(getContext().getString(
                    R.string.history_detail_speed_profile_content_desc, points.size()));
        } else {
            setContentDescription(getContext().getString(
                    R.string.history_detail_speed_profile_empty));
        }
        requestLayout();
        invalidate();
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int widthMode = MeasureSpec.getMode(widthMeasureSpec);
        int widthSize = MeasureSpec.getSize(widthMeasureSpec);
        int width;
        if (widthMode == MeasureSpec.UNSPECIFIED) {
            width = Math.round(dp(VIEW_WIDTH));
        } else {
            width = widthSize;
        }
        int desiredHeight = Math.max(1, Math.round(width * VIEW_HEIGHT / VIEW_WIDTH));
        int height = resolveSize(desiredHeight, heightMeasureSpec);
        setMeasuredDimension(width, height);
    }

    @Override
    protected void onDraw(@NonNull Canvas canvas) {
        super.onDraw(canvas);
        if (!hasProfile || points.isEmpty()) {
            return;
        }
        float scale = Math.min(getWidth() / VIEW_WIDTH, getHeight() / VIEW_HEIGHT);
        if (scale <= 0f) {
            return;
        }
        float offsetX = (getWidth() - VIEW_WIDTH * scale) / 2f;
        float offsetY = (getHeight() - VIEW_HEIGHT * scale) / 2f;

        double maxSpeed = 0.0;
        for (SpeedProfileBuilder.Point point : points) {
            if (Double.isFinite(point.speedKmh) && point.speedKmh > maxSpeed) {
                maxSpeed = point.speedKmh;
            }
        }
        double axisMax = Math.max(60.0, Math.ceil(maxSpeed / 30.0) * 30.0);
        if (!Double.isFinite(axisMax) || axisMax <= 0.0) {
            return;
        }

        canvas.save();
        canvas.translate(offsetX, offsetY);
        canvas.scale(scale, scale);

        // Horizontal grid: top and middle dashed, zero baseline solid.
        canvas.drawLine(AXIS_LEFT, AXIS_TOP, AXIS_RIGHT, AXIS_TOP, gridPaint);
        canvas.drawLine(AXIS_LEFT, AXIS_MIDDLE, AXIS_RIGHT, AXIS_MIDDLE, gridPaint);
        canvas.drawLine(AXIS_LEFT, AXIS_BOTTOM, AXIS_RIGHT, AXIS_BOTTOM, baselinePaint);

        // Speed axis labels matching the design's 60 / 30 / 0 column.
        axisLabelPaint.setTextAlign(Paint.Align.LEFT);
        canvas.drawText(formatAxis(axisMax), 0f, 18f, axisLabelPaint);
        canvas.drawText(formatAxis(axisMax / 2.0), 0f, 58f, axisLabelPaint);
        canvas.drawText("0", 6f, 98f, axisLabelPaint);

        // Plot only accepted samples in stored route-progress order.
        Path line = new Path();
        SpeedProfileBuilder.Point minPoint = null;
        float minX = 0f;
        float minY = 0f;
        for (int i = 0; i < points.size(); i++) {
            SpeedProfileBuilder.Point point = points.get(i);
            float x = AXIS_LEFT + (AXIS_RIGHT - AXIS_LEFT) * (float) clamp01(point.progressFraction);
            double clampedSpeed = Math.max(0.0, Math.min(axisMax, point.speedKmh));
            float y = AXIS_BOTTOM
                    - (AXIS_BOTTOM - AXIS_TOP) * (float) (clampedSpeed / axisMax);
            if (i == 0) {
                line.moveTo(x, y);
            } else {
                line.lineTo(x, y);
            }
            if (minPoint == null || point.speedKmh < minPoint.speedKmh) {
                minPoint = point;
                minX = x;
                minY = y;
            }
        }
        canvas.drawPath(line, linePaint);

        // Mark the slowest accepted sample in the error tone used by the design.
        if (minPoint != null) {
            canvas.drawCircle(minX, minY, 4f, pointPaint);
        }

        // Categorical stop-code markers along the x-axis.
        drawStopLabels(canvas);

        canvas.restore();
    }

    private void drawStopLabels(@NonNull Canvas canvas) {
        int count = stopMarkers.size();
        if (count == 0) {
            return;
        }
        for (int i = 0; i < count; i++) {
            StopMarker marker = stopMarkers.get(i);
            float x = count == 1
                    ? (LABEL_START_X + LABEL_END_X) / 2f
                    : LABEL_START_X + (LABEL_END_X - LABEL_START_X) * i / (count - 1f);
            Paint paint = marker.highlighted ? stopHighlightPaint : stopLabelPaint;
            canvas.drawText(marker.label, x, 114f, paint);
        }
    }

    @NonNull
    private static String formatAxis(double value) {
        if (Math.abs(value - Math.rint(value)) < 0.05) {
            return String.format(Locale.US, "%.0f", value);
        }
        return String.format(Locale.US, "%.1f", value);
    }

    private static double clamp01(double value) {
        if (!Double.isFinite(value)) {
            return 0.0;
        }
        return Math.max(0.0, Math.min(1.0, value));
    }

    private float dp(float value) {
        return value * getResources().getDisplayMetrics().density;
    }
}
