package com.titandev.runtime;

import com.titandev.runtime.permission.TrackingPermissionPolicy;
import com.titandev.runtime.permission.TrackingPermissionPolicy.ForegroundOutcome;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class TrackingPermissionPolicyTest {

    @Test
    public void fineGranted_isGrantedRegardlessOfCoarse() {
        assertEquals(ForegroundOutcome.GRANTED,
                TrackingPermissionPolicy.evaluateForeground(true, false, false, false));
        assertEquals(ForegroundOutcome.GRANTED,
                TrackingPermissionPolicy.evaluateForeground(true, true, true, true));
    }

    @Test
    public void coarseOnly_isApproximateOnly() {
        assertEquals(ForegroundOutcome.APPROXIMATE_ONLY,
                TrackingPermissionPolicy.evaluateForeground(false, true, false, false));
        assertEquals(ForegroundOutcome.APPROXIMATE_ONLY,
                TrackingPermissionPolicy.evaluateForeground(false, true, true, true));
    }

    @Test
    public void bothDenied_rationaleDistinguishesCanAskFromPermanent() {
        assertEquals(ForegroundOutcome.DENIED_CAN_ASK,
                TrackingPermissionPolicy.evaluateForeground(false, false, true, false));
        assertEquals(ForegroundOutcome.DENIED_CAN_ASK,
                TrackingPermissionPolicy.evaluateForeground(false, false, false, true));
        assertEquals(ForegroundOutcome.DENIED_PERMANENTLY,
                TrackingPermissionPolicy.evaluateForeground(false, false, false, false));
    }

    @Test
    public void canStartTracking_requiresPreciseLocationAndEnabledServices() {
        assertTrue(TrackingPermissionPolicy.canStartTracking(true, true));
        assertFalse(TrackingPermissionPolicy.canStartTracking(true, false));
        assertFalse(TrackingPermissionPolicy.canStartTracking(false, true));
        assertFalse(TrackingPermissionPolicy.canStartTracking(false, false));
    }

    @Test
    public void shouldRequestNotification_onlyWhenMissing() {
        assertTrue(TrackingPermissionPolicy.shouldRequestNotification(false));
        assertFalse(TrackingPermissionPolicy.shouldRequestNotification(true));
    }

    @Test
    public void liveTracking_isForegroundOnlyAndNeverRequiresExtraBackgroundOrActivityPermissions() {
        assertFalse(TrackingPermissionPolicy.requiresBackgroundLocationForLiveTracking());
        assertTrue(TrackingPermissionPolicy.canStartTracking(true, true));
        // Starting a normal live trip depends only on precise foreground location + services.
        assertFalse(TrackingPermissionPolicy.requiresBackgroundLocationForLiveTracking()
                && TrackingPermissionPolicy.requiresActivityRecognitionForAutoDetection());
    }

    @Test
    public void autoDetection_hasItsOwnExplicitOptInAndExtraPermissionRequirements() {
        assertTrue(TrackingPermissionPolicy.requiresBackgroundLocationForAutoDetection());
        assertTrue(TrackingPermissionPolicy.requiresActivityRecognitionForAutoDetection());
        assertTrue(TrackingPermissionPolicy.isAutoDetectionOptInSatisfied(
                true, true, true, true, true));
        assertFalse("feature off must stay off", TrackingPermissionPolicy.isAutoDetectionOptInSatisfied(
                false, true, true, true, true));
        assertFalse("missing explicit opt-in must stay off",
                TrackingPermissionPolicy.isAutoDetectionOptInSatisfied(
                        true, false, true, true, true));
        assertFalse("activity recognition is required for auto detection",
                TrackingPermissionPolicy.isAutoDetectionOptInSatisfied(
                        true, true, false, true, true));
        assertFalse("foreground location is required for auto detection",
                TrackingPermissionPolicy.isAutoDetectionOptInSatisfied(
                        true, true, true, false, true));
        assertFalse("background location is required for auto detection",
                TrackingPermissionPolicy.isAutoDetectionOptInSatisfied(
                        true, true, true, true, false));
    }
}
