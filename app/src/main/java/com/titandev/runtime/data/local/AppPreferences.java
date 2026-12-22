package com.titandev.runtime.data.local;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.appcompat.app.AppCompatDelegate;

/**
 * Local SharedPreferences store for RunTime settings, thresholds, and flags.
 */
public final class AppPreferences {

    private static final String PREFS_NAME = "runtime_prefs";

    public static final int THEME_SYSTEM = AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM;
    public static final int THEME_LIGHT = AppCompatDelegate.MODE_NIGHT_NO;
    public static final int THEME_DARK = AppCompatDelegate.MODE_NIGHT_YES;

    public static final int DEFAULT_STOP_RADIUS_METERS = 80;
    public static final int DEFAULT_STATIONARY_WARNING_SEC = 180;
    public static final int DEFAULT_DEPARTURE_CONFIRM_SEC = 20;
    public static final String DEFAULT_OVERPASS_URL = "https://overpass.private.coffee/api/interpreter";
    public static final String LEGACY_DEFAULT_OVERPASS_URL = "https://overpass-api.de/api/interpreter";

    private static final String KEY_THEME_MODE = "theme_mode";
    private static final String KEY_STOP_RADIUS_METERS = "stop_radius_meters";
    private static final String KEY_STATIONARY_WARNING_SEC = "stationary_warning_sec";
    private static final String KEY_DEPARTURE_CONFIRM_SEC = "departure_confirm_sec";
    private static final String KEY_OVERPASS_MIRROR_URL = "overpass_mirror_url";
    private static final String KEY_ONBOARDING_COMPLETE = "onboarding_complete";
    private static final String KEY_DEV_MODE_ENABLED = "dev_mode_enabled";
    private static final String KEY_DEV_VERBOSE_LOGGING = "dev_verbose_logging";
    private static final String KEY_AUTO_DETECTION_ENABLED = "auto_journey_detection_enabled";

    private final SharedPreferences prefs;

    public AppPreferences(Context context) {
        this.prefs = context.getApplicationContext().getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        migrateLegacyOverpassUrl();
    }

    private void migrateLegacyOverpassUrl() {
        if (prefs.contains(KEY_OVERPASS_MIRROR_URL)
                && LEGACY_DEFAULT_OVERPASS_URL.equals(prefs.getString(KEY_OVERPASS_MIRROR_URL, ""))) {
            prefs.edit().putString(KEY_OVERPASS_MIRROR_URL, DEFAULT_OVERPASS_URL).apply();
        }
    }

    public int getThemeMode() {
        return prefs.getInt(KEY_THEME_MODE, THEME_SYSTEM);
    }

    public void setThemeMode(int mode) {
        prefs.edit().putInt(KEY_THEME_MODE, mode).apply();
        AppCompatDelegate.setDefaultNightMode(mode);
    }

    public int getStopRadiusMeters() {
        return prefs.getInt(KEY_STOP_RADIUS_METERS, DEFAULT_STOP_RADIUS_METERS);
    }

    public void setStopRadiusMeters(int meters) {
        prefs.edit().putInt(KEY_STOP_RADIUS_METERS, Math.max(20, meters)).apply();
    }

    public int getStationaryWarningSec() {
        return prefs.getInt(KEY_STATIONARY_WARNING_SEC, DEFAULT_STATIONARY_WARNING_SEC);
    }

    public void setStationaryWarningSec(int seconds) {
        prefs.edit().putInt(KEY_STATIONARY_WARNING_SEC, Math.max(30, seconds)).apply();
    }

    /**
     * Minimum sustained forward movement duration (seconds) required before automatic departure
     * confirmation. Manual confirmation remains available while waiting.
     */
    public int getDepartureConfirmSec() {
        return Math.max(5, prefs.getInt(KEY_DEPARTURE_CONFIRM_SEC, DEFAULT_DEPARTURE_CONFIRM_SEC));
    }

    public void setDepartureConfirmSec(int seconds) {
        prefs.edit().putInt(KEY_DEPARTURE_CONFIRM_SEC, Math.max(5, seconds)).apply();
    }

    public String getOverpassMirrorUrl() {
        String url = prefs.getString(KEY_OVERPASS_MIRROR_URL, DEFAULT_OVERPASS_URL);
        return (url == null || url.trim().isEmpty()) ? DEFAULT_OVERPASS_URL : url.trim();
    }

    public void setOverpassMirrorUrl(String url) {
        String sanitized = (url == null || url.trim().isEmpty()) ? DEFAULT_OVERPASS_URL : url.trim();
        prefs.edit().putString(KEY_OVERPASS_MIRROR_URL, sanitized).apply();
    }

    public boolean isOnboardingComplete() {
        return prefs.getBoolean(KEY_ONBOARDING_COMPLETE, false);
    }

    public void setOnboardingComplete(boolean complete) {
        prefs.edit().putBoolean(KEY_ONBOARDING_COMPLETE, complete).apply();
    }

    public boolean isDevModeEnabled() {
        return prefs.getBoolean(KEY_DEV_MODE_ENABLED, false);
    }

    public void setDevModeEnabled(boolean enabled) {
        prefs.edit().putBoolean(KEY_DEV_MODE_ENABLED, enabled).apply();
    }

    public boolean isDevVerboseLogging() {
        return prefs.getBoolean(KEY_DEV_VERBOSE_LOGGING, false);
    }

    public void setDevVerboseLogging(boolean enabled) {
        prefs.edit().putBoolean(KEY_DEV_VERBOSE_LOGGING, enabled).apply();
    }

    /**
     * Opt-in automatic bus-journey suggestions. Disabled by default and never enabled without
     * explicit user consent and the required activity-recognition/location permissions.
     */
    public boolean isAutoDetectionEnabled() {
        return prefs.getBoolean(KEY_AUTO_DETECTION_ENABLED, false);
    }

    public void setAutoDetectionEnabled(boolean enabled) {
        prefs.edit().putBoolean(KEY_AUTO_DETECTION_ENABLED, enabled).apply();
    }
}
