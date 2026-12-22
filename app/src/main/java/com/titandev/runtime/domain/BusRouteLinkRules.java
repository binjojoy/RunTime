package com.titandev.runtime.domain;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Pure-Java rules for syncing the existing many-to-many {@code bus_routes} links.
 * A bus may stay linked to multiple routes; duplicate links collapse to one entry and
 * removing one route link never affects the bus's other route links.
 */
public final class BusRouteLinkRules {

    private BusRouteLinkRules() {
    }

    public static final class LinkDiff {
        public final List<String> toAdd;
        public final List<String> toRemove;

        public LinkDiff(@NonNull List<String> toAdd, @NonNull List<String> toRemove) {
            this.toAdd = toAdd;
            this.toRemove = toRemove;
        }
    }

    /**
     * Trims, removes blank values and deduplicates route IDs while preserving first-seen order.
     */
    @NonNull
    public static List<String> normalizeRouteIds(@Nullable Iterable<String> routeIds) {
        List<String> normalized = new ArrayList<>();
        if (routeIds == null) {
            return normalized;
        }
        Set<String> seen = new LinkedHashSet<>();
        for (String routeId : routeIds) {
            if (routeId == null) {
                continue;
            }
            String trimmed = routeId.trim();
            if (!trimmed.isEmpty() && seen.add(trimmed)) {
                normalized.add(trimmed);
            }
        }
        return normalized;
    }

    @NonNull
    public static LinkDiff diff(@Nullable Iterable<String> currentRouteIds,
                                @Nullable Iterable<String> desiredRouteIds) {
        List<String> current = normalizeRouteIds(currentRouteIds);
        List<String> desired = normalizeRouteIds(desiredRouteIds);
        Set<String> currentSet = new LinkedHashSet<>(current);
        Set<String> desiredSet = new LinkedHashSet<>(desired);

        List<String> toAdd = new ArrayList<>();
        for (String routeId : desired) {
            if (!currentSet.contains(routeId)) {
                toAdd.add(routeId);
            }
        }
        List<String> toRemove = new ArrayList<>();
        for (String routeId : current) {
            if (!desiredSet.contains(routeId)) {
                toRemove.add(routeId);
            }
        }
        return new LinkDiff(toAdd, toRemove);
    }
}
