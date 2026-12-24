package com.titandev.runtime.tracking;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * Pure-Java tests for multi-trip recovery snapshot serialization, legacy compatibility
 * and corrupt-entry isolation.
 */
public class TrackingRecoveryCodecTest {

    private static TrackingRecoveryStore.RecoveryState state(long tripId, long updatedAt) {
        TrackingRecoveryStore.RecoveryState state = new TrackingRecoveryStore.RecoveryState();
        state.tripId = tripId;
        state.routeId = "route_" + tripId;
        state.serviceClass = "ORD";
        state.operator = "KSRTC";
        state.journeyStatus = "INTERRUPTED";
        state.liveJourneyStatus = "ACTIVE";
        state.requestedAtMillis = 1_000L * tripId;
        state.movingSec = 12L * tripId;
        state.dwellSec = 3L + tripId;
        state.trafficSec = 1L;
        state.unexpectedHaltSec = 2L;
        state.slowCongestionSec = 4L;
        state.currentStopIndex = (int) tripId;
        state.distanceAlongRouteKm = 1.25 * tripId;
        state.lastAcceptedAlongRouteMeters = 1250.0 * tripId;
        state.currentHaltDurationSec = 7L;
        state.currentStopDwellSec = 5L;
        state.destinationStationarySec = 2L;
        state.slowMovingSec = 1L;
        state.stationaryWarningActive = true;
        state.activeHaltReason = "UNEXPECTED_HALT";
        state.lastMovingState = "MOVING";
        state.insideStopIndex = 1;
        state.lastReachedStopIndex = 2;
        state.boardingStopIndex = 0;
        state.lastObservedHaltAtStop = "TRAFFIC_BLOCK";
        state.lastLeaveMovingSec = 11L;
        state.lastLeaveTrafficSec = 1L;
        state.lastLeaveUnexpectedSec = 2L;
        state.lastLeaveStopMillis = 9_999L;
        state.paused = tripId % 2 == 0L;
        state.updatedAtMillis = updatedAt;
        return state;
    }

    @Test
    public void encodeDecode_roundTripsAllFieldsAndOrdersNewestFirst() {
        TrackingRecoveryStore.RecoveryState first = state(1L, 100L);
        TrackingRecoveryStore.RecoveryState second = state(2L, 200L);

        String json = TrackingRecoveryCodec.encode(Arrays.asList(first, second));
        TrackingRecoveryCodec.DecodeResult result =
                TrackingRecoveryCodec.decode(json, null);

        assertFalse(result.hadCorruptData);
        assertEquals(2, result.states.size());
        assertEquals(2L, result.states.get(0).tripId);
        assertEquals(1L, result.states.get(1).tripId);

        TrackingRecoveryStore.RecoveryState decoded = result.states.get(0);
        assertEquals("route_2", decoded.routeId);
        assertEquals("ACTIVE", decoded.liveJourneyStatus);
        assertEquals(12L * 2L, decoded.movingSec);
        assertEquals(2500.0, decoded.lastAcceptedAlongRouteMeters, 1e-9);
        assertEquals(7L, decoded.currentHaltDurationSec);
        assertEquals(5L, decoded.currentStopDwellSec);
        assertEquals(2L, decoded.destinationStationarySec);
        assertEquals(1L, decoded.slowMovingSec);
        assertTrue(decoded.stationaryWarningActive);
        assertEquals("UNEXPECTED_HALT", decoded.activeHaltReason);
        assertEquals("MOVING", decoded.lastMovingState);
        assertEquals(1, decoded.insideStopIndex);
        assertEquals(2, decoded.lastReachedStopIndex);
        assertEquals(0, decoded.boardingStopIndex);
        assertEquals("TRAFFIC_BLOCK", decoded.lastObservedHaltAtStop);
        assertEquals(11L, decoded.lastLeaveMovingSec);
        assertEquals(1L, decoded.lastLeaveTrafficSec);
        assertEquals(2L, decoded.lastLeaveUnexpectedSec);
        assertEquals(9_999L, decoded.lastLeaveStopMillis);
        assertTrue(decoded.paused);
    }

    @Test
    public void legacySingleSnapshotPayload_stillDecodes() {
        String legacy = "{\"tripId\":7,\"routeId\":\"r7\",\"journeyStatus\":\"ACTIVE\","
                + "\"movingSec\":42,\"distanceAlongRouteKm\":2.5,\"updatedAtMillis\":55}";

        TrackingRecoveryCodec.DecodeResult result =
                TrackingRecoveryCodec.decode(null, legacy);

        assertFalse(result.hadCorruptData);
        assertEquals(1, result.states.size());
        assertEquals(7L, result.states.get(0).tripId);
        assertEquals("r7", result.states.get(0).routeId);
        assertEquals(42L, result.states.get(0).movingSec);
        assertEquals(2.5, result.states.get(0).distanceAlongRouteKm, 1e-9);
        // Older snapshots without Fix #19 fields must decode as no pending request.
        TrackingRecoveryStore.RecoveryState decoded = result.states.get(0);
        assertFalse(decoded.stopConfirmationPending);
        assertFalse(decoded.pendingAlightCandidate);
        assertEquals(-1, decoded.pendingAlightStopIndex);
        assertNull(decoded.pendingAlightStopId);
        assertNull(decoded.pendingAlightStopName);
        assertEquals(0L, decoded.pendingStopRequestMillis);
        assertNull(PendingStopRecoveryPolicy.fromSnapshot(decoded));
    }

    @Test
    public void pendingMappedCandidate_roundTripsAllPendingFields() {
        TrackingRecoveryStore.RecoveryState state = state(12L, 120L);
        state.stopConfirmationPending = true;
        state.pendingAlightCandidate = true;
        state.pendingAlightStopIndex = 2;
        state.pendingAlightStopId = "stop_c";
        state.pendingAlightStopName = "Stop C";
        state.pendingStopRequestMillis = 1_234_567L;

        TrackingRecoveryCodec.DecodeResult result = TrackingRecoveryCodec.decode(
                TrackingRecoveryCodec.encode(Collections.singletonList(state)), null);

        assertFalse(result.hadCorruptData);
        assertEquals(1, result.states.size());
        TrackingRecoveryStore.RecoveryState decoded = result.states.get(0);
        assertTrue(decoded.stopConfirmationPending);
        assertTrue(decoded.pendingAlightCandidate);
        assertEquals(2, decoded.pendingAlightStopIndex);
        assertEquals("stop_c", decoded.pendingAlightStopId);
        assertEquals("Stop C", decoded.pendingAlightStopName);
        assertEquals(1_234_567L, decoded.pendingStopRequestMillis);
        PendingStopRecoveryPolicy.PendingRequest request =
                PendingStopRecoveryPolicy.fromSnapshot(decoded);
        assertNotNull(request);
        assertTrue(request.alightCandidate);
        assertEquals(2, request.alightStopIndex);
        assertEquals("stop_c", request.alightStopId);
        assertEquals("Stop C", request.alightStopName);
        assertEquals(1_234_567L, request.requestMillis);
    }

    @Test
    public void pendingGenericRequest_roundTripsWithoutInventedStopFields() {
        TrackingRecoveryStore.RecoveryState state = state(13L, 130L);
        state.stopConfirmationPending = true;
        state.pendingAlightCandidate = false;
        state.pendingAlightStopIndex = -1;
        state.pendingAlightStopId = null;
        state.pendingAlightStopName = null;
        state.pendingStopRequestMillis = 2_345_678L;

        TrackingRecoveryCodec.DecodeResult result = TrackingRecoveryCodec.decode(
                TrackingRecoveryCodec.encode(Collections.singletonList(state)), null);

        assertFalse(result.hadCorruptData);
        TrackingRecoveryStore.RecoveryState decoded = result.states.get(0);
        assertTrue(decoded.stopConfirmationPending);
        assertFalse(decoded.pendingAlightCandidate);
        assertEquals(-1, decoded.pendingAlightStopIndex);
        assertNull(decoded.pendingAlightStopId);
        assertNull(decoded.pendingAlightStopName);
        assertEquals(2_345_678L, decoded.pendingStopRequestMillis);
        PendingStopRecoveryPolicy.PendingRequest request =
                PendingStopRecoveryPolicy.fromSnapshot(decoded);
        assertNotNull(request);
        assertFalse(request.alightCandidate);
        assertEquals(-1, request.alightStopIndex);
        assertNull(request.alightStopId);
        assertNull(request.alightStopName);
    }

    @Test
    public void corruptEntries_areSkippedWithoutLosingValidStates() {
        String json = "["
                + "{\"tripId\":3,\"routeId\":\"r3\",\"journeyStatus\":\"INTERRUPTED\","
                + "\"updatedAtMillis\":30},"
                + "\"not-an-object\","
                + "42,"
                + "{\"tripId\":0,\"routeId\":\"bad\"},"
                + "{\"routeId\":\"missing-trip-id\"},"
                + "{\"tripId\":4,\"routeId\":\"r4\",\"journeyStatus\":\"PAUSED\","
                + "\"updatedAtMillis\":40}"
                + "]";

        TrackingRecoveryCodec.DecodeResult result =
                TrackingRecoveryCodec.decode(json, null);

        assertTrue(result.hadCorruptData);
        assertEquals(2, result.states.size());
        assertEquals(4L, result.states.get(0).tripId);
        assertEquals(3L, result.states.get(1).tripId);
    }

    @Test
    public void truncatedOrNonJsonPayload_reportsCorruptAndReturnsEmpty() {
        TrackingRecoveryCodec.DecodeResult truncated =
                TrackingRecoveryCodec.decode("[{\"tripId\":1,", null);
        assertTrue(truncated.hadCorruptData);
        assertTrue(truncated.states.isEmpty());

        TrackingRecoveryCodec.DecodeResult legacyTruncated =
                TrackingRecoveryCodec.decode(null, "{not json");
        assertTrue(legacyTruncated.hadCorruptData);
        assertTrue(legacyTruncated.states.isEmpty());

        TrackingRecoveryCodec.DecodeResult primitive =
                TrackingRecoveryCodec.decode("true", null);
        assertTrue(primitive.hadCorruptData);
        assertTrue(primitive.states.isEmpty());
    }

    @Test
    public void duplicateTripIds_keepTheNewerSnapshot() {
        TrackingRecoveryStore.RecoveryState older = state(5L, 100L);
        older.movingSec = 1L;
        TrackingRecoveryStore.RecoveryState newer = state(5L, 200L);
        newer.movingSec = 99L;

        String json = TrackingRecoveryCodec.encode(Arrays.asList(newer, older));
        TrackingRecoveryCodec.DecodeResult result =
                TrackingRecoveryCodec.decode(json, null);

        assertFalse(result.hadCorruptData);
        assertEquals(1, result.states.size());
        assertEquals(99L, result.states.get(0).movingSec);
    }

    @Test
    public void encode_skipsInvalidStates() {
        List<TrackingRecoveryStore.RecoveryState> states = new ArrayList<>();
        states.add(null);
        states.add(new TrackingRecoveryStore.RecoveryState());
        states.add(state(9L, 90L));

        TrackingRecoveryCodec.DecodeResult result =
                TrackingRecoveryCodec.decode(TrackingRecoveryCodec.encode(states), null);

        assertFalse(result.hadCorruptData);
        assertEquals(1, result.states.size());
        assertEquals(9L, result.states.get(0).tripId);
        assertFalse(TrackingRecoveryCodec.looksLikeSerializedState("plain text"));
        assertTrue(TrackingRecoveryCodec.looksLikeSerializedState("{\"tripId\":1}"));
        assertTrue(TrackingRecoveryCodec.looksLikeSerializedState("[1,2]"));
        assertFalse(TrackingRecoveryCodec.looksLikeSerializedState(""));
    }

    @Test
    public void newPayloadTakesPrecedenceOverLegacyKey() {
        TrackingRecoveryStore.RecoveryState state = state(8L, 80L);
        String json = TrackingRecoveryCodec.encode(Collections.singletonList(state));
        String legacy = "{\"tripId\":99,\"journeyStatus\":\"ACTIVE\"}";

        TrackingRecoveryCodec.DecodeResult result =
                TrackingRecoveryCodec.decode(json, legacy);

        assertFalse(result.hadCorruptData);
        assertEquals(1, result.states.size());
        assertEquals(8L, result.states.get(0).tripId);
    }

    @Test
    public void decode_emptyInputs_isEmptyAndClean() {
        TrackingRecoveryCodec.DecodeResult result =
                TrackingRecoveryCodec.decode(null, null);
        assertFalse(result.hadCorruptData);
        assertTrue(result.states.isEmpty());
        assertNull(result.states.stream().findFirst().orElse(null));
    }
}
