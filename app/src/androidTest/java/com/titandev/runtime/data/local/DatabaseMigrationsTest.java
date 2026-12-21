package com.titandev.runtime.data.local;

import android.content.Context;
import android.database.Cursor;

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
}
