package com.titandev.runtime;

import android.content.Intent;
import android.os.Bundle;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.splashscreen.SplashScreen;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.fragment.app.Fragment;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.titandev.runtime.data.local.AppDatabase;
import com.titandev.runtime.data.local.AppPreferences;
import com.titandev.runtime.data.local.entity.TripEntity;
import com.titandev.runtime.databinding.ActivityMainBinding;
import com.titandev.runtime.domain.JourneyStatus;
import com.titandev.runtime.permission.OemGuidanceProfile;
import com.titandev.runtime.permission.PermissionHelper;
import com.titandev.runtime.permission.SettingsGuidance;
import com.titandev.runtime.permission.SettingsHandoffLauncher;
import com.titandev.runtime.permission.SettingsHandoffTarget;
import com.titandev.runtime.tracking.LiveTrackingService;
import com.titandev.runtime.tracking.TrackingRecoveryPolicy;
import com.titandev.runtime.tracking.TrackingRecoveryStore;
import com.titandev.runtime.tracking.TrackingSessionStore;
import com.titandev.runtime.ui.corridor.AddCorridorActivity;
import com.titandev.runtime.ui.history.HistoryFragment;
import com.titandev.runtime.ui.home.HomeFragment;
import com.titandev.runtime.ui.routes.RoutesFragment;
import com.titandev.runtime.ui.timeline.TimelineActivity;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class MainActivity extends AppCompatActivity {

    private ActivityMainBinding binding;
    private AppPreferences prefs;
    @Nullable
    private PermissionHelper permissionHelper;
    @Nullable
    private RecoveryCandidate pendingResumeCandidate;
    @Nullable
    private RecoveryCandidate awaitingSettingsCandidate;
    private boolean awaitingRecoverySettings = false;
    private boolean recoveryDialogActive = false;
    private boolean recoveryCheckInFlight = false;
    private int recoveryResolutionInFlight = 0;

    private static final class RecoveryCandidate {
        final long tripId;
        @Nullable
        final String routeId;
        @Nullable
        final String routeTitle;
        @NonNull
        final TrackingRecoveryStore.RecoveryState snapshot;
        final boolean fromStore;

        RecoveryCandidate(
                long tripId,
                @Nullable String routeId,
                @Nullable String routeTitle,
                @NonNull TrackingRecoveryStore.RecoveryState snapshot,
                boolean fromStore) {
            this.tripId = tripId;
            this.routeId = routeId;
            this.routeTitle = routeTitle;
            this.snapshot = snapshot;
            this.fromStore = fromStore;
        }
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        SplashScreen.installSplashScreen(this);
        super.onCreate(savedInstanceState);
        WindowCompat.enableEdgeToEdge(getWindow());

        binding = ActivityMainBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        prefs = new AppPreferences(this);
        permissionHelper = new PermissionHelper(this, new PermissionHelper.Callback() {
            @Override
            public void onPermissionsReady() {
                RecoveryCandidate candidate = consumePendingResumeCandidate();
                if (candidate != null) {
                    launchRecoveryResume(candidate);
                }
            }

            @Override
            public void onForegroundLocationDenied(boolean permanentlyDenied) {
                RecoveryCandidate candidate = consumePendingResumeCandidate();
                if (candidate == null) {
                    return;
                }
                if (permanentlyDenied) {
                    showRecoverySettingsGuidance(
                            candidate, SettingsHandoffTarget.FOREGROUND_LOCATION);
                    return;
                }
                handleRecoveryResumeBlocked(
                        candidate,
                        getString(R.string.recovery_resume_unavailable_title),
                        getString(R.string.recovery_resume_permission_body));
            }

            @Override
            public void onPreciseLocationRequired(boolean canAskAgain) {
                RecoveryCandidate candidate = consumePendingResumeCandidate();
                if (candidate == null) {
                    return;
                }
                if (!canAskAgain) {
                    showRecoverySettingsGuidance(
                            candidate, SettingsHandoffTarget.FOREGROUND_LOCATION);
                    return;
                }
                handleRecoveryResumeBlocked(
                        candidate,
                        getString(R.string.permission_precise_location_title),
                        getString(R.string.recovery_resume_permission_body));
            }

            @Override
            public void onLocationServicesDisabled() {
                RecoveryCandidate candidate = consumePendingResumeCandidate();
                if (candidate == null) {
                    return;
                }
                showRecoverySettingsGuidance(
                        candidate, SettingsHandoffTarget.LOCATION_SERVICES);
            }

            @Override
            public void onNotificationDenied() {
                // Tracking still proceeds; the ongoing notification may be hidden.
            }
        });
        TrackingSessionStore.getLiveSnapshot().observe(this, snapshot -> {
            if (snapshot == null || !snapshot.finalized
                    || snapshot.journeyStatus != JourneyStatus.INTERRUPTED
                    || snapshot.noticeMessage == null
                    || snapshot.noticeMessage.trim().isEmpty()) {
                return;
            }
            if (!prefs.isOnboardingComplete()) {
                return;
            }
            checkPendingRecovery();
        });

        ViewCompat.setOnApplyWindowInsetsListener(binding.fragmentContainer, (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, 0);
            return insets;
        });

        ViewCompat.setOnApplyWindowInsetsListener(binding.bottomNav, (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(systemBars.left, 0, systemBars.right, systemBars.bottom);
            return insets;
        });

        binding.bottomNav.setOnItemSelectedListener(item -> {
            int id = item.getItemId();
            if (id == R.id.nav_home) {
                switchFragment(new HomeFragment());
                return true;
            } else if (id == R.id.nav_history) {
                switchFragment(new HistoryFragment());
                return true;
            } else if (id == R.id.nav_add_route) {
                switchFragment(new RoutesFragment());
                return true;
            }
            return false;
        });

        if (savedInstanceState == null) {
            binding.bottomNav.setSelectedItemId(R.id.nav_home);
        }

        if (!prefs.isOnboardingComplete()) {
            showOnboardingDialog();
        } else {
            checkPendingRecovery();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (!awaitingRecoverySettings) {
            return;
        }
        awaitingRecoverySettings = false;
        RecoveryCandidate candidate = awaitingSettingsCandidate;
        awaitingSettingsCandidate = null;
        if (candidate == null || isFinishing() || isDestroyed()) {
            return;
        }
        // Re-check real device state before offering resume again; never assume settings changed.
        if (!PermissionHelper.hasPreciseLocationPermission(this)
                || !PermissionHelper.isLocationEnabled(this)) {
            handleRecoveryResumeBlocked(
                    candidate,
                    getString(R.string.recovery_resume_unavailable_title),
                    getString(R.string.recovery_resume_permission_body));
            return;
        }
        checkPendingRecovery();
    }

    public void showHistoryTab() {
        if (binding != null) {
            binding.bottomNav.setSelectedItemId(R.id.nav_history);
        }
    }

    private void switchFragment(Fragment fragment) {
        getSupportFragmentManager()
                .beginTransaction()
                .replace(R.id.fragment_container, fragment)
                .commit();
    }

    private void showOnboardingDialog() {
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.onboarding_title)
                .setMessage(R.string.onboarding_body)
                .setCancelable(false)
                .setPositiveButton(R.string.onboarding_cta, (dialog, which) -> {
                    prefs.setOnboardingComplete(true);
                    checkPendingRecovery();
                })
                .show();
    }

    /**
     * Restores re-attachment for a live service session via {@link TrackingSessionStore};
     * otherwise presents a clear decision for each unfinished persisted recovery state.
     */
    private void checkPendingRecovery() {
        if (recoveryDialogActive || recoveryCheckInFlight || recoveryResolutionInFlight > 0
                || isFinishing() || isDestroyed()) {
            return;
        }
        if (!prefs.isOnboardingComplete()) {
            return;
        }
        TrackingSessionStore.LiveSnapshot current = TrackingSessionStore.getCurrentSnapshot();
        if (isLiveSessionActive(current)) {
            return;
        }
        TrackingRecoveryStore.LoadResult load =
                TrackingRecoveryStore.loadPendingRecoveries(this);
        final boolean corruptData = load.hadCorruptData;
        final List<TrackingRecoveryStore.RecoveryState> storedStates =
                new ArrayList<>(load.pendingStates);
        RunTimeApplication app = (RunTimeApplication) getApplication();
        AppDatabase db = app.getDatabase();
        recoveryCheckInFlight = true;
        app.getExecutors().diskIO().execute(() -> {
            List<RecoveryCandidate> candidates = new ArrayList<>();
            Set<Long> seenTripIds = new HashSet<>();
            for (TrackingRecoveryStore.RecoveryState state : storedStates) {
                if (state == null || state.tripId <= 0L || !seenTripIds.add(state.tripId)) {
                    continue;
                }
                String routeId = trimToNull(state.routeId);
                TripEntity trip = null;
                try {
                    trip = db.tripDao().getByIdSync(state.tripId);
                } catch (RuntimeException ignored) {
                    // A failed lookup leaves the candidate visible with its saved route id.
                }
                if (routeId == null && trip != null) {
                    routeId = trimToNull(trip.routeId);
                }
                candidates.add(new RecoveryCandidate(
                        state.tripId,
                        routeId,
                        routeTitleFor(db, routeId),
                        state,
                        true));
            }
            // Fallback for an abrupt kill between trip insertion and recovery-state persistence.
            try {
                List<TripEntity> recoverableTrips = db.tripDao().getRecoverableTripsSync();
                if (recoverableTrips != null) {
                    for (TripEntity trip : recoverableTrips) {
                        if (trip == null || trip.tripId <= 0L
                                || !seenTripIds.add(trip.tripId)) {
                            continue;
                        }
                        TrackingRecoveryStore.RecoveryState state =
                                new TrackingRecoveryStore.RecoveryState();
                        state.tripId = trip.tripId;
                        state.routeId = trip.routeId;
                        state.serviceClass = trip.serviceClass != null
                                ? trip.serviceClass.name() : null;
                        state.operator = trip.operator != null
                                ? trip.operator.name() : null;
                        state.busId = trip.busId;
                        state.journeyStatus = JourneyStatus.INTERRUPTED.name();
                        state.liveJourneyStatus = trip.getEffectiveStatus().isRecoverable()
                                ? trip.getEffectiveStatus().name() : null;
                        state.requestedAtMillis = trip.requestedAtMillis;
                        state.paused = trip.getEffectiveStatus() == JourneyStatus.PAUSED;
                        candidates.add(new RecoveryCandidate(
                                trip.tripId,
                                trimToNull(trip.routeId),
                                routeTitleFor(db, trip.routeId),
                                state,
                                false));
                    }
                }
            } catch (RuntimeException ignored) {
                // DB fallback is best-effort; stored snapshots still remain available.
            }
            app.getExecutors().mainThread().execute(() -> {
                recoveryCheckInFlight = false;
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                if (isLiveSessionActive(TrackingSessionStore.getCurrentSnapshot())) {
                    return;
                }
                if (corruptData) {
                    showCorruptRecoveryDialog(candidates);
                } else if (!candidates.isEmpty()) {
                    presentRecoveryCandidates(candidates);
                }
            });
        });
    }

    @Nullable
    private static String trimToNull(@Nullable String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    @Nullable
    private static String routeTitleFor(@NonNull AppDatabase db, @Nullable String routeId) {
        if (routeId == null || routeId.trim().isEmpty()) {
            return null;
        }
        try {
            com.titandev.runtime.data.local.entity.RouteEntity route =
                    db.routeDao().getRouteByIdSync(routeId.trim());
            if (route == null || route.routeName == null) {
                return null;
            }
            String title = route.routeName.trim();
            return title.isEmpty() ? null : title;
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    private boolean isLiveSessionActive(@Nullable TrackingSessionStore.LiveSnapshot snapshot) {
        return snapshot != null
                && !snapshot.finalized
                && snapshot.journeyStatus != null
                && snapshot.journeyStatus.isRecoverable();
    }

    private void showCorruptRecoveryDialog(@NonNull List<RecoveryCandidate> candidates) {
        if (isFinishing() || isDestroyed()) {
            return;
        }
        recoveryDialogActive = true;
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.recovery_corrupt_title)
                .setMessage(R.string.recovery_corrupt_body)
                .setCancelable(false)
                .setPositiveButton(android.R.string.ok, null)
                .setOnDismissListener(dialog -> {
                    if (isFinishing() || isDestroyed()) {
                        recoveryDialogActive = false;
                        return;
                    }
                    if (!candidates.isEmpty()) {
                        presentRecoveryCandidates(candidates);
                    } else {
                        recoveryDialogActive = false;
                    }
                })
                .show();
    }

    private void presentRecoveryCandidates(@NonNull List<RecoveryCandidate> candidates) {
        if (candidates.isEmpty() || isFinishing() || isDestroyed()) {
            recoveryDialogActive = false;
            return;
        }
        if (candidates.size() == 1) {
            showRecoveryDialog(candidates.get(0));
            return;
        }
        String[] labels = new String[candidates.size()];
        for (int i = 0; i < candidates.size(); i++) {
            labels[i] = candidateLabel(candidates.get(i));
        }
        final RecoveryCandidate[] selected = new RecoveryCandidate[1];
        recoveryDialogActive = true;
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.recovery_multiple_title)
                .setItems(labels, (dialog, which) -> {
                    if (which >= 0 && which < candidates.size()) {
                        selected[0] = candidates.get(which);
                    }
                })
                .setNegativeButton(android.R.string.cancel, null)
                .setCancelable(false)
                .setOnDismissListener(dialog -> {
                    RecoveryCandidate chosen = selected[0];
                    if (chosen != null && !isFinishing() && !isDestroyed()) {
                        showRecoveryDialog(chosen);
                    } else {
                        recoveryDialogActive = false;
                    }
                })
                .show();
    }

    @NonNull
    private String candidateLabel(@NonNull RecoveryCandidate candidate) {
        String routeLabel = candidate.routeTitle != null
                ? candidate.routeTitle.trim()
                : (candidate.routeId != null
                ? candidate.routeId.trim()
                : getString(R.string.recovery_unknown_route));
        if (routeLabel.isEmpty()) {
            routeLabel = getString(R.string.recovery_unknown_route);
        }
        return getString(R.string.recovery_candidate_fmt, candidate.tripId, routeLabel);
    }

    private void showRecoveryDialog(@NonNull RecoveryCandidate candidate) {
        if (isFinishing() || isDestroyed()) {
            recoveryDialogActive = false;
            return;
        }
        recoveryDialogActive = true;
        String body = candidateLabel(candidate)
                + "\n\n"
                + getString(R.string.recovery_pending_message);
        final int[] choice = new int[]{0};
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.recovery_pending_title)
                .setMessage(body)
                .setCancelable(false)
                .setPositiveButton(R.string.recovery_resume_tracking,
                        (dialog, which) -> choice[0] = 1)
                .setNeutralButton(R.string.recovery_keep_interrupted,
                        (dialog, which) -> choice[0] = 2)
                .setNegativeButton(R.string.recovery_discard,
                        (dialog, which) -> choice[0] = 3)
                .setOnDismissListener(dialog -> {
                    recoveryDialogActive = false;
                    if (isFinishing() || isDestroyed()) {
                        return;
                    }
                    if (choice[0] == 1) {
                        beginRecoveryResume(candidate);
                    } else if (choice[0] == 2) {
                        resolvePendingRecovery(candidate, JourneyStatus.INTERRUPTED);
                    } else if (choice[0] == 3) {
                        resolvePendingRecovery(candidate, JourneyStatus.CANCELLED);
                    }
                })
                .show();
    }

    private void beginRecoveryResume(@NonNull RecoveryCandidate candidate) {
        if (isFinishing() || isDestroyed() || !prefs.isOnboardingComplete()) {
            return;
        }
        if (isLiveSessionActive(TrackingSessionStore.getCurrentSnapshot())) {
            handleRecoveryResumeBlocked(
                    candidate,
                    getString(R.string.recovery_resume_unavailable_title),
                    getString(R.string.recovery_resume_active_session));
            return;
        }
        if (permissionHelper == null || permissionHelper.isFlowActive()) {
            handleRecoveryResumeBlocked(
                    candidate,
                    getString(R.string.recovery_resume_unavailable_title),
                    getString(R.string.recovery_resume_launch_failed));
            return;
        }
        pendingResumeCandidate = candidate;
        permissionHelper.requestTrackingPermissions();
    }

    @Nullable
    private RecoveryCandidate consumePendingResumeCandidate() {
        RecoveryCandidate candidate = pendingResumeCandidate;
        pendingResumeCandidate = null;
        return candidate;
    }

    private void launchRecoveryResume(@NonNull RecoveryCandidate candidate) {
        if (isFinishing() || isDestroyed() || !prefs.isOnboardingComplete()) {
            return;
        }
        if (!PermissionHelper.hasPreciseLocationPermission(this)
                || !PermissionHelper.isLocationEnabled(this)) {
            handleRecoveryResumeBlocked(
                    candidate,
                    getString(R.string.recovery_resume_unavailable_title),
                    getString(R.string.recovery_resume_permission_body));
            return;
        }
        if (isLiveSessionActive(TrackingSessionStore.getCurrentSnapshot())) {
            handleRecoveryResumeBlocked(
                    candidate,
                    getString(R.string.recovery_resume_unavailable_title),
                    getString(R.string.recovery_resume_active_session));
            return;
        }
        try {
            Intent intent = LiveTrackingService.buildResumeRecoveryIntent(
                    this, candidate.tripId);
            ContextCompat.startForegroundService(this, intent);
        } catch (RuntimeException e) {
            handleRecoveryResumeBlocked(
                    candidate,
                    getString(R.string.recovery_resume_unavailable_title),
                    getString(R.string.recovery_resume_launch_failed));
        }
    }

    private void showRecoverySettingsGuidance(
            @NonNull RecoveryCandidate candidate,
            @NonNull SettingsHandoffTarget target) {
        if (isFinishing() || isDestroyed() || recoveryDialogActive) {
            return;
        }
        recoveryDialogActive = true;
        OemGuidanceProfile profile = SettingsGuidance.profile();
        int recoveryBodyRes = target == SettingsHandoffTarget.LOCATION_SERVICES
                ? R.string.recovery_resume_location_services_body
                : R.string.recovery_resume_permission_body;
        String body = candidateLabel(candidate)
                + "\n\n"
                + getString(SettingsGuidance.bodyRes(profile, target))
                + "\n\n"
                + getString(recoveryBodyRes);
        new MaterialAlertDialogBuilder(this)
                .setTitle(SettingsGuidance.titleRes(profile, target))
                .setMessage(body)
                .setPositiveButton(SettingsGuidance.positiveButtonRes(profile),
                        (dialog, which) -> {
                            if (SettingsHandoffLauncher.launch(this, target)) {
                                awaitingRecoverySettings = true;
                                awaitingSettingsCandidate = candidate;
                            }
                        })
                .setNegativeButton(R.string.permission_not_now, null)
                .setOnDismissListener(dialog -> {
                    recoveryDialogActive = false;
                    if (!awaitingRecoverySettings && !isFinishing() && !isDestroyed()) {
                        checkPendingRecovery();
                    }
                })
                .show();
    }

    private void handleRecoveryResumeBlocked(
            @NonNull RecoveryCandidate candidate,
            @NonNull String title,
            @NonNull String body) {
        if (isFinishing() || isDestroyed()) {
            return;
        }
        if (recoveryDialogActive) {
            return;
        }
        recoveryDialogActive = true;
        new MaterialAlertDialogBuilder(this)
                .setTitle(title)
                .setMessage(body)
                .setCancelable(false)
                .setPositiveButton(android.R.string.ok, null)
                .setOnDismissListener(dialog -> {
                    recoveryDialogActive = false;
                    if (!isFinishing() && !isDestroyed()) {
                        checkPendingRecovery();
                    }
                })
                .show();
    }

    private void resolvePendingRecovery(
            @NonNull RecoveryCandidate candidate,
            @NonNull JourneyStatus targetStatus) {
        final long selectedTripId = candidate.tripId;
        if (selectedTripId <= 0L) {
            return;
        }
        recoveryResolutionInFlight++;
        RunTimeApplication app = (RunTimeApplication) getApplication();
        AppDatabase db = app.getDatabase();
        app.getExecutors().diskIO().execute(() -> {
            try {
                TripEntity trip = db.tripDao().getByIdSync(selectedTripId);
                if (trip != null && TrackingRecoveryPolicy.applyResolution(trip, targetStatus)) {
                    db.tripDao().update(trip);
                }
            } catch (RuntimeException ignored) {
                // Keep unrelated data intact if the trip row cannot be updated.
            }
            // Only this candidate's recovery entry is removed; other pending trips stay.
            TrackingRecoveryStore.clear(getApplicationContext(), selectedTripId);
            app.getExecutors().mainThread().execute(() -> {
                recoveryResolutionInFlight = Math.max(0, recoveryResolutionInFlight - 1);
                if (!isFinishing() && !isDestroyed()) {
                    checkPendingRecovery();
                }
            });
        });
    }
}
