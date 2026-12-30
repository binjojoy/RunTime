package com.titandev.runtime.ui.routes;

import android.content.Context;
import android.text.TextUtils;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.titandev.runtime.R;
import com.titandev.runtime.data.local.entity.BusEntity;
import com.titandev.runtime.data.local.entity.RouteEntity;
import com.titandev.runtime.data.local.entity.StopEntity;
import com.titandev.runtime.domain.Operator;
import com.titandev.runtime.domain.RouteDiscovery;
import com.titandev.runtime.domain.ScheduleEvidence;
import com.titandev.runtime.domain.ServiceClass;
import com.titandev.runtime.domain.ServiceClassProfile;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Shared user-facing formatting for Routes discovery, bus management and schedule evidence.
 */
public final class RouteScheduleFormatter {

    private RouteScheduleFormatter() {
    }

    @Nullable
    public static String stopLabel(@Nullable StopEntity stop) {
        if (stop == null) {
            return null;
        }
        if (stop.stopCode != null && !stop.stopCode.trim().isEmpty()) {
            return stop.stopCode.trim();
        }
        if (stop.stopName != null && !stop.stopName.trim().isEmpty()) {
            return stop.stopName.trim();
        }
        return null;
    }

    @NonNull
    public static String routeLabel(@NonNull RouteEntity route,
                                    @Nullable StopEntity origin,
                                    @Nullable StopEntity destination) {
        String originLabel = stopLabel(origin);
        String destLabel = stopLabel(destination);
        String routeName = route.routeName != null ? route.routeName.trim() : "";
        String routeId = route.routeId != null ? route.routeId.trim() : "";
        if (originLabel != null && destLabel != null) {
            String endpointLabel = originLabel + " \u2192 " + destLabel;
            if (!routeName.isEmpty() && !routeName.equalsIgnoreCase(endpointLabel)) {
                return endpointLabel + " \u00b7 " + routeName;
            }
            return endpointLabel;
        }
        if (!routeName.isEmpty()) {
            return routeName;
        }
        return !routeId.isEmpty() ? routeId : "Route";
    }

    @NonNull
    public static String routeLabel(@Nullable String routeId,
                                    @NonNull Map<String, RouteEntity> routesById,
                                    @NonNull Map<String, StopEntity> stopMap) {
        if (routeId == null || routeId.trim().isEmpty()) {
            return "";
        }
        RouteEntity route = routesById.get(routeId);
        if (route == null) {
            return routeId;
        }
        return routeLabel(
                route,
                stopMap.get(route.originStopId),
                stopMap.get(route.destinationStopId));
    }

    @NonNull
    public static String busLabel(@NonNull BusEntity bus) {
        return busLabel(
                bus.displayName,
                bus.fleetOrRegNumber);
    }

    @NonNull
    public static String busLabel(@NonNull RouteDiscovery.BusSummary bus) {
        return busLabel(
                bus.displayName,
                bus.fleetOrRegNumber);
    }

    @NonNull
    private static String busLabel(@Nullable String displayName,
                                   @Nullable String fleetOrRegNumber) {
        String name = displayName != null ? displayName.trim() : "";
        String fleet = fleetOrRegNumber != null ? fleetOrRegNumber.trim() : "";
        if (name.isEmpty()) {
            return fleet;
        }
        if (fleet.isEmpty() || name.toLowerCase(java.util.Locale.ROOT)
                .contains(fleet.toLowerCase(java.util.Locale.ROOT))) {
            return name;
        }
        return name + " (" + fleet + ")";
    }

    @NonNull
    public static String operatorLabel(@NonNull Context context, @Nullable Operator operator) {
        if (operator == Operator.PRIVATE) {
            return context.getString(R.string.add_bus_operator_private);
        }
        if (operator == Operator.OTHER) {
            return context.getString(R.string.add_bus_operator_other);
        }
        return context.getString(R.string.add_bus_operator_ksrtc);
    }

    @NonNull
    public static String serviceClassLabel(@Nullable ServiceClass serviceClass) {
        return ServiceClassProfile.of(serviceClass).getDisplayLabel();
    }

    /**
     * Formats a minute-of-day as a 12-hour clock label without a space before am/pm, e.g.
     * {@code 03:28 pm}. Used only for user-entered usual departure evidence.
     */
    @NonNull
    public static String formatDeparture12Hour(int minuteOfDay) {
        int normalized = ((minuteOfDay % (24 * 60)) + (24 * 60)) % (24 * 60);
        int hour24 = normalized / 60;
        int minute = normalized % 60;
        String suffix = hour24 < 12 ? "am" : "pm";
        int hour12 = hour24 % 12;
        if (hour12 == 0) {
            hour12 = 12;
        }
        return String.format(java.util.Locale.US, "%02d:%02d %s", hour12, minute, suffix);
    }

    @NonNull
    public static String busMeta(@NonNull Context context,
                                 @Nullable Operator operator,
                                 @Nullable ServiceClass serviceClass) {
        return context.getString(
                R.string.routes_bus_meta_format,
                operatorLabel(context, operator),
                serviceClassLabel(serviceClass));
    }

    /**
     * Builds a concise but explicit schedule line separating user-entered departure, learned
     * pattern (only with enough valid completed trips), and predicted departure. Verified
     * schedules are never inferred here; the Routes UI shows a separate unavailable note.
     */
    @NonNull
    public static String scheduleSummary(@NonNull Context context,
                                         @NonNull ScheduleEvidence.BusScheduleState state) {
        List<String> parts = new ArrayList<>();
        if (state.userEnteredUsualDepartureMinuteOfDay != null) {
            parts.add(context.getString(
                    R.string.routes_schedule_usual_format,
                    ScheduleEvidence.formatMinuteOfDay(
                            state.userEnteredUsualDepartureMinuteOfDay)));
        } else {
            parts.add(context.getString(R.string.routes_schedule_no_usual));
        }

        Integer learnedMinute = state.learnedTypicalMinuteOfDay();
        if (learnedMinute != null) {
            if (state.learnedFromBusHistory) {
                parts.add(context.getString(
                        R.string.routes_schedule_learned_bus_format,
                        ScheduleEvidence.formatMinuteOfDay(learnedMinute),
                        state.eligibleBusTripCount));
            } else {
                parts.add(context.getString(
                        R.string.routes_schedule_learned_format,
                        ScheduleEvidence.formatMinuteOfDay(learnedMinute),
                        state.eligibleRouteClassTripCount));
            }
        } else {
            parts.add(context.getString(
                    R.string.routes_schedule_insufficient_format,
                    state.eligibleRouteClassTripCount,
                    ScheduleEvidence.MIN_OBSERVATIONS));
        }

        if (state.predictedNextDepartureMinuteOfDay != null) {
            parts.add(context.getString(
                    R.string.routes_schedule_predicted_format,
                    ScheduleEvidence.formatMinuteOfDay(
                            state.predictedNextDepartureMinuteOfDay)));
        } else {
            parts.add(context.getString(R.string.routes_schedule_no_prediction));
        }
        return TextUtils.join(" \u00b7 ", parts);
    }
}
