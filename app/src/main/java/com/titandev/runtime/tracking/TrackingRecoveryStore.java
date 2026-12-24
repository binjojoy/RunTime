package com.titandev.runtime.tracking;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.titandev.runtime.domain.JourneyStatus;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/**
 * Local-only persistence for in-progress tracking session state.
 * Survives Activity recreation, temporary GPS loss, service interruption and process death.
 * This store never invents missing timestamps and never marks an unfinished trip completed.
 *
 * <p>Multiple interrupted/unfinished trips can coexist. Each snapshot is keyed by its
 * {@code tripId}; resolving one candidate removes or updates only that candidate. A legacy
 * single-snapshot payload ({@code state_json}) remains readable for upgrades.</p>
 */
public final class TrackingRecoveryStore {

    private static final String PREFS_NAME = "runtime_tracking_recovery";
    private static final String KEY_STATES_JSON = "states_json";
    private static final String KEY_STATE_JSON = "state_json";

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
        /**
         * Last recoverable live status before the service was interrupted/finalized as
         * {@link JourneyStatus#INTERRUPTED}. Missing in older snapshots.
         */
        @Nullable
        public String liveJourneyStatus;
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

        // Extended fields added by Fix #15 to restore state without inventing movement.
        public double lastAcceptedAlongRouteMeters = -1.0;
        public long currentHaltDurationSec;
        public long currentStopDwellSec;
        public long destinationStationarySec;
        public long slowMovingSec;
        public boolean stationaryWarningActive;
        @Nullable
        public String activeHaltReason;
        public boolean destinationContext;
        @Nullable
        public String lastMovingState;
        public int insideStopIndex = -1;
        public int lastReachedStopIndex = -1;
        public int boardingStopIndex = -1;
        @Nullable
        public String lastObservedHaltAtStop;
        public long lastLeaveMovingSec;
        public long lastLeaveTrafficSec;
        public long lastLeaveUnexpectedSec;
        public long lastLeaveStopMillis;

        // Extended fields added by Fix #19: pending Stop Trip / alighting confirmation.
        // Missing fields in older JSON snapshots decode as no pending request.
        public boolean stopConfirmationPending;
        public boolean pendingAlightCandidate;
        public int pendingAlightStopIndex = -1;
        @Nullable
        public String pendingAlightStopId;
        @Nullable
        public String pendingAlightStopName;
        public long pendingStopRequestMillis;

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

        public boolean hasValidIdentity() {
            return tripId > 0L;
        }
    }

    public static final class LoadResult {
        @NonNull
        public final List<RecoveryState> pendingStates;
        public final boolean hadCorruptData;
        public final boolean legacyMigrated;

        LoadResult(
                @NonNull List<RecoveryState> pendingStates,
                boolean hadCorruptData,
                boolean legacyMigrated) {
            this.pendingStates = Collections.unmodifiableList(new ArrayList<>(pendingStates));
            this.hadCorruptData = hadCorruptData;
            this.legacyMigrated = legacyMigrated;
        }
    }

    private static SharedPreferences prefs(@NonNull Context context) {
        return context.getApplicationContext()
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    /**
     * Upserts one pending recovery snapshot while preserving other unfinished-trip snapshots.
     */
    public static synchronized void save(
            @NonNull Context context, @NonNull RecoveryState state) {
        saveInternal(context, state, false);
    }

    public static synchronized void saveImmediately(
            @NonNull Context context, @NonNull RecoveryState state) {
        saveInternal(context, state, true);
    }

    private static void saveInternal(
            @NonNull Context context,
            @NonNull RecoveryState state,
            boolean immediate) {
        if (!state.hasValidIdentity()) {
            return;
        }
        state.updatedAtMillis = System.currentTimeMillis();
        try {
            DecodedSnapshot decoded = readDecoded(context);
            List<RecoveryState> states = new ArrayList<>(decoded.states);
            boolean replaced = false;
            for (int i = 0; i < states.size(); i++) {
                if (states.get(i).tripId == state.tripId) {
                    states.set(i, state);
                    replaced = true;
                    break;
                }
            }
            if (!replaced) {
                states.add(state);
            }
            List<RecoveryState> pending = filterPending(states);
            writeStates(context, pending, immediate);
        } catch (RuntimeException ignored) {
            // Recovery state is best-effort; tracking continues even if persistence fails.
        }
    }

    @Nullable
    public static synchronized RecoveryState loadForTrip(
            @NonNull Context context, long tripId) {
        if (tripId <= 0L) {
            return null;
        }
        DecodedSnapshot decoded = readDecoded(context);
        for (RecoveryState state : decoded.states) {
            if (state.tripId == tripId) {
                return state;
            }
        }
        return null;
    }

    /**
     * Returns all unfinished/interrupted sessions needing a recovery decision.
     * Terminal sessions are pruned and never returned. Corrupt JSON is reported and cleaned
     * from the recovery store only; no Trip/Route/Stop rows are changed here.
     */
    @NonNull
    public static synchronized LoadResult loadPendingRecoveries(@NonNull Context context) {
        DecodedSnapshot decoded = readDecoded(context);
        List<RecoveryState> pending = filterPending(decoded.states);
        boolean dropped = decoded.states.size() != pending.size();
        boolean needsRewrite = decoded.hadCorruptData
                || decoded.legacyMigrated
                || dropped
                || (decoded.hadStoredPayload && pending.isEmpty());
        if (needsRewrite) {
            try {
                writeStates(context, pending, true);
            } catch (RuntimeException ignored) {
                // Best-effort cleanup of stale recovery metadata.
            }
        }
        return new LoadResult(pending, decoded.hadCorruptData, decoded.legacyMigrated);
    }

    /**
     * Legacy helper retained for callers that only need the newest pending snapshot.
     */
    @Nullable
    public static synchronized RecoveryState loadPendingRecovery(@NonNull Context context) {
        LoadResult result = loadPendingRecoveries(context);
        return result.pendingStates.isEmpty() ? null : result.pendingStates.get(0);
    }

    /**
     * Removes only the snapshot for {@code tripId}; other unfinished-trip snapshots stay.
     */
    public static synchronized void clear(@NonNull Context context, long tripId) {
        if (tripId <= 0L) {
            return;
        }
        try {
            DecodedSnapshot decoded = readDecoded(context);
            List<RecoveryState> remaining = new ArrayList<>();
            for (RecoveryState state : decoded.states) {
                if (state.tripId != tripId && state.isPendingDecision()) {
                    remaining.add(state);
                }
            }
            writeStates(context, remaining, false);
        } catch (RuntimeException ignored) {
            // Best-effort cleanup.
        }
    }

    /**
     * Clears all persisted recovery snapshots (used only when no trip-specific candidate
     * exists or by diagnostics/tests).
     */
    public static synchronized void clear(@NonNull Context context) {
        try {
            prefs(context).edit()
                    .remove(KEY_STATE_JSON)
                    .remove(KEY_STATES_JSON)
                    .apply();
        } catch (RuntimeException ignored) {
            // Best-effort cleanup.
        }
    }

    public static synchronized void clearImmediately(@NonNull Context context) {
        try {
            prefs(context).edit()
                    .remove(KEY_STATE_JSON)
                    .remove(KEY_STATES_JSON)
                    .commit();
        } catch (RuntimeException ignored) {
            // Best-effort cleanup.
        }
    }

    /**
     * Clears only the pending Stop Trip / alighting confirmation fields of one snapshot while
     * preserving the trip's recoverable progress and counters.
     */
    public static synchronized void clearPendingStopConfirmation(
            @NonNull Context context, long tripId) {
        if (tripId <= 0L) {
            return;
        }
        try {
            DecodedSnapshot decoded = readDecoded(context);
            List<RecoveryState> states = new ArrayList<>(decoded.states);
            boolean changed = false;
            for (RecoveryState state : states) {
                if (state.tripId == tripId && hasPendingStopConfirmation(state)) {
                    state.stopConfirmationPending = false;
                    state.pendingAlightCandidate = false;
                    state.pendingAlightStopIndex = -1;
                    state.pendingAlightStopId = null;
                    state.pendingAlightStopName = null;
                    state.pendingStopRequestMillis = 0L;
                    state.updatedAtMillis = System.currentTimeMillis();
                    changed = true;
                    break;
                }
            }
            if (changed) {
                writeStates(context, filterPending(states), true);
            }
        } catch (RuntimeException ignored) {
            // Best-effort cleanup of stale pending prompt metadata.
        }
    }

    private static boolean hasPendingStopConfirmation(@NonNull RecoveryState state) {
        return state.stopConfirmationPending
                || state.pendingAlightCandidate
                || state.pendingAlightStopIndex >= 0
                || state.pendingAlightStopId != null
                || state.pendingAlightStopName != null
                || state.pendingStopRequestMillis != 0L;
    }

    /**
     * Marks a matching snapshot interrupted with an honest notice, preserving the last live
     * status (when present) so a later user-initiated resume can still be attempted safely.
     */
    @Nullable
    public static synchronized RecoveryState markInterruptedWithNotice(
            @NonNull Context context,
            long tripId,
            @Nullable String noticeMessage) {
        if (tripId <= 0L) {
            return null;
        }
        try {
            DecodedSnapshot decoded = readDecoded(context);
            List<RecoveryState> states = new ArrayList<>(decoded.states);
            RecoveryState found = null;
            for (RecoveryState state : states) {
                if (state.tripId == tripId) {
                    JourneyStatus previous = state.getEffectiveStatus();
                    if (previous.isRecoverable() && state.liveJourneyStatus == null) {
                        state.liveJourneyStatus = previous.name();
                    }
                    state.journeyStatus = JourneyStatus.INTERRUPTED.name();
                    state.noticeMessage = noticeMessage;
                    state.updatedAtMillis = System.currentTimeMillis();
                    found = state;
                    break;
                }
            }
            if (found != null) {
                writeStates(context, filterPending(states), true);
            }
            return found;
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    private static final class DecodedSnapshot {
        final List<RecoveryState> states;
        final boolean hadCorruptData;
        final boolean legacyMigrated;
        final boolean hadStoredPayload;

        DecodedSnapshot(
                List<RecoveryState> states,
                boolean hadCorruptData,
                boolean legacyMigrated,
                boolean hadStoredPayload) {
            this.states = states;
            this.hadCorruptData = hadCorruptData;
            this.legacyMigrated = legacyMigrated;
            this.hadStoredPayload = hadStoredPayload;
        }
    }

    private static DecodedSnapshot readDecoded(@NonNull Context context) {
        SharedPreferences sharedPreferences = prefs(context);
        String statesJson = sharedPreferences.getString(KEY_STATES_JSON, null);
        String legacyJson = sharedPreferences.getString(KEY_STATE_JSON, null);
        boolean hadNew = statesJson != null && !statesJson.trim().isEmpty();
        boolean hadLegacy = legacyJson != null && !legacyJson.trim().isEmpty();
        TrackingRecoveryCodec.DecodeResult result =
                TrackingRecoveryCodec.decode(statesJson, legacyJson);
        boolean legacyMigrated = !hadNew && hadLegacy;
        return new DecodedSnapshot(
                new ArrayList<>(result.states),
                result.hadCorruptData,
                legacyMigrated,
                hadNew || hadLegacy);
    }

    private static List<RecoveryState> filterPending(List<RecoveryState> states) {
        List<RecoveryState> pending = new ArrayList<>();
        for (RecoveryState state : states) {
            if (state != null && state.hasValidIdentity() && state.isPendingDecision()) {
                pending.add(state);
            }
        }
        Collections.sort(pending, new Comparator<RecoveryState>() {
            @Override
            public int compare(RecoveryState a, RecoveryState b) {
                int byUpdated = Long.compare(b.updatedAtMillis, a.updatedAtMillis);
                if (byUpdated != 0) {
                    return byUpdated;
                }
                return Long.compare(b.tripId, a.tripId);
            }
        });
        return pending;
    }

    private static void writeStates(
            @NonNull Context context,
            @NonNull List<RecoveryState> states,
            boolean immediate) {
        SharedPreferences.Editor editor = prefs(context).edit();
        editor.remove(KEY_STATE_JSON);
        if (states.isEmpty()) {
            editor.remove(KEY_STATES_JSON);
        } else {
            editor.putString(KEY_STATES_JSON, TrackingRecoveryCodec.encode(states));
        }
        if (immediate) {
            editor.commit();
        } else {
            editor.apply();
        }
    }
}
