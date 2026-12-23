package com.titandev.runtime.domain;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Pure-Java live remaining-route ETA projection.
 *
 * <p>The protected initial service-class expected baseline (scaled map running duration plus
 * eligible stop dwells) is never modified. Each projection starts from that baseline prior,
 * applies the current schedule deviation derived from accepted route progress and recorded stop
 * reach/leave times, blends toward validated historical patterns when enough matching trips
 * exist, then adjusts remaining running time with observed completed-segment ratios and stable
 * multi-sample speed evidence. Early progress moves later ETAs earlier; delayed stops or halts
 * move them later. A reached stop always reports recorded actual reach/leave timing and never a
 * future prediction.</p>
 */
public final class LiveEtaProjection {

    public static final int MIN_HISTORICAL_TRIPS = EtaPredictionEngine.MIN_HISTORICAL_TRIPS;
    public static final double MIN_SPEED_EVIDENCE_KMH = StableSpeedEstimator.MIN_SPEED_KMH;
    public static final int MIN_SPEED_SAMPLES = StableSpeedEstimator.MIN_SAMPLES;
    public static final long MIN_SPEED_SPAN_MILLIS = StableSpeedEstimator.MIN_SPAN_MILLIS;
    public static final double MIN_TIME_MULTIPLIER = 0.55;
    public static final double MAX_TIME_MULTIPLIER = 1.8;
    public static final double MAX_SPEED_WEIGHT = 0.80;
    public static final double MAX_SEGMENT_WEIGHT = 0.45;
    public static final double BASELINE_CONFIDENCE = 0.50;
    public static final double LOW_QUALITY_CONFIDENCE = 0.20;
    public static final double MAX_CONFIDENCE = 0.85;

    public static final class StopSpec {
        public final int index;
        public final String stopId;
        public final StopType stopType;
        public final boolean isFareStage;
        public final int defaultDwellSec;
        public final long mapBaselineOffsetSec;
        public final double distanceFromOriginKm;

        public StopSpec(
                int index,
                @Nullable String stopId,
                @Nullable StopType stopType,
                boolean isFareStage,
                int defaultDwellSec,
                long mapBaselineOffsetSec,
                double distanceFromOriginKm) {
            this.index = index;
            this.stopId = stopId != null ? stopId : "";
            this.stopType = stopType != null ? stopType : StopType.PASSING_STOP;
            this.isFareStage = isFareStage;
            this.defaultDwellSec = Math.max(0, defaultDwellSec);
            this.mapBaselineOffsetSec = Math.max(0L, mapBaselineOffsetSec);
            this.distanceFromOriginKm = Math.max(0.0, distanceFromOriginKm);
        }
    }

    /**
     * All inputs for one projection. The engine never mutates the supplied arrays or lists.
     */
    public static final class Input {
        public long nowMillis;
        public long baselineReferenceMillis;
        public ServiceClass serviceClass = ServiceClass.ORD;
        public int dayOfWeek = 1;
        public int departureMinuteOfDay = 0;
        public List<StopSpec> stops = Collections.emptyList();
        public long[] initialExpectedReachMillis = new long[0];
        public long[] initialExpectedLeaveMillis = new long[0];
        public long[] observedReachMillis = new long[0];
        public long[] observedLeaveMillis = new long[0];
        public boolean[] passageInferred = new boolean[0];
        public int currentStopIndex = -1;
        public double progressFraction = 0.0;
        public double distanceAlongRouteKm = 0.0;
        public double routeLengthMeters = 0.0;
        public double stableSpeedKmh = Double.NaN;
        public int stableSpeedSampleCount = 0;
        public long stableSpeedSpanMillis = 0L;
        public boolean lowQuality = false;
        public boolean paused = false;
        public boolean insideStop = false;
        public boolean movementContextEligible = false;
        public List<EtaPredictionEngine.HistoricalStopSample> historicalSamples =
                Collections.emptyList();

        public void setSpeedEvidence(@Nullable StableSpeedEstimator.Snapshot snapshot) {
            if (snapshot != null && snapshot.hasEvidence) {
                stableSpeedKmh = snapshot.stableSpeedKmh;
                stableSpeedSampleCount = snapshot.sampleCount;
                stableSpeedSpanMillis = snapshot.spanMillis;
            } else {
                stableSpeedKmh = Double.NaN;
                stableSpeedSampleCount = 0;
                stableSpeedSpanMillis = 0L;
            }
        }
    }

    public static final class StopProjection {
        public final int stopIndex;
        @NonNull
        public final String stopId;
        @NonNull
        public final StopProgressStatus status;
        public final long baselineReachMillis;
        public final long baselineLeaveMillis;
        public final long liveReachMillis;
        public final long liveLeaveMillis;
        public final boolean hasObservedReach;
        public final boolean hasObservedLeave;
        public final boolean passageInferred;
        @NonNull
        public final EtaEstimateSource source;
        public final double confidence;

        StopProjection(
                int stopIndex,
                @NonNull String stopId,
                @NonNull StopProgressStatus status,
                long baselineReachMillis,
                long baselineLeaveMillis,
                long liveReachMillis,
                long liveLeaveMillis,
                boolean hasObservedReach,
                boolean hasObservedLeave,
                boolean passageInferred,
                @NonNull EtaEstimateSource source,
                double confidence) {
            this.stopIndex = stopIndex;
            this.stopId = stopId;
            this.status = status;
            this.baselineReachMillis = baselineReachMillis;
            this.baselineLeaveMillis = baselineLeaveMillis;
            this.liveReachMillis = liveReachMillis;
            this.liveLeaveMillis = liveLeaveMillis;
            this.hasObservedReach = hasObservedReach;
            this.hasObservedLeave = hasObservedLeave;
            this.passageInferred = passageInferred;
            this.source = source;
            this.confidence = confidence;
        }
    }

    public static final class Result {
        @NonNull
        public final List<StopProjection> stops;
        public final long destinationArrivalMillis;
        @NonNull
        public final EtaEstimateSource destinationSource;
        public final double destinationConfidence;
        public final double effectiveSpeedKmh;
        public final double speedWeight;
        public final double segmentWeight;

        Result(
                @NonNull List<StopProjection> stops,
                long destinationArrivalMillis,
                @NonNull EtaEstimateSource destinationSource,
                double destinationConfidence,
                double effectiveSpeedKmh,
                double speedWeight,
                double segmentWeight) {
            this.stops = Collections.unmodifiableList(new ArrayList<>(stops));
            this.destinationArrivalMillis = destinationArrivalMillis;
            this.destinationSource = destinationSource;
            this.destinationConfidence = destinationConfidence;
            this.effectiveSpeedKmh = effectiveSpeedKmh;
            this.speedWeight = speedWeight;
            this.segmentWeight = segmentWeight;
        }

        @NonNull
        public static Result empty() {
            return new Result(
                    Collections.<StopProjection>emptyList(),
                    0L,
                    EtaEstimateSource.UNAVAILABLE,
                    0.0,
                    Double.NaN,
                    0.0,
                    0.0);
        }
    }

    private static final class ProgressAnchor {
        final long baselineTimeMillis;
        final int futureDwellStartIndex;

        ProgressAnchor(long baselineTimeMillis, int futureDwellStartIndex) {
            this.baselineTimeMillis = baselineTimeMillis;
            this.futureDwellStartIndex = futureDwellStartIndex;
        }
    }

    private LiveEtaProjection() {
    }

    @NonNull
    public static Result project(@Nullable Input input) {
        if (input == null || input.stops == null || input.stops.isEmpty()) {
            return Result.empty();
        }
        final List<StopSpec> specs = input.stops;
        final int n = specs.size();
        final long nowMillis = input.nowMillis > 0L ? input.nowMillis : System.currentTimeMillis();
        final long referenceMillis = input.baselineReferenceMillis > 0L
                ? input.baselineReferenceMillis : nowMillis;
        final ServiceClass serviceClass = input.serviceClass != null
                ? input.serviceClass : ServiceClass.ORD;
        final int dayOfWeek = input.dayOfWeek >= 1 && input.dayOfWeek <= 7
                ? input.dayOfWeek : 1;
        final int departureMinute = ((input.departureMinuteOfDay % 1440) + 1440) % 1440;

        List<EtaPredictionEngine.RouteStopInput> routeInputs = new ArrayList<>(n);
        for (StopSpec spec : specs) {
            routeInputs.add(new EtaPredictionEngine.RouteStopInput(
                    spec.stopId,
                    spec.stopType,
                    spec.isFareStage,
                    spec.defaultDwellSec,
                    spec.mapBaselineOffsetSec));
        }
        List<EtaPredictionEngine.StopEtaPrediction> fallbackBaseline =
                EtaPredictionEngine.predict(
                        referenceMillis,
                        serviceClass,
                        dayOfWeek,
                        departureMinute,
                        routeInputs,
                        Collections.emptyList(),
                        0L);

        long[] inputReach = input.initialExpectedReachMillis != null
                ? input.initialExpectedReachMillis : new long[0];
        long[] inputLeave = input.initialExpectedLeaveMillis != null
                ? input.initialExpectedLeaveMillis : new long[0];
        long[] baseReach = new long[n];
        long[] baseLeave = new long[n];
        for (int i = 0; i < n; i++) {
            long fallbackReach = i < fallbackBaseline.size()
                    ? fallbackBaseline.get(i).baselineReachMillis : referenceMillis;
            long fallbackLeave = i < fallbackBaseline.size()
                    ? fallbackBaseline.get(i).baselineLeaveMillis : fallbackReach;
            baseReach[i] = i < inputReach.length && inputReach[i] > 0L
                    ? inputReach[i] : fallbackReach;
            baseLeave[i] = i < inputLeave.length && inputLeave[i] > 0L
                    ? inputLeave[i] : fallbackLeave;
            if (baseLeave[i] < baseReach[i]) {
                baseLeave[i] = baseReach[i];
            }
        }

        List<EtaPredictionEngine.HistoricalStopSample> historySamples =
                input.historicalSamples != null
                        ? input.historicalSamples
                        : Collections.<EtaPredictionEngine.HistoricalStopSample>emptyList();
        List<EtaPredictionEngine.StopEtaPrediction> historyPredictions =
                historySamples.isEmpty()
                        ? null
                        : EtaPredictionEngine.predict(
                                referenceMillis,
                                serviceClass,
                                dayOfWeek,
                                departureMinute,
                                routeInputs,
                                historySamples,
                                0L);

        long[] observedReach = input.observedReachMillis != null
                ? input.observedReachMillis : new long[0];
        long[] observedLeave = input.observedLeaveMillis != null
                ? input.observedLeaveMillis : new long[0];
        boolean[] passageInferred = input.passageInferred != null
                ? input.passageInferred : new boolean[0];

        double[] stopFractions = computeStopFractions(specs, baseReach);
        double routeMeters = resolveRouteMeters(input, specs);
        double progress = normalizeProgress(input, routeMeters, specs);
        double currentDistanceMeters = resolveCurrentDistanceMeters(
                input, routeMeters, progress, specs);
        double currentDistanceRounded = Math.max(0.0, currentDistanceMeters);

        int highestObservedReach = -1;
        int highestObservedLeave = -1;
        for (int i = 0; i < n; i++) {
            boolean inferred = i < passageInferred.length && passageInferred[i];
            if (!inferred && i < observedReach.length && observedReach[i] > 0L) {
                highestObservedReach = i;
            }
            if (!inferred && i < observedLeave.length && observedLeave[i] > 0L) {
                highestObservedLeave = i;
            }
        }

        // Completed observed segment ratios (only real observed, non-inferred segments).
        long totalBaseRunningMs = 0L;
        for (int k = 1; k < n; k++) {
            totalBaseRunningMs += Math.max(0L, baseReach[k] - baseLeave[k - 1]);
        }
        double observedBaselineSegmentMs = 0.0;
        double weightedRatioSum = 0.0;
        int observedSegments = 0;
        for (int k = 1; k < n; k++) {
            if (isInferred(passageInferred, k - 1) || isInferred(passageInferred, k)) {
                continue;
            }
            long prevLeave = (k - 1) < observedLeave.length ? observedLeave[k - 1] : 0L;
            long curReach = k < observedReach.length ? observedReach[k] : 0L;
            if (prevLeave <= 0L || curReach <= prevLeave) {
                continue;
            }
            long baseSegmentMs = baseReach[k] - baseLeave[k - 1];
            if (baseSegmentMs <= 500L) {
                continue;
            }
            long actualSegmentMs = curReach - prevLeave;
            if (actualSegmentMs <= 0L || actualSegmentMs > 6L * 60L * 60L * 1000L) {
                continue;
            }
            double ratio = clamp((double) actualSegmentMs / (double) baseSegmentMs,
                    MIN_TIME_MULTIPLIER, MAX_TIME_MULTIPLIER);
            weightedRatioSum += ratio * baseSegmentMs;
            observedBaselineSegmentMs += baseSegmentMs;
            observedSegments++;
        }
        double segmentRatio = observedBaselineSegmentMs > 0.0
                ? weightedRatioSum / observedBaselineSegmentMs : 1.0;
        double observedShare = totalBaseRunningMs > 0L
                ? Math.min(1.0, observedBaselineSegmentMs / (double) totalBaseRunningMs)
                : 0.0;

        boolean usableLive = !input.lowQuality && !input.paused;
        double segmentWeight = 0.0;
        if (observedSegments > 0 && usableLive) {
            segmentWeight = clamp(0.35 + 0.50 * observedShare, 0.10, MAX_SEGMENT_WEIGHT);
        }

        boolean speedEligible = usableLive
                && !input.insideStop
                && input.movementContextEligible
                && input.stableSpeedSampleCount >= MIN_SPEED_SAMPLES
                && Double.isFinite(input.stableSpeedKmh)
                && input.stableSpeedKmh >= MIN_SPEED_EVIDENCE_KMH
                && input.stableSpeedKmh <= StableSpeedEstimator.MAX_PLAUSIBLE_SPEED_KMH
                && input.stableSpeedSpanMillis >= MIN_SPEED_SPAN_MILLIS;
        double speedWeight = 0.0;
        if (speedEligible) {
            double countFactor = clamp(input.stableSpeedSampleCount / 5.0, 0.0, 1.0);
            double spanFactor = clamp(input.stableSpeedSpanMillis / 10_000.0, 0.0, 1.0);
            speedWeight = Math.min(MAX_SPEED_WEIGHT,
                    0.30 + 0.30 * countFactor + 0.20 * spanFactor);
        }

        // A stop that has been reached but not left yet is the current dwell anchor.
        int currentStop = input.currentStopIndex;
        int dwellingIndex = -1;
        if (input.insideStop && currentStop >= 0 && currentStop < n
                && isObservedTime(observedReach, passageInferred, currentStop)
                && !hasLeave(observedLeave, passageInferred, currentStop)) {
            dwellingIndex = currentStop;
        }

        ProgressAnchor anchor = null;
        if (dwellingIndex < 0) {
            anchor = computeProgressAnchor(
                    baseReach, baseLeave, stopFractions, progress,
                    observedLeave, passageInferred, currentStop, input.insideStop);
        }

        boolean hasLiveEvidence = progress > 0.005
                || observedSegments > 0
                || highestObservedReach >= 0
                || highestObservedLeave >= 0
                || speedWeight > 0.0;

        List<StopProjection> projections = new ArrayList<>(n);
        long lastLiveReach = 0L;
        long lastLiveLeave = 0L;
        for (int i = 0; i < n; i++) {
            StopSpec spec = specs.get(i);
            StopProgressStatus status;
            if (i < currentStop) {
                status = StopProgressStatus.PASSED;
            } else if (i == currentStop) {
                status = StopProgressStatus.CURRENT;
            } else {
                status = StopProgressStatus.UPCOMING;
            }

            boolean recordedReach = i < observedReach.length && observedReach[i] > 0L;
            boolean recordedLeave = i < observedLeave.length && observedLeave[i] > 0L;
            boolean inferred = i < passageInferred.length && passageInferred[i];
            long liveReach;
            long liveLeave;
            boolean hasObservedReach = false;
            boolean hasObservedLeave = false;
            EtaEstimateSource stopSource;
            double stopConfidence;

            if (recordedReach) {
                liveReach = observedReach[i];
                hasObservedReach = !inferred;
                long dwellMs = Math.max(0L, baseLeave[i] - baseReach[i]);
                if (recordedLeave) {
                    liveLeave = Math.max(liveReach, observedLeave[i]);
                    hasObservedLeave = !inferred;
                } else if (i == dwellingIndex) {
                    liveLeave = Math.max(liveReach, Math.max(nowMillis, liveReach + dwellMs));
                } else if (inferred) {
                    liveLeave = liveReach + dwellMs;
                } else if (status == StopProgressStatus.PASSED) {
                    liveLeave = Math.max(liveReach,
                            Math.min(nowMillis, liveReach + dwellMs));
                } else {
                    liveLeave = Math.max(liveReach, Math.max(nowMillis, liveReach + dwellMs));
                }
                if (inferred) {
                    stopSource = EtaEstimateSource.SERVICE_CLASS_BASELINE;
                    stopConfidence = 0.30;
                } else {
                    stopSource = EtaEstimateSource.LIVE_GPS_ADJUSTED;
                    stopConfidence = 0.85;
                }
            } else if (status == StopProgressStatus.PASSED && currentStop > i) {
                // A passed stop without recorded reach must never show a future ETA.
                liveReach = 0L;
                liveLeave = 0L;
                stopSource = EtaEstimateSource.UNAVAILABLE;
                stopConfidence = 0.0;
            } else {
                // Future projection from the protected baseline prior.
                boolean historyAvailable = false;
                long historyOffset = 0L;
                double historySpreadSec = -1.0;
                if (historyPredictions != null && i < historyPredictions.size()) {
                    EtaPredictionEngine.StopEtaPrediction history = historyPredictions.get(i);
                    if (history != null
                            && history.hasHistoricalData
                            && history.historicalSampleCount >= MIN_HISTORICAL_TRIPS) {
                        historyAvailable = true;
                        historyOffset = history.avgReachMillis - history.baselineReachMillis;
                        historySpreadSec = Math.max(0L,
                                history.worstReachMillis - history.bestReachMillis) / 1000.0;
                    }
                }
                double liveStrength = clamp(progress / 0.25, 0.0, 1.0);
                if (observedSegments > 0) {
                    liveStrength = Math.max(liveStrength, 0.5);
                }
                if (speedWeight > 0.0) {
                    liveStrength = Math.max(liveStrength, 0.5);
                }
                if (highestObservedLeave >= 0) {
                    liveStrength = Math.max(liveStrength, 0.4);
                } else if (highestObservedReach >= 0) {
                    liveStrength = Math.max(liveStrength, 0.25);
                }
                double historyWeight = historyAvailable ? 1.0 - liveStrength : 0.0;
                boolean historyApplied = historyAvailable && historyWeight > 0.001;
                long historyAdjust = historyApplied
                        ? Math.round(historyOffset * historyWeight) : 0L;

                if (!usableLive) {
                    // Conservative prior from the protected baseline at the current progress anchor.
                    // A long halt/outage must never pull the ETA earlier than the remaining baseline.
                    long prior = computeProjectedArrivalPrior(
                            anchor, dwellingIndex, i, observedReach, baseReach, baseLeave,
                            nowMillis, 0L);
                    if (lastLiveLeave > 0L && prior < lastLiveLeave) {
                        prior = lastLiveLeave;
                    }
                    if (prior < nowMillis) {
                        prior = nowMillis;
                    }
                    liveReach = prior;
                    liveLeave = liveReach + Math.max(0L, baseLeave[i] - baseReach[i]);
                    stopSource = EtaEstimateSource.SERVICE_CLASS_BASELINE;
                    stopConfidence = LOW_QUALITY_CONFIDENCE;
                } else {
                    long baseArrivalPrior = computeProjectedArrivalPrior(
                            anchor, dwellingIndex, i, observedReach, baseReach, baseLeave,
                            nowMillis, historyAdjust);
                    long priorRemainingMs = Math.max(0L, baseArrivalPrior - nowMillis);
                    long intermediateDwellMs = computeIntermediateDwells(
                            anchor, dwellingIndex, i, observedReach, passageInferred,
                            baseReach, baseLeave);
                    long baselineRunningRemainingMs = Math.max(0L,
                            priorRemainingMs - Math.max(0L, intermediateDwellMs));

                    double runningMs = (double) baselineRunningRemainingMs;
                    if (segmentWeight > 0.0) {
                        runningMs *= (1.0 - segmentWeight) + segmentWeight * segmentRatio;
                    }
                    if (speedWeight > 0.0 && Double.isFinite(input.stableSpeedKmh)
                            && input.stableSpeedKmh > 0.0) {
                        double stopDistMeters = resolveStopDistanceMeters(
                                spec, stopFractions[i], routeMeters);
                        if (stopDistMeters > 0.0) {
                            double remainingDistanceMeters = Math.max(
                                    0.0, stopDistMeters - currentDistanceRounded);
                            double speedMs = input.stableSpeedKmh / 3.6;
                            if (speedMs > 0.0) {
                                double speedRemainingMs =
                                        remainingDistanceMeters / speedMs * 1000.0;
                                runningMs = runningMs * (1.0 - speedWeight)
                                        + speedRemainingMs * speedWeight;
                            }
                        }
                    }
                    if (baselineRunningRemainingMs > 0L) {
                        double minRunning = baselineRunningRemainingMs * MIN_TIME_MULTIPLIER;
                        double maxRunning = baselineRunningRemainingMs * MAX_TIME_MULTIPLIER;
                        runningMs = clamp(runningMs, minRunning, maxRunning);
                    }
                    long projectedRunningMs = Math.max(0L, Math.round(runningMs));
                    long projectedRemainingMs = projectedRunningMs
                            + Math.max(0L, intermediateDwellMs);
                    long projectedReach = nowMillis + projectedRemainingMs;
                    if (lastLiveLeave > 0L && projectedReach < lastLiveLeave) {
                        projectedReach = lastLiveLeave;
                    }
                    if (projectedReach < nowMillis) {
                        projectedReach = nowMillis;
                    }
                    liveReach = projectedReach;
                    long expectedDwellMs = Math.max(0L, baseLeave[i] - baseReach[i]);
                    liveLeave = liveReach + expectedDwellMs;

                    if (hasLiveEvidence) {
                        stopSource = EtaEstimateSource.LIVE_GPS_ADJUSTED;
                        double confidence = 0.40
                                + 0.15 * clamp(progress, 0.0, 1.0)
                                + 0.20 * clamp(speedWeight / MAX_SPEED_WEIGHT, 0.0, 1.0)
                                + 0.10 * clamp(observedShare, 0.0, 1.0)
                                + (observedSegments > 0 ? 0.05 : 0.0)
                                + (historyApplied ? 0.03 : 0.0);
                        if (historyApplied && historySpreadSec > 0.0) {
                            confidence -= clamp(historySpreadSec / 1800.0, 0.0, 0.10);
                        }
                        if (input.insideStop) {
                            confidence -= 0.05;
                        }
                        stopConfidence = clamp(confidence, 0.25, MAX_CONFIDENCE);
                    } else if (historyApplied) {
                        stopSource = EtaEstimateSource.HISTORICAL_PATTERN;
                        double confidence = 0.50;
                        if (historySpreadSec > 0.0) {
                            confidence -= clamp(historySpreadSec / 1800.0, 0.0, 0.15);
                        }
                        stopConfidence = clamp(confidence, 0.25, 0.60);
                    } else {
                        stopSource = EtaEstimateSource.SERVICE_CLASS_BASELINE;
                        stopConfidence = BASELINE_CONFIDENCE;
                    }
                }
            }

            if (liveReach > 0L) {
                lastLiveReach = Math.max(lastLiveReach, liveReach);
            }
            if (liveLeave > 0L) {
                lastLiveLeave = Math.max(lastLiveLeave, liveLeave);
            }
            projections.add(new StopProjection(
                    i,
                    spec.stopId,
                    status,
                    baseReach[i],
                    baseLeave[i],
                    liveReach,
                    liveLeave,
                    hasObservedReach,
                    hasObservedLeave,
                    inferred,
                    stopSource,
                    stopConfidence));
        }

        long destinationArrival = baseReach[n - 1];
        EtaEstimateSource destinationSource = EtaEstimateSource.SERVICE_CLASS_BASELINE;
        double destinationConfidence = BASELINE_CONFIDENCE;
        StopProjection destination = projections.get(n - 1);
        if (destination.liveReachMillis > 0L) {
            destinationArrival = destination.liveReachMillis;
            destinationSource = destination.source;
            destinationConfidence = destination.confidence;
        } else if (lastLiveReach > 0L) {
            destinationArrival = lastLiveReach;
        }
        double effectiveSpeed = speedEligible ? input.stableSpeedKmh : Double.NaN;
        return new Result(
                projections,
                destinationArrival,
                destinationSource,
                destinationConfidence,
                effectiveSpeed,
                speedWeight,
                segmentWeight);
    }

    private static double[] computeStopFractions(List<StopSpec> specs, long[] baseReach) {
        int n = specs.size();
        double[] fractions = new double[n];
        boolean useDistance = specs.get(n - 1).distanceFromOriginKm > 0.0;
        if (useDistance) {
            for (int i = 1; i < n - 1; i++) {
                if (specs.get(i).distanceFromOriginKm <= 0.0) {
                    useDistance = false;
                    break;
                }
            }
        }
        long firstOffset = specs.get(0).mapBaselineOffsetSec;
        long lastOffset = specs.get(n - 1).mapBaselineOffsetSec;
        long totalOffset = lastOffset - firstOffset;
        double lastDistanceKm = specs.get(n - 1).distanceFromOriginKm;
        if (useDistance) {
            for (int i = 0; i < n; i++) {
                double fraction = i == n - 1
                        ? 1.0 : specs.get(i).distanceFromOriginKm / lastDistanceKm;
                fractions[i] = clamp(fraction, 0.0, 1.0);
            }
        } else if (totalOffset > 0L) {
            for (int i = 0; i < n; i++) {
                double fraction = (double) (specs.get(i).mapBaselineOffsetSec - firstOffset)
                        / (double) totalOffset;
                fractions[i] = clamp(fraction, 0.0, 1.0);
            }
        } else if (n > 1) {
            for (int i = 0; i < n; i++) {
                fractions[i] = (double) i / (double) (n - 1);
            }
        }
        for (int i = 1; i < n; i++) {
            if (fractions[i] < fractions[i - 1]) {
                fractions[i] = fractions[i - 1];
            }
        }
        if (n > 1 && fractions[n - 1] <= fractions[0]) {
            long totalSpan = Math.max(1L, baseReach[n - 1] - baseReach[0]);
            for (int i = 0; i < n; i++) {
                double t = (baseReach[i] - baseReach[0]) / (double) totalSpan;
                fractions[i] = clamp(t, 0.0, 1.0);
            }
            fractions[n - 1] = 1.0;
        }
        return fractions;
    }

    private static long computeProjectedArrivalPrior(
            @Nullable ProgressAnchor anchor,
            int dwellingIndex,
            int targetIndex,
            long[] observedReach,
            long[] baseReach,
            long[] baseLeave,
            long nowMillis,
            long historyAdjust) {
        if (dwellingIndex >= 0 && targetIndex > dwellingIndex) {
            int d = dwellingIndex;
            long dwellMs = Math.max(0L, baseLeave[d] - baseReach[d]);
            long anchorDeparture = Math.max(nowMillis,
                    Math.max(0L, observedReach[d]) + dwellMs);
            long departureDelta = anchorDeparture - baseLeave[d];
            return baseReach[targetIndex] + departureDelta + historyAdjust;
        }
        ProgressAnchor progressAnchor = anchor != null
                ? anchor : new ProgressAnchor(baseReach.length > 0 ? baseReach[0] : nowMillis, 0);
        long scheduleOffset = nowMillis - progressAnchor.baselineTimeMillis;
        return baseReach[targetIndex] + scheduleOffset + historyAdjust;
    }

    private static long computeIntermediateDwells(
            @Nullable ProgressAnchor anchor,
            int dwellingIndex,
            int targetIndex,
            long[] observedReach,
            boolean[] passageInferred,
            long[] baseReach,
            long[] baseLeave) {
        if (dwellingIndex >= 0 && targetIndex > dwellingIndex) {
            return sumFutureDwells(
                    baseReach, baseLeave, observedReach, passageInferred,
                    dwellingIndex + 1, targetIndex);
        }
        ProgressAnchor progressAnchor = anchor != null
                ? anchor : new ProgressAnchor(0L, 0);
        return sumFutureDwells(
                baseReach, baseLeave, observedReach, passageInferred,
                progressAnchor.futureDwellStartIndex, targetIndex);
    }

    private static double resolveRouteMeters(Input input, List<StopSpec> specs) {
        if (input.routeLengthMeters > 0.0 && Double.isFinite(input.routeLengthMeters)) {
            return input.routeLengthMeters;
        }
        double lastKm = specs.get(specs.size() - 1).distanceFromOriginKm;
        return lastKm > 0.0 ? lastKm * 1000.0 : 0.0;
    }

    private static double normalizeProgress(
            Input input, double routeMeters, List<StopSpec> specs) {
        double progress = Double.isFinite(input.progressFraction)
                ? input.progressFraction : 0.0;
        progress = clamp(progress, 0.0, 1.0);
        if (progress <= 0.0 && Double.isFinite(input.distanceAlongRouteKm)
                && input.distanceAlongRouteKm > 0.0) {
            if (routeMeters > 0.0) {
                progress = clamp((input.distanceAlongRouteKm * 1000.0) / routeMeters, 0.0, 1.0);
            } else {
                double lastKm = specs.get(specs.size() - 1).distanceFromOriginKm;
                if (lastKm > 0.0) {
                    progress = clamp(input.distanceAlongRouteKm / lastKm, 0.0, 1.0);
                }
            }
        }
        return progress;
    }

    private static double resolveCurrentDistanceMeters(
            Input input, double routeMeters, double progress, List<StopSpec> specs) {
        if (Double.isFinite(input.distanceAlongRouteKm) && input.distanceAlongRouteKm > 0.0) {
            return input.distanceAlongRouteKm * 1000.0;
        }
        if (routeMeters > 0.0) {
            return progress * routeMeters;
        }
        double lastKm = specs.get(specs.size() - 1).distanceFromOriginKm;
        return progress * lastKm * 1000.0;
    }

    private static double resolveStopDistanceMeters(
            StopSpec spec, double stopFraction, double routeMeters) {
        if (spec.distanceFromOriginKm > 0.0) {
            return spec.distanceFromOriginKm * 1000.0;
        }
        if (routeMeters > 0.0) {
            return stopFraction * routeMeters;
        }
        return 0.0;
    }

    private static ProgressAnchor computeProgressAnchor(
            long[] baseReach,
            long[] baseLeave,
            double[] fractions,
            double progress,
            long[] observedLeave,
            boolean[] passageInferred,
            int currentStopIndex,
            boolean insideStop) {
        int n = baseReach.length;
        if (n <= 0) {
            return new ProgressAnchor(0L, 0);
        }
        if (progress >= fractions[n - 1] - 1e-9) {
            boolean left = hasLeave(observedLeave, passageInferred, n - 1);
            return new ProgressAnchor(left ? baseLeave[n - 1] : baseReach[n - 1], n);
        }
        int seg = 0;
        while (seg < n - 2 && progress >= fractions[seg + 1] - 1e-9) {
            seg++;
        }
        double startFrac = fractions[seg];
        double endFrac = seg + 1 < n ? fractions[seg + 1] : 1.0;
        if (progress <= startFrac + 1e-9) {
            boolean left = hasLeave(observedLeave, passageInferred, seg)
                    || currentStopIndex > seg;
            long baselineTime = left ? baseLeave[seg] : baseReach[seg];
            int dwellStart = left ? seg + 1 : seg;
            return new ProgressAnchor(baselineTime, dwellStart);
        }
        double span = endFrac - startFrac;
        double local = span > 1e-9
                ? clamp((progress - startFrac) / span, 0.0, 1.0) : 0.0;
        long segmentRunningMs = Math.max(0L, baseReach[seg + 1] - baseLeave[seg]);
        long baselineTime = baseLeave[seg] + Math.round(local * segmentRunningMs);
        return new ProgressAnchor(baselineTime, seg + 1);
    }

    private static long sumFutureDwells(
            long[] baseReach,
            long[] baseLeave,
            long[] observedReach,
            boolean[] passageInferred,
            int startIndex,
            int endExclusive) {
        int n = baseReach.length;
        int start = Math.max(0, startIndex);
        int end = Math.min(n, endExclusive);
        long total = 0L;
        for (int j = start; j < end; j++) {
            boolean reached = j < observedReach.length && observedReach[j] > 0L;
            if (reached || isInferred(passageInferred, j)) {
                continue;
            }
            total += Math.max(0L, baseLeave[j] - baseReach[j]);
        }
        return total;
    }

    private static boolean isInferred(boolean[] passageInferred, int index) {
        return index >= 0 && index < passageInferred.length && passageInferred[index];
    }

    private static boolean isObservedTime(
            long[] times, boolean[] passageInferred, int index) {
        return index >= 0 && index < times.length && times[index] > 0L
                && !isInferred(passageInferred, index);
    }

    private static boolean hasLeave(
            long[] observedLeave, boolean[] passageInferred, int index) {
        return isObservedTime(observedLeave, passageInferred, index);
    }

    private static double clamp(double value, double min, double max) {
        if (!Double.isFinite(value)) {
            return min;
        }
        if (value < min) {
            return min;
        }
        if (value > max) {
            return max;
        }
        return value;
    }
}
