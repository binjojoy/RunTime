package com.titandev.runtime;

import com.titandev.runtime.domain.TelemetrySampler;

import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class TelemetrySamplerTest {

    @Test
    public void firstSampleAlwaysCapturedThenMinimumIntervalEnforced() {
        TelemetrySampler sampler = new TelemetrySampler();
        long start = 1_000_000L;

        assertTrue(sampler.shouldSample(start, 0.0, 0.0, 0, false));
        // Distance changed enough, but less than MIN_SAMPLE_INTERVAL_MILLIS elapsed.
        assertFalse(sampler.shouldSample(start + 10_000L, 0.5, 40.0, 2, false));
        // Force bypasses interval gating for meaningful state transitions.
        assertTrue(sampler.shouldSample(start + 11_000L, 0.6, 42.0, 2, true));
    }

    @Test
    public void distanceSpeedStopOrMaxIntervalTriggersSample() {
        TelemetrySampler sampler = new TelemetrySampler();
        long start = 2_000_000L;
        assertTrue(sampler.shouldSample(start, 1.0, 30.0, 1, false));

        // Nothing changed and below max interval.
        assertFalse(sampler.shouldSample(start + 20_000L, 1.05, 35.0, 1, false));
        // Distance delta threshold reached.
        assertTrue(sampler.shouldSample(start + 21_000L, 1.20, 35.0, 1, false));

        long t = start + 21_000L;
        assertFalse(sampler.shouldSample(t + 20_000L, 1.20, 35.0, 1, false));
        // Speed change threshold reached.
        assertTrue(sampler.shouldSample(t + 21_000L, 1.20, 60.0, 1, false));

        t = t + 21_000L;
        assertFalse(sampler.shouldSample(t + 20_000L, 1.20, 60.0, 1, false));
        // Nearest stop changed.
        assertTrue(sampler.shouldSample(t + 21_000L, 1.20, 60.0, 2, false));

        t = t + 21_000L;
        assertFalse(sampler.shouldSample(t + 20_000L, 1.20, 60.0, 2, false));
        // Max interval reached even without any telemetry change.
        assertTrue(sampler.shouldSample(t + 60_000L, 1.20, 60.0, 2, false));
    }

    @Test
    public void resetClearsSamplerStateForNewSession() {
        TelemetrySampler sampler = new TelemetrySampler();
        long start = 3_000_000L;
        assertTrue(sampler.shouldSample(start, 5.0, 50.0, 4, false));
        assertFalse(sampler.shouldSample(start + 5_000L, 5.0, 50.0, 4, false));

        sampler.reset();
        assertTrue(sampler.shouldSample(start + 6_000L, 5.0, 50.0, 4, false));
    }
}
