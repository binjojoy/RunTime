package com.titandev.runtime.ui.settings;

import android.Manifest;
import android.app.Dialog;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.os.Build;
import android.os.Bundle;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import androidx.core.view.ViewCompat;
import androidx.fragment.app.Fragment;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.titandev.runtime.BuildConfig;
import com.titandev.runtime.R;
import com.titandev.runtime.RunTimeApplication;
import com.titandev.runtime.data.local.AppDatabase;
import com.titandev.runtime.data.local.AppExecutors;
import com.titandev.runtime.data.local.AppPreferences;
import com.titandev.runtime.databinding.DialogSettingsAutoSuggestBinding;
import com.titandev.runtime.databinding.FragmentSettingsBinding;
import com.titandev.runtime.permission.OemGuidanceProfile;
import com.titandev.runtime.permission.PermissionEducationSheet;
import com.titandev.runtime.permission.SettingsGuidance;
import com.titandev.runtime.permission.SettingsHandoffLauncher;
import com.titandev.runtime.permission.SettingsHandoffTarget;
import com.titandev.runtime.tracking.JourneyDetectionCoordinator;
import com.titandev.runtime.tracking.JourneyDetectionManager;
import com.titandev.runtime.tracking.JourneyDetectionRepository;
import com.titandev.runtime.tracking.JourneyDetectionSessionStore;
import com.titandev.runtime.ui.diagnostics.DiagnosticsActivity;
import com.titandev.runtime.ui.privacy.PrivacyPolicyActivity;
import com.titandev.runtime.ui.widget.RunTimeConfirmDialog;
import com.titandev.runtime.ui.widget.RunTimeSheetDialog;
import com.titandev.runtime.ui.widget.RunTimeSwitch;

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
    private int versionTapCount = 0;
    private Runnable autoDetectionListener;
    private JourneyDetectionCoordinator.RegistrationState lastAutoDetectionState =
            JourneyDetectionCoordinator.RegistrationState.DISABLED;
    private boolean locationFailureFeedbackShown = false;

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
        binding.btnFeedbackClose.setOnClickListener(v -> hideFeedback());

        binding.btnThemeLight.setOnClickListener(v -> applyTheme(AppPreferences.THEME_LIGHT));
        binding.btnThemeDark.setOnClickListener(v -> applyTheme(AppPreferences.THEME_DARK));
        binding.btnThemeSystem.setOnClickListener(v -> applyTheme(AppPreferences.THEME_SYSTEM));
        renderThemeState();

        binding.switchTrafficAlerts.setChecked(prefs.areTrafficAlertsEnabled());
        binding.switchHaltAlerts.setChecked(prefs.areHaltAlertsEnabled());
        binding.switchDetailedNotification.setChecked(prefs.isDetailedTrackingNotificationEnabled());
        binding.switchTrafficAlerts.setOnCheckedChangeListener((v, isChecked) ->
                prefs.setTrafficAlertsEnabled(isChecked));
        binding.switchHaltAlerts.setOnCheckedChangeListener((v, isChecked) ->
                prefs.setHaltAlertsEnabled(isChecked));
        binding.switchDetailedNotification.setOnCheckedChangeListener((v, isChecked) ->
                prefs.setDetailedTrackingNotificationEnabled(isChecked));

        autoDetectionListener = () -> {
            if (binding == null || !isAdded()) {
                return;
            }
            JourneyDetectionCoordinator.RegistrationState newState =
                    JourneyDetectionManager.getRegistrationState(requireContext());
            boolean locationFailure =
                    JourneyDetectionManager.hasLocationRegistrationFailure(requireContext());
            renderAutoDetectionState();
            if (newState == JourneyDetectionCoordinator.RegistrationState.FAILED
                    && lastAutoDetectionState
                    != JourneyDetectionCoordinator.RegistrationState.FAILED) {
                showAutoDetectionRegistrationFailureFeedback();
            } else if (newState == JourneyDetectionCoordinator.RegistrationState.ENABLED
                    && lastAutoDetectionState
                    == JourneyDetectionCoordinator.RegistrationState.PENDING) {
                showFeedback(R.string.settings_auto_detection_enabled, false);
            }
            if (locationFailure && !locationFailureFeedbackShown) {
                locationFailureFeedbackShown = true;
                showFeedback(R.string.settings_auto_detection_location_failed_feedback, true);
            } else if (!locationFailure) {
                locationFailureFeedbackShown = false;
            }
            lastAutoDetectionState = newState;
        };
        JourneyDetectionManager.addRegistrationStateListener(
                requireContext(), autoDetectionListener);
        lastAutoDetectionState = JourneyDetectionManager.getRegistrationState(requireContext());
        renderAutoDetectionState();
        if (lastAutoDetectionState == JourneyDetectionCoordinator.RegistrationState.FAILED) {
            showAutoDetectionRegistrationFailureFeedback();
        }
        if (JourneyDetectionManager.hasLocationRegistrationFailure(requireContext())) {
            locationFailureFeedbackShown = true;
            showFeedback(R.string.settings_auto_detection_location_failed_feedback, true);
        }
        binding.switchAutoDetection.setOnCheckedChangeListener((v, isChecked) -> {
            if (updatingAutoSwitch) {
                return;
            }
            if (isChecked) {
                showEnableAutoDetectionDialog();
            } else {
                JourneyDetectionManager.setFeatureEnabled(requireContext(), false);
                renderAutoDetectionState();
                showFeedback(R.string.settings_auto_detection_disabled, false);
            }
        });

        binding.btnDeleteDetectionData.setOnClickListener(v -> confirmDeleteDetectionData());
        binding.btnPrivacyDisclosure.setOnClickListener(v -> startActivity(
                new Intent(requireContext(), PrivacyPolicyActivity.class)));

        binding.rowVersionTap.setOnClickListener(v -> onVersionRowTapped());
        binding.rowDevOptions.setOnClickListener(v ->
                startActivity(new Intent(requireContext(), DiagnosticsActivity.class)));

        renderVersionState();
        renderDevMode(prefs.isDevModeEnabled());
        loadLocalDataCounts();
        focusAppearanceIfRequested();
    }

    @Override
    public void onResume() {
        super.onResume();
        if (binding == null) {
            return;
        }
        loadLocalDataCounts();
        renderThemeState();
        JourneyDetectionManager.syncOnStartup(requireContext());
        renderAutoDetectionState();
        renderDevMode(prefs.isDevModeEnabled());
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
        if (prefs.isAutoDetectionOptInRequested()) {
            binding.getRoot().post(this::maybeOfferPendingAutoDetectionOptIn);
        }
    }

    /**
     * If the user explicitly enabled automatic suggestions during the first-run Welcome
     * walkthrough, offer the real permission flow here in Settings (never in Welcome itself).
     * The pending request is consumed once so the dialog does not reappear unexpectedly.
     */
    private void maybeOfferPendingAutoDetectionOptIn() {
        if (binding == null || !isAdded() || prefs == null
                || enableFlowPending || awaitingBackgroundSettings) {
            return;
        }
        if (!prefs.isAutoDetectionOptInRequested()) {
            return;
        }
        if (prefs.isAutoDetectionEnabled()) {
            prefs.setAutoDetectionOptInRequested(false);
            return;
        }
        prefs.setAutoDetectionOptInRequested(false);
        if (JourneyDetectionManager.hasDetectionPermissions(requireContext())) {
            JourneyDetectionManager.setFeatureEnabled(requireContext(), true);
            renderAutoDetectionState();
            JourneyDetectionCoordinator.RegistrationState state =
                    JourneyDetectionManager.getRegistrationState(requireContext());
            if (state == JourneyDetectionCoordinator.RegistrationState.ENABLED) {
                lastAutoDetectionState = state;
                showFeedback(R.string.settings_auto_detection_enabled, false);
            } else if (state == JourneyDetectionCoordinator.RegistrationState.PENDING) {
                lastAutoDetectionState = state;
                showFeedback(R.string.settings_auto_detection_enabling_feedback, false);
            } else if (state == JourneyDetectionCoordinator.RegistrationState.FAILED) {
                lastAutoDetectionState = state;
                showAutoDetectionRegistrationFailureFeedback();
            }
            return;
        }
        renderAutoDetectionState();
        showEnableAutoDetectionDialog();
    }

    private void applyTheme(int selectedTheme) {
        if (binding == null) {
            return;
        }
        prefs.setThemeMode(selectedTheme);
        renderThemeState();
        int labelRes;
        if (selectedTheme == AppPreferences.THEME_LIGHT) {
            labelRes = R.string.settings_theme_state_light;
        } else if (selectedTheme == AppPreferences.THEME_DARK) {
            labelRes = R.string.settings_theme_state_dark;
        } else {
            labelRes = R.string.settings_theme_state_system;
        }
        showFeedback(getString(R.string.settings_theme_set_feedback, getString(labelRes)), false);
    }

    private void renderThemeState() {
        if (binding == null) {
            return;
        }
        int mode = prefs.getThemeMode();
        boolean light = mode == AppPreferences.THEME_LIGHT;
        boolean dark = mode == AppPreferences.THEME_DARK;
        boolean system = !light && !dark;
        renderThemeButton(binding.btnThemeLight, light);
        renderThemeButton(binding.btnThemeDark, dark);
        renderThemeButton(binding.btnThemeSystem, system);
        int labelRes;
        if (light) {
            labelRes = R.string.settings_theme_state_light;
        } else if (dark) {
            labelRes = R.string.settings_theme_state_dark;
        } else {
            labelRes = R.string.settings_theme_state_system;
        }
        binding.tvThemeStateLabel.setText(labelRes);
    }

    private void renderThemeButton(@NonNull View button, boolean selected) {
        button.setSelected(selected);
        ViewCompat.setStateDescription(button, getString(selected
                ? R.string.appearance_selected_state
                : R.string.appearance_not_selected_state));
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

    private void loadLocalDataCounts() {
        if (binding == null || db == null || executors == null) {
            return;
        }
        executors.diskIO().execute(() -> {
            final int routes = db.routeDao().countRoutesSync();
            final int journeys = db.tripDao().countCompletedJourneysSync();
            executors.mainThread().execute(() -> {
                if (binding == null || !isAdded()) {
                    return;
                }
                binding.tvLocalDataCounts.setText(getString(
                        R.string.settings_local_counts_format, routes, journeys));
            });
        });
    }

    private void renderVersionState() {
        if (binding == null) {
            return;
        }
        String buildLabel = getString(R.string.settings_version_build, BuildConfig.VERSION_NAME);
        binding.tvVersionTapHint.setText(R.string.settings_version_tap_hint);
        if (prefs.isDevModeEnabled()) {
            binding.txtVersion.setText(getString(
                    R.string.settings_version_dev_enabled_format, buildLabel));
        } else if (versionTapCount >= 3) {
            binding.txtVersion.setText(getString(
                    R.string.settings_version_hint_format,
                    buildLabel,
                    7 - versionTapCount));
        } else {
            binding.txtVersion.setText(buildLabel);
        }
    }

    private void renderDevMode(boolean enabled) {
        if (binding == null) {
            return;
        }
        binding.rowDevOptions.setVisibility(enabled ? View.VISIBLE : View.GONE);
        binding.dividerDevOptions.setVisibility(enabled ? View.VISIBLE : View.GONE);
    }

    private void onVersionRowTapped() {
        if (binding == null) {
            return;
        }
        if (prefs.isDevModeEnabled()) {
            renderVersionState();
            return;
        }
        versionTapCount++;
        if (versionTapCount >= 7) {
            prefs.setDevModeEnabled(true);
            renderVersionState();
            renderDevMode(true);
            showFeedback(R.string.settings_version_developer_enabled_feedback, false);
        } else {
            renderVersionState();
        }
    }

    private void renderAutoDetectionState() {
        if (binding == null || !isAdded()) {
            return;
        }
        JourneyDetectionCoordinator.RegistrationState state =
                JourneyDetectionManager.getRegistrationState(requireContext());
        boolean checked = state == JourneyDetectionCoordinator.RegistrationState.PENDING
                || state == JourneyDetectionCoordinator.RegistrationState.ENABLED;
        syncAutoSwitch(checked);
        updateAutoDetectionSummary();
    }

    private void updateAutoDetectionSummary() {
        if (binding == null || !isAdded()) {
            return;
        }
        int stateRes = resolveAutoDetectionStateString();
        binding.tvAutoDetectionState.setText(stateRes);
    }

    private int resolveAutoDetectionStateString() {
        Context context = requireContext();
        JourneyDetectionCoordinator.RegistrationState state =
                JourneyDetectionManager.getRegistrationState(context);
        JourneyDetectionCoordinator.FailureReason reason =
                JourneyDetectionManager.getRegistrationFailureReason(context);
        if (state == JourneyDetectionCoordinator.RegistrationState.PENDING) {
            return R.string.settings_auto_detection_state_pending;
        }
        if (state == JourneyDetectionCoordinator.RegistrationState.ENABLED) {
            return JourneyDetectionManager.hasLocationRegistrationFailure(context)
                    ? R.string.settings_auto_detection_state_location_failed
                    : R.string.settings_auto_detection_state_on;
        }
        if (state == JourneyDetectionCoordinator.RegistrationState.FAILED) {
            if (reason == JourneyDetectionCoordinator.FailureReason.PLAY_SERVICES_UNAVAILABLE) {
                return R.string.settings_auto_detection_state_unavailable_play_services;
            }
            if (reason == JourneyDetectionCoordinator.FailureReason.PERMISSION_DENIED
                    || reason == JourneyDetectionCoordinator.FailureReason.PERMISSIONS_MISSING) {
                return R.string.settings_auto_detection_state_missing;
            }
            return R.string.settings_auto_detection_state_unavailable_registration;
        }
        if (state == JourneyDetectionCoordinator.RegistrationState.PERMISSIONS_MISSING) {
            return R.string.settings_auto_detection_state_missing;
        }
        return R.string.settings_auto_detection_state_off;
    }

    private void showAutoDetectionRegistrationFailureFeedback() {
        if (!isAdded()) {
            return;
        }
        JourneyDetectionCoordinator.FailureReason reason =
                JourneyDetectionManager.getRegistrationFailureReason(requireContext());
        int messageRes = reason == JourneyDetectionCoordinator.FailureReason.PLAY_SERVICES_UNAVAILABLE
                ? R.string.settings_auto_detection_registration_failed_play_services_feedback
                : R.string.settings_auto_detection_registration_failed_feedback;
        showFeedback(messageRes, true);
    }

    private void showEnableAutoDetectionDialog() {
        if (binding == null || !isAdded()) {
            return;
        }
        PermissionEducationSheet.show(
                requireContext(),
                PermissionEducationSheet.State.BACKGROUND_OPT_IN,
                () -> {
                    if (!isAdded()) {
                        return;
                    }
                    enableFlowPending = true;
                    continueAutoDetectionPermissionFlow();
                },
                this::revertAutoSwitch,
                this::revertAutoSwitch);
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
        if (!isAdded()) {
            return;
        }
        OemGuidanceProfile profile = SettingsGuidance.profile();
        String note = getString(SettingsGuidance.bodyRes(
                profile, SettingsHandoffTarget.BACKGROUND_LOCATION))
                + "\n\n"
                + getString(R.string.settings_guidance_alt_note);
        RunTimeSheetDialog.builder(requireContext())
                .label(getString(R.string.permission_background_label))
                .labelColorRes(R.color.rt_on_surface_variant)
                .title(getString(SettingsGuidance.titleRes(
                        profile, SettingsHandoffTarget.BACKGROUND_LOCATION)))
                .body(getString(R.string.permission_background_rationale))
                .note(note)
                .secondary(getString(R.string.permission_not_now), this::abortEnableFlow)
                .footerPrimary(getString(SettingsGuidance.positiveButtonRes(profile)), () -> {
                    if (!isAdded()) {
                        return;
                    }
                    if (SettingsHandoffLauncher.launch(
                            requireActivity(),
                            SettingsHandoffTarget.BACKGROUND_LOCATION)) {
                        awaitingBackgroundSettings = true;
                    } else {
                        abortEnableFlow();
                    }
                })
                .onDismiss(this::abortEnableFlow)
                .cardStyle(true)
                .show();
    }

    private void showAutoDetectionGuidanceDialog(SettingsHandoffTarget target) {
        if (!isAdded() || binding == null) {
            return;
        }
        OemGuidanceProfile profile = SettingsGuidance.profile();
        RunTimeSheetDialog.builder(requireContext())
                .label(getString(R.string.permission_settings_handoff_label))
                .labelColorRes(R.color.rt_on_surface_variant)
                .title(getString(SettingsGuidance.titleRes(profile, target)))
                .body(getString(SettingsGuidance.bodyRes(profile, target)))
                .note(getString(R.string.settings_guidance_alt_note))
                .secondary(getString(R.string.permission_not_now), null)
                .footerPrimary(getString(SettingsGuidance.positiveButtonRes(profile)),
                        () -> {
                            if (isAdded()) {
                                SettingsHandoffLauncher.launch(requireActivity(), target);
                            }
                        })
                .cardStyle(true)
                .show();
    }

    private void finishEnablingAutoDetection() {
        if (binding == null) {
            return;
        }
        enableFlowPending = false;
        awaitingBackgroundSettings = false;
        JourneyDetectionManager.setFeatureEnabled(requireContext(), true);
        renderAutoDetectionState();
        JourneyDetectionCoordinator.RegistrationState state =
                JourneyDetectionManager.getRegistrationState(requireContext());
        if (state == JourneyDetectionCoordinator.RegistrationState.ENABLED) {
            lastAutoDetectionState = state;
            showFeedback(R.string.settings_auto_detection_enabled, false);
        } else if (state == JourneyDetectionCoordinator.RegistrationState.PENDING) {
            lastAutoDetectionState = state;
            showFeedback(R.string.settings_auto_detection_enabling_feedback, false);
        } else if (state == JourneyDetectionCoordinator.RegistrationState.FAILED) {
            lastAutoDetectionState = state;
            showAutoDetectionRegistrationFailureFeedback();
        } else {
            showFeedback(R.string.settings_auto_permission_declined_feedback, true);
        }
    }

    private void abortEnableFlow() {
        enableFlowPending = false;
        awaitingBackgroundSettings = false;
        if (binding == null) {
            return;
        }
        renderAutoDetectionState();
        showFeedback(R.string.settings_auto_permission_declined_feedback, true);
    }

    private void revertAutoSwitch() {
        enableFlowPending = false;
        awaitingBackgroundSettings = false;
        if (binding == null) {
            return;
        }
        renderAutoDetectionState();
    }

    private void syncAutoSwitch(boolean checked) {
        if (binding == null) {
            return;
        }
        updatingAutoSwitch = true;
        RunTimeSwitch autoSwitch = binding.switchAutoDetection;
        autoSwitch.setChecked(checked);
        updatingAutoSwitch = false;
    }

    private void confirmDeleteDetectionData() {
        if (!isAdded()) {
            return;
        }
        RunTimeConfirmDialog.show(
                requireContext(),
                getString(R.string.settings_auto_detection_delete_title),
                getString(R.string.settings_auto_detection_delete_body_v2),
                getString(R.string.manual_stop_cancel),
                getString(R.string.settings_auto_detection_delete_confirm_v2),
                this::deleteDetectionData);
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
                if (binding != null && isAdded()) {
                    showFeedback(R.string.settings_delete_detection_deleted_feedback, false);
                }
            });
        });
    }

    private void showFeedback(int messageRes, boolean isError) {
        if (!isAdded()) {
            return;
        }
        showFeedback(getString(messageRes), isError);
    }

    private void showFeedback(@NonNull String message, boolean isError) {
        if (binding == null) {
            return;
        }
        binding.feedbackBanner.setVisibility(View.VISIBLE);
        binding.feedbackBanner.setBackgroundResource(isError
                ? R.drawable.bg_feedback_banner_error
                : R.drawable.bg_feedback_banner);
        binding.ivFeedbackIcon.setImageResource(isError
                ? R.drawable.ic_warning_filled
                : R.drawable.ic_check_circle_filled);
        binding.ivFeedbackIcon.setImageTintList(android.content.res.ColorStateList.valueOf(
                ContextCompat.getColor(requireContext(),
                        isError ? R.color.rt_error : R.color.rt_primary)));
        binding.tvFeedbackText.setText(message);
        binding.feedbackBanner.announceForAccessibility(message);
    }

    private void hideFeedback() {
        if (binding != null) {
            binding.feedbackBanner.setVisibility(View.GONE);
        }
    }

    @Override
    public void onDestroyView() {
        if (autoDetectionListener != null && getContext() != null) {
            JourneyDetectionManager.removeRegistrationStateListener(
                    requireContext(), autoDetectionListener);
            autoDetectionListener = null;
        }
        super.onDestroyView();
        binding = null;
    }
}
