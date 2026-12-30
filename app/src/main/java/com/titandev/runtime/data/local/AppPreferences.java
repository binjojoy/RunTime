package com.titandev.runtime.data.local;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.appcompat.app.AppCompatDelegate;

import com.titandev.runtime.domain.ProfileIdentity;
import com.titandev.runtime.domain.StopDetectionSensitivity;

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
    private static final String KEY_PRIVACY_CONSENT_ACCEPTED = "privacy_consent_accepted";
    private static final String KEY_AUTO_DETECTION_OPT_IN_REQUESTED =
            "auto_detection_opt_in_requested";
    private static final String KEY_DEV_MODE_ENABLED = "dev_mode_enabled";
    private static final String KEY_DEV_VERBOSE_LOGGING = "dev_verbose_logging";
    private static final String KEY_AUTO_DETECTION_ENABLED = "auto_journey_detection_enabled";
    private static final String KEY_TRAFFIC_ALERTS_ENABLED = "traffic_alerts_enabled";
    private static final String KEY_HALT_ALERTS_ENABLED = "halt_alerts_enabled";
    private static final String KEY_DETAILED_TRACKING_NOTIFICATION = "detailed_tracking_notification";
    private static final String KEY_STOP_DETECTION_SENSITIVITY = "stop_detection_sensitivity";
    private static final String KEY_RECENT_SEARCHES_JSON = "search_recent_searches_v1";
    private static final String KEY_PROFILE_DISPLAY_NAME = "profile_display_name";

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

    /**
     * Local-only acknowledgement of the Privacy Policy and Terms and Conditions. Stored on this
     * device in SharedPreferences; never linked to an account or synced remotely.
     */
    public boolean isPrivacyConsentAccepted() {
        return prefs.getBoolean(KEY_PRIVACY_CONSENT_ACCEPTED, false);
    }

    public void setPrivacyConsentAccepted(boolean accepted) {
        prefs.edit().putBoolean(KEY_PRIVACY_CONSENT_ACCEPTED, accepted).apply();
    }

    /**
     * Marks the first-run walkthrough and explicit Privacy &amp; Terms acknowledgement complete.
     * Existing installs that already have onboarding_complete keep their completed state.
     */
    public void setOnboardingAndConsentComplete() {
        prefs.edit()
                .putBoolean(KEY_ONBOARDING_COMPLETE, true)
                .putBoolean(KEY_PRIVACY_CONSENT_ACCEPTED, true)
                .apply();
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

    /**
     * Explicit automatic-suggestions opt-in chosen during the first-run Welcome walkthrough,
     * saved until Settings can request the required activity-recognition and background-location
     * permissions. It never enables detection or prompts for permissions by itself.
     */
    public boolean isAutoDetectionOptInRequested() {
        return prefs.getBoolean(KEY_AUTO_DETECTION_OPT_IN_REQUESTED, false);
    }

    public void setAutoDetectionOptInRequested(boolean requested) {
        prefs.edit().putBoolean(KEY_AUTO_DETECTION_OPT_IN_REQUESTED, requested).apply();
    }

    /**
     * Controls the confirmed-traffic alert banner while a live trip is active. It never creates
     * traffic evidence; it only decides whether confirmed traffic alerts are displayed.
     */
    public boolean areTrafficAlertsEnabled() {
        return prefs.getBoolean(KEY_TRAFFIC_ALERTS_ENABLED, true);
    }

    public void setTrafficAlertsEnabled(boolean enabled) {
        prefs.edit().putBoolean(KEY_TRAFFIC_ALERTS_ENABLED, enabled).apply();
    }

    /**
     * Controls unexpected-halt alert presentation while a live trip is active.
     */
    public boolean areHaltAlertsEnabled() {
        return prefs.getBoolean(KEY_HALT_ALERTS_ENABLED, true);
    }

    public void setHaltAlertsEnabled(boolean enabled) {
        prefs.edit().putBoolean(KEY_HALT_ALERTS_ENABLED, enabled).apply();
    }

    /**
     * Controls whether the ongoing tracking notification shows detailed stop distance and
     * predicted-arrival lines. The compact notification always shows route, state and next stop.
     */
    public boolean isDetailedTrackingNotificationEnabled() {
        return prefs.getBoolean(KEY_DETAILED_TRACKING_NOTIFICATION, true);
    }

    public void setDetailedTrackingNotificationEnabled(boolean enabled) {
        prefs.edit().putBoolean(KEY_DETAILED_TRACKING_NOTIFICATION, enabled).apply();
    }

    public StopDetectionSensitivity getStopDetectionSensitivity() {
        int key = prefs.getInt(KEY_STOP_DETECTION_SENSITIVITY, StopDetectionSensitivity.DEFAULT_KEY);
        return StopDetectionSensitivity.fromKey(StopDetectionSensitivity.clampKey(key));
    }

    public void setStopDetectionSensitivity(StopDetectionSensitivity sensitivity) {
        StopDetectionSensitivity safe = sensitivity != null
                ? sensitivity : StopDetectionSensitivity.STANDARD;
        prefs.edit().putInt(KEY_STOP_DETECTION_SENSITIVITY, safe.key).apply();
    }

    /**
     * Locally persisted recent Search routes as bounded JSON. Stored only in SharedPreferences;
     * never synced to a cloud or account.
     */
    public String getRecentSearchJson() {
        String value = prefs.getString(KEY_RECENT_SEARCHES_JSON, "[]");
        return value != null ? value : "[]";
    }

    public void setRecentSearchJson(String json) {
        prefs.edit().putString(
                KEY_RECENT_SEARCHES_JSON, json != null ? json : "[]").apply();
    }

    public void clearRecentSearchJson() {
        prefs.edit().remove(KEY_RECENT_SEARCHES_JSON).apply();
    }

    /**
     * Local-only display name shown on the Profile screen. Never synced or tied to an account.
     * Blank, whitespace-only or default names resolve to the neutral "Your RunTime" default.
     */
    public String getProfileDisplayName() {
        return ProfileIdentity.normalizeDisplayName(
                prefs.getString(KEY_PROFILE_DISPLAY_NAME, null));
    }

    public void setProfileDisplayName(String raw) {
        String normalized = ProfileIdentity.normalizeDisplayName(raw);
        if (ProfileIdentity.DEFAULT_DISPLAY_NAME.equals(normalized)) {
            prefs.edit().remove(KEY_PROFILE_DISPLAY_NAME).apply();
        } else {
            prefs.edit().putString(KEY_PROFILE_DISPLAY_NAME, normalized).apply();
        }
    }

    /**
     * Effective stop geofence radius after applying the user's sensitivity setting to the base
     * stop radius.
     */
    public int getEffectiveStopRadiusMeters() {
        return getStopDetectionSensitivity().scaleMeters(getStopRadiusMeters());
    }
}
