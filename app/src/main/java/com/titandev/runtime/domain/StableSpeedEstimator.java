package com.titandev.runtime.domain;

import androidx.annotation.NonNull;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.List;

/**
 * Pure-Java stable speed estimator for live ETA projection.
 *
 * <p>A single instantaneous GPS speed sample is never trusted. The estimator keeps a short
 * sliding window of accepted moving samples, requires several samples spanning a minimum time
 * interval, and uses the median so one noisy/outlier sample cannot move the ETA dramatically.
 * Ineligible samples (stopped at a stop, halted, poor quality or recovery) are not recorded and
 * callers clear the window when the movement context breaks.</p>
 */
public final class StableSpeedEstimator {

    public static final double MIN_SPEED_KMH = 5.0;
    public static final double MAX_PLAUSIBLE_SPEED_KMH = 140.0;
    public static final int MIN_SAMPLES = 3;
    public static final long WINDOW_MILLIS = 30_000L;
    public static final long MIN_SPAN_MILLIS = 4_000L;
    private static final int MAX_SAMPLES = 12;

    /**
     * Immutable snapshot of stable speed evidence at a given time.
     */
    public static final class Snapshot {
        public final boolean hasEvidence;
        public final double stableSpeedKmh;
        public final int sampleCount;
        public final long spanMillis;
        public final long lastSampleTimestampMillis;

        Snapshot(
                boolean hasEvidence,
                double stableSpeedKmh,
                int sampleCount,
                long spanMillis,
                long lastSampleTimestampMillis) {
            this.hasEvidence = hasEvidence;
            this.stableSpeedKmh = stableSpeedKmh;
            this.sampleCount = sampleCount;
            this.spanMillis = spanMillis;
            this.lastSampleTimestampMillis = lastSampleTimestampMillis;
        }

        @NonNull
        public static Snapshot none() {
            return new Snapshot(false, Double.NaN, 0, 0L, 0L);
        }
    }

    private static final class Sample {
        final long timestampMillis;
        final double speedKmh;

        Sample(long timestampMillis, double speedKmh) {
            this.timestampMillis = timestampMillis;
            this.speedKmh = speedKmh;
        }
    }

    private final Deque<Sample> samples = new ArrayDeque<>();

    public void record(long timestampMillis, double speedKmh, boolean eligible) {
        if (!eligible || timestampMillis <= 0L || !Double.isFinite(speedKmh)) {
            return;
        }
        if (speedKmh < MIN_SPEED_KMH || speedKmh > MAX_PLAUSIBLE_SPEED_KMH) {
            return;
        }
        Sample last = samples.peekLast();
        if (last != null && timestampMillis <= last.timestampMillis) {
            return;
        }
        samples.addLast(new Sample(timestampMillis, speedKmh));
        while (samples.size() > MAX_SAMPLES) {
            samples.removeFirst();
        }
    }

    public void clear() {
        samples.clear();
    }

    public int size() {
        return samples.size();
    }

    @NonNull
    public Snapshot snapshot(long nowMillis) {
        if (samples.isEmpty() || nowMillis <= 0L) {
            return Snapshot.none();
        }
        // Drop samples outside the rolling freshness window or from the future.
        while (!samples.isEmpty()) {
            Sample first = samples.peekFirst();
            if (first == null) {
                break;
            }
            long age = nowMillis - first.timestampMillis;
            if (age > WINDOW_MILLIS || first.timestampMillis > nowMillis + 5_000L) {
                samples.removeFirst();
            } else {
                break;
            }
        }
        if (samples.isEmpty()) {
            return Snapshot.none();
        }
        Sample first = samples.peekFirst();
        Sample last = samples.peekLast();
        int count = samples.size();
        if (first == null || last == null
                || nowMillis - last.timestampMillis > WINDOW_MILLIS) {
            samples.clear();
            return Snapshot.none();
        }
        long span = Math.max(0L, last.timestampMillis - first.timestampMillis);
        if (count < MIN_SAMPLES || span < MIN_SPAN_MILLIS) {
            return new Snapshot(false, Double.NaN, count, span, last.timestampMillis);
        }
        List<Double> speeds = new ArrayList<>(count);
        for (Sample sample : samples) {
            speeds.add(sample.speedKmh);
        }
        Collections.sort(speeds);
        double median;
        int mid = speeds.size() / 2;
        if (speeds.size() % 2 == 1) {
            median = speeds.get(mid);
        } else {
            median = (speeds.get(mid - 1) + speeds.get(mid)) / 2.0;
        }
        if (!Double.isFinite(median) || median < MIN_SPEED_KMH) {
            return Snapshot.none();
        }
        return new Snapshot(true, median, count, span, last.timestampMillis);
    }
}
