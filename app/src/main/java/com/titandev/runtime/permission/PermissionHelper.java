package com.titandev.runtime.permission;

import android.Manifest;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.location.LocationManager;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.titandev.runtime.R;

import java.util.Map;

/**
 * Feature-specific runtime permission flow for user-started live trip tracking:
 * 1) Device location services must be enabled.
 * 2) Precise foreground location (FINE + COARSE requested together); fine is required for stop
 *    matching. Approximate-only grants are explained instead of silently failing.
 * 3) POST_NOTIFICATIONS guarded strictly behind API 33+. Denial never blocks tracking, but the
 *    callback reports it honestly so the UI can explain that the ongoing notification controls are
 *    hidden.
 *
 * <p>Background location is deliberately NOT requested here. It is only used by the separately
 * opt-in automatic journey suggestion feature in Settings.</p>
 */
public final class PermissionHelper {

    public interface Callback {
        void onPermissionsReady();

        void onForegroundLocationDenied(boolean permanentlyDenied);

        /**
         * Coarse/approximate location was granted but precise location was not.
         *
         * @param canAskAgain true when the system still allows showing the precise request again
         */
        void onPreciseLocationRequired(boolean canAskAgain);

        void onLocationServicesDisabled();

        /**
         * Tracking may proceed, but the Android 13+ notification permission was denied so the
         * ongoing notification (with Pause/Resume/Stop controls) will not be visible.
         */
        void onNotificationDenied();
    }

    private static final String PERM_PREFS_NAME = "runtime_permission_prefs";
    private static final String KEY_BATTERY_HINT_SHOWN = "battery_hint_shown";

    private final AppCompatActivity activity;
    private final Callback callback;
    private final SharedPreferences permPrefs;
    private final ActivityResultLauncher<String[]> foregroundLauncher;
    private final ActivityResultLauncher<String> notificationLauncher;
    private boolean flowActive = false;

    public PermissionHelper(@NonNull AppCompatActivity activity, @NonNull Callback callback) {
        this.activity = activity;
        this.callback = callback;
        this.permPrefs = activity.getApplicationContext()
                .getSharedPreferences(PERM_PREFS_NAME, Context.MODE_PRIVATE);

        this.foregroundLauncher = activity.registerForActivityResult(
                new ActivityResultContracts.RequestMultiplePermissions(),
                this::onForegroundResult);
        this.notificationLauncher = activity.registerForActivityResult(
                new ActivityResultContracts.RequestPermission(),
                granted -> onNotificationResult());
    }

    public boolean hasForegroundLocationPermission() {
        return hasPreciseLocationPermission(activity);
    }

    public boolean hasApproximateLocationPermission() {
        return hasCoarseLocationPermission(activity);
    }

    public boolean hasBackgroundLocationPermission() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            return true;
        }
        return ContextCompat.checkSelfPermission(
                activity, Manifest.permission.ACCESS_BACKGROUND_LOCATION) == PackageManager.PERMISSION_GRANTED;
    }

    public boolean hasNotificationPermission() {
        return hasNotificationPermission(activity);
    }

    public boolean isFlowActive() {
        return flowActive;
    }

    public static boolean hasPreciseLocationPermission(@NonNull Context context) {
        return ContextCompat.checkSelfPermission(
                context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED;
    }

    public static boolean hasCoarseLocationPermission(@NonNull Context context) {
        return ContextCompat.checkSelfPermission(
                context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED;
    }

    public static boolean hasNotificationPermission(@NonNull Context context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            return true;
        }
        return ContextCompat.checkSelfPermission(
                context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED;
    }

    /**
     * True when the device location master switch is on (GPS/network location available).
     */
    public static boolean isLocationEnabled(@NonNull Context context) {
        LocationManager manager = (LocationManager) context.getApplicationContext()
                .getSystemService(Context.LOCATION_SERVICE);
        if (manager == null) {
            return false;
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            return manager.isLocationEnabled();
        }
        try {
            int mode = Settings.Secure.getInt(
                    context.getContentResolver(),
                    Settings.Secure.LOCATION_MODE,
                    Settings.Secure.LOCATION_MODE_OFF);
            return mode != Settings.Secure.LOCATION_MODE_OFF;
        } catch (RuntimeException ignored) {
            return manager.isProviderEnabled(LocationManager.GPS_PROVIDER)
                    || manager.isProviderEnabled(LocationManager.NETWORK_PROVIDER);
        }
    }

    /**
     * Runs the feature-specific permission flow and calls {@link Callback#onPermissionsReady()}
     * once done (and precise foreground location was granted and location services are on).
     */
    public void requestTrackingPermissions() {
        if (flowActive) {
            return;
        }
        if (!isLocationEnabled(activity)) {
            callback.onLocationServicesDisabled();
            return;
        }
        flowActive = true;
        if (hasForegroundLocationPermission()) {
            proceedToNotificationStep();
            return;
        }
        foregroundLauncher.launch(new String[]{
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION
        });
    }

    private void onForegroundResult(@NonNull Map<String, Boolean> result) {
        boolean fine = Boolean.TRUE.equals(result.get(Manifest.permission.ACCESS_FINE_LOCATION))
                || hasPreciseLocationPermission(activity);
        boolean coarse = Boolean.TRUE.equals(result.get(Manifest.permission.ACCESS_COARSE_LOCATION))
                || hasCoarseLocationPermission(activity);
        boolean fineRationale = ActivityCompat.shouldShowRequestPermissionRationale(
                activity, Manifest.permission.ACCESS_FINE_LOCATION);
        boolean coarseRationale = ActivityCompat.shouldShowRequestPermissionRationale(
                activity, Manifest.permission.ACCESS_COARSE_LOCATION);
        TrackingPermissionPolicy.ForegroundOutcome outcome =
                TrackingPermissionPolicy.evaluateForeground(fine, coarse, fineRationale, coarseRationale);
        if (outcome == TrackingPermissionPolicy.ForegroundOutcome.GRANTED) {
            proceedToNotificationStep();
            return;
        }
        flowActive = false;
        if (outcome == TrackingPermissionPolicy.ForegroundOutcome.APPROXIMATE_ONLY) {
            callback.onPreciseLocationRequired(fineRationale);
            return;
        }
        callback.onForegroundLocationDenied(
                outcome == TrackingPermissionPolicy.ForegroundOutcome.DENIED_PERMANENTLY);
    }

    private void proceedToNotificationStep() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                && TrackingPermissionPolicy.shouldRequestNotification(hasNotificationPermission())) {
            notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS);
            return;
        }
        finishFlow(false);
    }

    private void onNotificationResult() {
        finishFlow(!hasNotificationPermission());
    }

    private void finishFlow(boolean notificationDenied) {
        flowActive = false;
        callback.onPermissionsReady();
        if (notificationDenied) {
            callback.onNotificationDenied();
        }
    }

    public void openAppSettings() {
        Intent intent = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
        intent.setData(Uri.fromParts("package", activity.getPackageName(), null));
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        activity.startActivity(intent);
    }

    public void openLocationSettings() {
        try {
            Intent intent = new Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS);
            activity.startActivity(intent);
        } catch (RuntimeException ignored) {
            openAppSettings();
        }
    }

    public void openNotificationSettings() {
        try {
            Intent intent = new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS);
            intent.putExtra(Settings.EXTRA_APP_PACKAGE, activity.getPackageName());
            activity.startActivity(intent);
        } catch (RuntimeException ignored) {
            openAppSettings();
        }
    }

    /**
     * Shows the one-time battery guidance dialog offering a shortcut to App info settings.
     * It explains that Android/OEM battery management is user-controlled and that App info alone
     * does not disable battery optimisation or enable OEM autostart.
     */
    public void showBatteryHintIfNeeded() {
        if (permPrefs.getBoolean(KEY_BATTERY_HINT_SHOWN, false)) {
            return;
        }
        permPrefs.edit().putBoolean(KEY_BATTERY_HINT_SHOWN, true).apply();
        new MaterialAlertDialogBuilder(activity)
                .setTitle(R.string.battery_hint_title)
                .setMessage(R.string.battery_hint_body)
                .setPositiveButton(R.string.battery_hint_open_settings, (dialog, which) -> openAppSettings())
                .setNegativeButton(R.string.permission_not_now, null)
                .show();
    }
}
