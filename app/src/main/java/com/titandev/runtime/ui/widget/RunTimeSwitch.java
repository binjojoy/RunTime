package com.titandev.runtime.ui.widget;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.animation.PathInterpolator;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.core.view.ViewCompat;

import com.titandev.runtime.R;

/**
 * RunTime Sage switch (48x48dp touch target, 48x28dp visual track, 20dp thumb) matching the
 * final UI contract. Draws its own track/thumb, animates only on user state changes with the
 * shared 140ms cubic-bezier(0.22, 1, 0.36, 1) curve, and exposes real switch semantics to
 * accessibility services.
 */
public class RunTimeSwitch extends View {

    public interface OnCheckedChangeListener {
        void onCheckedChanged(@NonNull RunTimeSwitch view, boolean isChecked);
    }

    private static final long STATE_CHANGE_MS = 140L;

    private final Paint trackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint thumbPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF trackRect = new RectF();
    private final float trackWidth;
    private final float trackHeight;
    private final float thumbRadius;
    private final float thumbInset;
    private final int trackOnColor;
    private final int trackOffColor;
    private final int thumbOnColor;
    private final int thumbOffColor;
    private final PathInterpolator interpolator =
            new PathInterpolator(0.22f, 1f, 0.36f, 1f);

    private boolean checked = false;
    private float thumbFraction = 0f;
    @Nullable
    private ValueAnimator animator;
    @Nullable
    private OnCheckedChangeListener listener;

    public RunTimeSwitch(@NonNull Context context) {
        this(context, null);
    }

    public RunTimeSwitch(@NonNull Context context, @Nullable AttributeSet attrs) {
        this(context, attrs, 0);
    }

    public RunTimeSwitch(@NonNull Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        float density = getResources().getDisplayMetrics().density;
        trackWidth = 48f * density;
        trackHeight = 28f * density;
        thumbRadius = 10f * density;
        thumbInset = 4f * density;
        trackOnColor = ContextCompat.getColor(context, R.color.rt_primary);
        trackOffColor = ContextCompat.getColor(context, R.color.rt_outline_variant);
        thumbOnColor = ContextCompat.getColor(context, R.color.rt_on_primary);
        thumbOffColor = ContextCompat.getColor(context, R.color.rt_surface);
        setClickable(true);
        setFocusable(true);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
        super.setOnClickListener(v -> toggle());
        updateStateDescription();
    }

    public void setOnCheckedChangeListener(@Nullable OnCheckedChangeListener listener) {
        this.listener = listener;
    }

    public boolean isChecked() {
        return checked;
    }

    /**
     * Programmatic state update. Does not notify the listener, so callers can safely sync UI to
     * persisted preference state.
     */
    public void setChecked(boolean checked) {
        if (this.checked == checked) {
            thumbFraction = checked ? 1f : 0f;
            invalidate();
            updateStateDescription();
            return;
        }
        this.checked = checked;
        animateTo(checked ? 1f : 0f);
        updateStateDescription();
        sendAccessibilityEvent(android.view.accessibility.AccessibilityEvent.TYPE_VIEW_SELECTED);
    }

    public void toggle() {
        checked = !checked;
        animateTo(checked ? 1f : 0f);
        updateStateDescription();
        if (listener != null) {
            listener.onCheckedChanged(this, checked);
        }
    }

    private void updateStateDescription() {
        ViewCompat.setStateDescription(this,
                getContext().getString(checked ? R.string.settings_switch_on : R.string.settings_switch_off));
    }

    private void animateTo(float target) {
        if (animator != null) {
            animator.cancel();
        }
        if (!isLaidOut() || getWindowVisibility() != VISIBLE) {
            thumbFraction = target;
            invalidate();
            return;
        }
        animator = ValueAnimator.ofFloat(thumbFraction, target);
        animator.setDuration(STATE_CHANGE_MS);
        animator.setInterpolator(interpolator);
        animator.addUpdateListener(animation -> {
            thumbFraction = (float) animation.getAnimatedValue();
            invalidate();
        });
        animator.start();
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int desiredWidth = Math.round(trackWidth);
        int desiredHeight = Math.round(48f * getResources().getDisplayMetrics().density);
        setMeasuredDimension(
                resolveSize(desiredWidth, widthMeasureSpec),
                resolveSize(desiredHeight, heightMeasureSpec));
    }

    @Override
    protected void onDraw(@NonNull Canvas canvas) {
        super.onDraw(canvas);
        float left = (getWidth() - trackWidth) / 2f;
        float top = (getHeight() - trackHeight) / 2f;
        trackRect.set(left, top, left + trackWidth, top + trackHeight);
        float radius = trackHeight / 2f;

        trackPaint.setColor(blendColor(trackOffColor, trackOnColor, thumbFraction));
        canvas.drawRoundRect(trackRect, radius, radius, trackPaint);

        float travelStart = left + thumbInset + thumbRadius;
        float travelEnd = left + trackWidth - thumbInset - thumbRadius;
        float centerX = travelStart + (travelEnd - travelStart) * thumbFraction;
        float centerY = top + trackHeight / 2f;
        thumbPaint.setColor(blendColor(thumbOffColor, thumbOnColor, thumbFraction));
        canvas.drawCircle(centerX, centerY, thumbRadius, thumbPaint);
    }

    private static int blendColor(int from, int to, float fraction) {
        float clamped = Math.max(0f, Math.min(1f, fraction));
        int a = Math.round(android.graphics.Color.alpha(from)
                + (android.graphics.Color.alpha(to) - android.graphics.Color.alpha(from)) * clamped);
        int r = Math.round(android.graphics.Color.red(from)
                + (android.graphics.Color.red(to) - android.graphics.Color.red(from)) * clamped);
        int g = Math.round(android.graphics.Color.green(from)
                + (android.graphics.Color.green(to) - android.graphics.Color.green(from)) * clamped);
        int b = Math.round(android.graphics.Color.blue(from)
                + (android.graphics.Color.blue(to) - android.graphics.Color.blue(from)) * clamped);
        return android.graphics.Color.argb(a, r, g, b);
    }

    @Override
    public void onInitializeAccessibilityNodeInfo(@NonNull AccessibilityNodeInfo info) {
        super.onInitializeAccessibilityNodeInfo(info);
        info.setClassName("android.widget.Switch");
        info.setCheckable(true);
        info.setChecked(checked);
    }

    @Override
    protected void onDetachedFromWindow() {
        if (animator != null) {
            animator.cancel();
            animator = null;
        }
        super.onDetachedFromWindow();
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        thumbFraction = checked ? 1f : 0f;
        invalidate();
    }
}