package com.titandev.runtime.permission;

import android.os.Build;

import com.titandev.runtime.R;

/**
 * Selects device/ROM-specific settings instructions. Only a confirmed Xiaomi MIUI 14 build gets
 * the MIUI 14 menu paths; generic Android guidance never pretends to be a universal MIUI path,
 * and MIUI guidance is explicitly marked as Xiaomi/MIUI-specific.
 */
public final class SettingsGuidance {

    private SettingsGuidance() {
    }

    public static OemGuidanceProfile profile() {
        return OemGuidanceProfile.detect(
                Build.MANUFACTURER,
                Build.DISPLAY,
                Build.VERSION.INCREMENTAL,
                Build.FINGERPRINT);
    }

    public static int titleRes(OemGuidanceProfile profile, SettingsHandoffTarget target) {
        if (target == null) {
            return R.string.permission_open_settings;
        }
        switch (target) {
            case FOREGROUND_LOCATION:
                if (profile == OemGuidanceProfile.XIAOMI_MIUI_14) {
                    return R.string.settings_guidance_location_title_miui14;
                }
                if (profile != null && profile.isXiaomiMiui()) {
                    return R.string.settings_guidance_location_title_miui;
                }
                return R.string.settings_guidance_location_title_generic;
            case BACKGROUND_LOCATION:
                if (profile == OemGuidanceProfile.XIAOMI_MIUI_14) {
                    return R.string.settings_guidance_background_title_miui14;
                }
                if (profile != null && profile.isXiaomiMiui()) {
                    return R.string.settings_guidance_background_title_miui;
                }
                return R.string.settings_guidance_background_title_generic;
            case ACTIVITY_RECOGNITION:
                return R.string.settings_guidance_activity_title;
            case AUTOSTART_BATTERY:
                if (profile == OemGuidanceProfile.XIAOMI_MIUI_14) {
                    return R.string.battery_hint_title_miui14;
                }
                if (profile != null && profile.isXiaomiMiui()) {
                    return R.string.battery_hint_title_miui;
                }
                return R.string.battery_hint_title;
            case NOTIFICATION:
                return R.string.permission_notification_denied_title;
            case LOCATION_SERVICES:
                return R.string.permission_location_services_title;
            case APP_DETAILS:
            default:
                return R.string.permission_open_settings;
        }
    }

    public static int bodyRes(OemGuidanceProfile profile, SettingsHandoffTarget target) {
        if (target == null) {
            return R.string.permission_location_denied_body;
        }
        switch (target) {
            case FOREGROUND_LOCATION:
                if (profile == OemGuidanceProfile.XIAOMI_MIUI_14) {
                    return R.string.settings_guidance_location_body_miui14;
                }
                if (profile != null && profile.isXiaomiMiui()) {
                    return R.string.settings_guidance_location_body_miui;
                }
                return R.string.settings_guidance_location_body_generic;
            case BACKGROUND_LOCATION:
                if (profile == OemGuidanceProfile.XIAOMI_MIUI_14) {
                    return R.string.settings_guidance_background_body_miui14;
                }
                if (profile != null && profile.isXiaomiMiui()) {
                    return R.string.settings_guidance_background_body_miui;
                }
                return R.string.settings_guidance_background_body_generic;
            case ACTIVITY_RECOGNITION:
                return R.string.settings_guidance_activity_body;
            case AUTOSTART_BATTERY:
                if (profile == OemGuidanceProfile.XIAOMI_MIUI_14) {
                    return R.string.battery_hint_body_miui14;
                }
                if (profile != null && profile.isXiaomiMiui()) {
                    return R.string.battery_hint_body_miui;
                }
                return R.string.battery_hint_body;
            case NOTIFICATION:
                return R.string.permission_notification_denied_body;
            case LOCATION_SERVICES:
                return R.string.permission_location_services_body;
            case APP_DETAILS:
            default:
                return R.string.permission_location_permanently_denied_body;
        }
    }

    public static int positiveButtonRes(OemGuidanceProfile profile) {
        if (profile != null && profile.isXiaomiMiui()) {
            return R.string.permission_open_settings_miui;
        }
        return R.string.permission_open_settings;
    }
}
