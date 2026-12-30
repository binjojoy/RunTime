package com.titandev.runtime.ui.bus;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.titandev.runtime.data.local.entity.BusEntity;
import com.titandev.runtime.data.local.entity.BusRouteEntity;
import com.titandev.runtime.domain.Operator;
import com.titandev.runtime.domain.ServiceClass;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Shared pure-Java rules and copy for the UI-09 Add/Edit Bus form and Buses manage sheet.
 *
 * <p>Both {@code AddBusActivity}, {@code AddCorridorActivity} and {@code RouteBusesBottomSheet}
 * delegate validation, 12-hour time parsing/formatting, enum labels, route-scope copy, feedback
 * copy, manage-sheet filtering and confirmation copy here so no UI surface duplicates them.</p>
 */
public final class BusFormHelper {

    public static final Operator DEFAULT_NEW_OPERATOR = Operator.PRIVATE;
    public static final ServiceClass DEFAULT_NEW_SERVICE_CLASS = ServiceClass.ORD;
    public static final boolean DEFAULT_NEW_IS_PM = false;

    public static final String RESULT_KEY = "add_bus_result";

    public static final String EXTRA_PENDING_MODE = "pending_mode";
    public static final String EXTRA_PENDING_DRAFT = "pending_draft";
    public static final String EXTRA_CURRENT_ROUTE_ID = "current_route_id";
    public static final String EXTRA_CORRIDOR_LABEL = "corridor_label";

    public static final String SAVE_LABEL_NEW = "Save bus";
    public static final String SAVE_LABEL_EDIT = "Save changes";
    public static final String SAVE_LABEL_SAVING = "Saving.";
    public static final String TITLE_ADD = "Add bus";
    public static final String TITLE_EDIT = "Edit bus";

    public static final String CURRENT_ROUTE_LABEL = "Current route";
    public static final String CURRENT_ROUTE_PREFIX = "\u00b7 ";

    public static final String VALIDATION_TITLE = "Check required details";
    public static final String VALIDATION_DESC = "Fix the highlighted fields before saving.";
    public static final String SAVED_TITLE = "Bus saved";
    public static final String DELETED_TITLE = "Bus deleted";
    public static final String DELETED_DESC = "Removed from your local app.";
    public static final String SAVE_FAILED_TITLE = "Could not save bus";
    public static final String SAVE_FAILED_DESC =
            "Your changes were not saved to this app. Please try again.";
    public static final String DELETE_FAILED_TITLE = "Could not delete bus";
    public static final String DELETE_FAILED_DESC =
            "This bus is still saved in your app. Please try again.";
    public static final String VIEW_BUSES = "View buses";

    public static final String DELETE_CONFIRM_DESC =
            "This removes the bus from your local app and detaches it from all routes.";
    public static final String DETACH_ACTION = "Detach";
    public static final String DELETE_ACTION = "Delete";

    public static final String MANAGE_EMPTY_APP_TITLE = "No buses saved in app";
    public static final String MANAGE_EMPTY_APP_DESC =
            "You haven't saved any buses yet. Add a bus to your local app to attach it to routes.";
    public static final String MANAGE_EMPTY_ROUTE_TITLE = "No buses attached to this route";
    public static final String MANAGE_EMPTY_ROUTE_DESC =
            "Attach an existing saved bus below or add a new bus.";
    public static final String MANAGE_ATTACH_SECTION_LABEL = "Attach existing saved bus";
    public static final String MANAGE_ADD_CTA = "Add new bus";
    public static final String MANAGE_NO_ROUTES = "No saved routes yet";

    private static final Pattern TIME_PATTERN = Pattern.compile("^(\\d{1,2}):(\\d{2})$");
    private static final String MIDDLE_DOT = " \u00b7 ";

    private BusFormHelper() {
    }

    // ---------------------------------------------------------------------------------------------
    // Enum display labels in exact design order
    // ---------------------------------------------------------------------------------------------

    @NonNull
    public static Operator[] operators() {
        return new Operator[]{Operator.KSRTC, Operator.PRIVATE, Operator.OTHER};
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
    public static String[] operatorLabels() {
        Operator[] values = operators();
        String[] labels = new String[values.length];
        for (int i = 0; i < values.length; i++) {
            labels[i] = operatorLabel(values[i]);
        }
        return labels;
    }

    public static int operatorIndex(@Nullable Operator operator) {
        Operator target = operator != null ? operator : Operator.KSRTC;
        Operator[] values = operators();
        for (int i = 0; i < values.length; i++) {
            if (values[i] == target) {
                return i;
            }
        }
        return 0;
    }

    @NonNull
    public static Operator operatorAt(int index) {
        Operator[] values = operators();
        if (index < 0 || index >= values.length) {
            return Operator.KSRTC;
        }
        return values[index];
    }

    @NonNull
    public static Operator operatorFromName(@Nullable String name, @NonNull Operator fallback) {
        if (name == null) {
            return fallback;
        }
        String trimmed = name.trim();
        for (Operator operator : Operator.values()) {
            if (operator.name().equalsIgnoreCase(trimmed)) {
                return operator;
            }
        }
        return fallback;
    }

    @NonNull
    public static ServiceClass[] serviceClasses() {
        return new ServiceClass[]{
                ServiceClass.ORD,
                ServiceClass.FSLS,
                ServiceClass.LS,
                ServiceClass.FP,
                ServiceClass.TT,
                ServiceClass.SF
        };
    }

    @NonNull
    public static String serviceClassLabel(@Nullable ServiceClass serviceClass) {
        if (serviceClass == null) {
            return "Ordinary";
        }
        switch (serviceClass) {
            case FSLS:
                return "Fare stage";
            case LS:
                return "Limited stop";
            case FP:
                return "Fast passenger";
            case TT:
                return "Town to town";
            case SF:
                return "Super fast";
            case ORD:
            default:
                return "Ordinary";
        }
    }

    @NonNull
    public static String[] serviceClassLabels() {
        ServiceClass[] values = serviceClasses();
        String[] labels = new String[values.length];
        for (int i = 0; i < values.length; i++) {
            labels[i] = serviceClassLabel(values[i]);
        }
        return labels;
    }

    public static int serviceClassIndex(@Nullable ServiceClass serviceClass) {
        ServiceClass target = serviceClass != null ? serviceClass : ServiceClass.ORD;
        ServiceClass[] values = serviceClasses();
        for (int i = 0; i < values.length; i++) {
            if (values[i] == target) {
                return i;
            }
        }
        return 0;
    }

    @NonNull
    public static ServiceClass serviceClassAt(int index) {
        ServiceClass[] values = serviceClasses();
        if (index < 0 || index >= values.length) {
            return ServiceClass.ORD;
        }
        return values[index];
    }

    @NonNull
    public static ServiceClass serviceClassFromName(@Nullable String name,
                                                     @NonNull ServiceClass fallback) {
        if (name == null) {
            return fallback;
        }
        String trimmed = name.trim();
        for (ServiceClass serviceClass : ServiceClass.values()) {
            if (serviceClass.name().equalsIgnoreCase(trimmed)) {
                return serviceClass;
            }
        }
        return fallback;
    }

    // ---------------------------------------------------------------------------------------------
    // 12-hour time parsing / formatting preserving AM/PM
    // ---------------------------------------------------------------------------------------------

    public static final class TimeParseResult {
        public final boolean valid;
        @Nullable
        public final Integer minuteOfDay;

        TimeParseResult(boolean valid, @Nullable Integer minuteOfDay) {
            this.valid = valid;
            this.minuteOfDay = minuteOfDay;
        }
    }

    /**
     * Parses design-format {@code hh:mm} text in the selected AM/PM half of day.
     * Empty/blank input is valid and means no usual departure time.
     */
    @NonNull
    public static TimeParseResult parseTime(@Nullable String raw, boolean isPm) {
        String trimmed = raw == null ? "" : raw.trim();
        if (trimmed.isEmpty()) {
            return new TimeParseResult(true, null);
        }
        Matcher matcher = TIME_PATTERN.matcher(trimmed);
        if (!matcher.matches()) {
            return new TimeParseResult(false, null);
        }
        try {
            int hour12 = Integer.parseInt(matcher.group(1));
            int minute = Integer.parseInt(matcher.group(2));
            if (hour12 < 1 || hour12 > 12 || minute < 0 || minute > 59) {
                return new TimeParseResult(false, null);
            }
            int hour24 = (hour12 % 12) + (isPm ? 12 : 0);
            return new TimeParseResult(true, hour24 * 60 + minute);
        } catch (NumberFormatException ignored) {
            return new TimeParseResult(false, null);
        }
    }

    /**
     * Mirrors the design JS validator: blank is valid, otherwise {@code hh:mm} with a 1-2 digit
     * hour 1-12 and two-digit minute 0-59.
     */
    public static boolean isValid12HourTime(@Nullable String raw) {
        return parseTime(raw, false).valid;
    }

    @NonNull
    public static String formatTimeInput(@Nullable Integer minuteOfDay) {
        if (minuteOfDay == null) {
            return "";
        }
        int normalized = ((minuteOfDay % (24 * 60)) + (24 * 60)) % (24 * 60);
        int hour24 = normalized / 60;
        int minute = normalized % 60;
        int hour12 = hour24 % 12;
        if (hour12 == 0) {
            hour12 = 12;
        }
        return String.format(Locale.US, "%02d:%02d", hour12, minute);
    }

    public static boolean isPm(@Nullable Integer minuteOfDay) {
        if (minuteOfDay == null) {
            return DEFAULT_NEW_IS_PM;
        }
        int normalized = ((minuteOfDay % (24 * 60)) + (24 * 60)) % (24 * 60);
        return normalized >= 12 * 60;
    }

    @NonNull
    public static String formatAmPm(@Nullable Integer minuteOfDay) {
        return isPm(minuteOfDay) ? "pm" : "am";
    }

    @NonNull
    public static String formatClock12(@Nullable Integer minuteOfDay) {
        if (minuteOfDay == null) {
            return "";
        }
        return formatTimeInput(minuteOfDay) + " " + formatAmPm(minuteOfDay);
    }

    // ---------------------------------------------------------------------------------------------
    // Validation and normalization
    // ---------------------------------------------------------------------------------------------

    public static final class ValidationResult {
        public final boolean valid;
        public final boolean nameError;
        public final boolean timeError;
        @NonNull
        public final String trimmedName;
        @Nullable
        public final Integer departureMinuteOfDay;

        ValidationResult(boolean valid,
                         boolean nameError,
                         boolean timeError,
                         @NonNull String trimmedName,
                         @Nullable Integer departureMinuteOfDay) {
            this.valid = valid;
            this.nameError = nameError;
            this.timeError = timeError;
            this.trimmedName = trimmedName;
            this.departureMinuteOfDay = departureMinuteOfDay;
        }
    }

    @NonNull
    public static ValidationResult validate(@Nullable String rawName,
                                            @Nullable String rawTime,
                                            boolean isPm) {
        String trimmedName = rawName == null ? "" : rawName.trim();
        boolean nameError = trimmedName.isEmpty();
        TimeParseResult time = parseTime(rawTime, isPm);
        boolean timeError = !time.valid;
        return new ValidationResult(
                !nameError && !timeError,
                nameError,
                timeError,
                trimmedName,
                time.minuteOfDay);
    }

    @Nullable
    public static String trimToNull(@Nullable String raw) {
        if (raw == null) {
            return null;
        }
        String trimmed = raw.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    // ---------------------------------------------------------------------------------------------
    // Route cards and scope status
    // ---------------------------------------------------------------------------------------------

    @NonNull
    public static String formatDistanceKm(double distanceKm) {
        if (!Double.isFinite(distanceKm) || distanceKm <= 0.0) {
            return "0";
        }
        double rounded = Math.round(distanceKm * 10.0) / 10.0;
        if (rounded == Math.rint(rounded)) {
            return String.format(Locale.US, "%.0f", rounded);
        }
        return String.format(Locale.US, "%.1f", rounded);
    }

    @NonNull
    public static String routeStopsDistanceLabel(int stopCount, double distanceKm) {
        int safeStops = Math.max(0, stopCount);
        return safeStops + " stops \u00b7 " + formatDistanceKm(distanceKm) + " km";
    }

    @NonNull
    public static String routeMeta(int stopCount, double distanceKm, boolean isCurrent) {
        String base = routeStopsDistanceLabel(stopCount, distanceKm);
        return isCurrent ? base + " \u00b7 " + CURRENT_ROUTE_LABEL : base;
    }

    @NonNull
    public static String currentRouteSuffix() {
        return CURRENT_ROUTE_PREFIX + CURRENT_ROUTE_LABEL;
    }

    @NonNull
    public static String scopeStatus(int selectedCount, boolean containsCurrentRoute) {
        int total = Math.max(0, selectedCount);
        if (total == 0) {
            return "Saved to your local app only \u00b7 Not attached to any route yet.";
        }
        if (containsCurrentRoute && total == 1) {
            return "Saved to your local app and attached to the current route.";
        }
        if (containsCurrentRoute) {
            return "Saved to your local app and attached to the current route plus "
                    + (total - 1) + " other.";
        }
        return "Saved to your local app \u00b7 Attached to " + total
                + (total == 1 ? " route" : " routes")
                + " (not current route).";
    }

    // ---------------------------------------------------------------------------------------------
    // Form feedback copy
    // ---------------------------------------------------------------------------------------------

    @NonNull
    public static String feedbackSavedDesc(int linkedRouteCount) {
        int count = Math.max(0, linkedRouteCount);
        if (count == 0) {
            return "Saved to your local app (not attached to any route yet).";
        }
        return "Saved to your local app and attached to " + count
                + (count == 1 ? " route." : " routes.");
    }

    // ---------------------------------------------------------------------------------------------
    // Route-bus associations and manage sheet items
    // ---------------------------------------------------------------------------------------------

    public static boolean isBusLinkedToRoute(long busId,
                                             @Nullable String routeId,
                                             @Nullable List<BusRouteEntity> links) {
        if (routeId == null || routeId.trim().isEmpty() || links == null) {
            return false;
        }
        String wanted = routeId.trim();
        for (BusRouteEntity link : links) {
            if (link != null && link.busId == busId
                    && link.routeId != null && wanted.equals(link.routeId.trim())) {
                return true;
            }
        }
        return false;
    }

    @NonNull
    public static List<BusEntity> attachedBuses(@Nullable List<BusEntity> allBuses,
                                                @Nullable List<BusRouteEntity> links,
                                                @Nullable String routeId) {
        List<BusEntity> result = new ArrayList<>();
        if (allBuses == null) {
            return result;
        }
        for (BusEntity bus : allBuses) {
            if (bus != null && isBusLinkedToRoute(bus.busId, routeId, links)) {
                result.add(bus);
            }
        }
        return result;
    }

    @NonNull
    public static List<BusEntity> unattachedBuses(@Nullable List<BusEntity> allBuses,
                                                  @Nullable List<BusRouteEntity> links,
                                                  @Nullable String routeId) {
        List<BusEntity> result = new ArrayList<>();
        if (allBuses == null) {
            return result;
        }
        for (BusEntity bus : allBuses) {
            if (bus != null && !isBusLinkedToRoute(bus.busId, routeId, links)) {
                result.add(bus);
            }
        }
        return result;
    }

    @NonNull
    public static String manageAttachedTitle(@NonNull BusEntity bus) {
        String name = bus.displayName != null ? bus.displayName.trim() : "";
        String reg = trimToNull(bus.fleetOrRegNumber);
        return reg == null ? name : name + MIDDLE_DOT + reg;
    }

    @NonNull
    public static String manageUnattachedTitle(@NonNull BusEntity bus) {
        return bus.displayName != null ? bus.displayName.trim() : "";
    }

    @NonNull
    public static String manageAttachedMeta(@Nullable BusEntity bus) {
        return manageMeta(bus, true);
    }

    @NonNull
    public static String manageUnattachedMeta(@Nullable BusEntity bus) {
        return manageMeta(bus, false);
    }

    @NonNull
    private static String manageMeta(@Nullable BusEntity bus, boolean includeUsualPrefix) {
        if (bus == null) {
            return "";
        }
        StringBuilder builder = new StringBuilder();
        builder.append(operatorLabel(bus.operator))
                .append(MIDDLE_DOT)
                .append(serviceClassLabel(bus.serviceClass));
        if (bus.usualDepartureMinuteOfDay != null) {
            builder.append(MIDDLE_DOT);
            if (includeUsualPrefix) {
                builder.append("Usual ");
            }
            builder.append(formatClock12(bus.usualDepartureMinuteOfDay));
        }
        return builder.toString();
    }

    @NonNull
    public static String detachConfirmTitle(@Nullable String busName) {
        String label = busName == null || busName.trim().isEmpty() ? "this bus" : busName.trim();
        return "Detach " + label + "?";
    }

    @NonNull
    public static String detachConfirmDesc(@Nullable String routeLabel) {
        String label = routeLabel == null || routeLabel.trim().isEmpty()
                ? "this route" : routeLabel.trim();
        return "Removing this link only detaches the bus from " + label
                + ". The bus itself stays saved in your local app.";
    }

    @NonNull
    public static String deleteConfirmTitle(@Nullable String busName) {
        String label = busName == null || busName.trim().isEmpty() ? "this bus" : busName.trim();
        return "Delete " + label + "?";
    }
}
