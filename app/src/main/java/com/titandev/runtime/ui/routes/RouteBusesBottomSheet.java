package com.titandev.runtime.ui.routes;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.recyclerview.widget.LinearLayoutManager;

import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialogFragment;
import com.google.android.material.snackbar.Snackbar;
import com.titandev.runtime.R;
import com.titandev.runtime.RunTimeApplication;
import com.titandev.runtime.data.local.AppDatabase;
import com.titandev.runtime.data.local.AppExecutors;
import com.titandev.runtime.data.local.BusRouteRepository;
import com.titandev.runtime.data.local.entity.BusEntity;
import com.titandev.runtime.data.local.entity.BusRouteEntity;
import com.titandev.runtime.data.local.entity.RouteEntity;
import com.titandev.runtime.data.local.entity.StopEntity;
import com.titandev.runtime.data.local.entity.TripEntity;
import com.titandev.runtime.databinding.SheetRouteBusesBinding;
import com.titandev.runtime.domain.Operator;
import com.titandev.runtime.domain.ScheduleEvidence;
import com.titandev.runtime.domain.ServiceClass;
import com.titandev.runtime.ui.corridor.AddBusBottomSheet;

import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Bottom sheet for discovering and managing saved buses from a route. Uses the existing
 * {@code buses} and {@code bus_routes} tables: a bus can stay linked to several routes, and
 * attach/detach actions only touch the current route link.
 */
public class RouteBusesBottomSheet extends BottomSheetDialogFragment {

    private static final String ARG_ROUTE_ID = "arg_route_id";
    private static final String CHILD_BUS_SHEET_TAG = "route_bus_edit_sheet";

    private SheetRouteBusesBinding binding;
    private RouteBusesAdapter adapter;
    private AppDatabase database;
    private AppExecutors executors;
    private String routeId = "";

    private List<BusEntity> allBuses = Collections.emptyList();
    private List<BusRouteEntity> allLinks = Collections.emptyList();
    private List<RouteEntity> allRoutes = Collections.emptyList();
    private List<StopEntity> allStops = Collections.emptyList();
    private List<TripEntity> completedTrips = Collections.emptyList();

    public static RouteBusesBottomSheet newInstance(@NonNull String routeId) {
        RouteBusesBottomSheet sheet = new RouteBusesBottomSheet();
        Bundle args = new Bundle();
        args.putString(ARG_ROUTE_ID, routeId);
        sheet.setArguments(args);
        return sheet;
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        binding = SheetRouteBusesBinding.inflate(inflater, container, false);
        return binding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        Bundle args = getArguments();
        routeId = args != null ? args.getString(ARG_ROUTE_ID, "") : "";
        if (routeId == null) {
            routeId = "";
        }

        final int baseBottomPadding = binding.getRoot().getPaddingBottom();
        ViewCompat.setOnApplyWindowInsetsListener(binding.getRoot(), (v, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(
                    v.getPaddingLeft(),
                    v.getPaddingTop(),
                    v.getPaddingRight(),
                    baseBottomPadding + bars.bottom);
            return insets;
        });
        ViewCompat.requestApplyInsets(binding.getRoot());

        RunTimeApplication app = (RunTimeApplication) requireActivity().getApplication();
        database = app.getDatabase();
        executors = app.getExecutors();

        adapter = new RouteBusesAdapter(new RouteBusesAdapter.Listener() {
            @Override
            public void onToggleLink(@NonNull BusEntity bus, boolean linked) {
                updateBusRouteLink(bus, linked);
            }

            @Override
            public void onEditBus(@NonNull BusEntity bus) {
                showBusEditor(bus);
            }
        });
        binding.rvRouteBuses.setLayoutManager(new LinearLayoutManager(requireContext()));
        binding.rvRouteBuses.setAdapter(adapter);
        binding.btnAddNewBus.setOnClickListener(v -> showBusEditor(null));

        getChildFragmentManager().setFragmentResultListener(
                AddBusBottomSheet.RESULT_KEY,
                getViewLifecycleOwner(),
                (requestKey, result) -> handleBusSheetResult(result));

        database.busDao().observeAllBuses().observe(getViewLifecycleOwner(), buses -> {
            allBuses = buses != null ? buses : Collections.emptyList();
            render();
        });
        database.busDao().observeAllBusRoutes().observe(getViewLifecycleOwner(), links -> {
            allLinks = links != null ? links : Collections.emptyList();
            render();
        });
        database.routeDao().observeAllRoutes().observe(getViewLifecycleOwner(), routes -> {
            allRoutes = routes != null ? routes : Collections.emptyList();
            render();
        });
        database.stopDao().observeAllStops().observe(getViewLifecycleOwner(), stops -> {
            allStops = stops != null ? stops : Collections.emptyList();
            render();
        });
        database.tripDao().observeCompletedTripsForSchedule().observe(
                getViewLifecycleOwner(), trips -> {
                    completedTrips = trips != null ? trips : Collections.emptyList();
                    render();
                });
    }

    @Override
    public void onStart() {
        super.onStart();
        if (getDialog() != null) {
            View sheet = getDialog().findViewById(
                    com.google.android.material.R.id.design_bottom_sheet);
            if (sheet != null) {
                BottomSheetBehavior<View> behavior = BottomSheetBehavior.from(sheet);
                behavior.setSkipCollapsed(true);
                behavior.setState(BottomSheetBehavior.STATE_EXPANDED);
            }
        }
    }

    private void render() {
        if (binding == null || !isAdded()) {
            return;
        }
        Map<String, RouteEntity> routesById = new HashMap<>();
        for (RouteEntity route : allRoutes) {
            if (route != null && route.routeId != null) {
                routesById.put(route.routeId, route);
            }
        }
        Map<String, StopEntity> stopsById = new HashMap<>();
        for (StopEntity stop : allStops) {
            if (stop != null && stop.stopId != null) {
                stopsById.put(stop.stopId, stop);
            }
        }
        String currentRouteLabel = RouteScheduleFormatter.routeLabel(
                routeId, routesById, stopsById);
        binding.tvBusesRouteLabel.setText(currentRouteLabel);

        Map<Long, Set<String>> routeIdsByBus = new HashMap<>();
        for (BusRouteEntity link : allLinks) {
            if (link == null || link.routeId == null) {
                continue;
            }
            Set<String> routeIds = routeIdsByBus.get(link.busId);
            if (routeIds == null) {
                routeIds = new LinkedHashSet<>();
                routeIdsByBus.put(link.busId, routeIds);
            }
            routeIds.add(link.routeId);
        }

        boolean empty = allBuses.isEmpty();
        binding.emptyBusesState.setVisibility(empty ? View.VISIBLE : View.GONE);
        binding.rvRouteBuses.setVisibility(empty ? View.GONE : View.VISIBLE);

        List<ScheduleEvidence.TripObservation> observations = buildObservations();
        ZoneId zoneId = ZoneId.systemDefault();
        List<RouteBusesAdapter.Item> items = new ArrayList<>();
        for (BusEntity bus : allBuses) {
            if (bus == null) {
                continue;
            }
            Set<String> linkedRouteIds = routeIdsByBus.get(bus.busId);
            boolean linkedToCurrent = linkedRouteIds != null
                    && linkedRouteIds.contains(routeId);
            String routesLabel;
            if (linkedRouteIds == null || linkedRouteIds.isEmpty()) {
                routesLabel = getString(R.string.routes_buses_no_routes);
            } else {
                List<String> labels = new ArrayList<>();
                for (String linkedRouteId : linkedRouteIds) {
                    labels.add(RouteScheduleFormatter.routeLabel(
                            linkedRouteId, routesById, stopsById));
                }
                routesLabel = getString(
                        R.string.routes_buses_on_routes_format,
                        android.text.TextUtils.join(", ", labels));
            }

            String scheduleSummary = null;
            if (linkedToCurrent && !routeId.trim().isEmpty()) {
                ScheduleEvidence.BusScheduleState state = ScheduleEvidence.evaluateBus(
                        routeId,
                        bus.busId,
                        bus.serviceClass,
                        bus.usualDepartureMinuteOfDay,
                        observations,
                        zoneId);
                scheduleSummary = RouteScheduleFormatter.scheduleSummary(
                        requireContext(), state);
            }
            items.add(new RouteBusesAdapter.Item(
                    bus, linkedToCurrent, routesLabel, scheduleSummary));
        }
        adapter.submitItems(items);
    }

    @NonNull
    private List<ScheduleEvidence.TripObservation> buildObservations() {
        List<ScheduleEvidence.TripObservation> observations = new ArrayList<>();
        for (TripEntity trip : completedTrips) {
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

    private void showBusEditor(@Nullable BusEntity existing) {
        if (binding == null || !isAdded()) {
            return;
        }
        Map<String, RouteEntity> routesById = new HashMap<>();
        for (RouteEntity route : allRoutes) {
            if (route != null && route.routeId != null) {
                routesById.put(route.routeId, route);
            }
        }
        Map<String, StopEntity> stopsById = new HashMap<>();
        for (StopEntity stop : allStops) {
            if (stop != null && stop.stopId != null) {
                stopsById.put(stop.stopId, stop);
            }
        }
        List<String> optionIds = new ArrayList<>();
        List<String> optionLabels = new ArrayList<>();
        for (RouteEntity route : allRoutes) {
            if (route == null || route.routeId == null || route.routeId.trim().isEmpty()) {
                continue;
            }
            optionIds.add(route.routeId);
            optionLabels.add(RouteScheduleFormatter.routeLabel(
                    route.routeId, routesById, stopsById));
        }

        Set<String> selectedIds = new LinkedHashSet<>();
        if (existing != null) {
            for (BusRouteEntity link : allLinks) {
                if (link != null && link.busId == existing.busId
                        && link.routeId != null && !link.routeId.trim().isEmpty()) {
                    selectedIds.add(link.routeId);
                }
            }
        } else if (!routeId.trim().isEmpty()) {
            selectedIds.add(routeId);
        }

        String currentRouteLabel = RouteScheduleFormatter.routeLabel(
                routeId, routesById, stopsById);
        AddBusBottomSheet.newInstanceForRouteManagement(
                        existing,
                        currentRouteLabel,
                        new ArrayList<>(selectedIds),
                        optionIds,
                        optionLabels)
                .show(getChildFragmentManager(), CHILD_BUS_SHEET_TAG);
    }

    private void updateBusRouteLink(@NonNull BusEntity bus, boolean linked) {
        String targetRouteId = routeId;
        executors.diskIO().execute(() -> {
            try {
                BusRouteRepository.setBusRouteLinked(
                        database, bus.busId, targetRouteId, linked);
                runOnUiIfActive(() -> showMessage(R.string.routes_bus_link_updated));
            } catch (Exception e) {
                runOnUiIfActive(() -> showMessage(R.string.routes_bus_link_failed));
            }
        });
    }

    private void handleBusSheetResult(@NonNull Bundle result) {
        String name = result.getString(AddBusBottomSheet.KEY_DISPLAY_NAME);
        if (name == null || name.trim().isEmpty()) {
            return;
        }
        final long existingBusId = result.getLong(AddBusBottomSheet.KEY_BUS_ID, 0L);
        final String fleet = trimToNull(result.getString(AddBusBottomSheet.KEY_FLEET));
        final String notes = trimToNull(result.getString(AddBusBottomSheet.KEY_NOTES));

        Operator operator = Operator.KSRTC;
        String operatorName = result.getString(AddBusBottomSheet.KEY_OPERATOR);
        if (operatorName != null) {
            try {
                operator = Operator.valueOf(operatorName);
            } catch (IllegalArgumentException ignored) {
                // Fall back to KSRTC if a malformed value arrives.
            }
        }
        ServiceClass serviceClass = ServiceClass.ORD;
        String serviceName = result.getString(AddBusBottomSheet.KEY_SERVICE_CLASS);
        if (serviceName != null) {
            try {
                serviceClass = ServiceClass.valueOf(serviceName);
            } catch (IllegalArgumentException ignored) {
                // Fall back to ORD if a malformed value arrives.
            }
        }
        int departureValue = result.getInt(AddBusBottomSheet.KEY_DEPARTURE_MINUTE, -1);
        Integer departureMinute = (departureValue >= 0 && departureValue < 24 * 60)
                ? departureValue : null;
        ArrayList<String> routeIds = result.getStringArrayList(AddBusBottomSheet.KEY_ROUTE_IDS);

        final BusEntity draft = new BusEntity(
                name.trim(),
                fleet,
                operator,
                serviceClass,
                departureMinute,
                notes);
        executors.diskIO().execute(() -> {
            try {
                BusRouteRepository.saveBusWithRoutes(
                        database, existingBusId, draft, routeIds);
                runOnUiIfActive(() -> showMessage(R.string.routes_bus_saved));
            } catch (Exception e) {
                runOnUiIfActive(() -> showMessage(R.string.routes_bus_save_failed));
            }
        });
    }

    private void runOnUiIfActive(@NonNull Runnable action) {
        executors.mainThread().execute(() -> {
            if (binding == null || !isAdded()) {
                return;
            }
            action.run();
        });
    }

    private void showMessage(int stringRes) {
        if (binding == null) {
            return;
        }
        Snackbar.make(binding.getRoot(), stringRes, Snackbar.LENGTH_SHORT).show();
    }

    @Nullable
    private static String trimToNull(@Nullable String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        binding = null;
    }
}
