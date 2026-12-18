package com.titandev.runtime.permission;

import android.Manifest;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.titandev.runtime.R;

import java.util.Map;

/**
 * Staged runtime permission flow for live trip tracking:
 * 1) Foreground location (FINE + COARSE together in one dialog).
 * 2) Background location (separate rationale dialog + request, only after foreground is granted).
 * 3) POST_NOTIFICATIONS guarded strictly behind API 33+.
 * Also offers a one-time battery/autostart hint that opens App info settings.
 */
public final class PermissionHelper {

    public interface Callback {
        void onPermissionsReady();

        void onForegroundLocationDenied(boolean permanentlyDenied);
    }

    private static final String PERM_PREFS_NAME = "runtime_permission_prefs";
    private static final String KEY_BATTERY_HINT_SHOWN = "battery_hint_shown";

    private final AppCompatActivity activity;
    private final Callback callback;
    private final SharedPreferences permPrefs;
    private final ActivityResultLauncher<String[]> foregroundLauncher;
    private final ActivityResultLauncher<String> backgroundLauncher;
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
        this.backgroundLauncher = activity.registerForActivityResult(
                new ActivityResultContracts.RequestPermission(),
                granted -> onBackgroundResult());
        this.notificationLauncher = activity.registerForActivityResult(
                new ActivityResultContracts.RequestPermission(),
                granted -> onNotificationResult());
    }

    public boolean hasForegroundLocationPermission() {
        boolean fine = ContextCompat.checkSelfPermission(
                activity, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED;
        boolean coarse = ContextCompat.checkSelfPermission(
                activity, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED;
        return fine || coarse;
    }

    public boolean hasBackgroundLocationPermission() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            return true;
        }
        return ContextCompat.checkSelfPermission(
                activity, Manifest.permission.ACCESS_BACKGROUND_LOCATION) == PackageManager.PERMISSION_GRANTED;
    }

    public boolean hasNotificationPermission() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            return true;
        }
        return ContextCompat.checkSelfPermission(
                activity, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED;
    }

    public boolean isFlowActive() {
        return flowActive;
    }

    /**
     * Runs the staged permission flow and calls {@link Callback#onPermissionsReady()} once done
     * (and foreground location was granted).
     */
    public void requestTrackingPermissions() {
        if (flowActive) {
            return;
        }
        flowActive = true;
        if (hasForegroundLocationPermission()) {
            proceedToBackgroundStep();
            return;
        }
        foregroundLauncher.launch(new String[]{
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION
        });
    }

    private void onForegroundResult(@NonNull Map<String, Boolean> result) {
        boolean granted = Boolean.TRUE.equals(result.get(Manifest.permission.ACCESS_FINE_LOCATION))
                || Boolean.TRUE.equals(result.get(Manifest.permission.ACCESS_COARSE_LOCATION))
                || hasForegroundLocationPermission();
        if (!granted) {
            flowActive = false;
            boolean permanentlyDenied =
                    !ActivityCompat.shouldShowRequestPermissionRationale(
                            activity, Manifest.permission.ACCESS_FINE_LOCATION)
                            && !ActivityCompat.shouldShowRequestPermissionRationale(
                            activity, Manifest.permission.ACCESS_COARSE_LOCATION);
            callback.onForegroundLocationDenied(permanentlyDenied);
            return;
        }
        proceedToBackgroundStep();
    }

    private void proceedToBackgroundStep() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && !hasBackgroundLocationPermission()) {
            new MaterialAlertDialogBuilder(activity)
                    .setTitle(R.string.permission_background_title)
                    .setMessage(R.string.permission_background_rationale)
                    .setPositiveButton(R.string.permission_continue, (dialog, which) -> {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                            backgroundLauncher.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION);
                        } else {
                            proceedToNotificationStep();
                        }
                    })
                    .setNegativeButton(R.string.permission_not_now, (dialog, which) ->
                            proceedToNotificationStep())
                    .setOnCancelListener(dialog -> proceedToNotificationStep())
                    .show();
            return;
        }
        proceedToNotificationStep();
    }

    private void onBackgroundResult() {
        proceedToNotificationStep();
    }

    private void proceedToNotificationStep() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !hasNotificationPermission()) {
            notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS);
            return;
        }
        finishFlow();
    }

    private void onNotificationResult() {
        finishFlow();
    }

    private void finishFlow() {
        flowActive = false;
        callback.onPermissionsReady();
    }

    public void openAppSettings() {
        Intent intent = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
        intent.setData(Uri.fromParts("package", activity.getPackageName(), null));
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        activity.startActivity(intent);
    }

    /**
     * Shows the one-time MIUI/Android battery hint offering a shortcut to App info settings.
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
