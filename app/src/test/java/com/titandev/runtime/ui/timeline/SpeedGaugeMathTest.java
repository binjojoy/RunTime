package com.titandev.runtime.ui.timeline;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class SpeedGaugeMathTest {

    @Test
    public void speedValidityRequiresActiveUnpausedFiniteNonNegativeSnapshot() {
        assertTrue(SpeedGaugeMath.hasValidSpeed(true, false, 0.0));
        assertTrue(SpeedGaugeMath.hasValidSpeed(true, false, 42.5));
        assertFalse(SpeedGaugeMath.hasValidSpeed(false, false, 42.5));
        assertFalse(SpeedGaugeMath.hasValidSpeed(true, true, 42.5));
        assertFalse(SpeedGaugeMath.hasValidSpeed(true, false, -0.1));
        assertFalse(SpeedGaugeMath.hasValidSpeed(true, false, Double.NaN));
    }

    @Test
    public void speedClampBoundsAtZeroAndMaximumDisplay() {
        assertEquals(0.0, SpeedGaugeMath.clampSpeed(-5.0), 1e-9);
        assertEquals(0.0, SpeedGaugeMath.clampSpeed(Double.NaN), 1e-9);
        assertEquals(0.0, SpeedGaugeMath.clampSpeed(Double.POSITIVE_INFINITY), 1e-9);
        assertEquals(47.5, SpeedGaugeMath.clampSpeed(47.5), 1e-9);
        assertEquals(100.0, SpeedGaugeMath.clampSpeed(140.0), 1e-9);
    }

    @Test
    public void strokeDashOffsetAndNeedleFollowClampedSpeed() {
        assertEquals(SpeedGaugeMath.ARC_LENGTH, SpeedGaugeMath.strokeDashOffset(0.0), 1e-6);
        assertEquals(0.0, SpeedGaugeMath.strokeDashOffset(100.0), 1e-6);
        assertEquals(0.0, SpeedGaugeMath.strokeDashOffset(250.0), 1e-6);
        assertEquals(SpeedGaugeMath.ARC_LENGTH / 2.0,
                SpeedGaugeMath.strokeDashOffset(50.0), 1e-6);

        assertEquals(-120.0, SpeedGaugeMath.needleAngleDeg(0.0), 1e-6);
        assertEquals(0.0, SpeedGaugeMath.needleAngleDeg(50.0), 1e-6);
        assertEquals(120.0, SpeedGaugeMath.needleAngleDeg(100.0), 1e-6);
        assertEquals(120.0, SpeedGaugeMath.needleAngleDeg(150.0), 1e-6);
    }

    @Test
    public void valueTextShowsDashesWhenUnavailableAndRoundsRealSpeed() {
        assertEquals("--", SpeedGaugeMath.valueText(false, 42.0));
        assertEquals("0", SpeedGaugeMath.valueText(true, 0.0));
        assertEquals("42", SpeedGaugeMath.valueText(true, 42.4));
        assertEquals("43", SpeedGaugeMath.valueText(true, 42.6));
        assertEquals("100", SpeedGaugeMath.valueText(true, 130.0));
    }

    @Test
    public void smoothApproachEasesGaugeTowardNewSpeedWithoutJumps() {
        float value = 0f;
        for (int i = 0; i < 200; i++) {
            float next = SpeedGaugeMath.smoothApproach(value, 48f, 0.016f, 0.22f);
            assertTrue(next >= value);
            assertTrue(next <= 48f);
            value = next;
        }
        assertEquals(48f, value, 0.05f);

        assertEquals(12f, SpeedGaugeMath.smoothApproach(12f, 48f, 0f, 0.22f), 1e-6f);
        assertEquals(12f, SpeedGaugeMath.smoothApproach(12f, Float.NaN, 0.016f, 0.22f), 1e-6f);
        assertEquals(48f, SpeedGaugeMath.smoothApproach(Float.NaN, 48f, 0.016f, 0.22f), 1e-6f);

        float firstFrame = SpeedGaugeMath.smoothApproach(20f, 48f, 0.016f, 0.22f);
        assertTrue(firstFrame > 20f && firstFrame < 48f);
        // A long frame is clamped so the gauge never teleports.
        assertEquals(
                SpeedGaugeMath.smoothApproach(20f, 48f, 0.1f, 0.22f),
                SpeedGaugeMath.smoothApproach(20f, 48f, 3f, 0.22f), 1e-6f);
    }
}
