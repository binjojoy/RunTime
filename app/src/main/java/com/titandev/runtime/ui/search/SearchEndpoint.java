package com.titandev.runtime.ui.search;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.titandev.runtime.data.local.entity.StopEntity;
import com.titandev.runtime.data.map.PlaceCandidate;
import com.titandev.runtime.data.seed.SavedRouteSeed;
import com.titandev.runtime.domain.ManualStopPlacement;
import com.titandev.runtime.domain.StopCodeRules;
import com.titandev.runtime.domain.StopCoordinatePolicy;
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

    @Nullable
    public final String coordinateStatus;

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
        this(id, label, secondaryLabel, stopCode, latitude, longitude, hasCoordinates,
                null, stopType, origin);
    }

    public SearchEndpoint(
            @NonNull String id,
            @NonNull String label,
            @NonNull String secondaryLabel,
            @Nullable String stopCode,
            double latitude,
            double longitude,
            boolean hasCoordinates,
            @Nullable String coordinateStatus,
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
        this.coordinateStatus = coordinateStatus;
        this.origin = origin != null ? origin : Origin.SAVED_STOP;
    }

    @NonNull
    public static SearchEndpoint fromStop(@NonNull StopEntity stop) {
        boolean valid = stop.hasCoordinates
                && ManualStopPlacement.isValidCoordinate(stop.latitude, stop.longitude);
        String status = StopCoordinatePolicy.normalizeStatus(
                stop.hasCoordinates, stop.latitude, stop.longitude, stop.coordinateStatus);
        boolean mapped = StopCoordinatePolicy.isUsableAnchor(
                valid, stop.latitude, stop.longitude, status);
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
                status,
                stop.stopType,
                Origin.SAVED_STOP);
    }

    @NonNull
    public static SearchEndpoint fromCatalogueStop(@NonNull SavedRouteSeed.Stop stop) {
        boolean valid = stop.latitude != null
                && stop.longitude != null
                && ManualStopPlacement.isValidCoordinate(stop.latitude, stop.longitude);
        double lat = stop.latitude != null ? stop.latitude : 0.0;
        double lon = stop.longitude != null ? stop.longitude : 0.0;
        String rawStatus = stop.coordinateStatus;
        if ((rawStatus == null || rawStatus.trim().isEmpty())
                && "resolved".equals(stop.resolution)) {
            rawStatus = StopCoordinatePolicy.STATUS_MAPPED_BUS_STOP;
        }
        String status = StopCoordinatePolicy.normalizeStatus(valid, lat, lon, rawStatus);
        boolean mapped = StopCoordinatePolicy.isUsableAnchor(valid, lat, lon, status);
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
                lat,
                lon,
                mapped,
                status,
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
        boolean valid = ManualStopPlacement.isValidCoordinate(
                candidate.latitude, candidate.longitude);
        boolean mapped = StopCoordinatePolicy.isUsableAnchor(
                valid, candidate.latitude, candidate.longitude, null);
        return new SearchEndpoint(
                candidate.placeId,
                label,
                secondary,
                candidate.suggestedStopCode,
                candidate.latitude,
                candidate.longitude,
                mapped,
                null,
                candidate.stopType,
                Origin.ONLINE_PLACE);
    }

    public boolean isValid() {
        return hasCoordinates
                && !label.isEmpty()
                && StopCoordinatePolicy.isUsableAnchor(
                        hasCoordinates, latitude, longitude, coordinateStatus);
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
