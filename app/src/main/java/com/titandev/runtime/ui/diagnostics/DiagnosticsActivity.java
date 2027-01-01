package com.titandev.runtime.ui.diagnostics;

import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.os.Bundle;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.TextView;

import androidx.activity.EdgeToEdge;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.titandev.runtime.R;
import com.titandev.runtime.RunTimeApplication;
import com.titandev.runtime.data.local.AppDatabase;
import com.titandev.runtime.data.local.AppExecutors;
import com.titandev.runtime.data.local.AppPreferences;
import com.titandev.runtime.data.local.entity.RouteEntity;
import com.titandev.runtime.data.local.entity.RouteStopEntity;
import com.titandev.runtime.data.local.entity.StopEntity;
import com.titandev.runtime.databinding.ActivityDiagnosticsBinding;
import com.titandev.runtime.domain.JourneyStatus;
import com.titandev.runtime.domain.LatLngPoint;
import com.titandev.runtime.domain.Operator;
import com.titandev.runtime.domain.PolylineCodec;
import com.titandev.runtime.domain.ServiceClass;
import com.titandev.runtime.domain.StopCoordinatePolicy;
import com.titandev.runtime.domain.StopDetectionSensitivity;
import com.titandev.runtime.permission.PermissionHelper;
import com.titandev.runtime.tracking.JourneyDetectionCoordinator;
import com.titandev.runtime.tracking.JourneyDetectionManager;
import com.titandev.runtime.tracking.JourneyDetectionRepository;
import com.titandev.runtime.tracking.JourneyDetectionSessionStore;
import com.titandev.runtime.tracking.LiveTrackingService;
import com.titandev.runtime.tracking.TrackingRecoveryStore;
import com.titandev.runtime.tracking.TrackingSessionStore;
import com.titandev.runtime.ui.widget.RunTimeConfirmDialog;
import com.titandev.runtime.ui.widget.RunTimeSwitch;

import java.io.File;
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * Developer diagnostics screen showing real, locally available app state. Nothing on this screen
 * invents values; unavailable state is shown as unavailable. GPS simulation is explicitly started
 * by the developer and produces synthetic trips that are isolated from history, schedules and ETA
 * learning by the synthetic flag. The screen is only reachable after developer mode is unlocked.
 */
public class DiagnosticsActivity extends AppCompatActivity {

    private ActivityDiagnosticsBinding binding;
    private AppPreferences prefs;
    private AppDatabase db;
    private AppExecutors executors;
    private final List<SimRoute> simulationRoutes = new ArrayList<>();
    private boolean thresholdStatusInitialized = false;

    private static final class SimRoute {
        final RouteEntity route;
        final int stopCount;
        final String label;

        SimRoute(RouteEntity route, int stopCount, String label) {
            this.route = route;
            this.stopCount = stopCount;
            this.label = label;
        }
    }

    private static final class DiskData {
        int dbVersion;
        long dbSizeBytes;
        int routes;
        int mappedStops;
        int confirmedJourneys;
        int syntheticTrips;
        int buses;
        int trips;
        int suggestions;
        int stopLogs;
        int telemetry;
        int pendingSuggestions;
        @Nullable
        String routeName;
        @Nullable
        String currentStopName;
        @Nullable
        String nextStopName;
        List<SimRoute> simRoutes = Collections.emptyList();
    }

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        EdgeToEdge.enable(this);
        super.onCreate(savedInstanceState);

        RunTimeApplication app = (RunTimeApplication) getApplication();
        prefs = app.getPreferences();
        if (!prefs.isDevModeEnabled()) {
            finish();
            return;
        }
        db = app.getDatabase();
        executors = app.getExecutors();

        binding = ActivityDiagnosticsBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());
        applyWindowInsets();

        binding.topBar.tvHeaderTitle.setText(R.string.diagnostics_title);
        binding.topBar.btnBack.setContentDescription(getString(R.string.nav_back));
        binding.topBar.btnBack.setOnClickListener(v -> finish());
        binding.btnDiagnosticsRefresh.setOnClickListener(v -> refreshState(true));
        binding.btnDiagFeedbackClose.setOnClickListener(v -> hideFeedback());

        binding.btnGpsDetails.setOnClickListener(v ->
                toggleDetails(binding.detailsGps, binding.btnGpsDetails));
        binding.btnProgressDetails.setOnClickListener(v ->
                toggleDetails(binding.detailsProgress, binding.btnProgressDetails));
        binding.btnActiveDetails.setOnClickListener(v ->
                toggleDetails(binding.detailsActive, binding.btnActiveDetails));
        binding.btnAutoDetails.setOnClickListener(v ->
                toggleDetails(binding.detailsAuto, binding.btnAutoDetails));

        binding.btnSaveThresholds.setOnClickListener(v -> saveThresholds());
        binding.btnSensitivityLow.setOnClickListener(v ->
                selectSensitivity(StopDetectionSensitivity.LOW));
        binding.btnSensitivityStandard.setOnClickListener(v ->
                selectSensitivity(StopDetectionSensitivity.STANDARD));
        binding.btnSensitivityHigh.setOnClickListener(v ->
                selectSensitivity(StopDetectionSensitivity.HIGH));

        binding.switchDevVerboseLogging.setChecked(prefs.isDevVerboseLogging());
        binding.switchDevVerboseLogging.setOnCheckedChangeListener((v, isChecked) ->
                prefs.setDevVerboseLogging(isChecked));

        binding.btnStartSimulation.setOnClickListener(v -> startSimulatedTrip());
        binding.btnStopSimulationTrip.setOnClickListener(v -> stopActiveTrip());
        binding.btnDeleteSyntheticTrips.setOnClickListener(v -> confirmDeleteSyntheticTrips());
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (binding == null || prefs == null) {
            return;
        }
        if (!prefs.isDevModeEnabled()) {
            finish();
            return;
        }
        refreshState(false);
    }

    private void applyWindowInsets() {
        ViewCompat.setOnApplyWindowInsetsListener(binding.diagnosticsRoot, (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom);
            return insets;
        });
    }

    private void refreshState(boolean showRefreshedFeedback) {
        if (binding == null || isFinishing() || isDestroyed()) {
            return;
        }
        final TrackingSessionStore.LiveSnapshot snapshot =
                TrackingSessionStore.getCurrentSnapshot();
        final boolean precise = PermissionHelper.hasPreciseLocationPermission(this);
        final boolean approximate = PermissionHelper.hasCoarseLocationPermission(this);
        final boolean locationEnabled = PermissionHelper.isLocationEnabled(this);
        final boolean backgroundLocation =
                JourneyDetectionManager.hasBackgroundLocationPermission(this);
        final boolean activityRecognition =
                JourneyDetectionManager.hasActivityRecognitionPermission(this);
        final JourneyDetectionCoordinator.RegistrationState detectionRegistrationState =
                JourneyDetectionManager.getRegistrationState(this);
        final JourneyDetectionCoordinator.FailureReason detectionFailureReason =
                JourneyDetectionManager.getRegistrationFailureReason(this);
        final boolean detectionLocationFailed =
                JourneyDetectionManager.hasLocationRegistrationFailure(this);
        final boolean autoDetection = detectionRegistrationState
                == JourneyDetectionCoordinator.RegistrationState.ENABLED;
        final JourneyDetectionSessionStore.Session detectionSession =
                JourneyDetectionSessionStore.load(this);
        final JourneyDetectionRepository.LastEvaluation lastEvaluation =
                JourneyDetectionRepository.getLastEvaluation();
        final TrackingRecoveryStore.RecoveryState recovery =
                TrackingRecoveryStore.loadPendingRecovery(this);

        executors.diskIO().execute(() -> {
            final DiskData data = collectDiskData(snapshot);
            executors.mainThread().execute(() -> {
                if (binding == null || isFinishing() || isDestroyed()) {
                    return;
                }
                renderSnapshot(
                        precise, approximate, locationEnabled, backgroundLocation,
                        activityRecognition, autoDetection, detectionRegistrationState,
                        detectionFailureReason, detectionLocationFailed, detectionSession,
                        lastEvaluation, recovery, snapshot, data);
                if (showRefreshedFeedback) {
                    showFeedback(R.string.diagnostics_diagnostic_refreshed_feedback, false);
                }
            });
        });
    }

    @NonNull
    private DiskData collectDiskData(@Nullable TrackingSessionStore.LiveSnapshot snapshot) {
        DiskData data = new DiskData();
        try {
            data.dbVersion = db.getOpenHelper().getReadableDatabase().getVersion();
        } catch (RuntimeException e) {
            data.dbVersion = 0;
        }
        File dbFile = getDatabasePath(AppDatabase.DB_NAME);
        data.dbSizeBytes = dbFile != null && dbFile.exists() ? dbFile.length() : 0L;

        data.routes = db.routeDao().countRoutesSync();
        data.mappedStops = db.stopDao().countMappedSync();
        data.confirmedJourneys = db.tripDao().countCompletedJourneysSync();
        data.syntheticTrips = db.tripDao().countSyntheticDebugTripsSync();
        data.buses = db.busDao().countSync();
        data.trips = db.tripDao().countSync();
        data.suggestions = db.journeySuggestionDao().countSync();
        data.stopLogs = db.stopTimeLogDao().countAllSync();
        data.telemetry = db.tripTelemetryDao().countAllSync();
        data.pendingSuggestions = db.journeySuggestionDao().countPendingSync();

        if (snapshot != null) {
            if (snapshot.routeId != null) {
                RouteEntity route = db.routeDao().getRouteByIdSync(snapshot.routeId);
                if (route != null) {
                    data.routeName = route.routeName;
                }
            }
            if (snapshot.currentStopId != null) {
                StopEntity stop = db.stopDao().getByIdSync(snapshot.currentStopId);
                data.currentStopName = stop != null ? stop.stopName : snapshot.currentStopId;
            }
            if (snapshot.nextStopId != null) {
                StopEntity stop = db.stopDao().getByIdSync(snapshot.nextStopId);
                data.nextStopName = stop != null ? stop.stopName : snapshot.nextStopId;
            }
        }
        data.simRoutes = loadEligibleSimulationRoutes();
        return data;
    }

    @NonNull
    private List<SimRoute> loadEligibleSimulationRoutes() {
        List<RouteEntity> routes = db.routeDao().getAllRoutesSync();
        if (routes == null || routes.isEmpty()) {
            return Collections.emptyList();
        }
        List<SimRoute> eligible = new ArrayList<>();
        for (RouteEntity route : routes) {
            if (route == null || route.routeId == null) {
                continue;
            }
            List<LatLngPoint> polyline = PolylineCodec.decode(route.routePolylineEncoded);
            if (polyline == null || polyline.size() < 2) {
                continue;
            }
            List<RouteStopEntity> routeStops = db.routeDao().getRouteStopsSync(route.routeId);
            if (routeStops == null || routeStops.isEmpty()) {
                continue;
            }
            int mappedStops = 0;
            for (RouteStopEntity routeStop : routeStops) {
                if (routeStop == null || routeStop.stopId == null) {
                    continue;
                }
                StopEntity stop = db.stopDao().getByIdSync(routeStop.stopId);
                if (stop != null && StopCoordinatePolicy.isGpsMatchTarget(
                        stop.hasCoordinates,
                        stop.latitude,
                        stop.longitude,
                        stop.coordinateStatus)) {
                    mappedStops++;
                }
            }
            if (mappedStops >= 2) {
                String name = route.routeName != null && !route.routeName.trim().isEmpty()
                        ? route.routeName.trim() : route.routeId;
                String label = getString(
                        R.string.diagnostics_simulation_route_option_fmt,
                        name, routeStops.size());
                eligible.add(new SimRoute(route, routeStops.size(), label));
            }
        }
        return eligible;
    }

    private void renderSnapshot(
            boolean precise,
            boolean approximate,
            boolean locationEnabled,
            boolean backgroundLocation,
            boolean activityRecognition,
            boolean autoDetection,
            @NonNull JourneyDetectionCoordinator.RegistrationState detectionRegistrationState,
            @NonNull JourneyDetectionCoordinator.FailureReason detectionFailureReason,
            boolean detectionLocationFailed,
            @Nullable JourneyDetectionSessionStore.Session detectionSession,
            @Nullable JourneyDetectionRepository.LastEvaluation lastEvaluation,
            @Nullable TrackingRecoveryStore.RecoveryState recovery,
            @Nullable TrackingSessionStore.LiveSnapshot snapshot,
            @NonNull DiskData data) {
        if (binding == null) {
            return;
        }
        String unavailable = getString(R.string.diagnostics_value_gps_unavailable);
        String none = getString(R.string.diagnostics_none);
        String dash = getString(R.string.diagnostics_placeholder_dash);
        String granted = getString(R.string.diagnostics_granted);
        String notGranted = getString(R.string.diagnostics_value_not_granted);

        String refreshedAt = DateTimeFormatter.ofPattern("hh:mm:ss a", Locale.getDefault())
                .format(LocalTime.now());
        binding.tvDiagUpdated.setText(getString(R.string.diagnostics_updated_format, refreshedAt));

        boolean activeLive = snapshot != null
                && !snapshot.finalized
                && snapshot.journeyStatus != null
                && snapshot.journeyStatus.isRecoverable();

        // GPS & permissions
        if (precise) {
            binding.tvLocationAccess.setText(R.string.diagnostics_value_location_precise);
        } else if (approximate) {
            binding.tvLocationAccess.setText(R.string.diagnostics_value_location_approximate);
        } else {
            binding.tvLocationAccess.setText(notGranted);
        }
        binding.tvBackgroundAccess.setText(backgroundLocation ? granted : notGranted);
        binding.tvBackgroundAccess.setTextColor(ContextCompat.getColor(this,
                backgroundLocation ? R.color.rt_primary : R.color.rt_on_surface));

        if (snapshot == null) {
            binding.tvGpsFix.setText(R.string.diagnostics_value_gps_unavailable);
        } else if (snapshot.gpsAvailable && Double.isFinite(snapshot.gpsAccuracyMeters)
                && snapshot.gpsAccuracyMeters > 0.0) {
            binding.tvGpsFix.setText(getString(
                    R.string.diagnostics_value_gps_active_fmt, snapshot.gpsAccuracyMeters));
        } else if (snapshot.gpsAvailable) {
            binding.tvGpsFix.setText(R.string.diagnostics_value_gps_unavailable);
        } else {
            binding.tvGpsFix.setText(R.string.diagnostics_value_gps_inactive);
        }

        if (snapshot != null && snapshot.currentLocationTimestampMillis > 0L) {
            long ageSec = Math.max(0L,
                    (System.currentTimeMillis() - snapshot.currentLocationTimestampMillis) / 1000L);
            binding.tvFixAge.setText(getString(R.string.diagnostics_value_fix_age_fmt, ageSec));
        } else {
            binding.tvFixAge.setText(R.string.diagnostics_value_fix_age_none);
        }

        binding.tvGpsDetailProvider.setText(getString(
                R.string.diagnostics_detail_provider_fmt, unavailable));
        binding.tvGpsDetailSats.setText(getString(
                R.string.diagnostics_detail_sats_fmt, unavailable));
        String bearing = snapshot != null && Double.isFinite(snapshot.bearingDegrees)
                ? String.format(Locale.US, "%.0f°", snapshot.bearingDegrees)
                : unavailable;
        binding.tvGpsDetailBearing.setText(getString(
                R.string.diagnostics_detail_bearing_fmt, bearing));
        if (snapshot != null && Double.isFinite(snapshot.speedKmh)) {
            binding.tvGpsDetailRawSpeed.setText(getString(
                    R.string.diagnostics_detail_raw_speed_fmt, snapshot.speedKmh / 3.6));
        } else {
            binding.tvGpsDetailRawSpeed.setText(R.string.diagnostics_detail_raw_speed_unavailable);
        }

        // Route progress & stop matching
        String routeValue = none;
        if (snapshot != null) {
            if (data.routeName != null && !data.routeName.trim().isEmpty()) {
                routeValue = data.routeName.trim();
            } else if (snapshot.routeId != null && !snapshot.routeId.isEmpty()) {
                routeValue = snapshot.routeId;
            }
        }
        binding.tvMatchedRoute.setText(routeValue);
        if (snapshot == null) {
            binding.tvMatchingState.setText(none);
        } else {
            binding.tvMatchingState.setText(snapshot.offRoute
                    ? R.string.diagnostics_value_off_corridor
                    : R.string.diagnostics_value_on_corridor);
        }
        binding.tvMatchingState.setTextColor(ContextCompat.getColor(this,
                snapshot != null && !snapshot.offRoute
                        ? R.color.rt_primary : R.color.rt_on_surface));
        binding.tvCurrentStop.setText(data.currentStopName != null
                && !data.currentStopName.trim().isEmpty()
                ? data.currentStopName.trim() : none);
        binding.tvNextStop.setText(data.nextStopName != null
                && !data.nextStopName.trim().isEmpty()
                ? data.nextStopName.trim() : none);

        binding.tvCorridorOffset.setText(getString(
                R.string.diagnostics_detail_corridor_offset_fmt, unavailable));
        int totalStops = snapshot != null && snapshot.stops != null
                ? snapshot.stops.size() : 0;
        int stopIndex = snapshot != null ? snapshot.currentStopIndex : 0;
        binding.tvStopIndex.setText(getString(
                R.string.diagnostics_detail_stop_index_fmt, stopIndex, totalStops));
        long dwellSec = snapshot != null ? snapshot.currentHaltDurationSec : 0L;
        binding.tvDwellTimer.setText(getString(
                R.string.diagnostics_detail_dwell_timer_fmt, dwellSec));
        String confidence = snapshot != null && snapshot.trackingQuality != null
                ? snapshot.trackingQuality.name() : unavailable;
        binding.tvConfidence.setText(getString(
                R.string.diagnostics_detail_confidence_fmt, confidence));

        // Active trip & recovery
        if (activeLive && snapshot != null) {
            binding.tvTripService.setText(snapshot.simulated
                    ? R.string.diagnostics_value_trip_simulation
                    : R.string.diagnostics_value_trip_active);
        } else {
            binding.tvTripService.setText(R.string.diagnostics_value_trip_idle);
        }
        binding.tvRecoveryCheckpoint.setText(recovery != null
                ? getString(R.string.diagnostics_value_recovery_pending_fmt, recovery.tripId)
                : getString(R.string.diagnostics_value_recovery_none));
        binding.tvForegroundService.setText(getString(
                R.string.diagnostics_detail_foreground_svc_fmt,
                getString(activeLive
                        ? R.string.diagnostics_value_running : R.string.diagnostics_value_stopped)));
        String checkpoint = recovery != null && recovery.updatedAtMillis > 0L
                ? formatClock(recovery.updatedAtMillis) : dash;
        binding.tvLastCheckpoint.setText(getString(
                R.string.diagnostics_detail_last_checkpoint_fmt, checkpoint));

        // Local database
        binding.tvDbRoutes.setText(String.valueOf(data.routes));
        binding.tvDbStops.setText(String.valueOf(data.mappedStops));
        binding.tvDbConfirmedJourneys.setText(String.valueOf(data.confirmedJourneys));
        binding.tvDbSyntheticTrips.setText(String.valueOf(data.syntheticTrips));
        binding.tvDbSchemaStorage.setText(getString(
                R.string.diagnostics_value_schema_storage_fmt,
                data.dbVersion,
                formatBytes(data.dbSizeBytes)));

        // Automatic journey suggestions
        boolean detectionPermissions = activityRecognition
                && JourneyDetectionManager.hasDetectionPermissions(this);
        int evalStateRes;
        if (detectionRegistrationState
                == JourneyDetectionCoordinator.RegistrationState.FAILED) {
            evalStateRes = detectionFailureReason
                    == JourneyDetectionCoordinator.FailureReason.PLAY_SERVICES_UNAVAILABLE
                    ? R.string.diagnostics_value_eval_play_services_unavailable
                    : R.string.diagnostics_value_eval_registration_failed;
        } else if (detectionRegistrationState
                == JourneyDetectionCoordinator.RegistrationState.PENDING) {
            evalStateRes = R.string.diagnostics_value_eval_pending;
        } else if (!autoDetection) {
            evalStateRes = detectionRegistrationState
                    == JourneyDetectionCoordinator.RegistrationState.PERMISSIONS_MISSING
                    || !detectionPermissions
                    ? R.string.diagnostics_value_eval_missing_permissions
                    : R.string.diagnostics_value_eval_disabled;
        } else if (!detectionPermissions) {
            evalStateRes = R.string.diagnostics_value_eval_missing_permissions;
        } else if (detectionLocationFailed) {
            evalStateRes = R.string.diagnostics_value_eval_location_failed;
        } else if (detectionSession != null) {
            evalStateRes = R.string.diagnostics_value_eval_active;
        } else {
            evalStateRes = R.string.diagnostics_value_eval_waiting;
        }
        binding.tvEvaluationState.setText(evalStateRes);
        binding.tvActivityPermission.setText(activityRecognition ? granted : notGranted);
        String lastCheck = lastEvaluation != null
                ? formatClock(lastEvaluation.timestampMillis) : dash;
        binding.tvLastCheck.setText(getString(R.string.diagnostics_detail_last_check_fmt, lastCheck));
        binding.tvWindowGate.setText(getString(
                R.string.diagnostics_detail_window_gate_fmt,
                getString(detectionSession != null
                        ? R.string.diagnostics_value_window_active
                        : R.string.diagnostics_value_window_inactive)));

        // Test preferences (never clobber active user input)
        if (!binding.inputStopRadius.hasFocus()) {
            binding.inputStopRadius.setText(String.valueOf(prefs.getStopRadiusMeters()));
        }
        if (!binding.inputStationaryWarning.hasFocus()) {
            int minutes = Math.max(1, Math.round(prefs.getStationaryWarningSec() / 60f));
            binding.inputStationaryWarning.setText(String.valueOf(minutes));
        }
        if (!binding.inputOverpassUrl.hasFocus()) {
            binding.inputOverpassUrl.setText(prefs.getOverpassMirrorUrl());
        }
        if (!thresholdStatusInitialized) {
            thresholdStatusInitialized = true;
            binding.tvThresholdStatus.setText(R.string.diagnostics_threshold_valid_range);
            binding.tvThresholdStatus.setTextColor(ContextCompat.getColor(this,
                    R.color.rt_on_surface_variant));
        }
        renderSensitivity();
        binding.switchDevVerboseLogging.setChecked(prefs.isDevVerboseLogging());

        updateSimulationRouteSpinner(data.simRoutes);
        renderSimulationState(snapshot, activeLive);
    }

    private void renderSensitivity() {
        if (binding == null) {
            return;
        }
        StopDetectionSensitivity selected = prefs.getStopDetectionSensitivity();
        renderSensitivityButton(binding.btnSensitivityLow,
                selected == StopDetectionSensitivity.LOW);
        renderSensitivityButton(binding.btnSensitivityStandard,
                selected == StopDetectionSensitivity.STANDARD);
        renderSensitivityButton(binding.btnSensitivityHigh,
                selected == StopDetectionSensitivity.HIGH);
    }

    private void renderSensitivityButton(@NonNull TextView button, boolean selected) {
        button.setSelected(selected);
        button.setBackgroundResource(selected
                ? R.drawable.bg_sensitivity_selected
                : R.drawable.bg_sensitivity_unselected);
        ViewCompat.setStateDescription(button, getString(selected
                ? R.string.appearance_selected_state
                : R.string.appearance_not_selected_state));
    }

    private void selectSensitivity(@NonNull StopDetectionSensitivity sensitivity) {
        prefs.setStopDetectionSensitivity(sensitivity);
        renderSensitivity();
        showFeedback(getString(R.string.diagnostics_sensitivity_feedback_fmt,
                sensitivityLabel(sensitivity)), false);
    }

    @NonNull
    private String sensitivityLabel(@NonNull StopDetectionSensitivity sensitivity) {
        switch (sensitivity) {
            case LOW:
                return getString(R.string.diagnostics_sensitivity_low);
            case HIGH:
                return getString(R.string.diagnostics_sensitivity_high);
            case STANDARD:
            default:
                return getString(R.string.diagnostics_sensitivity_standard);
        }
    }

    private void saveThresholds() {
        if (binding == null) {
            return;
        }
        String radiusStr = binding.inputStopRadius.getText() != null
                ? binding.inputStopRadius.getText().toString().trim() : "";
        String warningStr = binding.inputStationaryWarning.getText() != null
                ? binding.inputStationaryWarning.getText().toString().trim() : "";
        String overpassUrl = binding.inputOverpassUrl.getText() != null
                ? binding.inputOverpassUrl.getText().toString().trim() : "";

        int radius;
        int minutes;
        try {
            radius = Integer.parseInt(radiusStr);
            minutes = Integer.parseInt(warningStr);
        } catch (NumberFormatException e) {
            showThresholdInvalid();
            return;
        }
        if (radius < 20 || radius > 500 || minutes < 1 || minutes > 30) {
            showThresholdInvalid();
            return;
        }
        prefs.setStopRadiusMeters(radius);
        prefs.setStationaryWarningSec(minutes * 60);
        prefs.setOverpassMirrorUrl(overpassUrl);
        binding.inputStopRadius.setText(String.valueOf(radius));
        binding.inputStationaryWarning.setText(String.valueOf(minutes));
        binding.inputOverpassUrl.setText(prefs.getOverpassMirrorUrl());
        binding.tvThresholdStatus.setText(getString(
                R.string.diagnostics_threshold_saved_fmt, radius, minutes));
        binding.tvThresholdStatus.setTextColor(ContextCompat.getColor(this, R.color.rt_primary));
        showFeedback(R.string.diagnostics_threshold_saved_feedback, false);
    }

    private void showThresholdInvalid() {
        if (binding == null) {
            return;
        }
        binding.tvThresholdStatus.setText(R.string.diagnostics_threshold_invalid);
        binding.tvThresholdStatus.setTextColor(ContextCompat.getColor(this, R.color.rt_error_text));
        showFeedback(R.string.diagnostics_threshold_invalid_feedback, true);
    }

    private void updateSimulationRouteSpinner(@NonNull List<SimRoute> routes) {
        if (binding == null) {
            return;
        }
        String previousRouteId = selectedSimulationRouteId();
        simulationRoutes.clear();
        simulationRoutes.addAll(routes);
        List<String> labels = new ArrayList<>(routes.size());
        for (SimRoute simRoute : routes) {
            labels.add(simRoute.label);
        }
        if (labels.isEmpty()) {
            labels.add(getString(R.string.diagnostics_simulation_no_routes_option));
        }
        ArrayAdapter<String> adapter = new ArrayAdapter<>(
                this, android.R.layout.simple_spinner_item, labels);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        binding.spinnerSimRoute.setAdapter(adapter);
        int selection = 0;
        if (previousRouteId != null) {
            for (int i = 0; i < simulationRoutes.size(); i++) {
                if (previousRouteId.equals(simulationRoutes.get(i).route.routeId)) {
                    selection = i;
                    break;
                }
            }
        }
        binding.spinnerSimRoute.setSelection(selection, false);
    }

    private void renderSimulationState(
            @Nullable TrackingSessionStore.LiveSnapshot snapshot, boolean activeLive) {
        if (binding == null) {
            return;
        }
        RouteEntity selected = selectedSimulationRoute();
        boolean activeSim = activeLive && snapshot != null && snapshot.simulated;

        int boxBg;
        int labelRes;
        int badgeRes = 0;
        String badgeText = null;
        int descRes;
        if (simulationRoutes.isEmpty() || selected == null) {
            boxBg = R.drawable.bg_sim_status_alert;
            labelRes = R.string.diagnostics_status_no_route;
            badgeRes = R.string.diagnostics_status_blocked;
            descRes = R.string.diagnostics_status_no_route_desc;
        } else if (activeSim && snapshot != null) {
            boxBg = R.drawable.bg_sim_status_running;
            labelRes = R.string.diagnostics_status_running;
            int stops = snapshot.stops != null ? snapshot.stops.size() : 0;
            int shownStop = Math.min(stops, Math.max(1, snapshot.currentStopIndex + 1));
            if (stops > 0) {
                badgeText = getString(
                        R.string.diagnostics_status_running_badge_fmt, shownStop, stops);
            } else {
                badgeRes = R.string.diagnostics_status_running_badge;
            }
            descRes = R.string.diagnostics_status_running_desc;
        } else if (activeLive) {
            boxBg = R.drawable.bg_sim_status_alert;
            labelRes = R.string.diagnostics_status_conflict;
            badgeRes = R.string.diagnostics_status_conflict_badge;
            descRes = R.string.diagnostics_status_conflict_desc;
        } else if (snapshot != null && snapshot.simulated && snapshot.finalized) {
            boxBg = R.drawable.bg_control_surface_low;
            if (snapshot.journeyStatus == JourneyStatus.COMPLETED) {
                labelRes = R.string.diagnostics_status_completed;
                badgeRes = R.string.diagnostics_status_completed_badge;
                descRes = R.string.diagnostics_status_completed_desc;
            } else {
                labelRes = R.string.diagnostics_status_stopped;
                badgeRes = R.string.diagnostics_status_stopped_badge;
                descRes = R.string.diagnostics_status_stopped_desc;
            }
        } else {
            boxBg = R.drawable.bg_control_surface_low;
            labelRes = R.string.diagnostics_status_ready;
            badgeRes = R.string.diagnostics_status_idle;
            descRes = R.string.diagnostics_status_ready_desc;
        }

        binding.simStatusBox.setBackgroundResource(boxBg);
        binding.tvSimStatusLabel.setText(labelRes);
        binding.tvSimStatusBadge.setText(badgeText != null ? badgeText : getString(badgeRes));
        binding.tvSimStatusDesc.setText(descRes);

        boolean canStart = selected != null && !activeLive;
        setButtonEnabled(binding.btnStartSimulation, canStart);
        setButtonEnabled(binding.btnStopSimulationTrip, activeSim);
    }

    private void setButtonEnabled(@NonNull TextView button, boolean enabled) {
        button.setEnabled(enabled);
        button.setClickable(enabled);
        button.setFocusable(enabled);
        button.setAlpha(enabled ? 1f : 0.5f);
    }

    @Nullable
    private String selectedSimulationRouteId() {
        RouteEntity route = selectedSimulationRoute();
        return route != null ? route.routeId : null;
    }

    @Nullable
    private RouteEntity selectedSimulationRoute() {
        if (binding == null) {
            return null;
        }
        int position = binding.spinnerSimRoute.getSelectedItemPosition();
        if (position < 0 || position >= simulationRoutes.size()) {
            return null;
        }
        return simulationRoutes.get(position).route;
    }

    private boolean hasActiveSession() {
        TrackingSessionStore.LiveSnapshot snapshot = TrackingSessionStore.getCurrentSnapshot();
        return snapshot != null
                && !snapshot.finalized
                && snapshot.journeyStatus != null
                && snapshot.journeyStatus.isRecoverable();
    }

    private void startSimulatedTrip() {
        if (binding == null) {
            return;
        }
        RouteEntity route = selectedSimulationRoute();
        if (route == null) {
            showFeedback(R.string.diagnostics_status_no_route_desc, true);
            return;
        }
        TrackingSessionStore.LiveSnapshot snapshot = TrackingSessionStore.getCurrentSnapshot();
        if (hasActiveSession()) {
            boolean simulating = snapshot != null && snapshot.simulated;
            showFeedback(simulating
                    ? R.string.diagnostics_status_running_desc
                    : R.string.diagnostics_status_conflict_desc, true);
            return;
        }
        Intent intent = LiveTrackingService.buildSimulationIntent(
                this, route.routeId, ServiceClass.ORD, Operator.KSRTC, null);
        try {
            ContextCompat.startForegroundService(this, intent);
        } catch (RuntimeException e) {
            showFeedback(R.string.diagnostics_simulation_start_failed, true);
            return;
        }
        showFeedback(R.string.diagnostics_simulation_started_feedback, false);
        binding.getRoot().postDelayed(() -> refreshState(false), 1000L);
    }

    private void stopActiveTrip() {
        if (binding == null) {
            return;
        }
        TrackingSessionStore.LiveSnapshot snapshot = TrackingSessionStore.getCurrentSnapshot();
        boolean activeSim = snapshot != null
                && !snapshot.finalized
                && snapshot.simulated
                && snapshot.journeyStatus != null
                && snapshot.journeyStatus.isRecoverable();
        if (!activeSim) {
            showFeedback(hasActiveSession()
                    ? R.string.diagnostics_status_conflict_desc
                    : R.string.diagnostics_no_active_session, true);
            return;
        }
        try {
            startService(LiveTrackingService.buildStopWithoutAlightingIntent(this));
            showFeedback(R.string.diagnostics_simulation_stopped_feedback, false);
            binding.getRoot().postDelayed(() -> refreshState(false), 700L);
        } catch (RuntimeException ignored) {
            showFeedback(R.string.diagnostics_no_active_session, true);
        }
    }

    private void confirmDeleteSyntheticTrips() {
        if (binding == null) {
            return;
        }
        if (hasActiveSession()) {
            showFeedback(R.string.diagnostics_session_already_active, true);
            return;
        }
        RunTimeConfirmDialog.show(
                this,
                getString(R.string.diagnostics_delete_synthetic_title_v2),
                getString(R.string.diagnostics_delete_synthetic_body_v2),
                getString(R.string.manual_stop_cancel),
                getString(R.string.diagnostics_delete_synthetic_confirm),
                this::deleteSyntheticTrips);
    }

    private void deleteSyntheticTrips() {
        executors.diskIO().execute(() -> {
            db.tripDao().deleteSyntheticDebugTrips();
            executors.mainThread().execute(() -> {
                if (binding == null || isFinishing() || isDestroyed()) {
                    return;
                }
                showFeedback(R.string.diagnostics_synthetic_deleted_feedback, false);
                refreshState(false);
            });
        });
    }

    private void toggleDetails(@NonNull View details, @NonNull TextView toggle) {
        boolean show = details.getVisibility() != View.VISIBLE;
        details.setVisibility(show ? View.VISIBLE : View.GONE);
        toggle.setText(show ? R.string.diagnostics_hide_details : R.string.diagnostics_details);
        toggle.setSelected(show);
    }

    private void showFeedback(int messageRes, boolean isError) {
        if (binding == null) {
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
        binding.ivDiagFeedbackIcon.setImageResource(isError
                ? R.drawable.ic_warning_filled
                : R.drawable.ic_check_circle_filled);
        binding.ivDiagFeedbackIcon.setImageTintList(ColorStateList.valueOf(
                ContextCompat.getColor(this,
                        isError ? R.color.rt_error : R.color.rt_primary)));
        binding.tvDiagFeedbackText.setText(message);
        binding.feedbackBanner.announceForAccessibility(message);
    }

    private void hideFeedback() {
        if (binding != null) {
            binding.feedbackBanner.setVisibility(View.GONE);
        }
    }

    @NonNull
    private String formatClock(long timestampMillis) {
        if (timestampMillis <= 0L) {
            return getString(R.string.diagnostics_placeholder_dash);
        }
        return DateTimeFormatter.ofPattern("HH:mm:ss")
                .format(Instant.ofEpochMilli(timestampMillis).atZone(ZoneId.systemDefault()));
    }

    @NonNull
    private String formatBytes(long bytes) {
        if (bytes <= 0L) {
            return "0 B";
        }
        if (bytes < 1024L) {
            return bytes + " B";
        }
        double kb = bytes / 1024.0;
        if (kb < 1024.0) {
            return String.format(Locale.US, "%.1f KB", kb);
        }
        return String.format(Locale.US, "%.1f MB", kb / 1024.0);
    }
}
