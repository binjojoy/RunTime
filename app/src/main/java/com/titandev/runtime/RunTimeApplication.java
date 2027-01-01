package com.titandev.runtime;

import android.app.Activity;
import android.app.Application;
import android.os.Bundle;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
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
        registerActivityLifecycleCallbacks(new DetectionRegistrationResumeCallbacks());
    }

    /**
     * On every app resume, keep opt-in automatic detection registration/cleanup in sync with the
     * current opt-in preference and permission state. It is a no-op when already enabled or off.
     */
    private static final class DetectionRegistrationResumeCallbacks
            implements ActivityLifecycleCallbacks {
        @Override
        public void onActivityResumed(@NonNull Activity activity) {
            JourneyDetectionManager.syncOnStartup(activity);
        }

        @Override
        public void onActivityCreated(@NonNull Activity activity, @Nullable Bundle state) {
        }

        @Override
        public void onActivityStarted(@NonNull Activity activity) {
        }

        @Override
        public void onActivityPaused(@NonNull Activity activity) {
        }

        @Override
        public void onActivityStopped(@NonNull Activity activity) {
        }

        @Override
        public void onActivitySaveInstanceState(
                @NonNull Activity activity, @NonNull Bundle outState) {
        }

        @Override
        public void onActivityDestroyed(@NonNull Activity activity) {
        }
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
