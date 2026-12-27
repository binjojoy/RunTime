package com.titandev.runtime.ui.timeline;

import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.util.AttributeSet;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.ColorInt;
import androidx.annotation.DrawableRes;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;
import androidx.appcompat.content.res.AppCompatResources;
import androidx.core.content.ContextCompat;
import androidx.core.content.res.ResourcesCompat;
import androidx.core.graphics.drawable.DrawableCompat;

import com.titandev.runtime.R;

/**
 * Live-timeline bottom-panel action button with an explicit 4dp icon/text gap.
 * TextView compound drawables can visually detach the icon from the label when the button
 * uses layout_weight; this small horizontal container guarantees the design gap-xs spacing.
 */
public class TimelineActionButton extends LinearLayout {

    private final ImageView iconView;
    private final TextView labelView;
    @DrawableRes
    private int lastIconRes = 0;
    @ColorInt
    private int lastIconTint = 0;
    private int lastLabelColor = 0;

    public TimelineActionButton(Context context) {
        this(context, null);
    }

    public TimelineActionButton(Context context, @Nullable AttributeSet attrs) {
        this(context, attrs, 0);
    }

    public TimelineActionButton(Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        setOrientation(HORIZONTAL);
        setGravity(Gravity.CENTER);
        setClickable(true);
        setFocusable(true);
        float density = context.getResources().getDisplayMetrics().density;

        iconView = new ImageView(context);
        int iconSize = Math.round(18f * density);
        LayoutParams iconLp = new LayoutParams(iconSize, iconSize);
        iconView.setLayoutParams(iconLp);
        iconView.setScaleType(ImageView.ScaleType.FIT_CENTER);
        iconView.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        addView(iconView);

        labelView = new TextView(context);
        LayoutParams labelLp = new LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        labelLp.setMarginStart(Math.round(4f * density));
        labelView.setLayoutParams(labelLp);
        labelView.setSingleLine(true);
        labelView.setMaxLines(1);
        labelView.setIncludeFontPadding(false);
        labelView.setGravity(Gravity.CENTER_VERTICAL);
        labelView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
        try {
            Typeface medium = ResourcesCompat.getFont(context, R.font.dm_sans_medium);
            if (medium != null) {
                labelView.setTypeface(medium);
            }
        } catch (RuntimeException ignored) {
            // Keep the platform default typeface fallback.
        }
        labelView.setTextColor(ContextCompat.getColor(context, R.color.rt_on_surface));
        addView(labelView);
    }

    public void setText(@StringRes int textRes) {
        CharSequence text = getContext().getString(textRes);
        if (textEquals(labelView.getText(), text)) {
            return;
        }
        labelView.setText(text);
        setContentDescription(text);
    }

    public void setText(@Nullable CharSequence text) {
        if (textEquals(labelView.getText(), text)) {
            return;
        }
        labelView.setText(text);
        setContentDescription(text);
    }

    private static boolean textEquals(@Nullable CharSequence a, @Nullable CharSequence b) {
        if (a == b) {
            return true;
        }
        if (a == null || b == null) {
            return false;
        }
        return a.toString().contentEquals(b);
    }

    public void setTextColor(@ColorInt int color) {
        if (lastLabelColor == color) {
            return;
        }
        lastLabelColor = color;
        labelView.setTextColor(color);
    }

    public void setActionBackground(@DrawableRes int backgroundRes) {
        Object tag = getTag();
        if (tag instanceof Integer && ((Integer) tag) == backgroundRes) {
            return;
        }
        setBackgroundResource(backgroundRes);
        setTag(backgroundRes);
    }

    public void setActionIcon(@DrawableRes int iconRes, @ColorInt int tintColor) {
        if (lastIconRes == iconRes && lastIconTint == tintColor) {
            return;
        }
        Drawable icon = AppCompatResources.getDrawable(getContext(), iconRes);
        if (icon == null) {
            return;
        }
        lastIconRes = iconRes;
        lastIconTint = tintColor;
        Drawable wrapped = DrawableCompat.wrap(icon.mutate());
        DrawableCompat.setTint(wrapped, tintColor);
        iconView.setImageDrawable(wrapped);
        iconView.setVisibility(VISIBLE);
    }

    @Override
    public void setEnabled(boolean enabled) {
        super.setEnabled(enabled);
        iconView.setEnabled(enabled);
        labelView.setEnabled(enabled);
    }

    @NonNull
    public CharSequence getText() {
        return labelView.getText();
    }
}
