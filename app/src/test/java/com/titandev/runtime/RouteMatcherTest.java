package com.titandev.runtime;

import com.titandev.runtime.domain.LatLngPoint;
import com.titandev.runtime.domain.RouteMatcher;
import com.titandev.runtime.domain.RouteSnapper;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * Tests for the stateful progressive route matcher.
 */
public class RouteMatcherTest {

    // Two-point straight corridor along latitude: ~1112 m long.
    private final List<LatLngPoint> corridor = Arrays.asList(
            new LatLngPoint(10.0000, 76.3000),
            new LatLngPoint(10.0100, 76.3000)
    );

    private final List<RouteSnapper.StopNode> stops = Collections.emptyList();

    private RouteMatcher matcher() {
        return new RouteMatcher(corridor, stops);
    }

    @Test
    public void firstMatch_initializesAndAcceptsOnRoutePoint() {
        RouteMatcher matcher = matcher();
        RouteMatcher.MatchResult result = matcher.match(10.0050, 76.3000, 5.0, 0.0, 1_000_000L);
        assertTrue(result.accepted);
        assertEquals(RouteMatcher.MatchStatus.ACCEPTED, result.status);
        assertFalse(result.offRoute);
        assertTrue(matcher.isInitialized());
    }

    @Test
    public void progressiveMatchesAdvanceAlongRoute() {
        RouteMatcher matcher = matcher();
        // First fix anchors the matcher near the midpoint.
        RouteMatcher.MatchResult first = matcher.match(10.0050, 76.3000, 5.0, 0.0, 1_000_000L);
        assertTrue(first.accepted);
        // Second fix further along the route with enough speed to widen the forward window.
        RouteMatcher.MatchResult second = matcher.match(10.0080, 76.3000, 5.0, 50.0, 1_100_000L);
        assertTrue(second.accepted);
        assertEquals(RouteMatcher.MatchStatus.ACCEPTED, second.status);
        assertFalse(second.offRoute);
        assertTrue(second.snap.progressFraction > first.snap.progressFraction);
    }

    @Test
    public void offRoutePoint_isFlaggedOffRoute() {
        RouteMatcher matcher = matcher();
        RouteMatcher.MatchResult first = matcher.match(10.0050, 76.3000, 5.0, 0.0, 1_000_000L);
        assertTrue(first.accepted);
        // ~1.1 km off route at latitude 10.
        RouteMatcher.MatchResult result = matcher.match(10.0050, 76.3100, 5.0, 0.0, 1_100_000L);
        assertTrue(result.offRoute);
        assertEquals(RouteMatcher.MatchStatus.OFF_ROUTE, result.status);
    }

    @Test
    public void reset_clearsProgress() {
        RouteMatcher matcher = matcher();
        matcher.match(10.0050, 76.3000, 5.0, 0.0, 1_000_000L);
        matcher.reset();
        assertFalse(matcher.isInitialized());
    }

    @Test
    public void effectiveOffRouteThreshold_inflatesWithAccuracy() {
        RouteMatcher matcher = new RouteMatcher(corridor, stops, 120.0);
        double base = matcher.effectiveOffRouteThreshold(5.0);
        double high = matcher.effectiveOffRouteThreshold(100.0);
        assertTrue(high > base);
        assertEquals(120.0, base, 1e-9);
    }

    @Test
    public void backwardNoise_isRejected() {
        RouteMatcher matcher = matcher();
        RouteMatcher.MatchResult first = matcher.match(10.0050, 76.3000, 5.0, 0.0, 1_000_000L);
        assertTrue(first.accepted);
        double before = matcher.getLastAlongRouteMeters();
        // ~55 m behind the anchor.
        RouteMatcher.MatchResult result = matcher.match(10.0045, 76.3000, 5.0, 0.0, 1_001_000L);
        assertEquals(RouteMatcher.MatchStatus.REJECTED_BACKWARD, result.status);
        assertFalse(result.accepted);
        assertFalse(result.offRoute);
        // Backward noise never advances the route progress.
        assertEquals(before, matcher.getLastAlongRouteMeters(), 1e-6);
    }

    @Test
    public void longJump_entersRecoveryPending_thenConfirms() {
        RouteMatcher matcher = matcher();
        matcher.match(10.0050, 76.3000, 5.0, 0.0, 1_000_000L);
        // ~497 m ahead over 5 s at 50 km/h: too large for a normal step.
        RouteMatcher.MatchResult pending = matcher.match(10.0095, 76.3000, 5.0, 50.0, 1_005_000L);
        assertEquals(RouteMatcher.MatchStatus.RECOVERY_PENDING, pending.status);
        assertFalse(pending.accepted);
        assertFalse(pending.offRoute);
        // A consistent second candidate confirms the recovery.
        RouteMatcher.MatchResult confirmed = matcher.match(10.0096, 76.3000, 5.0, 50.0, 1_010_000L);
        assertEquals(RouteMatcher.MatchStatus.ACCEPTED_RECOVERY, confirmed.status);
        assertTrue(confirmed.accepted);
        assertFalse(confirmed.offRoute);
    }

    @Test
    public void loopJump_prefersForwardProjectionOverBackward() {
        List<LatLngPoint> loop = Arrays.asList(
                new LatLngPoint(10.0000, 76.3000),
                new LatLngPoint(10.0100, 76.3000),
                new LatLngPoint(10.0100, 76.3100),
                new LatLngPoint(10.0000, 76.3100),
                new LatLngPoint(10.0000, 76.3000));
        RouteMatcher matcher = new RouteMatcher(loop, stops);
        matcher.match(10.0050, 76.3000, 5.0, 0.0, 1_000_000L);
        // Jumping back to the loop start must not be treated as backward noise;
        // the loop continues forward at the far end.
        RouteMatcher.MatchResult pending = matcher.match(10.0000, 76.3000, 5.0, 50.0, 1_005_000L);
        assertEquals(RouteMatcher.MatchStatus.RECOVERY_PENDING, pending.status);
        assertFalse(pending.offRoute);
        RouteMatcher.MatchResult confirmed = matcher.match(10.0000, 76.3005, 5.0, 50.0, 1_010_000L);
        assertEquals(RouteMatcher.MatchStatus.ACCEPTED_RECOVERY, confirmed.status);
        assertTrue(confirmed.accepted);
        assertTrue(confirmed.snap.progressFraction > 0.9);
    }

    @Test
    public void anchorAt_holdsProgressAcrossSignalLossGap() {
        RouteMatcher matcher = matcher();
        matcher.match(10.0050, 76.3000, 5.0, 0.0, 1_000_000L);
        double before = matcher.getLastAlongRouteMeters();
        // Simulate a gap re-anchor at the last accepted progress with a later timestamp.
        assertTrue(matcher.anchorAt(before, 1_130_000L));
        assertTrue(matcher.isInitialized());
        assertEquals(before, matcher.getLastAlongRouteMeters(), 1e-6);
        // A fix from the old location must not pull progress backward after the gap.
        RouteMatcher.MatchResult back = matcher.match(
                10.0045, 76.3000, 5.0, 0.0, 1_133_000L);
        assertEquals(RouteMatcher.MatchStatus.REJECTED_BACKWARD, back.status);
        assertFalse(back.accepted);
        assertEquals(before, matcher.getLastAlongRouteMeters(), 1e-6);
        // The next accepted local fix advances normally from the anchored position.
        RouteMatcher.MatchResult forward = matcher.match(
                10.0052, 76.3000, 5.0, 30.0, 1_136_000L);
        assertEquals(RouteMatcher.MatchStatus.ACCEPTED, forward.status);
        assertTrue(forward.accepted);
        assertTrue(matcher.getLastAlongRouteMeters() > before);
    }

    @Test
    public void gpsJitterAroundCurrentPosition_keepsProgressMonotonic() {
        RouteMatcher matcher = matcher();
        matcher.match(10.0050, 76.3000, 5.0, 0.0, 1_000_000L);
        double anchor = matcher.getLastAlongRouteMeters();
        RouteMatcher.MatchResult forwardJitter = matcher.match(
                10.00502, 76.3000, 5.0, 0.0, 1_003_000L);
        assertTrue(forwardJitter.accepted);
        double afterForward = matcher.getLastAlongRouteMeters();
        assertTrue(afterForward > anchor);
        assertTrue(afterForward <= anchor + 10.0);
        RouteMatcher.MatchResult backwardJitter = matcher.match(
                10.00498, 76.3000, 5.0, 0.0, 1_006_000L);
        assertEquals(RouteMatcher.MatchStatus.REJECTED_BACKWARD, backwardJitter.status);
        assertFalse(backwardJitter.accepted);
        assertEquals(afterForward, matcher.getLastAlongRouteMeters(), 1e-6);
        RouteMatcher.MatchResult nextForwardJitter = matcher.match(
                10.00505, 76.3000, 5.0, 0.0, 1_009_000L);
        assertTrue(nextForwardJitter.accepted);
        assertTrue(matcher.getLastAlongRouteMeters() >= afterForward);
        assertTrue(matcher.getLastAlongRouteMeters() <= anchor + 10.0);
    }
}
