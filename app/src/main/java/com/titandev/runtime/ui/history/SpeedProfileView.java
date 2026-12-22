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
 * Minimal line chart that plots only the accepted stored telemetry samples supplied by
 * {@link SpeedProfileBuilder}. It never interpolates, smooths, extends or synthesizes points;
 * when no valid profile exists the view draws nothing and callers show an unavailable message.
 */
public class SpeedProfileView extends View {

    private final Paint gridPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint linePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pointPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint labelPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private final List<SpeedProfileBuilder.Point> points = new ArrayList<>();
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
        gridPaint.setStyle(Paint.Style.STROKE);
        gridPaint.setStrokeWidth(dp(1f));
        gridPaint.setColor(ContextCompat.getColor(context, R.color.rt_track_muted));
        gridPaint.setPathEffect(new DashPathEffect(new float[]{dp(4f), dp(4f)}, 0f));

        linePaint.setStyle(Paint.Style.STROKE);
        linePaint.setStrokeWidth(dp(2f));
        linePaint.setStrokeCap(Paint.Cap.ROUND);
        linePaint.setStrokeJoin(Paint.Join.ROUND);
        linePaint.setColor(ContextCompat.getColor(context, R.color.rt_primary));
        linePaint.setPathEffect(null);

        pointPaint.setStyle(Paint.Style.FILL);
        pointPaint.setColor(ContextCompat.getColor(context, R.color.rt_primary));

        labelPaint.setColor(ContextCompat.getColor(context, R.color.rt_on_surface_variant));
        labelPaint.setTextSize(sp(10f));
        Typeface typeface = ResourcesCompat.getFont(context, R.font.ibm_plex_sans_regular);
        if (typeface != null) {
            labelPaint.setTypeface(typeface);
        }
    }

    /**
     * Supply an accepted profile. Empty or unavailable profiles clear the chart.
     */
    public void setProfile(@Nullable SpeedProfileBuilder.Profile profile) {
        points.clear();
        hasProfile = false;
        if (profile != null && profile.isAvailable()) {
            points.addAll(profile.points);
            hasProfile = !points.isEmpty();
            setContentDescription(getContext().getString(
                    R.string.history_detail_speed_profile_content_desc, points.size()));
        } else {
            setContentDescription(getContext().getString(
                    R.string.history_detail_speed_profile_empty));
        }
        invalidate();
    }

    @Override
    protected void onDraw(@NonNull Canvas canvas) {
        super.onDraw(canvas);
        if (!hasProfile || points.isEmpty()) {
            return;
        }
        float left = dp(32f);
        float right = getWidth() - dp(10f);
        float top = dp(12f);
        float bottom = getHeight() - dp(20f);
        if (right <= left || bottom <= top) {
            return;
        }

        double maxSpeed = 0.0;
        for (SpeedProfileBuilder.Point point : points) {
            if (Double.isFinite(point.speedKmh) && point.speedKmh > maxSpeed) {
                maxSpeed = point.speedKmh;
            }
        }
        double maxY = Math.max(60.0, Math.ceil(maxSpeed / 30.0) * 30.0);
        if (!Double.isFinite(maxY) || maxY <= 0.0) {
            return;
        }

        // Horizontal reference lines and labels at 0, half scale and full scale.
        drawGridLine(canvas, left, right, top, bottom, 0.0, maxY, top);
        drawGridLine(canvas, left, right, top, bottom, maxY / 2.0, maxY, top);
        drawGridLine(canvas, left, right, top, bottom, maxY, maxY, top);

        // X-axis progress indicators (0% and 100% of the route progress column).
        float baseline = getHeight() - dp(5f);
        labelPaint.setTextAlign(Paint.Align.LEFT);
        canvas.drawText("0%", left, baseline, labelPaint);
        labelPaint.setTextAlign(Paint.Align.RIGHT);
        canvas.drawText("100%", right, baseline, labelPaint);

        // Plot only the accepted samples in their stored route-progress order.
        Path line = new Path();
        for (int i = 0; i < points.size(); i++) {
            SpeedProfileBuilder.Point point = points.get(i);
            float x = left + (float) ((right - left) * clamp01(point.progressFraction));
            double clampedSpeed = Math.max(0.0, Math.min(maxY, point.speedKmh));
            float y = bottom - (float) ((bottom - top) * (clampedSpeed / maxY));
            if (i == 0) {
                line.moveTo(x, y);
            } else {
                line.lineTo(x, y);
            }
            canvas.drawCircle(x, y, dp(3f), pointPaint);
        }
        canvas.drawPath(line, linePaint);
    }

    private void drawGridLine(
            @NonNull Canvas canvas,
            float left,
            float right,
            float top,
            float bottom,
            double value,
            double maxY,
            float topBound) {
        float y = bottom - (float) ((bottom - topBound) * (value / maxY));
        canvas.drawLine(left, y, right, y, gridPaint);
        labelPaint.setTextAlign(Paint.Align.RIGHT);
        String label = Math.abs(value - Math.rint(value)) < 0.05
                ? String.format(Locale.US, "%.0f", value)
                : String.format(Locale.US, "%.1f", value);
        canvas.drawText(label, left - dp(4f), y + dp(3f), labelPaint);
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

    private float sp(float value) {
        return value * getResources().getDisplayMetrics().scaledDensity;
    }
}
