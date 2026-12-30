package com.titandev.runtime.ui.bus;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.titandev.runtime.data.local.entity.BusEntity;
import com.titandev.runtime.domain.Operator;
import com.titandev.runtime.domain.ServiceClass;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Shared pure-Java result contract for the Add/Edit Bus screen. Extras are expressed as a plain
 * map so the helper stays unit-testable without Android framework classes; {@link BusFormContract}
 * copies the map to/from {@code Intent} extras.
 */
public final class BusFormResult {

    public static final String KEY_SAVED = "saved";
    public static final String KEY_DELETED = "deleted";
    public static final String KEY_BUS_ID = "bus_id";
    public static final String KEY_DISPLAY_NAME = "display_name";
    public static final String KEY_FLEET = "fleet_or_reg";
    public static final String KEY_OPERATOR = "operator";
    public static final String KEY_SERVICE_CLASS = "service_class";
    public static final String KEY_DEPARTURE_MINUTE = "departure_minute";
    public static final String KEY_NOTES = "notes";
    public static final String KEY_ROUTE_IDS = "route_ids";
    public static final String KEY_LINKED_ROUTE_COUNT = "linked_route_count";

    public final boolean saved;
    public final boolean deleted;
    public final long busId;
    @Nullable
    public final String displayName;
    @Nullable
    public final String fleetOrRegNumber;
    @NonNull
    public final Operator operator;
    @NonNull
    public final ServiceClass serviceClass;
    @Nullable
    public final Integer usualDepartureMinuteOfDay;
    @Nullable
    public final String notes;
    @NonNull
    public final List<String> routeIds;
    public final int linkedRouteCount;

    public BusFormResult(boolean saved,
                         boolean deleted,
                         long busId,
                         @Nullable String displayName,
                         @Nullable String fleetOrRegNumber,
                         @NonNull Operator operator,
                         @NonNull ServiceClass serviceClass,
                         @Nullable Integer usualDepartureMinuteOfDay,
                         @Nullable String notes,
                         @Nullable List<String> routeIds,
                         int linkedRouteCount) {
        this.saved = saved;
        this.deleted = deleted;
        this.busId = busId;
        this.displayName = displayName;
        this.fleetOrRegNumber = fleetOrRegNumber;
        this.operator = operator;
        this.serviceClass = serviceClass;
        this.usualDepartureMinuteOfDay = usualDepartureMinuteOfDay;
        this.notes = notes;
        List<String> normalized = new ArrayList<>();
        if (routeIds != null) {
            for (String routeId : routeIds) {
                if (routeId != null && !routeId.trim().isEmpty()) {
                    String trimmed = routeId.trim();
                    if (!normalized.contains(trimmed)) {
                        normalized.add(trimmed);
                    }
                }
            }
        }
        this.routeIds = Collections.unmodifiableList(normalized);
        this.linkedRouteCount = Math.max(0, linkedRouteCount);
    }

    @NonNull
    public static BusFormResult forBus(@NonNull BusEntity bus,
                                       long busId,
                                       @Nullable List<String> routeIds,
                                       int linkedRouteCount,
                                       boolean saved) {
        return new BusFormResult(
                saved,
                false,
                busId,
                bus.displayName,
                bus.fleetOrRegNumber,
                bus.operator != null ? bus.operator : Operator.KSRTC,
                bus.serviceClass != null ? bus.serviceClass : ServiceClass.ORD,
                bus.usualDepartureMinuteOfDay,
                bus.notes,
                routeIds,
                linkedRouteCount);
    }

    @NonNull
    public static BusFormResult deleted(long busId) {
        return new BusFormResult(
                false,
                true,
                busId,
                null,
                null,
                Operator.KSRTC,
                ServiceClass.ORD,
                null,
                null,
                Collections.emptyList(),
                0);
    }

    @NonNull
    public static BusFormResult forDraft(@NonNull String displayName,
                                         @Nullable String fleetOrRegNumber,
                                         @NonNull Operator operator,
                                         @NonNull ServiceClass serviceClass,
                                         @Nullable Integer usualDepartureMinuteOfDay,
                                         @Nullable String notes,
                                         @Nullable List<String> routeIds,
                                         int linkedRouteCount) {
        return new BusFormResult(
                true,
                false,
                0L,
                displayName,
                fleetOrRegNumber,
                operator,
                serviceClass,
                usualDepartureMinuteOfDay,
                notes,
                routeIds,
                linkedRouteCount);
    }

    @NonNull
    public Map<String, Object> toExtrasMap() {
        Map<String, Object> extras = new LinkedHashMap<>();
        extras.put(KEY_SAVED, saved);
        extras.put(KEY_DELETED, deleted);
        extras.put(KEY_BUS_ID, busId);
        if (displayName != null) {
            extras.put(KEY_DISPLAY_NAME, displayName);
        }
        if (fleetOrRegNumber != null) {
            extras.put(KEY_FLEET, fleetOrRegNumber);
        }
        extras.put(KEY_OPERATOR, operator.name());
        extras.put(KEY_SERVICE_CLASS, serviceClass.name());
        extras.put(KEY_DEPARTURE_MINUTE,
                usualDepartureMinuteOfDay != null ? usualDepartureMinuteOfDay : -1);
        if (notes != null) {
            extras.put(KEY_NOTES, notes);
        }
        extras.put(KEY_ROUTE_IDS, new ArrayList<>(routeIds));
        extras.put(KEY_LINKED_ROUTE_COUNT, linkedRouteCount);
        return extras;
    }

    @NonNull
    public static BusFormResult fromExtrasMap(@Nullable Map<String, Object> extras) {
        Map<String, Object> safe = extras != null ? extras : Collections.emptyMap();
        boolean saved = asBoolean(safe.get(KEY_SAVED), true);
        boolean deleted = asBoolean(safe.get(KEY_DELETED), false);
        long busId = asLong(safe.get(KEY_BUS_ID), 0L);
        String displayName = asString(safe.get(KEY_DISPLAY_NAME));
        String fleet = asString(safe.get(KEY_FLEET));
        Operator operator = BusFormHelper.operatorFromName(
                asString(safe.get(KEY_OPERATOR)), Operator.KSRTC);
        ServiceClass serviceClass = BusFormHelper.serviceClassFromName(
                asString(safe.get(KEY_SERVICE_CLASS)), ServiceClass.ORD);
        int departureValue = asInt(safe.get(KEY_DEPARTURE_MINUTE), -1);
        Integer departureMinute = (departureValue >= 0 && departureValue < 24 * 60)
                ? departureValue : null;
        String notes = asString(safe.get(KEY_NOTES));
        List<String> routeIds = asStringList(safe.get(KEY_ROUTE_IDS));
        int linkedCount = Math.max(0, asInt(safe.get(KEY_LINKED_ROUTE_COUNT), routeIds.size()));
        return new BusFormResult(
                saved,
                deleted,
                busId,
                displayName,
                fleet,
                operator,
                serviceClass,
                departureMinute,
                notes,
                routeIds,
                linkedCount);
    }

    private static boolean asBoolean(@Nullable Object value, boolean fallback) {
        if (value instanceof Boolean) {
            return (Boolean) value;
        }
        return fallback;
    }

    private static long asLong(@Nullable Object value, long fallback) {
        if (value instanceof Number) {
            return ((Number) value).longValue();
        }
        return fallback;
    }

    private static int asInt(@Nullable Object value, int fallback) {
        if (value instanceof Number) {
            return ((Number) value).intValue();
        }
        return fallback;
    }

    @Nullable
    private static String asString(@Nullable Object value) {
        return value instanceof String ? (String) value : null;
    }

    @NonNull
    private static List<String> asStringList(@Nullable Object value) {
        List<String> result = new ArrayList<>();
        if (value instanceof Collection) {
            for (Object item : (Collection<?>) value) {
                if (item instanceof String && !((String) item).trim().isEmpty()) {
                    result.add(((String) item).trim());
                }
            }
        }
        return result;
    }
}
