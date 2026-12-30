package com.titandev.runtime.ui.settings;

import android.Manifest;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.app.ActivityCompat;
import androidx.fragment.app.Fragment;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.snackbar.Snackbar;
import com.titandev.runtime.BuildConfig;
import com.titandev.runtime.R;
import com.titandev.runtime.RunTimeApplication;
import com.titandev.runtime.data.local.AppDatabase;
import com.titandev.runtime.data.local.AppExecutors;
import com.titandev.runtime.data.local.AppPreferences;
import com.titandev.runtime.databinding.FragmentSettingsBinding;
import com.titandev.runtime.domain.StopDetectionSensitivity;
import com.titandev.runtime.permission.OemGuidanceProfile;
import com.titandev.runtime.permission.SettingsGuidance;
import com.titandev.runtime.permission.SettingsHandoffLauncher;
import com.titandev.runtime.permission.SettingsHandoffTarget;
import com.titandev.runtime.tracking.JourneyDetectionManager;
import com.titandev.runtime.tracking.JourneyDetectionRepository;
import com.titandev.runtime.tracking.JourneyDetectionSessionStore;
import com.titandev.runtime.ui.diagnostics.DiagnosticsActivity;

public class SettingsFragment extends Fragment {

    private static final String ARG_FOCUS_APPEARANCE = "focus_appearance";

    private FragmentSettingsBinding binding;
    private AppPreferences prefs;
    private AppDatabase db;
    private AppExecutors executors;

    private ActivityResultLauncher<String> activityRecognitionLauncher;
    private ActivityResultLauncher<String[]> foregroundLocationLauncher;
    private ActivityResultLauncher<String> backgroundLocationLauncher;
    private boolean updatingAutoSwitch = false;
    private boolean enableFlowPending = false;
    private boolean awaitingBackgroundSettings = false;

    @Override
    public void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        activityRecognitionLauncher = registerForActivityResult(
                new ActivityResultContracts.RequestPermission(),
                granted -> {
                    if (!enableFlowPending) {
                        return;
                    }
                    if (granted) {
                        continueAutoDetectionPermissionFlow();
                    } else {
                        boolean permanentlyDenied = !ActivityCompat
                                .shouldShowRequestPermissionRationale(requireActivity(),
                                        Manifest.permission.ACTIVITY_RECOGNITION);
                        abortEnableFlow();
                        if (permanentlyDenied) {
                            showAutoDetectionGuidanceDialog(
                                    SettingsHandoffTarget.ACTIVITY_RECOGNITION);
                        }
                    }
                });
        foregroundLocationLauncher = registerForActivityResult(
                new ActivityResultContracts.RequestMultiplePermissions(),
                result -> {
                    if (!enableFlowPending) {
                        return;
                    }
                    if (JourneyDetectionManager.hasForegroundLocationPermission(requireContext())) {
                        continueAutoDetectionPermissionFlow();
                    } else {
                        boolean fineRationale = ActivityCompat
                                .shouldShowRequestPermissionRationale(requireActivity(),
                                        Manifest.permission.ACCESS_FINE_LOCATION);
                        boolean coarseRationale = ActivityCompat
                                .shouldShowRequestPermissionRationale(requireActivity(),
                                        Manifest.permission.ACCESS_COARSE_LOCATION);
                        abortEnableFlow();
                        if (!fineRationale && !coarseRationale) {
                            showAutoDetectionGuidanceDialog(
                                    SettingsHandoffTarget.FOREGROUND_LOCATION);
                        }
                    }
                });
        backgroundLocationLauncher = registerForActivityResult(
                new ActivityResultContracts.RequestPermission(),
                granted -> {
                    if (!enableFlowPending) {
                        return;
                    }
                    if (granted || JourneyDetectionManager.hasBackgroundLocationPermission(requireContext())) {
                        continueAutoDetectionPermissionFlow();
                    } else {
                        boolean permanentlyDenied = Build.VERSION.SDK_INT < Build.VERSION_CODES.Q
                                || !ActivityCompat.shouldShowRequestPermissionRationale(
                                requireActivity(), Manifest.permission.ACCESS_BACKGROUND_LOCATION);
                        abortEnableFlow();
                        if (permanentlyDenied) {
                            showAutoDetectionGuidanceDialog(
                                    SettingsHandoffTarget.BACKGROUND_LOCATION);
                        }
                    }
                });
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        binding = FragmentSettingsBinding.inflate(inflater, container, false);
        return binding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        prefs = new AppPreferences(requireContext());
        RunTimeApplication app = (RunTimeApplication) requireActivity().getApplication();
        db = app.getDatabase();
        executors = app.getExecutors();

        binding.topBar.tvHeaderTitle.setText(R.string.nav_settings);
        binding.topBar.btnBack.setVisibility(View.VISIBLE);
        if (requireActivity() instanceof SettingsActivity) {
            binding.topBar.btnBack.setOnClickListener(v -> requireActivity().finish());
        } else {
            binding.topBar.btnBack.setVisibility(View.GONE);
        }

        binding.txtVersion.setText(getString(R.string.settings_version_format, BuildConfig.VERSION_NAME));

        int currentTheme = prefs.getThemeMode();
        if (currentTheme == AppPreferences.THEME_LIGHT) {
            binding.toggleTheme.check(R.id.btn_theme_light);
        } else if (currentTheme == AppPreferences.THEME_DARK) {
            binding.toggleTheme.check(R.id.btn_theme_dark);
        } else {
            binding.toggleTheme.check(R.id.btn_theme_system);
        }
        updateThemeSummary(currentTheme);

        binding.toggleTheme.addOnButtonCheckedListener((group, checkedId, isChecked) -> {
            if (!isChecked) {
                return;
            }
            int selectedTheme;
            if (checkedId == R.id.btn_theme_light) {
                selectedTheme = AppPreferences.THEME_LIGHT;
            } else if (checkedId == R.id.btn_theme_dark) {
                selectedTheme = AppPreferences.THEME_DARK;
            } else {
                selectedTheme = AppPreferences.THEME_SYSTEM;
            }
            prefs.setThemeMode(selectedTheme);
            updateThemeSummary(selectedTheme);
        });

        binding.inputStopRadius.setText(String.valueOf(prefs.getStopRadiusMeters()));
        binding.inputStationaryWarning.setText(String.valueOf(prefs.getStationaryWarningSec()));
        binding.inputOverpassUrl.setText(prefs.getOverpassMirrorUrl());

        binding.btnSaveThresholds.setOnClickListener(v -> {
            String radiusStr = binding.inputStopRadius.getText() != null
                    ? binding.inputStopRadius.getText().toString().trim() : "";
            String warningStr = binding.inputStationaryWarning.getText() != null
                    ? binding.inputStationaryWarning.getText().toString().trim() : "";
            String overpassUrl = binding.inputOverpassUrl.getText() != null
                    ? binding.inputOverpassUrl.getText().toString().trim() : "";

            try {
                if (!radiusStr.isEmpty()) {
                    prefs.setStopRadiusMeters(Integer.parseInt(radiusStr));
                }
                if (!warningStr.isEmpty()) {
                    prefs.setStationaryWarningSec(Integer.parseInt(warningStr));
                }
            } catch (NumberFormatException ignored) {
                // Keep existing values if input is malformed
            }

            prefs.setOverpassMirrorUrl(overpassUrl);
            binding.inputStopRadius.setText(String.valueOf(prefs.getStopRadiusMeters()));
            binding.inputStationaryWarning.setText(String.valueOf(prefs.getStationaryWarningSec()));
            binding.inputOverpassUrl.setText(prefs.getOverpassMirrorUrl());
            updateSensitivitySummary();

            Snackbar.make(binding.getRoot(), R.string.settings_thresholds_saved, Snackbar.LENGTH_SHORT).show();
        });

        binding.toggleSensitivity.check(sensitivityButtonId(prefs.getStopDetectionSensitivity()));
        updateSensitivitySummary();
        binding.toggleSensitivity.addOnButtonCheckedListener((group, checkedId, isChecked) -> {
            if (!isChecked) {
                return;
            }
            StopDetectionSensitivity selected;
            if (checkedId == R.id.btn_sensitivity_low) {
                selected = StopDetectionSensitivity.LOW;
            } else if (checkedId == R.id.btn_sensitivity_high) {
                selected = StopDetectionSensitivity.HIGH;
            } else {
                selected = StopDetectionSensitivity.STANDARD;
            }
            prefs.setStopDetectionSensitivity(selected);
            updateSensitivitySummary();
        });

        binding.switchTrafficAlerts.setChecked(prefs.areTrafficAlertsEnabled());
        binding.switchHaltAlerts.setChecked(prefs.areHaltAlertsEnabled());
        binding.switchDetailedNotification.setChecked(prefs.isDetailedTrackingNotificationEnabled());
        binding.switchTrafficAlerts.setOnCheckedChangeListener((buttonView, isChecked) ->
                prefs.setTrafficAlertsEnabled(isChecked));
        binding.switchHaltAlerts.setOnCheckedChangeListener((buttonView, isChecked) ->
                prefs.setHaltAlertsEnabled(isChecked));
        binding.switchDetailedNotification.setOnCheckedChangeListener((buttonView, isChecked) ->
                prefs.setDetailedTrackingNotificationEnabled(isChecked));

        binding.switchAutoDetection.setChecked(prefs.isAutoDetectionEnabled());
        updateAutoDetectionSummary();
        binding.switchAutoDetection.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (updatingAutoSwitch) {
                return;
            }
            if (isChecked) {
                showEnableAutoDetectionDialog();
            } else {
                JourneyDetectionManager.setFeatureEnabled(requireContext(), false);
                updateAutoDetectionSummary();
                Snackbar.make(binding.getRoot(), R.string.settings_auto_detection_disabled,
                        Snackbar.LENGTH_SHORT).show();
            }
        });
        binding.btnDeleteDetectionData.setOnClickListener(v -> confirmDeleteDetectionData());

        boolean devMode = prefs.isDevModeEnabled();
        binding.switchDevMode.setChecked(devMode);
        binding.switchDevVerboseLogging.setChecked(prefs.isDevVerboseLogging());
        binding.devOptionsContainer.setVisibility(devMode ? View.VISIBLE : View.GONE);

        binding.switchDevMode.setOnCheckedChangeListener((buttonView, isChecked) -> {
            prefs.setDevModeEnabled(isChecked);
            binding.devOptionsContainer.setVisibility(isChecked ? View.VISIBLE : View.GONE);
        });
        binding.switchDevVerboseLogging.setOnCheckedChangeListener((buttonView, isChecked) ->
                prefs.setDevVerboseLogging(isChecked));
        binding.btnOpenDiagnostics.setOnClickListener(v ->
                startActivity(new Intent(requireContext(), DiagnosticsActivity.class)));
        loadLocalDataCounts();
        focusAppearanceIfRequested();
    }

    private void focusAppearanceIfRequested() {
        Bundle args = getArguments();
        if (args == null || !args.getBoolean(ARG_FOCUS_APPEARANCE, false)
                || binding == null) {
            return;
        }
        binding.settingsScroll.post(() -> {
            if (binding == null) {
                return;
            }
            int offset = Math.round(12f * getResources().getDisplayMetrics().density);
            binding.settingsScroll.smoothScrollTo(
                    0, Math.max(0, binding.settingsAppearanceCard.getTop() - offset));
        });
    }

    private int sensitivityButtonId(@NonNull StopDetectionSensitivity sensitivity) {
        if (sensitivity == StopDetectionSensitivity.LOW) {
            return R.id.btn_sensitivity_low;
        }
        if (sensitivity == StopDetectionSensitivity.HIGH) {
            return R.id.btn_sensitivity_high;
        }
        return R.id.btn_sensitivity_standard;
    }

    private void updateSensitivitySummary() {
        if (binding == null) {
            return;
        }
        StopDetectionSensitivity sensitivity = prefs.getStopDetectionSensitivity();
        int labelRes;
        if (sensitivity == StopDetectionSensitivity.LOW) {
            labelRes = R.string.settings_sensitivity_low;
        } else if (sensitivity == StopDetectionSensitivity.HIGH) {
            labelRes = R.string.settings_sensitivity_high;
        } else {
            labelRes = R.string.settings_sensitivity_standard;
        }
        binding.tvSensitivitySummary.setText(getString(
                R.string.settings_sensitivity_summary_format,
                prefs.getEffectiveStopRadiusMeters(),
                getString(labelRes),
                prefs.getStopRadiusMeters()));
    }

    private void loadLocalDataCounts() {
        if (binding == null || db == null || executors == null) {
            return;
        }
        executors.diskIO().execute(() -> {
            int dbVersion;
            try {
                dbVersion = db.getOpenHelper().getReadableDatabase().getVersion();
            } catch (RuntimeException e) {
                dbVersion = 0;
            }
            final int routes = db.routeDao().countRoutesSync();
            final int stops = db.stopDao().countSync();
            final int buses = db.busDao().countSync();
            final int trips = db.tripDao().countSync();
            final int syntheticTrips = db.tripDao().countSyntheticDebugTripsSync();
            final int suggestions = db.journeySuggestionDao().countSync();
            final int stopLogs = db.stopTimeLogDao().countAllSync();
            final int telemetry = db.tripTelemetryDao().countAllSync();
            final int version = dbVersion;
            executors.mainThread().execute(() -> {
                if (binding == null) {
                    return;
                }
                binding.tvLocalDataSummary.setText(getString(
                        R.string.settings_local_data_summary_format,
                        version, routes, stops, buses, trips));
                binding.tvLocalDataDetails.setText(getString(
                        R.string.settings_local_data_counts_format,
                        stopLogs, telemetry, suggestions, syntheticTrips));
            });
        });
    }

    @Override
    public void onResume() {
        super.onResume();
        loadLocalDataCounts();
        if (awaitingBackgroundSettings) {
            awaitingBackgroundSettings = false;
            if (enableFlowPending) {
                if (JourneyDetectionManager.hasDetectionPermissions(requireContext())) {
                    finishEnablingAutoDetection();
                } else {
                    abortEnableFlow();
                }
            }
        }
    }

    private void updateThemeSummary(int themeMode) {
        int labelRes;
        if (themeMode == AppPreferences.THEME_LIGHT) {
            labelRes = R.string.settings_theme_light;
        } else if (themeMode == AppPreferences.THEME_DARK) {
            labelRes = R.string.settings_theme_dark;
        } else {
            labelRes = R.string.settings_theme_system;
        }
        binding.tvThemeSummary.setText(getString(
                R.string.settings_theme_summary_format,
                getString(labelRes)));
    }

    private void updateAutoDetectionSummary() {
        if (binding == null) {
            return;
        }
        if (!prefs.isAutoDetectionEnabled()) {
            binding.tvAutoDetectionSummary.setText(R.string.settings_auto_detection_summary_off);
        } else if (!JourneyDetectionManager.hasDetectionPermissions(requireContext())) {
            binding.tvAutoDetectionSummary.setText(
                    R.string.settings_auto_detection_summary_missing_permissions);
        } else {
            binding.tvAutoDetectionSummary.setText(R.string.settings_auto_detection_summary_on);
        }
    }

    private void showEnableAutoDetectionDialog() {
        new MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.settings_auto_detection_enable_title)
                .setMessage(R.string.settings_auto_detection_enable_body)
                .setPositiveButton(R.string.permission_continue, (dialog, which) -> {
                    enableFlowPending = true;
                    continueAutoDetectionPermissionFlow();
                })
                .setNegativeButton(R.string.permission_not_now, (dialog, which) -> revertAutoSwitch())
                .setOnCancelListener(dialog -> revertAutoSwitch())
                .show();
    }

    private void continueAutoDetectionPermissionFlow() {
        if (!enableFlowPending) {
            return;
        }
        Context context = requireContext();
        if (!JourneyDetectionManager.hasActivityRecognitionPermission(context)) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                activityRecognitionLauncher.launch(Manifest.permission.ACTIVITY_RECOGNITION);
                return;
            }
        }
        if (!JourneyDetectionManager.hasForegroundLocationPermission(context)) {
            foregroundLocationLauncher.launch(new String[]{
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION
            });
            return;
        }
        if (!JourneyDetectionManager.hasBackgroundLocationPermission(context)) {
            if (Build.VERSION.SDK_INT == Build.VERSION_CODES.Q) {
                backgroundLocationLauncher.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION);
            } else {
                showBackgroundLocationSettingsDialog();
            }
            return;
        }
        finishEnablingAutoDetection();
    }

    private void showBackgroundLocationSettingsDialog() {
        OemGuidanceProfile profile = SettingsGuidance.profile();
        new MaterialAlertDialogBuilder(requireContext())
                .setTitle(SettingsGuidance.titleRes(
                        profile, SettingsHandoffTarget.BACKGROUND_LOCATION))
                .setMessage(SettingsGuidance.bodyRes(
                        profile, SettingsHandoffTarget.BACKGROUND_LOCATION))
                .setPositiveButton(SettingsGuidance.positiveButtonRes(profile),
                        (dialog, which) -> {
                            if (SettingsHandoffLauncher.launch(
                                    requireActivity(),
                                    SettingsHandoffTarget.BACKGROUND_LOCATION)) {
                                awaitingBackgroundSettings = true;
                            } else {
                                abortEnableFlow();
                            }
                        })
                .setNegativeButton(R.string.permission_not_now, (dialog, which) -> abortEnableFlow())
                .setOnCancelListener(dialog -> abortEnableFlow())
                .show();
    }

    private void showAutoDetectionGuidanceDialog(SettingsHandoffTarget target) {
        if (!isAdded() || binding == null) {
            return;
        }
        OemGuidanceProfile profile = SettingsGuidance.profile();
        new MaterialAlertDialogBuilder(requireContext())
                .setTitle(SettingsGuidance.titleRes(profile, target))
                .setMessage(SettingsGuidance.bodyRes(profile, target))
                .setPositiveButton(SettingsGuidance.positiveButtonRes(profile),
                        (dialog, which) -> SettingsHandoffLauncher.launch(
                                requireActivity(), target))
                .setNegativeButton(R.string.permission_not_now, null)
                .show();
    }

    private void finishEnablingAutoDetection() {
        if (binding == null) {
            return;
        }
        enableFlowPending = false;
        awaitingBackgroundSettings = false;
        boolean enabled = JourneyDetectionManager.setFeatureEnabled(requireContext(), true);
        updatingAutoSwitch = true;
        binding.switchAutoDetection.setChecked(enabled);
        updatingAutoSwitch = false;
        updateAutoDetectionSummary();
        Snackbar.make(binding.getRoot(),
                enabled ? R.string.settings_auto_detection_enabled
                        : R.string.settings_auto_detection_permission_denied,
                Snackbar.LENGTH_SHORT).show();
    }

    private void abortEnableFlow() {
        enableFlowPending = false;
        awaitingBackgroundSettings = false;
        if (binding == null) {
            return;
        }
        updatingAutoSwitch = true;
        binding.switchAutoDetection.setChecked(false);
        updatingAutoSwitch = false;
        updateAutoDetectionSummary();
        Snackbar.make(binding.getRoot(), R.string.settings_auto_detection_permission_denied,
                Snackbar.LENGTH_SHORT).show();
    }

    private void revertAutoSwitch() {
        enableFlowPending = false;
        awaitingBackgroundSettings = false;
        if (binding == null) {
            return;
        }
        updatingAutoSwitch = true;
        binding.switchAutoDetection.setChecked(false);
        updatingAutoSwitch = false;
        updateAutoDetectionSummary();
    }

    private void confirmDeleteDetectionData() {
        new MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.settings_auto_detection_delete_title)
                .setMessage(R.string.settings_auto_detection_delete_body)
                .setPositiveButton(R.string.settings_auto_detection_delete_confirm,
                        (dialog, which) -> deleteDetectionData())
                .setNegativeButton(R.string.manual_stop_cancel, null)
                .show();
    }

    private void deleteDetectionData() {
        Context appContext = requireContext().getApplicationContext();
        JourneyDetectionManager.stopLocationChecks(appContext);
        JourneyDetectionManager.cancelTimeout(appContext);
        JourneyDetectionSessionStore.clear(appContext);
        RunTimeApplication app = (RunTimeApplication) requireActivity().getApplication();
        app.getExecutors().diskIO().execute(() -> {
            JourneyDetectionRepository.deleteAllSuggestions(appContext);
            app.getExecutors().mainThread().execute(() -> {
                if (binding != null) {
                    Snackbar.make(binding.getRoot(), R.string.settings_auto_detection_deleted,
                            Snackbar.LENGTH_SHORT).show();
                }
            });
        });
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        binding = null;
    }
}
