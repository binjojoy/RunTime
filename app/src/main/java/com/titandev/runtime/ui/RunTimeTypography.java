package com.titandev.runtime.ui;

import android.graphics.Typeface;
import android.util.TypedValue;
import android.widget.TextView;

import androidx.annotation.DrawableRes;
import androidx.annotation.NonNull;
import androidx.core.content.res.ResourcesCompat;
import androidx.core.widget.TextViewCompat;

/**
 * Applies the bundled RunTime typefaces and exact design metrics programmatically so that XML
 * theme text-appearance defaults (letter spacing, line height, synthetic weight) cannot leak into
 * a screen or OEM font fallback cannot substitute a different face.
 */
public final class RunTimeTypography {

    private RunTimeTypography() {
    }

    public static void apply(@NonNull TextView view,
                             @DrawableRes int fontRes,
                             float sizeSp,
                             float lineHeightSp,
                             float letterSpacingEm,
                             boolean tabularNums) {
        Typeface typeface = ResourcesCompat.getFont(view.getContext(), fontRes);
        if (typeface != null) {
            view.setTypeface(typeface, Typeface.NORMAL);
        }
        view.setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp);
        view.setLetterSpacing(letterSpacingEm);
        float scaledDensity = view.getResources().getDisplayMetrics().scaledDensity;
        TextViewCompat.setLineHeight(view, Math.round(lineHeightSp * scaledDensity));
        view.setAllCaps(false);
        view.setFontFeatureSettings(tabularNums ? "tnum" : null);
    }
}
