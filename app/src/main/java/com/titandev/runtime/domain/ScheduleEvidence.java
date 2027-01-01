package com.titandev.runtime.domain;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Pure-Java schedule evidence for saved buses and routes.
 *
 * <p>RunTime has no verified timetable or live departure feed. This model keeps three real
 * evidence states distinct: a user-entered usual departure stored on a saved bus, a broad
 * overall typical departure learned only from enough valid completed trips, and no evidence.
 * A verified schedule is explicitly unavailable in the current local-only app.</p>
 *
 * <p>The learned typical departure aggregates all eligible observations on the route/service
 * class or bus; it is intentionally <em>not</em> split into weekday/weekend or departure-window
 * cohorts, so callers must label it as an overall pattern rather than a live prediction.</p>
 *
 * <p>Learning uses only completed, non-manual, non-synthetic trips with an observed route-origin
 * departure and a valid completion timestamp. Inferred or request-time departure fallbacks are
 * never treated as observed schedule evidence.</p>
 */
public final class ScheduleEvidence {

    public static final int MIN_OBSERVATIONS = EtaPredictionEngine.MIN_HISTORICAL_TRIPS;
    private static final int MINUTES_PER_DAY = 24 * 60;

    private static final Pattern TIME_PATTERN =
            Pattern.compile("^(\\d{1,2}):(\\d{2})\\s*([apAP][mM])?$");

    private ScheduleEvidence() {
    }

    public static final class TripObservation {
        @Nullable
        public final String routeId;
        @Nullable
        public final Long busId;
        @Nullable
        public final ServiceClass serviceClass;
        @Nullable
        public final JourneyStatus journeyStatus;
        @Nullable
        public final JourneyOutcome journeyOutcome;
        @Nullable
        public final Long observedOriginDepartureMillis;
        @Nullable
        public final Long actualCompletionMillis;
        public final boolean isManualEntry;
        public final boolean isSyntheticDebugData;

        public TripObservation(@Nullable String routeId,
                               @Nullable Long busId,
                               @Nullable ServiceClass serviceClass,
                               @Nullable JourneyStatus journeyStatus,
                               @Nullable Long observedOriginDepartureMillis,
                               @Nullable Long actualCompletionMillis,
                               boolean isManualEntry,
                               boolean isSyntheticDebugData) {
            this(routeId, busId, serviceClass, journeyStatus,
                    JourneyOutcome.DESTINATION_REACHED, observedOriginDepartureMillis,
                    actualCompletionMillis, isManualEntry, isSyntheticDebugData);
        }

        public TripObservation(@Nullable String routeId,
                               @Nullable Long busId,
                               @Nullable ServiceClass serviceClass,
                               @Nullable JourneyStatus journeyStatus,
                               @Nullable JourneyOutcome journeyOutcome,
                               @Nullable Long observedOriginDepartureMillis,
                               @Nullable Long actualCompletionMillis,
                               boolean isManualEntry,
                               boolean isSyntheticDebugData) {
            this.routeId = routeId;
            this.busId = busId;
            this.serviceClass = serviceClass;
            this.journeyStatus = journeyStatus;
            this.journeyOutcome = journeyOutcome;
            this.observedOriginDepartureMillis = observedOriginDepartureMillis;
            this.actualCompletionMillis = actualCompletionMillis;
            this.isManualEntry = isManualEntry;
            this.isSyntheticDebugData = isSyntheticDebugData;
        }
    }

    public static final class BusScheduleState {
        public final String routeId;
        public final long busId;
        @Nullable
        public final Integer userEnteredUsualDepartureMinuteOfDay;
        public final int eligibleRouteClassTripCount;
        public final int eligibleBusTripCount;
        @Nullable
        public final Integer learnedRouteTypicalMinuteOfDay;
        @Nullable
        public final Integer learnedBusTypicalMinuteOfDay;
        public final boolean learnedFromBusHistory;
        public final boolean verifiedScheduleAvailable;

        private BusScheduleState(@NonNull String routeId,
                                 long busId,
                                 @Nullable Integer userEnteredUsualDepartureMinuteOfDay,
                                 int eligibleRouteClassTripCount,
                                 int eligibleBusTripCount,
                                 @Nullable Integer learnedRouteTypicalMinuteOfDay,
                                 @Nullable Integer learnedBusTypicalMinuteOfDay,
                                 boolean learnedFromBusHistory,
                                 boolean verifiedScheduleAvailable) {
            this.routeId = routeId;
            this.busId = busId;
            this.userEnteredUsualDepartureMinuteOfDay = userEnteredUsualDepartureMinuteOfDay;
            this.eligibleRouteClassTripCount = eligibleRouteClassTripCount;
            this.eligibleBusTripCount = eligibleBusTripCount;
            this.learnedRouteTypicalMinuteOfDay = learnedRouteTypicalMinuteOfDay;
            this.learnedBusTypicalMinuteOfDay = learnedBusTypicalMinuteOfDay;
            this.learnedFromBusHistory = learnedFromBusHistory;
            this.verifiedScheduleAvailable = verifiedScheduleAvailable;
        }

        public boolean hasUsualDeparture() {
            return userEnteredUsualDepartureMinuteOfDay != null;
        }

        public boolean hasLearnedPattern() {
            return learnedBusTypicalMinuteOfDay != null
                    || learnedRouteTypicalMinuteOfDay != null;
        }

        @Nullable
        public Integer learnedTypicalMinuteOfDay() {
            return learnedBusTypicalMinuteOfDay != null
                    ? learnedBusTypicalMinuteOfDay : learnedRouteTypicalMinuteOfDay;
        }

        public int evidenceTripCount() {
            return learnedFromBusHistory
                    ? eligibleBusTripCount : eligibleRouteClassTripCount;
        }
    }

    /**
     * Returns true only for a completed, non-manual, non-synthetic trip with an observed
     * route-origin departure and a completion timestamp after that departure. Partial
     * (early-alighting), incomplete, inferred-departure and manually edited trips are excluded;
     * callers also supply only trips that passed the schedule DAO's non-inferred, non-manual
     * observed stop-log window check.
     *
     * <p>Departure local times are derived from the stored instant with the supplied
     * {@link ZoneId}. A timezone change reinterprets past instants in the current zone; daylight
     * saving does not alter the stored instant.</p>
     */
    public static boolean isValidObservation(@Nullable TripObservation trip) {
        if (trip == null || trip.isManualEntry || trip.isSyntheticDebugData) {
            return false;
        }
        if (trip.journeyStatus != JourneyStatus.COMPLETED) {
            return false;
        }
        if (trip.journeyOutcome == JourneyOutcome.ALIGHTED_EARLY) {
            return false;
        }
        if (trip.routeId == null || trip.routeId.trim().isEmpty()
                || trip.serviceClass == null) {
            return false;
        }
        Long departure = trip.observedOriginDepartureMillis;
        Long completion = trip.actualCompletionMillis;
        return departure != null && departure > 0L
                && completion != null && completion > departure;
    }

    @NonNull
    public static BusScheduleState evaluateBus(@Nullable String routeId,
                                               long busId,
                                               @Nullable ServiceClass serviceClass,
                                               @Nullable Integer userEnteredUsualDepartureMinute,
                                               @Nullable List<TripObservation> observations,
                                               @NonNull ZoneId zoneId) {
        String safeRouteId = routeId != null ? routeId : "";
        Integer normalizedUsual = isUsualDepartureValid(userEnteredUsualDepartureMinute)
                ? normalizeMinute(userEnteredUsualDepartureMinute) : null;

        List<Integer> routeClassDepartureMinutes = new ArrayList<>();
        List<Integer> busDepartureMinutes = new ArrayList<>();
        if (observations != null && serviceClass != null && !safeRouteId.isEmpty()) {
            for (TripObservation observation : observations) {
                if (!isValidObservation(observation)) {
                    continue;
                }
                if (!safeRouteId.equals(observation.routeId)
                        || observation.serviceClass != serviceClass) {
                    continue;
                }
                Integer departureMinute = departureMinuteOfDay(
                        observation.observedOriginDepartureMillis, zoneId);
                if (departureMinute == null) {
                    continue;
                }
                routeClassDepartureMinutes.add(departureMinute);
                if (observation.busId != null && observation.busId == busId) {
                    busDepartureMinutes.add(departureMinute);
                }
            }
        }

        int routeCount = routeClassDepartureMinutes.size();
        int busCount = busDepartureMinutes.size();
        Integer routeTypical = routeCount >= MIN_OBSERVATIONS
                ? circularMeanMinute(routeClassDepartureMinutes) : null;
        Integer busTypical = busCount >= MIN_OBSERVATIONS
                ? circularMeanMinute(busDepartureMinutes) : null;
        boolean learnedFromBus = busTypical != null;

        return new BusScheduleState(
                safeRouteId,
                busId,
                normalizedUsual,
                routeCount,
                busCount,
                routeTypical,
                busTypical,
                learnedFromBus,
                false);
    }

    @Nullable
    public static Integer departureMinuteOfDay(@Nullable Long timestampMillis,
                                               @NonNull ZoneId zoneId) {
        if (timestampMillis == null || timestampMillis <= 0L) {
            return null;
        }
        ZonedDateTime local = Instant.ofEpochMilli(timestampMillis).atZone(zoneId);
        return local.getHour() * 60 + local.getMinute();
    }

    /**
     * Circular mean of times of day so patterns around midnight stay coherent.
     */
    @Nullable
    public static Integer circularMeanMinute(@Nullable List<Integer> minutesOfDay) {
        if (minutesOfDay == null || minutesOfDay.isEmpty()) {
            return null;
        }
        double sinSum = 0.0;
        double cosSum = 0.0;
        for (Integer minute : minutesOfDay) {
            if (minute == null) {
                continue;
            }
            double angle = 2.0 * Math.PI * normalizeMinute(minute) / MINUTES_PER_DAY;
            sinSum += Math.sin(angle);
            cosSum += Math.cos(angle);
        }
        if (Math.abs(sinSum) < 1e-12 && Math.abs(cosSum) < 1e-12) {
            return null;
        }
        double meanAngle = Math.atan2(sinSum, cosSum);
        if (meanAngle < 0.0) {
            meanAngle += 2.0 * Math.PI;
        }
        long rounded = Math.round(meanAngle / (2.0 * Math.PI) * MINUTES_PER_DAY);
        return normalizeMinute((int) (rounded % MINUTES_PER_DAY));
    }

    @Nullable
    public static Integer parseMinuteOfDay(@Nullable String raw) {
        if (raw == null) {
            return null;
        }
        Matcher matcher = TIME_PATTERN.matcher(raw.trim());
        if (!matcher.matches()) {
            return null;
        }
        try {
            int hour = Integer.parseInt(matcher.group(1));
            int minute = Integer.parseInt(matcher.group(2));
            if (minute < 0 || minute > 59) {
                return null;
            }
            String meridiem = matcher.group(3);
            if (meridiem != null) {
                if (hour < 1 || hour > 12) {
                    return null;
                }
                boolean isPm = meridiem.toLowerCase(Locale.ROOT).equals("pm");
                hour = hour % 12 + (isPm ? 12 : 0);
            } else if (hour < 0 || hour > 23) {
                return null;
            }
            return hour * 60 + minute;
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    @NonNull
    public static String formatMinuteOfDay(int minuteOfDay) {
        int clamped = Math.max(0, Math.min(MINUTES_PER_DAY - 1, minuteOfDay));
        return String.format(Locale.US, "%02d:%02d", clamped / 60, clamped % 60);
    }

    private static boolean isUsualDepartureValid(@Nullable Integer minuteOfDay) {
        return minuteOfDay != null && minuteOfDay >= 0 && minuteOfDay < MINUTES_PER_DAY;
    }

    private static int normalizeMinute(int minuteOfDay) {
        return ((minuteOfDay % MINUTES_PER_DAY) + MINUTES_PER_DAY) % MINUTES_PER_DAY;
    }
}
