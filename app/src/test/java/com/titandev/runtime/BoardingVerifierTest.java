package com.titandev.runtime;

import com.titandev.runtime.domain.BoardingVerifier;
import com.titandev.runtime.domain.LatLngPoint;
import com.titandev.runtime.domain.RouteSnapper;

import org.junit.Test;

import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

public class BoardingVerifierTest {

    private static final double STOP_RADIUS_METERS = 80.0;
    private static final long T0 = 1_700_000_000_000L;

    private final List<LatLngPoint> corridor = Arrays.asList(
            new LatLngPoint(10.0000, 76.3000),
            new LatLngPoint(10.0200, 76.3000)
    );

    private final List<BoardingVerifier.StopInput> stops = Arrays.asList(
            new BoardingVerifier.StopInput("s0_origin", true, 10.0000, 76.3000, 0.0),
            new BoardingVerifier.StopInput("s1_intermediate", true, 10.0050, 76.3000, 0.555),
            new BoardingVerifier.StopInput("s2_unmapped", false, 0.0, 0.0, 1.11),
            new BoardingVerifier.StopInput("s3_intermediate", true, 10.0150, 76.3000, 1.665),
            new BoardingVerifier.StopInput("s4_destination", true, 10.0200, 76.3000, 2.22)
    );

    private final BoardingVerifier.RouteGeometry geometry =
            BoardingVerifier.RouteGeometry.of(corridor, stops);

    private static BoardingVerifier.FixSample fix(
            long timestamp, double lat, double lon, double accuracy, double speed, double bearing) {
        return new BoardingVerifier.FixSample(timestamp, lat, lon, accuracy, speed, bearing);
    }

    @Test
    public void atOrigin_validFreshFix_isAcceptedAsOrigin() {
        BoardingVerifier.VerificationResult result = BoardingVerifier.verifyInitialFix(
                fix(T0, 10.0000, 76.3000, 12.0, 0.0, Double.NaN),
                T0, geometry, STOP_RADIUS_METERS);

        assertEquals(BoardingVerifier.VerificationOutcome.AT_ORIGIN, result.outcome);
        assertEquals(0, result.matchedStopIndex);
        assertTrue(result.isValidBoardingLocation());
    }

    @Test
    public void atRecognisedIntermediateStop_preservesOriginalOrderedIndex() {
        BoardingVerifier.VerificationResult nearFirst = BoardingVerifier.verifyInitialFix(
                fix(T0, 10.0050, 76.3000, 10.0, 0.0, Double.NaN),
                T0, geometry, STOP_RADIUS_METERS);
        assertEquals(BoardingVerifier.VerificationOutcome.AT_INTERMEDIATE_STOP, nearFirst.outcome);
        assertEquals(1, nearFirst.matchedStopIndex);

        // This stop follows an unmapped stop in the authored sequence; its index must stay 3.
        BoardingVerifier.VerificationResult afterUnmapped = BoardingVerifier.verifyInitialFix(
                fix(T0, 10.0150, 76.3000, 10.0, 0.0, Double.NaN),
                T0, geometry, STOP_RADIUS_METERS);
        assertEquals(BoardingVerifier.VerificationOutcome.AT_INTERMEDIATE_STOP, afterUnmapped.outcome);
        assertEquals(3, afterUnmapped.matchedStopIndex);
        assertTrue(afterUnmapped.isValidBoardingLocation());
    }

    @Test
    public void awayFromRoute_isRejectedAsOffRoute() {
        // ~330m east of the corridor at this latitude.
        BoardingVerifier.VerificationResult result = BoardingVerifier.verifyInitialFix(
                fix(T0, 10.0100, 76.3030, 15.0, 0.0, Double.NaN),
                T0, geometry, STOP_RADIUS_METERS);

        assertEquals(BoardingVerifier.VerificationOutcome.OFF_ROUTE, result.outcome);
        assertEquals(-1, result.matchedStopIndex);
        assertFalse(result.isValidBoardingLocation());
        assertNotNull(result.snap);
        assertTrue(result.snap.offRoute);
    }

    @Test
    public void onCorridorBetweenStops_isElsewhereAlongRoute() {
        BoardingVerifier.VerificationResult result = BoardingVerifier.verifyInitialFix(
                fix(T0, 10.0075, 76.3000, 10.0, 0.0, Double.NaN),
                T0, geometry, STOP_RADIUS_METERS);

        assertEquals(BoardingVerifier.VerificationOutcome.ELSEWHERE_ALONG_ROUTE, result.outcome);
        assertFalse(result.isValidBoardingLocation());
    }

    @Test
    public void destinationStop_isNotAcceptedAsBoardingLocation() {
        BoardingVerifier.VerificationResult result = BoardingVerifier.verifyInitialFix(
                fix(T0, 10.0200, 76.3000, 10.0, 0.0, Double.NaN),
                T0, geometry, STOP_RADIUS_METERS);

        assertEquals(BoardingVerifier.VerificationOutcome.ELSEWHERE_ALONG_ROUTE, result.outcome);
        assertFalse(result.isValidBoardingLocation());
    }

    @Test
    public void oppositeDirectionFix_isRejectedOnInitialVerification() {
        BoardingVerifier.VerificationResult result = BoardingVerifier.verifyInitialFix(
                fix(T0, 10.0000, 76.3000, 8.0, 36.0, 180.0),
                T0, geometry, STOP_RADIUS_METERS);

        assertEquals(BoardingVerifier.VerificationOutcome.OPPOSITE_DIRECTION, result.outcome);
        assertFalse(result.isValidBoardingLocation());
        assertEquals(-1, result.matchedStopIndex);
    }

    @Test
    public void staleOrInaccurateFixes_areInvalidAndDoNotChangeState() {
        BoardingVerifier.VerificationResult lowAccuracy = BoardingVerifier.verifyInitialFix(
                fix(T0, 10.0000, 76.3000, 150.0, 0.0, Double.NaN),
                T0, geometry, STOP_RADIUS_METERS);
        assertEquals(BoardingVerifier.VerificationOutcome.INVALID_FIX, lowAccuracy.outcome);
        assertEquals(BoardingVerifier.FixQuality.LOW_ACCURACY, lowAccuracy.fixQuality);

        BoardingVerifier.VerificationResult missingAccuracy = BoardingVerifier.verifyInitialFix(
                fix(T0, 10.0000, 76.3000, Double.NaN, 0.0, Double.NaN),
                T0, geometry, STOP_RADIUS_METERS);
        assertEquals(BoardingVerifier.FixQuality.MISSING_ACCURACY, missingAccuracy.fixQuality);

        BoardingVerifier.VerificationResult stale = BoardingVerifier.verifyInitialFix(
                fix(T0 - 120_000L, 10.0000, 76.3000, 10.0, 0.0, Double.NaN),
                T0, geometry, STOP_RADIUS_METERS);
        assertEquals(BoardingVerifier.FixQuality.STALE_OR_FUTURE, stale.fixQuality);
        assertFalse(stale.isValidBoardingLocation());
    }

    @Test
    public void unmappedStopNeverParticipatesInCoordinateMatching() {
        assertEquals(Arrays.asList(0, 1, 3, 4), geometry.mappedRouteIndices);
        assertEquals(4, geometry.mappedNodes.size());

        // The unmapped stop's placeholder (0,0) is rejected as invalid coordinates and must
        // never become a geo-match.
        BoardingVerifier.VerificationResult placeholder = BoardingVerifier.verifyInitialFix(
                fix(T0, 0.0, 0.0, 5.0, 0.0, Double.NaN),
                T0, geometry, STOP_RADIUS_METERS);
        assertEquals(BoardingVerifier.VerificationOutcome.INVALID_FIX, placeholder.outcome);
        assertEquals(BoardingVerifier.FixQuality.INVALID_COORDINATES, placeholder.fixQuality);

        // The mapped stop after the unmapped entry still maps back to index 3.
        RouteSnapper.SnapResult snap = geometry.snap(10.0150, 76.3000);
        Integer mappedIndex = geometry.routeIndexForNearest(snap.nearestStopIndex);
        assertNotNull(mappedIndex);
        assertEquals(Integer.valueOf(3), mappedIndex);
    }

    @Test
    public void walkingNearStand_neverConfirmsDeparture() {
        BoardingVerifier.DepartureEvidence evidence = new BoardingVerifier.DepartureEvidence();
        boolean confirmed = false;
        // ~6 km/h walking north around/along the stand for 30 seconds.
        for (int i = 0; i <= 10; i++) {
            long t = T0 + i * 3000L;
            double lat = 10.0000 + i * 0.000045;
            BoardingVerifier.FixSample sample =
                    fix(t, lat, 76.3000, 8.0, 6.0, 0.0);
            RouteSnapper.SnapResult snap = geometry.snap(sample.latitude, sample.longitude);
            boolean result = evidence.observe(
                    sample, snap, geometry, 20_000L, 8.0, 50.0, 60.0);
            confirmed = confirmed || result;
        }
        assertFalse(confirmed);
    }

    @Test
    public void sustainedForwardMovement_confirmsDepartureOnlyAfterMinimumDuration() {
        BoardingVerifier.DepartureEvidence evidence = new BoardingVerifier.DepartureEvidence();
        boolean confirmedAt18Sec = false;
        boolean confirmedAt21Sec = false;
        for (int i = 0; i <= 7; i++) {
            long t = T0 + i * 3000L;
            double lat = 10.0000 + i * 0.0003; // ~33m per 3s -> ~40 km/h
            BoardingVerifier.FixSample sample =
                    fix(t, lat, 76.3000, 8.0, 36.0, 0.0);
            RouteSnapper.SnapResult snap = geometry.snap(sample.latitude, sample.longitude);
            boolean result = evidence.observe(
                    sample, snap, geometry, 20_000L, 8.0, 50.0, 60.0);
            if (t - T0 == 18_000L) {
                confirmedAt18Sec = result;
            }
            if (t - T0 == 21_000L) {
                confirmedAt21Sec = result;
            }
        }
        assertFalse(confirmedAt18Sec);
        assertTrue(confirmedAt21Sec);
    }

    @Test
    public void oppositeDirectionOrBackwardMovement_resetsDepartureEvidence() {
        BoardingVerifier.DepartureEvidence evidence = new BoardingVerifier.DepartureEvidence();

        // Fix at origin travelling opposite the route direction (bearing 180 vs route ~0).
        BoardingVerifier.FixSample opposite = fix(T0, 10.0000, 76.3000, 8.0, 30.0, 180.0);
        assertFalse(evidence.observe(
                opposite, geometry.snap(opposite.latitude, opposite.longitude),
                geometry, 20_000L, 8.0, 50.0, 60.0));
        assertFalse(evidence.isActive());

        // Forward progress for two fixes, then backward progress resets the window.
        for (int i = 0; i <= 2; i++) {
            long t = T0 + i * 3000L;
            double lat = 10.0000 + i * 0.0003;
            BoardingVerifier.FixSample sample = fix(t, lat, 76.3000, 8.0, 36.0, 0.0);
            assertFalse(evidence.observe(
                    sample, geometry.snap(sample.latitude, sample.longitude),
                    geometry, 20_000L, 8.0, 50.0, 60.0));
        }
        assertTrue(evidence.isActive());

        BoardingVerifier.FixSample backward = fix(T0 + 9000L, 10.0003, 76.3000, 8.0, 36.0, 180.0);
        assertFalse(evidence.observe(
                backward, geometry.snap(backward.latitude, backward.longitude),
                geometry, 20_000L, 8.0, 50.0, 60.0));
        assertFalse(evidence.isActive());
    }

    @Test
    public void stationaryWaitingAtOrigin_neverConfirmsDeparture() {
        BoardingVerifier.DepartureEvidence evidence = new BoardingVerifier.DepartureEvidence();
        boolean confirmed = false;
        for (int i = 0; i <= 10; i++) {
            long t = T0 + i * 3000L;
            BoardingVerifier.FixSample sample =
                    fix(t, 10.0000, 76.3000, 8.0, 0.0, Double.NaN);
            RouteSnapper.SnapResult snap = geometry.snap(sample.latitude, sample.longitude);
            boolean result = evidence.observe(
                    sample, snap, geometry, 20_000L, 8.0, 50.0, 60.0);
            confirmed = confirmed || result;
            assertFalse(evidence.isActive());
        }
        assertFalse(confirmed);
    }

    @Test
    public void intermediateStopSustainedForwardMovement_confirmsDeparture() {
        BoardingVerifier.DepartureEvidence evidence = new BoardingVerifier.DepartureEvidence();
        boolean confirmedAt18Sec = false;
        boolean confirmedAt21Sec = false;
        for (int i = 0; i <= 7; i++) {
            long t = T0 + i * 3000L;
            double lat = 10.0050 + i * 0.0003;
            BoardingVerifier.FixSample sample = fix(t, lat, 76.3000, 8.0, 36.0, 0.0);
            RouteSnapper.SnapResult snap = geometry.snap(sample.latitude, sample.longitude);
            boolean result = evidence.observe(
                    sample, snap, geometry, 20_000L, 8.0, 50.0, 60.0);
            if (t - T0 == 18_000L) {
                confirmedAt18Sec = result;
            }
            if (t - T0 == 21_000L) {
                confirmedAt21Sec = result;
            }
        }
        assertFalse(confirmedAt18Sec);
        assertTrue(confirmedAt21Sec);
    }

    @Test
    public void offRouteFixDuringWaiting_resetsDepartureEvidence() {
        BoardingVerifier.DepartureEvidence evidence = new BoardingVerifier.DepartureEvidence();
        BoardingVerifier.FixSample forward = fix(T0, 10.0003, 76.3000, 8.0, 30.0, 0.0);
        assertFalse(evidence.observe(
                forward, geometry.snap(forward.latitude, forward.longitude),
                geometry, 20_000L, 8.0, 50.0, 60.0));
        assertTrue(evidence.isActive());
        // ~330m east of the corridor: departure evidence must reset and not confirm.
        BoardingVerifier.FixSample offRoute = fix(T0 + 3000L, 10.0006, 76.3030, 8.0, 30.0, 0.0);
        RouteSnapper.SnapResult offSnap = geometry.snap(offRoute.latitude, offRoute.longitude);
        assertTrue(offSnap.offRoute);
        assertFalse(evidence.observe(
                offRoute, offSnap, geometry, 20_000L, 8.0, 50.0, 60.0));
        assertFalse(evidence.isActive());
    }

    @Test
    public void routeTangentBearingFollowsForwardPolylineDirection() {
        RouteSnapper.SnapResult snap = geometry.snap(10.0050, 76.3000);
        double tangent = geometry.tangentBearingDegrees(snap.currentSegmentIndex);
        assertEquals(0.0, BoardingVerifier.angularDifferenceDegrees(tangent, 0.0), 1.0);
        assertTrue(BoardingVerifier.isDirectionConsistent(10.0, tangent));
        assertFalse(BoardingVerifier.isDirectionConsistent(180.0, tangent));
    }
}
