package com.titandev.runtime.ui.home;

import com.titandev.runtime.data.local.entity.BusEntity;
import com.titandev.runtime.data.local.entity.BusRouteEntity;
import com.titandev.runtime.data.local.entity.JourneySuggestionEntity;
import com.titandev.runtime.data.local.entity.RouteEntity;
import com.titandev.runtime.data.local.entity.RouteStopEntity;
import com.titandev.runtime.data.local.entity.StopEntity;
import com.titandev.runtime.data.local.entity.TripEntity;
import com.titandev.runtime.data.local.model.JourneySuggestionRow;
import com.titandev.runtime.data.local.model.TripHistoryRow;
import com.titandev.runtime.domain.EtaEstimateSource;
import com.titandev.runtime.domain.JourneyOutcome;
import com.titandev.runtime.domain.JourneyStatus;
import com.titandev.runtime.domain.Operator;
import com.titandev.runtime.domain.ServiceClass;
import com.titandev.runtime.domain.StopType;
import com.titandev.runtime.domain.TrackingQuality;

import org.junit.Test;

import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class HomePresentationTest {

    private static final ZoneOffset UTC = ZoneOffset.UTC;

    private static long utc(int year, int month, int day, int hour, int minute) {
        return ZonedDateTime.of(year, month, day, hour, minute, 0, 0, UTC)
                .toInstant()
                .toEpochMilli();
    }

    private static HomePresentation.LiveInput trackingInput() {
        HomePresentation.LiveInput in = new HomePresentation.LiveInput();
        in.hasSnapshot = true;
        in.isTracking = true;
        in.journeyStatus = JourneyStatus.ACTIVE;
        in.trackingQuality = TrackingQuality.OK;
        in.gpsAvailable = true;
        in.gpsAccuracyMeters = 5.0;
        in.timestampMillis = utc(2026, 3, 2, 10, 12);
        in.nowMillis = in.timestampMillis;
        in.currentLocationTimestampMillis = in.timestampMillis;
        in.routeTitle = "Origin Town \u2192 Destination Town";
        in.originStopName = "Origin Town";
        in.currentStopName = "Middle Stop";
        in.nextStopName = "Next Stop";
        in.nextStopEtaMillis = utc(2026, 3, 2, 16, 12);
        return in;
    }

    private static RouteEntity route() {
        return new RouteEntity(
                "route-1",
                "Sample Corridor",
                "stop-a",
                "stop-b",
                12.5,
                1_800L,
                null,
                "local",
                1_000L);
    }

    private static StopEntity stop(String id, String name, String code, StopType type,
                                   boolean fareStage) {
        return new StopEntity(
                id, name, code, type, fareStage, 10.0, 76.0, 0, null, "test");
    }

    private static BusEntity bus(long id, Integer usualDepartureMinute, ServiceClass serviceClass) {
        BusEntity bus = new BusEntity(
                "Test Bus",
                "T-101",
                Operator.KSRTC,
                serviceClass,
                usualDepartureMinute,
                null);
        bus.busId = id;
        return bus;
    }

    private static TripEntity completedTrip(String routeId, Long busId, ServiceClass serviceClass,
                                            Long departureMillis, Long completionMillis,
                                            Long expectedArrivalMillis, Long actualArrivalMillis,
                                            boolean manual, boolean synthetic) {
        return new TripEntity(
                routeId,
                busId,
                Operator.KSRTC,
                serviceClass,
                "stop-a",
                "stop-b",
                "stop-a",
                null,
                JourneyStatus.COMPLETED,
                departureMillis != null ? departureMillis : 1_000L,
                null,
                null,
                departureMillis,
                null,
                completionMillis,
                expectedArrivalMillis,
                expectedArrivalMillis,
                null,
                actualArrivalMillis,
                null,
                EtaEstimateSource.MAP_BASELINE,
                0.8,
                1,
                600L,
                120L,
                0L,
                30.0,
                40.0,
                1_800L,
                manual,
                synthetic);
    }

    // ---------------------------------------------------------------------------------------
    // Live trip card
    // ---------------------------------------------------------------------------------------

    @Test
    public void liveCardHiddenWithoutGenuineActiveSession() {
        assertEquals(HomePresentation.LiveCardKind.NONE,
                HomePresentation.evaluateLive(null, UTC).kind);

        HomePresentation.LiveInput noSnapshot = trackingInput();
        noSnapshot.hasSnapshot = false;
        assertEquals(HomePresentation.LiveCardKind.NONE,
                HomePresentation.evaluateLive(noSnapshot, UTC).kind);

        HomePresentation.LiveInput finalized = trackingInput();
        finalized.finalized = true;
        assertEquals(HomePresentation.LiveCardKind.NONE,
                HomePresentation.evaluateLive(finalized, UTC).kind);

        HomePresentation.LiveInput interrupted = trackingInput();
        interrupted.journeyStatus = JourneyStatus.INTERRUPTED;
        assertEquals(HomePresentation.LiveCardKind.NONE,
                HomePresentation.evaluateLive(interrupted, UTC).kind);

        HomePresentation.LiveInput completed = trackingInput();
        completed.journeyStatus = JourneyStatus.COMPLETED;
        assertEquals(HomePresentation.LiveCardKind.NONE,
                HomePresentation.evaluateLive(completed, UTC).kind);

        HomePresentation.LiveInput cancelled = trackingInput();
        cancelled.journeyStatus = JourneyStatus.CANCELLED;
        assertEquals(HomePresentation.LiveCardKind.NONE,
                HomePresentation.evaluateLive(cancelled, UTC).kind);
    }

    @Test
    public void liveTrackingCard_showsOnTimeOrDelayAndExistingRouteDetail() {
        HomePresentation.LiveCardContent content =
                HomePresentation.evaluateLive(trackingInput(), UTC);

        assertEquals(HomePresentation.LiveCardKind.TRACKING, content.kind);
        assertEquals("Live trip", content.statusLabel);
        assertEquals("On time", content.metaText);
        assertEquals("Origin Town \u2192 Destination Town", content.routeTitle);
        assertEquals("At Middle Stop \u00b7 Next: Next Stop \u00b7 4:12 pm", content.detailText);
        assertEquals("Return to live trip", content.ctaLabel);
        assertEquals(HomePresentation.LiveIcon.SENSORS, content.statusIcon);
        assertEquals(HomePresentation.LiveIcon.SENSORS, content.ctaIcon);
        assertEquals(HomePresentation.LiveCardSurface.PRIMARY_CONTAINER_25, content.surface);

        HomePresentation.LiveInput delayed = trackingInput();
        delayed.accumulatedDelaySec = 125L;
        HomePresentation.LiveCardContent delayedContent =
                HomePresentation.evaluateLive(delayed, UTC);
        assertEquals("Delayed by 2 min", delayedContent.metaText);
        assertEquals(HomePresentation.LiveTone.ERROR_TEXT, delayedContent.metaTone);
    }

    @Test
    public void livePausedCard_usesClockAndPausedWording() {
        HomePresentation.LiveInput in = trackingInput();
        in.isPaused = true;
        in.journeyStatus = JourneyStatus.PAUSED;
        in.timestampMillis = utc(2026, 3,2, 15, 36);

        HomePresentation.LiveCardContent content = HomePresentation.evaluateLive(in, UTC);

        assertEquals(HomePresentation.LiveCardKind.PAUSED, content.kind);
        assertEquals("Trip paused", content.statusLabel);
        assertEquals("3:36 pm", content.metaText);
        assertEquals(HomePresentation.MetaTextStyle.NUM_SM, content.metaStyle);
        assertEquals("Last known at Middle Stop \u00b7 GPS recording paused", content.detailText);
        assertEquals("Return to trip", content.ctaLabel);
        assertEquals(HomePresentation.LiveIcon.PAUSE_CIRCLE, content.statusIcon);
        assertEquals(HomePresentation.LiveIcon.ARROW_FORWARD, content.ctaIcon);
        assertEquals(HomePresentation.LiveCardSurface.SURFACE_CONTAINER, content.surface);
    }

    @Test
    public void liveWaitingCard_verifiesLocationHonestly() {
        HomePresentation.LiveInput in = trackingInput();
        in.journeyStatus = JourneyStatus.WAITING_AT_ORIGIN;
        in.isTracking = false;

        HomePresentation.LiveCardContent content = HomePresentation.evaluateLive(in, UTC);

        assertEquals(HomePresentation.LiveCardKind.WAITING, content.kind);
        assertEquals("Verifying location", content.statusLabel);
        assertEquals("Waiting for departure", content.metaText);
        assertEquals("Origin: Origin Town \u00b7 Checking movement", content.detailText);
        assertEquals("Return to trip", content.ctaLabel);
        assertEquals(HomePresentation.LiveIcon.MY_LOCATION, content.statusIcon);
        assertEquals(HomePresentation.LiveIcon.ARROW_FORWARD, content.ctaIcon);
        assertEquals(HomePresentation.LiveCardSurface.SURFACE_CONTAINER, content.surface);
    }

    @Test
    public void liveStaleCard_forWeakGpsStaleFixOrPoorAccuracy() {
        HomePresentation.LiveInput gpsUnavailable = trackingInput();
        gpsUnavailable.gpsAvailable = false;
        gpsUnavailable.currentLocationTimestampMillis =
                gpsUnavailable.nowMillis - 4 * 60_000L;
        HomePresentation.LiveCardContent content =
                HomePresentation.evaluateLive(gpsUnavailable, UTC);
        assertEquals(HomePresentation.LiveCardKind.STALE, content.kind);
        assertEquals("Weak GPS signal", content.statusLabel);
        assertEquals("Updated 4 min ago", content.metaText);
        assertEquals("Last at Middle Stop \u00b7 Arrival estimate paused", content.detailText);
        assertEquals("Return to live trip", content.ctaLabel);
        assertEquals(HomePresentation.LiveIcon.GPS_OFF, content.statusIcon);
        assertEquals(HomePresentation.LiveIcon.SENSORS, content.ctaIcon);
        assertEquals(HomePresentation.LiveTone.ERROR_TEXT, content.statusTone);
        assertEquals(HomePresentation.LiveTone.ERROR_TEXT, content.metaTone);
        assertEquals(HomePresentation.LiveCardSurface.ALERT_SURFACE, content.surface);

        HomePresentation.LiveInput staleFix = trackingInput();
        staleFix.nowMillis = staleFix.currentLocationTimestampMillis + 15_001L;
        assertEquals(HomePresentation.LiveCardKind.STALE,
                HomePresentation.evaluateLive(staleFix, UTC).kind);

        HomePresentation.LiveInput poorAccuracy = trackingInput();
        poorAccuracy.gpsAccuracyMeters = 120.0;
        assertEquals(HomePresentation.LiveCardKind.STALE,
                HomePresentation.evaluateLive(poorAccuracy, UTC).kind);

        HomePresentation.LiveInput recovery = trackingInput();
        recovery.trackingQuality = TrackingQuality.RECOVERY_PENDING;
        assertEquals(HomePresentation.LiveCardKind.STALE,
                HomePresentation.evaluateLive(recovery, UTC).kind);
    }

    @Test
    public void liveSimulatedCard_isAlwaysLabeledAsSimulation() {
        HomePresentation.LiveInput in = trackingInput();
        in.simulated = true;

        HomePresentation.LiveCardContent content = HomePresentation.evaluateLive(in, UTC);

        assertEquals(HomePresentation.LiveCardKind.SIMULATED, content.kind);
        assertEquals("Simulation", content.statusLabel);
        assertEquals("Developer mode", content.metaText);
        assertEquals("Simulated stop: Middle Stop \u00b7 Not a recorded journey",
                content.detailText);
        assertEquals("Return to simulation", content.ctaLabel);
        assertEquals(HomePresentation.LiveIcon.SCIENCE, content.statusIcon);
        assertEquals(HomePresentation.LiveIcon.SCIENCE, content.ctaIcon);
        assertEquals(HomePresentation.LiveTone.ON_SECONDARY_CONTAINER, content.statusTone);
        assertEquals(HomePresentation.LiveCardSurface.SECONDARY_CONTAINER_70, content.surface);
    }

    @Test
    public void updatedAgoFormatting_isHonestWithoutTimestamp() {
        assertEquals("Waiting for GPS fix", HomePresentation.formatUpdatedAgo(10_000L, 0L));
        assertEquals("Updated just now", HomePresentation.formatUpdatedAgo(10_000L, 9_500L));
        assertEquals("Updated 3 min ago",
                HomePresentation.formatUpdatedAgo(10_000L + 180_000L, 10_000L));
    }

    // ---------------------------------------------------------------------------------------
    // Scheduled for now
    // ---------------------------------------------------------------------------------------

    private static HomePresentation.ScheduleInput baseScheduleInput() {
        HomePresentation.ScheduleInput input = new HomePresentation.ScheduleInput();
        RouteEntity route = route();
        input.routes = Collections.singletonList(route);
        StopEntity origin = stop("stop-a", "Origin Town", "ORG", StopType.STAND, true);
        StopEntity mid = stop("stop-m", "Middle Stop", null, StopType.PASSING_STOP, false);
        StopEntity dest = stop("stop-b", "Destination Town", "DST", StopType.STAND, true);
        input.stops = Arrays.asList(origin, mid, dest);
        Map<String, List<RouteStopEntity>> routeStops = new HashMap<>();
        routeStops.put("route-1", Arrays.asList(
                new RouteStopEntity("route-1", "stop-a", 0, 0.0, 0L, true),
                new RouteStopEntity("route-1", "stop-m", 1, 5.0, 400L, false),
                new RouteStopEntity("route-1", "stop-b", 2, 12.5, 1_500L, true)));
        input.routeStopsByRoute = routeStops;
        input.zoneId = UTC;
        return input;
    }

    @Test
    public void scheduleSectionState_dependsOnlyOnScheduleCandidateNotLocation() {
        assertEquals(HomePresentation.ScheduleSectionState.CARD,
                HomePresentation.scheduleSectionState(true));
        assertEquals(HomePresentation.ScheduleSectionState.EMPTY,
                HomePresentation.scheduleSectionState(false));
        // No location permission or fresh fix can ever turn the empty schedule state into a
        // location-required state; only the presence of real schedule evidence shows the card.
        HomePresentation.ScheduleInput emptyInput = baseScheduleInput();
        assertNull(HomePresentation.selectSchedule(emptyInput));
        assertEquals(HomePresentation.ScheduleSectionState.EMPTY,
                HomePresentation.scheduleSectionState(
                        HomePresentation.selectSchedule(emptyInput) != null));
    }

    @Test
    public void firstUse_isBasedOnlyOnSavedRoutes() {
        assertTrue(HomePresentation.shouldShowFirstUse(null));
        assertTrue(HomePresentation.shouldShowFirstUse(Collections.emptyList()));
        assertFalse(HomePresentation.shouldShowFirstUse(Collections.singletonList(route())));
    }

    @Test
    public void selectSchedule_usesUserEnteredUsualDepartureAndComputesAvgArrival() {
        HomePresentation.ScheduleInput input = baseScheduleInput();
        input.buses = Collections.singletonList(bus(11L, 9 * 60 + 40, ServiceClass.FP));
        input.busRoutes = Collections.singletonList(new BusRouteEntity(11L, "route-1"));
        input.nowMinuteOfDay = 9 * 60;

        HomePresentation.ScheduleContent content = HomePresentation.selectSchedule(input);

        assertNotNull(content);
        assertEquals(HomePresentation.ScheduleEvidenceKind.USUAL, content.evidenceKind);
        assertEquals("route-1", content.routeId);
        assertEquals("Origin Town \u2192 Destination Town", content.routeTitle);
        assertEquals(Operator.KSRTC, content.operator);
        assertEquals(ServiceClass.FP, content.serviceClass);
        assertEquals("Test Bus", content.busLabel);
        assertEquals(9 * 60 + 40, content.departureMinuteOfDay);
        assertNotNull(content.durationMinutes);
        assertTrue(content.durationMinutes > 0);
        assertEquals(Integer.valueOf(9 * 60 + 40 + content.durationMinutes),
                content.arrivalMinuteOfDay);
        assertEquals(0, content.evidenceTripCount);
    }

    @Test
    public void selectSchedule_prefersNearestForwardDepartureThenUsualTie() {
        HomePresentation.ScheduleInput input = baseScheduleInput();
        BusEntity usual = bus(1L, 11 * 60, ServiceClass.ORD);
        BusEntity later = bus(2L, 10 * 60 + 30, ServiceClass.ORD);
        BusEntity sameTimeOther = bus(3L, 11 * 60, ServiceClass.ORD);
        input.buses = Arrays.asList(usual, later, sameTimeOther);
        input.busRoutes = Arrays.asList(
                new BusRouteEntity(1L, "route-1"),
                new BusRouteEntity(2L, "route-1"),
                new BusRouteEntity(3L, "route-1"));
        input.nowMinuteOfDay = 10 * 60;

        HomePresentation.ScheduleContent content = HomePresentation.selectSchedule(input);

        assertNotNull(content);
        // Nearest departure at 10:30 wins regardless of insertion order.
        assertEquals(10 * 60 + 30, content.departureMinuteOfDay);
        assertEquals("Test Bus", content.busLabel);
        assertEquals(HomePresentation.ScheduleEvidenceKind.USUAL, content.evidenceKind);
    }

    @Test
    public void selectSchedule_wrapsPastMidnightToNextForwardDeparture() {
        HomePresentation.ScheduleInput input = baseScheduleInput();
        input.buses = Collections.singletonList(bus(1L, 0 * 60 + 15, ServiceClass.ORD));
        input.busRoutes = Collections.singletonList(new BusRouteEntity(1L, "route-1"));
        input.nowMinuteOfDay = 23 * 60 + 50;

        HomePresentation.ScheduleContent content = HomePresentation.selectSchedule(input);

        assertNotNull(content);
        assertEquals(15, content.departureMinuteOfDay);
        assertEquals(HomePresentation.ScheduleEvidenceKind.USUAL, content.evidenceKind);
    }

    @Test
    public void selectSchedule_learnsOnlyFromThreeEligibleCompletedTrips() {
        HomePresentation.ScheduleInput input = baseScheduleInput();
        input.buses = Collections.singletonList(bus(5L, null, ServiceClass.ORD));
        input.busRoutes = Collections.singletonList(new BusRouteEntity(5L, "route-1"));
        input.nowMinuteOfDay = 6 * 60;

        // Two eligible trips are not enough; manual and synthetic trips never count.
        input.completedTrips = Arrays.asList(
                completedTrip("route-1", 5L, ServiceClass.ORD,
                        utc(2026, 2, 2, 8, 0), utc(2026, 2, 2, 9, 0), null, null, false, false),
                completedTrip("route-1", 5L, ServiceClass.ORD,
                        utc(2026, 2, 3, 8, 2), utc(2026, 2, 3, 9, 2), null, null, false, false),
                completedTrip("route-1", 5L, ServiceClass.ORD,
                        utc(2026, 2, 4, 8, 5), utc(2026, 2, 4, 9, 5), null, null, true, false),
                completedTrip("route-1", 5L, ServiceClass.ORD,
                        utc(2026, 2, 5, 8, 5), utc(2026, 2, 5, 9, 5), null, null, false, true));
        assertNull(HomePresentation.selectSchedule(input));

        input.completedTrips = Arrays.asList(
                completedTrip("route-1", 5L, ServiceClass.ORD,
                        utc(2026, 2, 2, 8, 0), utc(2026, 2, 2, 9, 0), null, null, false, false),
                completedTrip("route-1", 5L, ServiceClass.ORD,
                        utc(2026, 2, 3, 8, 2), utc(2026, 2, 3, 9, 2), null, null, false, false),
                completedTrip("route-1", 5L, ServiceClass.ORD,
                        utc(2026, 2, 4, 7, 58), utc(2026, 2, 4, 8, 58), null, null, false, false));
        HomePresentation.ScheduleContent content = HomePresentation.selectSchedule(input);
        assertNotNull(content);
        assertEquals(HomePresentation.ScheduleEvidenceKind.LEARNED, content.evidenceKind);
        assertEquals(8 * 60, content.departureMinuteOfDay);
        assertEquals(3, content.evidenceTripCount);
    }

    @Test
    public void selectSchedule_prefersUserEnteredUsualOverLearnedPattern() {
        HomePresentation.ScheduleInput input = baseScheduleInput();
        BusEntity bus = bus(5L, 17 * 60 + 30, ServiceClass.ORD);
        input.buses = Collections.singletonList(bus);
        input.busRoutes = Collections.singletonList(new BusRouteEntity(5L, "route-1"));
        input.nowMinuteOfDay = 6 * 60;
        input.completedTrips = Arrays.asList(
                completedTrip("route-1", 5L, ServiceClass.ORD,
                        utc(2026, 2, 2, 8, 0), utc(2026, 2, 2, 9, 0), null, null, false, false),
                completedTrip("route-1", 5L, ServiceClass.ORD,
                        utc(2026, 2, 3, 8, 2), utc(2026, 2, 3, 9, 2), null, null, false, false),
                completedTrip("route-1", 5L, ServiceClass.ORD,
                        utc(2026, 2, 4, 7, 58), utc(2026, 2, 4, 8, 58), null, null, false, false));

        HomePresentation.ScheduleContent content = HomePresentation.selectSchedule(input);

        assertNotNull(content);
        assertEquals(HomePresentation.ScheduleEvidenceKind.USUAL, content.evidenceKind);
        assertEquals(17 * 60 + 30, content.departureMinuteOfDay);
    }

    @Test
    public void selectSchedule_withoutEvidenceOrBusLinkReturnsNullForHonestEmptyState() {
        HomePresentation.ScheduleInput input = baseScheduleInput();
        input.nowMinuteOfDay = 8 * 60;
        // Bus exists and has no usual departure and no eligible history.
        input.buses = Collections.singletonList(bus(1L, null, ServiceClass.ORD));
        assertNull(HomePresentation.selectSchedule(input));

        input.buses = Collections.singletonList(bus(1L, 8 * 60, ServiceClass.ORD));
        input.busRoutes = Collections.singletonList(new BusRouteEntity(1L, "route-1"));
        // Missing route geometry cannot fabricate an arrival time or average duration.
        input.routeStopsByRoute = Collections.emptyMap();
        HomePresentation.ScheduleContent content = HomePresentation.selectSchedule(input);
        assertNotNull(content);
        assertNull(content.durationMinutes);
        assertNull(content.arrivalMinuteOfDay);
    }

    @Test
    public void scheduleFormatting_uses12HourClockAndCompactDuration() {
        assertEquals("12:00 am", HomePresentation.formatMinuteOfDay(0));
        assertEquals("9:05 am", HomePresentation.formatMinuteOfDay(9 * 60 + 5));
        assertEquals("12:30 pm", HomePresentation.formatMinuteOfDay(12 * 60 + 30));
        assertEquals("11:59 pm", HomePresentation.formatMinuteOfDay(23 * 60 + 59));
        assertEquals("1:20 pm", HomePresentation.formatMinuteOfDay(13 * 60 + 20));
        assertEquals("1h 20m", HomePresentation.formatDurationMinutes(80));
        assertEquals("2h", HomePresentation.formatDurationMinutes(120));
        assertEquals("45m", HomePresentation.formatDurationMinutes(45));
    }

    // ---------------------------------------------------------------------------------------
    // Suggested journey
    // ---------------------------------------------------------------------------------------

    @Test
    public void suggestionVisibility_requiresOptInPendingAndNoActiveOrInterruptedTrip() {
        assertTrue(HomePresentation.shouldShowSuggestion(true, true, false, false));
        assertFalse(HomePresentation.shouldShowSuggestion(false, true, false, false));
        assertFalse(HomePresentation.shouldShowSuggestion(true, false, false, false));
        assertFalse(HomePresentation.shouldShowSuggestion(true, true, true, false));
        assertFalse(HomePresentation.shouldShowSuggestion(true, true, false, true));
    }

    @Test
    public void suggestionFormatting_usesJoinedStopLabelsAndTimeRange() {
        JourneySuggestionRow row = new JourneySuggestionRow();
        row.originStopName = "Origin Town";
        row.originStopCode = "ORG";
        row.destinationStopName = "Destination Town";
        row.destinationStopCode = "DST";
        assertEquals("Origin Town \u2192 Destination Town",
                HomePresentation.formatSuggestionStops(row));

        JourneySuggestionEntity suggestion = new JourneySuggestionEntity(
                "route-1", "stop-a", "stop-b", 0L, 0L, 0L, 0, 0, 0, 0, 0, "PENDING", 0L, null);
        row.suggestion = suggestion;

        LocalDate today = LocalDate.now(UTC);
        long start = utc(today.getYear(), today.getMonthValue(), today.getDayOfMonth(), 14, 5);
        long end = utc(today.getYear(), today.getMonthValue(), today.getDayOfMonth(), 14, 35);
        assertEquals("2:05 \u2013 2:35 pm",
                HomePresentation.formatSuggestionTimeRange(start, end, UTC));

        long morningStart = utc(today.getYear(), today.getMonthValue(),
                today.getDayOfMonth(), 9, 5);
        long noonEnd = utc(today.getYear(), today.getMonthValue(), today.getDayOfMonth(), 12, 35);
        assertEquals("9:05 am \u2013 12:35 pm",
                HomePresentation.formatSuggestionTimeRange(morningStart, noonEnd, UTC));
    }

    // ---------------------------------------------------------------------------------------
    // Recent journeys
    // ---------------------------------------------------------------------------------------

    private static TripHistoryRow historyRow(TripEntity trip, String originCode,
                                             String destinationCode, String alightCode,
                                             String routeName) {
        TripHistoryRow row = new TripHistoryRow();
        row.trip = trip;
        row.routeName = routeName;
        row.originStopCode = originCode;
        row.originStopName = "Origin Town";
        row.destinationStopCode = destinationCode;
        row.destinationStopName = "Destination Town";
        row.alightingStopCode = alightCode;
        row.alightingStopName = "Middle Stop";
        return row;
    }

    @Test
    public void recentJourney_destinationReachedOnTimeFormatsCorridorAndTime() {
        long start = utc(2026, 3, 2, 14, 5);
        long expectedArrival = utc(2026, 3, 2, 15, 20);
        TripEntity trip = completedTrip("route-1", 1L, ServiceClass.FP,
                start, expectedArrival, expectedArrival, expectedArrival, false, false);
        TripHistoryRow row = historyRow(trip, "ORG", "DST", null, "Sample Corridor");

        HomePresentation.RecentJourneyContent content = HomePresentation.recentJourney(
                row, UTC, LocalDate.of(2026, 3, 2), Locale.US);

        assertNotNull(content);
        assertEquals("ORG \u2192 DST", content.corridorLabel);
        assertEquals("Today \u00b7 2:05 pm \u2013 3:20 pm", content.timeLabel);
        assertEquals("On time", content.statusLabel);
        assertEquals(HomePresentation.RecentStatusTone.POSITIVE, content.statusTone);
        assertFalse(content.partial);
    }

    @Test
    public void recentJourney_lateAndEarlyUseActualDeviationFromExpectedArrival() {
        long start = utc(2026, 3, 2, 14, 5);
        long expected = utc(2026, 3, 2, 15, 20);
        TripEntity late = completedTrip("route-1", 1L, ServiceClass.FP,
                start, expected + 5 * 60_000L, expected, expected + 5 * 60_000L, false, false);
        HomePresentation.RecentJourneyContent lateContent = HomePresentation.recentJourney(
                historyRow(late, "ORG", "DST", null, "Sample Corridor"),
                UTC, LocalDate.of(2026, 3, 2), Locale.US);
        assertNotNull(lateContent);
        assertEquals("Delayed by 5 min", lateContent.statusLabel);
        assertEquals(HomePresentation.RecentStatusTone.NEGATIVE, lateContent.statusTone);

        TripEntity early = completedTrip("route-1", 1L, ServiceClass.FP,
                start, expected - 3 * 60_000L, expected, expected - 3 * 60_000L, false, false);
        HomePresentation.RecentJourneyContent earlyContent = HomePresentation.recentJourney(
                historyRow(early, "ORG", "DST", null, "Sample Corridor"),
                UTC, LocalDate.of(2026, 3, 2), Locale.US);
        assertNotNull(earlyContent);
        assertEquals("Arrived 3 min early", earlyContent.statusLabel);
        assertEquals(HomePresentation.RecentStatusTone.POSITIVE, earlyContent.statusTone);
    }

    @Test
    public void recentJourney_partialUsesAlightingStopAndNeverClaimsDestinationStatus() {
        long start = utc(2026, 3, 2, 14, 5);
        long end = utc(2026, 3, 2, 14, 40);
        TripEntity trip = completedTrip("route-1", 1L, ServiceClass.FP,
                start, end, null, null, false, false);
        trip.journeyOutcome = JourneyOutcome.ALIGHTED_EARLY;
        trip.alightingStopId = "stop-m";
        trip.actualAlightingMillis = end;
        TripHistoryRow row = historyRow(trip, "ORG", "DST", "MID", "Sample Corridor");

        HomePresentation.RecentJourneyContent content = HomePresentation.recentJourney(
                row, UTC, LocalDate.of(2026, 3, 2), Locale.US);

        assertNotNull(content);
        assertTrue(content.partial);
        assertEquals("ORG \u2192 MID", content.corridorLabel);
        assertEquals("Partial journey", content.statusLabel);
        assertEquals(HomePresentation.RecentStatusTone.NEUTRAL, content.statusTone);
        assertEquals("Today \u00b7 2:05 pm \u2013 2:40 pm", content.timeLabel);
    }

    @Test
    public void recentJourney_fallsBackToFullNamesAndHandlesCrossDayAndUnavailableStatus() {
        long start = utc(2026, 3, 1, 23, 40);
        long end = utc(2026, 3, 2, 0, 35);
        TripEntity trip = completedTrip("route-1", 1L, ServiceClass.ORD,
                start, end, null, null, false, false);
        TripHistoryRow row = historyRow(trip, null, null, null, "Saved Corridor");

        HomePresentation.RecentJourneyContent content = HomePresentation.recentJourney(
                row, UTC, LocalDate.of(2026, 3, 2), Locale.US);

        assertNotNull(content);
        assertEquals("Origin Town \u2192 Destination Town", content.corridorLabel);
        assertEquals("Yesterday \u00b7 11:40 pm \u2013 Today \u00b7 12:35 am", content.timeLabel);
        assertEquals("Arrival status unavailable", content.statusLabel);
        assertEquals(HomePresentation.RecentStatusTone.NEUTRAL, content.statusTone);
    }

    @Test
    public void recentJourney_nullRowIsIgnored() {
        assertNull(HomePresentation.recentJourney(null, UTC, LocalDate.now(UTC), Locale.US));
        assertEquals(2, HomePresentation.RECENT_JOURNEY_LIMIT);
    }
}
