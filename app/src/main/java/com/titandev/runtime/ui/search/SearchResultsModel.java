package com.titandev.runtime.ui.search;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.titandev.runtime.data.local.entity.BusEntity;
import com.titandev.runtime.data.local.entity.BusRouteEntity;
import com.titandev.runtime.data.local.entity.RouteEntity;
import com.titandev.runtime.data.local.entity.RouteStopEntity;
import com.titandev.runtime.data.local.entity.StopEntity;
import com.titandev.runtime.data.local.entity.TripEntity;
import com.titandev.runtime.domain.Operator;
import com.titandev.runtime.domain.ScheduleEvidence;
import com.titandev.runtime.domain.ServiceClass;
import com.titandev.runtime.domain.ServiceClassProfile;
import com.titandev.runtime.ui.routes.RouteScheduleFormatter;

import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Pure-Java presentation/query engine for UI-06 "Available buses".
 *
 * <p>All results come from locally saved routes, linked buses and real schedule evidence. No
 * schedule is invented: a time is shown only when the bus has a user-entered usual departure or
 * enough valid completed local journeys for {@link ScheduleEvidence} to learn a pattern.</p>
 */
public final class SearchResultsModel {

    public static final int MINUTES_PER_DAY = 24 * 60;

    public enum EvidenceKind {
        USUAL,
        LEARNED,
        UNRECORDED
    }

    public enum State {
        LOADING,
        CONTENT,
        NO_SAVED_BUSES,
        NO_ROUTE_MATCH,
        FILTERED_EMPTY,
        ERROR
    }

    public enum EditCode {
        OK,
        BLANK,
        AMBIGUOUS,
        UNRESOLVED
    }

    private SearchResultsModel() {
    }

    // ---------------------------------------------------------------------------------------
    // Filter state
    // ---------------------------------------------------------------------------------------

    public static final class FilterState {
        @NonNull
        public final Set<String> routeIds = new LinkedHashSet<>();

        @NonNull
        public final Set<Operator> operators = new LinkedHashSet<>();

        @NonNull
        public final Set<ServiceClass> serviceClasses = new LinkedHashSet<>();

        @NonNull
        public final Set<Long> busIds = new LinkedHashSet<>();

        @NonNull
        public final Set<EvidenceKind> evidenceKinds = new LinkedHashSet<>();

        public boolean isEmpty() {
            return routeIds.isEmpty() && operators.isEmpty() && serviceClasses.isEmpty()
                    && busIds.isEmpty() && evidenceKinds.isEmpty();
        }

        public int activeCount() {
            return routeIds.size() + operators.size() + serviceClasses.size()
                    + busIds.size() + evidenceKinds.size();
        }

        public void clear() {
            routeIds.clear();
            operators.clear();
            serviceClasses.clear();
            busIds.clear();
            evidenceKinds.clear();
        }

        /**
         * Drops filter selections that no longer exist in the current local options.
         * Returns true when anything was removed.
         */
        public boolean prune(@NonNull FilterOptions options) {
            Set<String> validRoutes = new HashSet<>();
            for (RouteRef route : options.routes) {
                validRoutes.add(route.routeId);
            }
            Set<Operator> validOperators = new HashSet<>(options.operators);
            Set<ServiceClass> validClasses = new HashSet<>(options.serviceClasses);
            Set<Long> validBuses = new HashSet<>();
            for (ResultItem bus : options.buses) {
                validBuses.add(bus.busId);
            }
            Set<EvidenceKind> validEvidence = new HashSet<>(options.evidenceKinds);
            boolean changed = routeIds.retainAll(validRoutes);
            changed |= operators.retainAll(validOperators);
            changed |= serviceClasses.retainAll(validClasses);
            changed |= busIds.retainAll(validBuses);
            changed |= evidenceKinds.retainAll(validEvidence);
            return changed;
        }

        boolean matches(@NonNull ResultItem item) {
            if (!routeIds.isEmpty() && !routeIds.contains(item.routeId)) {
                return false;
            }
            if (!operators.isEmpty() && !operators.contains(item.operator)) {
                return false;
            }
            if (!serviceClasses.isEmpty() && !serviceClasses.contains(item.serviceClass)) {
                return false;
            }
            if (!busIds.isEmpty() && !busIds.contains(item.busId)) {
                return false;
            }
            return evidenceKinds.isEmpty() || evidenceKinds.contains(item.evidenceKind);
        }
    }

    // ---------------------------------------------------------------------------------------
    // Result data
    // ---------------------------------------------------------------------------------------

    public static final class RouteRef {
        @NonNull
        public final String routeId;
        @NonNull
        public final String label;

        RouteRef(@NonNull String routeId, @NonNull String label) {
            this.routeId = routeId;
            this.label = label;
        }
    }

    public static final class ResultItem {
        @NonNull
        public final String routeId;
        @NonNull
        public final String routeLabel;
        @NonNull
        public final BusEntity bus;
        public final long busId;
        @NonNull
        public final String busLabel;
        @NonNull
        public final Operator operator;
        @NonNull
        public final ServiceClass serviceClass;
        @NonNull
        public final EvidenceKind evidenceKind;
        @NonNull
        public final String timeLabel;
        @NonNull
        public final String evidenceText;
        @Nullable
        public final Integer usualMinuteOfDay;
        @Nullable
        public final Integer learnedMinuteOfDay;
        public final int evidenceTripCount;
        public final int sortMinuteOfDay;
        @NonNull
        public final ScheduleEvidence.BusScheduleState scheduleState;

        ResultItem(@NonNull String routeId,
                   @NonNull String routeLabel,
                   @NonNull BusEntity bus,
                   @NonNull String busLabel,
                   @NonNull Operator operator,
                   @NonNull ServiceClass serviceClass,
                   @NonNull EvidenceKind evidenceKind,
                   @NonNull String timeLabel,
                   @NonNull String evidenceText,
                   @Nullable Integer usualMinuteOfDay,
                   @Nullable Integer learnedMinuteOfDay,
                   int evidenceTripCount,
                   int sortMinuteOfDay,
                   @NonNull ScheduleEvidence.BusScheduleState scheduleState) {
            this.routeId = routeId;
            this.routeLabel = routeLabel;
            this.bus = bus;
            this.busId = bus.busId;
            this.busLabel = busLabel;
            this.operator = operator;
            this.serviceClass = serviceClass;
            this.evidenceKind = evidenceKind;
            this.timeLabel = timeLabel;
            this.evidenceText = evidenceText;
            this.usualMinuteOfDay = usualMinuteOfDay;
            this.learnedMinuteOfDay = learnedMinuteOfDay;
            this.evidenceTripCount = evidenceTripCount;
            this.sortMinuteOfDay = sortMinuteOfDay;
            this.scheduleState = scheduleState;
        }

        public boolean hasTimeEvidence() {
            return sortMinuteOfDay >= 0 && !timeLabel.isEmpty();
        }

        @NonNull
        public String operatorLabel() {
            return SearchResultsModel.operatorLabel(operator);
        }

        @NonNull
        public String serviceClassLabel() {
            return SearchResultsModel.serviceClassLabel(serviceClass);
        }

        /**
         * Secondary operator + route association line shown on each result card.
         */
        @NonNull
        public String metaText() {
            return operatorLabel() + " \u00b7 " + routeLabel;
        }
    }

    public static final class FilterOptions {
        @NonNull
        public final List<RouteRef> routes;
        @NonNull
        public final List<Operator> operators;
        @NonNull
        public final List<ServiceClass> serviceClasses;
        @NonNull
        public final List<ResultItem> buses;
        @NonNull
        public final List<EvidenceKind> evidenceKinds;

        FilterOptions(@NonNull List<RouteRef> routes,
                      @NonNull List<Operator> operators,
                      @NonNull List<ServiceClass> serviceClasses,
                      @NonNull List<ResultItem> buses,
                      @NonNull List<EvidenceKind> evidenceKinds) {
            this.routes = Collections.unmodifiableList(new ArrayList<>(routes));
            this.operators = Collections.unmodifiableList(new ArrayList<>(operators));
            this.serviceClasses = Collections.unmodifiableList(new ArrayList<>(serviceClasses));
            this.buses = Collections.unmodifiableList(new ArrayList<>(buses));
            this.evidenceKinds = Collections.unmodifiableList(new ArrayList<>(evidenceKinds));
        }

        public boolean isEmpty() {
            return routes.isEmpty() && operators.isEmpty() && serviceClasses.isEmpty()
                    && buses.isEmpty() && evidenceKinds.isEmpty();
        }

        @NonNull
        public String signature() {
            StringBuilder builder = new StringBuilder();
            for (RouteRef route : routes) {
                builder.append("r:").append(route.routeId).append('\u0001');
            }
            for (Operator operator : operators) {
                builder.append("o:").append(operator.name()).append('\u0001');
            }
            for (ServiceClass serviceClass : serviceClasses) {
                builder.append("s:").append(serviceClass.name()).append('\u0001');
            }
            for (ResultItem bus : buses) {
                builder.append("b:").append(bus.busId).append(':').append(bus.busLabel)
                        .append('\u0001');
            }
            for (EvidenceKind kind : evidenceKinds) {
                builder.append("e:").append(kind.name()).append('\u0001');
            }
            return builder.toString();
        }
    }

    public static final class Evaluation {
        @NonNull
        public final State state;
        @NonNull
        public final List<RouteRef> matchedRoutes;
        @NonNull
        public final List<ResultItem> allItems;
        @NonNull
        public final List<ResultItem> filteredItems;
        @Nullable
        public final ResultItem primary;
        @NonNull
        public final List<ResultItem> otherItems;
        public final boolean primaryFeatured;
        @NonNull
        public final FilterOptions options;

        Evaluation(@NonNull State state,
                   @NonNull List<RouteRef> matchedRoutes,
                   @NonNull List<ResultItem> allItems,
                   @NonNull List<ResultItem> filteredItems,
                   @Nullable ResultItem primary,
                   @NonNull List<ResultItem> otherItems,
                   boolean primaryFeatured,
                   @NonNull FilterOptions options) {
            this.state = state;
            this.matchedRoutes = Collections.unmodifiableList(new ArrayList<>(matchedRoutes));
            this.allItems = Collections.unmodifiableList(new ArrayList<>(allItems));
            this.filteredItems = Collections.unmodifiableList(new ArrayList<>(filteredItems));
            this.primary = primary;
            this.otherItems = Collections.unmodifiableList(new ArrayList<>(otherItems));
            this.primaryFeatured = primaryFeatured;
            this.options = options;
        }

        public int filteredCount() {
            return filteredItems.size();
        }

        public boolean hasTrackableSelection() {
            return !allItems.isEmpty();
        }

        @Nullable
        public String trackableRouteId() {
            return allItems.isEmpty() ? null : allItems.get(0).routeId;
        }
    }

    public static final class EditResolution {
        @NonNull
        public final EditCode code;
        @Nullable
        public final SearchEndpoint endpoint;

        EditResolution(@NonNull EditCode code, @Nullable SearchEndpoint endpoint) {
            this.code = code;
            this.endpoint = endpoint;
        }

        public boolean isOk() {
            return code == EditCode.OK && endpoint != null;
        }
    }

    // ---------------------------------------------------------------------------------------
    // Evaluation
    // ---------------------------------------------------------------------------------------

    @NonNull
    public static List<ScheduleEvidence.TripObservation> buildObservations(
            @Nullable List<TripEntity> trips) {
        List<ScheduleEvidence.TripObservation> observations = new ArrayList<>();
        if (trips == null) {
            return observations;
        }
        for (TripEntity trip : trips) {
            if (trip == null) {
                continue;
            }
            observations.add(new ScheduleEvidence.TripObservation(
                    trip.routeId,
                    trip.busId,
                    trip.serviceClass,
                    trip.journeyStatus,
                    trip.getEffectiveOutcome(),
                    trip.observedOriginDepartureMillis,
                    trip.actualCompletionMillis,
                    trip.isManualEntry,
                    trip.isSyntheticDebugData));
        }
        return observations;
    }

    @NonNull
    public static Evaluation evaluate(
            @NonNull SearchLocalData data,
            @Nullable SearchEndpoint source,
            @Nullable SearchEndpoint destination,
            @NonNull FilterState filters,
            int nowMinuteOfDay,
            @NonNull ZoneId zoneId,
            boolean loading,
            boolean error) {
        return evaluate(data, buildObservations(data.trips), source, destination, filters,
                nowMinuteOfDay, zoneId, loading, error);
    }

    @NonNull
    public static Evaluation evaluate(
            @NonNull SearchLocalData data,
            @Nullable List<ScheduleEvidence.TripObservation> observations,
            @Nullable SearchEndpoint source,
            @Nullable SearchEndpoint destination,
            @NonNull FilterState filters,
            int nowMinuteOfDay,
            @NonNull ZoneId zoneId,
            boolean loading,
            boolean error) {
        FilterState safeFilters = filters != null ? filters : new FilterState();
        if (loading || error) {
            FilterOptions emptyOptions = new FilterOptions(
                    Collections.emptyList(), Collections.emptyList(), Collections.emptyList(),
                    Collections.emptyList(), Collections.emptyList());
            return new Evaluation(
                    loading ? State.LOADING : State.ERROR,
                    Collections.emptyList(), Collections.emptyList(), Collections.emptyList(),
                    null, Collections.emptyList(), false, emptyOptions);
        }

        List<RouteRef> matchedRoutes = new ArrayList<>();
        Map<String, List<RouteStopEntity>> stopsByRoute = groupRouteStops(data);
        List<String> routeIds = new ArrayList<>(stopsByRoute.keySet());
        routeIds.sort(Comparator.naturalOrder());
        if (source != null && destination != null) {
            for (String routeId : routeIds) {
                List<RouteStopEntity> ordered = stopsByRoute.get(routeId);
                if (ordered == null) {
                    continue;
                }
                ordered.sort((first, second) -> {
                    int seq = Integer.compare(first.sequenceOrder, second.sequenceOrder);
                    if (seq != 0) {
                        return seq;
                    }
                    return first.stopId.compareTo(second.stopId);
                });
                int sourceIndex = SearchBusLookup.findStopIndex(data, ordered, source);
                int destinationIndex = SearchBusLookup.findStopIndex(data, ordered, destination);
                if (sourceIndex < 0 || destinationIndex < 0 || sourceIndex >= destinationIndex) {
                    continue;
                }
                RouteEntity route = data.routesById.get(routeId);
                String label = route != null
                        ? RouteScheduleFormatter.routeLabel(
                                route,
                                data.stopsById.get(route.originStopId),
                                data.stopsById.get(route.destinationStopId))
                        : routeId;
                matchedRoutes.add(new RouteRef(routeId, label));
            }
            matchedRoutes.sort(Comparator
                    .comparing((RouteRef ref) -> ref.label.toLowerCase(Locale.ROOT))
                    .thenComparing(ref -> ref.routeId));
        }

        List<ResultItem> allItems = buildResultItems(data, matchedRoutes, observations, zoneId);
        FilterOptions options = buildFilterOptions(matchedRoutes, allItems);

        if (matchedRoutes.isEmpty()) {
            return new Evaluation(State.NO_ROUTE_MATCH, matchedRoutes, allItems,
                    Collections.emptyList(), null, Collections.emptyList(), false, options);
        }
        if (allItems.isEmpty()) {
            return new Evaluation(State.NO_SAVED_BUSES, matchedRoutes, allItems,
                    Collections.emptyList(), null, Collections.emptyList(), false, options);
        }

        List<ResultItem> filtered = new ArrayList<>();
        for (ResultItem item : allItems) {
            if (safeFilters.matches(item)) {
                filtered.add(item);
            }
        }
        if (filtered.isEmpty()) {
            return new Evaluation(State.FILTERED_EMPTY, matchedRoutes, allItems, filtered,
                    null, Collections.emptyList(), false, options);
        }

        final int normalizedNow = normalizeMinute(nowMinuteOfDay);
        filtered.sort((first, second) -> compareItems(first, second, normalizedNow));
        ResultItem primary = filtered.get(0);
        List<ResultItem> otherItems = new ArrayList<>();
        for (int i = 1; i < filtered.size(); i++) {
            otherItems.add(filtered.get(i));
        }
        return new Evaluation(State.CONTENT, matchedRoutes, allItems, filtered,
                primary, otherItems, primary.hasTimeEvidence(), options);
    }

    @NonNull
    private static Map<String, List<RouteStopEntity>> groupRouteStops(
            @NonNull SearchLocalData data) {
        Map<String, List<RouteStopEntity>> stopsByRoute = new LinkedHashMap<>();
        for (RouteStopEntity routeStop : data.routeStops) {
            if (routeStop == null || routeStop.routeId == null) {
                continue;
            }
            List<RouteStopEntity> ordered = stopsByRoute.get(routeStop.routeId);
            if (ordered == null) {
                ordered = new ArrayList<>();
                stopsByRoute.put(routeStop.routeId, ordered);
            }
            ordered.add(routeStop);
        }
        return stopsByRoute;
    }

    @NonNull
    private static List<ResultItem> buildResultItems(
            @NonNull SearchLocalData data,
            @NonNull List<RouteRef> matchedRoutes,
            @Nullable List<ScheduleEvidence.TripObservation> observations,
            @NonNull ZoneId zoneId) {
        Map<Long, BusEntity> busesById = new HashMap<>();
        for (BusEntity bus : data.buses) {
            if (bus != null) {
                busesById.put(bus.busId, bus);
            }
        }
        Map<String, List<Long>> busIdsByRoute = new HashMap<>();
        for (BusRouteEntity link : data.busRoutes) {
            if (link == null || link.routeId == null) {
                continue;
            }
            List<Long> busIds = busIdsByRoute.get(link.routeId);
            if (busIds == null) {
                busIds = new ArrayList<>();
                busIdsByRoute.put(link.routeId, busIds);
            }
            if (!busIds.contains(link.busId)) {
                busIds.add(link.busId);
            }
        }

        List<ResultItem> items = new ArrayList<>();
        Set<Long> seenBusIds = new HashSet<>();
        for (RouteRef route : matchedRoutes) {
            List<Long> linkedBusIds = busIdsByRoute.get(route.routeId);
            if (linkedBusIds == null) {
                continue;
            }
            for (Long busId : linkedBusIds) {
                if (busId == null || !seenBusIds.add(busId)) {
                    continue;
                }
                BusEntity bus = busesById.get(busId);
                if (bus == null) {
                    continue;
                }
                items.add(buildResultItem(data, route, bus, observations, zoneId));
            }
        }
        return items;
    }

    @NonNull
    private static ResultItem buildResultItem(
            @NonNull SearchLocalData data,
            @NonNull RouteRef route,
            @NonNull BusEntity bus,
            @Nullable List<ScheduleEvidence.TripObservation> observations,
            @NonNull ZoneId zoneId) {
        Operator operator = bus.operator != null ? bus.operator : Operator.OTHER;
        ServiceClass serviceClass =
                bus.serviceClass != null ? bus.serviceClass : ServiceClass.ORD;
        ScheduleEvidence.BusScheduleState state = ScheduleEvidence.evaluateBus(
                route.routeId,
                bus.busId,
                serviceClass,
                bus.usualDepartureMinuteOfDay,
                observations,
                zoneId);
        Integer usual = state.userEnteredUsualDepartureMinuteOfDay;
        Integer learned = state.learnedTypicalMinuteOfDay();
        int evidenceCount = state.evidenceTripCount();
        EvidenceKind kind;
        String timeLabel;
        String evidenceText;
        int sortMinute;
        if (usual != null) {
            kind = EvidenceKind.USUAL;
            timeLabel = formatTime12h(usual);
            evidenceText = "Usually departs at " + timeLabel + " \u00b7 User-entered";
            sortMinute = normalizeMinute(usual);
        } else if (learned != null && evidenceCount >= ScheduleEvidence.MIN_OBSERVATIONS) {
            kind = EvidenceKind.LEARNED;
            timeLabel = formatTime12h(learned);
            evidenceText = "Usually departs at " + timeLabel
                    + " \u00b7 Learned from " + evidenceCount
                    + (evidenceCount == 1 ? " journey" : " journeys")
                    + " (overall pattern)";
            sortMinute = normalizeMinute(learned);
        } else {
            kind = EvidenceKind.UNRECORDED;
            timeLabel = "";
            evidenceText = "Usual departure not recorded";
            sortMinute = -1;
        }
        return new ResultItem(
                route.routeId,
                route.label,
                bus,
                RouteScheduleFormatter.busLabel(bus),
                operator,
                serviceClass,
                kind,
                timeLabel,
                evidenceText,
                usual,
                learned,
                evidenceCount,
                sortMinute,
                state);
    }

    @NonNull
    private static FilterOptions buildFilterOptions(
            @NonNull List<RouteRef> matchedRoutes,
            @NonNull List<ResultItem> allItems) {
        Set<String> routeIdsWithItems = new LinkedHashSet<>();
        Set<Operator> operators = new LinkedHashSet<>();
        Set<ServiceClass> serviceClasses = new LinkedHashSet<>();
        Set<EvidenceKind> evidenceKinds = new LinkedHashSet<>();
        List<ResultItem> buses = new ArrayList<>();
        Set<Long> busIds = new HashSet<>();

        for (ResultItem item : allItems) {
            routeIdsWithItems.add(item.routeId);
            operators.add(item.operator);
            serviceClasses.add(item.serviceClass);
            evidenceKinds.add(item.evidenceKind);
            if (busIds.add(item.busId)) {
                buses.add(item);
            }
        }

        List<RouteRef> routes = new ArrayList<>();
        for (RouteRef route : matchedRoutes) {
            if (routeIdsWithItems.contains(route.routeId)) {
                routes.add(route);
            }
        }
        List<Operator> operatorOrder = new ArrayList<>();
        for (Operator operator : Operator.values()) {
            if (operators.contains(operator)) {
                operatorOrder.add(operator);
            }
        }
        List<ServiceClass> classOrder = new ArrayList<>();
        for (ServiceClass serviceClass : ServiceClass.values()) {
            if (serviceClasses.contains(serviceClass)) {
                classOrder.add(serviceClass);
            }
        }
        List<EvidenceKind> evidenceOrder = new ArrayList<>();
        for (EvidenceKind kind : EvidenceKind.values()) {
            if (evidenceKinds.contains(kind)) {
                evidenceOrder.add(kind);
            }
        }
        return new FilterOptions(routes, operatorOrder, classOrder, buses, evidenceOrder);
    }

    private static int compareItems(
            @NonNull ResultItem first,
            @NonNull ResultItem second,
            int nowMinuteOfDay) {
        boolean firstTimed = first.hasTimeEvidence();
        boolean secondTimed = second.hasTimeEvidence();
        if (firstTimed != secondTimed) {
            return firstTimed ? -1 : 1;
        }
        if (firstTimed) {
            int firstDelta = minutesUntil(first.sortMinuteOfDay, nowMinuteOfDay);
            int secondDelta = minutesUntil(second.sortMinuteOfDay, nowMinuteOfDay);
            if (firstDelta != secondDelta) {
                return Integer.compare(firstDelta, secondDelta);
            }
            if (first.sortMinuteOfDay != second.sortMinuteOfDay) {
                return Integer.compare(first.sortMinuteOfDay, second.sortMinuteOfDay);
            }
        }
        int labelCompare = first.busLabel.compareToIgnoreCase(second.busLabel);
        if (labelCompare != 0) {
            return labelCompare;
        }
        return Long.compare(first.busId, second.busId);
    }

    // ---------------------------------------------------------------------------------------
    // Track-live selection helpers
    // ---------------------------------------------------------------------------------------

    @NonNull
    public static List<ServiceClass> trackableServiceClasses(@Nullable Evaluation evaluation) {
        List<ServiceClass> classes = new ArrayList<>();
        if (evaluation == null) {
            return classes;
        }
        Set<ServiceClass> present = new HashSet<>();
        for (ResultItem item : evaluation.allItems) {
            present.add(item.serviceClass);
        }
        for (ServiceClass serviceClass : ServiceClass.values()) {
            if (present.contains(serviceClass)) {
                classes.add(serviceClass);
            }
        }
        return classes;
    }

    @NonNull
    public static List<ResultItem> trackableBusesForClass(
            @Nullable Evaluation evaluation,
            @Nullable ServiceClass serviceClass) {
        List<ResultItem> matches = new ArrayList<>();
        if (evaluation == null || serviceClass == null) {
            return matches;
        }
        for (ResultItem item : evaluation.allItems) {
            if (item.serviceClass == serviceClass) {
                matches.add(item);
            }
        }
        return matches;
    }

    /**
     * Resolves the real linked bus to hand off to Timeline for the chosen service class and
     * optional specific saved bus. Returns null when no saved bus on the matched route fits.
     */
    @Nullable
    public static ResultItem resolveTrackSelection(
            @Nullable Evaluation evaluation,
            @Nullable ServiceClass serviceClass,
            @Nullable Long selectedBusId) {
        if (evaluation == null || serviceClass == null) {
            return null;
        }
        List<ResultItem> candidates = trackableBusesForClass(evaluation, serviceClass);
        if (candidates.isEmpty()) {
            return null;
        }
        if (selectedBusId != null) {
            for (ResultItem item : candidates) {
                if (item.busId == selectedBusId) {
                    return item;
                }
            }
        }
        return candidates.get(0);
    }

    // ---------------------------------------------------------------------------------------
    // Route edit resolution
    // ---------------------------------------------------------------------------------------

    @NonNull
    public static EditResolution resolveEndpoint(
            @Nullable SearchLocalIndex index,
            @Nullable String rawText,
            @Nullable SearchEndpoint unchangedEndpoint) {
        String trimmed = rawText != null ? rawText.trim() : "";
        if (trimmed.isEmpty()) {
            return new EditResolution(EditCode.BLANK, null);
        }
        if (unchangedEndpoint != null && unchangedEndpoint.isValid()
                && trimmed.equalsIgnoreCase(unchangedEndpoint.label)) {
            return new EditResolution(EditCode.OK, unchangedEndpoint);
        }
        if (index == null) {
            return new EditResolution(EditCode.UNRESOLVED, null);
        }
        String normalized = SearchEndpoint.normalize(trimmed);
        List<SearchEndpoint> exact = new ArrayList<>();
        for (SearchEndpoint endpoint : index.all()) {
            if (endpoint == null || !endpoint.isValid()) {
                continue;
            }
            boolean labelMatch = SearchEndpoint.normalize(endpoint.label).equals(normalized);
            boolean codeMatch = endpoint.stopCode != null
                    && SearchEndpoint.normalize(endpoint.stopCode).equals(normalized);
            if (labelMatch || codeMatch) {
                exact.add(endpoint);
            }
        }
        if (exact.size() == 1) {
            return new EditResolution(EditCode.OK, exact.get(0));
        }
        if (exact.size() > 1) {
            return new EditResolution(EditCode.AMBIGUOUS, null);
        }
        List<SearchEndpoint> partial = index.search(trimmed, 2);
        if (partial.size() > 1) {
            return new EditResolution(EditCode.AMBIGUOUS, null);
        }
        return new EditResolution(EditCode.UNRESOLVED, null);
    }

    // ---------------------------------------------------------------------------------------
    // Formatting helpers
    // ---------------------------------------------------------------------------------------

    @NonNull
    public static String formatTime12h(int minuteOfDay) {
        int clamped = normalizeMinute(minuteOfDay);
        int hour24 = clamped / 60;
        int minute = clamped % 60;
        String suffix = hour24 < 12 ? "am" : "pm";
        int hour12 = hour24 % 12;
        if (hour12 == 0) {
            hour12 = 12;
        }
        return String.format(Locale.US, "%02d:%02d %s", hour12, minute, suffix);
    }

    @NonNull
    public static String operatorLabel(@Nullable Operator operator) {
        if (operator == Operator.PRIVATE) {
            return "Private";
        }
        if (operator == Operator.OTHER) {
            return "Other";
        }
        return "KSRTC";
    }

    @NonNull
    public static String serviceClassLabel(@Nullable ServiceClass serviceClass) {
        return ServiceClassProfile.of(serviceClass).getDisplayLabel();
    }

    @NonNull
    public static String evidenceKindLabel(@NonNull EvidenceKind kind) {
        switch (kind) {
            case USUAL:
                return "Usual departure";
            case LEARNED:
                return "Overall learned pattern";
            case UNRECORDED:
            default:
                return "Not recorded";
        }
    }

    public static int minutesUntil(int departureMinuteOfDay, int nowMinuteOfDay) {
        int departure = normalizeMinute(departureMinuteOfDay);
        int now = normalizeMinute(nowMinuteOfDay);
        int delta = departure - now;
        if (delta < 0) {
            delta += MINUTES_PER_DAY;
        }
        return delta;
    }

    public static int normalizeMinute(int minuteOfDay) {
        return ((minuteOfDay % MINUTES_PER_DAY) + MINUTES_PER_DAY) % MINUTES_PER_DAY;
    }
}
