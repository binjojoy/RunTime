package com.titandev.runtime.ui.search;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.gson.Gson;
import com.titandev.runtime.domain.StopType;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Local JSON codec for recent searches persisted in {@code AppPreferences}.
 */
public final class RecentSearchCodec {

    private static final int VERSION = 1;

    private RecentSearchCodec() {
    }

    private static final class WireList {
        int version = VERSION;
        List<WireItem> items = new ArrayList<>();
    }

    private static final class WireItem {
        WireEndpoint source;
        WireEndpoint destination;
    }

    private static final class WireEndpoint {
        String id;
        String label;
        String secondaryLabel;
        String stopCode;
        double latitude;
        double longitude;
        boolean hasCoordinates;
        String coordinateStatus;
        String stopType;
        String origin;
    }

    @NonNull
    public static String encode(@Nullable List<RecentSearch> items) {
        WireList wire = new WireList();
        if (items != null) {
            for (RecentSearch item : SearchRecentHistory.sanitize(items)) {
                WireItem wireItem = new WireItem();
                wireItem.source = toWire(item.source);
                wireItem.destination = toWire(item.destination);
                wire.items.add(wireItem);
            }
        }
        return new Gson().toJson(wire);
    }

    @NonNull
    public static List<RecentSearch> decode(@Nullable String json) {
        if (json == null || json.trim().isEmpty()) {
            return Collections.emptyList();
        }
        final WireList wire;
        try {
            wire = new Gson().fromJson(json, WireList.class);
        } catch (RuntimeException ignored) {
            return Collections.emptyList();
        }
        if (wire == null || wire.items == null) {
            return Collections.emptyList();
        }
        List<RecentSearch> parsed = new ArrayList<>();
        for (WireItem item : wire.items) {
            if (item == null || item.source == null || item.destination == null) {
                continue;
            }
            SearchEndpoint source = fromWire(item.source);
            SearchEndpoint destination = fromWire(item.destination);
            if (source != null && destination != null) {
                parsed.add(new RecentSearch(source, destination));
            }
        }
        return SearchRecentHistory.sanitize(parsed);
    }

    @NonNull
    private static WireEndpoint toWire(@NonNull SearchEndpoint endpoint) {
        WireEndpoint wire = new WireEndpoint();
        wire.id = endpoint.id;
        wire.label = endpoint.label;
        wire.secondaryLabel = endpoint.secondaryLabel;
        wire.stopCode = endpoint.stopCode;
        wire.latitude = endpoint.latitude;
        wire.longitude = endpoint.longitude;
        wire.hasCoordinates = endpoint.hasCoordinates;
        wire.coordinateStatus = endpoint.coordinateStatus;
        wire.stopType = endpoint.stopType.name();
        wire.origin = endpoint.origin.name();
        return wire;
    }

    @Nullable
    private static SearchEndpoint fromWire(@Nullable WireEndpoint wire) {
        if (wire == null) {
            return null;
        }
        StopType stopType = StopType.PASSING_STOP;
        if (wire.stopType != null) {
            try {
                stopType = StopType.valueOf(wire.stopType);
            } catch (IllegalArgumentException ignored) {
                stopType = StopType.PASSING_STOP;
            }
        }
        SearchEndpoint.Origin origin = SearchEndpoint.Origin.SAVED_STOP;
        if (wire.origin != null) {
            try {
                origin = SearchEndpoint.Origin.valueOf(wire.origin);
            } catch (IllegalArgumentException ignored) {
                origin = SearchEndpoint.Origin.SAVED_STOP;
            }
        }
        return new SearchEndpoint(
                wire.id != null ? wire.id : "",
                wire.label != null ? wire.label : "",
                wire.secondaryLabel != null ? wire.secondaryLabel : "",
                wire.stopCode,
                wire.latitude,
                wire.longitude,
                wire.hasCoordinates,
                wire.coordinateStatus,
                stopType,
                origin);
    }

}
