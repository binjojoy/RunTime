package com.titandev.runtime.domain;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.Locale;

/**
 * Pure-Java local profile identity rules: sanitizes the on-device display name and derives
 * avatar initials without any account, network or external image dependency.
 */
public final class ProfileIdentity {

    public static final String DEFAULT_DISPLAY_NAME = "Your RunTime";
    public static final int MAX_DISPLAY_NAME_LENGTH = 32;

    private ProfileIdentity() {
    }

    /**
     * Returns a non-empty, trimmed, single-spaced display name capped at the approved maximum
     * length. Blank or null input falls back to {@link #DEFAULT_DISPLAY_NAME}.
     */
    @NonNull
    public static String normalizeDisplayName(@Nullable String raw) {
        if (raw == null) {
            return DEFAULT_DISPLAY_NAME;
        }
        String collapsed = raw.trim().replaceAll("\\s+", " ");
        if (collapsed.isEmpty()) {
            return DEFAULT_DISPLAY_NAME;
        }
        String truncated = truncateCodePoints(collapsed, MAX_DISPLAY_NAME_LENGTH).trim();
        return truncated.isEmpty() ? DEFAULT_DISPLAY_NAME : truncated;
    }

    /**
     * True when the stored/entered name resolves to the neutral default name.
     */
    public static boolean isDefaultDisplayName(@Nullable String raw) {
        return DEFAULT_DISPLAY_NAME.equals(normalizeDisplayName(raw));
    }

    /**
     * Derives avatar initials locally from the resolved display name. One word uses its first
     * two characters; multiple words use the first character of the first and last words.
     */
    @NonNull
    public static String getInitials(@Nullable String raw) {
        String display = normalizeDisplayName(raw);
        String[] parts = display.split("\\s+");
        if (parts.length == 0) {
            return initialsOf(DEFAULT_DISPLAY_NAME);
        }
        if (parts.length == 1) {
            String first = firstCodePoints(parts[0], 2);
            return first.isEmpty() ? initialsOf(DEFAULT_DISPLAY_NAME) : first.toUpperCase(Locale.ROOT);
        }
        String firstWord = firstCodePoints(parts[0], 1);
        String lastWord = firstCodePoints(parts[parts.length - 1], 1);
        String combined = firstWord + lastWord;
        if (combined.isEmpty()) {
            return initialsOf(DEFAULT_DISPLAY_NAME);
        }
        return combined.toUpperCase(Locale.ROOT);
    }

    @NonNull
    private static String initialsOf(@NonNull String displayName) {
        String[] parts = displayName.split("\\s+");
        if (parts.length == 0) {
            return "YR";
        }
        if (parts.length == 1) {
            return firstCodePoints(parts[0], 2).toUpperCase(Locale.ROOT);
        }
        return (firstCodePoints(parts[0], 1)
                + firstCodePoints(parts[parts.length - 1], 1)).toUpperCase(Locale.ROOT);
    }

    @NonNull
    private static String truncateCodePoints(@NonNull String value, int maxCodePoints) {
        int count = value.codePointCount(0, value.length());
        if (count <= maxCodePoints) {
            return value;
        }
        int end = value.offsetByCodePoints(0, maxCodePoints);
        return value.substring(0, end);
    }

    @NonNull
    private static String firstCodePoints(@NonNull String value, int maxCodePoints) {
        if (value.isEmpty()) {
            return "";
        }
        int count = value.codePointCount(0, value.length());
        int take = Math.min(count, maxCodePoints);
        return value.substring(0, value.offsetByCodePoints(0, take));
    }
}
