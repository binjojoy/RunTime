package com.titandev.runtime;

import com.titandev.runtime.domain.JourneyStatus;

import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class JourneyStatusTest {

    @Test
    public void inProgressStatesAreRecoverableButNotHistoryEligible() {
        JourneyStatus[] inProgress = {
                JourneyStatus.PENDING_LOCATION_VERIFICATION,
                JourneyStatus.WAITING_AT_ORIGIN,
                JourneyStatus.WAITING_FOR_DEPARTURE,
                JourneyStatus.ACTIVE,
                JourneyStatus.PAUSED
        };
        for (JourneyStatus status : inProgress) {
            assertTrue(status.name(), status.isRecoverable());
            assertFalse(status.name(), status.isTerminal());
            assertFalse(status.name(), status.isHistoryEligible());
        }
    }

    @Test
    public void terminalStatesNeverCountAsHistoryExceptCompleted() {
        assertTrue(JourneyStatus.COMPLETED.isTerminal());
        assertTrue(JourneyStatus.COMPLETED.isHistoryEligible());
        assertFalse(JourneyStatus.COMPLETED.isRecoverable());

        assertTrue(JourneyStatus.INTERRUPTED.isTerminal());
        assertFalse(JourneyStatus.INTERRUPTED.isHistoryEligible());
        assertFalse(JourneyStatus.INTERRUPTED.isRecoverable());

        assertTrue(JourneyStatus.CANCELLED.isTerminal());
        assertFalse(JourneyStatus.CANCELLED.isHistoryEligible());
        assertFalse(JourneyStatus.CANCELLED.isRecoverable());
    }
}
