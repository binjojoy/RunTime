package com.titandev.runtime.tracking;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.titandev.runtime.domain.BoardingVerifier;
import com.titandev.runtime.domain.JourneyStatus;
import com.titandev.runtime.domain.StopAlightDecision;
import com.titandev.runtime.domain.StopCoordinatePolicy;
import com.titandev.runtime.domain.TrackingQuality;

import java.util.List;

/**
 * Pure-Java rules for preserving and safely re-evaluating a pending Stop Trip / alighting
 * choice across process death.
 *
 * <p>A stored candidate is never proof of the current position. Structural validation discards
 * invalid, mismatched or stale requests, and after the fresh-fix recovery gate the current stop
 * state is re-evaluated through {@link StopAlightDecision}. Generic requests (no intermediate
 * candidate) never gain a stop name or alighting stop ID.</p>
 */
public final class PendingStopRecoveryPolicy {

    /**
     * Maximum elapsed time between the original Stop Trip tap and verified restoration.
     * Older requests are treated as stale and cleared instead of showing a misleading prompt.
     */
    public static final long MAX_PENDING_REQUEST_AGE_MILLIS = 15L * 60L * 1000L;

    public enum Outcome {
        /** No pending Stop Trip / alighting request was stored. */
        NONE,
        /** A structurally valid mapped intermediate alighting candidate may be re-evaluated. */
        VALID_ALIGHT_CANDIDATE,
        /** A generic stop recording / keep tracking choice with no alighting stop. */
        VALID_GENERIC_CONFIRMATION,
        /** A stored request existed but was invalid, stale, changed or no longer supported. */
        DISCARDED
    }

    public enum ClearReason {
        NONE,
        ROUTE_MISMATCH,
        INVALID_REQUEST,
        STALE_REQUEST,
        INVALID_CANDIDATE,
        STOP_MISSING,
        STOP_CHANGED,
        EVIDENCE_INADEQUATE
    }

    /**
     * Minimal stop identity used to verify that the stored candidate still names the same
     * mapped stop at the same route index.
     */
    public static final class StopInfo {
        @Nullable
        public final String stopId;
        @Nullable
        public final String stopName;
        public final boolean mapped;
        @Nullable
        public final String coordinateStatus;

        public StopInfo(@Nullable String stopId, @Nullable String stopName, boolean mapped) {
            this(stopId, stopName, mapped, null);
        }

        public StopInfo(
                @Nullable String stopId,
                @Nullable String stopName,
                boolean mapped,
                @Nullable String coordinateStatus) {
            this.stopId = stopId;
            this.stopName = stopName;
            this.mapped = mapped;
            this.coordinateStatus = coordinateStatus;
        }

        public boolean isGpsMatchTarget() {
            return mapped && StopCoordinatePolicy.isQualityMatchable(coordinateStatus);
        }
    }

    /**
     * Pending request details without any Android or storage dependency.
     */
    public static final class PendingRequest {
        public final boolean alightCandidate;
        public final int alightStopIndex;
        @Nullable
        public final String alightStopId;
        @Nullable
        public final String alightStopName;
        public final long requestMillis;

        private PendingRequest(
                boolean alightCandidate,
                int alightStopIndex,
                @Nullable String alightStopId,
                @Nullable String alightStopName,
                long requestMillis) {
            this.alightCandidate = alightCandidate;
            this.alightStopIndex = alightStopIndex;
            this.alightStopId = alightStopId;
            this.alightStopName = alightStopName;
            this.requestMillis = requestMillis;
        }

        @NonNull
        public static PendingRequest generic(long requestMillis) {
            return new PendingRequest(false, -1, null, null, requestMillis);
        }

        @NonNull
        public static PendingRequest alight(
                int stopIndex,
                @Nullable String stopId,
                @Nullable String stopName,
                long requestMillis) {
            return new PendingRequest(true, stopIndex, stopId, stopName, requestMillis);
        }
    }

    public static final class Decision {
        @NonNull
        public final Outcome outcome;
        @NonNull
        public final ClearReason clearReason;
        @Nullable
        public final PendingRequest request;

        private Decision(
                @NonNull Outcome outcome,
                @NonNull ClearReason clearReason,
                @Nullable PendingRequest request) {
            this.outcome = outcome;
            this.clearReason = clearReason;
            this.request = request;
        }

        public boolean hasPendingRequest() {
            return outcome != Outcome.NONE;
        }

        public boolean canRestore() {
            return outcome == Outcome.VALID_ALIGHT_CANDIDATE
                    || outcome == Outcome.VALID_GENERIC_CONFIRMATION;
        }
    }

    private PendingStopRecoveryPolicy() {
    }

    @Nullable
    public static PendingRequest fromSnapshot(
            @Nullable TrackingRecoveryStore.RecoveryState state) {
        if (state == null || !state.stopConfirmationPending) {
            return null;
        }
        if (state.pendingAlightCandidate) {
            return PendingRequest.alight(
                    state.pendingAlightStopIndex,
                    state.pendingAlightStopId,
                    state.pendingAlightStopName,
                    state.pendingStopRequestMillis);
        }
        return PendingRequest.generic(state.pendingStopRequestMillis);
    }

    public static void writeToSnapshot(
            @Nullable TrackingRecoveryStore.RecoveryState state,
            @Nullable PendingRequest request) {
        if (state == null) {
            return;
        }
        boolean pending = request != null;
        state.stopConfirmationPending = pending;
        state.pendingAlightCandidate = pending && request.alightCandidate;
        state.pendingAlightStopIndex = pending && request.alightCandidate
                ? request.alightStopIndex : -1;
        state.pendingAlightStopId = pending && request.alightCandidate
                ? request.alightStopId : null;
        state.pendingAlightStopName = pending && request.alightCandidate
                ? request.alightStopName : null;
        state.pendingStopRequestMillis = pending ? request.requestMillis : 0L;
    }

    /**
     * Validates the stored pending request without using it as proof of the current position.
     */
    @NonNull
    public static Decision validateStored(
            @Nullable PendingRequest request,
            @Nullable String snapshotRouteId,
            @Nullable String loadedRouteId,
            @Nullable List<StopInfo> stops,
            long nowMillis) {
        if (request == null) {
            return new Decision(Outcome.NONE, ClearReason.NONE, null);
        }
        String storedRoute = trim(snapshotRouteId);
        String loadedRoute = trim(loadedRouteId);
        if (loadedRoute.isEmpty()
                || (!storedRoute.isEmpty() && !storedRoute.equals(loadedRoute))) {
            return discarded(ClearReason.ROUTE_MISMATCH, request);
        }
        if (request.requestMillis <= 0L) {
            return discarded(ClearReason.INVALID_REQUEST, request);
        }
        if (nowMillis < request.requestMillis
                || nowMillis - request.requestMillis > MAX_PENDING_REQUEST_AGE_MILLIS) {
            return discarded(ClearReason.STALE_REQUEST, request);
        }
        if (stops == null || stops.isEmpty()) {
            return discarded(ClearReason.STOP_MISSING, request);
        }
        if (!request.alightCandidate) {
            // Generic stop request: never attach or invent an alighting stop.
            return new Decision(Outcome.VALID_GENERIC_CONFIRMATION, ClearReason.NONE, request);
        }
        if (stops == null || request.alightStopIndex < 0
                || request.alightStopIndex >= stops.size()) {
            return discarded(ClearReason.INVALID_CANDIDATE, request);
        }
        String storedStopId = trim(request.alightStopId);
        String storedStopName = trim(request.alightStopName);
        if (storedStopId.isEmpty() || storedStopName.isEmpty()) {
            return discarded(ClearReason.INVALID_CANDIDATE, request);
        }
        StopInfo stop = stops.get(request.alightStopIndex);
        if (stop == null || trim(stop.stopId).isEmpty()) {
            return discarded(ClearReason.STOP_MISSING, request);
        }
        if (!storedStopId.equals(trim(stop.stopId))) {
            return discarded(ClearReason.STOP_CHANGED, request);
        }
        if (!stop.isGpsMatchTarget()) {
            return discarded(ClearReason.STOP_CHANGED, request);
        }
        String currentName = trim(stop.stopName);
        if (currentName.isEmpty()) {
            currentName = trim(stop.stopId);
        }
        if (!storedStopName.equals(currentName)) {
            return discarded(ClearReason.STOP_CHANGED, request);
        }
        return new Decision(Outcome.VALID_ALIGHT_CANDIDATE, ClearReason.NONE, request);
    }

    /**
     * Re-evaluates a stored pending request against the fresh state after the recovery verifier
     * accepted a fresh fix. The candidate is kept only when the same intermediate mapped stop is
     * still supported by {@link StopAlightDecision}; otherwise it is cleared safely.
     */
    @NonNull
    public static Decision evaluateAfterFreshFix(
            @Nullable PendingRequest request,
            @Nullable String snapshotRouteId,
            @Nullable String loadedRouteId,
            @Nullable List<StopInfo> stops,
            @Nullable StopAlightDecision.Input freshInput,
            long nowMillis) {
        Decision stored = validateStored(
                request, snapshotRouteId, loadedRouteId, stops, nowMillis);
        if (!stored.canRestore()) {
            return stored;
        }
        if (freshInput == null || !isFreshGpsEvidenceHealthy(freshInput)) {
            return discarded(ClearReason.EVIDENCE_INADEQUATE, stored.request);
        }
        if (stored.outcome == Outcome.VALID_GENERIC_CONFIRMATION) {
            if (!freshInput.sessionActive || freshInput.finalizing
                    || freshInput.journeyStatus == null
                    || (freshInput.journeyStatus != JourneyStatus.ACTIVE
                    && freshInput.journeyStatus != JourneyStatus.PAUSED)) {
                return discarded(ClearReason.EVIDENCE_INADEQUATE, stored.request);
            }
            return stored;
        }
        StopAlightDecision.Result result = StopAlightDecision.evaluate(freshInput);
        if (result.confirmsAlighting()
                && result.stopIndex == stored.request.alightStopIndex
                && result.stopIndex == freshInput.matchedStopIndex) {
            return stored;
        }
        return discarded(ClearReason.EVIDENCE_INADEQUATE, stored.request);
    }

    private static boolean isFreshGpsEvidenceHealthy(@NonNull StopAlightDecision.Input input) {
        return input.gpsAvailable
                && input.trackingQuality == TrackingQuality.OK
                && !input.offRoute
                && Double.isFinite(input.accuracyMeters)
                && input.accuracyMeters > 0.0
                && input.accuracyMeters <= BoardingVerifier.MAX_ACCURACY_METERS;
    }

    @NonNull
    private static Decision discarded(
            @NonNull ClearReason reason, @NonNull PendingRequest request) {
        return new Decision(Outcome.DISCARDED, reason, request);
    }

    @NonNull
    private static String trim(@Nullable String value) {
        return value == null ? "" : value.trim();
    }
}
