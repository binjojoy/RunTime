package com.titandev.runtime.ui.home;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * Pure-Java coverage for Home's optional foreground current-area label semantics.
 */
public class HomeLocationPolicyTest {

    private static final long NOW = 1_760_000_000_000L;

    @Test
    public void currentPreciseFix_isAccepted() {
        HomeLocationPolicy.FixValidation result = HomeLocationPolicy.validateFix(
                10.1, 76.3, 12.0, NOW - 5_000L, NOW, false);
        assertTrue(result.accepted);
        assertEquals(HomeLocationPolicy.FixStatus.VALID, result.status);
    }

    @Test
    public void currentCoarseFix_isAcceptedWhenApproximateOnly() {
        HomeLocationPolicy.FixValidation result = HomeLocationPolicy.validateFix(
                10.1, 76.3, 2_000.0, NOW - 10_000L, NOW, true);
        assertTrue(result.accepted);
        assertEquals(HomeLocationPolicy.FixStatus.VALID, result.status);
    }

    @Test
    public void staleFix_isRejected() {
        HomeLocationPolicy.FixValidation result = HomeLocationPolicy.validateFix(
                10.1, 76.3, 12.0, NOW - HomeLocationPolicy.MAX_FIX_AGE_MILLIS - 1L, NOW, false);
        assertFalse(result.accepted);
        assertEquals(HomeLocationPolicy.FixStatus.STALE, result.status);
        assertFalse(HomeLocationPolicy.isStillFresh(
                NOW - HomeLocationPolicy.MAX_FIX_AGE_MILLIS - 1L, NOW));
    }

    @Test
    public void futureFix_isRejectedBeyondSmallClockSkew() {
        HomeLocationPolicy.FixValidation result = HomeLocationPolicy.validateFix(
                10.1, 76.3, 12.0,
                NOW + HomeLocationPolicy.MAX_FUTURE_SKEW_MILLIS + 1L, NOW, false);
        assertFalse(result.accepted);
        assertEquals(HomeLocationPolicy.FixStatus.FUTURE, result.status);

        assertTrue(HomeLocationPolicy.validateFix(
                10.1, 76.3, 12.0,
                NOW + HomeLocationPolicy.MAX_FUTURE_SKEW_MILLIS, NOW, false).accepted);
    }

    @Test
    public void invalidCoordinatesAndMissingTimestamp_areRejected() {
        assertEquals(HomeLocationPolicy.FixStatus.INVALID_COORDINATES,
                HomeLocationPolicy.validateFix(Double.NaN, 76.3, 12.0, NOW, NOW, false).status);
        assertEquals(HomeLocationPolicy.FixStatus.INVALID_COORDINATES,
                HomeLocationPolicy.validateFix(91.0, 76.3, 12.0, NOW, NOW, false).status);
        assertEquals(HomeLocationPolicy.FixStatus.INVALID_COORDINATES,
                HomeLocationPolicy.validateFix(10.1, -181.0, 12.0, NOW, NOW, false).status);
        assertEquals(HomeLocationPolicy.FixStatus.INVALID_COORDINATES,
                HomeLocationPolicy.validateFix(0.0, 0.0, 12.0, NOW, NOW, false).status);
        assertEquals(HomeLocationPolicy.FixStatus.MISSING_TIMESTAMP,
                HomeLocationPolicy.validateFix(10.1, 76.3, 12.0, 0L, NOW, false).status);
    }

    @Test
    public void lowQualityOrMissingAccuracyFix_isRejected() {
        assertEquals(HomeLocationPolicy.FixStatus.LOW_ACCURACY,
                HomeLocationPolicy.validateFix(10.1, 76.3, 501.0, NOW, NOW, false).status);
        assertEquals(HomeLocationPolicy.FixStatus.LOW_ACCURACY,
                HomeLocationPolicy.validateFix(10.1, 76.3, Double.NaN, NOW, NOW, false).status);
        assertEquals(HomeLocationPolicy.FixStatus.LOW_ACCURACY,
                HomeLocationPolicy.validateFix(10.1, 76.3, 0.0, NOW, NOW, false).status);
        assertEquals(HomeLocationPolicy.FixStatus.LOW_ACCURACY,
                HomeLocationPolicy.validateFix(10.1, 76.3, 5_001.0, NOW, NOW, true).status);
    }

    @Test
    public void rowState_permissionDenied_isLocationNeeded() {
        assertEquals(HomeLocationPolicy.RowState.LOCATION_NEEDED,
                HomeLocationPolicy.resolveRowState(false, true, false, false, false, false));
    }

    @Test
    public void rowState_returningFromAppInfoWithoutGrantingRemainsLocationNeeded() {
        assertEquals(HomeLocationPolicy.RowState.LOCATION_NEEDED,
                HomeLocationPolicy.resolveRowState(false, true, false, false, false, true));
    }

    @Test
    public void rowState_locationServicesOff_isLocationOffEvenWithPermission() {
        assertEquals(HomeLocationPolicy.RowState.LOCATION_OFF,
                HomeLocationPolicy.resolveRowState(true, false, false, false, false, false));
    }

    @Test
    public void rowState_noLastKnownFix_isNeutralShowMyAreaNotStale() {
        assertEquals(HomeLocationPolicy.RowState.SHOW_MY_AREA,
                HomeLocationPolicy.resolveRowState(true, true, false, false, false, false));
    }

    @Test
    public void rowState_staleLastKnownFix_isNotDisplayed() {
        HomeLocationPolicy.FixValidation stale = HomeLocationPolicy.validateFix(
                10.1, 76.3, 12.0, NOW - HomeLocationPolicy.MAX_FIX_AGE_MILLIS - 5_000L, NOW, false);
        assertFalse(stale.accepted);
        // A rejected stale last-known fix is treated as no fresh fix.
        assertEquals(HomeLocationPolicy.RowState.SHOW_MY_AREA,
                HomeLocationPolicy.resolveRowState(true, true, false, stale.accepted, false, false));
    }

    @Test
    public void rowState_approximateOnlyWithFreshFix_isApproximate() {
        assertEquals(HomeLocationPolicy.RowState.LOCATED_APPROXIMATE,
                HomeLocationPolicy.resolveRowState(true, true, false, true, true, false));
    }

    @Test
    public void rowState_preciseWithFreshFix_isPrecise() {
        assertEquals(HomeLocationPolicy.RowState.LOCATED_PRECISE,
                HomeLocationPolicy.resolveRowState(true, true, false, true, false, false));
    }

    @Test
    public void rowState_locatingAndUnavailable_areDistinct() {
        assertEquals(HomeLocationPolicy.RowState.LOCATING,
                HomeLocationPolicy.resolveRowState(true, true, true, false, false, false));
        assertEquals(HomeLocationPolicy.RowState.UNAVAILABLE,
                HomeLocationPolicy.resolveRowState(true, true, false, false, false, true));
    }
}
