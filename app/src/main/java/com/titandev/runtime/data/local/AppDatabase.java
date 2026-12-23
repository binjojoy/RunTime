package com.titandev.runtime.data.local;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.room.Database;
import androidx.room.Room;
import androidx.room.RoomDatabase;
import androidx.room.TypeConverters;
import androidx.sqlite.db.SupportSQLiteDatabase;

import com.titandev.runtime.data.local.dao.BusDao;
import com.titandev.runtime.data.local.dao.JourneySuggestionDao;
import com.titandev.runtime.data.local.dao.RouteDao;
import com.titandev.runtime.data.local.dao.StopDao;
import com.titandev.runtime.data.local.dao.StopTimeLogDao;
import com.titandev.runtime.data.local.dao.TripDao;
import com.titandev.runtime.data.local.dao.TripTelemetryDao;
import com.titandev.runtime.data.local.entity.BusEntity;
import com.titandev.runtime.data.local.entity.BusRouteEntity;
import com.titandev.runtime.data.local.entity.JourneySuggestionEntity;
import com.titandev.runtime.data.local.entity.RouteEntity;
import com.titandev.runtime.data.local.entity.RouteStopEntity;
import com.titandev.runtime.data.local.entity.StopEntity;
import com.titandev.runtime.data.local.entity.StopTimeLogEntity;
import com.titandev.runtime.data.local.entity.TripEntity;
import com.titandev.runtime.data.local.entity.TripTelemetrySampleEntity;

/**
 * Local-only Room 2.8.5 database.
 * Starts completely empty on first launch (0 routes, 0 stops, 0 buses, 0 trips).
 */
@Database(
        entities = {
                StopEntity.class,
                RouteEntity.class,
                RouteStopEntity.class,
                BusEntity.class,
                BusRouteEntity.class,
                TripEntity.class,
                StopTimeLogEntity.class,
                TripTelemetrySampleEntity.class,
                JourneySuggestionEntity.class
        },
        version = 8,
        exportSchema = true
)
@TypeConverters({RoomConverters.class})
public abstract class AppDatabase extends RoomDatabase {

    private static final String DB_NAME = "runtime_local.db";
    private static volatile AppDatabase instance;

    public abstract StopDao stopDao();

    public abstract RouteDao routeDao();

    public abstract BusDao busDao();

    public abstract TripDao tripDao();

    public abstract StopTimeLogDao stopTimeLogDao();

    public abstract TripTelemetryDao tripTelemetryDao();

    public abstract JourneySuggestionDao journeySuggestionDao();

    public static AppDatabase getInstance(Context context) {
        if (instance == null) {
            synchronized (AppDatabase.class) {
                if (instance == null) {
                    instance = Room.databaseBuilder(
                            context.getApplicationContext(),
                            AppDatabase.class,
                            DB_NAME
                    ).addCallback(new RoomDatabase.Callback() {
                        @Override
                        public void onCreate(@NonNull SupportSQLiteDatabase db) {
                            super.onCreate(db);
                            DatabaseMigrations.installStopCodeTriggers(db);
                        }
                    }).addMigrations(
                            DatabaseMigrations.MIGRATION_1_2,
                            DatabaseMigrations.MIGRATION_2_3,
                            DatabaseMigrations.MIGRATION_3_4,
                            DatabaseMigrations.MIGRATION_4_5,
                            DatabaseMigrations.MIGRATION_5_6,
                            DatabaseMigrations.MIGRATION_6_7,
                            DatabaseMigrations.MIGRATION_7_8
                    ).build();
                }
            }
        }
        return instance;
    }
}
