package com.titandev.runtime.ui.history;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/**
 * Shared local formatting for history rows and the trip detail sheet.
 * All numeric output uses tabular-friendly fixed-width segments and compact units.
 */
public final class HistoryFormats {

    private static final DateTimeFormatter DAY_MONTH =
            DateTimeFormatter.ofPattern("d MMM", Locale.getDefault());
    private static final DateTimeFormatter DAY_MONTH_YEAR =
            DateTimeFormatter.ofPattern("d MMM yyyy", Locale.getDefault());

    private HistoryFormats() {
    }

    public static String dateTime(long millis) {
        if (millis <= 0L) {
            return "-";
        }
        ZonedDateTime dateTime = Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault());
        return dateLabel(dateTime.toLocalDate()) + ", " + formatClock(dateTime);
    }

    public static String time(long millis) {
        if (millis <= 0L) {
            return "-";
        }
        return formatClock(Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()));
    }

    public static String timeRange(long startMillis, long endMillis) {
        if (startMillis <= 0L && endMillis <= 0L) {
            return "-";
        }
        if (startMillis <= 0L) {
            return dateTime(endMillis);
        }
        if (endMillis <= 0L) {
            return dateTime(startMillis);
        }
        ZonedDateTime start = Instant.ofEpochMilli(startMillis).atZone(ZoneId.systemDefault());
        ZonedDateTime end = Instant.ofEpochMilli(endMillis).atZone(ZoneId.systemDefault());
        if (start.toLocalDate().equals(end.toLocalDate())) {
            return dateLabel(start.toLocalDate()) + ", "
                    + formatClock(start) + " \u2013 " + formatClock(end);
        }
        return dateLabel(start.toLocalDate()) + ", " + formatClock(start)
                + " \u2013 " + dateLabel(end.toLocalDate()) + ", " + formatClock(end);
    }

    /**
     * Compact human duration: 42s, 9m, 9m 20s, 1h 20m.
     */
    public static String duration(long totalSec) {
        long safeSec = Math.max(0L, totalSec);
        if (safeSec < 60L) {
            return String.format(Locale.US, "%ds", safeSec);
        }
        long hours = safeSec / 3600L;
        long minutes = (safeSec % 3600L) / 60L;
        long seconds = safeSec % 60L;
        if (hours > 0L) {
            return String.format(Locale.US, "%dh %02dm", hours, minutes);
        }
        if (seconds > 0L) {
            return String.format(Locale.US, "%dm %02ds", minutes, seconds);
        }
        return String.format(Locale.US, "%dm", minutes);
    }

    private static String dateLabel(LocalDate date) {
        LocalDate today = LocalDate.now();
        if (date.equals(today)) {
            return "Today";
        }
        if (date.equals(today.minusDays(1))) {
            return "Yesterday";
        }
        if (date.getYear() == today.getYear()) {
            return DAY_MONTH.format(date);
        }
        return DAY_MONTH_YEAR.format(date);
    }

    private static String formatClock(ZonedDateTime dateTime) {
        int hour = dateTime.getHour();
        int hour12 = hour % 12;
        if (hour12 == 0) {
            hour12 = 12;
        }
        return String.format(
                Locale.US,
                "%d:%02d %s",
                hour12,
                dateTime.getMinute(),
                hour < 12 ? "am" : "pm");
    }
}
