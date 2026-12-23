package com.titandev.runtime.data.local;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.room.Room;
import androidx.room.RoomDatabase;
import androidx.sqlite.db.SupportSQLiteDatabase;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.titandev.runtime.data.local.entity.RouteEntity;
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
import com.titandev.runtime.domain.StopTimeEditRules;
import com.titandev.runtime.domain.StopType;
import com.titandev.runtime.domain.TripArrivalStatus;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.Arrays;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

@RunWith(AndroidJUnit4.class)
public class StopTimeEditRepositoryTest {

    private static final long REQUESTED = 100_000L;
    private static final long EXPECTED = 500_000L;

    private AppDatabase database;
    private long tripId;
    private long logId;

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
                stop("stop_origin", "Origin", "ORG"),
                stop("stop_dest", "Destination", "DST")));
        database.routeDao().upsertRoute(new RouteEntity(
                "route_1", "Route One", "stop_origin", "stop_dest",
                10.0, 1_800L, null, "seed", 1_000L));

        TripEntity trip = new TripEntity(
                "route_1",
                null,
                Operator.KSRTC,
                ServiceClass.LS,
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
                EXPECTED,
                null,
                EXPECTED,
                null,
                EXPECTED,
                0,
                EtaEstimateSource.SERVICE_CLASS_BASELINE,
                0.8,
                2,
                500L,
                10L,
                0L,
                30.0,
                45.0,
                1_800L,
                false,
                false);
        tripId = database.tripDao().insert(trip);

        StopTimeLogEntity log = new StopTimeLogEntity(
                tripId,
                "stop_dest",
                EXPECTED,
                EXPECTED,
                null,
                null,
                null,
                EXPECTED - 10_000L,
                EXPECTED,
                450L,
                0L,
                10L,
                0L,
                10L,
                HaltReason.NONE,
                null,
                false,
                true,
                "INFERRED_PASSAGE",
                "Destination",
                "DST",
                StopType.STAND.name());
        logId = database.stopTimeLogDao().insert(log);

        database.tripTelemetryDao().insert(new TripTelemetrySampleEntity(
                tripId, EXPECTED - 20_000L, 9.0, 0.9, 32.0, 10.0, 80.0,
                "stop_dest", 1));
    }

    @After
    public void tearDown() {
        database.close();
    }

    private static StopEntity stop(String id, String name, String code) {
        return new StopEntity(id, name, code, StopType.STAND, false,
                10.0, 76.0, 30, null, "test", true, "mapped_bus_stop");
    }

    @Test
    public void applyingEditTransactionUpdatesLogTripAndStoresLogScopedCorrection() {
        long lateReach = EXPECTED + TripArrivalStatus.ON_TIME_TOLERANCE_MILLIS + 1L;
        long lateLeave = lateReach + 15_000L;

        StopTimeEditRepository.EditResult result = StopTimeEditRepository.applyEdit(
                database,
                tripId,
                logId,
                lateReach,
                lateLeave,
                HaltReason.TRAFFIC_BLOCK,
                10.5,
                76.3);

        assertEquals(StopTimeEditRepository.EditResult.APPLIED, result);

        StopTimeLogEntity storedLog = database.stopTimeLogDao().getByIdSync(logId);
        assertNotNull(storedLog);
        assertEquals(lateReach, storedLog.actualReachMillis);
        assertEquals(lateLeave, storedLog.actualLeaveMillis);
        assertEquals(15L, storedLog.dwellSec);
        assertEquals(HaltReason.TRAFFIC_BLOCK, storedLog.haltReason);
        assertTrue(storedLog.isManuallyEdited);
        assertFalse(storedLog.isPassageInferred);
        assertEquals(StopTimeEditRules.SOURCE_MANUAL, storedLog.timingSource);
        assertTrue(StopTimeEditRules.hasLogLocationCorrection(storedLog));
        assertEquals(Double.valueOf(10.5), storedLog.correctedLatitude);
        assertEquals(Double.valueOf(76.3), storedLog.correctedLongitude);

        TripEntity storedTrip = database.tripDao().getByIdSync(tripId);
        assertNotNull(storedTrip);
        // Previous logged dwell was 10s; new dwell is 15s.
        assertEquals(15L, storedTrip.totalStopDwellSec);
        assertEquals(Long.valueOf(lateReach), storedTrip.actualArrivalMillis);
        assertEquals(Long.valueOf(lateLeave), storedTrip.actualCompletionMillis);
        assertEquals(Integer.valueOf(1), storedTrip.arrivalDeviationMinutes);
        assertTrue(TripArrivalStatus.evaluate(storedTrip).isLate());

        // Historical correction is log-scoped: the shared stop row used by other routes keeps
        // its original name and coordinates.
        StopEntity storedStop = database.stopDao().getByIdSync("stop_dest");
        assertNotNull(storedStop);
        assertEquals(10.0, storedStop.latitude, 1e-9);
        assertEquals(76.0, storedStop.longitude, 1e-9);
        assertTrue(storedStop.hasCoordinates);
        assertEquals("mapped_bus_stop", storedStop.coordinateStatus);
        assertEquals("Destination", storedStop.stopName);

        StopTimeLogRow row = database.stopTimeLogDao().getLogRowsForTripSync(tripId).get(0);
        assertNotNull(row);
        assertNotNull(row.log);
        assertEquals(row.log.logId, logId);
        assertEquals(Double.valueOf(10.5), row.log.correctedLatitude);
        assertEquals(Double.valueOf(76.3), row.log.correctedLongitude);
        assertEquals("Destination", row.stopName);

        // Media/telemetry is not modified by a manual stop edit.
        assertEquals(1, database.tripTelemetryDao().getSamplesForTripSync(tripId).size());
    }

    @Test
    public void editingTimesWithoutLocationKeepsExistingLogScopedCorrection() {
        long reach = EXPECTED + 5_000L;
        long leave = EXPECTED + 20_000L;
        assertEquals(StopTimeEditRepository.EditResult.APPLIED,
                StopTimeEditRepository.applyEdit(
                        database, tripId, logId, reach, leave,
                        HaltReason.NONE, 10.5, 76.3));
        assertEquals(StopTimeEditRepository.EditResult.APPLIED,
                StopTimeEditRepository.applyEdit(
                        database, tripId, logId, reach + 1_000L, leave + 1_000L,
                        HaltReason.BOARDING_DWELL, null, null));

        StopTimeLogEntity storedLog = database.stopTimeLogDao().getByIdSync(logId);
        assertNotNull(storedLog);
        assertEquals(reach + 1_000L, storedLog.actualReachMillis);
        assertEquals(Double.valueOf(10.5), storedLog.correctedLatitude);
        assertEquals(Double.valueOf(76.3), storedLog.correctedLongitude);
        StopEntity sharedStop = database.stopDao().getByIdSync("stop_dest");
        assertNotNull(sharedStop);
        assertEquals(10.0, sharedStop.latitude, 1e-9);
        assertEquals(76.0, sharedStop.longitude, 1e-9);
    }

    @Test
    public void invalidLocationOrTimingLeavesPersistedRowsUnchanged() {
        long validReach = EXPECTED + 5_000L;
        long validLeave = EXPECTED + 15_000L;

        StopTimeEditRepository.EditResult badLocation = StopTimeEditRepository.applyEdit(
                database, tripId, logId, validReach, validLeave,
                HaltReason.UNEXPECTED_HALT, 0.0, 0.0);
        assertEquals(StopTimeEditRepository.EditResult.INVALID_LOCATION, badLocation);

        StopTimeEditRepository.EditResult badLeave = StopTimeEditRepository.applyEdit(
                database, tripId, logId, validLeave, validReach,
                HaltReason.NONE, 11.0, 77.0);
        assertEquals(StopTimeEditRepository.EditResult.LEAVE_BEFORE_REACH, badLeave);

        StopTimeEditRepository.EditResult badReach = StopTimeEditRepository.applyEdit(
                database, tripId, logId, 0L, validLeave,
                HaltReason.NONE, null, null);
        assertEquals(StopTimeEditRepository.EditResult.INVALID_REACH, badReach);

        StopTimeEditRepository.EditResult missingLog = StopTimeEditRepository.applyEdit(
                database, tripId, 999_999L, validReach, validLeave,
                HaltReason.NONE, null, null);
        assertEquals(StopTimeEditRepository.EditResult.MISSING_TRIP_OR_LOG, missingLog);

        StopTimeLogEntity storedLog = database.stopTimeLogDao().getByIdSync(logId);
        assertNotNull(storedLog);
        assertEquals(EXPECTED - 10_000L, storedLog.actualReachMillis);
        assertEquals(EXPECTED, storedLog.actualLeaveMillis);
        assertEquals(10L, storedLog.dwellSec);
        assertEquals(HaltReason.NONE, storedLog.haltReason);
        assertFalse(storedLog.isManuallyEdited);
        assertTrue(storedLog.isPassageInferred);
        assertEquals("INFERRED_PASSAGE", storedLog.timingSource);

        TripEntity storedTrip = database.tripDao().getByIdSync(tripId);
        assertNotNull(storedTrip);
        assertEquals(10L, storedTrip.totalStopDwellSec);
        assertEquals(Long.valueOf(EXPECTED), storedTrip.actualArrivalMillis);
        assertEquals(Long.valueOf(EXPECTED), storedTrip.actualCompletionMillis);
        assertEquals(Integer.valueOf(0), storedTrip.arrivalDeviationMinutes);

        StopEntity storedStop = database.stopDao().getByIdSync("stop_dest");
        assertNotNull(storedStop);
        assertEquals(10.0, storedStop.latitude, 1e-9);
        assertEquals(76.0, storedStop.longitude, 1e-9);
        assertEquals("mapped_bus_stop", storedStop.coordinateStatus);
    }
}
