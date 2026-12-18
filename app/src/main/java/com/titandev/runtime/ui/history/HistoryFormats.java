package com.titandev.runtime.ui.history;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/**
 * Shared local formatting for history rows and the trip detail sheet.
 * All numeric output uses tabular-friendly fixed-width segments where practical.
 */
public final class HistoryFormats {

    private static final DateTimeFormatter DATE_TIME_FORMAT =
            DateTimeFormatter.ofPattern("d MMM yyyy, HH:mm", Locale.getDefault());
    private static final DateTimeFormatter TIME_FORMAT =
            DateTimeFormatter.ofPattern("HH:mm", Locale.getDefault());

    private HistoryFormats() {
    }

    public static String dateTime(long millis) {
        if (millis <= 0L) {
            return "-";
        }
        return Instant.ofEpochMilli(millis)
                .atZone(ZoneId.systemDefault())
                .format(DATE_TIME_FORMAT);
    }

    public static String time(long millis) {
        if (millis <= 0L) {
            return "-";
        }
        return Instant.ofEpochMilli(millis)
                .atZone(ZoneId.systemDefault())
                .format(TIME_FORMAT);
    }

    public static String duration(long totalSec) {
        long safeSec = Math.max(0L, totalSec);
        long hours = safeSec / 3600L;
        long minutes = (safeSec % 3600L) / 60L;
        long seconds = safeSec % 60L;
        if (hours > 0L) {
            return String.format(Locale.getDefault(), "%d h %02d min", hours, minutes);
        }
        if (minutes > 0L) {
            return String.format(Locale.getDefault(), "%d min %02d s", minutes, seconds);
        }
        return String.format(Locale.getDefault(), "%d s", seconds);
    }
}
