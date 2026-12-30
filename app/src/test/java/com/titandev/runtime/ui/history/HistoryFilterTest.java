package com.titandev.runtime.ui.history;

import com.titandev.runtime.data.local.entity.TripEntity;
import com.titandev.runtime.data.local.model.TripHistoryRow;
import com.titandev.runtime.domain.EtaEstimateSource;
import com.titandev.runtime.domain.JourneyOutcome;
import com.titandev.runtime.domain.JourneyStatus;
import com.titandev.runtime.domain.Operator;
import com.titandev.runtime.domain.ServiceClass;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class HistoryFilterTest {

    private static final long START = 1_000_000L;
    private static final long EXPECTED = START + 600_000L;

    private static TripEntity buildTrip(Long actualArrival) {
        return new TripEntity(
                "route_1",
                null,
                Operator.KSRTC,
                ServiceClass.ORD,
                "stop_a",
                "stop_b",
                "stop_a",
                null,
                JourneyStatus.COMPLETED,
                START,
                null,
                null,
                START,
                null,
                actualArrival,
                null,
                EXPECTED,
                EXPECTED,
                actualArrival,
                null,
                EtaEstimateSource.SERVICE_CLASS_BASELINE,
                0.8,
                2,
                100L,
                20L,
                0L,
                30.0,
                50.0,
                1_800L,
                false,
                false);
    }

    private static TripHistoryRow row(TripEntity trip) {
        TripHistoryRow row = new TripHistoryRow();
        row.trip = trip;
        return row;
    }

    @Test
    public void onTimeFilterIncludesEarlyArrivalsAndDelayedOnlyCountsLate() {
        TripHistoryRow onTime = row(buildTrip(EXPECTED));
        TripHistoryRow early = row(buildTrip(EXPECTED - 180_000L));
        TripHistoryRow delayed = row(buildTrip(EXPECTED + 1_200_000L));

        assertTrue(HistoryFilter.countsAsOnTime(early.trip));
        assertFalse(HistoryFilter.countsAsDelayed(early.trip));
        assertTrue(HistoryFilter.matches(onTime, HistoryFilter.Mode.ON_TIME));
        assertTrue(HistoryFilter.matches(early, HistoryFilter.Mode.ON_TIME));
        assertFalse(HistoryFilter.matches(delayed, HistoryFilter.Mode.ON_TIME));

        assertTrue(HistoryFilter.countsAsDelayed(delayed.trip));
        assertFalse(HistoryFilter.countsAsOnTime(delayed.trip));
        assertTrue(HistoryFilter.matches(delayed, HistoryFilter.Mode.DELAYED));
        assertFalse(HistoryFilter.matches(onTime, HistoryFilter.Mode.DELAYED));
        assertTrue(HistoryFilter.matches(delayed, HistoryFilter.Mode.ALL));
    }

    @Test
    public void partialJourneyIsNotCountedAsOnTimeOrDelayed() {
        TripEntity partial = buildTrip(EXPECTED);
        partial.journeyOutcome = JourneyOutcome.ALIGHTED_EARLY;
        partial.alightingStopId = "stop_mid";
        TripHistoryRow row = row(partial);

        assertFalse(HistoryFilter.countsAsOnTime(partial));
        assertFalse(HistoryFilter.countsAsDelayed(partial));
        assertTrue(HistoryFilter.matches(row, HistoryFilter.Mode.ALL));
        assertFalse(HistoryFilter.matches(row, HistoryFilter.Mode.ON_TIME));
        assertFalse(HistoryFilter.matches(row, HistoryFilter.Mode.DELAYED));
        assertFalse(HistoryFilter.matches(null, HistoryFilter.Mode.ALL));
    }

    @Test
    public void metricDurationFormatsWholeMinutesAndHours() {
        assertEquals("0 min", HistoryFormats.metricDuration(0L));
        assertEquals("51 min", HistoryFormats.metricDuration(51L * 60L));
        assertEquals("9 min", HistoryFormats.metricDuration(9L * 60L + 20L));
        assertEquals("1h 20m", HistoryFormats.metricDuration(4_800L));
        assertEquals("42s", HistoryFormats.metricDuration(42L));
    }
}
