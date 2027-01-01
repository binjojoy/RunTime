package com.titandev.runtime;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.titandev.runtime.data.export.TripExportFormatter;
import com.titandev.runtime.data.local.entity.BusEntity;
import com.titandev.runtime.data.local.entity.RouteEntity;
import com.titandev.runtime.data.local.entity.StopEntity;
import com.titandev.runtime.data.local.entity.StopTimeLogEntity;
import com.titandev.runtime.data.local.entity.TripEntity;
import com.titandev.runtime.data.local.entity.TripTelemetrySampleEntity;
import com.titandev.runtime.data.local.model.StopTimeLogRow;
import com.titandev.runtime.domain.BoardingVerifier;
import com.titandev.runtime.domain.EtaEstimateSource;
import com.titandev.runtime.domain.EtaPredictionEngine;
import com.titandev.runtime.domain.HaltReason;
import com.titandev.runtime.domain.HistoricalObservationValidator;
import com.titandev.runtime.domain.JourneyStatus;
import com.titandev.runtime.domain.LatLngPoint;
import com.titandev.runtime.domain.Operator;
import com.titandev.runtime.domain.RouteSnapper;
import com.titandev.runtime.domain.ScheduleEvidence;
import com.titandev.runtime.domain.ServiceClass;
import com.titandev.runtime.domain.ServiceClassProfile;
import com.titandev.runtime.domain.StopTimeEditRules;
import com.titandev.runtime.domain.StopType;
import com.titandev.runtime.domain.TripAnalytics;
import com.titandev.runtime.domain.TripArrivalStatus;

import org.junit.Test;

import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * FIX 11 cross-module regression tests using purely synthetic data.
 *
 * <p>These tests exercise the integration seams between route baseline ETA, historical learning
 * validation, live boarding/departure verification, schedule evidence, manual stop edits, trip
 * analytics/arrival status and local export formatting.</p>
 */
public class CoreIntegrationRegressionTest {

    private static final long START = 1_700_000_000_000L;

    @Test
    public void routeBaselineScalesRawDrivingTimeAndAddsOnlyIntermediateStopDwell() {
        List<EtaPredictionEngine.RouteStopInput> stops = Arrays.asList(
                new EtaPredictionEngine.RouteStopInput("origin", StopType.STAND, true, 90, 0L),
                new EtaPredictionEngine.RouteStopInput("hub", StopType.MAJOR_HUB, false, 45, 600L),
                new EtaPredictionEngine.RouteStopInput("dest", StopType.STAND, true, 90, 2047L));

        ServiceClassProfile ord = ServiceClassProfile.of(ServiceClass.ORD);
        assertEquals(3302L, ord.computeRunningDurationSec(2047L));
        assertEquals(968L, ord.computeRunningDurationSec(600L));

        // Raw map offsets are cumulative OSRM driving time from the origin, so the destination
        // baseline is the scaled 2047 s running time plus intermediate dwell only.
        long expectedTotalSec = 3302L + 45L;
        assertEquals(expectedTotalSec,
                EtaPredictionEngine.estimateTotalBaselineDurationSec(ServiceClass.ORD, stops));

        List<EtaPredictionEngine.StopEtaPrediction> predictions = EtaPredictionEngine.predict(
                START,
                ServiceClass.ORD,
                2,
                510,
                stops,
                Collections.emptyList(),
                0L);

        assertEquals(3, predictions.size());
        assertEquals(START, predictions.get(0).baselineReachMillis);
        assertEquals(START, predictions.get(0).baselineLeaveMillis);
        assertEquals(START + 968_000L, predictions.get(1).baselineReachMillis);
        assertEquals(START + (968L + 45L) * 1000L, predictions.get(1).baselineLeaveMillis);
        assertEquals(START + expectedTotalSec * 1000L, predictions.get(2).baselineReachMillis);
        assertEquals(predictions.get(2).baselineReachMillis,
                predictions.get(2).baselineLeaveMillis);
        assertTrue((predictions.get(2).baselineReachMillis - START) / 1000L != 2047L);
    }

    @Test
    public void classDefaultsDwellOverridesAndStopEligibilityFollowSharedProfile() {
        Map<ServiceClass, double[]> expected = new EnumMap<>(ServiceClass.class);
        expected.put(ServiceClass.ORD, new double[]{0.62, 25});
        expected.put(ServiceClass.FSLS, new double[]{0.72, 45});
        expected.put(ServiceClass.LS, new double[]{0.75, 40});
        expected.put(ServiceClass.FP, new double[]{0.82, 90});
        expected.put(ServiceClass.TT, new double[]{0.78, 30});
        expected.put(ServiceClass.SF, new double[]{0.88, 120});

        for (ServiceClass serviceClass : ServiceClass.values()) {
            ServiceClassProfile profile = ServiceClassProfile.of(serviceClass);
            int classDefaultDwell = (int) expected.get(serviceClass)[1];
            assertEquals(expected.get(serviceClass)[0], profile.getCruiseFactor(), 0.0);
            assertEquals(classDefaultDwell, profile.getDefaultDwellSec());
            assertEquals(classDefaultDwell,
                    profile.expectedDwellSec(StopType.MAJOR_HUB, false, 0));
            assertEquals(classDefaultDwell,
                    profile.expectedDwellSec(StopType.STAND, false, 0));
            assertEquals(77, profile.expectedDwellSec(StopType.STAND, false, 77));
            if (serviceClass == ServiceClass.ORD
                    || serviceClass == ServiceClass.FSLS
                    || serviceClass == ServiceClass.LS) {
                assertEquals(33, profile.expectedDwellSec(StopType.PASSING_STOP, true, 33));
            } else {
                assertEquals(0, profile.expectedDwellSec(StopType.PASSING_STOP, true, 33));
            }
            if (serviceClass == ServiceClass.ORD) {
                assertEquals(25, profile.expectedDwellSec(StopType.PASSING_STOP, false, 0));
            } else {
                assertEquals(0, profile.expectedDwellSec(StopType.PASSING_STOP, false, 0));
            }
        }

        ServiceClassProfile ord = ServiceClassProfile.of(ServiceClass.ORD);
        assertTrue(ord.stopsAt(StopType.PASSING_STOP, false));
        assertEquals(25, ord.expectedDwellSec(StopType.PASSING_STOP, false, 0));

        ServiceClassProfile fsls = ServiceClassProfile.of(ServiceClass.FSLS);
        assertTrue(fsls.stopsAt(StopType.PASSING_STOP, true));
        assertFalse(fsls.stopsAt(StopType.PASSING_STOP, false));
        assertEquals(0, fsls.expectedDwellSec(StopType.PASSING_STOP, false, 50));
        assertEquals(45, fsls.expectedDwellSec(StopType.STAND, false, 0));

        ServiceClassProfile ls = ServiceClassProfile.of(ServiceClass.LS);
        assertTrue(ls.stopsAt(StopType.MAJOR_HUB, false));
        assertTrue(ls.stopsAt(StopType.PASSING_STOP, true));
        assertFalse(ls.stopsAt(StopType.PASSING_STOP, false));

        for (ServiceClass limited : Arrays.asList(
                ServiceClass.FP, ServiceClass.TT, ServiceClass.SF)) {
            ServiceClassProfile profile = ServiceClassProfile.of(limited);
            assertTrue(profile.stopsAt(StopType.STAND, true));
            assertTrue(profile.stopsAt(StopType.MAJOR_HUB, false));
            assertFalse(profile.stopsAt(StopType.PASSING_STOP, true));
            assertEquals(0, profile.expectedDwellSec(StopType.PASSING_STOP, true, 40));
        }

        // A persisted stop dwell override wins only when the class actually stops there.
        List<EtaPredictionEngine.RouteStopInput> stopsWithoutOverride = Arrays.asList(
                new EtaPredictionEngine.RouteStopInput("origin", StopType.STAND, true, 90, 0L),
                new EtaPredictionEngine.RouteStopInput("hub", StopType.MAJOR_HUB, false, 0, 600L),
                new EtaPredictionEngine.RouteStopInput("dest", StopType.STAND, true, 90, 2047L));
        assertEquals(3327L, EtaPredictionEngine.estimateTotalBaselineDurationSec(
                ServiceClass.ORD, stopsWithoutOverride));
        assertEquals(2446L, EtaPredictionEngine.estimateTotalBaselineDurationSec(
                ServiceClass.SF, stopsWithoutOverride));

        assertEquals(3327L, EtaPredictionEngine.estimateTotalBaselineDurationSec(
                null, stopsWithoutOverride));
    }

    @Test
    public void validatedHistoricalObservationsFeedPercentilesWithoutChangingBaseline() {
        List<EtaPredictionEngine.RouteStopInput> stops = Arrays.asList(
                new EtaPredictionEngine.RouteStopInput("origin", StopType.STAND, true, 25, 0L),
                new EtaPredictionEngine.RouteStopInput("dest", StopType.MAJOR_HUB, false, 45, 1200L));

        long baselineReach = START + Math.round(1200L / 0.75) * 1000L;
        List<EtaPredictionEngine.HistoricalStopSample> history = new ArrayList<>();

        long[] elapsedValues = new long[]{1200L, 1400L, 1600L};
        for (long elapsedSec : elapsedValues) {
            long departure = START + 86_400_000L;
            EtaPredictionEngine.HistoricalStopSample sample =
                    HistoricalObservationValidator.toSample(
                            "dest",
                            departure,
                            departure + 2_000_000L,
                            departure + elapsedSec * 1000L,
                            departure + (elapsedSec + 30L) * 1000L,
                            ServiceClass.LS,
                            2,
                            510,
                            false,
                            false);
            assertNotNull(sample);
            history.add(sample);
        }

        // Manual, inferred, blank-stop and metadata-invalid observations never become samples.
        long departure = START + 86_400_000L;
        assertNull(HistoricalObservationValidator.toSample(
                "dest", departure, departure + 2_000_000L,
                departure + 1_200_000L, departure + 1_230_000L,
                ServiceClass.LS, 2, 510, true, false));
        assertNull(HistoricalObservationValidator.toSample(
                "dest", departure, departure + 2_000_000L,
                departure + 1_200_000L, departure + 1_230_000L,
                ServiceClass.LS, 2, 510, false, true));
        assertNull(HistoricalObservationValidator.toSample(
                " ", departure, departure + 2_000_000L,
                departure + 1_200_000L, departure + 1_230_000L,
                ServiceClass.LS, 2, 510, false, false));
        assertNull(HistoricalObservationValidator.toSample(
                "dest", departure, departure + 2_000_000L,
                departure + 1_200_000L, departure + 1_230_000L,
                ServiceClass.LS, 8, 510, false, false));

        // Non-matching class, weekend and out-of-window samples are filtered by the engine.
        history.add(new EtaPredictionEngine.HistoricalStopSample(
                "dest", 500L, 0L, ServiceClass.ORD, 2, 510));
        history.add(new EtaPredictionEngine.HistoricalStopSample(
                "dest", 500L, 0L, ServiceClass.LS, 7, 510));
        history.add(new EtaPredictionEngine.HistoricalStopSample(
                "dest", 500L, 0L, ServiceClass.LS, 2, 700));

        List<EtaPredictionEngine.StopEtaPrediction> withoutDelay =
                EtaPredictionEngine.predict(
                        START, ServiceClass.LS, 2, 510, stops, history, 0L);
        EtaPredictionEngine.StopEtaPrediction dest = withoutDelay.get(1);

        assertEquals(baselineReach, dest.baselineReachMillis);
        assertEquals(baselineReach, dest.baselineLeaveMillis);
        assertTrue(dest.hasHistoricalData);
        assertEquals(3, dest.historicalSampleCount);
        assertEquals(START + 1_240_000L, dest.bestReachMillis);
        assertEquals(START + 1_400_000L, dest.avgReachMillis);
        assertEquals(START + 1_560_000L, dest.worstReachMillis);
        assertEquals(START + 1_430_000L, dest.avgLeaveMillis);
        assertEquals(-3L, dest.deltaVsBaselineMinutes);

        EtaPredictionEngine.StopEtaPrediction delayed =
                EtaPredictionEngine.predict(
                        START, ServiceClass.LS, 2, 510, stops, history, 120L).get(1);
        assertEquals(baselineReach, delayed.baselineReachMillis);
        assertEquals(baselineReach, delayed.baselineLeaveMillis);
        assertEquals(START + 1_520_000L, delayed.avgReachMillis);
        assertEquals(START + 1_550_000L, delayed.avgLeaveMillis);
    }

    @Test
    public void scheduleEvidencePrefersBusHistoryAndNeverClaimsVerifiedTimetable() {
        List<ScheduleEvidence.TripObservation> observations = Arrays.asList(
                observation("r1", 10L, ServiceClass.ORD, timestamp(8, 0), false),
                observation("r1", 10L, ServiceClass.ORD, timestamp(8, 2), false),
                observation("r1", 10L, ServiceClass.ORD, timestamp(7, 57), false),
                observation("r1", 11L, ServiceClass.ORD, timestamp(9, 0), false),
                observation("r1", 11L, ServiceClass.ORD, timestamp(9, 2), false),
                observation("r1", 11L, ServiceClass.ORD, timestamp(9, 4), false),
                observation("r1", 10L, ServiceClass.ORD, timestamp(10, 0), true));

        ScheduleEvidence.BusScheduleState state = ScheduleEvidence.evaluateBus(
                "r1", 10L, ServiceClass.ORD, 8 * 60 + 30, observations, ZoneOffset.UTC);

        assertTrue(state.learnedFromBusHistory);
        assertEquals(3, state.eligibleBusTripCount);
        assertEquals(6, state.eligibleRouteClassTripCount);
        assertEquals(Integer.valueOf(8 * 60), state.learnedBusTypicalMinuteOfDay);
        assertNotNull(state.learnedRouteTypicalMinuteOfDay);
        assertEquals(state.learnedBusTypicalMinuteOfDay, state.learnedTypicalMinuteOfDay());
        assertEquals(Integer.valueOf(8 * 60), state.predictedNextDepartureMinuteOfDay);
        assertEquals(Integer.valueOf(8 * 60 + 30), state.userEnteredUsualDepartureMinuteOfDay);
        assertFalse(state.verifiedScheduleAvailable);
        assertEquals(485, ScheduleEvidence.parseMinuteOfDay("08:05").intValue());
        assertEquals("08:05", ScheduleEvidence.formatMinuteOfDay(485));
    }

    private static long timestamp(int hour, int minute) {
        return ZonedDateTime.of(2026, 3, 2, hour, minute, 0, 0, ZoneOffset.UTC)
                .toInstant()
                .toEpochMilli();
    }

    @Test
    public void boardingVerificationKeepsUnmappedStopsOrderedAndRejectsWeakEvidence() {
        long t0 = 1_700_000_000_000L;
        List<LatLngPoint> corridor = Arrays.asList(
                new LatLngPoint(10.0000, 76.3000),
                new LatLngPoint(10.0200, 76.3000));
        List<BoardingVerifier.StopInput> stops = Arrays.asList(
                new BoardingVerifier.StopInput("origin", true, 10.0000, 76.3000, 0.0),
                new BoardingVerifier.StopInput("mapped_a", true, 10.0050, 76.3000, 0.555),
                new BoardingVerifier.StopInput("unmapped", false, 0.0, 0.0, 1.11),
                new BoardingVerifier.StopInput("mapped_b", true, 10.0150, 76.3000, 1.665),
                new BoardingVerifier.StopInput("dest", true, 10.0200, 76.3000, 2.22));

        BoardingVerifier.RouteGeometry geometry =
                BoardingVerifier.RouteGeometry.of(corridor, stops);
        assertEquals(Arrays.asList(0, 1, 3, 4), geometry.mappedRouteIndices);
        assertEquals(4, geometry.mappedNodes.size());

        // The unmapped stop placeholder is invalid coordinates and must never be geo-matched.
        BoardingVerifier.VerificationResult placeholder = BoardingVerifier.verifyInitialFix(
                new BoardingVerifier.FixSample(t0, 0.0, 0.0, 5.0, 0.0, Double.NaN),
                t0, geometry, 80.0);
        assertEquals(BoardingVerifier.VerificationOutcome.INVALID_FIX, placeholder.outcome);
        assertEquals(BoardingVerifier.FixQuality.INVALID_COORDINATES,
                placeholder.fixQuality);

        BoardingVerifier.VerificationResult intermediate = BoardingVerifier.verifyInitialFix(
                new BoardingVerifier.FixSample(t0, 10.0150, 76.3000, 10.0, 0.0, Double.NaN),
                t0, geometry, 80.0);
        assertEquals(BoardingVerifier.VerificationOutcome.AT_INTERMEDIATE_STOP,
                intermediate.outcome);
        assertEquals(3, intermediate.matchedStopIndex);

        BoardingVerifier.VerificationResult opposite = BoardingVerifier.verifyInitialFix(
                new BoardingVerifier.FixSample(t0, 10.0000, 76.3000, 10.0, 30.0, 180.0),
                t0, geometry, 80.0);
        assertEquals(BoardingVerifier.VerificationOutcome.OPPOSITE_DIRECTION, opposite.outcome);

        BoardingVerifier.VerificationResult stale = BoardingVerifier.verifyInitialFix(
                new BoardingVerifier.FixSample(t0 - 120_000L, 10.0000, 76.3000,
                        10.0, 0.0, Double.NaN),
                t0, geometry, 80.0);
        assertEquals(BoardingVerifier.FixQuality.STALE_OR_FUTURE, stale.fixQuality);
        assertEquals(BoardingVerifier.VerificationOutcome.INVALID_FIX, stale.outcome);

        BoardingVerifier.DepartureEvidence walking = new BoardingVerifier.DepartureEvidence();
        boolean walkingConfirmed = false;
        for (int i = 0; i <= 10; i++) {
            long t = t0 + i * 3_000L;
            BoardingVerifier.FixSample fix = new BoardingVerifier.FixSample(
                    t, 10.0000 + i * 0.000045, 76.3000, 8.0, 6.0, 0.0);
            walkingConfirmed |= walking.observe(
                    fix,
                    geometry.snap(fix.latitude, fix.longitude),
                    geometry,
                    20_000L, 8.0, 50.0, 60.0);
        }
        assertFalse(walkingConfirmed);

        BoardingVerifier.DepartureEvidence forward = new BoardingVerifier.DepartureEvidence();
        boolean at18Sec = false;
        boolean at21Sec = false;
        for (int i = 0; i <= 8; i++) {
            long t = t0 + i * 3_000L;
            BoardingVerifier.FixSample fix = new BoardingVerifier.FixSample(
                    t, 10.0000 + i * 0.00025, 76.3000, 8.0, 30.0, 0.0);
            RouteSnapper.SnapResult snap = geometry.snap(fix.latitude, fix.longitude);
            boolean confirmed = forward.observe(
                    fix, snap, geometry, 20_000L, 8.0, 50.0, 60.0);
            if (t - t0 == 18_000L) {
                at18Sec = confirmed;
            }
            if (t - t0 == 21_000L) {
                at21Sec = confirmed;
            }
        }
        assertFalse(at18Sec);
        assertTrue(at21Sec);
    }

    @Test
    public void manualDestinationEditUpdatesAnalyticsAndExportAndIsExcludedFromLearning() {
        long requested = 1_000_000L;
        long expectedArrival = 1_600_000L;
        TripEntity trip = new TripEntity(
                "route_1",
                null,
                Operator.KSRTC,
                ServiceClass.LS,
                "origin",
                "dest",
                "origin",
                null,
                JourneyStatus.COMPLETED,
                requested,
                null,
                null,
                requested,
                null,
                expectedArrival,
                null,
                expectedArrival,
                null,
                expectedArrival,
                0,
                EtaEstimateSource.SERVICE_CLASS_BASELINE,
                0.8,
                2,
                900L,
                20L,
                0L,
                30.0,
                45.0,
                1200L,
                false,
                false);
        trip.tripId = 42L;
        trip.totalUnexpectedHaltSec = 10L;
        trip.totalSlowCongestionSec = 5L;

        StopTimeLogEntity destinationLog = new StopTimeLogEntity(
                42L,
                "dest",
                expectedArrival,
                expectedArrival,
                null,
                null,
                null,
                expectedArrival,
                expectedArrival,
                300L,
                0L,
                15L,
                0L,
                20L,
                HaltReason.NONE,
                null,
                false,
                false,
                "OBSERVED",
                "Destination",
                "DST",
                StopType.STAND.name());
        destinationLog.logId = 91L;
        StopTimeLogEntity originLog = new StopTimeLogEntity(
                42L,
                "origin",
                requested,
                requested,
                null,
                null,
                null,
                requested,
                requested,
                0L,
                0L,
                0L,
                0L,
                0L,
                HaltReason.NONE,
                null,
                false,
                false,
                "OBSERVED",
                "Origin",
                "ORG",
                StopType.STAND.name());
        originLog.logId = 90L;

        long editedReach = expectedArrival + 180_000L;
        long editedLeave = expectedArrival + 240_000L;
        StopTimeEditRules.Result editResult = StopTimeEditRules.apply(
                trip,
                destinationLog,
                editedReach,
                editedLeave,
                HaltReason.UNEXPECTED_HALT,
                true);
        assertEquals(StopTimeEditRules.Result.APPLIED, editResult);
        assertTrue(destinationLog.isManuallyEdited);
        assertFalse(destinationLog.isPassageInferred);
        assertEquals(StopTimeEditRules.SOURCE_MANUAL, destinationLog.timingSource);
        assertEquals(60L, destinationLog.dwellSec);
        assertEquals(HaltReason.UNEXPECTED_HALT, destinationLog.haltReason);
        assertEquals(60L, trip.totalStopDwellSec);
        assertEquals(Long.valueOf(editedReach), trip.actualArrivalMillis);
        assertEquals(Long.valueOf(editedLeave), trip.actualCompletionMillis);
        assertEquals(Integer.valueOf(3), trip.arrivalDeviationMinutes);

        TripArrivalStatus status = TripArrivalStatus.evaluate(trip);
        assertTrue(status.isLate());
        assertEquals(3L, status.deviationMinutes);
        assertEquals("Late by 3 min", status.label());

        List<StopTimeLogEntity> logs = Arrays.asList(originLog, destinationLog);
        TripAnalytics analytics = TripAnalytics.from(trip, logs);
        assertEquals(requested, analytics.startMillis);
        assertEquals(editedLeave, analytics.endMillis);
        assertEquals(Long.valueOf(840L), analytics.actualDurationSec);
        assertEquals(Long.valueOf(600L), analytics.expectedDurationSec);
        assertEquals(60L, analytics.dwellSec);
        assertEquals(10L, analytics.unexpectedHaltSec);
        assertEquals(5L, analytics.slowCongestionSec);
        assertEquals(Long.valueOf(15L), analytics.estimatedDelaySec);
        assertEquals(2, analytics.stopLogCount);
        assertTrue(analytics.actualDurationSec != 900L + 60L + 15L);
        assertTrue(analytics.arrival.isLate());

        assertNull(HistoricalObservationValidator.toSample(
                destinationLog.stopId,
                trip.getOriginDepartureReferenceMillis(),
                trip.getCompletionTimeMillis(),
                destinationLog.actualReachMillis,
                destinationLog.actualLeaveMillis,
                trip.serviceClass,
                2,
                510,
                destinationLog.isManuallyEdited,
                destinationLog.isPassageInferred));

        RouteEntity route = new RouteEntity(
                "route_1", "Route One", "origin", "dest", 12.0, 1200L,
                null, "OSM", requested);
        BusEntity bus = new BusEntity(
                "Bus One", "KL01AB1234", Operator.KSRTC, ServiceClass.LS, 510, null);
        StopEntity originStop = new StopEntity(
                "origin", "Origin", "ORG", StopType.STAND, false,
                10.0, 76.0, 90, null, "test", true, "mapped_bus_stop");
        StopEntity destStop = new StopEntity(
                "dest", "Destination", "DST", StopType.STAND, false,
                10.1, 76.1, 90, null, "test", true, "mapped_bus_stop");
        List<StopTimeLogRow> rows = new ArrayList<>();
        for (StopTimeLogEntity log : logs) {
            StopTimeLogRow row = new StopTimeLogRow();
            row.log = log;
            row.stopName = log.stopId.equals("origin") ? "Origin" : "Destination";
            row.stopCode = log.stopId.equals("origin") ? "ORG" : "DST";
            row.stopType = StopType.STAND;
            rows.add(row);
        }
        List<TripTelemetrySampleEntity> samples = Collections.singletonList(
                new TripTelemetrySampleEntity(
                        42L, requested + 300_000L, 6.0, 0.5, 32.5, 8.0, 90.0, "origin", 1));

        String json = TripExportFormatter.buildJson(
                trip, route, bus, originStop, destStop, rows, samples);
        JsonObject root = JsonParser.parseString(json).getAsJsonObject();
        assertEquals(1, root.get("formatVersion").getAsInt());
        JsonObject summary = root.getAsJsonObject("trip");
        assertEquals(42L, summary.get("tripId").getAsLong());
        assertEquals("LATE", summary.get("arrivalStatus").getAsString());
        assertEquals("Late by 3 min", summary.get("arrivalStatusLabel").getAsString());
        assertEquals(3, summary.get("arrivalDeviationMinutes").getAsInt());
        assertEquals(840L, summary.get("actualDurationSec").getAsLong());
        assertEquals(600L, summary.get("expectedDurationSec").getAsLong());
        assertEquals(15L, summary.get("estimatedSegmentDelaySec").getAsLong());
        JsonArray stopTimings = root.getAsJsonArray("stopTimings");
        assertEquals(2, stopTimings.size());
        JsonObject destJson = stopTimings.get(1).getAsJsonObject();
        assertEquals("dest", destJson.get("stopId").getAsString());
        assertTrue(destJson.get("isManuallyEdited").getAsBoolean());
        assertEquals("MANUAL", destJson.get("timingSource").getAsString());
        assertEquals(60L, destJson.get("dwellSec").getAsLong());
        assertEquals(1, root.getAsJsonArray("telemetry").size());

        String text = TripExportFormatter.buildText(
                trip, route, bus, originStop, destStop, rows, samples);
        assertTrue(text.contains("Arrival result: Late by 3 min"));
        assertTrue(text.contains("Signed arrival deviation (min): 3"));
        assertTrue(text.contains("manual=yes"));

        // Missing optional export data stays explicitly unavailable instead of invented.
        String missingJson = TripExportFormatter.buildJson(
                trip, null, null, null, null, null, null);
        JsonObject missingSummary = JsonParser.parseString(missingJson)
                .getAsJsonObject().getAsJsonObject("trip");
        assertTrue(missingSummary.get("routeName").isJsonNull());
        assertTrue(missingSummary.get("busName").isJsonNull());
        assertTrue(missingSummary.get("estimatedSegmentDelaySec").isJsonNull());
        String missingText = TripExportFormatter.buildText(
                trip, null, null, null, null, null, null);
        assertTrue(missingText.contains("No stop time logs recorded."));
        assertTrue(missingText.contains("Estimated segment delay (s): Unavailable"));
    }

    private static ScheduleEvidence.TripObservation observation(
            String routeId,
            Long busId,
            ServiceClass serviceClass,
            long departureMillis,
            boolean manual) {
        return new ScheduleEvidence.TripObservation(
                routeId,
                busId,
                serviceClass,
                JourneyStatus.COMPLETED,
                departureMillis,
                departureMillis + 3_600_000L,
                manual,
                false);
    }
}
