package com.titandev.runtime.permission;

/**
 * Context of a settings handoff. Each target has its own manual tap-by-tap instructions and
 * its own public intent fallback; none is labelled as a dedicated system permission subpage.
 */
public enum SettingsHandoffTarget {
    APP_DETAILS,
    FOREGROUND_LOCATION,
    BACKGROUND_LOCATION,
    ACTIVITY_RECOGNITION,
    AUTOSTART_BATTERY,
    NOTIFICATION,
    LOCATION_SERVICES
}
