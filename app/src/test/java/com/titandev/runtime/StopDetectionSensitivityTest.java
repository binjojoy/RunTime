package com.titandev.runtime;

import com.titandev.runtime.domain.StopDetectionSensitivity;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class StopDetectionSensitivityTest {

    @Test
    public void fromKey_roundTripsAllKeysAndFallsBackToStandard() {
        assertEquals(StopDetectionSensitivity.LOW,
                StopDetectionSensitivity.fromKey(StopDetectionSensitivity.LOW.key));
        assertEquals(StopDetectionSensitivity.STANDARD,
                StopDetectionSensitivity.fromKey(StopDetectionSensitivity.STANDARD.key));
        assertEquals(StopDetectionSensitivity.HIGH,
                StopDetectionSensitivity.fromKey(StopDetectionSensitivity.HIGH.key));
        assertEquals(StopDetectionSensitivity.STANDARD, StopDetectionSensitivity.fromKey(99));
        assertEquals(StopDetectionSensitivity.STANDARD, StopDetectionSensitivity.fromKey(-5));
    }

    @Test
    public void defaultKey_isStandard() {
        assertEquals(StopDetectionSensitivity.STANDARD.key,
                StopDetectionSensitivity.DEFAULT_KEY);
    }

    @Test
    public void scaleMeters_lowTightensAndHighWidensAroundBase() {
        assertEquals(80, StopDetectionSensitivity.STANDARD.scaleMeters(80));
        assertEquals(60, StopDetectionSensitivity.LOW.scaleMeters(80));
        assertEquals(100, StopDetectionSensitivity.HIGH.scaleMeters(80));
        assertTrue(StopDetectionSensitivity.LOW.scaleMeters(80) < 80);
        assertTrue(StopDetectionSensitivity.HIGH.scaleMeters(80) > 80);
    }

    @Test
    public void scaleMeters_neverDropsBelowMinimumRadius() {
        assertEquals(20, StopDetectionSensitivity.LOW.scaleMeters(10));
        assertEquals(20, StopDetectionSensitivity.STANDARD.scaleMeters(0));
        assertEquals(25, StopDetectionSensitivity.HIGH.scaleMeters(20));
        assertEquals(20, StopDetectionSensitivity.LOW.scaleMeters(20));
    }

    @Test
    public void clampKey_boundsToKnownRange() {
        assertEquals(StopDetectionSensitivity.LOW.key, StopDetectionSensitivity.clampKey(-10));
        assertEquals(StopDetectionSensitivity.HIGH.key, StopDetectionSensitivity.clampKey(10));
        assertEquals(StopDetectionSensitivity.STANDARD.key,
                StopDetectionSensitivity.clampKey(StopDetectionSensitivity.STANDARD.key));
    }
}
