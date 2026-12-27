package com.titandev.runtime.ui.timeline;

import com.titandev.runtime.domain.HaltReason;
import com.titandev.runtime.domain.JourneyStatus;
import com.titandev.runtime.domain.Operator;
import com.titandev.runtime.domain.ServiceClass;
import com.titandev.runtime.domain.StopProgressStatus;
import com.titandev.runtime.domain.TrackingQuality;
import com.titandev.runtime.domain.TripState;
import com.titandev.runtime.tracking.TrackingSessionStore;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * Guards the bottom-panel live-state narration sequence:
 * Departed -> Near -> Arrived -> At -> Departed with passing stops appearing once and
 * without a stale previous "Departed" or "Near" replacing an established dwell state.
 */
public class TimelineStateNarrationTest {

    @Test
    public void mainStopVisitFollowsMonotonicNarrationAndPassingStopDoesNotRepeatDeparture() {
        TimelinePresentation.PanelStateNarrator narrator =
                new TimelinePresentation.PanelStateNarrator();
        List<String> emitted = new ArrayList<>();

        // Left Dispensary toward Karuthala.
        record(emitted, narrator.resolve(state(TripState.MOVING, 1,
                live(0, StopProgressStatus.PASSED, true, true, false),
                live(1, StopProgressStatus.CURRENT, false, false, false),
                live(2, StopProgressStatus.UPCOMING, false, false, false),
                live(3, StopProgressStatus.UPCOMING, false, false, false))));
        // Approaching Karuthala inside the approach band.
        record(emitted, narrator.resolve(state(TripState.APPROACHING_STOP, 1,
                live(0, StopProgressStatus.PASSED, true, true, false),
                live(1, StopProgressStatus.CURRENT, false, false, false),
                live(2, StopProgressStatus.UPCOMING, false, false, false),
                live(3, StopProgressStatus.UPCOMING, false, false, false))));
        // Entered the Karuthala geofence while still moving.
        record(emitted, narrator.resolve(state(TripState.APPROACHING_STOP, 1,
                live(0, StopProgressStatus.PASSED, true, true, false),
                live(1, StopProgressStatus.CURRENT, true, false, false),
                live(2, StopProgressStatus.UPCOMING, false, false, false),
                live(3, StopProgressStatus.UPCOMING, false, false, false))));
        // Still moving inside the stop; label stays on the established arrival state.
        record(emitted, narrator.resolve(state(TripState.MOVING, 1,
                live(0, StopProgressStatus.PASSED, true, true, false),
                live(1, StopProgressStatus.CURRENT, true, false, false),
                live(2, StopProgressStatus.UPCOMING, false, false, false),
                live(3, StopProgressStatus.UPCOMING, false, false, false))));
        // Stopped at the stop: "At Karuthala".
        record(emitted, narrator.resolve(state(TripState.BOARDING_DWELL, 1,
                live(0, StopProgressStatus.PASSED, true, true, false),
                live(1, StopProgressStatus.CURRENT, true, false, false),
                live(2, StopProgressStatus.UPCOMING, false, false, false),
                live(3, StopProgressStatus.UPCOMING, false, false, false))));
        // Prolonged dwell exceeds expected dwell and the analyzer reports an unexpected halt;
        // the live state label must remain "At Karuthala", never revert to "Near Karuthala".
        record(emitted, narrator.resolve(state(TripState.UNEXPECTED_HALT, 1,
                live(0, StopProgressStatus.PASSED, true, true, false),
                live(1, StopProgressStatus.CURRENT, true, false, false),
                live(2, StopProgressStatus.UPCOMING, false, false, false),
                live(3, StopProgressStatus.UPCOMING, false, false, false))));
        // Brief movement inside the stop geofence before leaving keeps "At Karuthala".
        record(emitted, narrator.resolve(state(TripState.APPROACHING_STOP, 1,
                live(0, StopProgressStatus.PASSED, true, true, false),
                live(1, StopProgressStatus.CURRENT, true, false, false),
                live(2, StopProgressStatus.UPCOMING, false, false, false),
                live(3, StopProgressStatus.UPCOMING, false, false, false))));
        // Left Karuthala; passing-stop row is now current.
        record(emitted, narrator.resolve(state(TripState.MOVING, 2,
                live(0, StopProgressStatus.PASSED, true, true, false),
                live(1, StopProgressStatus.PASSED, true, true, false),
                live(2, StopProgressStatus.CURRENT, false, false, false),
                live(3, StopProgressStatus.UPCOMING, false, false, false))));
        // Reached the passing stop: passing stop name appears in the main state text.
        record(emitted, narrator.resolve(state(TripState.MOVING, 2,
                live(0, StopProgressStatus.PASSED, true, true, false),
                live(1, StopProgressStatus.PASSED, true, true, false),
                live(2, StopProgressStatus.CURRENT, true, false, false),
                live(3, StopProgressStatus.UPCOMING, false, false, false))));
        // Left the passing stop: must advance to the next main stop, not repeat Departed.
        record(emitted, narrator.resolve(state(TripState.MOVING, 3,
                live(0, StopProgressStatus.PASSED, true, true, false),
                live(1, StopProgressStatus.PASSED, true, true, false),
                live(2, StopProgressStatus.PASSED, true, true, false),
                live(3, StopProgressStatus.CURRENT, false, false, false))));

        assertEquals(Arrays.asList(
                "Departed Dispensary",
                "Near Karuthala",
                "Arrived Karuthala",
                "At Karuthala",
                "Departed Karuthala",
                "Passing by Cherai Beach Junction",
                "Near Next Main"), emitted);

        // Verify the exact no-repeat contract explicitly, not just the full list.
        assertEquals(1, Collections.frequency(emitted, "Departed Karuthala"));
        assertEquals(1, Collections.frequency(emitted, "Near Karuthala"));
        assertEquals(1, Collections.frequency(emitted, "At Karuthala"));
    }

    @Test
    public void transientStopPresenceFlickerAfterAtDoesNotRegressToNear() {
        TimelinePresentation.PanelStateNarrator narrator =
                new TimelinePresentation.PanelStateNarrator();
        List<String> emitted = new ArrayList<>();

        record(emitted, narrator.resolve(state(TripState.BOARDING_DWELL, 1,
                live(0, StopProgressStatus.PASSED, true, true, false),
                live(1, StopProgressStatus.CURRENT, true, false, false),
                live(2, StopProgressStatus.UPCOMING, false, false, false),
                live(3, StopProgressStatus.UPCOMING, false, false, false))));
        record(emitted, narrator.resolve(state(TripState.BOARDING_DWELL, 1,
                live(0, StopProgressStatus.PASSED, true, true, false),
                live(1, StopProgressStatus.CURRENT, true, false, false),
                live(2, StopProgressStatus.UPCOMING, false, false, false),
                live(3, StopProgressStatus.UPCOMING, false, false, false))));
        // A noisy leave/re-enter while the active stop stays Karuthala would format as
        // "Near Karuthala"; the narrator keeps the established dwell label.
        record(emitted, narrator.resolve(state(TripState.APPROACHING_STOP, 1,
                live(0, StopProgressStatus.PASSED, true, true, false),
                live(1, StopProgressStatus.CURRENT, true, true, false),
                live(2, StopProgressStatus.UPCOMING, false, false, false),
                live(3, StopProgressStatus.UPCOMING, false, false, false))));
        record(emitted, narrator.resolve(state(TripState.MOVING, 2,
                live(0, StopProgressStatus.PASSED, true, true, false),
                live(1, StopProgressStatus.PASSED, true, true, false),
                live(2, StopProgressStatus.CURRENT, false, false, false),
                live(3, StopProgressStatus.UPCOMING, false, false, false))));

        assertEquals(Arrays.asList(
                "Arrived Karuthala",
                "At Karuthala",
                "Departed Karuthala"), emitted);
    }

    @Test
    public void stationaryFirstFixAtStopStillShowsArrivedBeforeAt() {
        TimelinePresentation.PanelStateNarrator narrator =
                new TimelinePresentation.PanelStateNarrator();
        TimelineViewModel.TimelineUiState near = state(TripState.APPROACHING_STOP, 1,
                live(0, StopProgressStatus.PASSED, true, true, false),
                live(1, StopProgressStatus.CURRENT, false, false, false),
                live(2, StopProgressStatus.UPCOMING, false, false, false),
                live(3, StopProgressStatus.UPCOMING, false, false, false));
        TimelineViewModel.TimelineUiState reachedStationary =
                state(TripState.BOARDING_DWELL, 1,
                        live(0, StopProgressStatus.PASSED, true, true, false),
                        live(1, StopProgressStatus.CURRENT, true, false, false),
                        live(2, StopProgressStatus.UPCOMING, false, false, false),
                        live(3, StopProgressStatus.UPCOMING, false, false, false));

        assertEquals("Near Karuthala", narrator.resolve(near));
        assertEquals("Arrived Karuthala", narrator.resolve(reachedStationary));
        assertEquals("At Karuthala", narrator.resolve(reachedStationary));
        assertEquals("At Karuthala", narrator.resolve(reachedStationary));
    }

    @Test
    public void skippedPassingStopIsStillRememberedAsVisitedToPreventRepeatDeparture() {
        TimelinePresentation.PanelStateNarrator narrator =
                new TimelinePresentation.PanelStateNarrator();
        // GPS jump marks the passing stop passage-inferred (no observed reach/leave).
        String afterSkippedPassing = narrator.resolve(state(TripState.MOVING, 3,
                live(0, StopProgressStatus.PASSED, true, true, false),
                live(1, StopProgressStatus.PASSED, true, true, false),
                live(2, StopProgressStatus.PASSED, false, false, true),
                live(3, StopProgressStatus.CURRENT, false, false, false)));
        assertEquals("Near Next Main", afterSkippedPassing);
        assertTrue(afterSkippedPassing.startsWith("Near "));
    }

    private static void record(List<String> emitted, String label) {
        if (emitted.isEmpty() || !emitted.get(emitted.size() - 1).equals(label)) {
            emitted.add(label);
        }
    }

    private static TimelineViewModel.TimelineUiState state(
            TripState liveState,
            int activeIndex,
            TrackingSessionStore.LiveStopSnapshot... liveStops) {
        List<TimelineViewModel.TimelineStopItem> stops = Arrays.asList(
                TimelineTestData.item(0, "Dispensary", "DSP", 0.0, true,
                        liveStops[0], 0L, 0L),
                TimelineTestData.item(1, "Karuthala", "KRT", 4.0, true,
                        liveStops[1], 0L, 0L),
                TimelineTestData.item(2, "Cherai Beach Junction", null, 6.0, false,
                        liveStops[2], 0L, 0L),
                TimelineTestData.item(3, "Next Main", "NXT", 10.0, true,
                        liveStops[3], 0L, 0L));
        return new TimelineViewModel.TimelineUiState(
                "DSP \u2192 NXT",
                ServiceClass.FP,
                Operator.KSRTC,
                "Bus 1",
                stops,
                true,
                false,
                liveState,
                32.0,
                120L,
                15L,
                0L,
                activeIndex,
                0L,
                JourneyStatus.ACTIVE,
                false,
                "",
                0L,
                false,
                1_000L,
                TrackingQuality.OK,
                false,
                0L,
                0L,
                600.0,
                4_000.0,
                0.5,
                HaltReason.NONE,
                false,
                "",
                false,
                false,
                null,
                null);
    }

    private static TrackingSessionStore.LiveStopSnapshot live(
            int index,
            StopProgressStatus status,
            boolean observedReach,
            boolean observedLeave,
            boolean inferred) {
        return new TrackingSessionStore.LiveStopSnapshot(
                index,
                "stop-" + index,
                status,
                0L,
                0L,
                observedReach || observedLeave || inferred ? 1_000L : 0L,
                observedLeave ? 2_000L : 0L,
                observedReach,
                observedLeave,
                inferred);
    }
}
