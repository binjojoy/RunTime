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
import com.titandev.runtime.data.export.TripExportFormatter;
import com.titandev.runtime.domain.EtaEstimateSource;
import com.titandev.runtime.domain.HaltReason;
import com.titandev.runtime.domain.JourneyOutcome;
import com.titandev.runtime.domain.JourneyStatus;
import com.titandev.runtime.domain.Operator;
import com.titandev.runtime.domain.ServiceClass;
import com.titandev.runtime.domain.StopTimeEditRules;
import com.titandev.runtime.domain.StopType;
import com.titandev.runtime.domain.TripAnalytics;
import com.titandev.runtime.domain.TripArrivalStatus;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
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
    public void partialJourneyAlightingEditSyncsTripAndExportsWhileDestinationEditDoesNot()
            throws IOException {
        database.stopDao().upsertAll(Collections.singletonList(stop("stop_mid", "Mid Stop", "MID")));

        long oldAlighting = REQUESTED + 100_000L;
        TripEntity partial = new TripEntity(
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
                null,
                null,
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
        partial.journeyOutcome = JourneyOutcome.ALIGHTED_EARLY;
        partial.alightingStopId = "stop_mid";
        partial.actualAlightingMillis = oldAlighting;
        partial.actualCompletionMillis = oldAlighting;
        partial.totalStopDwellSec = 10L;
        long partialTripId = database.tripDao().insert(partial);

        StopTimeLogEntity alightingLog = new StopTimeLogEntity(
                partialTripId,
                "stop_mid",
                EXPECTED - 50_000L,
                EXPECTED - 20_000L,
                null,
                null,
                null,
                oldAlighting,
                oldAlighting + 10_000L,
                300L,
                0L,
                10L,
                0L,
                10L,
                HaltReason.BOARDING_DWELL,
                null,
                false,
                false,
                "OBSERVED",
                "Mid Stop",
                "MID",
                StopType.STAND.name());
        long alightingLogId = database.stopTimeLogDao().insert(alightingLog);

        StopTimeLogEntity destinationLog = new StopTimeLogEntity(
                partialTripId,
                "stop_dest",
                EXPECTED,
                EXPECTED + 10_000L,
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
        long destinationLogId = database.stopTimeLogDao().insert(destinationLog);

        long editedReach = REQUESTED + 200_000L;
        long editedLeave = editedReach + 30_000L;
        assertEquals(StopTimeEditRepository.EditResult.APPLIED,
                StopTimeEditRepository.applyEdit(
                        database, partialTripId, alightingLogId,
                        editedReach, editedLeave, HaltReason.NONE, null, null));

        StopTimeLogEntity storedAlightingLog =
                database.stopTimeLogDao().getByIdSync(alightingLogId);
        assertNotNull(storedAlightingLog);
        assertEquals(editedReach, storedAlightingLog.actualReachMillis);
        assertEquals(editedLeave, storedAlightingLog.actualLeaveMillis);
        assertEquals(30L, storedAlightingLog.dwellSec);
        assertTrue(storedAlightingLog.isManuallyEdited);
        assertEquals(StopTimeEditRules.SOURCE_MANUAL, storedAlightingLog.timingSource);

        TripEntity storedTrip = database.tripDao().getByIdSync(partialTripId);
        assertNotNull(storedTrip);
        assertEquals(Long.valueOf(editedReach), storedTrip.actualAlightingMillis);
        assertEquals(Long.valueOf(editedLeave), storedTrip.actualCompletionMillis);
        assertNull(storedTrip.actualArrivalMillis);
        assertNull(storedTrip.arrivalDeviationMinutes);
        assertEquals(30L, storedTrip.totalStopDwellSec);
        assertTrue(TripArrivalStatus.evaluate(storedTrip).isUnavailable());

        java.util.List<StopTimeLogEntity> logs =
                database.stopTimeLogDao().getLogsForTripSync(partialTripId);
        TripAnalytics analytics = TripAnalytics.from(storedTrip, logs);
        assertEquals(Long.valueOf((editedLeave - REQUESTED) / 1000L),
                analytics.actualDurationSec);
        assertEquals(Long.valueOf((EXPECTED - 50_000L - REQUESTED) / 1000L),
                analytics.expectedDurationSec);
        assertEquals(TripArrivalStatus.Kind.UNAVAILABLE, analytics.arrival.kind);

        RouteEntity route = database.routeDao().getRouteByIdSync("route_1");
        StopEntity origin = database.stopDao().getByIdSync("stop_origin");
        StopEntity destination = database.stopDao().getByIdSync("stop_dest");
        StopEntity alighting = database.stopDao().getByIdSync("stop_mid");
        assertNotNull(route);
        assertNotNull(origin);
        assertNotNull(destination);
        assertNotNull(alighting);
        java.util.List<StopTimeLogRow> rows =
                database.stopTimeLogDao().getLogRowsForTripSync(partialTripId);

        String json = TripExportFormatter.buildJson(
                storedTrip, route, null, origin, destination, alighting, rows,
                Collections.emptyList());
        assertTrue(json.contains("\"actualDurationSec\": 230"));
        assertTrue(json.contains("\"expectedDurationSec\": 350"));
        assertTrue(json.contains("\"actualAlightingMillis\": " + editedReach));
        assertTrue(json.contains("\"actualCompletionMillis\": " + editedLeave));
        assertTrue(json.contains("\"actualArrivalMillis\": null"));
        assertTrue(json.contains("\"arrivalStatus\": \"UNAVAILABLE\""));

        String text = TripExportFormatter.buildText(
                storedTrip, route, null, origin, destination, alighting, rows,
                Collections.emptyList());
        assertTrue(text.contains("Actual duration: 3m 50s"));
        assertTrue(text.contains("Expected duration: 5m 50s"));
        assertTrue(text.contains("Actual arrival: Unavailable"));

        String csv = TripExportFormatter.buildCsv(
                storedTrip, route, null, origin, destination, alighting, rows,
                Collections.emptyList());
        assertTrue(csv.contains("actualDurationSec,230"));
        assertTrue(csv.contains("expectedDurationSec,350"));
        assertTrue(csv.contains("actualAlightingMillis," + editedReach));
        assertTrue(csv.contains("actualArrivalMillis,\n"));

        Map<String, String> entries = readZip(TripExportFormatter.buildBytes(
                com.titandev.runtime.data.export.TripExportFormat.ZIP,
                storedTrip, route, null, origin, destination, alighting, rows,
                Collections.emptyList()));
        assertTrue(entries.get("summary.json").contains("\"actualDurationSec\": 230"));
        assertTrue(entries.get("summary.json").contains("\"expectedDurationSec\": 350"));
        assertTrue(entries.get("summary.txt").contains("Actual duration: 3m 50s"));

        // Editing the planned destination log of the same partial journey still must not
        // fabricate a destination arrival or alter the recorded alighting endpoint.
        long destinationReach = REQUESTED + 350_000L;
        long destinationLeave = destinationReach + 10_000L;
        assertEquals(StopTimeEditRepository.EditResult.APPLIED,
                StopTimeEditRepository.applyEdit(
                        database, partialTripId, destinationLogId,
                        destinationReach, destinationLeave, HaltReason.NONE, null, null));
        StopTimeLogEntity editedDestination =
                database.stopTimeLogDao().getByIdSync(destinationLogId);
        assertNotNull(editedDestination);
        assertEquals(destinationReach, editedDestination.actualReachMillis);
        assertTrue(editedDestination.isManuallyEdited);

        TripEntity afterDestinationEdit = database.tripDao().getByIdSync(partialTripId);
        assertNotNull(afterDestinationEdit);
        assertEquals(Long.valueOf(editedReach), afterDestinationEdit.actualAlightingMillis);
        assertEquals(Long.valueOf(editedLeave), afterDestinationEdit.actualCompletionMillis);
        assertNull(afterDestinationEdit.actualArrivalMillis);
        assertNull(afterDestinationEdit.arrivalDeviationMinutes);
        assertTrue(TripArrivalStatus.evaluate(afterDestinationEdit).isUnavailable());
        TripAnalytics unchanged = TripAnalytics.from(
                afterDestinationEdit,
                database.stopTimeLogDao().getLogsForTripSync(partialTripId));
        assertEquals(Long.valueOf((editedLeave - REQUESTED) / 1000L),
                unchanged.actualDurationSec);
    }

    private static Map<String, String> readZip(byte[] bytes) throws IOException {
        Map<String, String> entries = new HashMap<>();
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(bytes))) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
                byte[] buffer = new byte[4096];
                int read;
                while ((read = zip.read(buffer)) != -1) {
                    out.write(buffer, 0, read);
                }
                entries.put(entry.getName(), new String(out.toByteArray(), StandardCharsets.UTF_8));
            }
        }
        return entries;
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
