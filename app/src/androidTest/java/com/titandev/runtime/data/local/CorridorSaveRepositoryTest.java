package com.titandev.runtime.data.local;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.room.Room;
import androidx.room.RoomDatabase;
import androidx.sqlite.db.SupportSQLiteDatabase;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.titandev.runtime.data.local.entity.BusEntity;
import com.titandev.runtime.data.local.entity.BusRouteEntity;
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
import com.titandev.runtime.tracking.TrackingRecoveryStore;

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
import static org.junit.Assert.fail;

@RunWith(AndroidJUnit4.class)
public class CorridorSaveRepositoryTest {

    private Context context;
    private AppDatabase database;

    @Before
    public void setUp() {
        context = InstrumentationRegistry.getInstrumentation().getTargetContext();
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
    public void editRoutePreservesOtherRoutesTripsLogsAndClonesSharedStops() {
        StopEntity shared = stop("s1", "Shared Stand", "S1", StopType.STAND, true,
                10.0, 76.3, 90, "seed");
        StopEntity second = stop("s2", "Second Stop", null, StopType.PASSING_STOP, false,
                10.01, 76.3, 25, "seed");
        StopEntity third = stop("s3", "Third Stop", "S3", StopType.MAJOR_HUB, false,
                10.02, 76.3, 45, "seed");
        database.stopDao().upsertAll(Arrays.asList(shared, second, third));

        database.routeDao().upsertRoute(new RouteEntity(
                "routeA", "Route A", "s1", "s3", 2.2, 300L, "polyA", "OSM", 1000L));
        database.routeDao().upsertRoute(new RouteEntity(
                "routeB", "Route B", "s1", "s3", 2.2, 300L, "polyB", "OSM", 1000L));
        database.routeDao().upsertRouteStops(Arrays.asList(
                new RouteStopEntity("routeA", "s1", 0, 0.0, 0L, true),
                new RouteStopEntity("routeA", "s2", 1, 1.1, 150L, false),
                new RouteStopEntity("routeA", "s3", 2, 2.2, 300L, true)));
        database.routeDao().upsertRouteStops(Arrays.asList(
                new RouteStopEntity("routeB", "s1", 0, 0.0, 0L, true),
                new RouteStopEntity("routeB", "s3", 1, 2.2, 300L, true)));

        long busId = database.busDao().insert(new BusEntity(
                "Bus 1", "KL01", Operator.KSRTC, ServiceClass.ORD, 420, null));
        database.busDao().insertBusRoute(new BusRouteEntity(busId, "routeA"));

        long tripId = database.tripDao().insert(new TripEntity(
                "routeA",
                busId,
                Operator.KSRTC,
                ServiceClass.ORD,
                "s1",
                "s3",
                "s1",
                null,
                JourneyStatus.COMPLETED,
                1_000L,
                null,
                null,
                null,
                null,
                9_000L,
                8_000L,
                9_600L,
                9_300L,
                9_000L,
                null,
                EtaEstimateSource.SERVICE_CLASS_BASELINE,
                0.5,
                2,
                30L,
                10L,
                0L,
                25.0,
                40.0,
                300L,
                false,
                false));
        StopTimeLogEntity log = new StopTimeLogEntity(
                tripId,
                "s1",
                1_000L,
                2_000L,
                null,
                null,
                null,
                1_000L,
                2_000L,
                0L,
                0L,
                HaltReason.NONE,
                null,
                false,
                "Shared Stand",
                "S1",
                "STAND");
        long logId = database.stopTimeLogDao().insert(log);

        CorridorSaveRepository.SaveResult result = CorridorSaveRepository.save(
                context,
                database,
                new CorridorSaveRepository.SaveRequest(
                        "routeA",
                        "Route A updated",
                        "polyA-edited",
                        2.5,
                        360L,
                        "OSM",
                        2_000L,
                        Arrays.asList(
                                new CorridorSaveRepository.StopDraft(
                                        "s1",
                                        "Renamed Stand",
                                        "NEW",
                                        StopType.STAND,
                                        true,
                                        10.0005,
                                        76.3005,
                                        true,
                                        "manual_place_projected",
                                        "manual",
                                        0.05,
                                        10L),
                                new CorridorSaveRepository.StopDraft(
                                        "manual_new",
                                        "Brand New Stop",
                                        "IGNORED",
                                        StopType.PASSING_STOP,
                                        false,
                                        10.015,
                                        76.3,
                                        true,
                                        "manual_place_projected",
                                        "manual",
                                        2.5,
                                        360L)),
                        null));

        assertEquals("routeA", result.routeId);
        assertEquals(2, result.stopCount);
        assertEquals(1, result.clonedStopCount);

        RouteEntity updatedA = database.routeDao().getRouteByIdSync("routeA");
        assertNotNull(updatedA);
        assertEquals("Route A updated", updatedA.routeName);
        assertEquals(2.5, updatedA.totalDistanceKm, 1e-9);
        assertEquals(360L, updatedA.mapBaselineDurationSec);
        assertEquals("polyA-edited", updatedA.routePolylineEncoded);
        assertNotEquals("s1", updatedA.originStopId);
        assertEquals("manual_new", updatedA.destinationStopId);

        List<RouteStopEntity> routeAStops = database.routeDao().getRouteStopsSync("routeA");
        assertEquals(2, routeAStops.size());
        assertEquals(updatedA.originStopId, routeAStops.get(0).stopId);
        assertEquals(0, routeAStops.get(0).sequenceOrder);
        assertEquals(0.05, routeAStops.get(0).distanceFromOriginKm, 1e-9);
        assertEquals(10L, routeAStops.get(0).mapBaselineOffsetSec);
        assertTrue(routeAStops.get(0).isMainStop);
        assertEquals("manual_new", routeAStops.get(1).stopId);
        assertEquals(1, routeAStops.get(1).sequenceOrder);
        assertEquals(2.5, routeAStops.get(1).distanceFromOriginKm, 1e-9);
        assertEquals(360L, routeAStops.get(1).mapBaselineOffsetSec);
        assertFalse(routeAStops.get(1).isMainStop);

        RouteEntity unchangedB = database.routeDao().getRouteByIdSync("routeB");
        assertNotNull(unchangedB);
        assertEquals("Route B", unchangedB.routeName);
        assertEquals("s1", unchangedB.originStopId);
        assertEquals("s3", unchangedB.destinationStopId);
        List<RouteStopEntity> routeBStops = database.routeDao().getRouteStopsSync("routeB");
        assertEquals(2, routeBStops.size());
        assertEquals("s1", routeBStops.get(0).stopId);
        assertEquals("s3", routeBStops.get(1).stopId);

        StopEntity sharedAfter = database.stopDao().getByIdSync("s1");
        assertNotNull(sharedAfter);
        assertEquals("Shared Stand", sharedAfter.stopName);
        assertEquals("S1", sharedAfter.stopCode);
        assertEquals(10.0, sharedAfter.latitude, 0.0);
        assertEquals(76.3, sharedAfter.longitude, 0.0);
        assertEquals("seed", sharedAfter.source);

        StopEntity cloned = database.stopDao().getByIdSync(updatedA.originStopId);
        assertNotNull(cloned);
        assertEquals("Renamed Stand", cloned.stopName);
        assertEquals("NEW", cloned.stopCode);
        assertEquals(StopType.STAND, cloned.stopType);
        assertEquals(10.0005, cloned.latitude, 0.0);
        assertEquals(76.3005, cloned.longitude, 0.0);
        assertTrue(cloned.hasCoordinates);
        assertEquals("manual_place_projected", cloned.coordinateStatus);
        assertEquals("manual", cloned.source);

        StopEntity manual = database.stopDao().getByIdSync("manual_new");
        assertNotNull(manual);
        assertEquals("Brand New Stop", manual.stopName);
        assertNull(manual.stopCode);
        assertEquals(StopType.PASSING_STOP, manual.stopType);
        assertTrue(manual.hasCoordinates);

        assertNotNull(database.stopDao().getByIdSync("s2"));
        assertNotNull(database.stopDao().getByIdSync("s3"));

        TripEntity tripAfter = database.tripDao().getByIdSync(tripId);
        assertNotNull(tripAfter);
        assertEquals("routeA", tripAfter.routeId);
        assertEquals("s1", tripAfter.startStopId);
        assertEquals("s3", tripAfter.endStopId);
        assertEquals(1, database.tripDao().countSync());

        List<StopTimeLogEntity> logs = database.stopTimeLogDao().getLogsForTripSync(tripId);
        assertEquals(1, logs.size());
        assertEquals(logId, logs.get(0).logId);
        assertEquals("s1", logs.get(0).stopId);
        assertEquals(1_000L, logs.get(0).actualReachMillis);
        assertEquals("Shared Stand", logs.get(0).stopNameSnapshot);
        assertEquals("S1", logs.get(0).stopCodeSnapshot);
        assertEquals("STAND", logs.get(0).stopTypeSnapshot);

        List<StopTimeLogRow> rows = database.stopTimeLogDao().getLogRowsForTripSync(tripId);
        assertEquals(1, rows.size());
        assertEquals("Shared Stand", rows.get(0).stopName);
        assertEquals("S1", rows.get(0).stopCode);

        List<BusEntity> busesA = database.busDao().getBusesByRouteSync("routeA");
        assertEquals(1, busesA.size());
        assertEquals(busId, busesA.get(0).busId);
        assertTrue(database.busDao().getBusesByRouteSync("routeB").isEmpty());
    }

    @Test
    public void activeTripBlocksRouteEditAndDeleteWhileUnrelatedRouteStaysEditable() {
        StopEntity shared = stop("s1", "Shared Stand", "S1", StopType.STAND, true,
                10.0, 76.3, 90, "seed");
        StopEntity second = stop("s2", "Second Stop", null, StopType.PASSING_STOP, false,
                10.01, 76.3, 25, "seed");
        database.stopDao().upsertAll(Arrays.asList(shared, second));
        database.routeDao().upsertRoute(new RouteEntity(
                "routeA", "Route A", "s1", "s2", 1.1, 150L, "polyA", "OSM", 1000L));
        database.routeDao().upsertRoute(new RouteEntity(
                "routeB", "Route B", "s1", "s2", 1.1, 150L, "polyB", "OSM", 1000L));
        List<RouteStopEntity> originalStops = Arrays.asList(
                new RouteStopEntity("routeA", "s1", 0, 0.0, 0L, true),
                new RouteStopEntity("routeA", "s2", 1, 1.1, 150L, true));
        database.routeDao().upsertRouteStops(originalStops);
        database.routeDao().upsertRouteStops(Arrays.asList(
                new RouteStopEntity("routeB", "s1", 0, 0.0, 0L, true),
                new RouteStopEntity("routeB", "s2", 1, 1.1, 150L, true)));

        long activeTripId = database.tripDao().insert(
                tripForRoute("routeA", JourneyStatus.ACTIVE));

        CorridorSaveRepository.SaveRequest editA = routeEditRequest(
                "routeA", "Route A edited", "polyA-edited", "Renamed Stand", 10.05);
        try {
            CorridorSaveRepository.save(context, database, editA);
            fail("Route edit must be rejected while an active trip uses the route.");
        } catch (CorridorSaveRepository.RouteInUseException expected) {
            assertNotNull(expected.getMessage());
        }

        RouteEntity routeAAfter = database.routeDao().getRouteByIdSync("routeA");
        assertNotNull(routeAAfter);
        assertEquals("Route A", routeAAfter.routeName);
        assertEquals("polyA", routeAAfter.routePolylineEncoded);
        List<RouteStopEntity> routeAStopsAfter =
                database.routeDao().getRouteStopsSync("routeA");
        assertEquals(2, routeAStopsAfter.size());
        assertEquals("s1", routeAStopsAfter.get(0).stopId);
        assertEquals("s2", routeAStopsAfter.get(1).stopId);
        StopEntity sharedAfter = database.stopDao().getByIdSync("s1");
        assertNotNull(sharedAfter);
        assertEquals("Shared Stand", sharedAfter.stopName);
        assertEquals(10.0, sharedAfter.latitude, 0.0);
        assertEquals(2, database.stopDao().countSync());

        assertEquals(CorridorSaveRepository.DeleteResult.ROUTE_IN_USE,
                CorridorSaveRepository.deleteRoute(context, database, "routeA"));
        assertNotNull(database.routeDao().getRouteByIdSync("routeA"));

        // An unrelated route remains editable and deletable, and route deletion never removes
        // shared global stop rows.
        CorridorSaveRepository.SaveResult editB = CorridorSaveRepository.save(
                context,
                database,
                routeEditRequest("routeB", "Route B edited", "polyB-edited", "B Stand", 10.02));
        assertEquals("routeB", editB.routeId);
        RouteEntity routeBAfter = database.routeDao().getRouteByIdSync("routeB");
        assertNotNull(routeBAfter);
        assertEquals("Route B edited", routeBAfter.routeName);
        assertEquals("polyB-edited", routeBAfter.routePolylineEncoded);
        assertNotNull(database.stopDao().getByIdSync("s1"));
        assertNotNull(database.stopDao().getByIdSync("s2"));

        assertEquals(CorridorSaveRepository.DeleteResult.DELETED,
                CorridorSaveRepository.deleteRoute(context, database, "routeB"));
        assertNull(database.routeDao().getRouteByIdSync("routeB"));
        assertNotNull(database.stopDao().getByIdSync("s1"));
        assertNotNull(database.stopDao().getByIdSync("s2"));
        assertEquals(CorridorSaveRepository.DeleteResult.MISSING,
                CorridorSaveRepository.deleteRoute(context, database, "routeB"));
        assertNotNull(database.tripDao().getByIdSync(activeTripId));
    }

    @Test
    public void pendingRecoverySnapshotBlocksInterruptedRouteUntilResolved() {
        StopEntity first = stop("s1", "First", "S1", StopType.STAND, true,
                10.0, 76.3, 90, "seed");
        StopEntity second = stop("s2", "Second", null, StopType.PASSING_STOP, false,
                10.01, 76.3, 25, "seed");
        database.stopDao().upsertAll(Arrays.asList(first, second));
        database.routeDao().upsertRoute(new RouteEntity(
                "routeA", "Route A", "s1", "s2", 1.1, 150L, "polyA", "OSM", 1000L));
        database.routeDao().upsertRouteStops(Arrays.asList(
                new RouteStopEntity("routeA", "s1", 0, 0.0, 0L, true),
                new RouteStopEntity("routeA", "s2", 1, 1.1, 150L, true)));

        long interruptedTripId = database.tripDao().insert(
                tripForRoute("routeA", JourneyStatus.INTERRUPTED));
        TrackingRecoveryStore.RecoveryState pending =
                new TrackingRecoveryStore.RecoveryState();
        pending.tripId = interruptedTripId;
        pending.routeId = "routeA";
        pending.journeyStatus = JourneyStatus.INTERRUPTED.name();
        pending.liveJourneyStatus = JourneyStatus.ACTIVE.name();
        TrackingRecoveryStore.save(context, pending);
        try {
            CorridorSaveRepository.SaveRequest edit = routeEditRequest(
                    "routeA", "Route A edited", "polyA-edited", "Renamed", 10.05);
            try {
                CorridorSaveRepository.save(context, database, edit);
                fail("Pending recovery snapshot must keep the route protected.");
            } catch (CorridorSaveRepository.RouteInUseException expected) {
                assertNotNull(expected.getMessage());
            }
            assertEquals(CorridorSaveRepository.DeleteResult.ROUTE_IN_USE,
                    CorridorSaveRepository.deleteRoute(context, database, "routeA"));
            RouteEntity unchanged = database.routeDao().getRouteByIdSync("routeA");
            assertNotNull(unchanged);
            assertEquals("Route A", unchanged.routeName);

            // Resolving that trip clears only its recovery snapshot and permits editing again.
            TrackingRecoveryStore.clear(context, interruptedTripId);
            CorridorSaveRepository.SaveResult applied = CorridorSaveRepository.save(
                    context,
                    database,
                    routeEditRequest("routeA", "Route A edited", "polyA-edited",
                            "Renamed", 10.05));
            assertEquals("routeA", applied.routeId);
            RouteEntity edited = database.routeDao().getRouteByIdSync("routeA");
            assertNotNull(edited);
            assertEquals("Route A edited", edited.routeName);
            assertNotNull(database.stopDao().getByIdSync("s1"));
            assertNotNull(database.stopDao().getByIdSync("s2"));
        } finally {
            TrackingRecoveryStore.clear(context, interruptedTripId);
        }
    }

    @Test
    public void completedTripHistoryBlocksDeletionAndPreservesAllReferences() {
        StopEntity first = stop("s1", "First Stand", "S1", StopType.STAND, true,
                10.0, 76.3, 90, "seed");
        StopEntity second = stop("s2", "Second Stop", null, StopType.PASSING_STOP, false,
                10.01, 76.3, 25, "seed");
        database.stopDao().upsertAll(Arrays.asList(first, second));
        database.routeDao().upsertRoute(new RouteEntity(
                "routeHistory", "Route History", "s1", "s2", 1.1, 150L, "polyH", "OSM", 1000L));
        database.routeDao().upsertRouteStops(Arrays.asList(
                new RouteStopEntity("routeHistory", "s1", 0, 0.0, 0L, true),
                new RouteStopEntity("routeHistory", "s2", 1, 1.1, 150L, true)));
        long busId = database.busDao().insert(new BusEntity(
                "Bus History", "KL01", Operator.KSRTC, ServiceClass.ORD, 420, null));
        database.busDao().insertBusRoute(new BusRouteEntity(busId, "routeHistory"));

        long tripId = database.tripDao().insert(
                tripForRoute("routeHistory", JourneyStatus.COMPLETED));
        StopTimeLogEntity log = new StopTimeLogEntity(
                tripId,
                "s1",
                1_000L,
                2_000L,
                null,
                null,
                null,
                1_000L,
                2_000L,
                0L,
                0L,
                HaltReason.NONE,
                null,
                false,
                "First Stand",
                "S1",
                "STAND");
        long logId = database.stopTimeLogDao().insert(log);
        long sampleId = database.tripTelemetryDao().insert(new TripTelemetrySampleEntity(
                tripId,
                1_500L,
                0.5,
                0.45,
                25.0,
                5.0,
                90.0,
                "s1",
                0));
        long suggestionId = database.journeySuggestionDao().insert(new JourneySuggestionEntity(
                "routeHistory",
                "s1",
                "s2",
                1_000L,
                9_000L,
                300L,
                25.0,
                40.0,
                0.8,
                0.9,
                10,
                JourneySuggestionEntity.STATUS_CONFIRMED,
                500L,
                tripId));

        assertEquals(1, database.tripDao().countTripsByRouteIdSync("routeHistory"));
        assertEquals(CorridorSaveRepository.DeleteResult.ROUTE_HAS_HISTORY,
                CorridorSaveRepository.deleteRoute(context, database, "routeHistory"));

        RouteEntity routeAfter = database.routeDao().getRouteByIdSync("routeHistory");
        assertNotNull(routeAfter);
        assertEquals("Route History", routeAfter.routeName);
        TripEntity tripAfter = database.tripDao().getByIdSync(tripId);
        assertNotNull(tripAfter);
        assertEquals("routeHistory", tripAfter.routeId);
        assertEquals(JourneyStatus.COMPLETED, tripAfter.journeyStatus);
        assertEquals(1, database.tripDao().countSync());
        List<StopTimeLogEntity> logs = database.stopTimeLogDao().getLogsForTripSync(tripId);
        assertEquals(1, logs.size());
        assertEquals(logId, logs.get(0).logId);
        assertEquals("First Stand", logs.get(0).stopNameSnapshot);
        List<TripTelemetrySampleEntity> samples =
                database.tripTelemetryDao().getSamplesForTripSync(tripId);
        assertEquals(1, samples.size());
        assertEquals(sampleId, samples.get(0).sampleId);
        assertEquals(25.0, samples.get(0).speedKmh, 0.0);
        JourneySuggestionEntity suggestion =
                database.journeySuggestionDao().getByIdSync(suggestionId);
        assertNotNull(suggestion);
        assertEquals("routeHistory", suggestion.routeId);
        assertEquals(Long.valueOf(tripId), suggestion.confirmedTripId);
        assertEquals(JourneySuggestionEntity.STATUS_CONFIRMED, suggestion.status);
        assertEquals(1, database.busDao().getBusesByRouteSync("routeHistory").size());
        assertNotNull(database.stopDao().getByIdSync("s1"));
        assertNotNull(database.stopDao().getByIdSync("s2"));
    }

    @Test
    public void cancelledAndInterruptedHistoryAlsoBlockDeletionAndRemainIntact() {
        StopEntity first = stop("s1", "First Stop", null, StopType.PASSING_STOP, false,
                10.0, 76.3, 25, "seed");
        StopEntity second = stop("s2", "Second Stop", null, StopType.PASSING_STOP, false,
                10.01, 76.3, 25, "seed");
        database.stopDao().upsertAll(Arrays.asList(first, second));
        database.routeDao().upsertRoute(new RouteEntity(
                "routeCancelled", "Route Cancelled", "s1", "s2", 1.1, 150L, "polyC",
                "OSM", 1000L));
        database.routeDao().upsertRoute(new RouteEntity(
                "routeInterrupted", "Route Interrupted", "s1", "s2", 1.1, 150L, "polyI",
                "OSM", 1000L));
        long cancelledTripId = database.tripDao().insert(
                tripForRoute("routeCancelled", JourneyStatus.CANCELLED));
        long interruptedTripId = database.tripDao().insert(
                tripForRoute("routeInterrupted", JourneyStatus.INTERRUPTED));

        assertEquals(1, database.tripDao().countTripsByRouteIdSync("routeCancelled"));
        assertEquals(1, database.tripDao().countTripsByRouteIdSync("routeInterrupted"));
        assertEquals(CorridorSaveRepository.DeleteResult.ROUTE_HAS_HISTORY,
                CorridorSaveRepository.deleteRoute(context, database, "routeCancelled"));
        assertEquals(CorridorSaveRepository.DeleteResult.ROUTE_HAS_HISTORY,
                CorridorSaveRepository.deleteRoute(context, database, "routeInterrupted"));

        assertNotNull(database.routeDao().getRouteByIdSync("routeCancelled"));
        assertNotNull(database.routeDao().getRouteByIdSync("routeInterrupted"));
        TripEntity cancelledAfter = database.tripDao().getByIdSync(cancelledTripId);
        assertNotNull(cancelledAfter);
        assertEquals(JourneyStatus.CANCELLED, cancelledAfter.journeyStatus);
        TripEntity interruptedAfter = database.tripDao().getByIdSync(interruptedTripId);
        assertNotNull(interruptedAfter);
        assertEquals(JourneyStatus.INTERRUPTED, interruptedAfter.journeyStatus);
        assertEquals(2, database.tripDao().countSync());
    }

    @Test
    public void routeWithoutHistoryDeletesWithoutRemovingSharedStopsBusesOrOtherRoute() {
        StopEntity first = stop("s1", "Shared Stand", "S1", StopType.STAND, true,
                10.0, 76.3, 90, "seed");
        StopEntity second = stop("s2", "Shared Stop", null, StopType.PASSING_STOP, false,
                10.01, 76.3, 25, "seed");
        database.stopDao().upsertAll(Arrays.asList(first, second));
        database.routeDao().upsertRoute(new RouteEntity(
                "routeEmpty", "Route Empty", "s1", "s2", 1.1, 150L, "polyE", "OSM", 1000L));
        database.routeDao().upsertRoute(new RouteEntity(
                "routeOther", "Route Other", "s1", "s2", 1.1, 150L, "polyO", "OSM", 1000L));
        database.routeDao().upsertRouteStops(Arrays.asList(
                new RouteStopEntity("routeEmpty", "s1", 0, 0.0, 0L, true),
                new RouteStopEntity("routeEmpty", "s2", 1, 1.1, 150L, true)));
        database.routeDao().upsertRouteStops(Arrays.asList(
                new RouteStopEntity("routeOther", "s1", 0, 0.0, 0L, true),
                new RouteStopEntity("routeOther", "s2", 1, 1.1, 150L, true)));
        long sharedBusId = database.busDao().insert(new BusEntity(
                "Shared Bus", "KL02", Operator.PRIVATE, ServiceClass.LS, 420, null));
        database.busDao().insertBusRoute(new BusRouteEntity(sharedBusId, "routeEmpty"));
        database.busDao().insertBusRoute(new BusRouteEntity(sharedBusId, "routeOther"));

        assertEquals(0, database.tripDao().countTripsByRouteIdSync("routeEmpty"));
        assertEquals(CorridorSaveRepository.DeleteResult.DELETED,
                CorridorSaveRepository.deleteRoute(context, database, "routeEmpty"));

        assertNull(database.routeDao().getRouteByIdSync("routeEmpty"));
        assertTrue(database.routeDao().getRouteStopsSync("routeEmpty").isEmpty());
        assertNotNull(database.stopDao().getByIdSync("s1"));
        assertNotNull(database.stopDao().getByIdSync("s2"));
        BusEntity busAfter = database.busDao().getByIdSync(sharedBusId);
        assertNotNull(busAfter);
        assertEquals("Shared Bus", busAfter.displayName);
        assertTrue(database.busDao().getBusesByRouteSync("routeEmpty").isEmpty());
        assertNotNull(database.routeDao().getRouteByIdSync("routeOther"));
        assertEquals(2, database.routeDao().getRouteStopsSync("routeOther").size());
        assertEquals(1, database.busDao().getBusesByRouteSync("routeOther").size());
    }

    @Test
    public void missingRouteDeletionRemainsIdempotentlyMissing() {
        assertEquals(CorridorSaveRepository.DeleteResult.MISSING,
                CorridorSaveRepository.deleteRoute(context, database, null));
        assertEquals(CorridorSaveRepository.DeleteResult.MISSING,
                CorridorSaveRepository.deleteRoute(context, database, "   "));
        assertEquals(CorridorSaveRepository.DeleteResult.MISSING,
                CorridorSaveRepository.deleteRoute(context, database, "no-such-route"));
    }

    private static CorridorSaveRepository.SaveRequest routeEditRequest(
            String routeId,
            String routeName,
            String polyline,
            String firstStopName,
            double firstStopLatitude) {
        return new CorridorSaveRepository.SaveRequest(
                routeId,
                routeName,
                polyline,
                1.2,
                160L,
                "OSM",
                2_000L,
                Arrays.asList(
                        new CorridorSaveRepository.StopDraft(
                                "s1",
                                firstStopName,
                                "S1",
                                StopType.STAND,
                                true,
                                firstStopLatitude,
                                76.3,
                                true,
                                "manual_place_projected",
                                "manual",
                                0.0,
                                0L),
                        new CorridorSaveRepository.StopDraft(
                                "s2",
                                "Second",
                                null,
                                StopType.PASSING_STOP,
                                false,
                                10.01,
                                76.3,
                                true,
                                "mapped_bus_stop",
                                "seed",
                                1.2,
                                160L)),
                null);
    }

    private static TripEntity tripForRoute(String routeId, JourneyStatus status) {
        return new TripEntity(
                routeId,
                null,
                Operator.KSRTC,
                ServiceClass.ORD,
                "s1",
                "s2",
                "s1",
                null,
                status,
                1_000L,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                EtaEstimateSource.SERVICE_CLASS_BASELINE,
                0.5,
                2,
                0L,
                0L,
                0L,
                0.0,
                0.0,
                0L,
                false,
                false);
    }

    @Test
    public void rejectsDuplicateStopIdsBeforeWriting() {
        database.stopDao().upsert(stop("only", "Only Stop", null, StopType.STAND, true,
                10.0, 76.3, 90, "seed"));

        try {
            CorridorSaveRepository.save(
                    database,
                    new CorridorSaveRepository.SaveRequest(
                            "routeX",
                            "Route X",
                            "poly",
                            1.0,
                            100L,
                            "OSM",
                            1_000L,
                            Arrays.asList(
                                    new CorridorSaveRepository.StopDraft(
                                            "only", "Only Stop", null, StopType.STAND, true,
                                            10.0, 76.3, true, "mapped_bus_stop", "seed",
                                            0.0, 0L),
                                    new CorridorSaveRepository.StopDraft(
                                            "only", "Duplicate", null, StopType.PASSING_STOP,
                                            false, 10.01, 76.3, true, "mapped_bus_stop",
                                            "seed", 1.0, 100L)),
                            null));
            fail("Duplicate stop ids must be rejected.");
        } catch (IllegalArgumentException expected) {
            assertNotNull(expected.getMessage());
        }

        assertNull(database.routeDao().getRouteByIdSync("routeX"));
        assertEquals(1, database.stopDao().countSync());
    }

    private static StopEntity stop(String id, String name, String code, StopType type,
                                   boolean fareStage, double latitude, double longitude,
                                   int dwellSec, String source) {
        return new StopEntity(id, name, code, type, fareStage, latitude, longitude,
                dwellSec, null, source, true, "mapped_bus_stop");
    }
}
