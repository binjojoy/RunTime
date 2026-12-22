package com.titandev.runtime.data.local;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.room.Room;
import androidx.room.RoomDatabase;
import androidx.sqlite.db.SupportSQLiteDatabase;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.titandev.runtime.data.local.entity.BusEntity;
import com.titandev.runtime.data.local.entity.JourneySuggestionEntity;
import com.titandev.runtime.data.local.entity.RouteEntity;
import com.titandev.runtime.data.local.entity.RouteStopEntity;
import com.titandev.runtime.data.local.entity.StopEntity;
import com.titandev.runtime.data.local.entity.StopTimeLogEntity;
import com.titandev.runtime.data.local.entity.TripEntity;
import com.titandev.runtime.data.local.entity.TripTelemetrySampleEntity;
import com.titandev.runtime.domain.EtaEstimateSource;
import com.titandev.runtime.domain.HaltReason;
import com.titandev.runtime.domain.JourneyStatus;
import com.titandev.runtime.domain.Operator;
import com.titandev.runtime.domain.ServiceClass;
import com.titandev.runtime.domain.StopType;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

@RunWith(AndroidJUnit4.class)
public class TripHistoryRepositoryTest {

    private static final long REQUESTED = 1_000_000L;
    private static final long EXPECTED = REQUESTED + 600_000L;
    private static final long COMPLETION = EXPECTED + 30_000L;

    private AppDatabase database;
    private long busId;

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
        database.stopDao().upsertAll(Arrays.asList(
                stop("stop_origin", "Origin", "ORG", StopType.STAND),
                stop("stop_dest", "Destination", "DST", StopType.MAJOR_HUB),
                stop("stop_other", "Other", "OTH", StopType.PASSING_STOP)));
        database.routeDao().upsertRoute(new RouteEntity(
                "route_1", "Route One", "stop_origin", "stop_dest",
                10.0, 1_800L, null, "seed", 1_000L));
        database.routeDao().upsertRouteStops(Arrays.asList(
                new RouteStopEntity("route_1", "stop_origin", 0, 0.0, 0L, true),
                new RouteStopEntity("route_1", "stop_dest", 1, 10.0, 1_800L, true)));
        busId = database.busDao().insert(new BusEntity(
                "Bus One", "KL01AB1234", Operator.KSRTC, ServiceClass.ORD, 420, null));
        database.busDao().insertBusRoute(
                new com.titandev.runtime.data.local.entity.BusRouteEntity(busId, "route_1"));
    }

    @After
    public void tearDown() {
        database.close();
    }

    private static StopEntity stop(String id, String name, String code, StopType type) {
        return new StopEntity(id, name, code, type, false,
                10.0, 76.0, 30, null, "test", true, "mapped_bus_stop");
    }

    private long insertTrip(String routeId) {
        TripEntity trip = new TripEntity(
                routeId,
                busId,
                Operator.KSRTC,
                ServiceClass.ORD,
                "stop_origin",
                "stop_dest",
                "stop_origin",
                null,
                JourneyStatus.COMPLETED,
                REQUESTED,
                null,
                null,
                null,
                null,
                COMPLETION,
                null,
                EXPECTED,
                null,
                EXPECTED,
                0,
                EtaEstimateSource.SERVICE_CLASS_BASELINE,
                0.8,
                2,
                500L,
                30L,
                0L,
                30.0,
                45.0,
                1_800L,
                false,
                false);
        return database.tripDao().insert(trip);
    }

    private long insertLog(long tripId, String stopId) {
        StopTimeLogEntity log = new StopTimeLogEntity(
                tripId,
                stopId,
                EXPECTED - 60_000L,
                EXPECTED,
                null,
                null,
                null,
                EXPECTED - 5_000L,
                EXPECTED,
                400L,
                0L,
                0L,
                0L,
                5L,
                HaltReason.NONE,
                null,
                false,
                false,
                "OBSERVED",
                "Stop",
                null,
                StopType.STAND.name());
        return database.stopTimeLogDao().insert(log);
    }

    private long insertTelemetry(long tripId) {
        return database.tripTelemetryDao().insert(new TripTelemetrySampleEntity(
                tripId, EXPECTED - 30_000L, 8.0, 0.8, 35.0, 12.0, 90.0,
                "stop_dest", 1));
    }

    private long insertSuggestion(long confirmedTripId) {
        return database.journeySuggestionDao().insert(new JourneySuggestionEntity(
                "route_1",
                "stop_origin",
                "stop_dest",
                REQUESTED,
                COMPLETION,
                500L,
                30.0,
                45.0,
                0.8,
                0.9,
                20,
                JourneySuggestionEntity.STATUS_CONFIRMED,
                REQUESTED + 10_000L,
                confirmedTripId));
    }

    @Test
    public void deleteTripRemovesOnlyTripDataAndPreservesSavedRouteBusStopsAndOtherTrips() {
        long tripToDelete = insertTrip("route_1");
        long otherTrip = insertTrip("route_1");
        insertLog(tripToDelete, "stop_dest");
        insertTelemetry(tripToDelete);
        long otherLog = insertLog(otherTrip, "stop_dest");
        insertTelemetry(otherTrip);
        long suggestionId = insertSuggestion(tripToDelete);

        TripHistoryRepository.DeleteResult result =
                TripHistoryRepository.deleteTrip(database, tripToDelete);

        assertEquals(TripHistoryRepository.DeleteResult.DELETED, result);
        assertNull(database.tripDao().getByIdSync(tripToDelete));
        assertTrue(database.stopTimeLogDao().getLogsForTripSync(tripToDelete).isEmpty());
        assertTrue(database.tripTelemetryDao().getSamplesForTripSync(tripToDelete).isEmpty());

        // Other journeys and their logs/samples are untouched.
        assertNotNull(database.tripDao().getByIdSync(otherTrip));
        assertEquals(1, database.stopTimeLogDao().getLogsForTripSync(otherTrip).size());
        assertEquals(otherLog,
                database.stopTimeLogDao().getLogsForTripSync(otherTrip).get(0).logId);
        assertEquals(1, database.tripTelemetryDao().getSamplesForTripSync(otherTrip).size());

        // Confirmed suggestion record stays local, but no longer points at the deleted trip.
        JourneySuggestionEntity suggestion =
                database.journeySuggestionDao().getByIdSync(suggestionId);
        assertNotNull(suggestion);
        assertNull(suggestion.confirmedTripId);
        assertEquals(JourneySuggestionEntity.STATUS_CONFIRMED, suggestion.status);

        // Saved routes, stops, buses, route stops and bus_routes associations survive.
        assertNotNull(database.routeDao().getRouteByIdSync("route_1"));
        assertNotNull(database.stopDao().getByIdSync("stop_origin"));
        assertNotNull(database.stopDao().getByIdSync("stop_dest"));
        assertNotNull(database.stopDao().getByIdSync("stop_other"));
        assertNotNull(database.busDao().getByIdSync(busId));
        assertEquals(2, database.routeDao().getRouteStopsSync("route_1").size());
        List<com.titandev.runtime.data.local.entity.BusRouteEntity> links =
                database.busDao().getRouteLinksForBusSync(busId);
        assertEquals(1, links.size());
        assertEquals("route_1", links.get(0).routeId);
    }

    @Test
    public void deleteMissingTripIsIdempotentAndStillClearsDanglingSuggestionReference() {
        long suggestionId = insertSuggestion(999L);

        TripHistoryRepository.DeleteResult first =
                TripHistoryRepository.deleteTrip(database, 999L);
        TripHistoryRepository.DeleteResult second =
                TripHistoryRepository.deleteTrip(database, 999L);
        TripHistoryRepository.DeleteResult invalid =
                TripHistoryRepository.deleteTrip(database, 0L);

        assertEquals(TripHistoryRepository.DeleteResult.ALREADY_MISSING, first);
        assertEquals(TripHistoryRepository.DeleteResult.ALREADY_MISSING, second);
        assertEquals(TripHistoryRepository.DeleteResult.ALREADY_MISSING, invalid);

        JourneySuggestionEntity suggestion =
                database.journeySuggestionDao().getByIdSync(suggestionId);
        assertNotNull(suggestion);
        assertNull(suggestion.confirmedTripId);
        assertEquals(0, database.tripDao().countSync());
        assertNotNull(database.routeDao().getRouteByIdSync("route_1"));
        assertNotNull(database.busDao().getByIdSync(busId));
        assertEquals(1, database.busDao().getRouteLinksForBusSync(busId).size());
    }
}
