package com.titandev.runtime.ui.timeline;

import androidx.annotation.NonNull;

import com.titandev.runtime.domain.StopType;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

final class TimelineStopVisibility {

    private TimelineStopVisibility() {
    }

    @NonNull
    static List<TimelineViewModel.TimelineStopItem> filter(
            @NonNull List<TimelineViewModel.TimelineStopItem> stops,
            @NonNull Set<Integer> expandedAfterSequence) {
        boolean hasMainStop = false;
        for (TimelineViewModel.TimelineStopItem item : stops) {
            if (isMainStop(item)) {
                hasMainStop = true;
                break;
            }
        }
        if (!hasMainStop) {
            return new ArrayList<>(stops);
        }

        List<TimelineViewModel.TimelineStopItem> visible = new ArrayList<>();
        Integer precedingMainSequence = null;
        for (TimelineViewModel.TimelineStopItem item : stops) {
            if (isMainStop(item)) {
                visible.add(item);
                precedingMainSequence = item.routeStop.sequenceOrder;
            } else if (precedingMainSequence != null
                    && expandedAfterSequence.contains(precedingMainSequence)) {
                visible.add(item);
            }
        }
        return visible;
    }

    static boolean isMainStop(@NonNull TimelineViewModel.TimelineStopItem item) {
        return item.routeStop.isMainStop || item.stop.stopType == StopType.STAND;
    }
}
