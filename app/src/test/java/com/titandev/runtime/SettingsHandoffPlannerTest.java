package com.titandev.runtime;

import com.titandev.runtime.permission.OemGuidanceProfile;
import com.titandev.runtime.permission.SettingsHandoffExecutor;
import com.titandev.runtime.permission.SettingsHandoffPlanner;
import com.titandev.runtime.permission.SettingsHandoffPlanner.HandoffPlan;
import com.titandev.runtime.permission.SettingsHandoffTarget;
import com.titandev.runtime.permission.SettingsIntentSpec;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

public class SettingsHandoffPlannerTest {

    private static final String PKG = "com.titandev.runtime";

    @Test
    public void genericLocationDenial_fallsBackToPublicAppDetailsIntent() {
        HandoffPlan plan = SettingsHandoffPlanner.plan(
                SettingsHandoffTarget.FOREGROUND_LOCATION,
                OemGuidanceProfile.OTHER_ANDROID,
                PKG,
                spec -> false);

        assertFalse(plan.isOemShortcut());
        assertEquals(SettingsHandoffPlanner.ACTION_APPLICATION_DETAILS_SETTINGS,
                plan.getPrimary().getAction());
        assertEquals("package:" + PKG, plan.getPrimary().getData());
        assertEquals("package:" + PKG, plan.getFallback().getData());
    }

    @Test
    public void miuiLocationShortcut_usedOnlyWhenVerifiedResolvable() {
        HandoffPlan unavailable = SettingsHandoffPlanner.plan(
                SettingsHandoffTarget.FOREGROUND_LOCATION,
                OemGuidanceProfile.XIAOMI_MIUI_14,
                PKG,
                spec -> false);
        assertFalse(unavailable.isOemShortcut());
        assertEquals(SettingsHandoffPlanner.ACTION_APPLICATION_DETAILS_SETTINGS,
                unavailable.getPrimary().getAction());

        List<SettingsIntentSpec> resolved = new ArrayList<>();
        HandoffPlan available = SettingsHandoffPlanner.plan(
                SettingsHandoffTarget.FOREGROUND_LOCATION,
                OemGuidanceProfile.XIAOMI_MIUI_14,
                PKG,
                spec -> {
                    resolved.add(spec);
                    return true;
                });
        assertTrue(available.isOemShortcut());
        assertTrue(available.getPrimary().isExplicitComponent());
        assertEquals("com.miui.securitycenter", available.getPrimary().getComponentPackage());
        assertEquals("com.miui.permcenter.permissions.PermissionsEditorActivity",
                available.getPrimary().getComponentClass());
        assertEquals(PKG, available.getPrimary().getExtras().get("extra_pkgname"));
        // Fallback is still the supported public App Details intent.
        assertEquals(SettingsHandoffPlanner.ACTION_APPLICATION_DETAILS_SETTINGS,
                available.getFallback().getAction());
        assertEquals("package:" + PKG, available.getFallback().getData());
    }

    @Test
    public void miuiAutostartShortcut_usedOnlyWhenVerifiedResolvable() {
        HandoffPlan unavailable = SettingsHandoffPlanner.plan(
                SettingsHandoffTarget.AUTOSTART_BATTERY,
                OemGuidanceProfile.XIAOMI_MIUI_14,
                PKG,
                spec -> false);
        assertFalse(unavailable.isOemShortcut());
        assertEquals(SettingsHandoffPlanner.ACTION_APPLICATION_DETAILS_SETTINGS,
                unavailable.getPrimary().getAction());

        HandoffPlan available = SettingsHandoffPlanner.plan(
                SettingsHandoffTarget.AUTOSTART_BATTERY,
                OemGuidanceProfile.XIAOMI_MIUI_14,
                PKG,
                spec -> true);
        assertTrue(available.isOemShortcut());
        assertEquals("com.miui.securitycenter", available.getPrimary().getComponentPackage());
        assertEquals("com.miui.permcenter.autostart.AutoStartManagementActivity",
                available.getPrimary().getComponentClass());
        assertEquals(SettingsHandoffPlanner.ACTION_APPLICATION_DETAILS_SETTINGS,
                available.getFallback().getAction());
    }

    @Test
    public void nonMiuiDevicesNeverAttemptMiuiShortcut() {
        HandoffPlan plan = SettingsHandoffPlanner.plan(
                SettingsHandoffTarget.AUTOSTART_BATTERY,
                OemGuidanceProfile.OTHER_ANDROID,
                PKG,
                spec -> true);
        assertFalse(plan.isOemShortcut());
        assertEquals(SettingsHandoffPlanner.ACTION_APPLICATION_DETAILS_SETTINGS,
                plan.getPrimary().getAction());
    }

    @Test
    public void resolverThrowing_isTreatedAsUnavailableAndFallsBackSafely() {
        HandoffPlan plan = SettingsHandoffPlanner.plan(
                SettingsHandoffTarget.FOREGROUND_LOCATION,
                OemGuidanceProfile.XIAOMI_MIUI_14,
                PKG,
                spec -> {
                    throw new SecurityException("package not visible");
                });
        assertFalse(plan.isOemShortcut());
        assertEquals(SettingsHandoffPlanner.ACTION_APPLICATION_DETAILS_SETTINGS,
                plan.getPrimary().getAction());
    }

    @Test
    public void oemShortcutLaunchFailure_fallsBackToPublicAppDetailsIntent() {
        HandoffPlan plan = SettingsHandoffPlanner.plan(
                SettingsHandoffTarget.FOREGROUND_LOCATION,
                OemGuidanceProfile.XIAOMI_MIUI_14,
                PKG,
                spec -> true);
        List<SettingsIntentSpec> attempted = new ArrayList<>();
        SettingsHandoffExecutor.Result result = SettingsHandoffExecutor.execute(plan, spec -> {
            attempted.add(spec);
            if (spec.isExplicitComponent()) {
                throw new SecurityException("vendor shortcut denied");
            }
        });

        assertTrue(result.isLaunched());
        assertTrue(result.isFallbackUsed());
        assertEquals(2, attempted.size());
        assertTrue(attempted.get(0).isExplicitComponent());
        assertEquals(SettingsHandoffPlanner.ACTION_APPLICATION_DETAILS_SETTINGS,
                attempted.get(1).getAction());
        assertEquals("package:" + PKG, attempted.get(1).getData());
        assertEquals(SettingsHandoffPlanner.ACTION_APPLICATION_DETAILS_SETTINGS,
                result.getSpec().getAction());
    }

    @Test
    public void notificationAndLocationSettings_useTheirPublicIntentsWithAppDetailsFallback() {
        HandoffPlan notification = SettingsHandoffPlanner.plan(
                SettingsHandoffTarget.NOTIFICATION,
                OemGuidanceProfile.OTHER_ANDROID,
                PKG,
                spec -> false);
        assertEquals(SettingsHandoffPlanner.ACTION_APP_NOTIFICATION_SETTINGS,
                notification.getPrimary().getAction());
        assertEquals(PKG, notification.getPrimary().getExtras()
                .get(SettingsHandoffPlanner.EXTRA_APP_PACKAGE));
        assertEquals(SettingsHandoffPlanner.ACTION_APPLICATION_DETAILS_SETTINGS,
                notification.getFallback().getAction());

        HandoffPlan location = SettingsHandoffPlanner.plan(
                SettingsHandoffTarget.LOCATION_SERVICES,
                OemGuidanceProfile.OTHER_ANDROID,
                PKG,
                spec -> false);
        assertEquals(SettingsHandoffPlanner.ACTION_LOCATION_SOURCE_SETTINGS,
                location.getPrimary().getAction());
        assertEquals(SettingsHandoffPlanner.ACTION_APPLICATION_DETAILS_SETTINGS,
                location.getFallback().getAction());

        List<SettingsIntentSpec> attempted = new ArrayList<>();
        SettingsHandoffExecutor.Result result = SettingsHandoffExecutor.execute(
                notification, spec -> {
                    attempted.add(spec);
                    if (attempted.size() == 1) {
                        throw new RuntimeException("settings page unavailable");
                    }
                });
        assertTrue(result.isLaunched());
        assertTrue(result.isFallbackUsed());
        assertEquals(SettingsHandoffPlanner.ACTION_APPLICATION_DETAILS_SETTINGS,
                result.getSpec().getAction());
    }

    @Test
    public void appDetailsSpec_hasPackageUriAndNoHiddenAction() {
        SettingsIntentSpec spec = SettingsHandoffPlanner.appDetails(PKG);
        assertNotNull(spec.getAction());
        assertEquals("android.settings.APPLICATION_DETAILS_SETTINGS", spec.getAction());
        assertEquals("package:" + PKG, spec.getData());
        assertTrue(spec.getExtras().isEmpty());
    }
}
