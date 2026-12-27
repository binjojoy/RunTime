package com.titandev.runtime.ui.timeline;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.titandev.runtime.data.local.entity.RouteStopEntity;
import com.titandev.runtime.domain.StopType;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;

/**
 * Builds the exact visible row sequence for the Live Timeline:
 * main-stop rows, a compact passing-stop group toggle row after each main stop that owns
 * passing stops, and (only when expanded) the individual passing-stop rows.
 *
 * <p>{@link TimelineStopVisibility#filter} keeps its existing contract for the plain stop
 * list; this builder adds group toggles as a separate display concern.</p>
 */
final class TimelineRows {

    static final int TYPE_STOP = 0;
    static final int TYPE_GROUP_TOGGLE = 1;

    private TimelineRows() {
    }

    static final class Row {
        public final int viewType;
        @Nullable
        public final TimelineViewModel.TimelineStopItem stop;
        public final boolean isFirstOverall;
        public final boolean isLastOverall;
        /**
         * Set on the main stop row immediately followed by a passing group toggle; used to
         * make that main row clickable to expand/collapse the group.
         */
        public final boolean togglesGroupAfter;
        public final int groupMainSequence;

        // Passing-group toggle fields (valid when viewType == TYPE_GROUP_TOGGLE).
        public final int passingStopCount;
        public final double groupSpanKm;
        public final boolean groupOpen;
        public final boolean mainStopPassed;
        public final boolean showBusOnClosedGroup;
        /** Only the next upcoming passing group renders the count/km text; others stay tappable. */
        public final boolean showGroupLabel;
        /** For passing-stop rows: sequenceOrder of the owning main stop's group, else -1. */
        public final int parentGroupSequence;

        private Row(
                int viewType,
                @Nullable TimelineViewModel.TimelineStopItem stop,
                boolean isFirstOverall,
                boolean isLastOverall,
                boolean togglesGroupAfter,
                int groupMainSequence,
                int passingStopCount,
                double groupSpanKm,
                boolean groupOpen,
                boolean mainStopPassed,
                boolean showBusOnClosedGroup,
                boolean showGroupLabel,
                int parentGroupSequence) {
            this.viewType = viewType;
            this.stop = stop;
            this.isFirstOverall = isFirstOverall;
            this.isLastOverall = isLastOverall;
            this.togglesGroupAfter = togglesGroupAfter;
            this.groupMainSequence = groupMainSequence;
            this.passingStopCount = passingStopCount;
            this.groupSpanKm = groupSpanKm;
            this.groupOpen = groupOpen;
            this.mainStopPassed = mainStopPassed;
            this.showBusOnClosedGroup = showBusOnClosedGroup;
            this.showGroupLabel = showGroupLabel;
            this.parentGroupSequence = parentGroupSequence;
        }

        @NonNull
        static Row stop(
                @NonNull TimelineViewModel.TimelineStopItem stop,
                boolean isFirstOverall,
                boolean isLastOverall,
                boolean togglesGroupAfter,
                int groupMainSequence) {
            return new Row(TYPE_STOP, stop, isFirstOverall, isLastOverall,
                    togglesGroupAfter, groupMainSequence, 0, Double.NaN, false, false, false, false, -1);
        }

        @NonNull
        static Row passingStop(
                @NonNull TimelineViewModel.TimelineStopItem stop,
                boolean isFirstOverall,
                boolean isLastOverall,
                int parentGroupSequence) {
            return new Row(TYPE_STOP, stop, isFirstOverall, isLastOverall,
                    false, -1, 0, Double.NaN, false, false, false, false, parentGroupSequence);
        }

        @NonNull
        static Row groupToggle(
                int mainSequence,
                int passingStopCount,
                double groupSpanKm,
                boolean groupOpen,
                boolean mainStopPassed,
                boolean showBusOnClosedGroup,
                boolean showGroupLabel) {
            return new Row(TYPE_GROUP_TOGGLE, null, false, false, false, mainSequence,
                    passingStopCount, groupSpanKm, groupOpen, mainStopPassed, showBusOnClosedGroup,
                    showGroupLabel, -1);
        }

        /**
         * Returns the owning main-stop sequence that a row collapses when tapped, or -1 when
         * the row has no passing group. Main rows with a group after them and every expanded
         * passing row inside that group target the same sequence so tapping anywhere in the
         * tinted group surface collapses the whole group.
         */
        static int groupCollapseSequence(@Nullable Row row) {
            if (row == null) {
                return -1;
            }
            if (row.togglesGroupAfter && row.groupMainSequence >= 0) {
                return row.groupMainSequence;
            }
            return row.parentGroupSequence;
        }

        @NonNull
        String groupLabel() {
            return TimelinePresentation.formatPassingGroupLabel(passingStopCount, groupSpanKm);
        }

        @NonNull
        String displayedGroupLabel() {
            return showGroupLabel ? groupLabel() : "";
        }
    }

    /**
     * Default expanded passing groups for the current live state (mirrors the approved design
     * variants): the group containing an active passing stop opens; an arrival-pending final
     * stop opens the group preceding it; idle/completed/main-stop states keep groups closed.
     * Manual toggle overrides are layered on top by the activity.
     */
    @NonNull
    static java.util.Set<Integer> defaultExpandedMainSequences(
            @NonNull List<TimelineViewModel.TimelineStopItem> stops,
            int activeIndex,
            boolean liveSession,
            boolean arrivalPending) {
        java.util.Set<Integer> open = new java.util.HashSet<>();
        if (!liveSession || stops.isEmpty() || activeIndex < 0 || activeIndex >= stops.size()) {
            return open;
        }
        TimelineViewModel.TimelineStopItem active = stops.get(activeIndex);
        if (!isMainStop(active)) {
            int mainIndex = precedingMainIndex(stops, activeIndex);
            if (mainIndex >= 0) {
                open.add(stops.get(mainIndex).routeStop.sequenceOrder);
            }
            return open;
        }
        if (arrivalPending) {
            int prevMain = precedingMainIndex(stops, activeIndex);
            if (prevMain >= 0 && activeIndex - prevMain > 1) {
                open.add(stops.get(prevMain).routeStop.sequenceOrder);
            }
        }
        return open;
    }

    private static int precedingMainIndex(
            @NonNull List<TimelineViewModel.TimelineStopItem> stops,
            int beforeIndex) {
        for (int i = beforeIndex - 1; i >= 0; i--) {
            if (isMainStop(stops.get(i))) {
                return i;
            }
        }
        return -1;
    }

    @NonNull
    static List<Row> build(
            @NonNull List<TimelineViewModel.TimelineStopItem> stops,
            @NonNull Set<Integer> expandedAfterSequence) {
        if (stops.isEmpty()) {
            return Collections.emptyList();
        }
        boolean hasMainStop = false;
        for (TimelineViewModel.TimelineStopItem item : stops) {
            if (TimelineStopVisibility.isMainStop(item)) {
                hasMainStop = true;
                break;
            }
        }
        if (!hasMainStop) {
            // Legacy fallback matches TimelineStopVisibility.filter: show the whole list.
            List<Row> fallback = new ArrayList<>(stops.size());
            for (int i = 0; i < stops.size(); i++) {
                fallback.add(Row.stop(stops.get(i), i == 0, i == stops.size() - 1, false, -1));
            }
            return fallback;
        }

        List<Row> rows = new ArrayList<>();
        int size = stops.size();
        int labelTargetSequence = resolveLabelTargetSequence(stops);
        int i = 0;
        while (i < size) {
            TimelineViewModel.TimelineStopItem item = stops.get(i);
            if (!TimelineStopVisibility.isMainStop(item)) {
                // Passing stops before the first main stop remain hidden (existing rule).
                i++;
                continue;
            }
            int groupStart = i + 1;
            int groupEnd = groupStart;
            while (groupEnd < size && !TimelineStopVisibility.isMainStop(stops.get(groupEnd))) {
                groupEnd++;
            }
            int passingCount = groupEnd - groupStart;
            int sequence = item.routeStop.sequenceOrder;
            boolean open = passingCount > 0 && expandedAfterSequence.contains(sequence);
            boolean hasGroup = passingCount > 0;
            rows.add(Row.stop(
                    item,
                    i == 0,
                    i == size - 1,
                    hasGroup,
                    hasGroup ? sequence : -1));

            if (hasGroup) {
                boolean anyActiveInGroup = false;
                for (int p = groupStart; p < groupEnd; p++) {
                    if (stops.get(p).nodeStatus == TimelineViewModel.NodeStatus.CURRENT) {
                        anyActiveInGroup = true;
                        break;
                    }
                }
                boolean mainPassed = item.nodeStatus == TimelineViewModel.NodeStatus.PASSED;
                // The count belongs to the leg between the last visited main stop and the next
                // main stop, so it must stay on that passed/current stop's group rather than
                // jumping down to a later upcoming main stop's group.
                boolean showLabel = sequence == labelTargetSequence;
                rows.add(Row.groupToggle(
                        sequence,
                        passingCount,
                        computeSpanKm(stops, i, groupStart, groupEnd),
                        open,
                        mainPassed,
                        !open && anyActiveInGroup,
                        showLabel));
                if (open) {
                    for (int p = groupStart; p < groupEnd; p++) {
                        TimelineViewModel.TimelineStopItem passing = stops.get(p);
                        rows.add(Row.passingStop(passing, false, p == size - 1, sequence));
                    }
                }
            }
            i = groupEnd;
        }
        return rows;
    }

    /**
     * Returns the sequence of the main stop whose following passing group is the current leg:
     * the last main stop already passed or currently active. Before any main stop is reached
     * (verification/pending state) it falls back to the first main stop; once every main stop
     * has passed there is no upcoming leg, so no group shows count text.
     */
    private static int resolveLabelTargetSequence(
            @NonNull List<TimelineViewModel.TimelineStopItem> stops) {
        int firstMainSequence = -1;
        int lastVisitedMainSequence = -1;
        boolean anyMainNotPassed = false;
        for (TimelineViewModel.TimelineStopItem item : stops) {
            if (!isMainStop(item)) {
                continue;
            }
            int sequence = item.routeStop.sequenceOrder;
            if (firstMainSequence < 0) {
                firstMainSequence = sequence;
            }
            if (item.nodeStatus != TimelineViewModel.NodeStatus.PASSED) {
                anyMainNotPassed = true;
            }
            if (item.nodeStatus == TimelineViewModel.NodeStatus.PASSED
                    || item.nodeStatus == TimelineViewModel.NodeStatus.CURRENT) {
                lastVisitedMainSequence = sequence;
            }
        }
        if (!anyMainNotPassed) {
            return -1;
        }
        return lastVisitedMainSequence >= 0 ? lastVisitedMainSequence : firstMainSequence;
    }

    private static double computeSpanKm(
            @NonNull List<TimelineViewModel.TimelineStopItem> stops,
            int mainIndex,
            int groupStart,
            int groupEnd) {
        double startKm = safeKm(stops.get(mainIndex).routeStop);
        int endIndex = groupEnd < stops.size() ? groupEnd : groupEnd - 1;
        double endKm = safeKm(stops.get(endIndex).routeStop);
        double span = endKm - startKm;
        return Double.isFinite(span) && span > 0.0 ? span : Double.NaN;
    }

    private static double safeKm(@Nullable RouteStopEntity routeStop) {
        if (routeStop == null || !Double.isFinite(routeStop.distanceFromOriginKm)) {
            return 0.0;
        }
        return Math.max(0.0, routeStop.distanceFromOriginKm);
    }

    static boolean isMainStop(@Nullable TimelineViewModel.TimelineStopItem item) {
        return item != null && (item.routeStop != null
                && (item.routeStop.isMainStop || item.stop.stopType == StopType.STAND));
    }
}
