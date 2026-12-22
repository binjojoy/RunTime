package com.titandev.runtime;

import com.titandev.runtime.ui.history.HistoryFormats;

import org.junit.Test;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.Locale;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class HistoryFormatsTest {

    private static final ZoneId IST = ZoneId.of("Asia/Kolkata");
    private static final Locale US = Locale.US;

    private static long millis(ZonedDateTime zoned) {
        return zoned.toInstant().toEpochMilli();
    }

    @Test
    public void dateLabelsUseTodayYesterdayCalendarWeekAndShortDate() {
        LocalDate today = LocalDate.of(2026, 12, 23); // Wednesday, US week starts Sunday.

        assertEquals("Today", label(LocalDate.of(2026, 12, 23), today));
        assertEquals("Yesterday", label(LocalDate.of(2026, 12, 22), today));
        // Current locale calendar week (Dec 20-26) and previous week (Dec 13-19).
        assertEquals("Monday", label(LocalDate.of(2026, 12, 21), today));
        assertEquals("Sunday", label(LocalDate.of(2026, 12, 20), today));
        assertEquals("Saturday", label(LocalDate.of(2026, 12, 19), today));
        assertEquals("Friday", label(LocalDate.of(2026, 12, 18), today));
        // Outside current and previous calendar week -> MMM dd.
        assertEquals("Dec 12", label(LocalDate.of(2026, 12, 12), today));
        assertEquals("Nov 30", label(LocalDate.of(2026, 11, 30), today));
    }

    @Test
    public void dateLabelHonorsLocaleWeekFields() {
        // Locale.UK weeks start Monday; Sunday Dec 20 belongs to the week Dec 14-20, which is the
        // previous week relative to Wednesday Dec 23.
        LocalDate today = LocalDate.of(2026, 12, 23);
        assertEquals("Today", HistoryFormats.dateLabel(
                LocalDate.of(2026, 12, 23), today, Locale.UK));
        assertEquals("Sunday", HistoryFormats.dateLabel(
                LocalDate.of(2026, 12, 20), today, Locale.UK));
        // In Locale.UK, Monday Dec 21 is current week and Tuesday Dec 22 is yesterday.
        assertEquals("Yesterday", HistoryFormats.dateLabel(
                LocalDate.of(2026, 12, 22), today, Locale.UK));
        // UK weeks run Monday-Sunday, so Sunday Dec 27 is in the current week;
        // US weeks start Sunday and end Saturday, so Dec 27 falls outside the current/previous week.
        assertEquals("Sunday", HistoryFormats.dateLabel(
                LocalDate.of(2026, 12, 27), today, Locale.UK));
        assertEquals("Dec 27", HistoryFormats.dateLabel(
                LocalDate.of(2026, 12, 27), today, Locale.US));
    }

    @Test
    public void dateTimeUsesSuppliedZoneAndLocalCalendarDate() {
        long lateUtc = Instant.parse("2026-12-22T20:00:00Z").toEpochMilli();
        String formatted = HistoryFormats.dateTime(
                lateUtc, IST, LocalDate.of(2026, 12, 23), US);
        assertEquals("Today, 1:30 am", formatted);

        LocalDate istDate = Instant.ofEpochMilli(lateUtc).atZone(IST).toLocalDate();
        assertEquals(LocalDate.of(2026, 12, 23), istDate);
        assertEquals("-", HistoryFormats.dateTime(0L, IST, LocalDate.of(2026, 12, 23), US));
    }

    @Test
    public void timeRangeFormatsSameDayAndCrossDayRangesHonestly() {
        LocalDate today = LocalDate.of(2026, 12, 23);
        long startSameDay = millis(ZonedDateTime.of(2026, 12, 23, 9, 5, 0, 0, IST));
        long endSameDay = millis(ZonedDateTime.of(2026, 12, 23, 9, 25, 0, 0, IST));
        assertEquals("Today, 9:05 am \u2013 9:25 am", HistoryFormats.timeRange(
                startSameDay, endSameDay, IST, today, US));

        long previousDay = millis(ZonedDateTime.of(2026, 12, 22, 23, 30, 0, 0, IST));
        long nextDay = millis(ZonedDateTime.of(2026, 12, 23, 0, 15, 0, 0, IST));
        assertEquals("Yesterday, 11:30 pm \u2013 Today, 12:15 am", HistoryFormats.timeRange(
                previousDay, nextDay, IST, today, US));

        assertEquals("-", HistoryFormats.timeRange(0L, 0L, IST, today, US));
        assertEquals("Today, 9:05 am", HistoryFormats.timeRange(0L, startSameDay, IST, today, US));
    }

    @Test
    public void durationFormattingAndUnavailableFallback() {
        assertEquals("0s", HistoryFormats.duration(-5L));
        assertEquals("42s", HistoryFormats.duration(42L));
        assertEquals("1m", HistoryFormats.duration(60L));
        assertEquals("9m 20s", HistoryFormats.duration(560L));
        assertEquals("1h 20m", HistoryFormats.duration(4_800L));
        assertEquals("2h 00m", HistoryFormats.duration(7_205L));

        assertEquals("Unavailable", HistoryFormats.durationOrUnavailable(null));
        assertEquals("9m 20s", HistoryFormats.durationOrUnavailable(560L));
        assertTrue(HistoryFormats.time(-1L).equals("-"));
    }

    private static String label(LocalDate date, LocalDate today) {
        long timestamp = date.atStartOfDay(IST).toInstant().toEpochMilli();
        return HistoryFormats.dateLabel(timestamp, IST, today, US);
    }
}
