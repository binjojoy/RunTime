package com.titandev.runtime.tracking;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Pure-Java serialization/codec for persisted recovery snapshots.
 *
 * <p>The existing single-snapshot format is still readable so upgrades do not lose an
 * unfinished trip. New writes use a list keyed by {@code tripId}; malformed entries are
 * skipped and reported instead of crashing or touching unrelated route/trip rows.</p>
 */
public final class TrackingRecoveryCodec {

    private static final Gson GSON = new Gson();

    private TrackingRecoveryCodec() {
    }

    public static final class DecodeResult {
        @NonNull
        public final List<TrackingRecoveryStore.RecoveryState> states;
        public final boolean hadCorruptData;

        DecodeResult(
                @NonNull List<TrackingRecoveryStore.RecoveryState> states,
                boolean hadCorruptData) {
            this.states = Collections.unmodifiableList(new ArrayList<>(states));
            this.hadCorruptData = hadCorruptData;
        }
    }

    @NonNull
    public static String encode(@Nullable List<TrackingRecoveryStore.RecoveryState> states) {
        JsonArray array = new JsonArray();
        if (states != null) {
            for (TrackingRecoveryStore.RecoveryState state : states) {
                if (state == null || state.tripId <= 0L) {
                    continue;
                }
                try {
                    array.add(GSON.toJsonTree(state));
                } catch (RuntimeException ignored) {
                    // Skip an unserializable entry instead of failing all recovery state.
                }
            }
        }
        return GSON.toJson(array);
    }

    @NonNull
    public static DecodeResult decode(
            @Nullable String statesJson,
            @Nullable String legacyStateJson) {
        Map<Long, TrackingRecoveryStore.RecoveryState> byTrip = new LinkedHashMap<>();
        boolean corrupt = false;
        boolean hasNewPayload = statesJson != null && !statesJson.trim().isEmpty();
        if (hasNewPayload) {
            corrupt = decodeListPayload(statesJson, byTrip);
        } else if (legacyStateJson != null && !legacyStateJson.trim().isEmpty()) {
            corrupt = decodeSinglePayload(legacyStateJson, byTrip);
        }
        List<TrackingRecoveryStore.RecoveryState> result = new ArrayList<>(byTrip.values());
        Collections.sort(result, new Comparator<TrackingRecoveryStore.RecoveryState>() {
            @Override
            public int compare(
                    TrackingRecoveryStore.RecoveryState a,
                    TrackingRecoveryStore.RecoveryState b) {
                int byUpdated = Long.compare(b.updatedAtMillis, a.updatedAtMillis);
                if (byUpdated != 0) {
                    return byUpdated;
                }
                return Long.compare(b.tripId, a.tripId);
            }
        });
        return new DecodeResult(result, corrupt);
    }

    private static boolean decodeListPayload(
            @NonNull String json,
            @NonNull Map<Long, TrackingRecoveryStore.RecoveryState> out) {
        boolean corrupt = false;
        try {
            JsonElement root = JsonParser.parseString(json);
            if (root.isJsonArray()) {
                JsonArray array = root.getAsJsonArray();
                for (JsonElement element : array) {
                    if (element == null || !element.isJsonObject()) {
                        corrupt = true;
                        continue;
                    }
                    TrackingRecoveryStore.RecoveryState parsed;
                    try {
                        parsed = GSON.fromJson(element, TrackingRecoveryStore.RecoveryState.class);
                    } catch (RuntimeException ignored) {
                        corrupt = true;
                        continue;
                    }
                    if (!addParsed(parsed, out)) {
                        corrupt = true;
                    }
                }
            } else if (root.isJsonObject()) {
                // Tolerate a single state object written by an older build under the new key.
                TrackingRecoveryStore.RecoveryState parsed;
                try {
                    parsed = GSON.fromJson(root, TrackingRecoveryStore.RecoveryState.class);
                } catch (RuntimeException ignored) {
                    return true;
                }
                if (!addParsed(parsed, out)) {
                    corrupt = true;
                }
            } else {
                corrupt = true;
            }
        } catch (RuntimeException ignored) {
            corrupt = true;
        }
        return corrupt;
    }

    private static boolean decodeSinglePayload(
            @NonNull String json,
            @NonNull Map<Long, TrackingRecoveryStore.RecoveryState> out) {
        try {
            JsonElement root = JsonParser.parseString(json);
            if (!root.isJsonObject()) {
                return true;
            }
            TrackingRecoveryStore.RecoveryState parsed;
            try {
                parsed = GSON.fromJson(root, TrackingRecoveryStore.RecoveryState.class);
            } catch (RuntimeException ignored) {
                return true;
            }
            return !addParsed(parsed, out);
        } catch (RuntimeException ignored) {
            return true;
        }
    }

    private static boolean addParsed(
            @Nullable TrackingRecoveryStore.RecoveryState parsed,
            @NonNull Map<Long, TrackingRecoveryStore.RecoveryState> out) {
        if (parsed == null || parsed.tripId <= 0L) {
            return false;
        }
        TrackingRecoveryStore.RecoveryState existing = out.get(parsed.tripId);
        if (existing == null || parsed.updatedAtMillis >= existing.updatedAtMillis) {
            out.put(parsed.tripId, parsed);
        }
        return true;
    }

    /**
     * Best-effort JSON shape validation used by tests/tools to distinguish corrupt input.
     */
    public static boolean looksLikeSerializedState(@Nullable String json) {
        if (json == null || json.trim().isEmpty()) {
            return false;
        }
        try {
            JsonElement element = JsonParser.parseString(json);
            if (element.isJsonArray()) {
                return true;
            }
            if (element.isJsonObject()) {
                JsonObject object = element.getAsJsonObject();
                return object.has("tripId");
            }
            return false;
        } catch (RuntimeException ignored) {
            return false;
        }
    }
}
