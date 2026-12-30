package com.titandev.runtime.ui.bus;

import com.titandev.runtime.data.local.entity.BusEntity;
import com.titandev.runtime.domain.Operator;
import com.titandev.runtime.domain.ServiceClass;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * Pure-Java tests for the UI-09 result model and extras-map serialization used between
 * {@code AddBusActivity}, {@code AddCorridorActivity} and the manage sheet.
 */
public class BusFormResultTest {

    @Test
    public void extrasMapRoundTripsEveryFieldAndNormalizesRouteIds() {
        BusFormResult original = BusFormResult.forDraft(
                "Route Express",
                "REG-42",
                Operator.PRIVATE,
                ServiceClass.FP,
                15 * 60 + 40,
                "Skips minor stops",
                Arrays.asList(" routeA ", "", null, "routeB", "routeA"),
                4);

        Map<String, Object> extras = original.toExtrasMap();
        assertEquals(true, extras.get(BusFormResult.KEY_SAVED));
        assertEquals(false, extras.get(BusFormResult.KEY_DELETED));
        assertEquals(0L, extras.get(BusFormResult.KEY_BUS_ID));
        assertEquals("Route Express", extras.get(BusFormResult.KEY_DISPLAY_NAME));
        assertEquals("REG-42", extras.get(BusFormResult.KEY_FLEET));
        assertEquals("PRIVATE", extras.get(BusFormResult.KEY_OPERATOR));
        assertEquals("FP", extras.get(BusFormResult.KEY_SERVICE_CLASS));
        assertEquals(15 * 60 + 40, extras.get(BusFormResult.KEY_DEPARTURE_MINUTE));
        assertEquals("Skips minor stops", extras.get(BusFormResult.KEY_NOTES));
        assertEquals(Arrays.asList("routeA", "routeB"),
                extras.get(BusFormResult.KEY_ROUTE_IDS));
        assertEquals(4, extras.get(BusFormResult.KEY_LINKED_ROUTE_COUNT));

        BusFormResult restored = BusFormResult.fromExtrasMap(extras);
        assertTrue(restored.saved);
        assertFalse(restored.deleted);
        assertEquals(0L, restored.busId);
        assertEquals("Route Express", restored.displayName);
        assertEquals("REG-42", restored.fleetOrRegNumber);
        assertEquals(Operator.PRIVATE, restored.operator);
        assertEquals(ServiceClass.FP, restored.serviceClass);
        assertEquals(Integer.valueOf(15 * 60 + 40), restored.usualDepartureMinuteOfDay);
        assertEquals("Skips minor stops", restored.notes);
        assertEquals(Arrays.asList("routeA", "routeB"), restored.routeIds);
        assertEquals(4, restored.linkedRouteCount);
    }

    @Test
    public void toExtrasOmitsNullOptionalStringsAndWritesDefaults() {
        BusFormResult minimal = BusFormResult.deleted(9L);
        Map<String, Object> extras = minimal.toExtrasMap();

        assertFalse((Boolean) extras.get(BusFormResult.KEY_SAVED));
        assertTrue((Boolean) extras.get(BusFormResult.KEY_DELETED));
        assertEquals(9L, extras.get(BusFormResult.KEY_BUS_ID));
        assertFalse(extras.containsKey(BusFormResult.KEY_DISPLAY_NAME));
        assertFalse(extras.containsKey(BusFormResult.KEY_FLEET));
        assertFalse(extras.containsKey(BusFormResult.KEY_NOTES));
        assertEquals("KSRTC", extras.get(BusFormResult.KEY_OPERATOR));
        assertEquals("ORD", extras.get(BusFormResult.KEY_SERVICE_CLASS));
        assertEquals(-1, extras.get(BusFormResult.KEY_DEPARTURE_MINUTE));
        assertEquals(Collections.emptyList(), extras.get(BusFormResult.KEY_ROUTE_IDS));
        assertEquals(0, extras.get(BusFormResult.KEY_LINKED_ROUTE_COUNT));

        BusFormResult restored = BusFormResult.fromExtrasMap(extras);
        assertTrue(restored.deleted);
        assertFalse(restored.saved);
        assertEquals(9L, restored.busId);
        assertNull(restored.displayName);
        assertNull(restored.fleetOrRegNumber);
        assertNull(restored.notes);
        assertNull(restored.usualDepartureMinuteOfDay);
        assertTrue(restored.routeIds.isEmpty());
    }

    @Test
    public void fromExtrasMapDefaultsMissingAndMalformedValuesHonestly() {
        BusFormResult fromNull = BusFormResult.fromExtrasMap(null);
        assertTrue(fromNull.saved);
        assertFalse(fromNull.deleted);
        assertEquals(0L, fromNull.busId);
        assertEquals(Operator.KSRTC, fromNull.operator);
        assertEquals(ServiceClass.ORD, fromNull.serviceClass);
        assertNull(fromNull.usualDepartureMinuteOfDay);
        assertTrue(fromNull.routeIds.isEmpty());
        assertEquals(0, fromNull.linkedRouteCount);

        Map<String, Object> malformed = new HashMap<>();
        malformed.put(BusFormResult.KEY_SAVED, "not-a-boolean");
        malformed.put(BusFormResult.KEY_BUS_ID, "not-a-number");
        malformed.put(BusFormResult.KEY_OPERATOR, "UNKNOWN");
        malformed.put(BusFormResult.KEY_SERVICE_CLASS, "UNKNOWN");
        malformed.put(BusFormResult.KEY_DEPARTURE_MINUTE, "not-a-number");
        malformed.put(BusFormResult.KEY_ROUTE_IDS, "not-a-list");
        malformed.put(BusFormResult.KEY_LINKED_ROUTE_COUNT, -5);
        BusFormResult restored = BusFormResult.fromExtrasMap(malformed);
        assertTrue(restored.saved);
        assertEquals(0L, restored.busId);
        assertEquals(Operator.KSRTC, restored.operator);
        assertEquals(ServiceClass.ORD, restored.serviceClass);
        assertNull(restored.usualDepartureMinuteOfDay);
        assertTrue(restored.routeIds.isEmpty());
        assertEquals(0, restored.linkedRouteCount);

        Map<String, Object> outOfRange = new HashMap<>();
        outOfRange.put(BusFormResult.KEY_DEPARTURE_MINUTE, 1440);
        outOfRange.put(BusFormResult.KEY_ROUTE_IDS,
                new ArrayList<>(Arrays.asList("routeA", "  ", 42, " routeB ")));
        BusFormResult clamped = BusFormResult.fromExtrasMap(outOfRange);
        assertNull(clamped.usualDepartureMinuteOfDay);
        assertEquals(Arrays.asList("routeA", "routeB"), clamped.routeIds);
        assertEquals(2, clamped.linkedRouteCount);

        Map<String, Object> negativeDeparture = new HashMap<>();
        negativeDeparture.put(BusFormResult.KEY_DEPARTURE_MINUTE, -1);
        negativeDeparture.put(BusFormResult.KEY_LINKED_ROUTE_COUNT, 5);
        BusFormResult noTime = BusFormResult.fromExtrasMap(negativeDeparture);
        assertNull(noTime.usualDepartureMinuteOfDay);
        assertEquals(5, noTime.linkedRouteCount);

        Map<String, Object> lowercaseEnums = new HashMap<>();
        lowercaseEnums.put(BusFormResult.KEY_OPERATOR, "other");
        lowercaseEnums.put(BusFormResult.KEY_SERVICE_CLASS, "sf");
        BusFormResult enums = BusFormResult.fromExtrasMap(lowercaseEnums);
        assertEquals(Operator.OTHER, enums.operator);
        assertEquals(ServiceClass.SF, enums.serviceClass);
    }

    @Test
    public void constructorCopiesAndNormalizesRouteIdList() {
        List<String> source = new ArrayList<>(Arrays.asList(" routeA ", null, "", "routeB"));
        BusFormResult result = new BusFormResult(
                true, false, 7L, "Bus", null, Operator.KSRTC, ServiceClass.ORD,
                null, null, source, 2);
        source.add("routeC");
        assertEquals(Arrays.asList("routeA", "routeB"), result.routeIds);
        assertEquals(2, result.linkedRouteCount);
        try {
            result.routeIds.add("routeC");
            throw new AssertionError("routeIds must be unmodifiable");
        } catch (UnsupportedOperationException expected) {
            // Expected.
        }
    }

    @Test
    public void forBusCopiesEntityAndFallsBackForNullEnums() {
        BusEntity entity = new BusEntity(
                null, "REG-9", null, null, 60, "Note");
        BusFormResult result = BusFormResult.forBus(
                entity, 12L, Collections.singletonList(" routeA "), 1, true);
        assertTrue(result.saved);
        assertFalse(result.deleted);
        assertEquals(12L, result.busId);
        assertNull(result.displayName);
        assertEquals("REG-9", result.fleetOrRegNumber);
        assertEquals(Operator.KSRTC, result.operator);
        assertEquals(ServiceClass.ORD, result.serviceClass);
        assertEquals(Integer.valueOf(60), result.usualDepartureMinuteOfDay);
        assertEquals("Note", result.notes);
        assertEquals(Collections.singletonList("routeA"), result.routeIds);
        assertEquals(1, result.linkedRouteCount);
        assertTrue(result.toExtrasMap().get(BusFormResult.KEY_ROUTE_IDS) instanceof List);
    }
}
