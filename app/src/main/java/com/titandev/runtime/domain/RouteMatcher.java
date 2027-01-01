package com.titandev.runtime.domain;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Stateful progressive route matcher used by live tracking.
 *
 * <p>Unlike {@link RouteSnapper#snap}, which searches the entire polyline on every call,
 * this matcher keeps the previously accepted progress/segment and searches a bounded
 * backward/forward window around it. It rejects backward noise moves and implausibly large
 * forward jumps, detects off-route fixes using an accuracy-adjusted threshold, and requires
 * consecutive consistent fixes before recovering from a long jump, loop or route rejoin.</p>
 *
 * <p>When a route has no polyline geometry but at least two mapped stop nodes, the ordered
 * stop coordinates are used as the minimum matching geometry.</p>
 */
public final class RouteMatcher {

    public static final double DEFAULT_OFF_ROUTE_THRESHOLD_METERS = 120.0;
    public static final double MIN_BACKWARD_TOLERANCE_METERS = 15.0;
    public static final double MAX_ACCURACY_THRESHOLD_INFLATION_METERS = 120.0;
    public static final double MIN_FORWARD_WINDOW_METERS = 180.0;
    public static final int RECOVERY_CONFIRMATIONS = 2;

    public enum MatchStatus {
        ACCEPTED,
        ACCEPTED_RECOVERY,
        OFF_ROUTE,
        RECOVERY_PENDING,
        REJECTED_BACKWARD,
        NO_GEOMETRY
    }

    public static final class MatchResult {
        @NonNull
        public final MatchStatus status;
        public final boolean accepted;
        public final boolean offRoute;
        @NonNull
        public final RouteSnapper.SnapResult snap;
        public final double effectiveOffRouteThresholdMeters;
        public final double forwardStepMeters;

        MatchResult(
                @NonNull MatchStatus status,
                boolean accepted,
                boolean offRoute,
                @NonNull RouteSnapper.SnapResult snap,
                double effectiveOffRouteThresholdMeters,
                double forwardStepMeters) {
            this.status = status;
            this.accepted = accepted;
            this.offRoute = offRoute;
            this.snap = snap;
            this.effectiveOffRouteThresholdMeters = effectiveOffRouteThresholdMeters;
            this.forwardStepMeters = forwardStepMeters;
        }
    }

    private final List<LatLngPoint> polyline;
    private final List<RouteSnapper.StopNode> stops;
    private final double baseOffRouteThresholdMeters;
    private final double[] segmentLengths;
    private final double[] cumulativeLengths;
    private final double totalLengthMeters;

    private boolean initialized = false;
    private boolean offRouteState = false;
    private double lastAlongMeters = 0.0;
    private int lastSegmentIndex = 0;
    private long lastTimestampMillis = 0L;
    private boolean hasPendingRecovery = false;
    private double pendingRecoveryAlongMeters = 0.0;
    private int pendingRecoveryCount = 0;

    public RouteMatcher(
            @Nullable List<LatLngPoint> polyline,
            @Nullable List<RouteSnapper.StopNode> stops) {
        this(polyline, stops, DEFAULT_OFF_ROUTE_THRESHOLD_METERS);
    }

    public RouteMatcher(
            @Nullable List<LatLngPoint> polyline,
            @Nullable List<RouteSnapper.StopNode> stops,
            double baseOffRouteThresholdMeters) {
        this.stops = stops != null
                ? Collections.unmodifiableList(new ArrayList<>(stops))
                : Collections.emptyList();
        List<LatLngPoint> effectivePolyline = new ArrayList<>();
        if (polyline != null) {
            effectivePolyline.addAll(polyline);
        }
        if (effectivePolyline.size() < 2 && this.stops.size() >= 2) {
            // Fall back to the match-target stop chain when no usable polyline exists.
            effectivePolyline.clear();
            for (RouteSnapper.StopNode stop : this.stops) {
                if (stop != null && stop.isGpsMatchTarget()) {
                    effectivePolyline.add(new LatLngPoint(stop.latitude, stop.longitude));
                }
            }
        }
        this.polyline = Collections.unmodifiableList(effectivePolyline);
        this.baseOffRouteThresholdMeters = baseOffRouteThresholdMeters > 0.0
                ? baseOffRouteThresholdMeters : DEFAULT_OFF_ROUTE_THRESHOLD_METERS;
        int segmentCount = Math.max(0, this.polyline.size() - 1);
        this.segmentLengths = new double[segmentCount];
        this.cumulativeLengths = new double[segmentCount + 1];
        double total = 0.0;
        for (int i = 0; i < segmentCount; i++) {
            double len = GeoMath.haversineMeters(
                    this.polyline.get(i), this.polyline.get(i + 1));
            segmentLengths[i] = len;
            cumulativeLengths[i] = total;
            total += len;
        }
        cumulativeLengths[segmentCount] = total;
        this.totalLengthMeters = total;
    }

    public void reset() {
        initialized = false;
        offRouteState = false;
        lastAlongMeters = 0.0;
        lastSegmentIndex = 0;
        lastTimestampMillis = 0L;
        hasPendingRecovery = false;
        pendingRecoveryAlongMeters = 0.0;
        pendingRecoveryCount = 0;
    }

    /**
     * Anchors the matcher at a known along-route position (for example the verified boarding
     * stop) so that the first active fix is matched locally instead of globally snapping to a
     * different overlapping segment of the route.
     *
     * @return true when usable geometry exists and the anchor was applied
     */
    public boolean anchorAt(double alongRouteMeters, long timestampMillis) {
        if (!hasGeometry()) {
            return false;
        }
        initialized = true;
        offRouteState = false;
        lastAlongMeters = Math.max(0.0, Math.min(totalLengthMeters, alongRouteMeters));
        lastSegmentIndex = segmentIndexForAlong(lastAlongMeters);
        lastTimestampMillis = timestampMillis;
        clearPendingRecovery();
        return true;
    }

    public boolean isInitialized() {
        return initialized;
    }

    public boolean isOffRoute() {
        return offRouteState;
    }

    public double getLastAlongRouteMeters() {
        return lastAlongMeters;
    }

    public int getLastSegmentIndex() {
        return lastSegmentIndex;
    }

    public double getTotalLengthMeters() {
        return totalLengthMeters;
    }

    /**
     * Attempts to progressively match one accepted-quality GPS coordinate.
     *
     * @param accuracyMeters accuracy of the fix (used for the off-route threshold and jitter)
     * @param speedKmh       sanitized speed (used to bound plausible forward movement)
     * @param timestampMillis fix timestamp in milliseconds
     */
    @NonNull
    public MatchResult match(
            double latitude,
            double longitude,
            double accuracyMeters,
            double speedKmh,
            long timestampMillis) {
        if (!GeoMath.isValidCoordinate(latitude, longitude)) {
            RouteSnapper.SnapResult invalidSnap = new RouteSnapper.SnapResult(
                    0.0, 0.0, Double.MAX_VALUE, 0, -1, 0.0, true);
            return new MatchResult(MatchStatus.OFF_ROUTE, false, true, invalidSnap,
                    baseOffRouteThresholdMeters, 0.0);
        }
        if (!hasGeometry()) {
            RouteSnapper.SnapResult empty = new RouteSnapper.SnapResult(
                    0.0, 0.0, Double.MAX_VALUE, 0, nearestStopIndex(latitude, longitude),
                    0.0, true);
            return new MatchResult(MatchStatus.NO_GEOMETRY, false, true, empty,
                    baseOffRouteThresholdMeters, 0.0);
        }

        double safeAccuracy = Double.isNaN(accuracyMeters) || accuracyMeters <= 0.0
                ? 10.0 : Math.min(accuracyMeters, 200.0);
        double threshold = effectiveOffRouteThreshold(safeAccuracy);
        Candidate global = projectOnSegments(latitude, longitude, 0, polyline.size() - 2);

        if (!initialized) {
            RouteSnapper.SnapResult snap = buildSnap(
                    global, latitude, longitude, global.alongMeters, false);
            if (global.distanceMeters > threshold) {
                offRouteState = true;
                return new MatchResult(MatchStatus.OFF_ROUTE, false, true, snap, threshold, 0.0);
            }
            initialized = true;
            offRouteState = false;
            lastAlongMeters = global.alongMeters;
            lastSegmentIndex = global.segmentIndex;
            lastTimestampMillis = timestampMillis;
            clearPendingRecovery();
            return new MatchResult(MatchStatus.ACCEPTED, true, false, snap, threshold, 0.0);
        }

        long dtMillis = timestampMillis - lastTimestampMillis;
        double dtSec = dtMillis > 0L ? Math.min(30.0, dtMillis / 1000.0) : 3.0;
        double safeSpeed = Double.isNaN(speedKmh) || speedKmh < 0.0 ? 0.0 : speedKmh;
        double speedMps = safeSpeed / 3.6;
        double forwardWindow = Math.max(
                MIN_FORWARD_WINDOW_METERS,
                Math.max(safeAccuracy * 3.0 + 40.0, speedMps * dtSec * 2.5 + 70.0));
        forwardWindow = Math.min(forwardWindow, 1500.0);
        double backwardTolerance = Math.max(
                MIN_BACKWARD_TOLERANCE_METERS, safeAccuracy * 0.5 + 5.0);
        double windowStart = Math.max(0.0, lastAlongMeters - backwardTolerance);
        double windowEnd = Math.min(totalLengthMeters, lastAlongMeters + forwardWindow);

        Candidate local = findBestCandidateInRange(latitude, longitude, windowStart, windowEnd);

        if (!offRouteState && local != null && local.distanceMeters <= threshold) {
            if (local.alongMeters < lastAlongMeters - 0.5) {
                // Backward movement or backward GPS noise is held, never accepted as progress.
                RouteSnapper.SnapResult snap = buildSnap(
                        local, latitude, longitude, lastAlongMeters, false);
                return new MatchResult(
                        MatchStatus.REJECTED_BACKWARD, false, false, snap, threshold, 0.0);
            }
            double candidateAlong = Math.max(lastAlongMeters, local.alongMeters);
            double step = Math.max(0.0, candidateAlong - lastAlongMeters);
            double maxAdvance = Math.max(150.0,
                    Math.max(safeAccuracy * 2.5 + 50.0, speedMps * dtSec * 2.5 + 80.0));
            if (step > maxAdvance) {
                // Large forward jump inside the window still needs confirmation.
                return handleRecoveryCandidate(
                        local, latitude, longitude, threshold, timestampMillis);
            }
            lastAlongMeters = candidateAlong;
            lastSegmentIndex = local.segmentIndex;
            lastTimestampMillis = timestampMillis;
            offRouteState = false;
            clearPendingRecovery();
            RouteSnapper.SnapResult snap = buildSnap(
                    local, latitude, longitude, candidateAlong, false);
            return new MatchResult(MatchStatus.ACCEPTED, true, false, snap, threshold, step);
        }

        if (global.distanceMeters > threshold) {
            offRouteState = true;
            clearPendingRecovery();
            RouteSnapper.SnapResult snap = buildSnap(
                    global, latitude, longitude, global.alongMeters, true);
            return new MatchResult(MatchStatus.OFF_ROUTE, false, true, snap, threshold, 0.0);
        }

        // Separate a backward candidate from a genuine forward jump. On a loop or overlapping
        // route geometry the absolute nearest projection can be a previously-passed segment,
        // so prefer the nearest forward projection when one exists within the off-route limit.
        Candidate forwardGlobal = projectForward(latitude, longitude, lastAlongMeters);
        boolean hasForwardCandidate = forwardGlobal != null
                && forwardGlobal.distanceMeters <= threshold
                && forwardGlobal.alongMeters >= lastAlongMeters - 0.5;
        if (!hasForwardCandidate) {
            if (global.alongMeters < lastAlongMeters - 0.5) {
                RouteSnapper.SnapResult snap = buildSnap(
                        global, latitude, longitude, lastAlongMeters, false);
                return new MatchResult(
                        MatchStatus.REJECTED_BACKWARD, false, false, snap, threshold, 0.0);
            }
            // global itself is forward but beyond the forward projection window/limit.
            forwardGlobal = global;
        }

        // Local window found nothing on-route but the route continues elsewhere ahead:
        // a loop, long jump or rejoin. Require consecutive consistent fixes.
        return handleRecoveryCandidate(
                forwardGlobal, latitude, longitude, threshold, timestampMillis);
    }

    private MatchResult handleRecoveryCandidate(
            @NonNull Candidate candidate,
            double latitude,
            double longitude,
            double threshold,
            long timestampMillis) {
        if (candidate.alongMeters < lastAlongMeters - 0.5) {
            RouteSnapper.SnapResult snap = buildSnap(
                    candidate, latitude, longitude, lastAlongMeters, false);
            return new MatchResult(
                    MatchStatus.REJECTED_BACKWARD, false, false, snap, threshold, 0.0);
        }
        boolean consistent = hasPendingRecovery
                && Math.abs(candidate.alongMeters - pendingRecoveryAlongMeters) <= 60.0;
        if (consistent) {
            pendingRecoveryCount++;
            pendingRecoveryAlongMeters = candidate.alongMeters;
        } else {
            hasPendingRecovery = true;
            pendingRecoveryAlongMeters = candidate.alongMeters;
            pendingRecoveryCount = 1;
        }
        if (pendingRecoveryCount >= RECOVERY_CONFIRMATIONS) {
            double clampedAlong = Math.max(lastAlongMeters, candidate.alongMeters);
            double step = clampedAlong - lastAlongMeters;
            lastAlongMeters = clampedAlong;
            lastSegmentIndex = candidate.segmentIndex;
            lastTimestampMillis = timestampMillis;
            offRouteState = false;
            clearPendingRecovery();
            RouteSnapper.SnapResult snap = buildSnap(
                    candidate, latitude, longitude, clampedAlong, false);
            return new MatchResult(
                    MatchStatus.ACCEPTED_RECOVERY, true, false, snap, threshold, step);
        }
        RouteSnapper.SnapResult snap = buildSnap(
                candidate, latitude, longitude, candidate.alongMeters, false);
        // Recovery is a quality state, not an off-route state: callers must not reject the
        // candidate as off-route while consecutive rejoin confirmations are pending.
        return new MatchResult(
                MatchStatus.RECOVERY_PENDING, false, false, snap, threshold, 0.0);
    }

    public double effectiveOffRouteThreshold(double accuracyMeters) {
        double safe = Double.isNaN(accuracyMeters) || accuracyMeters <= 0.0 ? 0.0 : accuracyMeters;
        double inflation = Math.max(0.0, safe - 15.0) * 1.5;
        inflation = Math.min(inflation, MAX_ACCURACY_THRESHOLD_INFLATION_METERS);
        return baseOffRouteThresholdMeters + inflation;
    }

    private boolean hasGeometry() {
        return polyline.size() >= 2 && totalLengthMeters > 0.0;
    }

    private int segmentIndexForAlong(double alongMeters) {
        int segmentCount = Math.max(0, polyline.size() - 1);
        if (segmentCount <= 0) {
            return 0;
        }
        for (int i = 0; i < segmentCount; i++) {
            if (cumulativeLengths[i + 1] >= alongMeters) {
                return i;
            }
        }
        return segmentCount - 1;
    }

    private void clearPendingRecovery() {
        hasPendingRecovery = false;
        pendingRecoveryAlongMeters = 0.0;
        pendingRecoveryCount = 0;
    }

    @Nullable
    private Candidate findBestCandidateInRange(
            double latitude,
            double longitude,
            double startMeters,
            double endMeters) {
        if (endMeters < startMeters) {
            return null;
        }
        int segmentCount = polyline.size() - 1;
        int firstSegment = 0;
        int lastSegment = segmentCount - 1;
        // Narrow to segments intersecting [start, end].
        for (int i = 0; i < segmentCount; i++) {
            double segEnd = cumulativeLengths[i + 1];
            if (segEnd >= startMeters) {
                firstSegment = i;
                break;
            }
        }
        for (int i = segmentCount - 1; i >= 0; i--) {
            if (cumulativeLengths[i] <= endMeters) {
                lastSegment = i;
                break;
            }
        }
        Candidate best = null;
        LatLngPoint pos = new LatLngPoint(latitude, longitude);
        for (int i = firstSegment; i <= lastSegment; i++) {
            GeoMath.SegmentProjection proj = GeoMath.projectPointToSegment(
                    pos, polyline.get(i), polyline.get(i + 1));
            double along = cumulativeLengths[i] + proj.fractionOnSegment * segmentLengths[i];
            if (along < startMeters - 0.5 || along > endMeters + 0.5) {
                continue;
            }
            if (best == null || proj.distanceMeters < best.distanceMeters) {
                best = new Candidate(i, proj.distanceMeters, along);
            }
        }
        return best;
    }

    /**
     * Nearest projection among segments at or ahead of {@code minimumAlongMeters}. Used to
     * disambiguate overlapping loops where the absolute nearest segment lies in the past.
     */
    @Nullable
    private Candidate projectForward(double latitude, double longitude, double minimumAlongMeters) {
        int segmentCount = polyline.size() - 1;
        LatLngPoint pos = new LatLngPoint(latitude, longitude);
        Candidate best = null;
        for (int i = 0; i < segmentCount; i++) {
            if (cumulativeLengths[i + 1] < minimumAlongMeters - 0.5) {
                continue;
            }
            GeoMath.SegmentProjection proj = GeoMath.projectPointToSegment(
                    pos, polyline.get(i), polyline.get(i + 1));
            double along = cumulativeLengths[i] + proj.fractionOnSegment * segmentLengths[i];
            if (along < minimumAlongMeters - 0.5) {
                continue;
            }
            if (best == null || proj.distanceMeters < best.distanceMeters) {
                best = new Candidate(i, proj.distanceMeters, along);
            }
        }
        return best;
    }

    @NonNull
    private Candidate projectOnSegments(double latitude, double longitude, int first, int last) {
        LatLngPoint pos = new LatLngPoint(latitude, longitude);
        Candidate best = null;
        for (int i = first; i <= last; i++) {
            GeoMath.SegmentProjection proj = GeoMath.projectPointToSegment(
                    pos, polyline.get(i), polyline.get(i + 1));
            double along = cumulativeLengths[i] + proj.fractionOnSegment * segmentLengths[i];
            if (best == null || proj.distanceMeters < best.distanceMeters) {
                best = new Candidate(i, proj.distanceMeters, along);
            }
        }
        if (best == null) {
            best = new Candidate(0, Double.MAX_VALUE, 0.0);
        }
        return best;
    }

    @NonNull
    private RouteSnapper.SnapResult buildSnap(
            @NonNull Candidate candidate,
            double latitude,
            double longitude,
            double alongMetersForProgress,
            boolean offRoute) {
        double progress = totalLengthMeters > 0.0
                ? Math.max(0.0, Math.min(1.0, alongMetersForProgress / totalLengthMeters))
                : 0.0;
        int nearestStop = nearestStopIndex(latitude, longitude);
        double nearestStopDist = nearestStop == -1
                ? 0.0
                : GeoMath.haversineMeters(
                        latitude, longitude,
                        stops.get(nearestStop).latitude, stops.get(nearestStop).longitude);
        return new RouteSnapper.SnapResult(
                progress,
                nearestStopDist,
                candidate.distanceMeters,
                candidate.segmentIndex,
                nearestStop,
                Math.max(0.0, alongMetersForProgress) / 1000.0,
                offRoute);
    }

    private int nearestStopIndex(double latitude, double longitude) {
        if (stops.isEmpty()) {
            return -1;
        }
        int nearest = -1;
        double best = Double.MAX_VALUE;
        for (int i = 0; i < stops.size(); i++) {
            RouteSnapper.StopNode stop = stops.get(i);
            if (stop == null || !stop.isGpsMatchTarget()) {
                continue;
            }
            double d = GeoMath.haversineMeters(
                    latitude, longitude, stop.latitude, stop.longitude);
            if (d < best) {
                best = d;
                nearest = i;
            }
        }
        return nearest;
    }

    private static final class Candidate {
        final int segmentIndex;
        final double distanceMeters;
        final double alongMeters;

        Candidate(int segmentIndex, double distanceMeters, double alongMeters) {
            this.segmentIndex = segmentIndex;
            this.distanceMeters = distanceMeters;
            this.alongMeters = alongMeters;
        }
    }
}
