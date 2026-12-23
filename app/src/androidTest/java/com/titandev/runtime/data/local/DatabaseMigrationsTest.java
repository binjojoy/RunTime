package com.titandev.runtime.data.local;

import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteException;

import androidx.annotation.NonNull;
import androidx.sqlite.db.SupportSQLiteDatabase;
import androidx.sqlite.db.SupportSQLiteOpenHelper;
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Test;
import org.junit.runner.RunWith;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

@RunWith(AndroidJUnit4.class)
public class DatabaseMigrationsTest {

    private static final String DATABASE_NAME = "migration-2-3-test";
    private static final String DATABASE_NAME_V4 = "migration-3-4-test";
    private static final String DATABASE_NAME_V5 = "migration-4-5-test";
    private static final String DATABASE_NAME_V6 = "migration-5-6-test";
    private static final String DATABASE_NAME_V7 = "migration-6-7-test";
    private static final String DATABASE_NAME_V8 = "migration-7-8-test";

    @Test
    public void migrationPreservesCoordinatesAndMarksNewUnmappedStops() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        context.deleteDatabase(DATABASE_NAME);
        SupportSQLiteOpenHelper helper = new FrameworkSQLiteOpenHelperFactory().create(
                SupportSQLiteOpenHelper.Configuration.builder(context)
                        .name(DATABASE_NAME)
                        .callback(new SupportSQLiteOpenHelper.Callback(2) {
                            @Override
                            public void onCreate(@NonNull SupportSQLiteDatabase db) {
                                db.execSQL(
                                        "CREATE TABLE `stops` (`stopId` TEXT NOT NULL, "
                                                + "`stopName` TEXT NOT NULL, `stopCode` TEXT, "
                                                + "`stopType` TEXT NOT NULL, "
                                                + "`isFareStage` INTEGER NOT NULL, "
                                                + "`latitude` REAL NOT NULL, "
                                                + "`longitude` REAL NOT NULL, "
                                                + "`defaultDwellSec` INTEGER NOT NULL, "
                                                + "`knownCellIds` TEXT, `source` TEXT NOT NULL, "
                                                + "PRIMARY KEY(`stopId`))");
                            }

                            @Override
                            public void onUpgrade(
                                    @NonNull SupportSQLiteDatabase db,
                                    int oldVersion,
                                    int newVersion) {
                                throw new IllegalStateException("Unexpected test DB upgrade.");
                            }
                        })
                        .build());
        SupportSQLiteDatabase migrated = helper.getWritableDatabase();
        try {
            migrated.execSQL(
                    "INSERT INTO `stops` (`stopId`, `stopName`, `stopCode`, `stopType`, "
                            + "`isFareStage`, `latitude`, `longitude`, `defaultDwellSec`, "
                            + "`knownCellIds`, `source`) "
                            + "VALUES ('legacy', 'Legacy stop', NULL, 'STAND', 0, "
                            + "10.123, 76.456, 25, NULL, 'OSM')");

            DatabaseMigrations.MIGRATION_2_3.migrate(migrated);
            migrated.setVersion(3);
            assertEquals(3, migrated.getVersion());

            Cursor legacy = migrated.query(
                    "SELECT `latitude`, `longitude`, `hasCoordinates`, `coordinateStatus` "
                            + "FROM `stops` WHERE `stopId` = 'legacy'");
            try {
                assertTrue(legacy.moveToFirst());
                assertEquals(10.123, legacy.getDouble(0), 0.0);
                assertEquals(76.456, legacy.getDouble(1), 0.0);
                assertEquals(1, legacy.getInt(2));
                assertEquals("mapped_bus_stop", legacy.getString(3));
            } finally {
                legacy.close();
            }

            migrated.execSQL(
                    "INSERT INTO `stops` (`stopId`, `stopName`, `stopCode`, `stopType`, "
                            + "`isFareStage`, `latitude`, `longitude`, `hasCoordinates`, "
                            + "`coordinateStatus`, `defaultDwellSec`, `knownCellIds`, `source`) "
                            + "VALUES ('unmapped', 'Unmapped stop', NULL, 'PASSING_STOP', "
                            + "0, 0, 0, 0, 'unresolved', 25, NULL, 'route seed')");
            Cursor unmapped = migrated.query(
                    "SELECT `hasCoordinates`, `coordinateStatus` FROM `stops` "
                            + "WHERE `stopId` = 'unmapped'");
            try {
                assertTrue(unmapped.moveToFirst());
                assertEquals(0, unmapped.getInt(0));
                assertEquals("unresolved", unmapped.getString(1));
            } finally {
                unmapped.close();
            }
        } finally {
            helper.close();
            context.deleteDatabase(DATABASE_NAME);
        }
    }

    @Test
    public void migration3To4NormalizesPassingCodesAddsSnapshotsAndInstallsTriggers() {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        context.deleteDatabase(DATABASE_NAME_V4);
        SupportSQLiteOpenHelper helper = new FrameworkSQLiteOpenHelperFactory().create(
                SupportSQLiteOpenHelper.Configuration.builder(context)
                        .name(DATABASE_NAME_V4)
                        .callback(new SupportSQLiteOpenHelper.Callback(3) {
                            @Override
                            public void onCreate(@NonNull SupportSQLiteDatabase db) {
                                db.execSQL(
                                        "CREATE TABLE `stops` (`stopId` TEXT NOT NULL, "
                                                + "`stopName` TEXT NOT NULL, `stopCode` TEXT, "
                                                + "`stopType` TEXT NOT NULL, "
                                                + "`isFareStage` INTEGER NOT NULL, "
                                                + "`latitude` REAL NOT NULL, "
                                                + "`longitude` REAL NOT NULL, "
                                                + "`hasCoordinates` INTEGER NOT NULL, "
                                                + "`coordinateStatus` TEXT NOT NULL, "
                                                + "`defaultDwellSec` INTEGER NOT NULL, "
                                                + "`knownCellIds` TEXT, `source` TEXT NOT NULL, "
                                                + "PRIMARY KEY(`stopId`))");
                                db.execSQL(
                                        "CREATE TABLE `stop_time_logs` ("
                                                + "`logId` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, "
                                                + "`tripId` INTEGER NOT NULL, "
                                                + "`stopId` TEXT NOT NULL, "
                                                + "`actualReachMillis` INTEGER NOT NULL)");
                            }

                            @Override
                            public void onUpgrade(
                                    @NonNull SupportSQLiteDatabase db,
                                    int oldVersion,
                                    int newVersion) {
                                throw new IllegalStateException("Unexpected test DB upgrade.");
                            }
                        })
                        .build());
        SupportSQLiteDatabase migrated = helper.getWritableDatabase();
        try {
            migrated.execSQL(
                    "INSERT INTO `stops` (`stopId`, `stopName`, `stopCode`, `stopType`, "
                            + "`isFareStage`, `latitude`, `longitude`, `hasCoordinates`, "
                            + "`coordinateStatus`, `defaultDwellSec`, `knownCellIds`, `source`) "
                            + "VALUES ('passing', 'Passing stop', 'OLD', 'PASSING_STOP', "
                            + "0, 10.10, 76.20, 1, 'mapped_bus_stop', 25, NULL, 'OSM')");
            migrated.execSQL(
                    "INSERT INTO `stops` (`stopId`, `stopName`, `stopCode`, `stopType`, "
                            + "`isFareStage`, `latitude`, `longitude`, `hasCoordinates`, "
                            + "`coordinateStatus`, `defaultDwellSec`, `knownCellIds`, `source`) "
                            + "VALUES ('stand', 'Stand', 'AWY', 'STAND', "
                            + "1, 10.11, 76.21, 1, 'mapped_bus_stop', 90, NULL, 'OSM')");
            migrated.execSQL(
                    "INSERT INTO `stop_time_logs` (`logId`, `tripId`, `stopId`, "
                            + "`actualReachMillis`) VALUES (7, 42, 'passing', 123456)");

            DatabaseMigrations.MIGRATION_3_4.migrate(migrated);
            migrated.setVersion(4);
            assertEquals(4, migrated.getVersion());

            Cursor passing = migrated.query(
                    "SELECT `stopCode`, `latitude`, `longitude` FROM `stops` "
                            + "WHERE `stopId` = 'passing'");
            try {
                assertTrue(passing.moveToFirst());
                assertTrue(passing.isNull(0));
                assertEquals(10.10, passing.getDouble(1), 0.0);
                assertEquals(76.20, passing.getDouble(2), 0.0);
            } finally {
                passing.close();
            }

            Cursor stand = migrated.query(
                    "SELECT `stopCode` FROM `stops` WHERE `stopId` = 'stand'");
            try {
                assertTrue(stand.moveToFirst());
                assertEquals("AWY", stand.getString(0));
            } finally {
                stand.close();
            }

            Cursor log = migrated.query(
                    "SELECT `logId`, `tripId`, `stopId`, `actualReachMillis`, "
                            + "`stopNameSnapshot`, `stopCodeSnapshot`, `stopTypeSnapshot` "
                            + "FROM `stop_time_logs` WHERE `logId` = 7");
            try {
                assertTrue(log.moveToFirst());
                assertEquals(7L, log.getLong(0));
                assertEquals(42L, log.getLong(1));
                assertEquals("passing", log.getString(2));
                assertEquals(123456L, log.getLong(3));
                assertTrue(log.isNull(4));
                assertTrue(log.isNull(5));
                assertTrue(log.isNull(6));
            } finally {
                log.close();
            }

            boolean insertRejected = false;
            try {
                migrated.execSQL(
                        "INSERT INTO `stops` (`stopId`, `stopName`, `stopCode`, `stopType`, "
                                + "`isFareStage`, `latitude`, `longitude`, `hasCoordinates`, "
                                + "`coordinateStatus`, `defaultDwellSec`, `knownCellIds`, `source`) "
                                + "VALUES ('bad_pass', 'Bad passing', 'BAD', 'PASSING_STOP', "
                                + "0, 10.12, 76.22, 1, 'mapped_bus_stop', 25, NULL, 'test')");
            } catch (SQLiteException expected) {
                insertRejected = expected.getMessage() != null
                        && expected.getMessage().contains("PASSING_STOP");
            }
            assertTrue("Inserting a PASSING_STOP with a code must be rejected", insertRejected);

            boolean updateRejected = false;
            try {
                migrated.execSQL(
                        "UPDATE `stops` SET `stopType` = 'PASSING_STOP', `stopCode` = 'BAD' "
                                + "WHERE `stopId` = 'stand'");
            } catch (SQLiteException expected) {
                updateRejected = expected.getMessage() != null
                        && expected.getMessage().contains("PASSING_STOP");
            }
            assertTrue("Updating a stop into PASSING_STOP with a code must be rejected",
                    updateRejected);

            migrated.execSQL(
                    "INSERT INTO `stops` (`stopId`, `stopName`, `stopCode`, `stopType`, "
                            + "`isFareStage`, `latitude`, `longitude`, `hasCoordinates`, "
                            + "`coordinateStatus`, `defaultDwellSec`, `knownCellIds`, `source`) "
                            + "VALUES ('ok_pass', 'Okay passing', NULL, 'PASSING_STOP', "
                            + "0, 10.13, 76.23, 1, 'mapped_bus_stop', 25, NULL, 'test')");
        } finally {
            helper.close();
            context.deleteDatabase(DATABASE_NAME_V4);
        }
    }

    @Test
    public void migration4To5AddsHaltTotalsAndStopLogFields() {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        context.deleteDatabase(DATABASE_NAME_V5);
        SupportSQLiteOpenHelper helper = new FrameworkSQLiteOpenHelperFactory().create(
                SupportSQLiteOpenHelper.Configuration.builder(context)
                        .name(DATABASE_NAME_V5)
                        .callback(new SupportSQLiteOpenHelper.Callback(4) {
                            @Override
                            public void onCreate(@NonNull SupportSQLiteDatabase db) {
                                db.execSQL(
                                        "CREATE TABLE `trips` ("
                                                + "`tripId` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL)");
                                db.execSQL(
                                        "CREATE TABLE `stop_time_logs` ("
                                                + "`logId` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, "
                                                + "`actualReachMillis` INTEGER NOT NULL, "
                                                + "`actualLeaveMillis` INTEGER NOT NULL, "
                                                + "`isManuallyEdited` INTEGER NOT NULL DEFAULT 0)");
                            }

                            @Override
                            public void onUpgrade(
                                    @NonNull SupportSQLiteDatabase db,
                                    int oldVersion,
                                    int newVersion) {
                                throw new IllegalStateException("Unexpected test DB upgrade.");
                            }
                        })
                        .build());
        SupportSQLiteDatabase migrated = helper.getWritableDatabase();
        try {
            migrated.execSQL(
                    "INSERT INTO `stop_time_logs` (`logId`, `actualReachMillis`, "
                            + "`actualLeaveMillis`) VALUES (1, 1000, 6000)");
            DatabaseMigrations.MIGRATION_4_5.migrate(migrated);
            migrated.setVersion(5);
            assertEquals(5, migrated.getVersion());

            boolean tripsHasTotalUnexpected = false;
            boolean tripsHasTotalSlowCongestion = false;
            Cursor tripsCols = migrated.query("PRAGMA table_info(trips)");
            try {
                while (tripsCols.moveToNext()) {
                    String name = tripsCols.getString(1);
                    if ("totalUnexpectedHaltSec".equals(name)) {
                        tripsHasTotalUnexpected = true;
                    }
                    if ("totalSlowCongestionSec".equals(name)) {
                        tripsHasTotalSlowCongestion = true;
                    }
                }
            } finally {
                tripsCols.close();
            }
            assertTrue("trips.totalUnexpectedHaltSec must exist",
                    tripsHasTotalUnexpected);
            assertTrue("trips.totalSlowCongestionSec must exist",
                    tripsHasTotalSlowCongestion);
            boolean logHasDelayEstimate = false;
            boolean logHasUnexpectedHalt = false;
            boolean logHasDwell = false;
            boolean logHasPassageInferred = false;
            boolean logHasTimingSource = false;
            Cursor logCols = migrated.query("PRAGMA table_info(stop_time_logs)");
            try {
                while (logCols.moveToNext()) {
                    String name = logCols.getString(1);
                    if ("segmentDelayEstimateSec".equals(name)) {
                        logHasDelayEstimate = true;
                    }
                    if ("segmentUnexpectedHaltSec".equals(name)) {
                        logHasUnexpectedHalt = true;
                    }
                    if ("dwellSec".equals(name)) {
                        logHasDwell = true;
                    }
                    if ("isPassageInferred".equals(name)) {
                        logHasPassageInferred = true;
                    }
                    if ("timingSource".equals(name)) {
                        logHasTimingSource = true;
                    }
                }
            } finally {
                logCols.close();
            }
            assertTrue("stop_time_logs.segmentDelayEstimateSec must exist",
                    logHasDelayEstimate);
            assertTrue("stop_time_logs.segmentUnexpectedHaltSec must exist",
                    logHasUnexpectedHalt);
            assertTrue("stop_time_logs.dwellSec must exist", logHasDwell);
            assertTrue("stop_time_logs.isPassageInferred must exist", logHasPassageInferred);
            assertTrue("stop_time_logs.timingSource must exist", logHasTimingSource);

            Cursor row = migrated.query(
                    "SELECT `dwellSec`, `timingSource` FROM `stop_time_logs` "
                            + "WHERE `logId` = 1");
            try {
                assertTrue(row.moveToFirst());
                assertEquals(5L, row.getLong(0));
                assertEquals("OBSERVED", row.getString(1));
            } finally {
                row.close();
            }
        } finally {
            helper.close();
            context.deleteDatabase(DATABASE_NAME_V5);
        }
    }

    @Test
    public void migration5To6AddsJourneySuggestionsTable() {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        context.deleteDatabase(DATABASE_NAME_V6);
        SupportSQLiteOpenHelper helper = new FrameworkSQLiteOpenHelperFactory().create(
                SupportSQLiteOpenHelper.Configuration.builder(context)
                        .name(DATABASE_NAME_V6)
                        .callback(new SupportSQLiteOpenHelper.Callback(5) {
                            @Override
                            public void onCreate(@NonNull SupportSQLiteDatabase db) {
                                db.execSQL(
                                        "CREATE TABLE `stops` (`stopId` TEXT NOT NULL, "
                                                + "`stopName` TEXT NOT NULL, `stopCode` TEXT, "
                                                + "`stopType` TEXT NOT NULL, "
                                                + "`isFareStage` INTEGER NOT NULL, "
                                                + "`latitude` REAL NOT NULL, "
                                                + "`longitude` REAL NOT NULL, "
                                                + "`hasCoordinates` INTEGER NOT NULL DEFAULT 1, "
                                                + "`coordinateStatus` TEXT NOT NULL, "
                                                + "`defaultDwellSec` INTEGER NOT NULL, "
                                                + "`knownCellIds` TEXT, `source` TEXT NOT NULL, "
                                                + "PRIMARY KEY(`stopId`))");
                                db.execSQL(
                                        "CREATE TABLE `routes` (`routeId` TEXT NOT NULL, "
                                                + "`routeName` TEXT NOT NULL, "
                                                + "`originStopId` TEXT NOT NULL, "
                                                + "`destinationStopId` TEXT NOT NULL, "
                                                + "`totalDistanceKm` REAL NOT NULL, "
                                                + "`mapBaselineDurationSec` INTEGER NOT NULL, "
                                                + "`routePolylineEncoded` TEXT, "
                                                + "`mapProviderSource` TEXT NOT NULL, "
                                                + "`lastSyncedMillis` INTEGER NOT NULL, "
                                                + "PRIMARY KEY(`routeId`))");
                            }

                            @Override
                            public void onUpgrade(
                                    @NonNull SupportSQLiteDatabase db,
                                    int oldVersion,
                                    int newVersion) {
                                throw new IllegalStateException("Unexpected test DB upgrade.");
                            }
                        })
                        .build());
        SupportSQLiteDatabase migrated = helper.getWritableDatabase();
        try {
            migrated.execSQL(
                    "INSERT INTO `stops` (`stopId`, `stopName`, `stopCode`, `stopType`, "
                            + "`isFareStage`, `latitude`, `longitude`, `hasCoordinates`, "
                            + "`coordinateStatus`, `defaultDwellSec`, `knownCellIds`, `source`) "
                            + "VALUES ('existing-stop', 'Existing stop', NULL, 'PASSING_STOP', "
                            + "0, 10.0, 76.0, 1, 'mapped_bus_stop', 25, NULL, 'test')");
            migrated.execSQL(
                    "INSERT INTO `routes` (`routeId`, `routeName`, `originStopId`, "
                            + "`destinationStopId`, `totalDistanceKm`, `mapBaselineDurationSec`, "
                            + "`routePolylineEncoded`, `mapProviderSource`, `lastSyncedMillis`) "
                            + "VALUES ('existing-route', 'Existing route', 'existing-stop', "
                            + "'existing-stop', 1.0, 120, NULL, 'test', 1)");
            DatabaseMigrations.MIGRATION_5_6.migrate(migrated);
            migrated.setVersion(6);
            assertEquals(6, migrated.getVersion());
            boolean found = false;
            Cursor tables = migrated.query(
                    "SELECT name FROM sqlite_master WHERE type = 'table' "
                            + "AND name = 'journey_suggestions'");
            try {
                found = tables.moveToFirst();
            } finally {
                tables.close();
            }
            assertTrue("journey_suggestions table must exist", found);
            Cursor preserved = migrated.query(
                    "SELECT (SELECT COUNT(*) FROM stops WHERE stopId = 'existing-stop'), "
                            + "(SELECT COUNT(*) FROM routes WHERE routeId = 'existing-route')");
            try {
                assertTrue(preserved.moveToFirst());
                assertEquals(1, preserved.getInt(0));
                assertEquals(1, preserved.getInt(1));
            } finally {
                preserved.close();
            }
        } finally {
            helper.close();
            context.deleteDatabase(DATABASE_NAME_V6);
        }
    }

    @Test
    public void migration6To7MapsLegacyOutcomesForPopulatedV6Database() {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        context.deleteDatabase(DATABASE_NAME_V7);
        SupportSQLiteOpenHelper helper = new FrameworkSQLiteOpenHelperFactory().create(
                SupportSQLiteOpenHelper.Configuration.builder(context)
                        .name(DATABASE_NAME_V7)
                        .callback(new SupportSQLiteOpenHelper.Callback(2) {
                            @Override
                            public void onCreate(@NonNull SupportSQLiteDatabase db) {
                                createV2Schema(db);
                            }

                            @Override
                            public void onUpgrade(
                                    @NonNull SupportSQLiteDatabase db,
                                    int oldVersion,
                                    int newVersion) {
                                throw new IllegalStateException("Unexpected test DB upgrade.");
                            }
                        })
                        .build());
        SupportSQLiteDatabase migrated = helper.getWritableDatabase();
        try {
            insertV2Fixture(migrated);
            DatabaseMigrations.MIGRATION_2_3.migrate(migrated);
            migrated.setVersion(3);
            DatabaseMigrations.MIGRATION_3_4.migrate(migrated);
            migrated.setVersion(4);
            DatabaseMigrations.MIGRATION_4_5.migrate(migrated);
            migrated.setVersion(5);
            DatabaseMigrations.MIGRATION_5_6.migrate(migrated);
            migrated.setVersion(6);

            String cloneTrip = "INSERT INTO trips (tripId, routeId, busId, operator, "
                    + "serviceClass, startStopId, endStopId, routeOriginStopId, boardingStopId, "
                    + "journeyStatus, requestedAtMillis, boardingStandReachedMillis, "
                    + "actualBoardingMillis, observedOriginDepartureMillis, "
                    + "inferredOriginDepartureMillis, actualCompletionMillis, "
                    + "initialBaselineArrivalMillis, initialExpectedArrivalMillis, "
                    + "livePredictedArrivalMillis, actualArrivalMillis, "
                    + "arrivalDeviationMinutes, predictionSource, predictionConfidence, "
                    + "dayOfWeek, totalMovingSec, totalStopDwellSec, totalTrafficDelaySec, "
                    + "avgSpeedKmh, topSpeedKmh, mapBaselineDurationSec, isManualEntry, "
                    + "isSyntheticDebugData) "
                    + "SELECT %d, routeId, busId, operator, serviceClass, startStopId, "
                    + "endStopId, routeOriginStopId, boardingStopId, '%s', requestedAtMillis, "
                    + "boardingStandReachedMillis, actualBoardingMillis, "
                    + "observedOriginDepartureMillis, inferredOriginDepartureMillis, "
                    + "actualCompletionMillis, initialBaselineArrivalMillis, "
                    + "initialExpectedArrivalMillis, livePredictedArrivalMillis, "
                    + "actualArrivalMillis, arrivalDeviationMinutes, predictionSource, "
                    + "predictionConfidence, dayOfWeek, totalMovingSec, totalStopDwellSec, "
                    + "totalTrafficDelaySec, avgSpeedKmh, topSpeedKmh, "
                    + "mapBaselineDurationSec, isManualEntry, isSyntheticDebugData "
                    + "FROM trips WHERE tripId = 20";
            migrated.execSQL(String.format(cloneTrip, 21, "CANCELLED"));
            migrated.execSQL(String.format(cloneTrip, 22, "INTERRUPTED"));
            migrated.execSQL(String.format(cloneTrip, 23, "PENDING_LOCATION_VERIFICATION"));

            DatabaseMigrations.MIGRATION_6_7.migrate(migrated);
            migrated.setVersion(7);
            assertEquals(7, migrated.getVersion());

            // Legacy completed rows become destination-reached partial-safe defaults; other
            // statuses map to cancelled/interrupted without fabricating alighting data.
            assertEquals(1, count(migrated, "SELECT COUNT(*) FROM trips "
                    + "WHERE tripId = 20 AND journeyStatus = 'COMPLETED' "
                    + "AND journeyOutcome = 'DESTINATION_REACHED' "
                    + "AND alightingStopId IS NULL AND actualAlightingMillis IS NULL "
                    + "AND actualCompletionMillis = 5000000 "
                    + "AND actualArrivalMillis = 5000000 AND arrivalDeviationMinutes = 0"));
            assertEquals(1, count(migrated, "SELECT COUNT(*) FROM trips "
                    + "WHERE tripId = 21 AND journeyStatus = 'CANCELLED' "
                    + "AND journeyOutcome = 'CANCELLED' "
                    + "AND alightingStopId IS NULL AND actualAlightingMillis IS NULL"));
            assertEquals(1, count(migrated, "SELECT COUNT(*) FROM trips "
                    + "WHERE tripId = 22 AND journeyStatus = 'INTERRUPTED' "
                    + "AND journeyOutcome = 'INTERRUPTED' "
                    + "AND alightingStopId IS NULL AND actualAlightingMillis IS NULL"));
            assertEquals(1, count(migrated, "SELECT COUNT(*) FROM trips "
                    + "WHERE tripId = 23 AND journeyStatus = 'PENDING_LOCATION_VERIFICATION' "
                    + "AND journeyOutcome = 'INTERRUPTED' "
                    + "AND alightingStopId IS NULL AND actualAlightingMillis IS NULL"));

            // Existing stop logs, telemetry and stops are untouched by the outcome backfill.
            assertEquals(1, count(migrated,
                    "SELECT COUNT(*) FROM stop_time_logs WHERE logId = 40 AND tripId = 20"));
            assertEquals(1, count(migrated,
                    "SELECT COUNT(*) FROM trip_telemetry_samples WHERE sampleId = 30"));
            assertEquals(3, count(migrated, "SELECT COUNT(*) FROM stops"));
        } finally {
            helper.close();
            context.deleteDatabase(DATABASE_NAME_V7);
        }
    }

    @Test
    public void chainedMigrationFromPopulatedV1ToV8PreservesLegacyJourneysAndRelations() {
        final String databaseName = "migration-1-8-populated-test";
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        context.deleteDatabase(databaseName);
        SupportSQLiteOpenHelper helper = new FrameworkSQLiteOpenHelperFactory().create(
                SupportSQLiteOpenHelper.Configuration.builder(context)
                        .name(databaseName)
                        .callback(new SupportSQLiteOpenHelper.Callback(1) {
                            @Override
                            public void onCreate(@NonNull SupportSQLiteDatabase db) {
                                createV1Schema(db);
                            }

                            @Override
                            public void onUpgrade(
                                    @NonNull SupportSQLiteDatabase db,
                                    int oldVersion,
                                    int newVersion) {
                                throw new IllegalStateException("Unexpected test DB upgrade.");
                            }
                        })
                        .build());
        SupportSQLiteDatabase migrated = helper.getWritableDatabase();
        try {
            insertV1Fixture(migrated);

            DatabaseMigrations.MIGRATION_1_2.migrate(migrated);
            migrated.setVersion(2);
            DatabaseMigrations.MIGRATION_2_3.migrate(migrated);
            migrated.setVersion(3);
            DatabaseMigrations.MIGRATION_3_4.migrate(migrated);
            migrated.setVersion(4);
            DatabaseMigrations.MIGRATION_4_5.migrate(migrated);
            migrated.setVersion(5);
            DatabaseMigrations.MIGRATION_5_6.migrate(migrated);
            migrated.setVersion(6);
            DatabaseMigrations.MIGRATION_6_7.migrate(migrated);
            migrated.setVersion(7);
            DatabaseMigrations.MIGRATION_7_8.migrate(migrated);
            migrated.setVersion(8);

            assertEquals(8, migrated.getVersion());

            // Stops, routes and ordered route stops survive every migration step.
            assertEquals(3, count(migrated, "SELECT COUNT(*) FROM stops"));
            assertEquals(1, count(migrated, "SELECT COUNT(*) FROM routes "
                    + "WHERE routeId = 'route_1' AND routeName = 'Legacy Route' "
                    + "AND originStopId = 'stop_a' AND destinationStopId = 'stop_c' "
                    + "AND totalDistanceKm = 5.0 AND mapBaselineDurationSec = 600"));
            assertEquals(3, count(migrated, "SELECT COUNT(*) FROM route_stops "
                    + "WHERE routeId = 'route_1'"));
            assertEquals(1, count(migrated, "SELECT COUNT(*) FROM stops "
                    + "WHERE stopId = 'stop_b' AND stopType = 'PASSING_STOP' "
                    + "AND stopCode IS NULL"));
            assertEquals(1, count(migrated, "SELECT COUNT(*) FROM stops "
                    + "WHERE stopId = 'stop_a' AND stopCode = 'AWY' "
                    + "AND hasCoordinates = 1 AND coordinateStatus = 'mapped_bus_stop'"));
            assertEquals(1, count(migrated, "SELECT COUNT(*) FROM stops "
                    + "WHERE stopId = 'stop_c' AND stopCode = 'HTR' "
                    + "AND latitude = 10.2 AND longitude = 76.3"));

            // Bus route associations are reconstructed from the legacy primaryRouteId.
            assertEquals(2, count(migrated, "SELECT COUNT(*) FROM buses"));
            assertEquals(1, count(migrated, "SELECT COUNT(*) FROM bus_routes "
                    + "WHERE busId = 1 AND routeId = 'route_1'"));
            assertEquals(0, count(migrated, "SELECT COUNT(*) FROM bus_routes WHERE busId = 2"));
            assertEquals(1, count(migrated, "SELECT COUNT(*) FROM buses "
                    + "WHERE busId = 1 AND displayName = 'Legacy Bus' "
                    + "AND usualDepartureMinuteOfDay = 420"));
            assertEquals(1, count(migrated, "SELECT COUNT(*) FROM buses "
                    + "WHERE busId = 2 AND displayName = 'Unlinked Bus' "
                    + "AND serviceClass = 'SF'"));

            // Completed v1 trip maps to COMPLETED with completion/arrival timestamps; an
            // incomplete v1 trip maps to INTERRUPTED without invented completion.
            assertEquals(1, count(migrated, "SELECT COUNT(*) FROM trips "
                    + "WHERE tripId = 10 AND journeyStatus = 'COMPLETED' "
                    + "AND journeyOutcome = 'DESTINATION_REACHED' "
                    + "AND alightingStopId IS NULL AND actualAlightingMillis IS NULL "
                    + "AND requestedAtMillis = 1000000 AND routeOriginStopId = 'stop_a' "
                    + "AND observedOriginDepartureMillis IS NULL "
                    + "AND inferredOriginDepartureMillis IS NULL "
                    + "AND actualCompletionMillis = 4600000 "
                    + "AND actualArrivalMillis = 4600000 "
                    + "AND initialBaselineArrivalMillis IS NULL "
                    + "AND initialExpectedArrivalMillis IS NULL "
                    + "AND livePredictedArrivalMillis IS NULL "
                    + "AND arrivalDeviationMinutes IS NULL "
                    + "AND predictionSource = 'UNAVAILABLE' "
                    + "AND predictionConfidence = 0.0 "
                    + "AND totalMovingSec = 3000 AND totalStopDwellSec = 100 "
                    + "AND totalTrafficDelaySec = 20 "
                    + "AND totalUnexpectedHaltSec = 0 AND totalSlowCongestionSec = 0 "
                    + "AND avgSpeedKmh = 30.0 AND topSpeedKmh = 50.0"));
            assertEquals(1, count(migrated, "SELECT COUNT(*) FROM trips "
                    + "WHERE tripId = 11 AND journeyStatus = 'INTERRUPTED' "
                    + "AND journeyOutcome = 'INTERRUPTED' "
                    + "AND alightingStopId IS NULL AND actualAlightingMillis IS NULL "
                    + "AND actualCompletionMillis IS NULL "
                    + "AND actualArrivalMillis IS NULL "
                    + "AND totalUnexpectedHaltSec = 0 AND totalSlowCongestionSec = 0"));

            // Legacy stop logs keep timing/provenance fields; dwell is derived only from
            // coherent timestamps, and manual vs observed timing source is preserved.
            assertEquals(2, count(migrated, "SELECT COUNT(*) FROM stop_time_logs"));
            assertEquals(1, count(migrated, "SELECT COUNT(*) FROM stop_time_logs "
                    + "WHERE logId = 20 AND tripId = 10 AND stopId = 'stop_a' "
                    + "AND predictedReachMillis = 1000000 AND predictedLeaveMillis = 1000000 "
                    + "AND actualReachMillis = 1000000 AND actualLeaveMillis = 1090000 "
                    + "AND segmentMovingSec = 0 AND segmentTrafficDelaySec = 0 "
                    + "AND segmentDelayEstimateSec = 0 AND segmentUnexpectedHaltSec = 0 "
                    + "AND dwellSec = 90 AND isManuallyEdited = 0 "
                    + "AND isPassageInferred = 0 AND timingSource = 'OBSERVED' "
                    + "AND stopNameSnapshot IS NULL AND stopCodeSnapshot IS NULL "
                    + "AND stopTypeSnapshot IS NULL "
                    + "AND correctedLatitude IS NULL AND correctedLongitude IS NULL"));
            assertEquals(1, count(migrated, "SELECT COUNT(*) FROM stop_time_logs "
                    + "WHERE logId = 21 AND tripId = 10 AND stopId = 'stop_c' "
                    + "AND actualReachMillis = 4500000 AND actualLeaveMillis = 4600000 "
                    + "AND observedCellId = 'cell' AND isManuallyEdited = 1 "
                    + "AND dwellSec = 100 AND timingSource = 'MANUAL' "
                    + "AND haltReason = 'TRAFFIC_BLOCK'"));

            // Newer tables are available and not populated by migration.
            assertEquals(0, count(migrated, "SELECT COUNT(*) FROM trip_telemetry_samples"));
            assertEquals(0, count(migrated, "SELECT COUNT(*) FROM journey_suggestions"));
            assertEquals(4, count(migrated,
                    "SELECT COUNT(*) FROM sqlite_master WHERE type = 'index' "
                            + "AND tbl_name = 'journey_suggestions'"));
            assertPassingStopCodeTriggerRejectsWrites(migrated);
            assertEquals(1, count(migrated, "SELECT COUNT(*) FROM stops "
                    + "WHERE stopId = 'stop_a' AND stopType = 'STAND' AND stopCode = 'AWY'"));
        } finally {
            helper.close();
            context.deleteDatabase(databaseName);
        }
    }

    @Test
    public void chainedMigrationFromPopulatedV2ToV8PreservesTelemetryAndExistingFields() {
        final String databaseName = "migration-2-8-populated-test";
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        context.deleteDatabase(databaseName);
        SupportSQLiteOpenHelper helper = new FrameworkSQLiteOpenHelperFactory().create(
                SupportSQLiteOpenHelper.Configuration.builder(context)
                        .name(databaseName)
                        .callback(new SupportSQLiteOpenHelper.Callback(2) {
                            @Override
                            public void onCreate(@NonNull SupportSQLiteDatabase db) {
                                createV2Schema(db);
                            }

                            @Override
                            public void onUpgrade(
                                    @NonNull SupportSQLiteDatabase db,
                                    int oldVersion,
                                    int newVersion) {
                                throw new IllegalStateException("Unexpected test DB upgrade.");
                            }
                        })
                        .build());
        SupportSQLiteDatabase migrated = helper.getWritableDatabase();
        try {
            insertV2Fixture(migrated);

            DatabaseMigrations.MIGRATION_2_3.migrate(migrated);
            migrated.setVersion(3);
            DatabaseMigrations.MIGRATION_3_4.migrate(migrated);
            migrated.setVersion(4);
            DatabaseMigrations.MIGRATION_4_5.migrate(migrated);
            migrated.setVersion(5);
            DatabaseMigrations.MIGRATION_5_6.migrate(migrated);
            migrated.setVersion(6);
            DatabaseMigrations.MIGRATION_6_7.migrate(migrated);
            migrated.setVersion(7);
            DatabaseMigrations.MIGRATION_7_8.migrate(migrated);
            migrated.setVersion(8);

            assertEquals(8, migrated.getVersion());

            assertEquals(1, count(migrated,
                    "SELECT COUNT(*) FROM trip_telemetry_samples"));
            assertEquals(1, count(migrated, "SELECT COUNT(*) FROM trip_telemetry_samples "
                    + "WHERE sampleId = 30 AND tripId = 20 AND timestampMillis = 2500000 "
                    + "AND distanceAlongRouteKm = 4.2 AND routeProgressFraction = 0.35 "
                    + "AND speedKmh = 32.5 AND locationAccuracyMeters = 8.5 "
                    + "AND bearingDegrees = 90.0 AND nearestStopId = 'stop_a' "
                    + "AND routeSegmentIndex = 1"));

            // Existing v2 trip prediction and departure fields are preserved verbatim.
            assertEquals(1, count(migrated, "SELECT COUNT(*) FROM trips "
                    + "WHERE tripId = 20 AND journeyStatus = 'COMPLETED' "
                    + "AND journeyOutcome = 'DESTINATION_REACHED' "
                    + "AND alightingStopId IS NULL AND actualAlightingMillis IS NULL "
                    + "AND requestedAtMillis = 1000000 "
                    + "AND boardingStandReachedMillis = 1010000 "
                    + "AND actualBoardingMillis = 1020000 "
                    + "AND observedOriginDepartureMillis = 1030000 "
                    + "AND inferredOriginDepartureMillis = 1040000 "
                    + "AND actualCompletionMillis = 5000000 "
                    + "AND initialBaselineArrivalMillis = 4500000 "
                    + "AND initialExpectedArrivalMillis = 5000000 "
                    + "AND livePredictedArrivalMillis = 5050000 "
                    + "AND actualArrivalMillis = 5000000 "
                    + "AND arrivalDeviationMinutes = 0 "
                    + "AND predictionSource = 'LIVE_GPS_ADJUSTED' "
                    + "AND predictionConfidence = 0.75 "
                    + "AND totalMovingSec = 3000 AND totalStopDwellSec = 100 "
                    + "AND totalTrafficDelaySec = 20 "
                    + "AND totalUnexpectedHaltSec = 0 AND totalSlowCongestionSec = 0 "
                    + "AND mapBaselineDurationSec = 1800"));
            assertEquals(1, count(migrated, "SELECT COUNT(*) FROM stop_time_logs "
                    + "WHERE logId = 40 AND tripId = 20 AND stopId = 'stop_b' "
                    + "AND predictedReachMillis = 4000000 "
                    + "AND predictedLeaveMillis = 4050000 "
                    + "AND initialBaselineReachMillis = 3900000 "
                    + "AND livePredictedReachMillis = 4100000 "
                    + "AND livePredictedLeaveMillis = 4150000 "
                    + "AND actualReachMillis = 4000000 AND actualLeaveMillis = 4040000 "
                    + "AND segmentMovingSec = 3000 AND segmentTrafficDelaySec = 20 "
                    + "AND segmentDelayEstimateSec = 0 AND segmentUnexpectedHaltSec = 0 "
                    + "AND dwellSec = 40 AND timingSource = 'OBSERVED' "
                    + "AND isPassageInferred = 0 AND isManuallyEdited = 0 "
                    + "AND correctedLatitude IS NULL AND correctedLongitude IS NULL"));

            // Passing stop legacy code is normalized and existing bus links survive.
            assertEquals(1, count(migrated, "SELECT COUNT(*) FROM stops "
                    + "WHERE stopId = 'stop_b' AND stopType = 'PASSING_STOP' "
                    + "AND stopCode IS NULL AND hasCoordinates = 1 "
                    + "AND coordinateStatus = 'mapped_bus_stop'"));
            assertEquals(1, count(migrated, "SELECT COUNT(*) FROM bus_routes "
                    + "WHERE busId = 5 AND routeId = 'route_2'"));
            assertEquals(0, count(migrated, "SELECT COUNT(*) FROM journey_suggestions"));
            assertEquals(4, count(migrated,
                    "SELECT COUNT(*) FROM sqlite_master WHERE type = 'index' "
                            + "AND tbl_name = 'journey_suggestions'"));
            assertPassingStopCodeTriggerRejectsWrites(migrated);
        } finally {
            helper.close();
            context.deleteDatabase(databaseName);
        }
    }

    @Test
    public void migration7To8AddsLogScopedCorrectionColumnsWithoutTouchingExistingData() {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        context.deleteDatabase(DATABASE_NAME_V8);
        SupportSQLiteOpenHelper helper = new FrameworkSQLiteOpenHelperFactory().create(
                SupportSQLiteOpenHelper.Configuration.builder(context)
                        .name(DATABASE_NAME_V8)
                        .callback(new SupportSQLiteOpenHelper.Callback(2) {
                            @Override
                            public void onCreate(@NonNull SupportSQLiteDatabase db) {
                                createV2Schema(db);
                            }

                            @Override
                            public void onUpgrade(
                                    @NonNull SupportSQLiteDatabase db,
                                    int oldVersion,
                                    int newVersion) {
                                throw new IllegalStateException("Unexpected test DB upgrade.");
                            }
                        })
                        .build());
        SupportSQLiteDatabase migrated = helper.getWritableDatabase();
        try {
            insertV2Fixture(migrated);
            DatabaseMigrations.MIGRATION_2_3.migrate(migrated);
            migrated.setVersion(3);
            DatabaseMigrations.MIGRATION_3_4.migrate(migrated);
            migrated.setVersion(4);
            DatabaseMigrations.MIGRATION_4_5.migrate(migrated);
            migrated.setVersion(5);
            DatabaseMigrations.MIGRATION_5_6.migrate(migrated);
            migrated.setVersion(6);
            DatabaseMigrations.MIGRATION_6_7.migrate(migrated);
            migrated.setVersion(7);

            DatabaseMigrations.MIGRATION_7_8.migrate(migrated);
            migrated.setVersion(8);
            assertEquals(8, migrated.getVersion());

            // Existing logs keep every prior timing/label field and default to no correction.
            assertEquals(1, count(migrated, "SELECT COUNT(*) FROM stop_time_logs "
                    + "WHERE logId = 40 AND tripId = 20 AND stopId = 'stop_b' "
                    + "AND predictedReachMillis = 4000000 AND actualReachMillis = 4000000 "
                    + "AND actualLeaveMillis = 4040000 AND dwellSec = 40 "
                    + "AND timingSource = 'OBSERVED' "
                    + "AND correctedLatitude IS NULL AND correctedLongitude IS NULL"));
            assertEquals(1, count(migrated, "SELECT COUNT(*) FROM trips WHERE tripId = 20"));
            assertEquals(1, count(migrated, "SELECT COUNT(*) FROM routes WHERE routeId = 'route_2'"));
            assertEquals(3, count(migrated, "SELECT COUNT(*) FROM stops"));
            assertEquals(1, count(migrated, "SELECT COUNT(*) FROM bus_routes "
                    + "WHERE busId = 5 AND routeId = 'route_2'"));
            assertEquals(1, count(migrated,
                    "SELECT COUNT(*) FROM trip_telemetry_samples WHERE sampleId = 30"));

            // The new snapshot columns are writable per trip log without touching stops.
            migrated.execSQL("UPDATE stop_time_logs SET correctedLatitude = 10.1234, "
                    + "correctedLongitude = 76.1234 WHERE logId = 40");
            assertEquals(1, count(migrated, "SELECT COUNT(*) FROM stop_time_logs "
                    + "WHERE logId = 40 AND correctedLatitude = 10.1234 "
                    + "AND correctedLongitude = 76.1234"));
            assertEquals(1, count(migrated, "SELECT COUNT(*) FROM stops "
                    + "WHERE stopId = 'stop_b' AND latitude = 10.15 AND longitude = 76.25"));
            assertPassingStopCodeTriggerRejectsWrites(migrated);
        } finally {
            helper.close();
            context.deleteDatabase(DATABASE_NAME_V8);
        }
    }

    private static int count(SupportSQLiteDatabase db, String query) {
        Cursor cursor = db.query(query);
        try {
            assertTrue(cursor.moveToFirst());
            return cursor.getInt(0);
        } finally {
            cursor.close();
        }
    }

    private static void assertPassingStopCodeTriggerRejectsWrites(SupportSQLiteDatabase db) {
        boolean insertRejected = false;
        try {
            db.execSQL("INSERT INTO stops (stopId, stopName, stopCode, stopType, isFareStage, "
                    + "latitude, longitude, hasCoordinates, coordinateStatus, defaultDwellSec, "
                    + "knownCellIds, source) VALUES ('bad_pass', 'Bad passing', 'BAD', "
                    + "'PASSING_STOP', 0, 10.0, 76.0, 1, 'mapped_bus_stop', 25, NULL, 'test')");
        } catch (SQLiteException expected) {
            insertRejected = expected.getMessage() != null
                    && expected.getMessage().contains("PASSING_STOP");
        }
        assertTrue("PASSING_STOP code insert must be rejected", insertRejected);

        boolean updateRejected = false;
        try {
            db.execSQL("UPDATE stops SET stopType = 'PASSING_STOP', stopCode = 'BAD' "
                    + "WHERE stopId = 'stop_a'");
        } catch (SQLiteException expected) {
            updateRejected = expected.getMessage() != null
                    && expected.getMessage().contains("PASSING_STOP");
        }
        assertTrue("PASSING_STOP code update must be rejected", updateRejected);
    }

    private static void createV1Schema(SupportSQLiteDatabase db) {
        db.execSQL("CREATE TABLE IF NOT EXISTS stops (stopId TEXT NOT NULL, "
                + "stopName TEXT NOT NULL, stopCode TEXT, stopType TEXT NOT NULL, "
                + "isFareStage INTEGER NOT NULL, latitude REAL NOT NULL, "
                + "longitude REAL NOT NULL, defaultDwellSec INTEGER NOT NULL, "
                + "knownCellIds TEXT, source TEXT NOT NULL, PRIMARY KEY(stopId))");
        db.execSQL("CREATE TABLE IF NOT EXISTS routes (routeId TEXT NOT NULL, "
                + "routeName TEXT NOT NULL, originStopId TEXT NOT NULL, "
                + "destinationStopId TEXT NOT NULL, totalDistanceKm REAL NOT NULL, "
                + "mapBaselineDurationSec INTEGER NOT NULL, routePolylineEncoded TEXT, "
                + "mapProviderSource TEXT NOT NULL, lastSyncedMillis INTEGER NOT NULL, "
                + "PRIMARY KEY(routeId), "
                + "FOREIGN KEY(originStopId) REFERENCES stops(stopId) ON DELETE RESTRICT, "
                + "FOREIGN KEY(destinationStopId) REFERENCES stops(stopId) ON DELETE RESTRICT)");
        db.execSQL("CREATE TABLE IF NOT EXISTS route_stops (routeId TEXT NOT NULL, "
                + "stopId TEXT NOT NULL, sequenceOrder INTEGER NOT NULL, "
                + "distanceFromOriginKm REAL NOT NULL, mapBaselineOffsetSec INTEGER NOT NULL, "
                + "isMainStop INTEGER NOT NULL, PRIMARY KEY(routeId, stopId), "
                + "FOREIGN KEY(routeId) REFERENCES routes(routeId) ON DELETE CASCADE, "
                + "FOREIGN KEY(stopId) REFERENCES stops(stopId) ON DELETE CASCADE)");
        db.execSQL("CREATE TABLE IF NOT EXISTS buses (busId INTEGER PRIMARY KEY "
                + "AUTOINCREMENT NOT NULL, displayName TEXT NOT NULL, fleetOrRegNumber TEXT, "
                + "operator TEXT NOT NULL, serviceClass TEXT NOT NULL, primaryRouteId TEXT, "
                + "usualDepartureMinuteOfDay INTEGER, notes TEXT, "
                + "FOREIGN KEY(primaryRouteId) REFERENCES routes(routeId) ON DELETE SET NULL)");
        db.execSQL("CREATE TABLE IF NOT EXISTS trips (tripId INTEGER PRIMARY KEY "
                + "AUTOINCREMENT NOT NULL, routeId TEXT NOT NULL, busId INTEGER, "
                + "operator TEXT NOT NULL, serviceClass TEXT NOT NULL, "
                + "startStopId TEXT NOT NULL, endStopId TEXT NOT NULL, "
                + "startTimeMillis INTEGER NOT NULL, endTimeMillis INTEGER NOT NULL, "
                + "dayOfWeek INTEGER NOT NULL, totalMovingSec INTEGER NOT NULL, "
                + "totalStopDwellSec INTEGER NOT NULL, totalTrafficDelaySec INTEGER NOT NULL, "
                + "avgSpeedKmh REAL NOT NULL, topSpeedKmh REAL NOT NULL, "
                + "mapBaselineDurationSec INTEGER NOT NULL, isManualEntry INTEGER NOT NULL, "
                + "isSyntheticDebugData INTEGER NOT NULL, "
                + "FOREIGN KEY(routeId) REFERENCES routes(routeId) ON DELETE CASCADE, "
                + "FOREIGN KEY(busId) REFERENCES buses(busId) ON DELETE SET NULL, "
                + "FOREIGN KEY(startStopId) REFERENCES stops(stopId) ON DELETE RESTRICT, "
                + "FOREIGN KEY(endStopId) REFERENCES stops(stopId) ON DELETE RESTRICT)");
        db.execSQL("CREATE TABLE IF NOT EXISTS stop_time_logs (logId INTEGER PRIMARY KEY "
                + "AUTOINCREMENT NOT NULL, tripId INTEGER NOT NULL, stopId TEXT NOT NULL, "
                + "predictedReachMillis INTEGER NOT NULL, "
                + "predictedLeaveMillis INTEGER NOT NULL, "
                + "actualReachMillis INTEGER NOT NULL, actualLeaveMillis INTEGER NOT NULL, "
                + "segmentMovingSec INTEGER NOT NULL, segmentTrafficDelaySec INTEGER NOT NULL, "
                + "haltReason TEXT NOT NULL, observedCellId TEXT, "
                + "isManuallyEdited INTEGER NOT NULL, "
                + "FOREIGN KEY(tripId) REFERENCES trips(tripId) ON DELETE CASCADE, "
                + "FOREIGN KEY(stopId) REFERENCES stops(stopId) ON DELETE CASCADE)");
    }

    private static void insertV1Fixture(SupportSQLiteDatabase db) {
        db.execSQL("INSERT INTO stops VALUES ('stop_a', 'Stand A', 'AWY', 'STAND', 1, "
                + "10.10, 76.20, 90, NULL, 'OSM')");
        db.execSQL("INSERT INTO stops VALUES ('stop_b', 'Passing B', 'LEGACY', "
                + "'PASSING_STOP', 0, 10.15, 76.25, 25, NULL, 'OSM')");
        db.execSQL("INSERT INTO stops VALUES ('stop_c', 'Hub C', 'HTR', 'MAJOR_HUB', 0, "
                + "10.20, 76.30, 45, NULL, 'OSM')");
        db.execSQL("INSERT INTO routes VALUES ('route_1', 'Legacy Route', 'stop_a', "
                + "'stop_c', 5.0, 600, 'poly', 'OSM', 1000)");
        db.execSQL("INSERT INTO route_stops VALUES ('route_1', 'stop_a', 0, 0.0, 0, 1)");
        db.execSQL("INSERT INTO route_stops VALUES ('route_1', 'stop_b', 1, 2.5, 300, 0)");
        db.execSQL("INSERT INTO route_stops VALUES ('route_1', 'stop_c', 2, 5.0, 600, 1)");
        db.execSQL("INSERT INTO buses (busId, displayName, fleetOrRegNumber, operator, "
                + "serviceClass, primaryRouteId, usualDepartureMinuteOfDay, notes) "
                + "VALUES (1, 'Legacy Bus', 'KL01', 'KSRTC', 'ORD', 'route_1', 420, 'note')");
        db.execSQL("INSERT INTO buses (busId, displayName, fleetOrRegNumber, operator, "
                + "serviceClass, primaryRouteId, usualDepartureMinuteOfDay, notes) "
                + "VALUES (2, 'Unlinked Bus', NULL, 'PRIVATE', 'SF', NULL, NULL, NULL)");
        db.execSQL("INSERT INTO trips (tripId, routeId, busId, operator, serviceClass, "
                + "startStopId, endStopId, startTimeMillis, endTimeMillis, dayOfWeek, "
                + "totalMovingSec, totalStopDwellSec, totalTrafficDelaySec, avgSpeedKmh, "
                + "topSpeedKmh, mapBaselineDurationSec, isManualEntry, isSyntheticDebugData) "
                + "VALUES (10, 'route_1', 1, 'KSRTC', 'ORD', 'stop_a', 'stop_c', "
                + "1000000, 4600000, 2, 3000, 100, 20, 30.0, 50.0, 600, 0, 0)");
        db.execSQL("INSERT INTO trips (tripId, routeId, busId, operator, serviceClass, "
                + "startStopId, endStopId, startTimeMillis, endTimeMillis, dayOfWeek, "
                + "totalMovingSec, totalStopDwellSec, totalTrafficDelaySec, avgSpeedKmh, "
                + "topSpeedKmh, mapBaselineDurationSec, isManualEntry, isSyntheticDebugData) "
                + "VALUES (11, 'route_1', 2, 'PRIVATE', 'SF', 'stop_a', 'stop_c', "
                + "5000000, 5000000, 2, 0, 0, 0, 0.0, 0.0, 600, 0, 0)");
        db.execSQL("INSERT INTO stop_time_logs (logId, tripId, stopId, predictedReachMillis, "
                + "predictedLeaveMillis, actualReachMillis, actualLeaveMillis, "
                + "segmentMovingSec, segmentTrafficDelaySec, haltReason, observedCellId, "
                + "isManuallyEdited) VALUES (20, 10, 'stop_a', 1000000, 1000000, "
                + "1000000, 1090000, 0, 0, 'NONE', NULL, 0)");
        db.execSQL("INSERT INTO stop_time_logs (logId, tripId, stopId, predictedReachMillis, "
                + "predictedLeaveMillis, actualReachMillis, actualLeaveMillis, "
                + "segmentMovingSec, segmentTrafficDelaySec, haltReason, observedCellId, "
                + "isManuallyEdited) VALUES (21, 10, 'stop_c', 4600000, 4600000, "
                + "4500000, 4600000, 3000, 20, 'TRAFFIC_BLOCK', 'cell', 1)");
    }

    private static void createV2Schema(SupportSQLiteDatabase db) {
        db.execSQL("CREATE TABLE IF NOT EXISTS stops (stopId TEXT NOT NULL, "
                + "stopName TEXT NOT NULL, stopCode TEXT, stopType TEXT NOT NULL, "
                + "isFareStage INTEGER NOT NULL, latitude REAL NOT NULL, "
                + "longitude REAL NOT NULL, defaultDwellSec INTEGER NOT NULL, "
                + "knownCellIds TEXT, source TEXT NOT NULL, PRIMARY KEY(stopId))");
        db.execSQL("CREATE TABLE IF NOT EXISTS routes (routeId TEXT NOT NULL, "
                + "routeName TEXT NOT NULL, originStopId TEXT NOT NULL, "
                + "destinationStopId TEXT NOT NULL, totalDistanceKm REAL NOT NULL, "
                + "mapBaselineDurationSec INTEGER NOT NULL, routePolylineEncoded TEXT, "
                + "mapProviderSource TEXT NOT NULL, lastSyncedMillis INTEGER NOT NULL, "
                + "PRIMARY KEY(routeId), "
                + "FOREIGN KEY(originStopId) REFERENCES stops(stopId) ON DELETE RESTRICT, "
                + "FOREIGN KEY(destinationStopId) REFERENCES stops(stopId) ON DELETE RESTRICT)");
        db.execSQL("CREATE TABLE IF NOT EXISTS route_stops (routeId TEXT NOT NULL, "
                + "stopId TEXT NOT NULL, sequenceOrder INTEGER NOT NULL, "
                + "distanceFromOriginKm REAL NOT NULL, mapBaselineOffsetSec INTEGER NOT NULL, "
                + "isMainStop INTEGER NOT NULL, PRIMARY KEY(routeId, stopId), "
                + "FOREIGN KEY(routeId) REFERENCES routes(routeId) ON DELETE CASCADE, "
                + "FOREIGN KEY(stopId) REFERENCES stops(stopId) ON DELETE CASCADE)");
        db.execSQL("CREATE TABLE IF NOT EXISTS buses (busId INTEGER PRIMARY KEY "
                + "AUTOINCREMENT NOT NULL, displayName TEXT NOT NULL, fleetOrRegNumber TEXT, "
                + "operator TEXT NOT NULL, serviceClass TEXT NOT NULL, "
                + "usualDepartureMinuteOfDay INTEGER, notes TEXT)");
        db.execSQL("CREATE TABLE IF NOT EXISTS bus_routes (busId INTEGER NOT NULL, "
                + "routeId TEXT NOT NULL, PRIMARY KEY(busId, routeId), "
                + "FOREIGN KEY(busId) REFERENCES buses(busId) ON DELETE CASCADE, "
                + "FOREIGN KEY(routeId) REFERENCES routes(routeId) ON DELETE CASCADE)");
        db.execSQL("CREATE TABLE IF NOT EXISTS trips (tripId INTEGER PRIMARY KEY "
                + "AUTOINCREMENT NOT NULL, routeId TEXT NOT NULL, busId INTEGER, "
                + "operator TEXT NOT NULL, serviceClass TEXT NOT NULL, "
                + "startStopId TEXT NOT NULL, endStopId TEXT NOT NULL, "
                + "routeOriginStopId TEXT, boardingStopId TEXT, journeyStatus TEXT NOT NULL, "
                + "requestedAtMillis INTEGER NOT NULL, boardingStandReachedMillis INTEGER, "
                + "actualBoardingMillis INTEGER, observedOriginDepartureMillis INTEGER, "
                + "inferredOriginDepartureMillis INTEGER, actualCompletionMillis INTEGER, "
                + "initialBaselineArrivalMillis INTEGER, "
                + "initialExpectedArrivalMillis INTEGER, livePredictedArrivalMillis INTEGER, "
                + "actualArrivalMillis INTEGER, arrivalDeviationMinutes INTEGER, "
                + "predictionSource TEXT NOT NULL, predictionConfidence REAL NOT NULL, "
                + "dayOfWeek INTEGER NOT NULL, totalMovingSec INTEGER NOT NULL, "
                + "totalStopDwellSec INTEGER NOT NULL, totalTrafficDelaySec INTEGER NOT NULL, "
                + "avgSpeedKmh REAL NOT NULL, topSpeedKmh REAL NOT NULL, "
                + "mapBaselineDurationSec INTEGER NOT NULL, isManualEntry INTEGER NOT NULL, "
                + "isSyntheticDebugData INTEGER NOT NULL, "
                + "FOREIGN KEY(routeId) REFERENCES routes(routeId) ON DELETE CASCADE, "
                + "FOREIGN KEY(busId) REFERENCES buses(busId) ON DELETE SET NULL, "
                + "FOREIGN KEY(startStopId) REFERENCES stops(stopId) ON DELETE RESTRICT, "
                + "FOREIGN KEY(endStopId) REFERENCES stops(stopId) ON DELETE RESTRICT)");
        db.execSQL("CREATE TABLE IF NOT EXISTS stop_time_logs (logId INTEGER PRIMARY KEY "
                + "AUTOINCREMENT NOT NULL, tripId INTEGER NOT NULL, stopId TEXT NOT NULL, "
                + "predictedReachMillis INTEGER NOT NULL, "
                + "predictedLeaveMillis INTEGER NOT NULL, "
                + "initialBaselineReachMillis INTEGER, livePredictedReachMillis INTEGER, "
                + "livePredictedLeaveMillis INTEGER, actualReachMillis INTEGER NOT NULL, "
                + "actualLeaveMillis INTEGER NOT NULL, segmentMovingSec INTEGER NOT NULL, "
                + "segmentTrafficDelaySec INTEGER NOT NULL, haltReason TEXT NOT NULL, "
                + "observedCellId TEXT, isManuallyEdited INTEGER NOT NULL, "
                + "FOREIGN KEY(tripId) REFERENCES trips(tripId) ON DELETE CASCADE, "
                + "FOREIGN KEY(stopId) REFERENCES stops(stopId) ON DELETE CASCADE)");
        db.execSQL("CREATE TABLE IF NOT EXISTS trip_telemetry_samples (sampleId INTEGER "
                + "PRIMARY KEY AUTOINCREMENT NOT NULL, tripId INTEGER NOT NULL, "
                + "timestampMillis INTEGER NOT NULL, distanceAlongRouteKm REAL NOT NULL, "
                + "routeProgressFraction REAL NOT NULL, speedKmh REAL NOT NULL, "
                + "locationAccuracyMeters REAL, bearingDegrees REAL, nearestStopId TEXT, "
                + "routeSegmentIndex INTEGER NOT NULL, "
                + "FOREIGN KEY(tripId) REFERENCES trips(tripId) ON DELETE CASCADE)");
    }

    private static void insertV2Fixture(SupportSQLiteDatabase db) {
        db.execSQL("INSERT INTO stops VALUES ('stop_a', 'Stand A', 'AWY', 'STAND', 1, "
                + "10.10, 76.20, 90, NULL, 'OSM')");
        db.execSQL("INSERT INTO stops VALUES ('stop_b', 'Passing B', 'LEGACY', "
                + "'PASSING_STOP', 0, 10.15, 76.25, 25, NULL, 'OSM')");
        db.execSQL("INSERT INTO stops VALUES ('stop_c', 'Hub C', 'HTR', 'MAJOR_HUB', 0, "
                + "10.20, 76.30, 45, NULL, 'OSM')");
        db.execSQL("INSERT INTO routes VALUES ('route_2', 'Existing Route', 'stop_a', "
                + "'stop_c', 5.0, 1800, 'poly2', 'OSM', 2000)");
        db.execSQL("INSERT INTO route_stops VALUES ('route_2', 'stop_a', 0, 0.0, 0, 1)");
        db.execSQL("INSERT INTO route_stops VALUES ('route_2', 'stop_b', 1, 2.5, 900, 0)");
        db.execSQL("INSERT INTO route_stops VALUES ('route_2', 'stop_c', 2, 5.0, 1800, 1)");
        db.execSQL("INSERT INTO buses (busId, displayName, fleetOrRegNumber, operator, "
                + "serviceClass, usualDepartureMinuteOfDay, notes) VALUES "
                + "(5, 'Existing Bus', 'KL05', 'KSRTC', 'LS', 510, NULL)");
        db.execSQL("INSERT INTO bus_routes VALUES (5, 'route_2')");
        db.execSQL("INSERT INTO trips (tripId, routeId, busId, operator, serviceClass, "
                + "startStopId, endStopId, routeOriginStopId, boardingStopId, journeyStatus, "
                + "requestedAtMillis, boardingStandReachedMillis, actualBoardingMillis, "
                + "observedOriginDepartureMillis, inferredOriginDepartureMillis, "
                + "actualCompletionMillis, initialBaselineArrivalMillis, "
                + "initialExpectedArrivalMillis, livePredictedArrivalMillis, "
                + "actualArrivalMillis, arrivalDeviationMinutes, predictionSource, "
                + "predictionConfidence, dayOfWeek, totalMovingSec, totalStopDwellSec, "
                + "totalTrafficDelaySec, avgSpeedKmh, topSpeedKmh, mapBaselineDurationSec, "
                + "isManualEntry, isSyntheticDebugData) VALUES "
                + "(20, 'route_2', 5, 'KSRTC', 'LS', 'stop_a', 'stop_c', 'stop_a', NULL, "
                + "'COMPLETED', 1000000, 1010000, 1020000, 1030000, 1040000, 5000000, "
                + "4500000, 5000000, 5050000, 5000000, 0, 'LIVE_GPS_ADJUSTED', 0.75, 2, "
                + "3000, 100, 20, 30.0, 45.0, 1800, 0, 0)");
        db.execSQL("INSERT INTO stop_time_logs (logId, tripId, stopId, predictedReachMillis, "
                + "predictedLeaveMillis, initialBaselineReachMillis, "
                + "livePredictedReachMillis, livePredictedLeaveMillis, actualReachMillis, "
                + "actualLeaveMillis, segmentMovingSec, segmentTrafficDelaySec, haltReason, "
                + "observedCellId, isManuallyEdited) VALUES (40, 20, 'stop_b', 4000000, "
                + "4050000, 3900000, 4100000, 4150000, 4000000, 4040000, 3000, 20, "
                + "'NONE', NULL, 0)");
        db.execSQL("INSERT INTO trip_telemetry_samples (sampleId, tripId, timestampMillis, "
                + "distanceAlongRouteKm, routeProgressFraction, speedKmh, "
                + "locationAccuracyMeters, bearingDegrees, nearestStopId, routeSegmentIndex) "
                + "VALUES (30, 20, 2500000, 4.2, 0.35, 32.5, 8.5, 90.0, 'stop_a', 1)");
    }
}
