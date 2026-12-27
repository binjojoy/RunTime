package com.titandev.runtime.ui.timeline;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.util.AttributeSet;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;

import com.titandev.runtime.R;

/**
 * Vertical 4dp timeline rail that can draw a continuous green (primary) segment up to the live
 * bus marker and a muted segment after it. The activity updates the fill fraction every animation
 * frame so the green rail ends exactly at the bus marker instead of running ahead to the next stop.
 */
public class TimelineRailView extends View {

    private final Paint mutedPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint primaryPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float railWidthPx;

    private float staticFill = 0f;
    private float currentFill = 0f;
    private boolean transparent = false;
    private boolean clipActive = false;

    public TimelineRailView(Context context) {
        this(context, null);
    }

    public TimelineRailView(Context context, @Nullable AttributeSet attrs) {
        this(context, attrs, 0);
    }

    public TimelineRailView(Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        mutedPaint.setColor(ContextCompat.getColor(context, R.color.rt_track_muted));
        primaryPaint.setColor(ContextCompat.getColor(context, R.color.rt_primary));
        railWidthPx = 4f * context.getResources().getDisplayMetrics().density;
    }

    public void setTrackTransparent(boolean transparent) {
        if (this.transparent == transparent) {
            return;
        }
        this.transparent = transparent;
        // A recycled holder must never inherit a clip from the row it previously showed.
        clipActive = false;
        if (!transparent) {
            setFillFractionInternal(staticFill);
        }
        invalidate();
    }

    public boolean isTrackTransparent() {
        return transparent;
    }

    /**
     * Sets the fill used when no live marker clip is active. When {@code preserveCurrent} is
     * true (a live marker currently clips the rail), the visible fill is left untouched to avoid
     * a one-frame green flash while rows rebind.
     */
    public void setStaticFill(float fill, boolean preserveCurrent) {
        staticFill = clamp(fill);
        if (!preserveCurrent || !clipActive) {
            clipActive = false;
            setFillFractionInternal(staticFill);
        }
    }

    /** Applies a live bus-marker clip fraction; marked as a clip so a rebind can preserve it. */
    public void setClipFraction(float fill) {
        clipActive = true;
        setFillFractionInternal(fill);
    }

    private void setFillFractionInternal(float fill) {
        float clamped = clamp(fill);
        if (Math.abs(clamped - currentFill) < 0.0005f) {
            return;
        }
        currentFill = clamped;
        invalidate();
    }

    public void resetToStatic() {
        clipActive = false;
        setFillFractionInternal(staticFill);
    }

    private static float clamp(float value) {
        if (!Float.isFinite(value)) {
            return 0f;
        }
        return Math.max(0f, Math.min(1f, value));
    }

    @Override
    protected void onDraw(@NonNull Canvas canvas) {
        super.onDraw(canvas);
        int height = getHeight();
        int width = getWidth();
        if (transparent || height <= 0 || width <= 0) {
            return;
        }
        float half = Math.min(railWidthPx, width) / 2f;
        float centerX = width / 2f;
        float left = centerX - half;
        float right = centerX + half;
        canvas.drawRect(left, 0f, right, height, mutedPaint);
        float fillY = height * currentFill;
        if (fillY > 0f) {
            canvas.drawRect(left, 0f, right, fillY, primaryPaint);
        }
    }
}
