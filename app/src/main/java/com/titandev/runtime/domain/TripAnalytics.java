package com.titandev.runtime.domain;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.titandev.runtime.data.local.entity.StopTimeLogEntity;
import com.titandev.runtime.data.local.entity.TripEntity;

import java.util.List;

/**
 * Derived journey analytics shared by the history detail sheet, exports and tests.
 *
 * <p>Actual duration is always derived from the trip's chronological start and end timestamps.
 * Expected duration uses the preserved full-route expected arrival for normal completed journeys.
 * A partial journey ended at an intermediate stop is never compared with the full-destination
 * expected arrival: its expected duration is available only when the trip's own stop log for the
 * actual alighting stop carries a valid preserved initial expected reach baseline, and is
 * otherwise unavailable.</p>
 *
 * <p>Analyzer counters (moving, stop dwell, confirmed traffic delay, unexpected halt and slow
 * congestion estimate) are reported separately and are never summed to manufacture a total
 * journey duration. Confirmed traffic delay comes from the trip's traffic-evidence-backed total;
 * estimated delay is the sum of non-overlapping per-segment delay estimates from stop logs and is
 * unavailable when no stop logs exist.</p>
 */
public final class TripAnalytics {

    public final long startMillis;
    public final long endMillis;

    @Nullable
    public final Long actualDurationSec;

    @Nullable
    public final Long expectedDurationSec;

    @NonNull
    public final TripArrivalStatus arrival;

    public final long movingSec;
    public final long dwellSec;
    public final long confirmedTrafficDelaySec;
    public final long unexpectedHaltSec;
    public final long slowCongestionSec;

    @Nullable
    public final Long estimatedDelaySec;

    public final int stopLogCount;

    private TripAnalytics(
            long startMillis,
            long endMillis,
            @Nullable Long actualDurationSec,
            @Nullable Long expectedDurationSec,
            @NonNull TripArrivalStatus arrival,
            long movingSec,
            long dwellSec,
            long confirmedTrafficDelaySec,
            long unexpectedHaltSec,
            long slowCongestionSec,
            @Nullable Long estimatedDelaySec,
            int stopLogCount) {
        this.startMillis = startMillis;
        this.endMillis = endMillis;
        this.actualDurationSec = actualDurationSec;
        this.expectedDurationSec = expectedDurationSec;
        this.arrival = arrival;
        this.movingSec = movingSec;
        this.dwellSec = dwellSec;
        this.confirmedTrafficDelaySec = confirmedTrafficDelaySec;
        this.unexpectedHaltSec = unexpectedHaltSec;
        this.slowCongestionSec = slowCongestionSec;
        this.estimatedDelaySec = estimatedDelaySec;
        this.stopLogCount = stopLogCount;
    }

    @NonNull
    public static TripAnalytics from(
            @Nullable TripEntity trip,
            @Nullable List<StopTimeLogEntity> logs) {
        if (trip == null) {
            return new TripAnalytics(
                    0L, 0L, null, null, TripArrivalStatus.evaluate(0L, 0L, 0L),
                    0L, 0L, 0L, 0L, 0L, null, 0);
        }
        long startMillis = trip.getDisplayStartMillis();
        long endMillis = trip.getEffectiveEndMillis();
        Long actualDurationSec = startMillis > 0L && endMillis > startMillis
                ? Long.valueOf((endMillis - startMillis) / 1000L)
                : null;
        long expectedArrivalMillis = trip.initialExpectedArrivalMillis != null
                ? trip.initialExpectedArrivalMillis : 0L;
        Long expectedDurationSec = resolveExpectedDurationSec(trip, logs, startMillis,
                expectedArrivalMillis);

        Long estimatedDelaySec = null;
        int stopLogCount = 0;
        if (logs != null) {
            long estimateSum = 0L;
            for (StopTimeLogEntity log : logs) {
                if (log == null) {
                    continue;
                }
                stopLogCount++;
                estimateSum += Math.max(0L, log.segmentDelayEstimateSec);
            }
            if (stopLogCount > 0) {
                estimatedDelaySec = estimateSum;
            }
        }

        return new TripAnalytics(
                startMillis,
                endMillis,
                actualDurationSec,
                expectedDurationSec,
                TripArrivalStatus.evaluate(trip),
                Math.max(0L, trip.totalMovingSec),
                Math.max(0L, trip.totalStopDwellSec),
                Math.max(0L, trip.totalTrafficDelaySec),
                Math.max(0L, trip.totalUnexpectedHaltSec),
                Math.max(0L, trip.totalSlowCongestionSec),
                estimatedDelaySec,
                stopLogCount);
    }

    @Nullable
    private static Long resolveExpectedDurationSec(
            @NonNull TripEntity trip,
            @Nullable List<StopTimeLogEntity> logs,
            long startMillis,
            long fullRouteExpectedArrivalMillis) {
        if (trip.isPartialJourney()) {
            if (startMillis <= 0L) {
                return null;
            }
            Long alightingBaselineMillis =
                    resolveAlightingStopBaselineMillis(trip, logs, startMillis);
            return alightingBaselineMillis != null
                    ? Long.valueOf((alightingBaselineMillis - startMillis) / 1000L)
                    : null;
        }
        return startMillis > 0L && fullRouteExpectedArrivalMillis > startMillis
                ? Long.valueOf((fullRouteExpectedArrivalMillis - startMillis) / 1000L)
                : null;
    }

    /**
     * Resolves the preserved initial expected reach for the actual alighting stop from this
     * trip's own stop-time log. The full-destination expected arrival and current route geometry
     * are never used for a partial journey.
     */
    @Nullable
    private static Long resolveAlightingStopBaselineMillis(
            @NonNull TripEntity trip,
            @Nullable List<StopTimeLogEntity> logs,
            long startMillis) {
        if (logs == null || trip.alightingStopId == null
                || trip.alightingStopId.trim().isEmpty()) {
            return null;
        }
        String alightingStopId = trip.alightingStopId.trim();
        for (StopTimeLogEntity log : logs) {
            if (log == null || log.tripId != trip.tripId
                    || log.stopId == null
                    || !alightingStopId.equals(log.stopId.trim())) {
                continue;
            }
            if (log.predictedReachMillis > startMillis) {
                return Long.valueOf(log.predictedReachMillis);
            }
        }
        return null;
    }

    public boolean hasActualDuration() {
        return actualDurationSec != null;
    }

    public boolean hasExpectedDuration() {
        return expectedDurationSec != null;
    }

    /**
     * True when at least one mutually exclusive analyzer state counter is available to draw
     * in the composition breakdown; the counters are not used to derive actual duration.
     */
    public boolean hasBreakdownCounters() {
        return movingSec + dwellSec + confirmedTrafficDelaySec + unexpectedHaltSec > 0L;
    }

    /**
     * Denominator for the composition bar only (not journey duration). Returns 1 as a safe
     * divisor when no counters are present.
     */
    public long breakdownBarTotalSec() {
        long total = movingSec + dwellSec + confirmedTrafficDelaySec + unexpectedHaltSec;
        return total > 0L ? total : 1L;
    }
}
