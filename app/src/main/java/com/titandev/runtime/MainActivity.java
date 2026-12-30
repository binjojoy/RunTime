package com.titandev.runtime;

import android.app.Dialog;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.os.Bundle;
import java.text.DateFormat;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.DrawableRes;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.splashscreen.SplashScreen;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.fragment.app.Fragment;

import com.google.android.material.snackbar.Snackbar;
import com.titandev.runtime.data.local.AppDatabase;
import com.titandev.runtime.data.local.AppPreferences;
import com.titandev.runtime.data.local.entity.TripEntity;
import com.titandev.runtime.databinding.ActivityMainBinding;
import com.titandev.runtime.databinding.DialogRecoveryMultiBinding;
import com.titandev.runtime.databinding.ItemRecoveryCandidateBinding;
import com.titandev.runtime.databinding.ViewBottomNavBinding;
import com.titandev.runtime.domain.JourneyStatus;
import com.titandev.runtime.permission.OemGuidanceProfile;
import com.titandev.runtime.permission.PermissionEducationSheet;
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
import com.titandev.runtime.ui.onboarding.WelcomeActivity;
import com.titandev.runtime.ui.routes.RoutesFragment;
import com.titandev.runtime.ui.timeline.TimelineActivity;
import com.titandev.runtime.ui.widget.RunTimeConfirmDialog;
import com.titandev.runtime.ui.widget.RunTimeSheetDialog;

import java.util.ArrayList;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class MainActivity extends AppCompatActivity {

    public static final String EXTRA_SELECTED_TAB = "main_selected_tab";

    private static final String STATE_SELECTED_TAB = "selected_tab";

    private ActivityMainBinding binding;
    private int selectedTabId = R.id.nav_home;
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
        final boolean tripAvailable;
        final boolean routeAvailable;

        RecoveryCandidate(
                long tripId,
                @Nullable String routeId,
                @Nullable String routeTitle,
                @NonNull TrackingRecoveryStore.RecoveryState snapshot,
                boolean fromStore,
                boolean tripAvailable,
                boolean routeAvailable) {
            this.tripId = tripId;
            this.routeId = routeId;
            this.routeTitle = routeTitle;
            this.snapshot = snapshot;
            this.fromStore = fromStore;
            this.tripAvailable = tripAvailable;
            this.routeAvailable = routeAvailable;
        }
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        SplashScreen.installSplashScreen(this);
        super.onCreate(savedInstanceState);
        prefs = new AppPreferences(this);
        if (!prefs.isOnboardingComplete()) {
            // Native splash hands off directly to the first-run walkthrough; no timed delay.
            startActivity(new Intent(this, WelcomeActivity.class));
            finish();
            return;
        }
        WindowCompat.enableEdgeToEdge(getWindow());

        binding = ActivityMainBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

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
                            candidate, SettingsHandoffTarget.FOREGROUND_LOCATION,
                            R.string.recovery_status_permission_missing,
                            R.string.recovery_permission_missing_title,
                            R.string.recovery_permission_missing_body,
                            R.string.recovery_permission_missing_note);
                    return;
                }
                showRecoveryRetryPermissionSheet(
                        candidate,
                        R.string.recovery_status_permission_missing,
                        R.string.recovery_permission_missing_title,
                        R.string.recovery_permission_missing_body,
                        R.string.recovery_permission_missing_note);
            }

            @Override
            public void onPreciseLocationRequired(boolean canAskAgain) {
                RecoveryCandidate candidate = consumePendingResumeCandidate();
                if (candidate == null) {
                    return;
                }
                if (!canAskAgain) {
                    showRecoverySettingsGuidance(
                            candidate, SettingsHandoffTarget.FOREGROUND_LOCATION,
                            R.string.recovery_status_precise_only,
                            R.string.recovery_precise_title,
                            R.string.recovery_precise_body,
                            R.string.recovery_precise_note);
                    return;
                }
                showRecoveryRetryPermissionSheet(
                        candidate,
                        R.string.recovery_status_precise_only,
                        R.string.recovery_precise_title,
                        R.string.recovery_precise_body,
                        R.string.recovery_precise_note);
            }

            @Override
            public void onLocationServicesDisabled() {
                RecoveryCandidate candidate = consumePendingResumeCandidate();
                if (candidate == null) {
                    return;
                }
                showRecoverySettingsGuidance(
                        candidate, SettingsHandoffTarget.LOCATION_SERVICES,
                        R.string.recovery_status_location_off,
                        R.string.recovery_gps_off_title,
                        R.string.recovery_gps_off_body,
                        R.string.recovery_gps_off_note);
            }

            @Override
            public void onNotificationDenied() {
                // Non-blocking: recovery may proceed without the ongoing notification shade.
                if (!isFinishing() && !isDestroyed()) {
                    Snackbar.make(binding.getRoot(),
                            R.string.recovery_notif_off_body, Snackbar.LENGTH_LONG).show();
                }
            }

            @Override
            public void onNotificationPermissionRequired() {
                if (isFinishing() || isDestroyed()) {
                    if (permissionHelper != null) {
                        permissionHelper.skipNotificationPermission();
                    }
                    return;
                }
                PermissionEducationSheet.show(
                        MainActivity.this,
                        PermissionEducationSheet.State.NOTIFICATION,
                        () -> {
                            if (permissionHelper != null) {
                                permissionHelper.continueNotificationPermission();
                            }
                        },
                        () -> {
                            if (permissionHelper != null) {
                                permissionHelper.skipNotificationPermission();
                            }
                        },
                        () -> {
                            if (permissionHelper != null) {
                                permissionHelper.skipNotificationPermission();
                            }
                        });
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

        final ViewBottomNavBinding nav = binding.bottomNav;
        final int navBaseLeft = nav.bottomNavItems.getPaddingLeft();
        final int navBaseTop = nav.bottomNavItems.getPaddingTop();
        final int navBaseRight = nav.bottomNavItems.getPaddingRight();
        final int navBaseBottom = nav.bottomNavItems.getPaddingBottom();
        ViewCompat.setOnApplyWindowInsetsListener(nav.getRoot(), (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            nav.bottomNavItems.setPadding(
                    navBaseLeft + systemBars.left,
                    navBaseTop,
                    navBaseRight + systemBars.right,
                    navBaseBottom + systemBars.bottom);
            return insets;
        });

        nav.navHome.setOnClickListener(v -> selectTab(R.id.nav_home, true));
        nav.navHistory.setOnClickListener(v -> selectTab(R.id.nav_history, true));
        nav.navRoutes.setOnClickListener(v -> selectTab(R.id.nav_routes, true));

        if (savedInstanceState != null) {
            selectedTabId = savedInstanceState.getInt(STATE_SELECTED_TAB, R.id.nav_home);
            updateBottomNavSelection();
        } else {
            // Fresh launch has no fragment yet; load Home directly instead of relying on
            // selectTab's changed-tab guard (which is false when selectedTabId is already home).
            selectedTabId = R.id.nav_home;
            updateBottomNavSelection();
            switchFragment(new HomeFragment());
            int requestedTab = tabIdFromIntent(getIntent());
            if (requestedTab != 0 && requestedTab != R.id.nav_home) {
                selectTab(requestedTab, true);
            }
        }

        checkPendingRecovery();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        int requestedTab = tabIdFromIntent(intent);
        if (requestedTab != 0) {
            selectTab(requestedTab, true);
        }
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putInt(STATE_SELECTED_TAB, selectedTabId);
    }

    @NonNull
    public static Intent createTabIntent(@NonNull Context context, int tabId) {
        Intent intent = new Intent(context, MainActivity.class);
        intent.putExtra(EXTRA_SELECTED_TAB, tabId);
        intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        return intent;
    }

    private static int tabIdFromIntent(@Nullable Intent intent) {
        if (intent == null) {
            return 0;
        }
        int tabId = intent.getIntExtra(EXTRA_SELECTED_TAB, 0);
        if (tabId == R.id.nav_home || tabId == R.id.nav_history
                || tabId == R.id.nav_routes) {
            return tabId;
        }
        return 0;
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
        if (!PermissionHelper.isLocationEnabled(this)) {
            showRecoverySettingsGuidance(
                    candidate, SettingsHandoffTarget.LOCATION_SERVICES,
                    R.string.recovery_status_location_off,
                    R.string.recovery_gps_off_title,
                    R.string.recovery_gps_off_body,
                    R.string.recovery_gps_off_note);
            return;
        }
        if (!PermissionHelper.hasPreciseLocationPermission(this)) {
            showRecoverySettingsGuidance(
                    candidate, SettingsHandoffTarget.FOREGROUND_LOCATION,
                    R.string.recovery_status_permission_missing,
                    R.string.recovery_permission_missing_title,
                    R.string.recovery_permission_missing_body,
                    R.string.recovery_permission_missing_note);
            return;
        }
        checkPendingRecovery();
    }

    public void showHistoryTab() {
        if (binding != null) {
            selectTab(R.id.nav_history, true);
        }
    }

    private void selectTab(int tabId, boolean replaceFragment) {
        if (tabId != R.id.nav_home && tabId != R.id.nav_history && tabId != R.id.nav_routes) {
            return;
        }
        boolean changed = selectedTabId != tabId;
        selectedTabId = tabId;
        updateBottomNavSelection();
        if (!replaceFragment || !changed) {
            return;
        }
        if (tabId == R.id.nav_history) {
            switchFragment(new HistoryFragment());
        } else if (tabId == R.id.nav_routes) {
            switchFragment(new RoutesFragment());
        } else {
            switchFragment(new HomeFragment());
        }
    }

    private void updateBottomNavSelection() {
        if (binding == null) {
            return;
        }
        ViewBottomNavBinding nav = binding.bottomNav;
        bindBottomNavItem(nav.navHome, nav.navHomePill, nav.navHomeIcon, nav.navHomeLabel,
                selectedTabId == R.id.nav_home, R.drawable.ic_home, R.drawable.ic_home_filled);
        bindBottomNavItem(nav.navHistory, nav.navHistoryPill, nav.navHistoryIcon, nav.navHistoryLabel,
                selectedTabId == R.id.nav_history, R.drawable.ic_history, R.drawable.ic_history_filled);
        bindBottomNavItem(nav.navRoutes, nav.navRoutesPill, nav.navRoutesIcon, nav.navRoutesLabel,
                selectedTabId == R.id.nav_routes, R.drawable.ic_alt_route, R.drawable.ic_alt_route_filled);
    }

    private static void bindBottomNavItem(
            @NonNull View item,
            @NonNull View pill,
            @NonNull ImageView icon,
            @NonNull TextView label,
            boolean selected,
            @DrawableRes int outlinedIcon,
            @DrawableRes int filledIcon) {
        item.setSelected(selected);
        pill.setSelected(selected);
        label.setSelected(selected);
        icon.setSelected(selected);
        icon.setImageResource(selected ? filledIcon : outlinedIcon);
    }

    private void switchFragment(Fragment fragment) {
        getSupportFragmentManager()
                .beginTransaction()
                .replace(R.id.fragment_container, fragment)
                .commit();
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
                boolean routeAvailable = routeExistsFor(db, routeId);
                candidates.add(new RecoveryCandidate(
                        state.tripId,
                        routeId,
                        routeAvailable ? routeTitleFor(db, routeId) : null,
                        state,
                        true,
                        trip != null,
                        routeAvailable));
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
                        String fallbackRouteId = trimToNull(trip.routeId);
                        boolean fallbackRouteAvailable = routeExistsFor(db, fallbackRouteId);
                        candidates.add(new RecoveryCandidate(
                                trip.tripId,
                                fallbackRouteId,
                                fallbackRouteAvailable ? routeTitleFor(db, fallbackRouteId) : null,
                                state,
                                false,
                                true,
                                fallbackRouteAvailable));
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

    private static boolean routeExistsFor(@NonNull AppDatabase db, @Nullable String routeId) {
        if (routeId == null || routeId.trim().isEmpty()) {
            return false;
        }
        try {
            return db.routeDao().getRouteByIdSync(routeId.trim()) != null;
        } catch (RuntimeException ignored) {
            return false;
        }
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
        RunTimeSheetDialog.builder(this)
                .label(getString(R.string.recovery_corrupt_title))
                .labelColorRes(R.color.rt_error_text)
                .title(getString(R.string.recovery_corrupt_heading))
                .body(getString(R.string.recovery_corrupt_body))
                .bodyColorRes(R.color.rt_on_surface)
                .note(getString(R.string.recovery_corrupt_note))
                .primary(getString(R.string.recovery_corrupt_continue), () -> {
                    recoveryDialogActive = false;
                    if (!candidates.isEmpty() && !isFinishing() && !isDestroyed()) {
                        presentRecoveryCandidates(candidates);
                    }
                })
                .cancelable(false)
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
        recoveryDialogActive = true;
        DialogRecoveryMultiBinding multiBinding = DialogRecoveryMultiBinding.inflate(
                LayoutInflater.from(this));
        multiBinding.tvRecoveryMultiTitle.setText(getString(
                R.string.recovery_multiple_title_fmt, candidates.size()));
        LayoutInflater inflater = LayoutInflater.from(this);
        for (RecoveryCandidate candidate : candidates) {
            ItemRecoveryCandidateBinding row = ItemRecoveryCandidateBinding.inflate(
                    inflater, multiBinding.recoveryCandidateContainer, false);
            row.tvRecoveryCandidateTitle.setText(candidateDisplayTitle(candidate));
            row.tvRecoveryCandidateMeta.setText(candidateMeta(candidate));
            View.OnClickListener selectListener = v -> {
                recoveryDialogActive = false;
                if (v.getRootView() != null) {
                    v.post(() -> {
                        if (!isFinishing() && !isDestroyed()) {
                            showRecoveryDialog(candidate);
                        }
                    });
                }
            };
            row.getRoot().setOnClickListener(selectListener);
            row.btnRecoveryCandidateSelect.setOnClickListener(selectListener);
            multiBinding.recoveryCandidateContainer.addView(row.getRoot());
        }
        Dialog dialog = new Dialog(this);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setContentView(multiBinding.getRoot());
        dialog.setCancelable(false);
        dialog.show();
        applyRecoverySheetWindow(dialog);
    }

    private void applyRecoverySheetWindow(@NonNull Dialog dialog) {
        Window window = dialog.getWindow();
        if (window == null) {
            return;
        }
        window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        DisplayMetrics metrics = getResources().getDisplayMetrics();
        int gutter = Math.round(16f * metrics.density) * 2;
        int maxWidth = Math.round(380f * metrics.density) + gutter;
        window.setLayout(Math.min(metrics.widthPixels, maxWidth),
                WindowManager.LayoutParams.WRAP_CONTENT);
        window.setGravity(Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        WindowManager.LayoutParams params = window.getAttributes();
        params.dimAmount = 0.4f;
        window.setAttributes(params);
    }

    @NonNull
    private String candidateDisplayTitle(@NonNull RecoveryCandidate candidate) {
        String routeLabel = candidate.routeTitle != null
                ? candidate.routeTitle.trim()
                : (candidate.routeId != null
                ? candidate.routeId.trim()
                : getString(R.string.recovery_unknown_route));
        if (routeLabel.isEmpty()) {
            routeLabel = getString(R.string.recovery_unknown_route);
        }
        return routeLabel;
    }

    @NonNull
    private String candidateMeta(@NonNull RecoveryCandidate candidate) {
        long checkpointMillis = candidate.snapshot != null
                ? candidate.snapshot.requestedAtMillis : 0L;
        if (checkpointMillis > 0L) {
            String formatted = DateFormat.getDateTimeInstance(
                    DateFormat.MEDIUM, DateFormat.SHORT).format(new Date(checkpointMillis));
            return getString(R.string.recovery_candidate_meta_fmt,
                    candidate.tripId, formatted);
        }
        return getString(R.string.recovery_candidate_meta_no_time_fmt, candidate.tripId);
    }

    @NonNull
    private String candidateLabel(@NonNull RecoveryCandidate candidate) {
        return getString(R.string.recovery_candidate_fmt,
                candidate.tripId, candidateDisplayTitle(candidate));
    }

    private void showRecoveryDialog(@NonNull RecoveryCandidate candidate) {
        if (isFinishing() || isDestroyed()) {
            recoveryDialogActive = false;
            return;
        }
        if (!candidate.tripAvailable) {
            recoveryDialogActive = true;
            RunTimeSheetDialog.builder(this)
                    .label(getString(R.string.recovery_status_not_found))
                    .labelColorRes(R.color.rt_error_text)
                    .title(getString(R.string.recovery_trip_missing_title))
                    .body(getString(R.string.recovery_trip_missing_body))
                    .note(getString(R.string.recovery_trip_missing_note))
                    .primary(getString(R.string.recovery_back_home), () -> {
                        recoveryDialogActive = false;
                        resolvePendingRecovery(candidate, JourneyStatus.CANCELLED, 0);
                        selectTab(R.id.nav_home, false);
                    })
                    .cancelable(false)
                    .show();
            return;
        }
        if (!candidate.routeAvailable) {
            recoveryDialogActive = true;
            RunTimeSheetDialog.builder(this)
                    .label(getString(R.string.recovery_status_route_missing))
                    .labelColorRes(R.color.rt_error_text)
                    .title(getString(R.string.recovery_route_missing_title))
                    .meta(candidateLabel(candidate))
                    .body(getString(R.string.recovery_route_missing_body))
                    .note(getString(R.string.recovery_route_missing_note))
                    .neutral(getString(R.string.recovery_keep_interrupted), () -> {
                        recoveryDialogActive = false;
                        resolvePendingRecovery(candidate, JourneyStatus.INTERRUPTED,
                                R.string.recovery_kept_feedback);
                    })
                    .danger(getString(R.string.recovery_discard), () -> {
                        recoveryDialogActive = false;
                        showRecoveryDiscardConfirmation(candidate);
                    })
                    .cancelable(false)
                    .show();
            return;
        }
        recoveryDialogActive = true;
        RunTimeSheetDialog.builder(this)
                .label(getString(R.string.recovery_pending_title))
                .title(candidateDisplayTitle(candidate))
                .meta(candidateMeta(candidate))
                .body(getString(R.string.recovery_pending_message))
                .bodyColorRes(R.color.rt_on_surface)
                .note(getString(R.string.recovery_pending_note))
                .primary(getString(R.string.recovery_resume_tracking), () -> {
                    recoveryDialogActive = false;
                    beginRecoveryResume(candidate);
                })
                .neutral(getString(R.string.recovery_keep_interrupted), () -> {
                    recoveryDialogActive = false;
                    resolvePendingRecovery(candidate, JourneyStatus.INTERRUPTED,
                            R.string.recovery_kept_feedback);
                })
                .danger(getString(R.string.recovery_discard), () -> {
                    recoveryDialogActive = false;
                    showRecoveryDiscardConfirmation(candidate);
                })
                .cancelable(false)
                .show();
    }

    private void showRecoveryDiscardConfirmation(@NonNull RecoveryCandidate candidate) {
        if (isFinishing() || isDestroyed()) {
            recoveryDialogActive = false;
            return;
        }
        recoveryDialogActive = true;
        String checkpoint = checkpointLabel(candidate);
        RunTimeConfirmDialog.showDiscardCard(
                this,
                getString(R.string.recovery_discard_confirm_title),
                getString(R.string.recovery_discard_confirm_body_fmt,
                        candidateLabel(candidate), checkpoint),
                getString(R.string.recovery_discard_confirm_keep),
                getString(R.string.recovery_discard_confirm_discard),
                () -> resolvePendingRecovery(candidate, JourneyStatus.CANCELLED,
                        R.string.recovery_discarded_feedback),
                () -> {
                    recoveryDialogActive = false;
                    if (!isFinishing() && !isDestroyed()) {
                        binding.getRoot().post(this::checkPendingRecovery);
                    }
                });
    }

    @NonNull
    private String checkpointLabel(@NonNull RecoveryCandidate candidate) {
        long checkpointMillis = candidate.snapshot != null
                ? Math.max(candidate.snapshot.requestedAtMillis,
                candidate.snapshot.updatedAtMillis)
                : 0L;
        if (checkpointMillis > 0L) {
            return DateFormat.getDateTimeInstance(
                    DateFormat.MEDIUM, DateFormat.SHORT).format(new Date(checkpointMillis));
        }
        return getString(R.string.recovery_candidate_meta_no_time_fmt, candidate.tripId);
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
            @NonNull SettingsHandoffTarget target,
            @StringRes int labelRes,
            @StringRes int titleRes,
            @StringRes int bodyRes,
            @StringRes int noteRes) {
        if (isFinishing() || isDestroyed() || recoveryDialogActive) {
            return;
        }
        recoveryDialogActive = true;
        OemGuidanceProfile profile = SettingsGuidance.profile();
        String note = getString(SettingsGuidance.bodyRes(profile, target))
                + "\n\n"
                + getString(noteRes)
                + "\n\n"
                + getString(R.string.settings_guidance_alt_note);
        RunTimeSheetDialog.builder(this)
                .label(getString(labelRes))
                .labelColorRes(R.color.rt_error_text)
                .title(getString(titleRes))
                .meta(candidateLabel(candidate))
                .body(getString(bodyRes))
                .note(note)
                .primary(getString(SettingsGuidance.positiveButtonRes(profile)), () -> {
                    recoveryDialogActive = false;
                    if (SettingsHandoffLauncher.launch(this, target)) {
                        awaitingRecoverySettings = true;
                        awaitingSettingsCandidate = candidate;
                    } else {
                        checkPendingRecovery();
                    }
                })
                .neutral(getString(R.string.recovery_keep_interrupted), () -> {
                    recoveryDialogActive = false;
                    resolvePendingRecovery(candidate, JourneyStatus.INTERRUPTED,
                            R.string.recovery_kept_feedback);
                })
                .danger(getString(R.string.recovery_discard), () -> {
                    recoveryDialogActive = false;
                    showRecoveryDiscardConfirmation(candidate);
                })
                .onDismiss(() -> {
                    recoveryDialogActive = false;
                    if (!awaitingRecoverySettings && !isFinishing() && !isDestroyed()) {
                        checkPendingRecovery();
                    }
                })
                .cancelable(false)
                .show();
    }

    private void showRecoveryRetryPermissionSheet(
            @NonNull RecoveryCandidate candidate,
            @StringRes int labelRes,
            @StringRes int titleRes,
            @StringRes int bodyRes,
            @StringRes int noteRes) {
        if (isFinishing() || isDestroyed() || recoveryDialogActive) {
            return;
        }
        recoveryDialogActive = true;
        RunTimeSheetDialog.builder(this)
                .label(getString(labelRes))
                .labelColorRes(R.color.rt_error_text)
                .title(getString(titleRes))
                .meta(candidateLabel(candidate))
                .body(getString(bodyRes))
                .note(getString(noteRes))
                .primary(getString(R.string.permission_denied_primary), () -> {
                    recoveryDialogActive = false;
                    pendingResumeCandidate = candidate;
                    if (permissionHelper != null && !permissionHelper.isFlowActive()) {
                        permissionHelper.requestTrackingPermissions();
                    } else {
                        checkPendingRecovery();
                    }
                })
                .neutral(getString(R.string.recovery_keep_interrupted), () -> {
                    recoveryDialogActive = false;
                    resolvePendingRecovery(candidate, JourneyStatus.INTERRUPTED,
                            R.string.recovery_kept_feedback);
                })
                .danger(getString(R.string.recovery_discard), () -> {
                    recoveryDialogActive = false;
                    showRecoveryDiscardConfirmation(candidate);
                })
                .onDismiss(() -> {
                    recoveryDialogActive = false;
                    if (!isFinishing() && !isDestroyed()) {
                        checkPendingRecovery();
                    }
                })
                .cancelable(false)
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
        RunTimeSheetDialog.builder(this)
                .label(getString(R.string.recovery_resume_unavailable_title))
                .labelColorRes(R.color.rt_error_text)
                .title(title)
                .meta(candidateLabel(candidate))
                .body(body)
                .note(getString(R.string.recovery_resume_blocked_note))
                .primary(getString(android.R.string.ok), () -> {
                    recoveryDialogActive = false;
                    if (!isFinishing() && !isDestroyed()) {
                        checkPendingRecovery();
                    }
                })
                .onDismiss(() -> {
                    recoveryDialogActive = false;
                    if (!isFinishing() && !isDestroyed()) {
                        checkPendingRecovery();
                    }
                })
                .cancelable(false)
                .show();
    }

    private void resolvePendingRecovery(
            @NonNull RecoveryCandidate candidate,
            @NonNull JourneyStatus targetStatus) {
        resolvePendingRecovery(candidate, targetStatus, 0);
    }

    private void resolvePendingRecovery(
            @NonNull RecoveryCandidate candidate,
            @NonNull JourneyStatus targetStatus,
            @StringRes int feedbackRes) {
        final long selectedTripId = candidate.tripId;
        if (selectedTripId <= 0L) {
            return;
        }
        recoveryResolutionInFlight++;
        RunTimeApplication app = (RunTimeApplication) getApplication();
        AppDatabase db = app.getDatabase();
        app.getExecutors().diskIO().execute(() -> {
            boolean resolved = false;
            try {
                TripEntity trip = db.tripDao().getByIdSync(selectedTripId);
                if (trip != null) {
                    if (TrackingRecoveryPolicy.applyResolution(trip, targetStatus)) {
                        db.tripDao().update(trip);
                    }
                    resolved = true;
                }
            } catch (RuntimeException ignored) {
                // Keep unrelated data intact if the trip row cannot be updated.
            }
            // Only this candidate's recovery entry is removed; other pending trips stay.
            TrackingRecoveryStore.clear(getApplicationContext(), selectedTripId);
            final boolean resolvedTrip = resolved;
            app.getExecutors().mainThread().execute(() -> {
                recoveryResolutionInFlight = Math.max(0, recoveryResolutionInFlight - 1);
                if (!isFinishing() && !isDestroyed()) {
                    if (feedbackRes != 0 && resolvedTrip) {
                        Snackbar.make(binding.getRoot(), feedbackRes, Snackbar.LENGTH_SHORT)
                                .show();
                    }
                    checkPendingRecovery();
                }
            });
        });
    }
}
