package com.titandev.runtime.ui.routes;

import android.content.Intent;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.LinearLayoutManager;

import com.titandev.runtime.R;
import com.titandev.runtime.RunTimeApplication;
import com.titandev.runtime.data.local.AppDatabase;
import com.titandev.runtime.data.local.entity.BusEntity;
import com.titandev.runtime.data.local.entity.BusRouteEntity;
import com.titandev.runtime.data.local.entity.RouteEntity;
import com.titandev.runtime.data.local.entity.RouteStopEntity;
import com.titandev.runtime.data.local.entity.StopEntity;
import com.titandev.runtime.data.local.entity.TripEntity;
import com.titandev.runtime.databinding.FragmentRoutesBinding;
import com.titandev.runtime.domain.Operator;
import com.titandev.runtime.domain.RouteDiscovery;
import com.titandev.runtime.domain.ScheduleEvidence;
import com.titandev.runtime.domain.ServiceClass;
import com.titandev.runtime.ui.corridor.AddCorridorActivity;
import com.titandev.runtime.ui.home.RouteAdapter;
import com.titandev.runtime.ui.search.SearchActivity;
import com.titandev.runtime.ui.timeline.TimelineActivity;

import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Routes bottom-navigation destination: saved route discovery, bus association and honest local
 * schedule evidence. It only reads data already stored on the device and never preloads routes.
 */
public class RoutesFragment extends Fragment {

    private FragmentRoutesBinding binding;
    private RouteAdapter routeAdapter;
    private AppDatabase database;

    private List<RouteEntity> allRoutes = Collections.emptyList();
    private List<StopEntity> allStops = Collections.emptyList();
    private List<RouteStopEntity> allRouteStops = Collections.emptyList();
    private List<BusEntity> allBuses = Collections.emptyList();
    private List<BusRouteEntity> allLinks = Collections.emptyList();
    private List<TripEntity> completedTrips = Collections.emptyList();

    private RouteDiscovery.Query activeQuery = RouteDiscovery.Query.empty();

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        binding = FragmentRoutesBinding.inflate(inflater, container, false);
        return binding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        binding.topBar.tvHeaderTitle.setText(R.string.routes_title);
        binding.topBar.tvHeaderSubtitle.setText(R.string.routes_subtitle);
        binding.topBar.tvHeaderSubtitle.setVisibility(View.VISIBLE);

        routeAdapter = new RouteAdapter(route -> {
            Intent intent = new Intent(requireContext(), TimelineActivity.class);
            intent.putExtra(TimelineActivity.EXTRA_ROUTE_ID, route.routeId);
            startActivity(intent);
        });
        routeAdapter.setOnRouteEditClickListener(route -> {
            Intent intent = new Intent(requireContext(), AddCorridorActivity.class);
            intent.putExtra(AddCorridorActivity.EXTRA_ROUTE_ID, route.routeId);
            startActivity(intent);
        });
        routeAdapter.setOnRouteBusesClickListener(route ->
                RouteBusesBottomSheet.newInstance(route.routeId)
                        .show(getParentFragmentManager(), "route_buses_sheet"));

        binding.rvRoutes.setLayoutManager(new LinearLayoutManager(requireContext()));
        binding.rvRoutes.setAdapter(routeAdapter);

        binding.fabAddRoute.setOnClickListener(v ->
                startActivity(new Intent(requireContext(), AddCorridorActivity.class)));
        binding.btnRoutesOpenSearch.setOnClickListener(v ->
                startActivity(SearchActivity.createIntent(requireContext(), R.id.nav_routes)));
        binding.btnRoutesSearch.setOnClickListener(v -> applyFilters());
        binding.btnRoutesClear.setOnClickListener(v -> clearFilters());
        binding.etRoutesDeparture.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                applyFilters();
                return true;
            }
            return false;
        });

        database = ((RunTimeApplication) requireActivity().getApplication()).getDatabase();
        database.routeDao().observeAllRoutes().observe(getViewLifecycleOwner(), routes -> {
            allRoutes = routes != null ? routes : Collections.emptyList();
            renderRoutes();
        });
        database.stopDao().observeAllStops().observe(getViewLifecycleOwner(), stops -> {
            allStops = stops != null ? stops : Collections.emptyList();
            renderRoutes();
        });
        database.routeDao().observeAllRouteStops().observe(
                getViewLifecycleOwner(), routeStops -> {
                    allRouteStops = routeStops != null ? routeStops : Collections.emptyList();
                    renderRoutes();
                });
        database.busDao().observeAllBuses().observe(getViewLifecycleOwner(), buses -> {
            allBuses = buses != null ? buses : Collections.emptyList();
            renderRoutes();
        });
        database.busDao().observeAllBusRoutes().observe(getViewLifecycleOwner(), links -> {
            allLinks = links != null ? links : Collections.emptyList();
            renderRoutes();
        });
        database.tripDao().observeCompletedTripsForSchedule().observe(
                getViewLifecycleOwner(), trips -> {
                    completedTrips = trips != null ? trips : Collections.emptyList();
                    renderRoutes();
                });
    }

    private void applyFilters() {
        if (binding == null) {
            return;
        }
        binding.tilRoutesDeparture.setError(null);
        String departureText = textOf(binding.etRoutesDeparture);
        Integer departureMinute = null;
        if (!departureText.isEmpty()) {
            departureMinute = ScheduleEvidence.parseMinuteOfDay(departureText);
            if (departureMinute == null) {
                binding.tilRoutesDeparture.setError(
                        getString(R.string.add_bus_departure_invalid));
                binding.etRoutesDeparture.requestFocus();
                return;
            }
        }

        activeQuery = new RouteDiscovery.Query(
                trimToNull(textOf(binding.etRoutesFrom)),
                trimToNull(textOf(binding.etRoutesTo)),
                selectedOperator(),
                selectedServiceClass(),
                trimToNull(textOf(binding.etRoutesBus)),
                departureMinute,
                RouteDiscovery.DEFAULT_DEPARTURE_WINDOW_MINUTES);
        binding.btnRoutesClear.setVisibility(
                RouteDiscovery.hasAnyFilter(activeQuery) ? View.VISIBLE : View.GONE);
        renderRoutes();
    }

    private void clearFilters() {
        if (binding == null) {
            return;
        }
        binding.etRoutesFrom.setText("");
        binding.etRoutesTo.setText("");
        binding.etRoutesBus.setText("");
        binding.etRoutesDeparture.setText("");
        binding.tilRoutesDeparture.setError(null);
        binding.chipGroupRoutesOperator.check(R.id.chip_routes_operator_all);
        binding.chipGroupRoutesService.check(R.id.chip_routes_service_all);
        activeQuery = RouteDiscovery.Query.empty();
        binding.btnRoutesClear.setVisibility(View.GONE);
        renderRoutes();
    }

    @Nullable
    private Operator selectedOperator() {
        int checkedId = binding.chipGroupRoutesOperator.getCheckedChipId();
        if (checkedId == R.id.chip_routes_operator_ksrtc) {
            return Operator.KSRTC;
        }
        if (checkedId == R.id.chip_routes_operator_private) {
            return Operator.PRIVATE;
        }
        if (checkedId == R.id.chip_routes_operator_other) {
            return Operator.OTHER;
        }
        return null;
    }

    @Nullable
    private ServiceClass selectedServiceClass() {
        int checkedId = binding.chipGroupRoutesService.getCheckedChipId();
        if (checkedId == R.id.chip_routes_service_ord) {
            return ServiceClass.ORD;
        }
        if (checkedId == R.id.chip_routes_service_fsls) {
            return ServiceClass.FSLS;
        }
        if (checkedId == R.id.chip_routes_service_ls) {
            return ServiceClass.LS;
        }
        if (checkedId == R.id.chip_routes_service_fp) {
            return ServiceClass.FP;
        }
        if (checkedId == R.id.chip_routes_service_tt) {
            return ServiceClass.TT;
        }
        if (checkedId == R.id.chip_routes_service_sf) {
            return ServiceClass.SF;
        }
        return null;
    }

    private void renderRoutes() {
        if (binding == null) {
            return;
        }

        Map<String, StopEntity> stopMap = new HashMap<>();
        for (StopEntity stop : allStops) {
            if (stop != null && stop.stopId != null) {
                stopMap.put(stop.stopId, stop);
            }
        }
        Map<Long, BusEntity> busMap = new HashMap<>();
        for (BusEntity bus : allBuses) {
            if (bus != null) {
                busMap.put(bus.busId, bus);
            }
        }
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

        Map<String, List<BusEntity>> linkedBusesByRoute = new HashMap<>();
        for (Map.Entry<Long, Set<String>> entry : routeIdsByBus.entrySet()) {
            BusEntity bus = busMap.get(entry.getKey());
            if (bus == null) {
                continue;
            }
            for (String routeId : entry.getValue()) {
                List<BusEntity> buses = linkedBusesByRoute.get(routeId);
                if (buses == null) {
                    buses = new ArrayList<>();
                    linkedBusesByRoute.put(routeId, buses);
                }
                buses.add(bus);
            }
        }

        Map<String, RouteDiscovery.RouteSummary> summariesById = new LinkedHashMap<>();
        Map<String, RouteEntity> routeById = new LinkedHashMap<>();
        for (RouteEntity route : allRoutes) {
            if (route == null || route.routeId == null) {
                continue;
            }
            routeById.put(route.routeId, route);
            StopEntity origin = stopMap.get(route.originStopId);
            StopEntity destination = stopMap.get(route.destinationStopId);
            List<RouteDiscovery.BusSummary> busSummaries = new ArrayList<>();
            List<BusEntity> linkedBuses = linkedBusesByRoute.get(route.routeId);
            if (linkedBuses != null) {
                for (BusEntity bus : linkedBuses) {
                    busSummaries.add(new RouteDiscovery.BusSummary(
                            bus.busId,
                            bus.displayName,
                            bus.fleetOrRegNumber,
                            bus.operator,
                            bus.serviceClass,
                            bus.usualDepartureMinuteOfDay));
                }
            }
            summariesById.put(route.routeId, new RouteDiscovery.RouteSummary(
                    route.routeId,
                    route.routeName,
                    toStopSummary(origin, route.originStopId),
                    toStopSummary(destination, route.destinationStopId),
                    busSummaries));
        }

        RouteDiscovery.Result discovery = RouteDiscovery.discover(
                new ArrayList<>(summariesById.values()), activeQuery);

        Map<String, List<RouteStopEntity>> routeStopsByRoute = new HashMap<>();
        for (RouteStopEntity routeStop : allRouteStops) {
            if (routeStop == null || routeStop.routeId == null) {
                continue;
            }
            List<RouteStopEntity> list = routeStopsByRoute.get(routeStop.routeId);
            if (list == null) {
                list = new ArrayList<>();
                routeStopsByRoute.put(routeStop.routeId, list);
            }
            list.add(routeStop);
        }

        List<ScheduleEvidence.TripObservation> observations = buildObservations();
        ZoneId zoneId = ZoneId.systemDefault();
        List<RouteEntity> filteredRoutes = new ArrayList<>();
        Map<String, String> busLabelsByRoute = new HashMap<>();
        Map<String, ServiceClass> serviceClassByRoute = new HashMap<>();
        Set<String> mixedServiceClassRoutes = new HashSet<>();
        Map<String, String> scheduleSummaryByRoute = new HashMap<>();

        for (RouteDiscovery.MatchedRoute matched : discovery.routes) {
            RouteEntity route = routeById.get(matched.route.routeId);
            if (route == null) {
                continue;
            }
            filteredRoutes.add(route);

            List<String> busNames = new ArrayList<>();
            Set<ServiceClass> classes = new HashSet<>();
            List<String> scheduleLines = new ArrayList<>();
            for (RouteDiscovery.BusSummary bus : matched.matchingBuses) {
                String name = bus.displayName != null ? bus.displayName.trim() : "";
                if (!name.isEmpty() && !busNames.contains(name)) {
                    busNames.add(name);
                }
                if (bus.serviceClass != null) {
                    classes.add(bus.serviceClass);
                }
                ScheduleEvidence.BusScheduleState state = ScheduleEvidence.evaluateBus(
                        route.routeId,
                        bus.busId,
                        bus.serviceClass,
                        bus.usualDepartureMinuteOfDay,
                        observations,
                        zoneId);
                scheduleLines.add(getString(
                        R.string.routes_bus_schedule_line_format,
                        RouteScheduleFormatter.busLabel(bus),
                        RouteScheduleFormatter.scheduleSummary(requireContext(), state)));
            }
            if (!busNames.isEmpty()) {
                busLabelsByRoute.put(route.routeId,
                        android.text.TextUtils.join(", ", busNames));
            }
            if (classes.size() == 1) {
                serviceClassByRoute.put(route.routeId, classes.iterator().next());
            } else if (classes.size() > 1) {
                mixedServiceClassRoutes.add(route.routeId);
            }
            if (scheduleLines.isEmpty()) {
                scheduleSummaryByRoute.put(route.routeId,
                        getString(R.string.routes_no_buses_attached));
            } else {
                scheduleSummaryByRoute.put(route.routeId,
                        android.text.TextUtils.join("\n", scheduleLines));
            }
        }

        routeAdapter.submitData(
                filteredRoutes,
                stopMap,
                busLabelsByRoute,
                serviceClassByRoute,
                mixedServiceClassRoutes,
                routeStopsByRoute,
                scheduleSummaryByRoute);

        if (filteredRoutes.isEmpty()) {
            binding.rvRoutes.setVisibility(View.GONE);
            binding.emptyRoutesCard.setVisibility(View.VISIBLE);
            boolean noMatches = !allRoutes.isEmpty()
                    && RouteDiscovery.hasAnyFilter(activeQuery);
            if (noMatches) {
                binding.tvRoutesEmptyTitle.setText(R.string.routes_no_matches_title);
                binding.tvRoutesEmptyBody.setText(R.string.routes_no_matches_body);
            } else {
                binding.tvRoutesEmptyTitle.setText(R.string.routes_empty_title);
                binding.tvRoutesEmptyBody.setText(R.string.routes_empty_body);
            }
        } else {
            binding.emptyRoutesCard.setVisibility(View.GONE);
            binding.rvRoutes.setVisibility(View.VISIBLE);
        }
    }

    @NonNull
    private RouteDiscovery.StopSummary toStopSummary(@Nullable StopEntity stop,
                                                     @Nullable String fallbackStopId) {
        if (stop == null) {
            return new RouteDiscovery.StopSummary(fallbackStopId, "", null);
        }
        return new RouteDiscovery.StopSummary(
                stop.stopId, stop.stopName, stop.stopCode);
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

    @NonNull
    private static String textOf(@Nullable android.widget.EditText editText) {
        if (editText == null || editText.getText() == null) {
            return "";
        }
        return editText.getText().toString().trim();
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
