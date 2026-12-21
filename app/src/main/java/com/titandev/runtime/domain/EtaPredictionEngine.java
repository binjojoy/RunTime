package com.titandev.runtime.domain;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Pure-Java ETA prediction engine combining:
 * 1) Map Baseline ETA (OSRM car baseline scaled by service class + expected stop dwells)
 * 2) Historical Live Percentiles (P10 Best, P50 Avg, P90 Worst) when >= 3 matching trips exist
 * 3) Live Trip Accumulated Delay shift
 */
public final class EtaPredictionEngine {

    public static final int MIN_HISTORICAL_TRIPS = 3;
    public static final long HISTORICAL_WINDOW_MINUTES = 90L;

    /**
     * Input stop descriptor for ETA calculation.
     */
    public static final class RouteStopInput {
        public final String stopId;
        public final StopType stopType;
        public final boolean isFareStage;
        public final int defaultDwellSec;
        public final long mapBaselineOffsetSec;

        public RouteStopInput(
                String stopId,
                StopType stopType,
                boolean isFareStage,
                int defaultDwellSec,
                long mapBaselineOffsetSec) {
            this.stopId = stopId;
            this.stopType = stopType;
            this.isFareStage = isFareStage;
            this.defaultDwellSec = defaultDwellSec;
            this.mapBaselineOffsetSec = mapBaselineOffsetSec;
        }
    }

    /**
     * Historical observation for a single stop from a past trip.
     */
    public static final class HistoricalStopSample {
        public final String stopId;
        public final long elapsedFromOriginSec;
        public final long dwellSec;
        public final ServiceClass serviceClass;
        public final int dayOfWeek; // 1..7 (ISO-8601)
        public final int departureMinuteOfDay; // 0..1439

        public HistoricalStopSample(
                String stopId,
                long elapsedFromOriginSec,
                long dwellSec,
                ServiceClass serviceClass,
                int dayOfWeek,
                int departureMinuteOfDay) {
            this.stopId = stopId;
            this.elapsedFromOriginSec = elapsedFromOriginSec;
            this.dwellSec = dwellSec;
            this.serviceClass = serviceClass;
            this.dayOfWeek = dayOfWeek;
            this.departureMinuteOfDay = departureMinuteOfDay;
        }
    }

    /**
     * Structured ETA prediction for a single stop.
     */
    public static final class StopEtaPrediction {
        public final String stopId;
        public final long baselineReachMillis;
        public final long baselineLeaveMillis;
        public final long bestReachMillis;
        public final long avgReachMillis;
        public final long worstReachMillis;
        public final long avgLeaveMillis;
        public final long deltaVsBaselineMinutes;
        public final boolean hasHistoricalData;
        public final int historicalSampleCount;

        public StopEtaPrediction(
                String stopId,
                long baselineReachMillis,
                long baselineLeaveMillis,
                long bestReachMillis,
                long avgReachMillis,
                long worstReachMillis,
                long avgLeaveMillis,
                long deltaVsBaselineMinutes,
                boolean hasHistoricalData,
                int historicalSampleCount) {
            this.stopId = stopId;
            this.baselineReachMillis = baselineReachMillis;
            this.baselineLeaveMillis = baselineLeaveMillis;
            this.bestReachMillis = bestReachMillis;
            this.avgReachMillis = avgReachMillis;
            this.worstReachMillis = worstReachMillis;
            this.avgLeaveMillis = avgLeaveMillis;
            this.deltaVsBaselineMinutes = deltaVsBaselineMinutes;
            this.hasHistoricalData = hasHistoricalData;
            this.historicalSampleCount = historicalSampleCount;
        }
    }

    private EtaPredictionEngine() {
    }

    /**
     * Computes the expected service-class journey duration in seconds from a raw map
     * (OSRM driving) baseline: scaled running time plus expected intermediate-stop dwell.
     * Reuses {@link #predict} so route cards and the per-stop timeline stay consistent.
     * Returns 0 when the ordered stop baseline inputs are insufficient.
     */
    public static long estimateTotalBaselineDurationSec(
            ServiceClass serviceClass,
            List<RouteStopInput> stops) {
        if (stops == null || stops.size() < 2) {
            return 0L;
        }
        List<StopEtaPrediction> predictions = predict(
                0L,
                serviceClass,
                1,
                0,
                stops,
                Collections.emptyList(),
                0L);
        if (predictions.isEmpty()) {
            return 0L;
        }
        long destinationBaselineMillis = predictions.get(predictions.size() - 1).baselineReachMillis;
        return destinationBaselineMillis > 0L ? destinationBaselineMillis / 1000L : 0L;
    }

    /**
     * Computes per-stop ETA predictions for a trip.
     *
     * @param tripStartMillis          actual or planned departure timestamp
     * @param serviceClass             bus service class
     * @param dayOfWeek                1..7 (ISO-8601)
     * @param departureMinuteOfDay     0..1439
     * @param stops                    ordered stops along the route
     * @param historicalSamples        historical stop observations (may be empty)
     * @param accumulatedLiveDelaySec  current live delay accumulated so far (>= 0)
     */
    public static List<StopEtaPrediction> predict(
            long tripStartMillis,
            ServiceClass serviceClass,
            int dayOfWeek,
            int departureMinuteOfDay,
            List<RouteStopInput> stops,
            List<HistoricalStopSample> historicalSamples,
            long accumulatedLiveDelaySec) {
        if (stops == null || stops.isEmpty()) {
            return Collections.emptyList();
        }

        ServiceClassProfile profile = ServiceClassProfile.of(serviceClass);
        boolean queryIsWeekend = isWeekend(dayOfWeek);
        long delayMillis = Math.max(0L, accumulatedLiveDelaySec) * 1000L;
        int normalizedDepartureMinute = ((departureMinuteOfDay % 1440) + 1440) % 1440;

        List<StopEtaPrediction> predictions = new ArrayList<>(stops.size());
        long cumulativeDwellSec = 0L;

        for (int i = 0; i < stops.size(); i++) {
            RouteStopInput stop = stops.get(i);
            boolean isOrigin = (i == 0);
            boolean isDest = (i == stops.size() - 1);

            long scaledRunningSec = profile.computeRunningDurationSec(stop.mapBaselineOffsetSec);
            int expectedDwellSec = (isOrigin || isDest)
                    ? 0
                    : profile.expectedDwellSec(stop.stopType, stop.isFareStage, stop.defaultDwellSec);

            long baselineReachMillis = tripStartMillis + (scaledRunningSec + cumulativeDwellSec) * 1000L;
            long baselineLeaveMillis = baselineReachMillis + expectedDwellSec * 1000L;

            List<Long> matchingElapsedSec = new ArrayList<>();
            List<Long> matchingDwellSec = new ArrayList<>();
            if (historicalSamples != null) {
                for (HistoricalStopSample sample : historicalSamples) {
                    if (sample == null) {
                        continue;
                    }
                    if (!stop.stopId.equals(sample.stopId)) {
                        continue;
                    }
                    if (sample.serviceClass != serviceClass) {
                        continue;
                    }
                    if (isWeekend(sample.dayOfWeek) != queryIsWeekend) {
                        continue;
                    }
                    if (sample.elapsedFromOriginSec < 0L || sample.dwellSec < 0L) {
                        continue;
                    }
                    int sampleDeparture = ((sample.departureMinuteOfDay % 1440) + 1440) % 1440;
                    if (minuteDistance(sampleDeparture, normalizedDepartureMinute) <= HISTORICAL_WINDOW_MINUTES) {
                        matchingElapsedSec.add(sample.elapsedFromOriginSec);
                        matchingDwellSec.add(sample.dwellSec);
                    }
                }
            }

            boolean hasHistory = matchingElapsedSec.size() >= MIN_HISTORICAL_TRIPS;
            long bestReachMillis;
            long avgReachMillis;
            long worstReachMillis;
            long avgLeaveMillis;

            if (hasHistory) {
                Collections.sort(matchingElapsedSec);
                Collections.sort(matchingDwellSec);
                long p10Sec = percentile(matchingElapsedSec, 0.10);
                long p50Sec = percentile(matchingElapsedSec, 0.50);
                long p90Sec = percentile(matchingElapsedSec, 0.90);
                long p50DwellSec = percentile(matchingDwellSec, 0.50);

                bestReachMillis = tripStartMillis + p10Sec * 1000L + delayMillis;
                avgReachMillis = tripStartMillis + p50Sec * 1000L + delayMillis;
                worstReachMillis = tripStartMillis + p90Sec * 1000L + delayMillis;
                avgLeaveMillis = avgReachMillis + p50DwellSec * 1000L;
            } else {
                bestReachMillis = baselineReachMillis + delayMillis;
                avgReachMillis = baselineReachMillis + delayMillis;
                worstReachMillis = baselineReachMillis + delayMillis;
                avgLeaveMillis = baselineLeaveMillis + delayMillis;
            }

            long deltaMin = Math.round((avgReachMillis - baselineReachMillis) / 60000.0);

            predictions.add(new StopEtaPrediction(
                    stop.stopId,
                    baselineReachMillis,
                    baselineLeaveMillis,
                    bestReachMillis,
                    avgReachMillis,
                    worstReachMillis,
                    avgLeaveMillis,
                    deltaMin,
                    hasHistory,
                    matchingElapsedSec.size()));

            cumulativeDwellSec += expectedDwellSec;
        }

        return predictions;
    }

    private static boolean isWeekend(int dayOfWeek) {
        return dayOfWeek == 6 || dayOfWeek == 7;
    }

    private static long minuteDistance(int minA, int minB) {
        int diff = Math.abs(minA - minB);
        return Math.min(diff, 1440 - diff);
    }

    /**
     * Nearest-rank / linear-interpolated percentile over a sorted non-empty list.
     */
    static long percentile(List<Long> sorted, double p) {
        if (sorted.isEmpty()) {
            return 0L;
        }
        if (sorted.size() == 1) {
            return sorted.get(0);
        }
        double idx = p * (sorted.size() - 1);
        int lo = (int) Math.floor(idx);
        int hi = (int) Math.ceil(idx);
        if (lo == hi) {
            return sorted.get(lo);
        }
        double frac = idx - lo;
        return Math.round(sorted.get(lo) + frac * (sorted.get(hi) - sorted.get(lo)));
    }
}
