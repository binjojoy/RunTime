package com.titandev.runtime.tracking;

import com.titandev.runtime.domain.BoardingVerifier;
import com.titandev.runtime.domain.LatLngPoint;

import org.junit.Test;

import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * Pure-Java tests for validating the first fresh fixes after a user-selected recovery resume.
 */
public class RecoveryResumeVerifierTest {

    private static final long T0 = 1_700_000_000_000L;

    private final List<LatLngPoint> corridor = Arrays.asList(
            new LatLngPoint(10.0000, 76.3000),
            new LatLngPoint(10.0200, 76.3000)
    );

    private final List<BoardingVerifier.StopInput> stops = Arrays.asList(
            new BoardingVerifier.StopInput("origin", true, 10.0000, 76.3000, 0.0),
            new BoardingVerifier.StopInput("middle", true, 10.0100, 76.3000, 1.112),
            new BoardingVerifier.StopInput("destination", true, 10.0200, 76.3000, 2.224)
    );

    private final BoardingVerifier.RouteGeometry geometry =
            BoardingVerifier.RouteGeometry.of(corridor, stops);

    private static BoardingVerifier.FixSample fix(
            long time,
            double lat,
            double lon,
            double accuracy,
            double speedKmh,
            double bearing) {
        return new BoardingVerifier.FixSample(time, lat, lon, accuracy, speedKmh, bearing);
    }

    @Test
    public void freshOnRouteForwardFix_isAccepted() {
        RecoveryResumeVerifier verifier =
                new RecoveryResumeVerifier(geometry, Double.NaN, false);

        RecoveryResumeVerifier.Result result = verifier.verify(
                fix(T0, 10.0050, 76.3000, 8.0, 25.0, 0.0), T0);

        assertEquals(RecoveryResumeVerifier.Status.ACCEPTED, result.status);
        assertTrue(result.isAccepted());
        assertFalse(result.isFatalRejection());
        assertEquals(BoardingVerifier.FixQuality.OK, result.fixQuality);
    }

    @Test
    public void missingGeometry_isRejectedAsRouteProblem() {
        BoardingVerifier.RouteGeometry empty =
                BoardingVerifier.RouteGeometry.of(null, java.util.Collections.emptyList());
        RecoveryResumeVerifier verifier =
                new RecoveryResumeVerifier(empty, 0.0, false);

        RecoveryResumeVerifier.Result result = verifier.verify(
                fix(T0, 10.0050, 76.3000, 8.0, 25.0, 0.0), T0);

        assertEquals(RecoveryResumeVerifier.Status.REJECTED_ROUTE, result.status);
        assertTrue(result.isFatalRejection());
        assertFalse(verifier.hasUsableGeometry());
    }

    @Test
    public void staleOrLowAccuracyFix_waitsWithoutChangingProgress() {
        RecoveryResumeVerifier verifier =
                new RecoveryResumeVerifier(geometry, 1_112.0, true);
        double anchorBefore = verifier.getRouteMatcher().getLastAlongRouteMeters();

        RecoveryResumeVerifier.Result stale = verifier.verify(
                fix(T0 - 120_000L, 10.0050, 76.3000, 8.0, 25.0, 0.0), T0);
        assertEquals(RecoveryResumeVerifier.Status.WAITING_FOR_FRESH_FIX, stale.status);
        assertEquals(BoardingVerifier.FixQuality.STALE_OR_FUTURE, stale.fixQuality);
        assertFalse(stale.isFatalRejection());

        RecoveryResumeVerifier.Result inaccurate = verifier.verify(
                fix(T0, 10.0050, 76.3000, 150.0, 25.0, 0.0), T0);
        assertEquals(RecoveryResumeVerifier.Status.WAITING_FOR_FRESH_FIX,
                inaccurate.status);
        assertEquals(BoardingVerifier.FixQuality.LOW_ACCURACY, inaccurate.fixQuality);

        RecoveryResumeVerifier.Result missingAccuracy = verifier.verify(
                fix(T0, 10.0050, 76.3000, Double.NaN, 25.0, 0.0), T0);
        assertEquals(RecoveryResumeVerifier.Status.WAITING_FOR_FRESH_FIX,
                missingAccuracy.status);

        // No fix was accepted, so the matcher has not moved or anchored at all.
        assertEquals(anchorBefore,
                verifier.getRouteMatcher().getLastAlongRouteMeters(), 1e-6);
        assertFalse(verifier.getRouteMatcher().isInitialized());
    }

    @Test
    public void offRouteFix_isRejected() {
        RecoveryResumeVerifier verifier =
                new RecoveryResumeVerifier(geometry, Double.NaN, false);

        RecoveryResumeVerifier.Result result = verifier.verify(
                fix(T0, 10.0100, 76.3100, 8.0, 25.0, 0.0), T0);

        assertEquals(RecoveryResumeVerifier.Status.REJECTED_OFF_ROUTE, result.status);
        assertTrue(result.isFatalRejection());
        assertFalse(result.isAccepted());
    }

    @Test
    public void fixBehindPersistedAnchor_isRejectedAsBackward() {
        double anchor = 1_112.0;
        RecoveryResumeVerifier verifier =
                new RecoveryResumeVerifier(geometry, anchor, true);

        // ~55 m behind the persisted midpoint anchor.
        RecoveryResumeVerifier.Result result = verifier.verify(
                fix(T0, 10.0095, 76.3000, 8.0, 25.0, 0.0), T0);

        assertEquals(RecoveryResumeVerifier.Status.REJECTED_BACKWARD, result.status);
        assertTrue(result.isFatalRejection());
        assertEquals(anchor,
                verifier.getRouteMatcher().getLastAlongRouteMeters(), 0.5);
    }

    @Test
    public void oppositeDirectionFix_isRejected() {
        RecoveryResumeVerifier verifier =
                new RecoveryResumeVerifier(geometry, Double.NaN, false);

        // Corridor runs north (bearing ~0); a fast southbound fix with matching heading.
        RecoveryResumeVerifier.Result result = verifier.verify(
                fix(T0, 10.0050, 76.3000, 8.0, 36.0, 180.0), T0);

        assertEquals(RecoveryResumeVerifier.Status.REJECTED_OPPOSITE_DIRECTION,
                result.status);
        assertTrue(result.isFatalRejection());
        assertFalse(result.isAccepted());
    }

    @Test
    public void slowOrBearinglessFix_onRoute_isStillAccepted() {
        RecoveryResumeVerifier verifier =
                new RecoveryResumeVerifier(geometry, Double.NaN, false);

        RecoveryResumeVerifier.Result noBearing = verifier.verify(
                fix(T0, 10.0050, 76.3000, 8.0, 36.0, Double.NaN), T0);
        assertEquals(RecoveryResumeVerifier.Status.ACCEPTED, noBearing.status);

        RecoveryResumeVerifier.Result slow = verifier.verify(
                fix(T0 + 2_000L, 10.0052, 76.3000, 8.0, 2.0, 180.0), T0 + 2_000L);
        assertEquals(RecoveryResumeVerifier.Status.ACCEPTED, slow.status);
    }

    @Test
    public void forwardJump_requiresConsistentSecondFixBeforeAcceptance() {
        RecoveryResumeVerifier verifier =
                new RecoveryResumeVerifier(geometry, 0.0, true);

        // ~1.9 km ahead over a short interval is an unverified jump.
        RecoveryResumeVerifier.Result pending = verifier.verify(
                fix(T0, 10.0170, 76.3000, 8.0, 50.0, 0.0), T0);
        assertEquals(RecoveryResumeVerifier.Status.PENDING_CONFIRMATION,
                pending.status);
        assertFalse(pending.isAccepted());
        assertFalse(pending.isFatalRejection());

        // A second consistent fix confirms recovery and advances from there.
        RecoveryResumeVerifier.Result confirmed = verifier.verify(
                fix(T0 + 1_000L, 10.0171, 76.3000, 8.0, 50.0, 0.0), T0 + 1_000L);
        assertEquals(RecoveryResumeVerifier.Status.ACCEPTED, confirmed.status);
        assertTrue(confirmed.isAccepted());
        assertTrue(verifier.getRouteMatcher().getLastAlongRouteMeters() > 1_800.0);
    }

    @Test
    public void persistedAnchor_isAppliedOnFirstFreshVerificationFix() {
        double anchor = 1_112.0;
        RecoveryResumeVerifier verifier =
                new RecoveryResumeVerifier(geometry, anchor, true);

        RecoveryResumeVerifier.Result result = verifier.verify(
                fix(T0, 10.0101, 76.3000, 8.0, 25.0, 0.0), T0);

        assertEquals(RecoveryResumeVerifier.Status.ACCEPTED, result.status);
        assertTrue(verifier.getRouteMatcher().isInitialized());
        assertTrue(verifier.getRouteMatcher().getLastAlongRouteMeters() >= anchor);
        assertTrue(verifier.getRouteMatcher().getLastAlongRouteMeters() < anchor + 100.0);
    }

    @Test
    public void invalidPersistedAnchorValue_isIgnoredSafely() {
        RecoveryResumeVerifier verifier =
                new RecoveryResumeVerifier(geometry, -50.0, true);
        RecoveryResumeVerifier.Result result = verifier.verify(
                fix(T0, 10.0050, 76.3000, 8.0, 25.0, 0.0), T0);
        assertEquals(RecoveryResumeVerifier.Status.ACCEPTED, result.status);
        assertTrue(verifier.getRouteMatcher().getLastAlongRouteMeters() > 0.0);

        RecoveryResumeVerifier overAnchor =
                new RecoveryResumeVerifier(geometry, 999_999.0, true);
        RecoveryResumeVerifier.Result overResult = overAnchor.verify(
                fix(T0, 10.0050, 76.3000, 8.0, 25.0, 0.0), T0);
        assertEquals(RecoveryResumeVerifier.Status.ACCEPTED, overResult.status);
    }
}
