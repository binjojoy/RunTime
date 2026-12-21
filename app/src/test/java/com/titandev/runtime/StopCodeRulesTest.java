package com.titandev.runtime;

import com.titandev.runtime.domain.StopCodeRules;
import com.titandev.runtime.domain.StopType;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class StopCodeRulesTest {

    @Test
    public void onlyStandAndMajorHubCanCarryCode() {
        assertTrue(StopCodeRules.canHaveCode(StopType.STAND));
        assertTrue(StopCodeRules.canHaveCode(StopType.MAJOR_HUB));
        assertFalse(StopCodeRules.canHaveCode(StopType.PASSING_STOP));
        assertFalse(StopCodeRules.canHaveCode(null));
    }

    @Test
    public void passingStopCodeIsAlwaysNormalizedToNull() {
        assertNull(StopCodeRules.normalizeCode("AWY", StopType.PASSING_STOP));
        assertNull(StopCodeRules.normalizeCode("  awy ", StopType.PASSING_STOP));
        assertFalse(StopCodeRules.isCodeAllowed("AWY", StopType.PASSING_STOP));
        assertTrue(StopCodeRules.isCodeAllowed(null, StopType.PASSING_STOP));
    }

    @Test
    public void standAndHubCodesAreTrimmedAndUppercased() {
        assertEquals("AWY", StopCodeRules.normalizeCode("  awy  ", StopType.STAND));
        assertEquals("KDLM", StopCodeRules.normalizeCode("kdlm", StopType.MAJOR_HUB));
        assertNull(StopCodeRules.normalizeCode("   ", StopType.STAND));
        assertNull(StopCodeRules.normalizeCode(null, StopType.MAJOR_HUB));
        assertTrue(StopCodeRules.isCodeAllowed("AWY", StopType.STAND));
        assertTrue(StopCodeRules.isCodeAllowed("KDLM", StopType.MAJOR_HUB));
    }
}
