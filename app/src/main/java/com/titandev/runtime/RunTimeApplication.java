package com.titandev.runtime;

import android.app.Application;

import androidx.appcompat.app.AppCompatDelegate;

import com.titandev.runtime.data.local.AppDatabase;
import com.titandev.runtime.data.local.AppExecutors;
import com.titandev.runtime.data.local.AppPreferences;
import com.titandev.runtime.data.map.MapProvider;
import com.titandev.runtime.data.map.OsmMapProvider;
import com.titandev.runtime.tracking.JourneyDetectionManager;

/**
 * Thin Application class exposing singleton local database, executors, preferences, and map provider.
 */
public class RunTimeApplication extends Application {

    private AppDatabase database;
    private AppExecutors executors;
    private AppPreferences preferences;
    private MapProvider mapProvider;

    @Override
    public void onCreate() {
        super.onCreate();
        this.preferences = new AppPreferences(this);
        AppCompatDelegate.setDefaultNightMode(preferences.getThemeMode());
        this.executors = new AppExecutors();
        this.database = AppDatabase.getInstance(this);
        this.mapProvider = new OsmMapProvider(preferences);
        JourneyDetectionManager.syncOnStartup(this);
    }

    public AppDatabase getDatabase() {
        return database;
    }

    public AppExecutors getExecutors() {
        return executors;
    }

    public AppPreferences getPreferences() {
        return preferences;
    }

    public MapProvider getMapProvider() {
        return mapProvider;
    }
}
