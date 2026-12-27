package com.titandev.runtime.ui.timeline;

import android.content.Context;
import android.util.AttributeSet;
import android.widget.ScrollView;

import androidx.annotation.Nullable;

/**
 * Vertically scrollable alert stack viewport with a bounded height. It measures as
 * wrap_content up to the configured maximum, then scrolls internally so a long alert queue never
 * covers or pushes the timeline off screen.
 */
public class AlertStackScrollView extends ScrollView {

    private int maxHeight = Integer.MAX_VALUE;

    public AlertStackScrollView(Context context) {
        super(context);
    }

    public AlertStackScrollView(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
    }

    public AlertStackScrollView(Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
    }

    public void setMaxHeight(int maxHeightPx) {
        int safe = Math.max(0, maxHeightPx);
        if (safe != maxHeight) {
            maxHeight = safe;
            requestLayout();
        }
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int mode = MeasureSpec.getMode(heightMeasureSpec);
        if (mode == MeasureSpec.UNSPECIFIED || mode == MeasureSpec.AT_MOST) {
            int limit = maxHeight;
            if (mode == MeasureSpec.AT_MOST) {
                limit = Math.min(limit, MeasureSpec.getSize(heightMeasureSpec));
            }
            if (limit != Integer.MAX_VALUE) {
                heightMeasureSpec = MeasureSpec.makeMeasureSpec(limit, MeasureSpec.AT_MOST);
            }
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec);
    }
}
