package com.titandev.runtime.ui.timeline;

import android.content.Intent;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.view.MenuItem;
import android.view.View;
import android.widget.PopupMenu;

import androidx.activity.EdgeToEdge;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.graphics.drawable.DrawableCompat;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.lifecycle.ViewModelProvider;
import androidx.recyclerview.widget.LinearLayoutManager;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.snackbar.Snackbar;
import com.titandev.runtime.R;
import com.titandev.runtime.RunTimeApplication;
import com.titandev.runtime.data.local.AppPreferences;
import com.titandev.runtime.databinding.ActivityTimelineBinding;
import com.titandev.runtime.domain.HaltReason;
import com.titandev.runtime.domain.JourneyStatus;
import com.titandev.runtime.domain.Operator;
import com.titandev.runtime.domain.ServiceClass;
import com.titandev.runtime.domain.TripState;
import com.titandev.runtime.permission.OemGuidanceProfile;
import com.titandev.runtime.permission.PermissionHelper;
import com.titandev.runtime.permission.SettingsGuidance;
import com.titandev.runtime.permission.SettingsHandoffTarget;
import com.titandev.runtime.tracking.LiveTrackingService;

import java.util.HashSet;
import java.util.Set;

/**
 * Corridor timeline screen displaying ordered stops, baseline vs predicted ETAs,
 * and live trip telemetry controls.
 */
public class TimelineActivity extends AppCompatActivity {

    public static final String EXTRA_ROUTE_ID = "routeId";

    private ActivityTimelineBinding binding;
    private TimelineViewModel viewModel;
    private TimelineStopAdapter adapter;
    private PermissionHelper permissionHelper;
    private final Set<Integer> expandedMainStopSequences = new HashSet<>();
    @Nullable
    private String currentAlertKey;
    @Nullable
    private String dismissedAlertKey;
    private long lastShownNoticeTimestampMillis = -1L;
    private AppPreferences prefs;
    private boolean haltAlertEpisodeActive = false;
    @Nullable
    private AlertDialog stopConfirmationDialog;
    @Nullable
    private String stopConfirmationDialogKey;
    private boolean awaitingPermissionSettings;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        EdgeToEdge.enable(this);
        super.onCreate(savedInstanceState);
        binding = ActivityTimelineBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());
        if (getApplication() instanceof RunTimeApplication) {
            prefs = ((RunTimeApplication) getApplication()).getPreferences();
        } else {
            prefs = new AppPreferences(this);
        }

        applyWindowInsets();

        binding.topBar.tvTimelineTitle.setText(R.string.timeline_title);
        binding.topBar.btnBack.setOnClickListener(v -> finish());
        binding.topBar.btnOverflow.setOnClickListener(this::showOverflowMenu);

        adapter = new TimelineStopAdapter();
        adapter.setOnMainStopClickListener(sequenceOrder -> {
            if (!expandedMainStopSequences.add(sequenceOrder)) {
                expandedMainStopSequences.remove(sequenceOrder);
            }
            TimelineViewModel.TimelineUiState state = viewModel.getUiState().getValue();
            if (state != null) {
                renderTimelineStops(state);
            }
        });
        binding.rvTimeline.setLayoutManager(new LinearLayoutManager(this));
        binding.rvTimeline.setAdapter(adapter);

        viewModel = new ViewModelProvider(this).get(TimelineViewModel.class);
        viewModel.getUiState().observe(this, this::renderState);

        permissionHelper = new PermissionHelper(this, new PermissionHelper.Callback() {
            @Override
            public void onPermissionsReady() {
                beginLiveTrip();
            }

            @Override
            public void onForegroundLocationDenied(boolean permanentlyDenied) {
                showLocationDeniedDialog(permanentlyDenied);
            }

            @Override
            public void onPreciseLocationRequired(boolean canAskAgain) {
                showPreciseLocationDialog(canAskAgain);
            }

            @Override
            public void onLocationServicesDisabled() {
                showLocationServicesDialog();
            }

            @Override
            public void onNotificationDenied() {
                showNotificationDeniedDialog();
            }
        });

        binding.chipServiceClass.setOnClickListener(v -> viewModel.cycleServiceClass());
        binding.chipOperator.setOnClickListener(v -> viewModel.cycleOperator());
        binding.chipBusSelector.setOnClickListener(v -> viewModel.cycleBus());
        binding.topBar.btnBusPicker.setOnClickListener(v -> viewModel.cycleBus());
        binding.btnDismissTrafficAlert.setOnClickListener(v -> {
            binding.trafficAlertBanner.setVisibility(View.GONE);
            dismissedAlertKey = currentAlertKey;
        });

        binding.btnPrimaryTripAction.setOnClickListener(v -> {
            TimelineViewModel.TimelineUiState state = viewModel.getUiState().getValue();
            if (state != null && (state.isTracking || state.isVerifying)) {
                viewModel.stopLiveTrip();
            } else {
                permissionHelper.requestTrackingPermissions();
            }
        });

        binding.btnPauseResume.setOnClickListener(v -> viewModel.pauseOrResumeTrip());
        binding.btnConfirmDeparture.setOnClickListener(v -> viewModel.confirmDeparture());
        binding.btnConfirmArrival.setOnClickListener(v -> viewModel.confirmArrival());

        String routeId = getIntent().getStringExtra(EXTRA_ROUTE_ID);
        viewModel.loadRoute(routeId);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (!awaitingPermissionSettings) {
            return;
        }
        awaitingPermissionSettings = false;
        if (isFinishing() || isDestroyed()) {
            return;
        }
        if (!permissionHelper.hasForegroundLocationPermission()
                || !PermissionHelper.isLocationEnabled(this)) {
            Snackbar.make(binding.getRoot(),
                    R.string.permission_still_missing_after_settings,
                    Snackbar.LENGTH_LONG).show();
            return;
        }
        permissionHelper.requestTrackingPermissions();
    }

    private void applyWindowInsets() {
        final int topBasePadding = binding.topAppBar.getPaddingTop();
        final int bottomBasePadding = binding.bottomTelemetryBar.getPaddingBottom();

        ViewCompat.setOnApplyWindowInsetsListener(binding.timelineRoot, (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(systemBars.left, 0, systemBars.right, 0);
            binding.topAppBar.setPadding(
                    binding.topAppBar.getPaddingLeft(),
                    topBasePadding + systemBars.top,
                    binding.topAppBar.getPaddingRight(),
                    binding.topAppBar.getPaddingBottom()
            );
            binding.bottomTelemetryBar.setPadding(
                    binding.bottomTelemetryBar.getPaddingLeft(),
                    binding.bottomTelemetryBar.getPaddingTop(),
                    binding.bottomTelemetryBar.getPaddingRight(),
                    bottomBasePadding + systemBars.bottom
            );
            return insets;
        });
    }

    private void showOverflowMenu(View anchor) {
        PopupMenu popup = new PopupMenu(this, anchor);
        popup.getMenuInflater().inflate(R.menu.timeline_overflow_menu, popup.getMenu());
        MenuItem compassItem = popup.getMenu().findItem(R.id.action_direction_compass);
        if (compassItem != null) {
            Drawable compassIcon = ContextCompat.getDrawable(this, R.drawable.ic_explore);
            if (compassIcon != null) {
                Drawable tinted = DrawableCompat.wrap(compassIcon.mutate());
                DrawableCompat.setTint(tinted, ContextCompat.getColor(this, R.color.rt_primary));
                compassItem.setIcon(tinted);
            }
        }
        popup.setOnMenuItemClickListener(item -> {
            if (item.getItemId() == R.id.action_direction_compass) {
                Snackbar.make(binding.getRoot(), R.string.timeline_compass_unavailable,
                        Snackbar.LENGTH_SHORT).show();
                return true;
            }
            return false;
        });
        popup.show();
    }

    private void beginLiveTrip() {
        if (isFinishing() || isDestroyed()) {
            return;
        }
        TimelineViewModel.TimelineUiState state = viewModel.getUiState().getValue();
        if (state != null && (state.isTracking || state.isVerifying)) {
            return;
        }
        if (!viewModel.canStartLiveTrip()) {
            String issue = viewModel.getRouteIssueMessage();
            if (!issue.isEmpty()) {
                Snackbar.make(binding.getRoot(), issue, Snackbar.LENGTH_LONG).show();
            } else {
                Snackbar.make(binding.getRoot(), R.string.timeline_no_route_ready, Snackbar.LENGTH_SHORT).show();
            }
            return;
        }
        if (!permissionHelper.hasForegroundLocationPermission()) {
            return;
        }
        if (!PermissionHelper.isLocationEnabled(this)) {
            showLocationServicesDialog();
            return;
        }
        if (!viewModel.startLiveTrip()) {
            return;
        }
        String routeId = viewModel.getRouteId();
        if (routeId == null) {
            return;
        }
        Intent startIntent = LiveTrackingService.buildStartIntent(
                this,
                routeId,
                viewModel.getServiceClass(),
                viewModel.getOperator(),
                viewModel.getBusId());
        ContextCompat.startForegroundService(this, startIntent);
        permissionHelper.showBatteryHintIfNeeded();
    }

    private void showLocationDeniedDialog(boolean permanentlyDenied) {
        if (isFinishing() || isDestroyed()) {
            return;
        }
        if (permanentlyDenied) {
            showPermissionGuidanceDialog(SettingsHandoffTarget.FOREGROUND_LOCATION);
            return;
        }
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.permission_location_denied_title)
                .setMessage(R.string.permission_location_denied_body)
                .setNegativeButton(R.string.permission_not_now, null)
                .setPositiveButton(R.string.permission_try_again,
                        (dialog, which) -> permissionHelper.requestTrackingPermissions())
                .show();
    }

    private void showPreciseLocationDialog(boolean canAskAgain) {
        if (isFinishing() || isDestroyed()) {
            return;
        }
        if (!canAskAgain) {
            showPermissionGuidanceDialog(SettingsHandoffTarget.FOREGROUND_LOCATION);
            return;
        }
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.permission_precise_location_title)
                .setMessage(R.string.permission_precise_location_can_ask_body)
                .setNegativeButton(R.string.permission_not_now, null)
                .setPositiveButton(R.string.permission_try_again,
                        (dialog, which) -> permissionHelper.requestTrackingPermissions())
                .show();
    }

    private void showPermissionGuidanceDialog(SettingsHandoffTarget target) {
        if (isFinishing() || isDestroyed()) {
            return;
        }
        OemGuidanceProfile profile = SettingsGuidance.profile();
        new MaterialAlertDialogBuilder(this)
                .setTitle(SettingsGuidance.titleRes(profile, target))
                .setMessage(SettingsGuidance.bodyRes(profile, target))
                .setNegativeButton(R.string.permission_not_now, null)
                .setPositiveButton(SettingsGuidance.positiveButtonRes(profile),
                        (dialog, which) -> {
                            if (permissionHelper.openPermissionSettings(target)) {
                                awaitingPermissionSettings = true;
                            }
                        })
                .show();
    }

    private void showLocationServicesDialog() {
        if (isFinishing() || isDestroyed()) {
            return;
        }
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.permission_location_services_title)
                .setMessage(R.string.permission_location_services_body)
                .setPositiveButton(R.string.permission_open_location_settings,
                        (dialog, which) -> {
                            if (permissionHelper.openLocationSettings()) {
                                awaitingPermissionSettings = true;
                            }
                        })
                .setNegativeButton(R.string.permission_not_now, null)
                .show();
    }

    private void showNotificationDeniedDialog() {
        if (isFinishing() || isDestroyed()) {
            return;
        }
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.permission_notification_denied_title)
                .setMessage(R.string.permission_notification_denied_body)
                .setPositiveButton(R.string.permission_open_notification_settings,
                        (dialog, which) -> permissionHelper.openNotificationSettings())
                .setNegativeButton(R.string.permission_not_now, null)
                .show();
    }

    private void renderState(TimelineViewModel.TimelineUiState state) {
        if (state == null) {
            return;
        }
        String header = state.headerTitle.isEmpty()
                ? getString(R.string.timeline_title) : state.headerTitle;
        binding.topBar.tvTimelineTitle.setText(state.simulated
                ? getString(R.string.timeline_title_simulated_fmt, header) : header);
        String busText = state.busLabel.isEmpty()
                ? getString(R.string.timeline_default_bus) : state.busLabel;
        binding.topBar.tvTimelineSubtitle.setText(getString(R.string.timeline_bus_summary_fmt,
                getString(operatorLabelRes(state.operator)),
                getString(serviceClassLabelRes(state.serviceClass)),
                busText));
        binding.chipServiceClass.setText(state.serviceClass.name());
        binding.chipOperator.setText(getString(operatorLabelRes(state.operator)));
        binding.chipBusSelector.setText(
                state.busLabel.isEmpty() ? getString(R.string.timeline_default_bus) : state.busLabel);

        renderTimelineStops(state);

        renderTrafficAlert(state);
        renderHaltAlert(state);

        binding.tvLiveState.setText(liveStateLabelRes(state));
        applyLiveStateStyle(state);
        binding.tvSpeedKmh.setText(getString(R.string.timeline_speed_fmt, state.speedKmh));
        // Live stopwatch totals are intentionally not rendered here; the detailed
        // breakdown belongs in the final trip summary (Fix 6.9).

        if (state.isTracking || state.isVerifying) {
            binding.btnPrimaryTripAction.setText(R.string.timeline_stop_trip);
        } else {
            binding.btnPrimaryTripAction.setText(R.string.timeline_start_trip);
        }
        if (state.isTracking) {
            binding.btnPauseResume.setVisibility(View.VISIBLE);
            binding.btnPauseResume.setText(
                    state.isPaused ? R.string.timeline_resume : R.string.timeline_pause);
        } else {
            binding.btnPauseResume.setVisibility(View.GONE);
        }
        binding.btnConfirmDeparture.setVisibility(
                state.canConfirmDeparture ? View.VISIBLE : View.GONE);
        binding.btnConfirmArrival.setVisibility(
                state.arrivalConfirmationPending ? View.VISIBLE : View.GONE);

        if (!state.noticeMessage.isEmpty()
                && state.noticeTimestampMillis > 0L
                && state.noticeTimestampMillis != lastShownNoticeTimestampMillis) {
            lastShownNoticeTimestampMillis = state.noticeTimestampMillis;
            Snackbar.make(binding.getRoot(), state.noticeMessage, Snackbar.LENGTH_LONG).show();
        }
        renderStopConfirmationDialog(state);
    }

    private void renderStopConfirmationDialog(@NonNull TimelineViewModel.TimelineUiState state) {
        if (isFinishing() || isDestroyed()) {
            return;
        }
        if (!state.stopConfirmationPending) {
            if (stopConfirmationDialog != null) {
                AlertDialog existing = stopConfirmationDialog;
                stopConfirmationDialog = null;
                stopConfirmationDialogKey = null;
                existing.dismiss();
            }
            return;
        }
        String stopId = state.stopConfirmationAlightingCandidate
                ? state.pendingAlightStopId : null;
        String key = stopId != null ? "alight:" + stopId : "stop-without-alighting";
        if (stopConfirmationDialog != null
                && stopConfirmationDialog.isShowing()
                && key.equals(stopConfirmationDialogKey)) {
            return;
        }
        if (stopConfirmationDialog != null) {
            stopConfirmationDialog.dismiss();
        }
        stopConfirmationDialogKey = key;
        final boolean[] actionTaken = {false};
        MaterialAlertDialogBuilder builder = new MaterialAlertDialogBuilder(this);
        if (stopId != null) {
            String stopName = state.pendingAlightStopName != null
                    && !state.pendingAlightStopName.trim().isEmpty()
                    ? state.pendingAlightStopName.trim() : stopId;
            builder.setTitle(getString(R.string.timeline_alight_dialog_title, stopName))
                    .setPositiveButton(R.string.timeline_alight_dialog_confirm,
                            (dialog, which) -> {
                                actionTaken[0] = true;
                                viewModel.confirmAlight(stopId);
                            })
                    .setNegativeButton(R.string.timeline_alight_dialog_keep,
                            (dialog, which) -> {
                                actionTaken[0] = true;
                                viewModel.keepTracking();
                            })
                    .setNeutralButton(R.string.timeline_stop_dialog_cancel,
                            (dialog, which) -> {
                                actionTaken[0] = true;
                                viewModel.keepTracking();
                            });
        } else {
            builder.setTitle(R.string.timeline_stop_without_alight_dialog_title)
                    .setMessage(R.string.timeline_stop_without_alight_dialog_body)
                    .setPositiveButton(R.string.timeline_stop_without_alight_dialog_confirm,
                            (dialog, which) -> {
                                actionTaken[0] = true;
                                viewModel.stopWithoutAlighting();
                            })
                    .setNegativeButton(R.string.timeline_stop_dialog_keep,
                            (dialog, which) -> {
                                actionTaken[0] = true;
                                viewModel.keepTracking();
                            })
                    .setNeutralButton(R.string.timeline_stop_dialog_cancel,
                            (dialog, which) -> {
                                actionTaken[0] = true;
                                viewModel.keepTracking();
                            });
        }
        AlertDialog dialog = builder.create();
        dialog.setOnCancelListener(d -> {
            actionTaken[0] = true;
            viewModel.keepTracking();
        });
        dialog.setOnDismissListener(d -> {
            if (stopConfirmationDialog == d) {
                stopConfirmationDialog = null;
                stopConfirmationDialogKey = null;
            }
            if (!actionTaken[0] && !isFinishing() && !isDestroyed()) {
                viewModel.keepTracking();
            }
        });
        stopConfirmationDialog = dialog;
        dialog.show();
    }

    private void renderHaltAlert(@NonNull TimelineViewModel.TimelineUiState state) {
        boolean active = state.isTracking
                && !state.isPaused
                && state.activeHaltReason == HaltReason.UNEXPECTED_HALT;
        if (!active) {
            haltAlertEpisodeActive = false;
            return;
        }
        if (haltAlertEpisodeActive
                || (prefs != null && !prefs.areHaltAlertsEnabled())) {
            return;
        }
        haltAlertEpisodeActive = true;
        String nearStop = "";
        if (!state.stops.isEmpty()) {
            int idx = Math.max(0, Math.min(state.stops.size() - 1, state.currentStopIndex));
            if (idx >= 0 && state.stops.get(idx).stop.stopName != null) {
                nearStop = state.stops.get(idx).stop.stopName.trim();
            }
        }
        String message = nearStop.isEmpty()
                ? getString(R.string.timeline_halt_alert_generic)
                : getString(R.string.timeline_halt_alert_fmt, nearStop);
        Snackbar.make(binding.getRoot(), message, Snackbar.LENGTH_LONG).show();
    }

    private int liveStateLabelRes(@NonNull TimelineViewModel.TimelineUiState state) {
        if (state.isTracking) {
            if (state.isPaused || state.journeyStatus == JourneyStatus.PAUSED) {
                return R.string.timeline_state_paused;
            }
            return tripStateLabelRes(state.liveState);
        }
        switch (state.journeyStatus) {
            case PENDING_LOCATION_VERIFICATION:
                return R.string.timeline_state_verifying;
            case WAITING_AT_ORIGIN:
                return R.string.timeline_state_waiting_origin;
            case WAITING_FOR_DEPARTURE:
                return R.string.timeline_state_waiting_departure;
            case INTERRUPTED:
                return R.string.timeline_state_interrupted;
            case COMPLETED:
                return R.string.timeline_state_arrived;
            case CANCELLED:
            default:
                return R.string.timeline_state_cancelled;
        }
    }

    private void renderTimelineStops(@NonNull TimelineViewModel.TimelineUiState state) {
        java.util.List<TimelineViewModel.TimelineStopItem> visibleStops =
                TimelineStopVisibility.filter(state.stops, expandedMainStopSequences);
        boolean empty = visibleStops.isEmpty();
        if (empty && !state.routeIssueMessage.isEmpty()) {
            binding.tvEmptyTimeline.setText(state.routeIssueMessage);
        }
        binding.tvEmptyTimeline.setVisibility(empty ? View.VISIBLE : View.GONE);
        binding.rvTimeline.setVisibility(empty ? View.GONE : View.VISIBLE);
        adapter.submitList(visibleStops);
    }

    private void renderTrafficAlert(@NonNull TimelineViewModel.TimelineUiState state) {
        // Only trustworthy confirmed traffic (liveState == TRAFFIC_BLOCK) shows the banner;
        // stationary/slow GPS readings are halt or congestion estimates only (Fix 6.5).
        boolean hasAlert = state.isTracking && !state.stops.isEmpty()
                && state.liveState == TripState.TRAFFIC_BLOCK
                && (prefs == null || prefs.areTrafficAlertsEnabled());
        if (!hasAlert) {
            binding.trafficAlertBanner.setVisibility(View.GONE);
            currentAlertKey = null;
            dismissedAlertKey = null;
            return;
        }

        long delaySec = state.accumulatedDelaySec > 0L
                ? state.accumulatedDelaySec
                : Math.max(0L, state.trafficSec);
        int delayMinutes = (int) Math.max(1L, Math.round(delaySec / 60.0));
        int stopIndex = Math.max(0, Math.min(state.stops.size() - 1, state.currentStopIndex));
        String nearStop = state.stops.get(stopIndex).stop.stopName;

        String alertKey = stopIndex + ":" + delayMinutes;
        currentAlertKey = alertKey;
        if (alertKey.equals(dismissedAlertKey)) {
            binding.trafficAlertBanner.setVisibility(View.GONE);
            return;
        }

        binding.trafficAlertBanner.setVisibility(View.VISIBLE);
        if (nearStop != null && !nearStop.trim().isEmpty()) {
            binding.tvTrafficAlert.setText(getString(
                    R.string.timeline_traffic_alert_fmt, nearStop.trim(), delayMinutes));
        } else {
            binding.tvTrafficAlert.setText(getString(
                    R.string.timeline_traffic_alert_generic, delayMinutes));
        }
    }

    private void applyLiveStateStyle(@NonNull TimelineViewModel.TimelineUiState state) {
        int backgroundRes;
        int textColorRes;
        TripState tripState = state.liveState;
        if (!state.isTracking) {
            backgroundRes = R.drawable.bg_tag_secondary;
            textColorRes = R.color.rt_on_secondary_container;
        } else if (state.isPaused || state.journeyStatus == JourneyStatus.PAUSED) {
            backgroundRes = R.drawable.bg_tag_secondary;
            textColorRes = R.color.rt_on_secondary_container;
        } else if (tripState == TripState.TRAFFIC_BLOCK) {
            backgroundRes = R.drawable.bg_tag_alert;
            textColorRes = R.color.rt_on_error;
        } else if (tripState == TripState.BOARDING_DWELL) {
            backgroundRes = R.drawable.bg_tag_warning;
            textColorRes = R.color.rt_on_warning;
        } else if (tripState == TripState.UNEXPECTED_HALT) {
            backgroundRes = R.drawable.bg_tag_alert;
            textColorRes = R.color.rt_on_error;
        } else if (tripState == TripState.ARRIVAL_PENDING) {
            backgroundRes = R.drawable.bg_tag_secondary;
            textColorRes = R.color.rt_on_surface;
        } else if (tripState == TripState.MOVING) {
            backgroundRes = R.drawable.bg_tag_primary;
            textColorRes = R.color.rt_on_primary_container;
        } else {
            backgroundRes = R.drawable.bg_tag_secondary;
            textColorRes = R.color.rt_on_secondary_container;
        }
        binding.tvLiveState.setBackgroundResource(backgroundRes);
        binding.tvLiveState.setTextColor(ContextCompat.getColor(this, textColorRes));
    }

    private int tripStateLabelRes(@NonNull TripState tripState) {
        switch (tripState) {
            case WAITING:
                return R.string.timeline_state_waiting_departure;
            case MOVING:
                return R.string.timeline_state_moving;
            case APPROACHING_STOP:
                return R.string.timeline_state_approaching_stop;
            case BOARDING_DWELL:
                return R.string.timeline_state_boarding;
            case TRAFFIC_BLOCK:
                return R.string.timeline_state_traffic;
            case CREEPING_CONGESTION:
                return R.string.timeline_state_creeping;
            case UNEXPECTED_HALT:
                return R.string.timeline_state_unexpected_halt;
            case ARRIVAL_PENDING:
                return R.string.timeline_state_arrival_pending;
            case ARRIVED:
            default:
                return R.string.timeline_state_arrived;
        }
    }

    private int operatorLabelRes(@NonNull Operator operator) {
        if (operator == Operator.KSRTC) {
            return R.string.add_bus_operator_ksrtc;
        }
        if (operator == Operator.PRIVATE) {
            return R.string.add_bus_operator_private;
        }
        return R.string.add_bus_operator_other;
    }

    private int serviceClassLabelRes(@NonNull ServiceClass serviceClass) {
        switch (serviceClass) {
            case ORD:
                return R.string.add_bus_service_ord;
            case FSLS:
                return R.string.add_bus_service_fsls;
            case LS:
                return R.string.add_bus_service_ls;
            case FP:
                return R.string.add_bus_service_fp;
            case TT:
                return R.string.add_bus_service_tt;
            case SF:
            default:
                return R.string.add_bus_service_sf;
        }
    }
}
