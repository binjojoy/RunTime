package com.titandev.runtime.ui.history;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.TextStyle;
import java.time.temporal.WeekFields;
import java.util.Locale;

/**
 * Shared local formatting for history rows and the trip detail sheet.
 *
 * <p>Date labels use the device local time zone: {@code Today}, {@code Yesterday}, the weekday
 * name when the date falls in the current or previous calendar week (locale week fields), and
 * otherwise {@code MMM dd}. Numeric output uses tabular-friendly fixed-width segments and compact
 * units.</p>
 */
public final class HistoryFormats {

    private HistoryFormats() {
    }

    public static String dateTime(long millis) {
        return dateTime(millis, ZoneId.systemDefault(), LocalDate.now(), Locale.getDefault());
    }

    @NonNull
    public static String dateTime(
            long millis,
            @NonNull ZoneId zone,
            @NonNull LocalDate today,
            @NonNull Locale locale) {
        if (millis <= 0L) {
            return "-";
        }
        ZonedDateTime dateTime = Instant.ofEpochMilli(millis).atZone(zone);
        return dateLabel(dateTime.toLocalDate(), today, locale) + ", " + formatClock(dateTime);
    }

    public static String time(long millis) {
        if (millis <= 0L) {
            return "-";
        }
        return formatClock(Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()));
    }

    public static String timeRange(long startMillis, long endMillis) {
        return timeRange(
                startMillis,
                endMillis,
                ZoneId.systemDefault(),
                LocalDate.now(),
                Locale.getDefault());
    }

    @NonNull
    public static String timeRange(
            long startMillis,
            long endMillis,
            @NonNull ZoneId zone,
            @NonNull LocalDate today,
            @NonNull Locale locale) {
        if (startMillis <= 0L && endMillis <= 0L) {
            return "-";
        }
        if (startMillis <= 0L) {
            return dateTime(endMillis, zone, today, locale);
        }
        if (endMillis <= 0L) {
            return dateTime(startMillis, zone, today, locale);
        }
        ZonedDateTime start = Instant.ofEpochMilli(startMillis).atZone(zone);
        ZonedDateTime end = Instant.ofEpochMilli(endMillis).atZone(zone);
        if (start.toLocalDate().equals(end.toLocalDate())) {
            return dateLabel(start.toLocalDate(), today, locale) + ", "
                    + formatClock(start) + " \u2013 " + formatClock(end);
        }
        return dateLabel(start.toLocalDate(), today, locale) + ", " + formatClock(start)
                + " \u2013 " + dateLabel(end.toLocalDate(), today, locale) + ", "
                + formatClock(end);
    }

    /**
     * Date-only label for a timestamp in the supplied zone and locale.
     */
    @NonNull
    public static String dateLabel(
            long millis,
            @NonNull ZoneId zone,
            @NonNull LocalDate today,
            @NonNull Locale locale) {
        if (millis <= 0L) {
            return "-";
        }
        LocalDate date = Instant.ofEpochMilli(millis).atZone(zone).toLocalDate();
        return dateLabel(date, today, locale);
    }

    @NonNull
    public static String dateLabel(
            @NonNull LocalDate date,
            @NonNull LocalDate today,
            @NonNull Locale locale) {
        if (date.equals(today)) {
            return "Today";
        }
        if (date.equals(today.minusDays(1))) {
            return "Yesterday";
        }
        if (inCurrentOrPreviousCalendarWeek(date, today, locale)) {
            DayOfWeek dayOfWeek = date.getDayOfWeek();
            return dayOfWeek.getDisplayName(TextStyle.FULL, locale);
        }
        return DateTimeFormatter.ofPattern("MMM dd", locale).format(date);
    }

    private static boolean inCurrentOrPreviousCalendarWeek(
            @NonNull LocalDate date,
            @NonNull LocalDate today,
            @NonNull Locale locale) {
        WeekFields weekFields = WeekFields.of(locale);
        LocalDate previousWeek = today.minusWeeks(1);
        boolean inCurrentWeek = date.get(weekFields.weekBasedYear())
                == today.get(weekFields.weekBasedYear())
                && date.get(weekFields.weekOfWeekBasedYear())
                == today.get(weekFields.weekOfWeekBasedYear());
        boolean inPreviousWeek = date.get(weekFields.weekBasedYear())
                == previousWeek.get(weekFields.weekBasedYear())
                && date.get(weekFields.weekOfWeekBasedYear())
                == previousWeek.get(weekFields.weekOfWeekBasedYear());
        return inCurrentWeek || inPreviousWeek;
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

    /**
     * Formats a nullable duration honestly; missing values are never shown as zero.
     */
    @NonNull
    public static String durationOrUnavailable(@Nullable Long totalSec) {
        if (totalSec == null) {
            return "Unavailable";
        }
        return duration(totalSec);
    }

    /**
     * Formats a breakdown or metric duration in whole minutes ("51 min", "0 min") or hours and
     * minutes ("1h 20m"); sub-minute non-zero values remain explicit seconds.
     */
    @NonNull
    public static String metricDuration(long totalSec) {
        long safeSec = Math.max(0L, totalSec);
        if (safeSec == 0L) {
            return "0 min";
        }
        if (safeSec < 60L) {
            return String.format(Locale.US, "%ds", safeSec);
        }
        long hours = safeSec / 3600L;
        long minutes = (safeSec % 3600L) / 60L;
        if (hours > 0L) {
            return String.format(Locale.US, "%dh %02dm", hours, minutes);
        }
        return String.format(Locale.US, "%d min", minutes);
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
