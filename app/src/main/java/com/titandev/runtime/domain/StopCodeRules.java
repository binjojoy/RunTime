package com.titandev.runtime.domain;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.Locale;

/**
 * Canonical stop-code rules at the domain boundary.
 *
 * <p>Only {@link StopType#STAND} and {@link StopType#MAJOR_HUB} may carry a stop code.
 * {@link StopType#PASSING_STOP} always stores {@code null}. Non-blank codes are trimmed and
 * upper-cased so equivalent inputs cannot bypass the rule through casing/whitespace.</p>
 */
public final class StopCodeRules {

    private StopCodeRules() {
    }

    public static boolean canHaveCode(@Nullable StopType stopType) {
        return stopType == StopType.STAND || stopType == StopType.MAJOR_HUB;
    }

    @Nullable
    public static String normalizeCode(@Nullable String stopCode, @Nullable StopType stopType) {
        if (!canHaveCode(stopType) || stopCode == null) {
            return null;
        }
        String trimmed = stopCode.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        return trimmed.toUpperCase(Locale.ROOT);
    }

    public static boolean isCodeAllowed(@Nullable String stopCode, @Nullable StopType stopType) {
        return stopCode == null || canHaveCode(stopType);
    }
}
