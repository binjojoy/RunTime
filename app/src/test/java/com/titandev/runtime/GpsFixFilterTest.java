package com.titandev.runtime;

import com.titandev.runtime.domain.BoardingVerifier;
import com.titandev.runtime.domain.GpsFixFilter;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * Tests for the GPS fix validator and noise filter.
 */
public class GpsFixFilterTest {

    private BoardingVerifier.FixSample fix(
            long timestampMillis, double lat, double lon,
            double accuracyMeters, double speedKmh, double bearingDegrees) {
        return new BoardingVerifier.FixSample(
                timestampMillis, lat, lon, accuracyMeters, speedKmh, bearingDegrees);
    }

    @Test
    public void invalidCoordinates_rejected() {
        GpsFixFilter filter = new GpsFixFilter();
        BoardingVerifier.FixSample bad = fix(1_000_000L, Double.NaN, 76.3, 5.0, 0.0, Double.NaN);
        GpsFixFilter.FilterResult r = filter.observe(bad, 1_000_000L);
        assertFalse(r.accepted);
        assertEquals(GpsFixFilter.Status.INVALID_COORDINATES, r.status);
    }

    @Test
    public void staleFix_rejected() {
        GpsFixFilter filter = new GpsFixFilter();
        BoardingVerifier.FixSample f = fix(1_000_000L, 10.0, 76.3, 5.0, 0.0, Double.NaN);
        filter.observe(f, 1_000_000L);
        BoardingVerifier.FixSample stale = fix(100L, 10.01, 76.3, 5.0, 0.0, Double.NaN);
        GpsFixFilter.FilterResult r = filter.observe(stale, 2_000_000L);
        assertFalse(r.accepted);
        assertEquals(GpsFixFilter.Status.STALE_OR_FUTURE, r.status);
    }

    @Test
    public void missingAccuracy_rejected() {
        GpsFixFilter filter = new GpsFixFilter();
        BoardingVerifier.FixSample f = fix(1_000_000L, 10.0, 76.3, Double.NaN, 0.0, Double.NaN);
        GpsFixFilter.FilterResult r = filter.observe(f, 1_000_000L);
        assertFalse(r.accepted);
        assertEquals(GpsFixFilter.Status.MISSING_ACCURACY, r.status);
    }

    @Test
    public void duplicateTimestamp_rejected() {
        GpsFixFilter filter = new GpsFixFilter();
        filter.observe(fix(1_000_000L, 10.0, 76.3, 5.0, 0.0, Double.NaN), 1_000_000L);
        BoardingVerifier.FixSample dup = fix(1_000_000L, 10.01, 76.3, 5.0, 0.0, Double.NaN);
        GpsFixFilter.FilterResult r = filter.observe(dup, 1_000_000L);
        assertFalse(r.accepted);
        assertEquals(GpsFixFilter.Status.DUPLICATE_TIMESTAMP, r.status);
    }

    @Test
    public void outOfOrderTimestamp_rejected() {
        GpsFixFilter filter = new GpsFixFilter();
        filter.observe(fix(1_000_000L, 10.0, 76.3, 5.0, 0.0, Double.NaN), 1_000_000L);
        // Advance the anchor to 1_002_000 with a plausible small move (~5.6 m over 2 s).
        filter.observe(fix(1_002_000L, 10.00005, 76.3, 5.0, 0.0, Double.NaN), 1_002_000L);
        // A fix with an earlier timestamp but not stale relative to now.
        BoardingVerifier.FixSample back = fix(1_001_000L, 10.002, 76.3, 5.0, 0.0, Double.NaN);
        GpsFixFilter.FilterResult r = filter.observe(back, 1_003_000L);
        assertFalse(r.accepted);
        assertEquals(GpsFixFilter.Status.OUT_OF_ORDER_TIMESTAMP, r.status);
    }

    @Test
    public void impossibleSpeedSpike_rejected() {
        GpsFixFilter filter = new GpsFixFilter();
        filter.observe(fix(1_000_000L, 10.0, 76.3, 5.0, 0.0, Double.NaN), 1_000_000L);
        BoardingVerifier.FixSample spike = fix(1_005_000L, 10.0, 76.3, 5.0, 200.0, Double.NaN);
        GpsFixFilter.FilterResult r = filter.observe(spike, 1_005_000L);
        assertFalse(r.accepted);
        assertEquals(GpsFixFilter.Status.SPEED_SPIKE, r.status);
    }

    @Test
    public void suddenJump_rejected() {
        GpsFixFilter filter = new GpsFixFilter();
        filter.observe(fix(1_000_000L, 10.0, 76.3, 5.0, 0.0, Double.NaN), 1_000_000L);
        // ~890m jump over 20s: speed is plausible but the jump exceeds the sudden-jump rule.
        BoardingVerifier.FixSample jump = fix(1_020_000L, 10.008, 76.3, 5.0, 0.0, Double.NaN);
        GpsFixFilter.FilterResult r = filter.observe(jump, 1_020_000L);
        assertFalse(r.accepted);
        assertEquals(GpsFixFilter.Status.SUDDEN_JUMP, r.status);
    }

    @Test
    public void longUpdateGap_reportsGapReset_andReanchorsFollowingFix() {
        GpsFixFilter filter = new GpsFixFilter();
        filter.observe(fix(1_000_000L, 10.0, 76.3, 5.0, 0.0, Double.NaN), 1_000_000L);
        // 5s later -> delta 5000ms, fine.
        BoardingVerifier.FixSample ok = fix(1_005_000L, 10.001, 76.3, 5.0, 0.0, Double.NaN);
        GpsFixFilter.FilterResult okResult = filter.observe(ok, 1_005_000L);
        assertTrue(okResult.accepted);
        // Then a fix 5 minutes later -> signal gap.
        BoardingVerifier.FixSample gapFix = fix(1_305_000L, 10.002, 76.3, 5.0, 0.0, Double.NaN);
        GpsFixFilter.FilterResult gapResult = filter.observe(gapFix, 1_305_000L);
        assertTrue(gapResult.accepted);
        assertTrue(gapResult.gapReset);
        assertEquals(GpsFixFilter.Status.SIGNAL_GAP, gapResult.status);
        // The gap fix became the new anchor; the next local fix is a normal accepted step.
        BoardingVerifier.FixSample afterGap = fix(
                1_310_000L, 10.00202, 76.3, 5.0, Double.NaN, Double.NaN);
        GpsFixFilter.FilterResult afterGapResult = filter.observe(afterGap, 1_310_000L);
        assertTrue(afterGapResult.accepted);
        assertFalse(afterGapResult.gapReset);
        assertEquals(GpsFixFilter.Status.ACCEPTED, afterGapResult.status);
    }

    @Test
    public void resetAllowsFreshAnchorAfterPauseOrSignalLoss() {
        GpsFixFilter filter = new GpsFixFilter();
        filter.observe(fix(1_000_000L, 10.0, 76.3, 5.0, 0.0, Double.NaN), 1_000_000L);
        filter.reset();
        GpsFixFilter.FilterResult result = filter.observe(
                fix(1_100_000L, 10.05, 76.3, 5.0, Double.NaN, Double.NaN), 1_100_000L);
        assertTrue(result.accepted);
        assertEquals(GpsFixFilter.Status.ACCEPTED, result.status);
        assertFalse(result.gapReset);
        assertEquals(0L, result.deltaMillis);
    }

    @Test
    public void plausibleHighwayTravelAcrossLongerInterval_isAccepted() {
        GpsFixFilter filter = new GpsFixFilter();
        filter.observe(fix(1_000_000L, 10.0, 76.3, 5.0, 0.0, Double.NaN), 1_000_000L);
        // ~500m over 20s = ~90 km/h; plausible travel, not a GPS jump.
        GpsFixFilter.FilterResult result = filter.observe(
                fix(1_020_000L, 10.0045, 76.3, 5.0, 90.0, 0.0), 1_020_000L);
        assertTrue(result.accepted);
        assertEquals(GpsFixFilter.Status.ACCEPTED, result.status);
        assertTrue(result.distanceFromPreviousMeters > 450.0);
        assertTrue(result.distanceFromPreviousMeters < 550.0);
    }

    @Test
    public void slightCoordinateJitter_isAcceptedAsNoise() {
        GpsFixFilter filter = new GpsFixFilter();
        filter.observe(fix(1_000_000L, 10.0, 76.3, 5.0, 0.0, Double.NaN), 1_000_000L);
        GpsFixFilter.FilterResult forwardJitter = filter.observe(
                fix(1_003_000L, 10.00002, 76.3, 8.0, Double.NaN, Double.NaN), 1_003_000L);
        assertTrue(forwardJitter.accepted);
        assertEquals(GpsFixFilter.Status.ACCEPTED, forwardJitter.status);
        GpsFixFilter.FilterResult backwardJitter = filter.observe(
                fix(1_006_000L, 10.0, 76.3, 8.0, Double.NaN, Double.NaN), 1_006_000L);
        assertTrue(backwardJitter.accepted);
        assertEquals(GpsFixFilter.Status.ACCEPTED, backwardJitter.status);
    }

    @Test
    public void validSequence_accepted() {
        GpsFixFilter filter = new GpsFixFilter();
        GpsFixFilter.FilterResult r1 = filter.observe(fix(1_000_000L, 10.0, 76.3, 5.0, 0.0, Double.NaN), 1_000_000L);
        assertTrue(r1.accepted);
        GpsFixFilter.FilterResult r2 = filter.observe(fix(1_005_000L, 10.001, 76.3, 5.0, 5.0, Double.NaN), 1_005_000L);
        assertTrue(r2.accepted);
    }

    @Test
    public void lowAccuracy_rejected() {
        GpsFixFilter filter = new GpsFixFilter();
        BoardingVerifier.FixSample low = fix(1_000_000L, 10.0, 76.3, 200.0, 0.0, Double.NaN);
        GpsFixFilter.FilterResult r = filter.observe(low, 1_000_000L);
        assertFalse(r.accepted);
        assertEquals(GpsFixFilter.Status.LOW_ACCURACY, r.status);
    }

    @Test
    public void futureFix_rejected() {
        GpsFixFilter filter = new GpsFixFilter();
        BoardingVerifier.FixSample future = fix(2_000_000L, 10.0, 76.3, 5.0, 0.0, Double.NaN);
        GpsFixFilter.FilterResult r = filter.observe(future, 1_000_000L);
        assertFalse(r.accepted);
        assertEquals(GpsFixFilter.Status.STALE_OR_FUTURE, r.status);
    }

    @Test
    public void missingReportedSpeed_derivesSpeedFromDisplacement() {
        GpsFixFilter filter = new GpsFixFilter();
        filter.observe(fix(1_000_000L, 10.0, 76.3, 5.0, 0.0, Double.NaN), 1_000_000L);
        BoardingVerifier.FixSample moved = fix(1_010_000L, 10.001, 76.3, 5.0, Double.NaN, Double.NaN);
        GpsFixFilter.FilterResult r = filter.observe(moved, 1_010_000L);
        assertTrue(r.accepted);
        assertTrue(r.derivedSpeedKmh > 30.0 && r.derivedSpeedKmh < 50.0);
    }

    @Test
    public void impliedSpeedSpike_rejected() {
        GpsFixFilter filter = new GpsFixFilter();
        filter.observe(fix(1_000_000L, 10.0, 76.3, 5.0, 0.0, Double.NaN), 1_000_000L);
        BoardingVerifier.FixSample jump = fix(1_002_000L, 10.005, 76.3, 5.0, 0.0, Double.NaN);
        GpsFixFilter.FilterResult r = filter.observe(jump, 1_002_000L);
        assertFalse(r.accepted);
        assertEquals(GpsFixFilter.Status.SPEED_SPIKE, r.status);
    }
}
