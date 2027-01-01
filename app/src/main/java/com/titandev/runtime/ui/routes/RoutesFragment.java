package com.titandev.runtime.ui.routes;

import android.content.Intent;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.LinearLayoutManager;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.snackbar.Snackbar;
import com.titandev.runtime.R;
import com.titandev.runtime.RunTimeApplication;
import com.titandev.runtime.data.local.AppDatabase;
import com.titandev.runtime.data.local.CorridorSaveRepository;
import com.titandev.runtime.data.local.RouteUsageGuard;
import com.titandev.runtime.data.local.entity.BusEntity;
import com.titandev.runtime.data.local.entity.BusRouteEntity;
import com.titandev.runtime.data.local.entity.RouteEntity;
import com.titandev.runtime.data.local.entity.RouteStopEntity;
import com.titandev.runtime.data.local.entity.StopEntity;
import com.titandev.runtime.data.local.entity.TripEntity;
import com.titandev.runtime.databinding.FragmentRoutesBinding;
import com.titandev.runtime.databinding.ItemRoutesActiveChipBinding;
import com.titandev.runtime.domain.Operator;
import com.titandev.runtime.domain.RouteDiscovery;
import com.titandev.runtime.domain.ScheduleEvidence;
import com.titandev.runtime.domain.ServiceClass;
import com.titandev.runtime.tracking.TrackingRecoveryStore;
import com.titandev.runtime.tracking.TrackingSessionStore;
import com.titandev.runtime.ui.RunTimeTypography;
import com.titandev.runtime.ui.corridor.AddCorridorActivity;
import com.titandev.runtime.ui.timeline.TimelineActivity;
import com.titandev.runtime.ui.widget.RunTimeConfirmDialog;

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
 * Routes bottom-navigation destination: saved route discovery, search/filter controls, route
 * cards with honest local schedule evidence, bus association and guarded route deletion.
 */
public class RoutesFragment extends Fragment {

    private FragmentRoutesBinding binding;
    private RoutesCardAdapter cardAdapter;
    private AppDatabase database;
    private com.titandev.runtime.data.local.AppExecutors executors;

    private List<RouteEntity> allRoutes = Collections.emptyList();
    private List<StopEntity> allStops = Collections.emptyList();
    private List<RouteStopEntity> allRouteStops = Collections.emptyList();
    private List<BusEntity> allBuses = Collections.emptyList();
    private List<BusRouteEntity> allLinks = Collections.emptyList();
    private List<TripEntity> allTrips = Collections.emptyList();
    private List<TripEntity> completedTrips = Collections.emptyList();

    private String searchText = "";
    private String sourceText = "";
    private String destinationText = "";
    private RouteDiscovery.TimeBucket timeBucket = RouteDiscovery.TimeBucket.ANY;
    @Nullable
    private Operator selectedOperator;
    private final Set<ServiceClass> selectedServiceClasses = new LinkedHashSet<>();

    private boolean suppressFilterListeners;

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
        RunTimeTypography.apply(binding.tvRoutesTitle,
                R.font.dm_sans_medium, 22f, 28f, -0.018f, false);
        RunTimeTypography.apply(binding.tvRoutesSubtitle,
                R.font.dm_sans_regular, 14f, 20f, 0f, false);

        RunTimeApplication app = (RunTimeApplication) requireActivity().getApplication();
        database = app.getDatabase();
        executors = app.getExecutors();

        cardAdapter = new RoutesCardAdapter(new RoutesCardAdapter.Listener() {
            @Override
            public void onOpenRoute(@NonNull RouteEntity route) {
                Intent intent = new Intent(requireContext(), TimelineActivity.class);
                intent.putExtra(TimelineActivity.EXTRA_ROUTE_ID, route.routeId);
                startActivity(intent);
            }

            @Override
            public void onViewBuses(@NonNull RouteEntity route) {
                openRouteBuses(route);
            }

            @Override
            public void onManageBuses(@NonNull RouteEntity route) {
                openRouteBuses(route);
            }

            @Override
            public void onEditRoute(@NonNull RouteEntity route) {
                Intent intent = new Intent(requireContext(), AddCorridorActivity.class);
                intent.putExtra(AddCorridorActivity.EXTRA_ROUTE_ID, route.routeId);
                startActivity(intent);
            }

            @Override
            public void onDeleteRoute(@NonNull RouteEntity route) {
                confirmDeleteRoute(route);
            }
        });

        binding.rvRoutes.setLayoutManager(new LinearLayoutManager(requireContext()));
        binding.rvRoutes.setItemAnimator(null);
        binding.rvRoutes.setAdapter(cardAdapter);

        binding.fabAddRoute.setOnClickListener(v -> openAddRoute(false));
        binding.btnEmptyAddRoute.setOnClickListener(v -> openAddRoute(false));
        binding.btnExploreOffline.setOnClickListener(v -> openAddRoute(true));
        binding.btnEmptyClearFilters.setOnClickListener(v -> clearAllFilters());
        binding.btnClearAllFilters.setOnClickListener(v -> clearAllFilters());
        binding.btnRoutesFilterToggle.setOnClickListener(v -> toggleFilterSheet());

        binding.etRoutesSearch.addTextChangedListener(new SimpleTextWatcher() {
            @Override
            public void afterTextChanged(Editable s) {
                searchText = s != null ? s.toString() : "";
                if (suppressFilterListeners) {
                    return;
                }
                binding.btnRoutesClearSearch.setVisibility(
                        searchText.trim().isEmpty() ? View.GONE : View.VISIBLE);
                syncQueryAndRender();
            }
        });
        binding.btnRoutesClearSearch.setOnClickListener(v -> binding.etRoutesSearch.setText(""));
        binding.etRoutesSearch.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_SEARCH && binding != null) {
                binding.etRoutesSearch.clearFocus();
                return true;
            }
            return false;
        });

        binding.etFilterSource.addTextChangedListener(new SimpleTextWatcher() {
            @Override
            public void afterTextChanged(Editable s) {
                if (suppressFilterListeners) {
                    return;
                }
                sourceText = s != null ? s.toString() : "";
                syncQueryAndRender();
            }
        });
        binding.etFilterDest.addTextChangedListener(new SimpleTextWatcher() {
            @Override
            public void afterTextChanged(Editable s) {
                if (suppressFilterListeners) {
                    return;
                }
                destinationText = s != null ? s.toString() : "";
                syncQueryAndRender();
            }
        });

        binding.rowFilterTime.setOnClickListener(v -> showTimeBucketPicker());
        binding.chipGroupFilterOperator.setOnCheckedStateChangeListener((group, checkedIds) -> {
            if (suppressFilterListeners) {
                return;
            }
            int checkedId = checkedIds.isEmpty() ? View.NO_ID : checkedIds.get(0);
            selectedOperator = operatorFromChipId(checkedId);
            syncQueryAndRender();
        });
        binding.chipGroupFilterService.setOnCheckedStateChangeListener((group, checkedIds) -> {
            if (suppressFilterListeners) {
                return;
            }
            selectedServiceClasses.clear();
            for (int id : checkedIds) {
                ServiceClass serviceClass = serviceClassFromChipId(id);
                if (serviceClass != null) {
                    selectedServiceClasses.add(serviceClass);
                }
            }
            syncQueryAndRender();
        });

        syncQueryAndRender();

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
        database.tripDao().observeAllTrips().observe(getViewLifecycleOwner(), trips -> {
            allTrips = trips != null ? trips : Collections.emptyList();
            renderRoutes();
        });
        database.tripDao().observeCompletedTripsForSchedule().observe(
                getViewLifecycleOwner(), trips -> {
                    completedTrips = trips != null ? trips : Collections.emptyList();
                    renderRoutes();
                });
    }

    private void openAddRoute(boolean openCatalogue) {
        Intent intent = new Intent(requireContext(), AddCorridorActivity.class);
        if (openCatalogue) {
            intent.putExtra(AddCorridorActivity.EXTRA_OPEN_CATALOGUE, true);
        }
        startActivity(intent);
    }

    private void openRouteBuses(@NonNull RouteEntity route) {
        RouteBusesBottomSheet.newInstance(route.routeId)
                .show(getParentFragmentManager(), "route_buses_sheet");
    }

    private void toggleFilterSheet() {
        if (binding == null) {
            return;
        }
        boolean show = binding.filterSheet.getVisibility() != View.VISIBLE;
        binding.filterSheet.setVisibility(show ? View.VISIBLE : View.GONE);
        binding.btnRoutesFilterToggle.setSelected(show);
    }

    private void showTimeBucketPicker() {
        if (binding == null) {
            return;
        }
        final RouteDiscovery.TimeBucket[] buckets = RouteDiscovery.TimeBucket.values();
        final CharSequence[] labels = new CharSequence[]{
                getString(R.string.routes_filter_time_any),
                getString(R.string.routes_filter_time_morning),
                getString(R.string.routes_filter_time_afternoon),
                getString(R.string.routes_filter_time_evening),
                getString(R.string.routes_filter_time_night)
        };
        int checked = 0;
        for (int i = 0; i < buckets.length; i++) {
            if (buckets[i] == timeBucket) {
                checked = i;
                break;
            }
        }
        AlertDialog dialog = new MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.routes_filter_time_label)
                .setSingleChoiceItems(labels, checked, (d, which) -> {
                    if (which >= 0 && which < buckets.length) {
                        timeBucket = buckets[which];
                        updateTimeBucketLabel();
                        syncQueryAndRender();
                    }
                    d.dismiss();
                })
                .setNegativeButton(R.string.manual_stop_cancel, null)
                .create();
        dialog.show();
    }

    private void updateTimeBucketLabel() {
        if (binding == null) {
            return;
        }
        int labelRes;
        switch (timeBucket) {
            case MORNING:
                labelRes = R.string.routes_filter_time_morning;
                break;
            case AFTERNOON:
                labelRes = R.string.routes_filter_time_afternoon;
                break;
            case EVENING:
                labelRes = R.string.routes_filter_time_evening;
                break;
            case NIGHT:
                labelRes = R.string.routes_filter_time_night;
                break;
            case ANY:
            default:
                labelRes = R.string.routes_filter_time_any;
                break;
        }
        binding.tvFilterTimeValue.setText(labelRes);
    }

    private void syncQueryAndRender() {
        if (binding == null) {
            return;
        }
        RouteDiscovery.RoutesTabQuery query = buildQuery();
        int activeCount = query.activeFilterCount();
        if (activeCount > 0) {
            binding.tvRoutesFilterCount.setVisibility(View.VISIBLE);
            binding.tvRoutesFilterCount.setText(
                    getString(R.string.routes_filter_count_format, activeCount));
        } else {
            binding.tvRoutesFilterCount.setVisibility(View.GONE);
            binding.tvRoutesFilterCount.setText("");
        }
        renderActiveFilterChips(query);
        binding.btnRoutesClearSearch.setVisibility(
                searchText.trim().isEmpty() ? View.GONE : View.VISIBLE);
        updateTimeBucketLabel();
        renderRoutes();
    }

    @NonNull
    private RouteDiscovery.RoutesTabQuery buildQuery() {
        return new RouteDiscovery.RoutesTabQuery(
                trimToNull(searchText),
                trimToNull(sourceText),
                trimToNull(destinationText),
                timeBucket,
                selectedOperator,
                selectedServiceClasses);
    }

    private void renderActiveFilterChips(@NonNull RouteDiscovery.RoutesTabQuery query) {
        if (binding == null) {
            return;
        }
        boolean hasFilters = query.hasActiveFilters();
        binding.activeFiltersRow.setVisibility(hasFilters ? View.VISIBLE : View.GONE);
        binding.chipGroupActiveFilters.removeAllViews();
        if (!hasFilters) {
            return;
        }
        String source = trimToNull(sourceText);
        if (source != null) {
            addActiveChip(getString(R.string.routes_filter_chip_from, source.trim()), () -> {
                setFilterSourceText("");
                syncQueryAndRender();
            });
        }
        String destination = trimToNull(destinationText);
        if (destination != null) {
            addActiveChip(getString(R.string.routes_filter_chip_to, destination.trim()), () -> {
                setFilterDestinationText("");
                syncQueryAndRender();
            });
        }
        if (timeBucket != RouteDiscovery.TimeBucket.ANY) {
            addActiveChip(timeBucketChipLabel(timeBucket), () -> {
                timeBucket = RouteDiscovery.TimeBucket.ANY;
                updateTimeBucketLabel();
                syncQueryAndRender();
            });
        }
        if (selectedOperator != null) {
            final Operator operator = selectedOperator;
            addActiveChip(operatorChipLabel(operator), () -> {
                selectedOperator = null;
                suppressFilterListeners = true;
                binding.chipGroupFilterOperator.check(R.id.chipOpAll);
                suppressFilterListeners = false;
                syncQueryAndRender();
            });
        }
        for (final ServiceClass serviceClass : new ArrayList<>(selectedServiceClasses)) {
            addActiveChip(serviceClassChipLabel(serviceClass), () -> {
                selectedServiceClasses.remove(serviceClass);
                suppressFilterListeners = true;
                setServiceChipChecked(serviceClass, false);
                suppressFilterListeners = false;
                syncQueryAndRender();
            });
        }
    }

    private void addActiveChip(@NonNull String label, @NonNull Runnable onRemove) {
        if (binding == null) {
            return;
        }
        ItemRoutesActiveChipBinding chipBinding = ItemRoutesActiveChipBinding.inflate(
                LayoutInflater.from(requireContext()), binding.chipGroupActiveFilters, false);
        chipBinding.tvRoutesActiveChipLabel.setText(label);
        chipBinding.getRoot().setOnClickListener(v -> onRemove.run());
        binding.chipGroupActiveFilters.addView(chipBinding.getRoot());
    }

    private void setServiceChipChecked(@NonNull ServiceClass serviceClass, boolean checked) {
        if (binding == null) {
            return;
        }
        int chipId = chipIdForServiceClass(serviceClass);
        if (chipId == View.NO_ID) {
            return;
        }
        View chip = binding.chipGroupFilterService.findViewById(chipId);
        if (chip instanceof android.widget.Checkable) {
            ((android.widget.Checkable) chip).setChecked(checked);
        }
    }

    private void setFilterSourceText(@NonNull String value) {
        suppressFilterListeners = true;
        binding.etFilterSource.setText(value);
        suppressFilterListeners = false;
        sourceText = value;
    }

    private void setFilterDestinationText(@NonNull String value) {
        suppressFilterListeners = true;
        binding.etFilterDest.setText(value);
        suppressFilterListeners = false;
        destinationText = value;
    }

    private void clearAllFilters() {
        if (binding == null) {
            return;
        }
        suppressFilterListeners = true;
        binding.etRoutesSearch.setText("");
        binding.etFilterSource.setText("");
        binding.etFilterDest.setText("");
        binding.chipGroupFilterOperator.check(R.id.chipOpAll);
        binding.chipGroupFilterService.clearCheck();
        suppressFilterListeners = false;
        searchText = "";
        sourceText = "";
        destinationText = "";
        timeBucket = RouteDiscovery.TimeBucket.ANY;
        selectedOperator = null;
        selectedServiceClasses.clear();
        syncQueryAndRender();
    }

    @NonNull
    private String timeBucketChipLabel(@NonNull RouteDiscovery.TimeBucket bucket) {
        switch (bucket) {
            case MORNING:
                return getString(R.string.routes_filter_time_chip_morning);
            case AFTERNOON:
                return getString(R.string.routes_filter_time_chip_afternoon);
            case EVENING:
                return getString(R.string.routes_filter_time_chip_evening);
            case NIGHT:
                return getString(R.string.routes_filter_time_chip_night);
            case ANY:
            default:
                return getString(R.string.routes_filter_time_any);
        }
    }

    @NonNull
    private String operatorChipLabel(@NonNull Operator operator) {
        if (operator == Operator.PRIVATE) {
            return getString(R.string.add_bus_operator_private);
        }
        if (operator == Operator.OTHER) {
            return getString(R.string.add_bus_operator_other);
        }
        return getString(R.string.add_bus_operator_ksrtc);
    }

    @NonNull
    private String serviceClassChipLabel(@NonNull ServiceClass serviceClass) {
        switch (serviceClass) {
            case ORD:
                return getString(R.string.routes_service_chip_ord);
            case FSLS:
                return getString(R.string.routes_service_chip_fsls);
            case LS:
                return getString(R.string.routes_service_chip_ls);
            case FP:
                return getString(R.string.routes_service_chip_fp);
            case TT:
                return getString(R.string.routes_service_chip_tt);
            case SF:
            default:
                return getString(R.string.routes_service_chip_sf);
        }
    }

    @Nullable
    private Operator operatorFromChipId(int checkedId) {
        if (checkedId == R.id.chipOpKsrtc) {
            return Operator.KSRTC;
        }
        if (checkedId == R.id.chipOpPrivate) {
            return Operator.PRIVATE;
        }
        if (checkedId == R.id.chipOpOther) {
            return Operator.OTHER;
        }
        return null;
    }

    @Nullable
    private ServiceClass serviceClassFromChipId(int checkedId) {
        if (checkedId == R.id.chipScOrd) {
            return ServiceClass.ORD;
        }
        if (checkedId == R.id.chipScFsls) {
            return ServiceClass.FSLS;
        }
        if (checkedId == R.id.chipScLs) {
            return ServiceClass.LS;
        }
        if (checkedId == R.id.chipScFp) {
            return ServiceClass.FP;
        }
        if (checkedId == R.id.chipScTt) {
            return ServiceClass.TT;
        }
        if (checkedId == R.id.chipScSf) {
            return ServiceClass.SF;
        }
        return null;
    }

    private int chipIdForServiceClass(@NonNull ServiceClass serviceClass) {
        switch (serviceClass) {
            case ORD:
                return R.id.chipScOrd;
            case FSLS:
                return R.id.chipScFsls;
            case LS:
                return R.id.chipScLs;
            case FP:
                return R.id.chipScFp;
            case TT:
                return R.id.chipScTt;
            case SF:
                return R.id.chipScSf;
            default:
                return View.NO_ID;
        }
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

        RouteDiscovery.RoutesTabQuery query = buildQuery();
        RouteDiscovery.Result discovery = RouteDiscovery.discoverTab(
                new ArrayList<>(summariesById.values()), query);

        List<ScheduleEvidence.TripObservation> observations = buildObservations();
        ZoneId zoneId = ZoneId.systemDefault();

        Set<String> historyRouteIds = new HashSet<>();
        List<TripEntity> recoverableTrips = new ArrayList<>();
        Map<Long, String> routeByTripId = new HashMap<>();
        for (TripEntity trip : allTrips) {
            if (trip == null) {
                continue;
            }
            if (trip.routeId != null && !trip.routeId.trim().isEmpty()) {
                historyRouteIds.add(trip.routeId);
                routeByTripId.put(trip.tripId, trip.routeId);
            }
            if (trip.getEffectiveStatus().isRecoverable()) {
                recoverableTrips.add(trip);
            }
        }
        TrackingRecoveryStore.LoadResult pendingResult =
                TrackingRecoveryStore.loadPendingRecoveries(requireContext());
        TrackingSessionStore.LiveSnapshot liveSnapshot =
                TrackingSessionStore.getCurrentSnapshot();

        List<RoutesCardAdapter.Item> items = new ArrayList<>();
        for (RouteDiscovery.MatchedRoute matched : discovery.routes) {
            RouteEntity route = routeById.get(matched.route.routeId);
            if (route == null) {
                continue;
            }
            StopEntity origin = stopMap.get(route.originStopId);
            StopEntity destination = stopMap.get(route.destinationStopId);
            String title = routeTitle(route, origin, destination);

            List<RouteStopEntity> routeStops = routeStopsByRoute.get(route.routeId);
            int stopCount = routeStops != null ? routeStops.size() : 0;
            List<BusEntity> linkedBuses = linkedBusesByRoute.get(route.routeId);
            int busCount = linkedBuses != null ? linkedBuses.size() : 0;
            String busStatus;
            if (busCount == 0) {
                busStatus = getString(R.string.routes_card_buses_none);
            } else if (busCount == 1) {
                busStatus = getString(R.string.routes_card_buses_one);
            } else {
                busStatus = getString(R.string.routes_card_buses_many, busCount);
            }
            String meta;
            if (route.totalDistanceKm > 0.0 && Double.isFinite(route.totalDistanceKm)) {
                meta = getString(
                        R.string.routes_card_meta_format,
                        stopCount,
                        getString(R.string.routes_card_distance_format, route.totalDistanceKm),
                        busStatus);
            } else {
                meta = getString(R.string.routes_card_meta_no_distance_format, stopCount, busStatus);
            }

            String evidence = routeEvidence(route, linkedBuses, observations, zoneId);
            boolean inUse = RouteUsageGuard.isRouteInUse(
                    route.routeId,
                    recoverableTrips,
                    pendingResult.pendingStates,
                    routeByTripId,
                    liveSnapshot);
            boolean hasHistory = historyRouteIds.contains(route.routeId);

            items.add(new RoutesCardAdapter.Item(
                    route, title, meta, evidence, busCount, inUse, hasHistory));
        }

        cardAdapter.submitItems(items);

        if (items.isEmpty()) {
            binding.rvRoutes.setVisibility(View.GONE);
            if (allRoutes.isEmpty()) {
                binding.noSavedState.setVisibility(View.VISIBLE);
                binding.noMatchingState.setVisibility(View.GONE);
            } else {
                binding.noSavedState.setVisibility(View.GONE);
                binding.noMatchingState.setVisibility(View.VISIBLE);
            }
        } else {
            binding.noSavedState.setVisibility(View.GONE);
            binding.noMatchingState.setVisibility(View.GONE);
            binding.rvRoutes.setVisibility(View.VISIBLE);
        }
    }

    @NonNull
    private String routeTitle(@NonNull RouteEntity route,
                              @Nullable StopEntity origin,
                              @Nullable StopEntity destination) {
        String originName = origin != null && origin.stopName != null
                ? origin.stopName.trim() : "";
        String destName = destination != null && destination.stopName != null
                ? destination.stopName.trim() : "";
        if (!originName.isEmpty() && !destName.isEmpty()) {
            return originName + " \u2192 " + destName;
        }
        if (!originName.isEmpty()) {
            return originName;
        }
        if (!destName.isEmpty()) {
            return destName;
        }
        if (route.routeName != null && !route.routeName.trim().isEmpty()) {
            return route.routeName.trim();
        }
        return route.routeId;
    }

    @NonNull
    private String routeEvidence(@NonNull RouteEntity route,
                                 @Nullable List<BusEntity> linkedBuses,
                                 @NonNull List<ScheduleEvidence.TripObservation> observations,
                                 @NonNull ZoneId zoneId) {
        if (linkedBuses != null) {
            for (BusEntity bus : linkedBuses) {
                if (bus != null && bus.usualDepartureMinuteOfDay != null
                        && bus.usualDepartureMinuteOfDay >= 0
                        && bus.usualDepartureMinuteOfDay < 24 * 60) {
                    return getString(
                            R.string.routes_evidence_usual_departure,
                            RouteScheduleFormatter.formatDeparture12Hour(
                                    bus.usualDepartureMinuteOfDay));
                }
            }
            for (BusEntity bus : linkedBuses) {
                if (bus == null) {
                    continue;
                }
                ScheduleEvidence.BusScheduleState state = ScheduleEvidence.evaluateBus(
                        route.routeId,
                        bus.busId,
                        bus.serviceClass,
                        bus.usualDepartureMinuteOfDay,
                        observations,
                        zoneId);
                Integer learned = state.learnedTypicalMinuteOfDay();
                if (learned != null) {
                    return getString(
                            R.string.routes_evidence_learned,
                            RouteScheduleFormatter.formatDeparture12Hour(learned),
                            state.evidenceTripCount());
                }
            }
        }
        return getString(R.string.routes_evidence_insufficient);
    }

    private void confirmDeleteRoute(@NonNull RouteEntity route) {
        if (binding == null) {
            return;
        }
        RunTimeConfirmDialog.show(
                requireContext(),
                getString(R.string.routes_delete_confirm_title),
                getString(R.string.routes_delete_confirm_message, routeTitle(
                        route,
                        findStop(route.originStopId),
                        findStop(route.destinationStopId))),
                getString(R.string.routes_delete_confirm_negative),
                getString(R.string.routes_delete_confirm_positive),
                () -> deleteRoute(route));
    }

    private void deleteRoute(@NonNull RouteEntity route) {
        if (binding == null) {
            return;
        }
        final String routeId = route.routeId;
        executors.diskIO().execute(() -> {
            CorridorSaveRepository.DeleteResult result = CorridorSaveRepository.deleteRoute(
                    requireContext().getApplicationContext(), database, routeId);
            if (binding == null) {
                return;
            }
            requireActivity().runOnUiThread(() -> {
                if (binding == null) {
                    return;
                }
                int messageRes;
                switch (result) {
                    case DELETED:
                        messageRes = R.string.routes_delete_deleted;
                        break;
                    case ROUTE_IN_USE:
                        messageRes = R.string.routes_delete_in_use;
                        break;
                    case ROUTE_HAS_HISTORY:
                        messageRes = R.string.routes_delete_has_history;
                        break;
                    case MISSING:
                        messageRes = R.string.routes_delete_missing;
                        break;
                    default:
                        messageRes = R.string.routes_delete_failed;
                        break;
                }
                Snackbar.make(binding.getRoot(), messageRes, Snackbar.LENGTH_SHORT).show();
            });
        });
    }

    @Nullable
    private StopEntity findStop(@Nullable String stopId) {
        if (stopId == null) {
            return null;
        }
        for (StopEntity stop : allStops) {
            if (stop != null && stopId.equals(stop.stopId)) {
                return stop;
            }
        }
        return null;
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

    @Nullable
    private static String trimToNull(@Nullable String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private abstract static class SimpleTextWatcher implements TextWatcher {
        @Override
        public void beforeTextChanged(CharSequence s, int start, int count, int after) {
        }

        @Override
        public void onTextChanged(CharSequence s, int start, int before, int count) {
        }
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        binding = null;
    }
}

