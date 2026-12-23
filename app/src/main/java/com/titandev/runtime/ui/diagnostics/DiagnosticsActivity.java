package com.titandev.runtime.ui.diagnostics;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.Spinner;

import androidx.activity.EdgeToEdge;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.snackbar.Snackbar;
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
import com.titandev.runtime.permission.PermissionHelper;
import com.titandev.runtime.tracking.JourneyDetectionManager;
import com.titandev.runtime.tracking.JourneyDetectionRepository;
import com.titandev.runtime.tracking.JourneyDetectionSessionStore;
import com.titandev.runtime.tracking.LiveTrackingService;
import com.titandev.runtime.tracking.TrackingRecoveryStore;
import com.titandev.runtime.tracking.TrackingSessionStore;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Developer diagnostics screen showing real, locally available app state. Nothing on this screen
 * invents values; unavailable state is shown as unavailable. GPS simulation is explicitly started
 * by the developer and produces synthetic trips that are isolated from history, schedules and ETA
 * learning by the synthetic flag.
 */
public class DiagnosticsActivity extends AppCompatActivity {

    private ActivityDiagnosticsBinding binding;
    private AppPreferences prefs;
    private AppDatabase db;
    private AppExecutors executors;
    private final List<RouteEntity> simulationRoutes = new ArrayList<>();

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        EdgeToEdge.enable(this);
        super.onCreate(savedInstanceState);
        binding = ActivityDiagnosticsBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());
        applyWindowInsets();

        RunTimeApplication app = (RunTimeApplication) getApplication();
        prefs = app.getPreferences();
        db = app.getDatabase();
        executors = app.getExecutors();

        binding.btnDiagnosticsBack.setOnClickListener(v -> finish());
        binding.btnDiagnosticsRefresh.setOnClickListener(v -> refreshState());
        binding.btnStartSimulation.setOnClickListener(v -> startSimulatedTrip());
        binding.btnStopSimulationTrip.setOnClickListener(v -> stopActiveTrip());
        binding.btnDeleteSyntheticTrips.setOnClickListener(v -> confirmDeleteSyntheticTrips());
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshState();
    }

    private void applyWindowInsets() {
        ViewCompat.setOnApplyWindowInsetsListener(binding.diagnosticsRoot, (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(0, systemBars.top, 0, systemBars.bottom);
            return insets;
        });
    }

    private void refreshState() {
        if (binding == null || isFinishing() || isDestroyed()) {
            return;
        }
        final Context context = this;
        final TrackingSessionStore.LiveSnapshot snapshot =
                TrackingSessionStore.getCurrentSnapshot();
        final boolean precise = PermissionHelper.hasPreciseLocationPermission(this);
        final boolean approximate = PermissionHelper.hasCoarseLocationPermission(this);
        final boolean locationEnabled = PermissionHelper.isLocationEnabled(this);
        final boolean notification = PermissionHelper.hasNotificationPermission(this);
        final boolean backgroundLocation =
                JourneyDetectionManager.hasBackgroundLocationPermission(this);
        final boolean activityRecognition =
                JourneyDetectionManager.hasActivityRecognitionPermission(this);
        final boolean autoDetection = prefs.isAutoDetectionEnabled();
        final boolean devMode = prefs.isDevModeEnabled();
        final boolean verbose = prefs.isDevVerboseLogging();
        final int baseRadius = prefs.getStopRadiusMeters();
        final String sensitivity = prefs.getStopDetectionSensitivity().name();
        final int effectiveRadius = prefs.getEffectiveStopRadiusMeters();
        final boolean trafficAlerts = prefs.areTrafficAlertsEnabled();
        final boolean haltAlerts = prefs.areHaltAlertsEnabled();
        final boolean detailedNotification = prefs.isDetailedTrackingNotificationEnabled();
        final JourneyDetectionSessionStore.Session detectionSession =
                JourneyDetectionSessionStore.load(this);
        final JourneyDetectionRepository.LastEvaluation lastEvaluation =
                JourneyDetectionRepository.getLastEvaluation();
        final TrackingRecoveryStore.RecoveryState recovery =
                TrackingRecoveryStore.loadPendingRecovery(this);

        executors.diskIO().execute(() -> {
            int dbVersion;
            try {
                dbVersion = db.getOpenHelper().getReadableDatabase().getVersion();
            } catch (RuntimeException e) {
                dbVersion = 0;
            }
            final int routesCount = db.routeDao().countRoutesSync();
            final int stopsCount = db.stopDao().countSync();
            final int busesCount = db.busDao().countSync();
            final int tripsCount = db.tripDao().countSync();
            final int syntheticTrips = db.tripDao().countSyntheticDebugTripsSync();
            final int suggestions = db.journeySuggestionDao().countSync();
            final int stopLogs = db.stopTimeLogDao().countAllSync();
            final int telemetry = db.tripTelemetryDao().countAllSync();
            final int pendingSuggestions = db.journeySuggestionDao().countPendingSync();

            String routeName = null;
            String currentStopName = null;
            String nextStopName = null;
            if (snapshot != null) {
                if (snapshot.routeId != null) {
                    RouteEntity route = db.routeDao().getRouteByIdSync(snapshot.routeId);
                    if (route != null) {
                        routeName = route.routeName;
                    }
                }
                if (snapshot.currentStopId != null) {
                    StopEntity stop = db.stopDao().getByIdSync(snapshot.currentStopId);
                    currentStopName = stop != null ? stop.stopName : snapshot.currentStopId;
                }
                if (snapshot.nextStopId != null) {
                    StopEntity stop = db.stopDao().getByIdSync(snapshot.nextStopId);
                    nextStopName = stop != null ? stop.stopName : snapshot.nextStopId;
                }
            }

            List<RouteEntity> eligibleRoutes = loadEligibleSimulationRoutes();

            final String gpsSection = buildGpsSection(
                    precise, approximate, locationEnabled, notification, autoDetection,
                    activityRecognition, backgroundLocation, snapshot);
            final String progressSection = buildProgressSection(
                    snapshot, routeName, currentStopName, nextStopName);
            final String databaseSection = buildDatabaseSection(
                    dbVersion, routesCount, stopsCount, busesCount, tripsCount,
                    syntheticTrips, suggestions, stopLogs, telemetry);
            final String detectionSection = buildDetectionSection(
                    detectionSession, lastEvaluation, pendingSuggestions);
            final String testStateSection = buildTestStateSection(
                    snapshot, recovery, devMode, verbose, baseRadius, sensitivity,
                    effectiveRadius, trafficAlerts, haltAlerts, detailedNotification);

            executors.mainThread().execute(() -> {
                if (binding == null || isFinishing() || isDestroyed()) {
                    return;
                }
                binding.tvGpsSection.setText(gpsSection);
                binding.tvProgressSection.setText(progressSection);
                binding.tvDatabaseSection.setText(databaseSection);
                binding.tvDetectionSection.setText(detectionSection);
                binding.tvTestStateSection.setText(testStateSection);
                updateSimulationRouteSpinner(eligibleRoutes);
            });
        });
    }

    @NonNull
    private List<RouteEntity> loadEligibleSimulationRoutes() {
        List<RouteEntity> routes = db.routeDao().getAllRoutesSync();
        if (routes == null || routes.isEmpty()) {
            return Collections.emptyList();
        }
        List<RouteEntity> eligible = new ArrayList<>();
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
                if (stop != null && stop.hasCoordinates) {
                    mappedStops++;
                }
            }
            if (mappedStops >= 2) {
                eligible.add(route);
            }
        }
        return eligible;
    }

    @NonNull
    private String buildGpsSection(
            boolean precise,
            boolean approximate,
            boolean locationEnabled,
            boolean notification,
            boolean autoDetection,
            boolean activityRecognition,
            boolean backgroundLocation,
            @Nullable TrackingSessionStore.LiveSnapshot snapshot) {
        String granted = getString(R.string.diagnostics_granted);
        String notGranted = getString(R.string.diagnostics_not_granted);
        String enabled = getString(R.string.diagnostics_enabled);
        String disabled = getString(R.string.diagnostics_disabled);
        String none = getString(R.string.diagnostics_none);
        String unavailable = getString(R.string.diagnostics_field_not_recorded);

        StringBuilder sb = new StringBuilder();
        appendLine(sb, R.string.diagnostics_field_precise_permission,
                precise ? granted : notGranted);
        appendLine(sb, R.string.diagnostics_field_approximate_permission,
                approximate ? granted : notGranted);
        appendLine(sb, R.string.diagnostics_field_location_services,
                locationEnabled ? enabled : disabled);
        appendLine(sb, R.string.diagnostics_field_notification_permission,
                notification ? granted : notGranted);
        appendLine(sb, R.string.diagnostics_field_auto_detection,
                autoDetection ? enabled : disabled);
        appendLine(sb, R.string.diagnostics_field_activity_permission,
                activityRecognition ? granted : notGranted);
        appendLine(sb, R.string.diagnostics_field_background_permission,
                backgroundLocation ? granted : notGranted);

        if (snapshot == null) {
            appendLine(sb, R.string.diagnostics_field_signal_state,
                    getString(R.string.diagnostics_no_active_session));
            appendLine(sb, R.string.diagnostics_field_gps_availability, unavailable);
            appendLine(sb, R.string.diagnostics_field_accuracy, unavailable);
            appendLine(sb, R.string.diagnostics_field_speed, unavailable);
            appendLine(sb, R.string.diagnostics_field_off_route, unavailable);
            appendLine(sb, R.string.diagnostics_field_simulated_feed, disabled);
            appendLine(sb, R.string.diagnostics_field_notice, none);
            return sb.toString().trim();
        }

        appendLine(sb, R.string.diagnostics_field_signal_state,
                snapshot.trackingQuality.name());
        appendLine(sb, R.string.diagnostics_field_gps_availability,
                snapshot.gpsAvailable ? enabled : disabled);
        String accuracy = Double.isFinite(snapshot.gpsAccuracyMeters)
                && snapshot.gpsAccuracyMeters > 0.0
                ? getString(R.string.diagnostics_field_accuracy_fmt, snapshot.gpsAccuracyMeters)
                : unavailable;
        appendLine(sb, R.string.diagnostics_field_accuracy, accuracy);
        appendLine(sb, R.string.diagnostics_field_speed,
                getString(R.string.diagnostics_field_speed_fmt, snapshot.speedKmh));
        appendLine(sb, R.string.diagnostics_field_off_route,
                snapshot.offRoute ? enabled : disabled);
        appendLine(sb, R.string.diagnostics_field_simulated_feed,
                snapshot.simulated ? enabled : disabled);
        String notice = snapshot.noticeMessage != null && !snapshot.noticeMessage.isEmpty()
                ? snapshot.noticeMessage : none;
        appendLine(sb, R.string.diagnostics_field_notice, notice);
        return sb.toString().trim();
    }

    @NonNull
    private String buildProgressSection(
            @Nullable TrackingSessionStore.LiveSnapshot snapshot,
            @Nullable String routeName,
            @Nullable String currentStopName,
            @Nullable String nextStopName) {
        String none = getString(R.string.diagnostics_none);
        String enabled = getString(R.string.diagnostics_enabled);
        String disabled = getString(R.string.diagnostics_disabled);
        String unavailable = getString(R.string.diagnostics_field_not_recorded);
        StringBuilder sb = new StringBuilder();
        if (snapshot == null) {
            appendLine(sb, R.string.diagnostics_field_route, none);
            appendLine(sb, R.string.diagnostics_field_trip_status, none);
            appendLine(sb, R.string.diagnostics_field_trip_state, none);
            appendLine(sb, R.string.diagnostics_field_trip_id, none);
            appendLine(sb, R.string.diagnostics_field_paused, none);
            appendLine(sb, R.string.diagnostics_field_progress, unavailable);
            appendLine(sb, R.string.diagnostics_field_remaining, unavailable);
            appendLine(sb, R.string.diagnostics_field_distance_next, unavailable);
            appendLine(sb, R.string.diagnostics_field_current_stop, none);
            appendLine(sb, R.string.diagnostics_field_next_stop, none);
            appendLine(sb, R.string.diagnostics_field_delay, unavailable);
            appendLine(sb, R.string.diagnostics_field_totals, unavailable);
            appendLine(sb, R.string.diagnostics_field_arrival_pending, none);
            return sb.toString().trim();
        }
        String routeValue;
        if (snapshot.routeId == null || snapshot.routeId.isEmpty()) {
            routeValue = none;
        } else if (routeName != null && !routeName.trim().isEmpty()) {
            routeValue = getString(R.string.diagnostics_route_fmt, routeName.trim(), snapshot.routeId);
        } else {
            routeValue = snapshot.routeId;
        }
        appendLine(sb, R.string.diagnostics_field_route, routeValue);
        appendLine(sb, R.string.diagnostics_field_trip_status, snapshot.journeyStatus.name());
        appendLine(sb, R.string.diagnostics_field_trip_state, snapshot.tripState.name());
        appendLine(sb, R.string.diagnostics_field_trip_id,
                snapshot.tripId > 0L ? String.valueOf(snapshot.tripId) : none);
        appendLine(sb, R.string.diagnostics_field_paused,
                snapshot.isPaused ? enabled : disabled);
        appendLine(sb, R.string.diagnostics_field_progress,
                getString(R.string.diagnostics_field_progress_fmt,
                        snapshot.progressFraction * 100.0,
                        snapshot.distanceAlongRouteKm));
        appendLine(sb, R.string.diagnostics_field_remaining,
                getString(R.string.diagnostics_field_distance_fmt,
                        snapshot.remainingDistanceMeters));
        String distNext = Double.isFinite(snapshot.distanceToNextStopMeters)
                && snapshot.distanceToNextStopMeters >= 0.0
                ? getString(R.string.diagnostics_field_distance_fmt,
                        snapshot.distanceToNextStopMeters)
                : unavailable;
        appendLine(sb, R.string.diagnostics_field_distance_next, distNext);
        appendLine(sb, R.string.diagnostics_field_current_stop,
                currentStopName != null && !currentStopName.trim().isEmpty()
                        ? currentStopName.trim() : none);
        appendLine(sb, R.string.diagnostics_field_next_stop,
                nextStopName != null && !nextStopName.trim().isEmpty()
                        ? nextStopName.trim() : none);
        appendLine(sb, R.string.diagnostics_field_delay,
                getString(R.string.diagnostics_field_delay_fmt, snapshot.accumulatedDelaySec));
        appendLine(sb, R.string.diagnostics_field_totals,
                getString(R.string.diagnostics_field_totals_fmt,
                        snapshot.movingSec, snapshot.dwellSec, snapshot.trafficSec,
                        snapshot.unexpectedHaltSec, snapshot.slowCongestionSec));
        appendLine(sb, R.string.diagnostics_field_arrival_pending,
                snapshot.arrivalConfirmationPending ? enabled : disabled);
        return sb.toString().trim();
    }

    @NonNull
    private String buildDatabaseSection(
            int dbVersion,
            int routes,
            int stops,
            int buses,
            int trips,
            int syntheticTrips,
            int suggestions,
            int stopLogs,
            int telemetry) {
        StringBuilder sb = new StringBuilder();
        appendLine(sb, R.string.diagnostics_field_db_version, String.valueOf(dbVersion));
        appendLine(sb, R.string.diagnostics_field_db_counts,
                getString(R.string.diagnostics_field_db_counts_fmt,
                        routes, stops, buses, trips, syntheticTrips,
                        suggestions, stopLogs, telemetry));
        return sb.toString().trim();
    }

    @NonNull
    private String buildDetectionSection(
            @Nullable JourneyDetectionSessionStore.Session session,
            @Nullable JourneyDetectionRepository.LastEvaluation lastEvaluation,
            int pendingSuggestions) {
        String none = getString(R.string.diagnostics_none);
        String enabled = getString(R.string.diagnostics_enabled);
        String disabled = getString(R.string.diagnostics_disabled);
        StringBuilder sb = new StringBuilder();
        if (session == null) {
            appendLine(sb, R.string.diagnostics_field_detection_session, none);
            appendLine(sb, R.string.diagnostics_field_detection_samples, "0");
        } else {
            appendLine(sb, R.string.diagnostics_field_detection_session,
                    getString(R.string.diagnostics_detection_session_fmt,
                            formatClock(session.startedAtMillis),
                            session.samples != null ? session.samples.size() : 0,
                            session.walkingMillis / 1000L,
                            session.stillDetected ? enabled : disabled));
            appendLine(sb, R.string.diagnostics_field_detection_samples,
                    String.valueOf(session.samples != null ? session.samples.size() : 0));
        }
        if (lastEvaluation == null) {
            appendLine(sb, R.string.diagnostics_field_detection_last,
                    getString(R.string.diagnostics_no_evaluation));
        } else {
            String outcome = lastEvaluation.accepted
                    ? getString(R.string.diagnostics_accepted)
                    : getString(R.string.diagnostics_rejected);
            String route = lastEvaluation.routeId != null ? lastEvaluation.routeId : none;
            appendLine(sb, R.string.diagnostics_field_detection_last,
                    getString(R.string.diagnostics_field_detection_last_fmt,
                            outcome,
                            lastEvaluation.reason,
                            getString(R.string.diagnostics_confidence_fmt,
                                    lastEvaluation.confidence),
                            route,
                            lastEvaluation.sampleCount,
                            lastEvaluation.inVehicleDurationMillis / 1000L));
        }
        appendLine(sb, R.string.diagnostics_field_pending_suggestions,
                String.valueOf(pendingSuggestions));
        return sb.toString().trim();
    }

    @NonNull
    private String buildTestStateSection(
            @Nullable TrackingSessionStore.LiveSnapshot snapshot,
            @Nullable TrackingRecoveryStore.RecoveryState recovery,
            boolean devMode,
            boolean verbose,
            int baseRadius,
            @NonNull String sensitivity,
            int effectiveRadius,
            boolean trafficAlerts,
            boolean haltAlerts,
            boolean detailedNotification) {
        String none = getString(R.string.diagnostics_none);
        String enabled = getString(R.string.diagnostics_enabled);
        String disabled = getString(R.string.diagnostics_disabled);
        StringBuilder sb = new StringBuilder();
        String liveSession;
        if (snapshot == null) {
            liveSession = getString(R.string.diagnostics_no_active_session);
        } else if (!snapshot.finalized
                && snapshot.journeyStatus != null
                && snapshot.journeyStatus.isRecoverable()) {
            liveSession = getString(R.string.diagnostics_active_session_fmt,
                    snapshot.journeyStatus.name(),
                    snapshot.tripId,
                    snapshot.tripState.name(),
                    snapshot.simulated ? enabled : disabled);
        } else {
            liveSession = getString(R.string.diagnostics_finalized_snapshot_fmt,
                    snapshot.journeyStatus != null
                            ? snapshot.journeyStatus.name()
                            : JourneyStatus.INTERRUPTED.name(),
                    snapshot.finalized ? enabled : disabled);
        }
        appendLine(sb, R.string.diagnostics_field_live_session, liveSession);
        appendLine(sb, R.string.diagnostics_field_finalized,
                snapshot == null ? none : (snapshot.finalized ? enabled : disabled));
        if (recovery == null) {
            appendLine(sb, R.string.diagnostics_field_recovery, none);
        } else {
            String notice = recovery.noticeMessage != null && !recovery.noticeMessage.isEmpty()
                    ? recovery.noticeMessage : none;
            appendLine(sb, R.string.diagnostics_field_recovery,
                    getString(R.string.diagnostics_field_recovery_fmt,
                            recovery.tripId,
                            recovery.getEffectiveStatus().name(),
                            notice));
        }
        appendLine(sb, R.string.diagnostics_field_dev_options,
                getString(R.string.diagnostics_field_dev_options_fmt,
                        devMode ? enabled : disabled,
                        verbose ? enabled : disabled));
        appendLine(sb, R.string.diagnostics_field_prefs,
                getString(R.string.diagnostics_field_prefs_fmt,
                        baseRadius,
                        sensitivity,
                        effectiveRadius,
                        trafficAlerts ? enabled : disabled,
                        haltAlerts ? enabled : disabled,
                        detailedNotification ? enabled : disabled));
        return sb.toString().trim();
    }

    private void appendLine(@NonNull StringBuilder sb, int labelRes, @NonNull String value) {
        if (sb.length() > 0) {
            sb.append('\n');
        }
        sb.append(getString(R.string.diagnostics_line_fmt, getString(labelRes), value));
    }

    @NonNull
    private String formatClock(long timestampMillis) {
        if (timestampMillis <= 0L) {
            return getString(R.string.diagnostics_none);
        }
        return DateTimeFormatter.ofPattern("HH:mm:ss")
                .format(Instant.ofEpochMilli(timestampMillis).atZone(ZoneId.systemDefault()));
    }

    private void updateSimulationRouteSpinner(@NonNull List<RouteEntity> routes) {
        if (binding == null) {
            return;
        }
        String previousRouteId = selectedSimulationRouteId();
        simulationRoutes.clear();
        simulationRoutes.addAll(routes);
        List<String> labels = new ArrayList<>(routes.size());
        for (RouteEntity route : routes) {
            String name = route.routeName != null && !route.routeName.trim().isEmpty()
                    ? route.routeName.trim() : route.routeId;
            labels.add(name);
        }
        ArrayAdapter<String> adapter = new ArrayAdapter<>(
                this, android.R.layout.simple_spinner_item, labels);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        binding.spinnerSimRoute.setAdapter(adapter);
        if (previousRouteId != null) {
            for (int i = 0; i < simulationRoutes.size(); i++) {
                if (previousRouteId.equals(simulationRoutes.get(i).routeId)) {
                    binding.spinnerSimRoute.setSelection(i);
                    break;
                }
            }
        }
    }

    @Nullable
    private String selectedSimulationRouteId() {
        if (binding == null) {
            return null;
        }
        int position = binding.spinnerSimRoute.getSelectedItemPosition();
        if (position < 0 || position >= simulationRoutes.size()) {
            return null;
        }
        return simulationRoutes.get(position).routeId;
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
        return simulationRoutes.get(position);
    }

    private boolean hasActiveSession() {
        TrackingSessionStore.LiveSnapshot snapshot = TrackingSessionStore.getCurrentSnapshot();
        return snapshot != null
                && !snapshot.finalized
                && snapshot.journeyStatus != null
                && snapshot.journeyStatus.isRecoverable();
    }

    private void startSimulatedTrip() {
        RouteEntity route = selectedSimulationRoute();
        if (route == null) {
            Snackbar.make(binding.getRoot(), R.string.diagnostics_no_routes_for_simulation,
                    Snackbar.LENGTH_LONG).show();
            return;
        }
        if (!PermissionHelper.hasPreciseLocationPermission(this)) {
            Snackbar.make(binding.getRoot(), R.string.diagnostics_needs_precise_location,
                    Snackbar.LENGTH_LONG).show();
            return;
        }
        if (hasActiveSession()) {
            Snackbar.make(binding.getRoot(), R.string.diagnostics_session_already_active,
                    Snackbar.LENGTH_LONG).show();
            return;
        }
        Intent intent = LiveTrackingService.buildSimulationIntent(
                this, route.routeId, ServiceClass.ORD, Operator.KSRTC, null);
        try {
            ContextCompat.startForegroundService(this, intent);
        } catch (RuntimeException e) {
            Snackbar.make(binding.getRoot(), R.string.diagnostics_no_routes_for_simulation,
                    Snackbar.LENGTH_LONG).show();
            return;
        }
        String name = route.routeName != null && !route.routeName.trim().isEmpty()
                ? route.routeName.trim() : route.routeId;
        Snackbar.make(binding.getRoot(),
                getString(R.string.diagnostics_simulation_started_fmt, name),
                Snackbar.LENGTH_LONG).show();
        binding.getRoot().postDelayed(this::refreshState, 1000L);
    }

    private void stopActiveTrip() {
        if (!hasActiveSession()) {
            Snackbar.make(binding.getRoot(), R.string.diagnostics_no_active_session,
                    Snackbar.LENGTH_SHORT).show();
            return;
        }
        try {
            startService(LiveTrackingService.buildStopIntent(this));
            Snackbar.make(binding.getRoot(), R.string.diagnostics_simulation_stop_requested,
                    Snackbar.LENGTH_SHORT).show();
            binding.getRoot().postDelayed(this::refreshState, 700L);
        } catch (RuntimeException ignored) {
            Snackbar.make(binding.getRoot(), R.string.diagnostics_no_active_session,
                    Snackbar.LENGTH_SHORT).show();
        }
    }

    private void confirmDeleteSyntheticTrips() {
        if (hasActiveSession()) {
            Snackbar.make(binding.getRoot(), R.string.diagnostics_session_already_active,
                    Snackbar.LENGTH_LONG).show();
            return;
        }
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.diagnostics_delete_synthetic_title)
                .setMessage(R.string.diagnostics_delete_synthetic_body)
                .setPositiveButton(R.string.diagnostics_delete_confirm,
                        (dialog, which) -> deleteSyntheticTrips())
                .setNegativeButton(R.string.manual_stop_cancel, null)
                .show();
    }

    private void deleteSyntheticTrips() {
        executors.diskIO().execute(() -> {
            int deleted = db.tripDao().countSyntheticDebugTripsSync();
            db.tripDao().deleteSyntheticDebugTrips();
            final int count = deleted;
            executors.mainThread().execute(() -> {
                if (binding != null && !isFinishing() && !isDestroyed()) {
                    Snackbar.make(binding.getRoot(),
                            getString(R.string.diagnostics_synthetic_deleted_fmt, count),
                            Snackbar.LENGTH_SHORT).show();
                    refreshState();
                }
            });
        });
    }
}
