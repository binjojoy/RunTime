package com.titandev.runtime.data.local;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.room.Room;
import androidx.room.RoomDatabase;
import androidx.sqlite.db.SupportSQLiteDatabase;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.titandev.runtime.data.export.TripExportFormatter;
import com.titandev.runtime.data.local.entity.BusEntity;
import com.titandev.runtime.data.local.entity.JourneySuggestionEntity;
import com.titandev.runtime.data.local.entity.RouteEntity;
import com.titandev.runtime.data.local.entity.RouteStopEntity;
import com.titandev.runtime.data.local.entity.StopEntity;
import com.titandev.runtime.data.local.entity.StopTimeLogEntity;
import com.titandev.runtime.data.local.entity.TripEntity;
import com.titandev.runtime.data.local.entity.TripTelemetrySampleEntity;
import com.titandev.runtime.data.local.model.StopTimeLogRow;
import com.titandev.runtime.domain.EtaEstimateSource;
import com.titandev.runtime.domain.HaltReason;
import com.titandev.runtime.domain.JourneyStatus;
import com.titandev.runtime.domain.Operator;
import com.titandev.runtime.domain.ServiceClass;
import com.titandev.runtime.domain.StopType;
import com.titandev.runtime.domain.TripAnalytics;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * FIX 11 end-to-end persistence integration: empty database -> corridor save -> completed trip,
 * logs and telemetry -> manual destination stop edit -> manual route edit preserving history
 * through stop cloning -> analytics/arrival/export -> safe journey deletion.
 */
@RunWith(AndroidJUnit4.class)
public class CoreFlowIntegrationTest {

    private static final long REQUESTED = 1_700_000_000_000L;
    private static final long RAW_BASELINE_SEC = 240L;
    private static final long EXPECTED_ARRIVAL = REQUESTED + 412_000L;
    private static final String POLYLINE = "_p~iF~ps|U_ulLnnqC";

    private AppDatabase database;

    @Before
    public void setUp() {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        database = Room.inMemoryDatabaseBuilder(context, AppDatabase.class)
                .allowMainThreadQueries()
                .addCallback(new RoomDatabase.Callback() {
                    @Override
                    public void onCreate(@NonNull SupportSQLiteDatabase db) {
                        super.onCreate(db);
                        DatabaseMigrations.installStopCodeTriggers(db);
                    }
                })
                .build();
    }

    @After
    public void tearDown() {
        database.close();
    }

    @Test
    public void routeTripEditExportAndDeleteFlowKeepsLocalHistoryConsistent() {
        // First launch is genuinely empty before any user action.
        assertEquals(0, database.routeDao().countRoutesSync());
        assertEquals(0, database.stopDao().countSync());
        assertEquals(0, database.busDao().countSync());
        assertEquals(0, database.tripDao().countSync());

        // 1. Create route from ordered corridor drafts with a linked bus.
        CorridorSaveRepository.SaveResult saveResult = CorridorSaveRepository.save(
                database,
                new CorridorSaveRepository.SaveRequest(
                        "route_e2e",
                        "E2E Route",
                        POLYLINE,
                        2.22,
                        RAW_BASELINE_SEC,
                        "OSM",
                        1_000L,
                        Arrays.asList(
                                new CorridorSaveRepository.StopDraft(
                                        "o1", "Origin Stand", "ORG", StopType.STAND,
                                        true, 10.0000, 76.3000, true, "mapped_bus_stop",
                                        "test", 0.0, 0L),
                                new CorridorSaveRepository.StopDraft(
                                        "p1", "Passing Stop", "IGNORED",
                                        StopType.PASSING_STOP, false, 10.0100, 76.3000,
                                        true, "mapped_bus_stop", "test", 1.11, 120L),
                                new CorridorSaveRepository.StopDraft(
                                        "d1", "Destination Hub", "DST", StopType.MAJOR_HUB,
                                        false, 10.0200, 76.3000, true, "mapped_bus_stop",
                                        "test", 2.22, 240L)),
                        new BusEntity("E2E Bus", "KL01E2E", Operator.KSRTC,
                                ServiceClass.ORD, 480, null)));

        assertEquals("route_e2e", saveResult.routeId);
        assertEquals(3, saveResult.stopCount);
        assertEquals(0, saveResult.clonedStopCount);

        RouteEntity savedRoute = database.routeDao().getRouteByIdSync("route_e2e");
        assertNotNull(savedRoute);
        assertEquals("E2E Route", savedRoute.routeName);
        assertEquals("o1", savedRoute.originStopId);
        assertEquals("d1", savedRoute.destinationStopId);
        assertEquals(2.22, savedRoute.totalDistanceKm, 1e-9);
        assertEquals(RAW_BASELINE_SEC, savedRoute.mapBaselineDurationSec);
        assertEquals(POLYLINE, savedRoute.routePolylineEncoded);

        List<RouteStopEntity> savedRouteStops =
                database.routeDao().getRouteStopsSync("route_e2e");
        assertEquals(3, savedRouteStops.size());
        assertEquals("o1", savedRouteStops.get(0).stopId);
        assertEquals("p1", savedRouteStops.get(1).stopId);
        assertEquals("d1", savedRouteStops.get(2).stopId);
        assertTrue(savedRouteStops.get(0).isMainStop);
        assertFalse(savedRouteStops.get(1).isMainStop);
        assertTrue(savedRouteStops.get(2).isMainStop);

        StopEntity savedPassing = database.stopDao().getByIdSync("p1");
        assertNotNull(savedPassing);
        assertNull(savedPassing.stopCode);
        assertEquals(25, savedPassing.defaultDwellSec);
        assertEquals(StopType.PASSING_STOP, savedPassing.stopType);
        assertEquals(90, database.stopDao().getByIdSync("o1").defaultDwellSec);
        assertEquals(45, database.stopDao().getByIdSync("d1").defaultDwellSec);

        List<BusEntity> routeBuses = database.busDao().getBusesByRouteSync("route_e2e");
        assertEquals(1, routeBuses.size());
        BusEntity savedBus = routeBuses.get(0);
        assertEquals("E2E Bus", savedBus.displayName);
        assertEquals(ServiceClass.ORD, savedBus.serviceClass);
        long busId = savedBus.busId;
        assertEquals(1, database.busDao().getRouteLinksForBusSync(busId).size());

        // 2. Persist a completed trip, stop logs, telemetry and a confirmed suggestion.
        TripEntity trip = new TripEntity(
                "route_e2e",
                busId,
                Operator.KSRTC,
                ServiceClass.ORD,
                "o1",
                "d1",
                "o1",
                null,
                JourneyStatus.COMPLETED,
                REQUESTED,
                null,
                null,
                REQUESTED,
                null,
                EXPECTED_ARRIVAL,
                REQUESTED + RAW_BASELINE_SEC * 1000L,
                EXPECTED_ARRIVAL,
                EXPECTED_ARRIVAL,
                EXPECTED_ARRIVAL,
                0,
                EtaEstimateSource.SERVICE_CLASS_BASELINE,
                0.8,
                2,
                392L,
                20L,
                0L,
                20.0,
                45.0,
                RAW_BASELINE_SEC,
                false,
                false);
        trip.totalUnexpectedHaltSec = 10L;
        trip.totalSlowCongestionSec = 5L;
        long tripId = database.tripDao().insert(trip);
        assertTrue(tripId > 0L);

        long originLogId = database.stopTimeLogDao().insert(new StopTimeLogEntity(
                tripId,
                "o1",
                REQUESTED,
                REQUESTED,
                REQUESTED,
                null,
                null,
                REQUESTED,
                REQUESTED,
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
                "Origin Stand",
                "ORG",
                StopType.STAND.name()));
        assertTrue(originLogId > 0L);

        long midLogId = database.stopTimeLogDao().insert(new StopTimeLogEntity(
                tripId,
                "p1",
                REQUESTED + 180_000L,
                REQUESTED + 205_000L,
                null,
                null,
                null,
                REQUESTED + 180_000L,
                REQUESTED + 200_000L,
                180L,
                0L,
                10L,
                0L,
                20L,
                HaltReason.NONE,
                null,
                false,
                false,
                "OBSERVED",
                "Passing Stop",
                null,
                StopType.PASSING_STOP.name()));
        assertTrue(midLogId > 0L);

        long destinationLogId = database.stopTimeLogDao().insert(new StopTimeLogEntity(
                tripId,
                "d1",
                EXPECTED_ARRIVAL,
                EXPECTED_ARRIVAL,
                null,
                null,
                null,
                EXPECTED_ARRIVAL,
                EXPECTED_ARRIVAL,
                212L,
                0L,
                15L,
                0L,
                0L,
                HaltReason.NONE,
                null,
                false,
                false,
                "OBSERVED",
                "Destination Hub",
                "DST",
                StopType.MAJOR_HUB.name()));
        assertTrue(destinationLogId > 0L);

        database.tripTelemetryDao().insert(new TripTelemetrySampleEntity(
                tripId,
                REQUESTED + 300_000L,
                1.8,
                0.8,
                32.5,
                8.0,
                0.0,
                "d1",
                1));
        long suggestionId = database.journeySuggestionDao().insert(
                new JourneySuggestionEntity(
                        "route_e2e",
                        "o1",
                        "d1",
                        REQUESTED,
                        EXPECTED_ARRIVAL,
                        392L,
                        20.0,
                        45.0,
                        0.8,
                        0.9,
                        20,
                        JourneySuggestionEntity.STATUS_CONFIRMED,
                        REQUESTED + 10_000L,
                        tripId));
        assertTrue(suggestionId > 0L);

        // 3. Manual destination stop edit updates dwell, arrival status and stores a
        // journey-scoped location correction on the log only, marking the log as MANUAL.
        long editedReach = EXPECTED_ARRIVAL + 120_000L;
        long editedLeave = editedReach + 60_000L;
        StopTimeEditRepository.EditResult editResult = StopTimeEditRepository.applyEdit(
                database,
                tripId,
                destinationLogId,
                editedReach,
                editedLeave,
                HaltReason.UNEXPECTED_HALT,
                10.0205,
                76.3015);
        assertEquals(StopTimeEditRepository.EditResult.APPLIED, editResult);

        TripEntity editedTrip = database.tripDao().getByIdSync(tripId);
        StopTimeLogEntity editedDestinationLog =
                database.stopTimeLogDao().getByIdSync(destinationLogId);
        StopEntity editedDestinationStop = database.stopDao().getByIdSync("d1");
        assertNotNull(editedTrip);
        assertNotNull(editedDestinationLog);
        assertNotNull(editedDestinationStop);

        assertTrue(editedDestinationLog.isManuallyEdited);
        assertFalse(editedDestinationLog.isPassageInferred);
        assertEquals("MANUAL", editedDestinationLog.timingSource);
        assertEquals(60L, editedDestinationLog.dwellSec);
        assertEquals(editedReach, editedDestinationLog.actualReachMillis);
        assertEquals(editedLeave, editedDestinationLog.actualLeaveMillis);
        assertEquals(HaltReason.UNEXPECTED_HALT, editedDestinationLog.haltReason);
        assertEquals(80L, editedTrip.totalStopDwellSec);
        assertEquals(Long.valueOf(editedReach), editedTrip.actualArrivalMillis);
        assertEquals(Long.valueOf(editedLeave), editedTrip.actualCompletionMillis);
        assertEquals(Integer.valueOf(2), editedTrip.arrivalDeviationMinutes);
        // The correction lives on this trip's log; the shared stop row is not mutated.
        assertEquals(Double.valueOf(10.0205), editedDestinationLog.correctedLatitude);
        assertEquals(Double.valueOf(76.3015), editedDestinationLog.correctedLongitude);
        assertEquals(10.0200, editedDestinationStop.latitude, 0.0);
        assertEquals(76.3000, editedDestinationStop.longitude, 0.0);
        assertTrue(editedDestinationStop.hasCoordinates);
        assertEquals("mapped_bus_stop", editedDestinationStop.coordinateStatus);

        // 4. Editing the saved route clones the referenced destination stop so the historical
        // trip/log keeps the original stop row and label.
        CorridorSaveRepository.SaveResult editRouteResult = CorridorSaveRepository.save(
                database,
                new CorridorSaveRepository.SaveRequest(
                        "route_e2e",
                        "E2E Route Renamed",
                        POLYLINE,
                        2.5,
                        250L,
                        "OSM",
                        2_000L,
                        Arrays.asList(
                                new CorridorSaveRepository.StopDraft(
                                        "o1", "Origin Stand", "ORG", StopType.STAND,
                                        true, 10.0000, 76.3000, true, "mapped_bus_stop",
                                        "test", 0.0, 0L),
                                new CorridorSaveRepository.StopDraft(
                                        "p1", "Passing Stop", null,
                                        StopType.PASSING_STOP, false, 10.0100, 76.3000,
                                        true, "mapped_bus_stop", "test", 1.25, 125L),
                                new CorridorSaveRepository.StopDraft(
                                        "d1", "Destination Hub Renamed", "DST",
                                        StopType.MAJOR_HUB, false, 10.0205, 76.3015,
                                        true, "manual_adjusted", "test", 2.5, 250L)),
                        null));

        assertEquals("route_e2e", editRouteResult.routeId);
        assertEquals(3, editRouteResult.stopCount);
        assertEquals(1, editRouteResult.clonedStopCount);

        RouteEntity editedRoute = database.routeDao().getRouteByIdSync("route_e2e");
        assertNotNull(editedRoute);
        assertEquals("E2E Route Renamed", editedRoute.routeName);
        assertEquals("o1", editedRoute.originStopId);
        assertNotEquals("d1", editedRoute.destinationStopId);
        String clonedDestinationId = editedRoute.destinationStopId;
        List<RouteStopEntity> editedRouteStops =
                database.routeDao().getRouteStopsSync("route_e2e");
        assertEquals(3, editedRouteStops.size());
        assertEquals("o1", editedRouteStops.get(0).stopId);
        assertEquals("p1", editedRouteStops.get(1).stopId);
        assertEquals(clonedDestinationId, editedRouteStops.get(2).stopId);

        StopEntity originalDestination = database.stopDao().getByIdSync("d1");
        assertNotNull(originalDestination);
        assertEquals("Destination Hub", originalDestination.stopName);
        assertEquals("mapped_bus_stop", originalDestination.coordinateStatus);
        assertEquals(10.0200, originalDestination.latitude, 0.0);
        assertEquals(76.3000, originalDestination.longitude, 0.0);
        StopEntity clonedDestination =
                database.stopDao().getByIdSync(clonedDestinationId);
        assertNotNull(clonedDestination);
        assertEquals("Destination Hub Renamed", clonedDestination.stopName);
        assertEquals("DST", clonedDestination.stopCode);
        assertEquals(StopType.MAJOR_HUB, clonedDestination.stopType);
        assertEquals(45, clonedDestination.defaultDwellSec);
        assertEquals(10.0205, clonedDestination.latitude, 0.0);
        assertEquals(76.3015, clonedDestination.longitude, 0.0);

        TripEntity tripAfterRouteEdit = database.tripDao().getByIdSync(tripId);
        assertNotNull(tripAfterRouteEdit);
        assertEquals("route_e2e", tripAfterRouteEdit.routeId);
        assertEquals("o1", tripAfterRouteEdit.startStopId);
        assertEquals("d1", tripAfterRouteEdit.endStopId);

        // 5. Derived analytics, arrival status and exports read the persisted rows coherently.
        List<StopTimeLogEntity> logsAfterEdit =
                database.stopTimeLogDao().getLogsForTripSync(tripId);
        assertEquals(3, logsAfterEdit.size());
        TripAnalytics analytics = TripAnalytics.from(tripAfterRouteEdit, logsAfterEdit);
        assertEquals(REQUESTED, analytics.startMillis);
        assertEquals(editedLeave, analytics.endMillis);
        assertEquals(Long.valueOf(592L), analytics.actualDurationSec);
        assertEquals(Long.valueOf(412L), analytics.expectedDurationSec);
        assertEquals(392L, analytics.movingSec);
        assertEquals(80L, analytics.dwellSec);
        assertEquals(0L, analytics.confirmedTrafficDelaySec);
        assertEquals(10L, analytics.unexpectedHaltSec);
        assertEquals(5L, analytics.slowCongestionSec);
        assertEquals(Long.valueOf(25L), analytics.estimatedDelaySec);
        assertEquals(3, analytics.stopLogCount);
        assertTrue(analytics.arrival.isLate());
        assertEquals(2L, analytics.arrival.deviationMinutes);
        assertEquals("Late by 2 min", analytics.arrival.label());
        assertTrue(analytics.actualDurationSec != 392L + 80L + 10L);

        List<StopTimeLogRow> rows =
                database.stopTimeLogDao().getLogRowsForTripSync(tripId);
        List<TripTelemetrySampleEntity> samples =
                database.tripTelemetryDao().getSamplesForTripSync(tripId);
        BusEntity busForExport = database.busDao().getByIdSync(busId);
        StopEntity originStop = database.stopDao().getByIdSync("o1");
        assertEquals(1, samples.size());
        assertNotNull(busForExport);
        assertNotNull(originStop);

        String json = TripExportFormatter.buildJson(
                tripAfterRouteEdit,
                editedRoute,
                busForExport,
                originStop,
                originalDestination,
                rows,
                samples);
        JsonObject root = JsonParser.parseString(json).getAsJsonObject();
        assertEquals(1, root.get("formatVersion").getAsInt());
        JsonObject summary = root.getAsJsonObject("trip");
        assertEquals(tripId, summary.get("tripId").getAsLong());
        assertEquals("route_e2e", summary.get("routeId").getAsString());
        assertEquals("E2E Route Renamed", summary.get("routeName").getAsString());
        assertEquals("E2E Bus", summary.get("busName").getAsString());
        assertEquals("Origin Stand", summary.getAsJsonObject("origin").get("name").getAsString());
        assertEquals("Destination Hub",
                summary.getAsJsonObject("destination").get("name").getAsString());
        assertEquals("DST", summary.getAsJsonObject("destination").get("code").getAsString());
        assertEquals("LATE", summary.get("arrivalStatus").getAsString());
        assertEquals("Late by 2 min", summary.get("arrivalStatusLabel").getAsString());
        assertEquals(2, summary.get("arrivalDeviationMinutes").getAsInt());
        assertEquals(592L, summary.get("actualDurationSec").getAsLong());
        assertEquals(412L, summary.get("expectedDurationSec").getAsLong());
        assertEquals(25L, summary.get("estimatedSegmentDelaySec").getAsLong());
        assertEquals(80L, summary.get("stopDwellSec").getAsLong());
        assertEquals(392L, summary.get("movingSec").getAsLong());
        assertEquals(10L, summary.get("unexpectedHaltSec").getAsLong());
        assertEquals(5L, summary.get("slowCongestionEstimateSec").getAsLong());

        JsonArray stopTimings = root.getAsJsonArray("stopTimings");
        assertEquals(3, stopTimings.size());
        JsonObject destTiming = stopTimings.get(2).getAsJsonObject();
        assertEquals("d1", destTiming.get("stopId").getAsString());
        assertEquals("Destination Hub", destTiming.get("stopName").getAsString());
        assertEquals(60L, destTiming.get("dwellSec").getAsLong());
        assertTrue(destTiming.get("isManuallyEdited").getAsBoolean());
        assertEquals("MANUAL", destTiming.get("timingSource").getAsString());
        assertEquals("UNEXPECTED_HALT", destTiming.get("haltReason").getAsString());
        assertEquals(10.0205, destTiming.get("correctedLatitude").getAsDouble(), 0.0);
        assertEquals(76.3015, destTiming.get("correctedLongitude").getAsDouble(), 0.0);
        assertEquals(1, root.getAsJsonArray("telemetry").size());

        String text = TripExportFormatter.buildText(
                tripAfterRouteEdit,
                editedRoute,
                busForExport,
                originStop,
                originalDestination,
                rows,
                samples);
        assertTrue(text.contains("Arrival result: Late by 2 min"));
        assertTrue(text.contains("Signed arrival deviation (min): 2"));
        assertTrue(text.contains("Destination Hub (DST) [UNEXPECTED_HALT]"));
        assertTrue(text.contains("manual=yes"));
        assertTrue(text.contains("correctedLocation=10.02,76.30"));

        String csv = TripExportFormatter.buildCsv(
                tripAfterRouteEdit,
                editedRoute,
                busForExport,
                originStop,
                originalDestination,
                rows,
                samples);
        assertTrue(csv.contains("arrivalStatus,LATE"));
        assertTrue(csv.contains("arrivalDeviationMinutes,2"));
        assertTrue(csv.contains("destinationStopName,Destination Hub"));

        // 6. Safe trip deletion removes only journey data and clears suggestion reference.
        assertEquals(TripHistoryRepository.DeleteResult.DELETED,
                TripHistoryRepository.deleteTrip(database, tripId));
        assertNull(database.tripDao().getByIdSync(tripId));
        assertTrue(database.stopTimeLogDao().getLogsForTripSync(tripId).isEmpty());
        assertTrue(database.tripTelemetryDao().getSamplesForTripSync(tripId).isEmpty());
        assertEquals(0, database.stopTimeLogDao().countAllSync());
        assertEquals(0, database.tripTelemetryDao().countAllSync());

        JourneySuggestionEntity suggestionAfterDelete =
                database.journeySuggestionDao().getByIdSync(suggestionId);
        assertNotNull(suggestionAfterDelete);
        assertNull(suggestionAfterDelete.confirmedTripId);
        assertEquals(JourneySuggestionEntity.STATUS_CONFIRMED,
                suggestionAfterDelete.status);

        // Saved route, all stops (including the preserved original stop), bus and link survive.
        assertNotNull(database.routeDao().getRouteByIdSync("route_e2e"));
        assertEquals(3, database.routeDao().getRouteStopsSync("route_e2e").size());
        assertNotNull(database.stopDao().getByIdSync("o1"));
        assertNotNull(database.stopDao().getByIdSync("p1"));
        assertNotNull(database.stopDao().getByIdSync("d1"));
        assertNotNull(database.stopDao().getByIdSync(clonedDestinationId));
        assertEquals(4, database.stopDao().countSync());
        assertNotNull(database.busDao().getByIdSync(busId));
        assertEquals(1, database.busDao().getRouteLinksForBusSync(busId).size());
    }
}
