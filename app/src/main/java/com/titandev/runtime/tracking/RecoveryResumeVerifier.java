package com.titandev.runtime.tracking;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.titandev.runtime.domain.BoardingVerifier;
import com.titandev.runtime.domain.RouteMatcher;
import com.titandev.runtime.domain.RouteSnapper;

import java.util.ArrayList;
import java.util.List;

/**
 * Pure-Java validators for the first fresh fixes after a user selects Resume tracking.
 *
 * <p>The verifier anchors the progressive matcher at the persisted route progress (when
 * available), requires fresh/accurate fixes and rejects off-route, backward or opposite-
 * direction fixes. It never advances time counters or distance.</p>
 */
public final class RecoveryResumeVerifier {

    public enum Status {
        ACCEPTED,
        WAITING_FOR_FRESH_FIX,
        PENDING_CONFIRMATION,
        REJECTED_ROUTE,
        REJECTED_OFF_ROUTE,
        REJECTED_BACKWARD,
        REJECTED_OPPOSITE_DIRECTION
    }

    public static final class Result {
        @NonNull
        public final Status status;
        @NonNull
        public final BoardingVerifier.FixQuality fixQuality;
        @Nullable
        public final RouteSnapper.SnapResult snap;
        @Nullable
        public final RouteMatcher.MatchResult match;

        Result(
                @NonNull Status status,
                @NonNull BoardingVerifier.FixQuality fixQuality,
                @Nullable RouteSnapper.SnapResult snap,
                @Nullable RouteMatcher.MatchResult match) {
            this.status = status;
            this.fixQuality = fixQuality;
            this.snap = snap;
            this.match = match;
        }

        public boolean isAccepted() {
            return status == Status.ACCEPTED;
        }

        public boolean isFatalRejection() {
            return status == Status.REJECTED_ROUTE
                    || status == Status.REJECTED_OFF_ROUTE
                    || status == Status.REJECTED_BACKWARD
                    || status == Status.REJECTED_OPPOSITE_DIRECTION;
        }
    }

    private final BoardingVerifier.RouteGeometry geometry;
    private final RouteMatcher routeMatcher;
    private final boolean hasPersistedAnchor;
    private final double persistedAnchorMeters;
    private boolean anchored = false;

    public RecoveryResumeVerifier(
            @Nullable BoardingVerifier.RouteGeometry geometry,
            double persistedAnchorMeters,
            boolean hasPersistedAnchor) {
        this.geometry = geometry;
        List<RouteSnapper.StopNode> nodes = geometry != null
                ? geometry.mappedNodes : new ArrayList<RouteSnapper.StopNode>();
        List<com.titandev.runtime.domain.LatLngPoint> polyline = geometry != null
                ? geometry.polyline : new ArrayList<com.titandev.runtime.domain.LatLngPoint>();
        this.routeMatcher = new RouteMatcher(polyline, nodes);
        this.hasPersistedAnchor = hasPersistedAnchor
                && geometry != null
                && !geometry.mappedNodes.isEmpty()
                && Double.isFinite(persistedAnchorMeters)
                && persistedAnchorMeters >= 0.0
                && persistedAnchorMeters <= routeMatcher.getTotalLengthMeters() + 0.5;
        this.persistedAnchorMeters = Math.max(0.0, Math.min(
                routeMatcher.getTotalLengthMeters(), persistedAnchorMeters));
    }

    @NonNull
    public RouteMatcher getRouteMatcher() {
        return routeMatcher;
    }

    public boolean hasUsableGeometry() {
        return geometry != null && !geometry.mappedNodes.isEmpty()
                && routeMatcher.getTotalLengthMeters() > 0.0;
    }

    @NonNull
    public Result verify(@Nullable BoardingVerifier.FixSample fix, long nowMillis) {
        if (geometry == null || geometry.mappedNodes.isEmpty()
                || routeMatcher.getTotalLengthMeters() <= 0.0) {
            return new Result(Status.REJECTED_ROUTE,
                    BoardingVerifier.FixQuality.INVALID_COORDINATES, null, null);
        }
        BoardingVerifier.FixQuality quality =
                BoardingVerifier.checkFreshnessAndAccuracy(fix, nowMillis);
        if (quality != BoardingVerifier.FixQuality.OK) {
            // Stale/inaccurate fixes are ignored; the resumed session stays in its safe
            // waiting state until a fresh fix is available.
            return new Result(Status.WAITING_FOR_FRESH_FIX, quality, null, null);
        }
        if (fix == null) {
            return new Result(Status.WAITING_FOR_FRESH_FIX,
                    BoardingVerifier.FixQuality.INVALID_COORDINATES, null, null);
        }
        double speedKmh = fix.hasSpeed() && Double.isFinite(fix.speedKmh)
                ? Math.max(0.0, fix.speedKmh) : 0.0;
        if (hasPersistedAnchor && !anchored) {
            routeMatcher.anchorAt(persistedAnchorMeters, nowMillis);
            anchored = true;
        }
        RouteMatcher.MatchResult match = routeMatcher.match(
                fix.latitude,
                fix.longitude,
                fix.accuracyMeters,
                speedKmh,
                fix.timestampMillis);
        switch (match.status) {
            case NO_GEOMETRY:
                return new Result(Status.REJECTED_ROUTE, quality, match.snap, match);
            case OFF_ROUTE:
                return new Result(Status.REJECTED_OFF_ROUTE, quality, match.snap, match);
            case REJECTED_BACKWARD:
                return new Result(Status.REJECTED_BACKWARD, quality, match.snap, match);
            case RECOVERY_PENDING:
                if (isOppositeDirection(fix, speedKmh, match.snap)) {
                    return new Result(Status.REJECTED_OPPOSITE_DIRECTION,
                            quality, match.snap, match);
                }
                return new Result(Status.PENDING_CONFIRMATION, quality, match.snap, match);
            case ACCEPTED:
            case ACCEPTED_RECOVERY:
            default:
                if (isOppositeDirection(fix, speedKmh, match.snap)) {
                    return new Result(Status.REJECTED_OPPOSITE_DIRECTION,
                            quality, match.snap, match);
                }
                return new Result(Status.ACCEPTED, quality, match.snap, match);
        }
    }

    private boolean isOppositeDirection(
            @NonNull BoardingVerifier.FixSample fix,
            double speedKmh,
            @Nullable RouteSnapper.SnapResult snap) {
        if (snap == null) {
            return false;
        }
        if (speedKmh < BoardingVerifier.DEFAULT_MIN_DEPARTURE_SPEED_KMH) {
            return false;
        }
        if (!fix.hasBearing() || Double.isNaN(fix.bearingDegrees)) {
            return false;
        }
        double tangent = geometry.tangentBearingDegrees(snap.currentSegmentIndex);
        if (Double.isNaN(tangent)) {
            return false;
        }
        return !BoardingVerifier.isDirectionConsistent(fix.bearingDegrees, tangent);
    }
}
