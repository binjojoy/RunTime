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
}
