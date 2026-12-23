package com.titandev.runtime;

import com.titandev.runtime.domain.OfflineRetryPolicy;

import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class OfflineRetryPolicyTest {

    @Test
    public void isOfflineStatus_matchesOnlyOfflineFlag() {
        assertTrue(OfflineRetryPolicy.isOfflineStatus(true));
        assertFalse(OfflineRetryPolicy.isOfflineStatus(false));
    }

    @Test
    public void autoRetry_requiresOfflineFailureOnlineNetworkIdleAndPendingAction() {
        assertTrue(OfflineRetryPolicy.shouldAutoRetry(true, true, false, true));
    }

    @Test
    public void autoRetry_doesNotRetryNonOfflineFailure() {
        assertFalse(OfflineRetryPolicy.shouldAutoRetry(false, true, false, true));
    }

    @Test
    public void autoRetry_doesNotRetryWhileOffline() {
        assertFalse(OfflineRetryPolicy.shouldAutoRetry(true, false, false, true));
    }

    @Test
    public void autoRetry_doesNotRetryWhileRequestInFlight() {
        assertFalse(OfflineRetryPolicy.shouldAutoRetry(true, true, true, true));
    }

    @Test
    public void autoRetry_doesNotRetryWithoutPendingAction() {
        assertFalse(OfflineRetryPolicy.shouldAutoRetry(true, true, false, false));
    }
}
