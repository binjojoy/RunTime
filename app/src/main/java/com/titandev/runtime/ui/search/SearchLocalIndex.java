package com.titandev.runtime.ui.search;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.titandev.runtime.data.local.entity.StopEntity;
import com.titandev.runtime.data.seed.SavedRouteSeed;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Local-only stop suggestion index built from Room saved stops and the bundled opt-in offline
 * route catalogue. It never seeds or mutates Room, and only mapped stops with real coordinates
 * become selectable endpoints.
 */
public final class SearchLocalIndex {

    private static final int MAX_SUGGESTIONS = 8;

    private final List<SearchEndpoint> endpoints;

    public SearchLocalIndex(
            @Nullable List<StopEntity> savedStops,
            @Nullable SavedRouteSeed.Document catalogue) {
        List<SearchEndpoint> collected = new ArrayList<>();
        Set<String> keys = new HashSet<>();
        if (savedStops != null) {
            for (StopEntity stop : savedStops) {
                if (stop == null) {
                    continue;
                }
                SearchEndpoint endpoint = SearchEndpoint.fromStop(stop);
                if (!endpoint.isValid()) {
                    continue;
                }
                String key = dedupeKey(endpoint);
                if (keys.add(key)) {
                    collected.add(endpoint);
                }
            }
        }
        if (catalogue != null && catalogue.routes != null) {
            for (SavedRouteSeed.Route route : catalogue.routes) {
                if (route == null || route.stops == null) {
                    continue;
                }
                for (SavedRouteSeed.Stop stop : route.stops) {
                    if (stop == null) {
                        continue;
                    }
                    SearchEndpoint endpoint = SearchEndpoint.fromCatalogueStop(stop);
                    if (!endpoint.isValid()) {
                        continue;
                    }
                    String key = dedupeKey(endpoint);
                    String nameKey = SearchEndpoint.normalize(endpoint.label);
                    if (!keys.contains(key) && !containsSavedName(collected, nameKey)) {
                        keys.add(key);
                        collected.add(endpoint);
                    }
                }
            }
        }
        this.endpoints = Collections.unmodifiableList(collected);
    }

    private static boolean containsSavedName(
            List<SearchEndpoint> collected, String nameKey) {
        for (SearchEndpoint existing : collected) {
            if (existing.origin == SearchEndpoint.Origin.SAVED_STOP
                    && SearchEndpoint.normalize(existing.label).equals(nameKey)) {
                return true;
            }
        }
        return false;
    }

    @NonNull
    private static String dedupeKey(@NonNull SearchEndpoint endpoint) {
        return SearchEndpoint.normalize(endpoint.label)
                + "|" + Math.round(endpoint.latitude * 10000.0)
                + "|" + Math.round(endpoint.longitude * 10000.0);
    }

    @NonNull
    public List<SearchEndpoint> all() {
        return endpoints;
    }

    @NonNull
    public List<SearchEndpoint> search(@Nullable String query) {
        return search(query, MAX_SUGGESTIONS);
    }

    @NonNull
    public List<SearchEndpoint> search(@Nullable String query, int limit) {
        String normalized = SearchEndpoint.normalize(query);
        if (normalized.isEmpty() || limit <= 0) {
            return Collections.emptyList();
        }
        List<SearchEndpoint> matches = new ArrayList<>();
        for (SearchEndpoint endpoint : endpoints) {
            if (endpoint.matchesQuery(normalized)) {
                matches.add(endpoint);
            }
        }
        matches.sort(new Comparator<SearchEndpoint>() {
            @Override
            public int compare(SearchEndpoint first, SearchEndpoint second) {
                int firstRank = rank(first, normalized);
                int secondRank = rank(second, normalized);
                if (firstRank != secondRank) {
                    return Integer.compare(firstRank, secondRank);
                }
                int originCompare = Integer.compare(
                        originRank(first.origin), originRank(second.origin));
                if (originCompare != 0) {
                    return originCompare;
                }
                return first.label.compareToIgnoreCase(second.label);
            }
        });
        if (matches.size() > limit) {
            return new ArrayList<>(matches.subList(0, limit));
        }
        return matches;
    }

    public int matchCount(@Nullable String query) {
        String normalized = SearchEndpoint.normalize(query);
        if (normalized.isEmpty()) {
            return 0;
        }
        int count = 0;
        for (SearchEndpoint endpoint : endpoints) {
            if (endpoint.matchesQuery(normalized)) {
                count++;
            }
        }
        return count;
    }

    private static int rank(@NonNull SearchEndpoint endpoint, @NonNull String query) {
        String label = endpoint.label.toLowerCase(Locale.ROOT);
        if (label.startsWith(query)) {
            return 0;
        }
        if (endpoint.stopCode != null
                && endpoint.stopCode.toLowerCase(Locale.ROOT).startsWith(query)) {
            return 1;
        }
        return 2;
    }

    private static int originRank(@NonNull SearchEndpoint.Origin origin) {
        if (origin == SearchEndpoint.Origin.SAVED_STOP) {
            return 0;
        }
        if (origin == SearchEndpoint.Origin.LOCAL_CATALOGUE) {
            return 1;
        }
        return 2;
    }
}
