package com.titandev.runtime.permission;

import android.provider.Settings;

import java.util.Collections;
import java.util.Map;

/**
 * Chooses the safest settings handoff for each permission category.
 *
 * <p>Public Android intents are always the fallback. A vendor-specific MIUI settings activity
 * is considered only as an explicit, resolvable best-effort shortcut on Xiaomi/MIUI devices;
 * it is never assumed to exist and is never the only route.</p>
 */
public final class SettingsHandoffPlanner {

    public static final String ACTION_APPLICATION_DETAILS_SETTINGS =
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS;
    public static final String ACTION_APP_NOTIFICATION_SETTINGS =
            Settings.ACTION_APP_NOTIFICATION_SETTINGS;
    public static final String ACTION_LOCATION_SOURCE_SETTINGS =
            Settings.ACTION_LOCATION_SOURCE_SETTINGS;
    public static final String EXTRA_APP_PACKAGE = Settings.EXTRA_APP_PACKAGE;

    // Known, non-public MIUI settings shortcuts. They are only attempted after package and
    // component resolution succeeds and always fall back to App Details.
    static final String MIUI_SECURITY_PACKAGE = "com.miui.securitycenter";
    static final String MIUI_PERMISSIONS_ACTIVITY =
            "com.miui.permcenter.permissions.PermissionsEditorActivity";
    static final String MIUI_AUTOSTART_ACTIVITY =
            "com.miui.permcenter.autostart.AutoStartManagementActivity";
    static final String MIUI_EXTRA_PACKAGE_NAME = "extra_pkgname";

    public interface Resolver {
        boolean canResolve(SettingsIntentSpec spec);
    }

    public static final class HandoffPlan {
        private final SettingsIntentSpec primary;
        private final SettingsIntentSpec fallback;
        private final boolean oemShortcut;

        HandoffPlan(SettingsIntentSpec primary, SettingsIntentSpec fallback, boolean oemShortcut) {
            this.primary = primary;
            this.fallback = fallback;
            this.oemShortcut = oemShortcut;
        }

        public SettingsIntentSpec getPrimary() {
            return primary;
        }

        public SettingsIntentSpec getFallback() {
            return fallback;
        }

        public boolean isOemShortcut() {
            return oemShortcut;
        }
    }

    private SettingsHandoffPlanner() {
    }

    public static HandoffPlan plan(
            SettingsHandoffTarget target,
            OemGuidanceProfile profile,
            String packageName,
            Resolver resolver) {
        String safePackage = packageName == null ? "" : packageName;
        SettingsIntentSpec appDetails = appDetails(safePackage);
        if (target == null) {
            return new HandoffPlan(appDetails, appDetails, false);
        }
        switch (target) {
            case NOTIFICATION: {
                SettingsIntentSpec notification = notificationSettings(safePackage);
                return new HandoffPlan(notification, appDetails, false);
            }
            case LOCATION_SERVICES: {
                SettingsIntentSpec location = locationServices();
                return new HandoffPlan(location, appDetails, false);
            }
            case FOREGROUND_LOCATION:
            case BACKGROUND_LOCATION: {
                if (profile != null && profile.isXiaomiMiui()) {
                    SettingsIntentSpec shortcut = miuiPermissionsShortcut(safePackage);
                    if (canResolveSafely(resolver, shortcut)) {
                        return new HandoffPlan(shortcut, appDetails, true);
                    }
                }
                return new HandoffPlan(appDetails, appDetails, false);
            }
            case AUTOSTART_BATTERY: {
                if (profile != null && profile.isXiaomiMiui()) {
                    SettingsIntentSpec shortcut = miuiAutostartShortcut();
                    if (canResolveSafely(resolver, shortcut)) {
                        return new HandoffPlan(shortcut, appDetails, true);
                    }
                }
                return new HandoffPlan(appDetails, appDetails, false);
            }
            case ACTIVITY_RECOGNITION:
            case APP_DETAILS:
            default:
                return new HandoffPlan(appDetails, appDetails, false);
        }
    }

    public static SettingsIntentSpec appDetails(String packageName) {
        String safePackage = packageName == null ? "" : packageName;
        return new SettingsIntentSpec(
                ACTION_APPLICATION_DETAILS_SETTINGS,
                "package:" + safePackage,
                null,
                null,
                Collections.emptyMap());
    }

    static SettingsIntentSpec notificationSettings(String packageName) {
        Map<String, String> extras = Collections.singletonMap(EXTRA_APP_PACKAGE, packageName);
        return new SettingsIntentSpec(
                ACTION_APP_NOTIFICATION_SETTINGS,
                null,
                null,
                null,
                extras);
    }

    static SettingsIntentSpec locationServices() {
        return new SettingsIntentSpec(
                ACTION_LOCATION_SOURCE_SETTINGS,
                null,
                null,
                null,
                Collections.emptyMap());
    }

    static SettingsIntentSpec miuiPermissionsShortcut(String packageName) {
        Map<String, String> extras = Collections.singletonMap(MIUI_EXTRA_PACKAGE_NAME, packageName);
        return new SettingsIntentSpec(
                null,
                null,
                MIUI_SECURITY_PACKAGE,
                MIUI_PERMISSIONS_ACTIVITY,
                extras);
    }

    static SettingsIntentSpec miuiAutostartShortcut() {
        return new SettingsIntentSpec(
                null,
                null,
                MIUI_SECURITY_PACKAGE,
                MIUI_AUTOSTART_ACTIVITY,
                Collections.emptyMap());
    }

    private static boolean canResolveSafely(Resolver resolver, SettingsIntentSpec spec) {
        if (resolver == null) {
            return false;
        }
        try {
            return resolver.canResolve(spec);
        } catch (RuntimeException ignored) {
            return false;
        }
    }
}
