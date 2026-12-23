package com.titandev.runtime;

import com.titandev.runtime.domain.StableSpeedEstimator;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class StableSpeedEstimatorTest {

    private static final long T0 = 1_700_000_000_000L;

    @Test
    public void requiresThreeMovingSamplesSpanningAtLeastFourSeconds() {
        StableSpeedEstimator estimator = new StableSpeedEstimator();
        estimator.record(T0, 30.0, true);
        estimator.record(T0 + 2_000L, 30.0, true);
        assertFalse(estimator.snapshot(T0 + 2_000L).hasEvidence);

        estimator.record(T0 + 3_500L, 30.0, true);
        StableSpeedEstimator.Snapshot tooShortSpan = estimator.snapshot(T0 + 3_500L);
        assertFalse(tooShortSpan.hasEvidence);
        assertEquals(3, tooShortSpan.sampleCount);

        StableSpeedEstimator spanning = new StableSpeedEstimator();
        spanning.record(T0, 30.0, true);
        spanning.record(T0 + 2_000L, 30.0, true);
        spanning.record(T0 + 4_000L, 30.0, true);
        StableSpeedEstimator.Snapshot ready = spanning.snapshot(T0 + 4_000L);
        assertTrue(ready.hasEvidence);
        assertEquals(30.0, ready.stableSpeedKmh, 1e-9);
        assertEquals(3, ready.sampleCount);
        assertEquals(4_000L, ready.spanMillis);
    }

    @Test
    public void medianResistsOutlierAndRejectsImplausibleSamples() {
        StableSpeedEstimator estimator = new StableSpeedEstimator();
        estimator.record(T0, 30.0, true);
        estimator.record(T0 + 2_000L, 30.0, true);
        estimator.record(T0 + 4_000L, 130.0, true);
        StableSpeedEstimator.Snapshot snapshot = estimator.snapshot(T0 + 4_000L);
        assertTrue(snapshot.hasEvidence);
        assertEquals(30.0, snapshot.stableSpeedKmh, 1e-9);

        StableSpeedEstimator filtered = new StableSpeedEstimator();
        filtered.record(T0, 250.0, true);        // impossible speed
        filtered.record(T0 + 2_000L, 2.0, true); // below minimum moving speed
        filtered.record(T0 + 4_000L, 40.0, true);
        filtered.record(T0 + 6_000L, 40.0, true);
        filtered.record(T0 + 8_000L, 40.0, true);
        StableSpeedEstimator.Snapshot ready = filtered.snapshot(T0 + 8_000L);
        assertTrue(ready.hasEvidence);
        assertEquals(40.0, ready.stableSpeedKmh, 1e-9);
        assertEquals(3, ready.sampleCount);

        StableSpeedEstimator ineligible = new StableSpeedEstimator();
        ineligible.record(T0, 40.0, false);
        ineligible.record(T0 + 2_000L, Double.NaN, true);
        ineligible.record(T0 + 4_000L, 40.0, true);
        assertFalse(ineligible.snapshot(T0 + 4_000L).hasEvidence);
    }

    @Test
    public void oldSamplesExpireFromFreshnessWindowAndClearResetsWindow() {
        StableSpeedEstimator estimator = new StableSpeedEstimator();
        estimator.record(T0, 20.0, true);
        estimator.record(T0 + 2_000L, 20.0, true);
        estimator.record(T0 + 4_000L, 20.0, true);
        assertTrue(estimator.snapshot(T0 + 4_000L).hasEvidence);
        assertFalse(estimator.snapshot(T0 + 35_000L).hasEvidence);

        StableSpeedEstimator sliding = new StableSpeedEstimator();
        sliding.record(T0, 20.0, true);
        sliding.record(T0 + 34_000L, 45.0, true);
        sliding.record(T0 + 36_000L, 45.0, true);
        sliding.record(T0 + 38_000L, 45.0, true);
        StableSpeedEstimator.Snapshot snapshot = sliding.snapshot(T0 + 38_000L);
        assertTrue(snapshot.hasEvidence);
        assertEquals(45.0, snapshot.stableSpeedKmh, 1e-9);
        assertEquals(3, snapshot.sampleCount);

        sliding.clear();
        assertFalse(sliding.snapshot(T0 + 38_000L).hasEvidence);
        assertEquals(0, sliding.size());
    }
}
