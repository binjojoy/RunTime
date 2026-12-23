package com.titandev.runtime;

import android.content.Intent;
import android.os.Bundle;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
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
import com.titandev.runtime.domain.JourneyOutcome;
import com.titandev.runtime.domain.JourneyStatus;
import com.titandev.runtime.tracking.TrackingRecoveryStore;
import com.titandev.runtime.tracking.TrackingSessionStore;
import com.titandev.runtime.ui.corridor.AddCorridorActivity;
import com.titandev.runtime.ui.history.HistoryFragment;
import com.titandev.runtime.ui.home.HomeFragment;
import com.titandev.runtime.ui.routes.RoutesFragment;

public class MainActivity extends AppCompatActivity {

    private ActivityMainBinding binding;
    private AppPreferences prefs;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        SplashScreen.installSplashScreen(this);
        super.onCreate(savedInstanceState);
        WindowCompat.enableEdgeToEdge(getWindow());

        binding = ActivityMainBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        prefs = new AppPreferences(this);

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
     * otherwise presents a clear decision for an unfinished persisted recovery state.
     */
    private void checkPendingRecovery() {
        TrackingSessionStore.LiveSnapshot current = TrackingSessionStore.getCurrentSnapshot();
        if (isLiveSessionActive(current)) {
            return;
        }
        TrackingRecoveryStore.RecoveryState pending =
                TrackingRecoveryStore.loadPendingRecovery(this);
        if (pending != null) {
            showRecoveryDialog(pending);
            return;
        }
        // Fallback for an abrupt kill between trip insertion and recovery-state persistence.
        RunTimeApplication app = (RunTimeApplication) getApplication();
        AppDatabase db = app.getDatabase();
        app.getExecutors().diskIO().execute(() -> {
            java.util.List<TripEntity> recoverableTrips =
                    db.tripDao().getRecoverableTripsSync();
            if (recoverableTrips == null || recoverableTrips.isEmpty()) {
                return;
            }
            TripEntity recoverable = recoverableTrips.get(0);
            TrackingRecoveryStore.RecoveryState state =
                    new TrackingRecoveryStore.RecoveryState();
            state.tripId = recoverable.tripId;
            state.routeId = recoverable.routeId;
            state.journeyStatus = recoverable.getEffectiveStatus().name();
            state.requestedAtMillis = recoverable.requestedAtMillis;
            final TrackingRecoveryStore.RecoveryState stateForUi = state;
            app.getExecutors().mainThread().execute(() -> {
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                TrackingSessionStore.LiveSnapshot live =
                        TrackingSessionStore.getCurrentSnapshot();
                if (isLiveSessionActive(live)) {
                    return;
                }
                TrackingRecoveryStore.save(MainActivity.this, stateForUi);
                showRecoveryDialog(stateForUi);
            });
        });
    }

    private boolean isLiveSessionActive(@Nullable TrackingSessionStore.LiveSnapshot snapshot) {
        return snapshot != null
                && !snapshot.finalized
                && snapshot.journeyStatus != null
                && snapshot.journeyStatus.isRecoverable();
    }

    private void showRecoveryDialog(@NonNull TrackingRecoveryStore.RecoveryState pending) {
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.recovery_pending_title)
                .setMessage(R.string.recovery_pending_message)
                .setCancelable(false)
                .setPositiveButton(R.string.recovery_keep_interrupted,
                        (dialog, which) -> resolvePendingRecovery(pending, JourneyStatus.INTERRUPTED))
                .setNegativeButton(R.string.recovery_discard,
                        (dialog, which) -> resolvePendingRecovery(pending, JourneyStatus.CANCELLED))
                .show();
    }

    private void resolvePendingRecovery(
            @NonNull TrackingRecoveryStore.RecoveryState pending,
            @NonNull JourneyStatus targetStatus) {
        TrackingRecoveryStore.clear(this);
        final long pendingTripId = pending.tripId;
        if (pendingTripId <= 0L) {
            return;
        }
        RunTimeApplication app = (RunTimeApplication) getApplication();
        AppDatabase db = app.getDatabase();
        app.getExecutors().diskIO().execute(() -> {
            TripEntity trip = db.tripDao().getByIdSync(pendingTripId);
            if (trip == null || trip.getEffectiveStatus() == JourneyStatus.COMPLETED) {
                return;
            }
            trip.journeyStatus = targetStatus;
            trip.journeyOutcome = targetStatus == JourneyStatus.CANCELLED
                    ? JourneyOutcome.CANCELLED : JourneyOutcome.INTERRUPTED;
            trip.alightingStopId = null;
            trip.actualAlightingMillis = null;
            trip.actualCompletionMillis = null;
            trip.actualArrivalMillis = null;
            db.tripDao().update(trip);
        });
    }
}