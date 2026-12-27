package com.titandev.runtime.ui.timeline;

import com.titandev.runtime.domain.EtaEstimateSource;
import com.titandev.runtime.domain.HaltReason;
import com.titandev.runtime.domain.StopProgressStatus;
import com.titandev.runtime.tracking.TrackingSessionStore;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class TimelinePresentationTest {

    @Test
    public void delayFormattingRespectsToleranceAndSingularMinutes() {
        assertEquals("On time", TimelinePresentation.formatDelayDetail(0));
        assertEquals("On time", TimelinePresentation.formatDelayDetail(59));
        assertEquals("Delayed by 1 min", TimelinePresentation.formatDelayDetail(60));
        assertEquals("Delayed by 5 min", TimelinePresentation.formatDelayDetail(290));

        assertEquals("On time", TimelinePresentation.formatDelayOrEarly(-59));
        assertEquals("On time", TimelinePresentation.formatDelayOrEarly(59));
        assertEquals("Delayed by 2 min", TimelinePresentation.formatDelayOrEarly(125));
        assertEquals("1 min early", TimelinePresentation.formatDelayOrEarly(-70));
        assertEquals("4 min early", TimelinePresentation.formatDelayOrEarly(-240));
    }

    @Test
    public void distanceFormattingIsHonestWhenUnavailable() {
        assertEquals("2.0 km", TimelinePresentation.formatKm(2.0));
        assertEquals("0.0 km", TimelinePresentation.formatKm(0.0));
        assertEquals("-- km", TimelinePresentation.formatKm(Double.NaN));
        assertEquals("-- km", TimelinePresentation.formatKm(-1.0));
        assertEquals("12.3", TimelinePresentation.formatKmNumber(12.34));
        assertEquals("0.0", TimelinePresentation.formatKmNumber(-4.0));

        assertEquals("3.5 km to destination",
                TimelinePresentation.formatRemainingToDestination(3500.0));
        assertEquals("0.0 km to destination",
                TimelinePresentation.formatRemainingToDestination(0.0));
        assertEquals("1.2 km away", TimelinePresentation.formatDistanceAway(1200.0));
        assertEquals("Distance unavailable", TimelinePresentation.formatDistanceAway(Double.NaN));
        assertEquals("1.2 km away (est.)",
                TimelinePresentation.formatDistanceAwayEstimated(1200.0));
        assertEquals("Distance unavailable",
                TimelinePresentation.formatDistanceAwayEstimated(-1.0));
    }

    @Test
    public void haltedDurationFormattingAndAlertTone() {
        assertEquals("Halted just now", TimelinePresentation.formatHaltedDuration(0));
        assertEquals("Halted just now", TimelinePresentation.formatHaltedDuration(59));
        assertEquals("Halted 1 min", TimelinePresentation.formatHaltedDuration(60));
        assertEquals("Halted 3 min", TimelinePresentation.formatHaltedDuration(180));

        assertTrue(TimelinePresentation.isHaltAlertTone("Halted 2 min"));
        assertFalse(TimelinePresentation.isHaltAlertTone("Boarding dwell"));
        assertFalse(TimelinePresentation.isHaltAlertTone(null));
    }

    @Test
    public void passingGroupLabelHandlesSingularPluralAndMissingSpan() {
        assertEquals("1 passing stop", TimelinePresentation.formatPassingGroupLabel(1, Double.NaN));
        assertEquals("3 passing stops", TimelinePresentation.formatPassingGroupLabel(3, 0.0));
        assertEquals("2 passing stops \u00b7 1.4 km",
                TimelinePresentation.formatPassingGroupLabel(2, 1.4));
        assertEquals("4 passing stops \u00b7 12.0 km",
                TimelinePresentation.formatPassingGroupLabel(4, 12.0));
    }

    @Test
    public void liveStopLateIsComputedAgainstImmutableBaselineInDisplayedMinutes() {
        TimelineViewModel.TimelineStopItem preview = TimelineTestData.item(
                0, "Stop 0", "STP0", 1.0, true, null, 1_020_000L, 1_080_000L);
        assertFalse(TimelinePresentation.isStopLate(preview));
        assertFalse(TimelinePresentation.isEarly(preview));

        TrackingSessionStore.LiveStopSnapshot twoMinutesLate =
                new TrackingSessionStore.LiveStopSnapshot(
                        0, "stop-0", StopProgressStatus.UPCOMING,
                        1_020_000L, 1_080_000L,
                        1_140_000L, 1_200_000L,
                        false, false, false,
                        EtaEstimateSource.LIVE_GPS_ADJUSTED, 0.8);
        TimelineViewModel.TimelineStopItem lateItem = TimelineTestData.item(
                0, "Stop 0", "STP0", 1.0, true, twoMinutesLate,
                1_020_000L, 1_080_000L);
        assertTrue(TimelinePresentation.isStopLate(lateItem));
        assertFalse(TimelinePresentation.isEarly(lateItem));

        // Same displayed minute as baseline (baseline 10:05:00, live 10:05:30) is not late.
        TrackingSessionStore.LiveStopSnapshot withinTolerance =
                new TrackingSessionStore.LiveStopSnapshot(
                        0, "stop-0", StopProgressStatus.UPCOMING,
                        1_020_000L, 1_080_000L,
                        1_050_000L, 1_110_000L,
                        false, false, false,
                        EtaEstimateSource.LIVE_GPS_ADJUSTED, 0.8);
        TimelineViewModel.TimelineStopItem onTime = TimelineTestData.item(
                0, "Stop 0", "STP0", 1.0, true, withinTolerance,
                1_020_000L, 1_080_000L);
        assertFalse(TimelinePresentation.isStopLate(onTime));
        assertFalse(TimelinePresentation.isEarly(onTime));

        TrackingSessionStore.LiveStopSnapshot early =
                new TrackingSessionStore.LiveStopSnapshot(
                        0, "stop-0", StopProgressStatus.UPCOMING,
                        1_020_000L, 1_080_000L,
                        900_000L, 960_000L,
                        false, false, false,
                        EtaEstimateSource.LIVE_GPS_ADJUSTED, 0.8);
        TimelineViewModel.TimelineStopItem earlyItem = TimelineTestData.item(
                0, "Stop 0", "STP0", 1.0, true, early,
                1_020_000L, 1_080_000L);
        assertFalse(TimelinePresentation.isStopLate(earlyItem));
        assertTrue(TimelinePresentation.isEarly(earlyItem));
    }

    @Test
    public void sameClockMinuteIsNotDelayedAndNextMinuteIsOneMinuteDelayed() {
        long baseline = 37_800_000L; // 10:30:00 aligned to a minute
        assertEquals(0, TimelinePresentation.delayMinutesBetween(baseline, baseline + 45_000L));
        assertEquals(1, TimelinePresentation.delayMinutesBetween(baseline, baseline + 60_000L));
        assertEquals(-1, TimelinePresentation.delayMinutesBetween(baseline, baseline - 60_000L));

        assertEquals("On time",
                TimelinePresentation.formatDelayOrEarlyMinutes(
                        TimelinePresentation.delayMinutesBetween(baseline, baseline + 45_000L)));
        assertEquals("Delayed by 1 min",
                TimelinePresentation.formatDelayOrEarlyMinutes(
                        TimelinePresentation.delayMinutesBetween(baseline, baseline + 60_000L)));
        assertEquals("1 min early",
                TimelinePresentation.formatDelayOrEarlyMinutes(
                        TimelinePresentation.delayMinutesBetween(baseline, baseline - 60_000L)));
    }

    @Test
    public void timingColoursCompareAgainstDisplayedPredictionBaselineNotRawMapBaseline() {
        // Prediction/displayed baseline is service-class adjusted (10:00), while the live
        // snapshot carries an earlier raw map baseline (09:00). An early live projection
        // must never be classified as late just because it is past the raw map clock.
        TimelineViewModel.TimelineStopItem earlyAgainstDisplayed =
                TimelineTestData.item(
                        0, "Stop 0", "STP0", 1.0, true,
                        new TrackingSessionStore.LiveStopSnapshot(
                                0, "stop-0", StopProgressStatus.UPCOMING,
                                700_000L, 700_000L,
                                900_000L, 920_000L,
                                false, false, false,
                                EtaEstimateSource.LIVE_GPS_ADJUSTED, 0.8),
                        1_000_000L, 1_020_000L);
        assertFalse(TimelinePresentation.isStopLate(earlyAgainstDisplayed));
        assertTrue(TimelinePresentation.isEarly(earlyAgainstDisplayed));

        // Conversely, a live projection later than the displayed baseline is late even if
        // the raw map baseline was even later (which would have hidden the delay).
        TimelineViewModel.TimelineStopItem lateAgainstDisplayed =
                TimelineTestData.item(
                        0, "Stop 0", "STP0", 1.0, true,
                        new TrackingSessionStore.LiveStopSnapshot(
                                0, "stop-0", StopProgressStatus.UPCOMING,
                                1_200_000L, 1_200_000L,
                                1_100_000L, 1_120_000L,
                                false, false, false,
                                EtaEstimateSource.LIVE_GPS_ADJUSTED, 0.8),
                        1_000_000L, 1_020_000L);
        assertTrue(TimelinePresentation.isStopLate(lateAgainstDisplayed));
        assertFalse(TimelinePresentation.isEarly(lateAgainstDisplayed));
    }

    @Test
    public void lateCheckNeverFiresWhenBaselineOrLiveTimeIsMissing() {
        TrackingSessionStore.LiveStopSnapshot missingBaseline =
                new TrackingSessionStore.LiveStopSnapshot(
                        0, "stop-0", StopProgressStatus.UPCOMING,
                        0L, 0L,
                        1_500_000L, 1_600_000L,
                        false, false, false,
                        EtaEstimateSource.LIVE_GPS_ADJUSTED, 0.8);
        TimelineViewModel.TimelineStopItem item = TimelineTestData.item(
                0, "Stop 0", "STP0", 1.0, true, missingBaseline, 0L, 0L);
        assertFalse(TimelinePresentation.isStopLate(item));
        assertFalse(TimelinePresentation.isEarly(item));
    }

    @Test
    public void approvedStateLabelsUseOnlyFiveProductStates() {
        assertEquals("Near Aluva KSRTC",
                TimelinePresentation.formatApprovedState(
                        TimelinePresentation.PanelStateKind.NEAR, "Aluva KSRTC"));
        assertEquals("Arrived Perumbavoor",
                TimelinePresentation.formatApprovedState(
                        TimelinePresentation.PanelStateKind.ARRIVED, "Perumbavoor"));
        assertEquals("At Aluva KSRTC",
                TimelinePresentation.formatApprovedState(
                        TimelinePresentation.PanelStateKind.AT, "Aluva KSRTC"));
        assertEquals("Departed Aluva KSRTC",
                TimelinePresentation.formatApprovedState(
                        TimelinePresentation.PanelStateKind.DEPARTED, "Aluva KSRTC"));
        assertEquals("Passing by Mudickal",
                TimelinePresentation.formatApprovedState(
                        TimelinePresentation.PanelStateKind.PASSING_BY, "Mudickal"));

        assertEquals("Near stop", TimelinePresentation.formatApprovedState(
                TimelinePresentation.PanelStateKind.NEAR, null));
        assertEquals("Arrived", TimelinePresentation.formatApprovedState(
                TimelinePresentation.PanelStateKind.ARRIVED, " "));
        assertEquals("At stop", TimelinePresentation.formatApprovedState(
                TimelinePresentation.PanelStateKind.AT, null));
        assertEquals("Departed", TimelinePresentation.formatApprovedState(
                TimelinePresentation.PanelStateKind.DEPARTED, ""));
        assertEquals("Passing by", TimelinePresentation.formatApprovedState(
                TimelinePresentation.PanelStateKind.PASSING_BY, "  "));
    }

    @Test
    public void baselineVsLiveDelayIsSignedAndMatchesDisplayedPrediction() {
        long baselineReach = 1_020_000L;
        long baselineLeave = 1_080_000L;

        // Simulation example: baseline arrival 12:16, live arrival 12:11 -> 5 min early.
        TimelineViewModel.TimelineStopItem early = TimelineTestData.item(
                0, "Destination", "DST", 10.0, true,
                new TrackingSessionStore.LiveStopSnapshot(
                        0, "stop-0", StopProgressStatus.UPCOMING,
                        baselineReach, baselineLeave,
                        baselineReach - 300_000L, baselineLeave - 300_000L,
                        false, false, false,
                        EtaEstimateSource.LIVE_GPS_ADJUSTED, 0.8),
                baselineReach, baselineLeave);
        assertEquals(Long.valueOf(-300L),
                TimelinePresentation.baselineVsLiveDelaySec(early));
        assertEquals(-1, TimelinePresentation.delayComparison(early));
        assertEquals("5 min early",
                TimelinePresentation.formatDelayOrEarly(
                        TimelinePresentation.baselineVsLiveDelaySec(early)));

        // 2 minutes later than the displayed baseline is a real delay.
        TimelineViewModel.TimelineStopItem late = TimelineTestData.item(
                0, "Destination", "DST", 10.0, true,
                new TrackingSessionStore.LiveStopSnapshot(
                        0, "stop-0", StopProgressStatus.UPCOMING,
                        baselineReach, baselineLeave,
                        baselineReach + 120_000L, baselineLeave + 120_000L,
                        false, false, false,
                        EtaEstimateSource.LIVE_GPS_ADJUSTED, 0.8),
                baselineReach, baselineLeave);
        assertEquals(Long.valueOf(120L),
                TimelinePresentation.baselineVsLiveDelaySec(late));
        assertEquals(1, TimelinePresentation.delayComparison(late));
        assertEquals("Delayed by 2 min",
                TimelinePresentation.formatDelayOrEarly(
                        TimelinePresentation.baselineVsLiveDelaySec(late)));

        // Same displayed minute (+40 s) stays on time.
        TimelineViewModel.TimelineStopItem onTime = TimelineTestData.item(
                0, "Destination", "DST", 10.0, true,
                new TrackingSessionStore.LiveStopSnapshot(
                        0, "stop-0", StopProgressStatus.UPCOMING,
                        baselineReach, baselineLeave,
                        baselineReach + 40_000L, baselineLeave + 40_000L,
                        false, false, false,
                        EtaEstimateSource.LIVE_GPS_ADJUSTED, 0.8),
                baselineReach, baselineLeave);
        assertEquals(Long.valueOf(40L),
                TimelinePresentation.baselineVsLiveDelaySec(onTime));
        assertEquals(0, TimelinePresentation.delayComparison(onTime));
    }

    @Test
    public void baselineVsLiveFallsBackToSnapshotBaselineAndLeaveThenReportsUnavailable() {
        // No displayed prediction baseline -> compare against snapshot baseline.
        TimelineViewModel.TimelineStopItem fallback = TimelineTestData.item(
                0, "Stop 0", "STP0", 1.0, true,
                new TrackingSessionStore.LiveStopSnapshot(
                        0, "stop-0", StopProgressStatus.UPCOMING,
                        1_000_000L, 1_020_000L,
                        0L, 1_080_000L,
                        false, false, false,
                        EtaEstimateSource.LIVE_GPS_ADJUSTED, 0.8),
                0L, 0L);
        assertEquals(Long.valueOf(60L),
                TimelinePresentation.baselineVsLiveDelaySec(fallback));
        assertEquals(1, TimelinePresentation.delayComparison(fallback));

        TimelineViewModel.TimelineStopItem noLive = TimelineTestData.item(
                0, "Stop 0", "STP0", 1.0, true, null, 1_000_000L, 1_020_000L);
        assertNull(TimelinePresentation.baselineVsLiveDelaySec(noLive));
        assertEquals(0, TimelinePresentation.delayComparison(noLive));

        TimelineViewModel.TimelineStopItem noBaseline = TimelineTestData.item(
                0, "Stop 0", "STP0", 1.0, true,
                new TrackingSessionStore.LiveStopSnapshot(
                        0, "stop-0", StopProgressStatus.UPCOMING,
                        0L, 0L, 1_000_000L, 1_020_000L,
                        false, false, false,
                        EtaEstimateSource.LIVE_GPS_ADJUSTED, 0.8),
                0L, 0L);
        assertNull(TimelinePresentation.baselineVsLiveDelaySec(noBaseline));
        assertEquals(0, TimelinePresentation.delayComparison(noBaseline));
    }
}
