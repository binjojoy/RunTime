package com.titandev.runtime.tracking;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.gson.Gson;
import com.titandev.runtime.domain.JourneyStatus;

/**
 * Local-only persistence for in-progress tracking session state.
 * Survives Activity recreation, temporary GPS loss, service interruption and process death.
 * This store never invents missing timestamps and never marks an unfinished trip completed.
 */
public final class TrackingRecoveryStore {

    private static final String PREFS_NAME = "runtime_tracking_recovery";
    private static final String KEY_STATE_JSON = "state_json";

    private static final Gson GSON = new Gson();

    private TrackingRecoveryStore() {
    }

    /**
     * Serializable recovery snapshot of a live tracking session.
     */
    public static final class RecoveryState {
        public long tripId;
        @Nullable
        public String routeId;
        @Nullable
        public String serviceClass;
        @Nullable
        public String operator;
        @Nullable
        public Long busId;
        @Nullable
        public String journeyStatus;
        public long requestedAtMillis;
        @Nullable
        public String boardingStopId;
        @Nullable
        public String routeOriginStopId;
        @Nullable
        public Long boardingStandReachedMillis;
        @Nullable
        public Long actualBoardingMillis;
        @Nullable
        public Long observedOriginDepartureMillis;
        @Nullable
        public Long inferredOriginDepartureMillis;
        @Nullable
        public String noticeMessage;
        public long movingSec;
        public long dwellSec;
        public long trafficSec;
        public long unexpectedHaltSec;
        public long slowCongestionSec;
        public int currentStopIndex;
        public double speedKmh;
        public double topSpeedKmh;
        public double distanceKm;
        public double distanceAlongRouteKm;
        public double progressFraction;
        public double distanceTravelledMeters;
        public double distanceToNextStopMeters;
        public double bearingDegrees;
        public long accumulatedDelaySec;
        public boolean paused;
        public boolean arrivalConfirmationPending;
        @Nullable
        public String trackingQuality;
        @Nullable
        public String tripState;
        public boolean hasLastLocation;
        public double lastLatitude;
        public double lastLongitude;
        public long lastLocationTimestampMillis;
        public long updatedAtMillis;

        public RecoveryState() {
        }

        @NonNull
        public JourneyStatus getEffectiveStatus() {
            if (journeyStatus == null) {
                return JourneyStatus.INTERRUPTED;
            }
            try {
                return JourneyStatus.valueOf(journeyStatus);
            } catch (IllegalArgumentException ignored) {
                return JourneyStatus.INTERRUPTED;
            }
        }

        public boolean isPendingDecision() {
            JourneyStatus status = getEffectiveStatus();
            return status != JourneyStatus.COMPLETED && status != JourneyStatus.CANCELLED;
        }
    }

    private static SharedPreferences prefs(@NonNull Context context) {
        return context.getApplicationContext()
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    public static void save(@NonNull Context context, @NonNull RecoveryState state) {
        state.updatedAtMillis = System.currentTimeMillis();
        try {
            prefs(context).edit().putString(KEY_STATE_JSON, GSON.toJson(state)).apply();
        } catch (RuntimeException ignored) {
            // Recovery state is best-effort; tracking continues even if persistence fails.
        }
    }

    public static void saveImmediately(@NonNull Context context, @NonNull RecoveryState state) {
        state.updatedAtMillis = System.currentTimeMillis();
        try {
            prefs(context).edit().putString(KEY_STATE_JSON, GSON.toJson(state)).commit();
        } catch (RuntimeException ignored) {
            // Recovery state is best-effort.
        }
    }

    @Nullable
    public static RecoveryState load(@NonNull Context context) {
        String json = prefs(context).getString(KEY_STATE_JSON, null);
        if (json == null || json.trim().isEmpty()) {
            return null;
        }
        try {
            return GSON.fromJson(json, RecoveryState.class);
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    /**
     * Returns an unfinished/interrupted session needing a recovery decision, if any.
     * Terminal sessions are cleared and never returned.
     */
    @Nullable
    public static RecoveryState loadPendingRecovery(@NonNull Context context) {
        RecoveryState state = load(context);
        if (state == null) {
            return null;
        }
        if (!state.isPendingDecision()) {
            clear(context);
            return null;
        }
        return state;
    }

    public static void clear(@NonNull Context context) {
        try {
            prefs(context).edit().remove(KEY_STATE_JSON).apply();
        } catch (RuntimeException ignored) {
            // Best-effort cleanup.
        }
    }
}
