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
            Cursor tripsCols = migrated.rawQuery("PRAGMA table_info(trips)");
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
            Cursor logCols = migrated.rawQuery("PRAGMA table_info(stop_time_logs)");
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
            Cursor tables = migrated.rawQuery(
                    "SELECT name FROM sqlite_master WHERE type = 'table' "
                            + "AND name = 'journey_suggestions'");
            try {
                found = tables.moveToFirst();
            } finally {
                tables.close();
            }
            assertTrue("journey_suggestions table must exist", found);
            Cursor preserved = migrated.rawQuery(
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
}
