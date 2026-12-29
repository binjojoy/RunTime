package com.titandev.runtime.ui.search;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.titandev.runtime.data.local.entity.StopEntity;
import com.titandev.runtime.data.map.PlaceCandidate;
import com.titandev.runtime.data.seed.SavedRouteSeed;
import com.titandev.runtime.domain.ManualStopPlacement;
import com.titandev.runtime.domain.StopCodeRules;
import com.titandev.runtime.domain.StopType;

import java.io.Serializable;
import java.util.Locale;

/**
 * A chosen source/destination endpoint for the Search flow.
 *
 * <p>The selected object keeps the real identity, display label and coordinates supplied by
 * the local saved stop, the bundled offline route catalogue or the online place provider.
 * Coordinates are never derived from typed text.</p>
 */
public final class SearchEndpoint implements Serializable {

    private static final long serialVersionUID = 1L;

    public enum Origin {
        SAVED_STOP,
        LOCAL_CATALOGUE,
        ONLINE_PLACE
    }

    @NonNull
    public final String id;

    @NonNull
    public final String label;

    @NonNull
    public final String secondaryLabel;

    @Nullable
    public final String stopCode;

    public final double latitude;

    public final double longitude;

    public final boolean hasCoordinates;

    @NonNull
    public final StopType stopType;

    @NonNull
    public final Origin origin;

    public SearchEndpoint(
            @NonNull String id,
            @NonNull String label,
            @NonNull String secondaryLabel,
            @Nullable String stopCode,
            double latitude,
            double longitude,
            boolean hasCoordinates,
            @NonNull StopType stopType,
            @NonNull Origin origin) {
        this.id = safe(id);
        this.label = safe(label).trim();
        this.secondaryLabel = safe(secondaryLabel).trim();
        this.stopType = stopType != null ? stopType : StopType.PASSING_STOP;
        this.stopCode = StopCodeRules.normalizeCode(stopCode, this.stopType);
        this.latitude = latitude;
        this.longitude = longitude;
        this.hasCoordinates = hasCoordinates;
        this.origin = origin != null ? origin : Origin.SAVED_STOP;
    }

    @NonNull
    public static SearchEndpoint fromStop(@NonNull StopEntity stop) {
        boolean mapped = stop.hasCoordinates
                && ManualStopPlacement.isValidCoordinate(stop.latitude, stop.longitude);
        String code = StopCodeRules.normalizeCode(stop.stopCode, stop.stopType);
        String hint = code != null && !code.isEmpty() ? "Saved stop \u00b7 " + code : "Saved stop";
        return new SearchEndpoint(
                stop.stopId,
                stop.stopName,
                hint,
                code,
                stop.latitude,
                stop.longitude,
                mapped,
                stop.stopType,
                Origin.SAVED_STOP);
    }

    @NonNull
    public static SearchEndpoint fromCatalogueStop(@NonNull SavedRouteSeed.Stop stop) {
        boolean mapped = stop.latitude != null
                && stop.longitude != null
                && ManualStopPlacement.isValidCoordinate(stop.latitude, stop.longitude);
        StopType type = StopType.PASSING_STOP;
        if (stop.stopType != null) {
            try {
                type = StopType.valueOf(stop.stopType);
            } catch (IllegalArgumentException ignored) {
                type = StopType.PASSING_STOP;
            }
        }
        String name = stop.name != null ? stop.name.trim() : "";
        String id = stop.stopId != null && !stop.stopId.trim().isEmpty()
                ? stop.stopId.trim()
                : "catalogue:" + name.toLowerCase(Locale.ROOT);
        return new SearchEndpoint(
                id,
                name,
                "Local route catalogue",
                null,
                stop.latitude != null ? stop.latitude : 0.0,
                stop.longitude != null ? stop.longitude : 0.0,
                mapped,
                type,
                Origin.LOCAL_CATALOGUE);
    }

    @NonNull
    public static SearchEndpoint fromPlaceCandidate(@NonNull PlaceCandidate candidate) {
        String label = candidate.shortName != null && !candidate.shortName.trim().isEmpty()
                ? candidate.shortName.trim()
                : candidate.displayName.trim();
        String secondary = candidate.displayName.trim();
        if (secondary.equalsIgnoreCase(label)) {
            secondary = "Online place";
        }
        boolean mapped = ManualStopPlacement.isValidCoordinate(
                candidate.latitude, candidate.longitude);
        return new SearchEndpoint(
                candidate.placeId,
                label,
                secondary,
                candidate.suggestedStopCode,
                candidate.latitude,
                candidate.longitude,
                mapped,
                candidate.stopType,
                Origin.ONLINE_PLACE);
    }

    public boolean isValid() {
        return hasCoordinates
                && !label.isEmpty()
                && ManualStopPlacement.isValidCoordinate(latitude, longitude);
    }

    /**
     * True when both endpoints refer to the same stop. Matches by stable identity, normalised
     * label or (for mapped candidates) effectively identical coordinates.
     */
    public boolean samePlaceAs(@Nullable SearchEndpoint other) {
        if (other == null) {
            return false;
        }
        if (!id.isEmpty() && id.equalsIgnoreCase(other.id)) {
            return true;
        }
        if (!label.isEmpty() && normalize(label).equals(normalize(other.label))) {
            return true;
        }
        return isValid() && other.isValid()
                && Math.abs(latitude - other.latitude) < 0.00001
                && Math.abs(longitude - other.longitude) < 0.00001;
    }

    public boolean matchesQuery(@NonNull String query) {
        String normalized = normalize(query);
        if (normalized.isEmpty()) {
            return false;
        }
        return normalize(label).contains(normalized)
                || (stopCode != null && normalize(stopCode).contains(normalized));
    }

    @NonNull
    static String normalize(@Nullable String value) {
        return value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
    }

    @NonNull
    private static String safe(@Nullable String value) {
        return value == null ? "" : value;
    }
}
