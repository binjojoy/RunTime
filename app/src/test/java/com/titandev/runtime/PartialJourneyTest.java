package com.titandev.runtime;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.titandev.runtime.data.export.TripExportFormatter;
import com.titandev.runtime.data.local.entity.StopEntity;
import com.titandev.runtime.data.local.entity.TripEntity;
import com.titandev.runtime.domain.EtaEstimateSource;
import com.titandev.runtime.domain.JourneyOutcome;
import com.titandev.runtime.domain.JourneyStatus;
import com.titandev.runtime.domain.Operator;
import com.titandev.runtime.domain.ScheduleEvidence;
import com.titandev.runtime.domain.ServiceClass;
import com.titandev.runtime.domain.StopType;
import com.titandev.runtime.domain.TripAnalytics;
import com.titandev.runtime.domain.TripArrivalStatus;

import org.junit.Test;

import java.util.Collections;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class PartialJourneyTest {

    private static final long START = 1_700_000_000_000L;
    private static final long EXPECTED_ARRIVAL = START + 1_800_000L;
    private static final long ALIGHT_TIME = START + 900_000L;

    private static TripEntity buildPartialTrip() {
        TripEntity trip = new TripEntity(
                "route_1",
                null,
                Operator.KSRTC,
                ServiceClass.ORD,
                "stop_origin",
                "stop_dest",
                "stop_origin",
                null,
                JourneyStatus.COMPLETED,
                START,
                null,
                null,
                START,
                null,
                ALIGHT_TIME,
                null,
                EXPECTED_ARRIVAL,
                null,
                null,
                null,
                EtaEstimateSource.SERVICE_CLASS_BASELINE,
                0.8,
                2,
                420L,
                60L,
                30L,
                24.0,
                40.0,
                1_800L,
                false,
                false);
        trip.tripId = 88L;
        trip.journeyOutcome = JourneyOutcome.ALIGHTED_EARLY;
        trip.alightingStopId = "stop_mid";
        trip.actualAlightingMillis = ALIGHT_TIME;
        return trip;
    }

    private static StopEntity stop(String id, String name, String code, StopType type) {
        return new StopEntity(
                id, name, code, type, false, 10.0, 76.0, 30, null, "test",
                true, "mapped_bus_stop");
    }

    @Test
    public void legacyConstructorDefaultsToDestinationReachedAndNotPartial() {
        TripEntity trip = new TripEntity(
                "route_1", null, Operator.KSRTC, ServiceClass.ORD,
                "stop_origin", "stop_dest", "stop_origin", null,
                JourneyStatus.COMPLETED, START, null, null, START, null,
                START + 600_000L, null, START + 600_000L, null, START + 600_000L,
                0, EtaEstimateSource.SERVICE_CLASS_BASELINE, 0.8, 2,
                100L, 20L, 10L, 25.0, 40.0, 600L, false, false);
        assertEquals(JourneyOutcome.DESTINATION_REACHED, trip.getEffectiveOutcome());
        assertFalse(trip.isPartialJourney());
        assertNull(trip.alightingStopId);
        assertNull(trip.actualAlightingMillis);
    }

    @Test
    public void partialJourneyExcludesDestinationArrivalStatusAndUsesActualDuration() {
        TripEntity partial = buildPartialTrip();
        assertTrue(partial.isPartialJourney());
        assertEquals(JourneyOutcome.ALIGHTED_EARLY, partial.getEffectiveOutcome());
        assertEquals("stop_dest", partial.endStopId);

        TripArrivalStatus status = TripArrivalStatus.evaluate(partial);
        assertEquals(TripArrivalStatus.Kind.UNAVAILABLE, status.kind);
        assertTrue(status.isUnavailable());
        assertFalse(status.isOnTime());
        assertFalse(status.isLate());
        assertNull(status.signedDeviationMinutesOrNull());

        // Even if a stale destination arrival timestamp were present, ALIGHTED_EARLY stays
        // excluded from destination arrival accuracy.
        partial.actualArrivalMillis = EXPECTED_ARRIVAL;
        assertTrue(TripArrivalStatus.evaluate(partial).isUnavailable());

        TripAnalytics analytics = TripAnalytics.from(partial, Collections.emptyList());
        assertEquals(ALIGHT_TIME, analytics.endMillis);
        assertEquals(Long.valueOf((ALIGHT_TIME - START) / 1000L), analytics.actualDurationSec);
        assertNull(analytics.expectedDurationSec);
        assertFalse(analytics.hasExpectedDuration());
        assertEquals(TripArrivalStatus.Kind.UNAVAILABLE, analytics.arrival.kind);
    }

    @Test
    public void exportPreservesPlannedDestinationAndReportsAlightingTruthfully() {
        TripEntity partial = buildPartialTrip();
        StopEntity origin = stop("stop_origin", "Origin Stand", "ORG", StopType.STAND);
        StopEntity destination = stop("stop_dest", "Dest Hub", "DST", StopType.STAND);
        StopEntity alighting = stop("stop_mid", "Mid Stop", "MID", StopType.STAND);

        String json = TripExportFormatter.buildJson(
                partial, null, null, origin, destination, alighting, null, null);
        JsonObject trip = JsonParser.parseString(json).getAsJsonObject().getAsJsonObject("trip");
        assertEquals("ALIGHTED_EARLY", trip.get("journeyOutcome").getAsString());
        assertTrue(trip.get("isPartialJourney").getAsBoolean());
        assertEquals("stop_dest", trip.getAsJsonObject("destination").get("stopId").getAsString());
        assertEquals("Dest Hub",
                trip.getAsJsonObject("destination").get("name").getAsString());
        assertEquals("stop_mid",
                trip.getAsJsonObject("alightingStop").get("stopId").getAsString());
        assertEquals("Mid Stop",
                trip.getAsJsonObject("alightingStop").get("name").getAsString());
        assertEquals("MID", trip.getAsJsonObject("alightingStop").get("code").getAsString());
        assertEquals("stop_mid",
                trip.getAsJsonObject("actualEndpoint").get("stopId").getAsString());
        assertEquals(ALIGHT_TIME, trip.get("actualAlightingMillis").getAsLong());
        assertTrue(trip.get("actualArrivalMillis").isJsonNull());
        assertEquals("UNAVAILABLE", trip.get("arrivalStatus").getAsString());

        String text = TripExportFormatter.buildText(
                partial, null, null, origin, destination, alighting, null, null);
        assertTrue(text.contains("Journey outcome: ALIGHTED_EARLY"));
        assertTrue(text.contains("Partial journey: yes"));
        assertTrue(text.contains("Planned destination: Dest Hub (DST)"));
        assertTrue(text.contains("Ended at: Mid Stop (MID)"));
        assertTrue(text.contains("Actual arrival: Unavailable"));
        assertTrue(text.contains("Actual duration: 15m 0s"));
        assertFalse(text.contains("To: Dest Hub"));

        String csv = TripExportFormatter.buildCsv(
                partial, null, null, origin, destination, alighting, null, null);
        assertTrue(csv.contains("journeyOutcome,ALIGHTED_EARLY"));
        assertTrue(csv.contains("isPartialJourney,true"));
        assertTrue(csv.contains("destinationStopId,stop_dest"));
        assertTrue(csv.contains("alightingStopId,stop_mid"));
        assertTrue(csv.contains("alightingStopName,Mid Stop"));
        assertTrue(csv.contains("actualEndpointStopId,stop_mid"));
        assertTrue(csv.contains("actualEndpointStopName,Mid Stop"));
        assertTrue(csv.contains("actualEndpointStopCode,MID"));
        assertTrue(csv.contains("actualAlightingMillis," + ALIGHT_TIME));
        assertTrue(csv.contains("actualArrivalMillis,\n"));
    }

    @Test
    public void partialJourneyIsExcludedFromScheduleEvidenceLearning() {
        ScheduleEvidence.TripObservation partial = new ScheduleEvidence.TripObservation(
                "route_1", null, ServiceClass.ORD, JourneyStatus.COMPLETED,
                JourneyOutcome.ALIGHTED_EARLY, START, ALIGHT_TIME, false, false);
        assertFalse(ScheduleEvidence.isValidObservation(partial));

        ScheduleEvidence.TripObservation full = new ScheduleEvidence.TripObservation(
                "route_1", null, ServiceClass.ORD, JourneyStatus.COMPLETED,
                JourneyOutcome.DESTINATION_REACHED, START, START + 1_200_000L, false, false);
        assertTrue(ScheduleEvidence.isValidObservation(full));

        ScheduleEvidence.TripObservation legacyConstructor = new ScheduleEvidence.TripObservation(
                "route_1", null, ServiceClass.ORD, JourneyStatus.COMPLETED,
                START, START + 1_200_000L, false, false);
        assertTrue(ScheduleEvidence.isValidObservation(legacyConstructor));
        assertNotNull(legacyConstructor.journeyOutcome);
    }
}
