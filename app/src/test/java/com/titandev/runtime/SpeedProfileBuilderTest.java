package com.titandev.runtime;

import com.titandev.runtime.data.local.entity.TripEntity;
import com.titandev.runtime.data.local.entity.TripTelemetrySampleEntity;
import com.titandev.runtime.domain.EtaEstimateSource;
import com.titandev.runtime.domain.GpsFixFilter;
import com.titandev.runtime.domain.JourneyStatus;
import com.titandev.runtime.domain.Operator;
import com.titandev.runtime.domain.ServiceClass;
import com.titandev.runtime.domain.SpeedProfileBuilder;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class SpeedProfileBuilderTest {

    private static final long TRIP_ID = 42L;
    private static final long START = 1_000_000L;
    private static final long END = 2_000_000L;

    private static TripEntity buildTrip(boolean synthetic, Long completion) {
        TripEntity trip = new TripEntity(
                "route_1",
                null,
                Operator.KSRTC,
                ServiceClass.TT,
                "stop_a",
                "stop_b",
                "stop_a",
                null,
                JourneyStatus.COMPLETED,
                START,
                null,
                null,
                null,
                null,
                completion,
                null,
                START + 600_000L,
                null,
                completion,
                null,
                EtaEstimateSource.SERVICE_CLASS_BASELINE,
                0.75,
                1,
                300L,
                30L,
                0L,
                30.0,
                45.0,
                1_200L,
                false,
                synthetic);
        trip.tripId = TRIP_ID;
        return trip;
    }

    private static TripTelemetrySampleEntity sample(
            long tripId,
            long timestamp,
            double speed,
            double progress,
            double distanceKm,
            Double accuracy) {
        return new TripTelemetrySampleEntity(
                tripId,
                timestamp,
                distanceKm,
                progress,
                speed,
                accuracy,
                null,
                "stop_a",
                0);
    }

    private static TripTelemetrySampleEntity valid(long timestamp, double speed, double progress) {
        return sample(TRIP_ID, timestamp, speed, progress, progress * 10.0, 10.0);
    }

    @Test
    public void acceptsOnlyValidStoredSamplesSortedByTimestamp() {
        List<TripTelemetrySampleEntity> samples = new ArrayList<>();
        // Deliberately unsorted input; accepted points must come out chronologically.
        samples.add(valid(START + 30_000L, 55.5, 0.6));
        samples.add(valid(START + 10_000L, 30.0, 0.2));
        // Rejections: missing/poor accuracy, bad speed, bad progress/distance, outside window,
        // duplicate timestamp and a sample belonging to another trip.
        samples.add(sample(TRIP_ID, START + 15_000L, 30.0, 0.3, 3.0, null));
        samples.add(sample(TRIP_ID, START + 16_000L, 30.0, 0.3, 3.0, 0.0));
        samples.add(sample(TRIP_ID, START + 17_000L, 30.0, 0.3, 3.0,
                GpsFixFilter.DEFAULT_MAX_ACCURACY_METERS + 1.0));
        samples.add(sample(TRIP_ID, START + 18_000L,
                GpsFixFilter.MAX_PLAUSIBLE_SPEED_KMH + 1.0, 0.3, 3.0, 10.0));
        samples.add(sample(TRIP_ID, START + 19_000L, Double.NaN, 0.3, 3.0, 10.0));
        samples.add(sample(TRIP_ID, START + 20_000L, 30.0, 1.1, 3.0, 10.0));
        samples.add(sample(TRIP_ID, START + 21_000L, 30.0, 0.3, -1.0, 10.0));
        samples.add(valid(START - 1_000L, 30.0, 0.1));
        samples.add(valid(END + 1_000L, 30.0, 0.9));
        samples.add(valid(END, 30.0, 0.95));
        samples.add(valid(START + 10_000L, 31.0, 0.25));
        samples.add(sample(TRIP_ID + 1L, START + 22_000L, 30.0, 0.4, 4.0, 10.0));

        SpeedProfileBuilder.Profile profile = SpeedProfileBuilder.build(buildTrip(false, END), samples);

        assertTrue(profile.isAvailable());
        assertEquals(SpeedProfileBuilder.UnavailableReason.NONE, profile.unavailableReason);
        assertEquals(3, profile.points.size());
        assertEquals(START + 10_000L, profile.points.get(0).timestampMillis);
        assertEquals(30.0, profile.points.get(0).speedKmh, 1e-9);
        assertEquals(START + 30_000L, profile.points.get(1).timestampMillis);
        assertEquals(END, profile.points.get(2).timestampMillis);
        assertEquals(55.5, profile.maxPointSpeedKmh(), 1e-9);
        assertEquals(11, profile.rejectedSampleCount);
    }

    @Test
    public void rejectsDuplicateTimestampAfterFirstAcceptedPoint() {
        List<TripTelemetrySampleEntity> samples = Arrays.asList(
                valid(START + 10_000L, 20.0, 0.1),
                valid(START + 10_000L, 25.0, 0.2),
                valid(START + 20_000L, 30.0, 0.3));
        SpeedProfileBuilder.Profile profile = SpeedProfileBuilder.build(buildTrip(false, END), samples);
        assertTrue(profile.isAvailable());
        assertEquals(2, profile.points.size());
        assertEquals(20.0, profile.points.get(0).speedKmh, 1e-9);
        assertEquals(1, profile.rejectedSampleCount);
    }

    @Test
    public void syntheticDebugTripsAreAlwaysUnavailable() {
        List<TripTelemetrySampleEntity> samples = Arrays.asList(
                valid(START + 10_000L, 20.0, 0.1),
                valid(START + 20_000L, 30.0, 0.3));
        SpeedProfileBuilder.Profile profile = SpeedProfileBuilder.build(buildTrip(true, END), samples);
        assertFalse(profile.isAvailable());
        assertEquals(SpeedProfileBuilder.UnavailableReason.SYNTHETIC_DEBUG_DATA,
                profile.unavailableReason);
        assertTrue(profile.points.isEmpty());
        assertEquals(2, profile.rejectedSampleCount);
    }

    @Test
    public void missingSamplesOrInvalidWindowStayUnavailableWithoutFabricatedPoints() {
        SpeedProfileBuilder.Profile nullTrip = SpeedProfileBuilder.build(null, Collections.emptyList());
        assertEquals(SpeedProfileBuilder.UnavailableReason.NO_TRIP, nullTrip.unavailableReason);
        assertFalse(nullTrip.isAvailable());

        SpeedProfileBuilder.Profile noSamples = SpeedProfileBuilder.build(
                buildTrip(false, END), Collections.<TripTelemetrySampleEntity>emptyList());
        assertEquals(SpeedProfileBuilder.UnavailableReason.NO_SAMPLES, noSamples.unavailableReason);
        assertTrue(noSamples.points.isEmpty());

        SpeedProfileBuilder.Profile noEnd = SpeedProfileBuilder.build(
                buildTrip(false, null), Collections.singletonList(valid(START + 10_000L, 20.0, 0.1)));
        assertEquals(SpeedProfileBuilder.UnavailableReason.TIME_WINDOW_UNAVAILABLE,
                noEnd.unavailableReason);
        assertTrue(noEnd.points.isEmpty());
    }

    @Test
    public void fewerThanMinimumAcceptedSamplesIsUnavailableAndAddsNoPoints() {
        List<TripTelemetrySampleEntity> samples = Arrays.asList(
                valid(START + 10_000L, 20.0, 0.1),
                sample(TRIP_ID, START + 20_000L, 20.0, 0.2, 2.0, 500.0));
        SpeedProfileBuilder.Profile profile = SpeedProfileBuilder.build(buildTrip(false, END), samples);
        assertFalse(profile.isAvailable());
        assertEquals(SpeedProfileBuilder.UnavailableReason.NOT_ENOUGH_VALID_SAMPLES,
                profile.unavailableReason);
        assertEquals(1, profile.points.size());
        assertEquals(1, profile.rejectedSampleCount);
    }
}
