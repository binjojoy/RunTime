package com.titandev.runtime.ui.home;

import android.content.Intent;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.LinearLayoutManager;

import com.google.android.material.snackbar.Snackbar;
import com.titandev.runtime.MainActivity;
import com.titandev.runtime.R;
import com.titandev.runtime.RunTimeApplication;
import com.titandev.runtime.data.local.AppDatabase;
import com.titandev.runtime.data.local.AppPreferences;
import com.titandev.runtime.data.local.entity.BusEntity;
import com.titandev.runtime.data.local.entity.BusRouteEntity;
import com.titandev.runtime.data.local.entity.JourneySuggestionEntity;
import com.titandev.runtime.data.local.entity.RouteEntity;
import com.titandev.runtime.data.local.entity.RouteStopEntity;
import com.titandev.runtime.data.local.entity.StopEntity;
import com.titandev.runtime.data.local.entity.TripEntity;
import com.titandev.runtime.data.local.model.JourneySuggestionRow;
import com.titandev.runtime.data.local.model.TripHistoryRow;
import com.titandev.runtime.databinding.FragmentHomeBinding;
import com.titandev.runtime.domain.ServiceClass;
import com.titandev.runtime.domain.TripAnalytics;
import com.titandev.runtime.tracking.JourneyDetectionManager;
import com.titandev.runtime.tracking.JourneyDetectionRepository;
import com.titandev.runtime.ui.corridor.AddCorridorActivity;
import com.titandev.runtime.ui.history.HistoryFormats;
import com.titandev.runtime.ui.history.TripDetailBottomSheet;
import com.titandev.runtime.ui.history.TripHistoryAdapter;
import com.titandev.runtime.ui.settings.SettingsActivity;
import com.titandev.runtime.ui.timeline.TimelineActivity;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

public class HomeFragment extends Fragment {

    private FragmentHomeBinding binding;
    private RouteAdapter routeAdapter;

    private List<RouteEntity> allRoutes = Collections.emptyList();
    private Map<String, StopEntity> stopMap = Collections.emptyMap();
    private Map<String, String> busLabelsByRoute = Collections.emptyMap();
    private Map<String, ServiceClass> serviceClassByRoute = Collections.emptyMap();
    private Set<String> mixedServiceClassRoutes = Collections.emptySet();
    private Map<String, List<RouteStopEntity>> routeStopsByRoute = Collections.emptyMap();
    private Map<Long, BusEntity> busesById = Collections.emptyMap();
    private Map<Long, List<String>> routeIdsByBus = Collections.emptyMap();
    private String fromFilter = "";
    private String toFilter = "";
    @Nullable
    private TripHistoryRow recentRow;
    @Nullable
    private JourneySuggestionRow pendingSuggestion;
    private AppPreferences prefs;

    private static final int SUGGESTION_ACTION_CONFIRM = 1;
    private static final int SUGGESTION_ACTION_REJECT = 2;
    private static final int SUGGESTION_ACTION_DISMISS = 3;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        binding = FragmentHomeBinding.inflate(inflater, container, false);
        return binding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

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

        binding.rvRoutes.setLayoutManager(new LinearLayoutManager(requireContext()));
        binding.rvRoutes.setAdapter(routeAdapter);

        binding.topBar.btnProfileAction.setOnClickListener(v ->
                startActivity(new Intent(requireContext(), SettingsActivity.class)));

        binding.btnSearch.setOnClickListener(v -> applySearchFilter());
        binding.etTo.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                applySearchFilter();
                return true;
            }
            return false;
        });

        binding.btnClearFilter.setOnClickListener(v -> {
            binding.etFrom.setText("");
            binding.etTo.setText("");
            fromFilter = "";
            toFilter = "";
            binding.btnClearFilter.setVisibility(View.GONE);
            renderRoutes();
        });

        binding.fabAddCorridor.setOnClickListener(v -> {
            Intent intent = new Intent(requireContext(), AddCorridorActivity.class);
            startActivity(intent);
        });

        binding.btnAllHistory.setOnClickListener(v -> {
            if (requireActivity() instanceof MainActivity) {
                ((MainActivity) requireActivity()).showHistoryTab();
            }
        });
        binding.recentTripCard.setOnClickListener(v -> {
            if (recentRow != null && recentRow.trip != null) {
                TripDetailBottomSheet.newInstance(recentRow.trip.tripId)
                        .show(getParentFragmentManager(), "trip_detail_home");
            }
        });

        prefs = new AppPreferences(requireContext());
        binding.btnSuggestionConfirm.setOnClickListener(v ->
                handleSuggestionAction(SUGGESTION_ACTION_CONFIRM));
        binding.btnSuggestionReject.setOnClickListener(v ->
                handleSuggestionAction(SUGGESTION_ACTION_REJECT));
        binding.btnSuggestionDismiss.setOnClickListener(v ->
                handleSuggestionAction(SUGGESTION_ACTION_DISMISS));
        binding.btnSuggestionDisable.setOnClickListener(v -> {
            JourneyDetectionManager.setFeatureEnabled(requireContext(), false);
            renderSuggestion();
            Snackbar.make(binding.getRoot(), R.string.home_suggestion_disabled,
                    Snackbar.LENGTH_SHORT).show();
        });

        AppDatabase db = ((RunTimeApplication) requireActivity().getApplication()).getDatabase();
        db.routeDao().observeAllRoutes().observe(getViewLifecycleOwner(), routes -> {
            allRoutes = routes != null ? routes : Collections.emptyList();
            renderRoutes();
        });
        db.stopDao().observeAllStops().observe(getViewLifecycleOwner(), stops -> {
            Map<String, StopEntity> map = new HashMap<>();
            if (stops != null) {
                for (StopEntity stop : stops) {
                    map.put(stop.stopId, stop);
                }
            }
            stopMap = map;
            renderRoutes();
        });
        db.routeDao().observeAllRouteStops().observe(getViewLifecycleOwner(), routeStops -> {
            Map<String, List<RouteStopEntity>> grouped = new HashMap<>();
            if (routeStops != null) {
                for (RouteStopEntity routeStop : routeStops) {
                    if (routeStop == null || routeStop.routeId == null) {
                        continue;
                    }
                    List<RouteStopEntity> list = grouped.get(routeStop.routeId);
                    if (list == null) {
                        list = new ArrayList<>();
                        grouped.put(routeStop.routeId, list);
                    }
                    list.add(routeStop);
                }
            }
            routeStopsByRoute = grouped;
            renderRoutes();
        });
        db.busDao().observeAllBuses().observe(getViewLifecycleOwner(), buses -> {
            Map<Long, BusEntity> byId = new HashMap<>();
            if (buses != null) {
                for (BusEntity bus : buses) {
                    if (bus != null) {
                        byId.put(bus.busId, bus);
                    }
                }
            }
            busesById = byId;
            rebuildBusLabels();
        });
        db.busDao().observeAllBusRoutes().observe(getViewLifecycleOwner(), links -> {
            Map<Long, List<String>> byBus = new HashMap<>();
            if (links != null) {
                for (BusRouteEntity link : links) {
                    if (link == null) {
                        continue;
                    }
                    List<String> routeIds = byBus.get(link.busId);
                    if (routeIds == null) {
                        routeIds = new ArrayList<>();
                        byBus.put(link.busId, routeIds);
                    }
                    routeIds.add(link.routeId);
                }
            }
            routeIdsByBus = byBus;
            rebuildBusLabels();
        });
        db.tripDao().observeCompletedTripHistory().observe(getViewLifecycleOwner(), rows -> {
            TripHistoryRow latest = null;
            if (rows != null) {
                for (TripHistoryRow row : rows) {
                    if (row == null || row.trip == null) {
                        continue;
                    }
                    if (latest == null
                            || historySortTime(row.trip) > historySortTime(latest.trip)) {
                        latest = row;
                    }
                }
            }
            recentRow = latest;
            renderRecentJourney();
        });
        db.journeySuggestionDao().observePendingSuggestionRows()
                .observe(getViewLifecycleOwner(), rows -> {
                    pendingSuggestion = rows != null && !rows.isEmpty() ? rows.get(0) : null;
                    renderSuggestion();
                });
    }

    @Override
    public void onResume() {
        super.onResume();
        renderSuggestion();
    }

    private void handleSuggestionAction(int action) {
        if (binding == null || pendingSuggestion == null
                || pendingSuggestion.suggestion == null) {
            return;
        }
        final long suggestionId = pendingSuggestion.suggestion.suggestionId;
        final RunTimeApplication app =
                (RunTimeApplication) requireActivity().getApplication();
        final android.content.Context appContext =
                requireContext().getApplicationContext();
        app.getExecutors().diskIO().execute(() -> {
            boolean ok;
            int messageRes;
            if (action == SUGGESTION_ACTION_CONFIRM) {
                ok = JourneyDetectionRepository.confirmSuggestion(appContext, suggestionId);
                messageRes = ok ? R.string.home_suggestion_confirmed
                        : R.string.home_suggestion_action_failed;
            } else if (action == SUGGESTION_ACTION_REJECT) {
                ok = JourneyDetectionRepository.rejectSuggestion(appContext, suggestionId);
                messageRes = ok ? R.string.home_suggestion_rejected
                        : R.string.home_suggestion_action_failed;
            } else {
                ok = JourneyDetectionRepository.dismissSuggestion(appContext, suggestionId);
                messageRes = ok ? R.string.home_suggestion_dismissed
                        : R.string.home_suggestion_action_failed;
            }
            if (!ok) {
                android.util.Log.d("HomeSuggestion", "Suggestion action failed");
            }
            final int messageToShow = messageRes;
            app.getExecutors().mainThread().execute(() -> {
                if (binding == null || !isAdded()) {
                    return;
                }
                Snackbar.make(binding.getRoot(), messageToShow, Snackbar.LENGTH_SHORT).show();
            });
        });
    }

    private void renderSuggestion() {
        if (binding == null) {
            return;
        }
        if (pendingSuggestion == null || pendingSuggestion.suggestion == null) {
            binding.suggestionSection.setVisibility(View.GONE);
            return;
        }
        JourneySuggestionEntity suggestion = pendingSuggestion.suggestion;
        binding.suggestionSection.setVisibility(View.VISIBLE);

        String routeName = pendingSuggestion.routeName;
        if (routeName == null || routeName.trim().isEmpty()) {
            routeName = getString(R.string.home_suggestion_route_fallback);
        }
        binding.tvSuggestionRoute.setText(routeName.trim());

        String origin = formatStopLabel(
                pendingSuggestion.originStopCode, pendingSuggestion.originStopName);
        String destination = formatStopLabel(
                pendingSuggestion.destinationStopCode, pendingSuggestion.destinationStopName);
        String stopsLabel;
        if (origin != null && destination != null) {
            stopsLabel = origin + " \u2192 " + destination;
        } else if (origin != null) {
            stopsLabel = origin;
        } else if (destination != null) {
            stopsLabel = destination;
        } else {
            stopsLabel = getString(R.string.history_unknown_route);
        }
        binding.tvSuggestionStops.setText(stopsLabel);

        binding.tvSuggestionTime.setText(getString(
                R.string.home_suggestion_time_format,
                HistoryFormats.timeRange(
                        suggestion.detectedStartMillis, suggestion.detectedEndMillis)));
        int confidencePercent = (int) Math.round(
                Math.max(0.0, Math.min(1.0, suggestion.confidence)) * 100.0);
        binding.tvSuggestionMeta.setText(getString(
                R.string.home_suggestion_meta_format,
                Math.max(0.0, suggestion.avgSpeedKmh),
                confidencePercent));
        long durationMin = Math.max(1L, Math.round(
                Math.max(0L, suggestion.detectedEndMillis - suggestion.detectedStartMillis)
                        / 60_000.0));
        int onRoutePercent = (int) Math.round(
                Math.max(0.0, Math.min(1.0, suggestion.onRouteFraction)) * 100.0);
        binding.tvSuggestionExplanation.setText(getString(
                R.string.home_suggestion_explanation_format,
                (int) durationMin,
                onRoutePercent,
                suggestion.sampleCount));
        boolean autoEnabled = prefs != null && prefs.isAutoDetectionEnabled();
        binding.btnSuggestionDisable.setVisibility(autoEnabled ? View.VISIBLE : View.GONE);
    }

    private void rebuildBusLabels() {
        Map<String, String> labels = new HashMap<>();
        Map<String, Set<ServiceClass>> classesByRoute = new HashMap<>();
        for (Map.Entry<Long, List<String>> entry : routeIdsByBus.entrySet()) {
            BusEntity bus = busesById.get(entry.getKey());
            if (bus == null) {
                continue;
            }
            String name = bus.displayName != null ? bus.displayName.trim() : "";
            List<String> routeIds = entry.getValue();
            if (routeIds == null) {
                continue;
            }
            for (String routeId : routeIds) {
                if (routeId == null) {
                    continue;
                }
                if (bus.serviceClass != null) {
                    Set<ServiceClass> classes = classesByRoute.get(routeId);
                    if (classes == null) {
                        classes = new HashSet<>();
                        classesByRoute.put(routeId, classes);
                    }
                    classes.add(bus.serviceClass);
                }
                if (name.isEmpty()) {
                    continue;
                }
                String existing = labels.get(routeId);
                if (existing == null) {
                    labels.put(routeId, name);
                } else if (!existing.contains(name)) {
                    labels.put(routeId, existing + ", " + name);
                }
            }
        }
        Map<String, ServiceClass> uniqueClasses = new HashMap<>();
        Set<String> conflictingRoutes = new HashSet<>();
        for (Map.Entry<String, Set<ServiceClass>> entry : classesByRoute.entrySet()) {
            Set<ServiceClass> classes = entry.getValue();
            if (classes.size() == 1) {
                uniqueClasses.put(entry.getKey(), classes.iterator().next());
            } else if (classes.size() > 1) {
                conflictingRoutes.add(entry.getKey());
            }
        }
        busLabelsByRoute = labels;
        serviceClassByRoute = uniqueClasses;
        mixedServiceClassRoutes = conflictingRoutes;
        renderRoutes();
    }

    private static long historySortTime(@NonNull TripEntity trip) {
        long completion = trip.getCompletionTimeMillis();
        return completion > 0L ? completion : trip.getDisplayStartMillis();
    }

    private void renderRecentJourney() {
        if (binding == null) {
            return;
        }
        if (recentRow == null || recentRow.trip == null) {
            binding.recentSection.setVisibility(View.GONE);
            return;
        }

        binding.recentSection.setVisibility(View.VISIBLE);
        binding.tvHomeRecentCorridor.setText(buildCorridorLabel(recentRow));

        TripEntity trip = recentRow.trip;
        TripAnalytics analytics = TripAnalytics.from(trip, null);
        long start = analytics.startMillis;
        long end = analytics.endMillis;
        binding.tvHomeRecentTime.setText(end > start
                ? HistoryFormats.timeRange(start, end)
                : HistoryFormats.dateTime(start));

        if (trip.isPartialJourney()) {
            binding.tvHomeRecentBadge.setText(R.string.history_partial_journey);
            binding.tvHomeRecentBadge.setBackgroundResource(R.drawable.bg_tag_neutral);
            binding.tvHomeRecentBadge.setTextColor(
                    ContextCompat.getColor(requireContext(), R.color.rt_on_surface_variant));
        } else {
            binding.tvHomeRecentBadge.setText(
                    TripHistoryAdapter.statusLabel(requireContext(), analytics.arrival));
            TripHistoryAdapter.applyStatusStyle(
                    requireContext(), binding.tvHomeRecentBadge, analytics.arrival);
        }

        double avgSpeed = Double.isFinite(trip.avgSpeedKmh)
                ? Math.max(0.0, trip.avgSpeedKmh) : 0.0;
        String durationText = HistoryFormats.durationOrUnavailable(
                analytics.actualDurationSec);
        if (avgSpeed > 0.0) {
            binding.tvHomeRecentMeta.setText(getString(
                    R.string.home_recent_meta_format,
                    durationText,
                    avgSpeed));
        } else {
            binding.tvHomeRecentMeta.setText(getString(
                    R.string.home_recent_meta_no_speed_format,
                    durationText));
        }
    }

    @NonNull
    private String buildCorridorLabel(@NonNull TripHistoryRow row) {
        boolean partial = row.trip != null && row.trip.isPartialJourney();
        String origin = formatStopLabel(row.originStopCode, row.originStopName);
        String dest = partial
                ? formatStopLabel(row.alightingStopCode, row.alightingStopName)
                : formatStopLabel(row.destinationStopCode, row.destinationStopName);
        if (dest == null && partial && row.trip.alightingStopId != null
                && !row.trip.alightingStopId.trim().isEmpty()) {
            dest = row.trip.alightingStopId.trim();
        }
        if (origin != null && dest != null) {
            return origin + " \u2192 " + dest;
        }
        if (partial && dest != null) {
            return getString(R.string.history_partial_ended_at_format, dest);
        }
        if (row.routeName != null && !row.routeName.trim().isEmpty()) {
            return row.routeName.trim();
        }
        return getString(R.string.history_unknown_route);
    }

    @Nullable
    private String formatStopLabel(@Nullable String code, @Nullable String name) {
        if (code != null && !code.trim().isEmpty()) {
            return code.trim();
        }
        if (name != null && !name.trim().isEmpty()) {
            return name.trim();
        }
        return null;
    }

    private void applySearchFilter() {
        fromFilter = binding.etFrom.getText() != null
                ? binding.etFrom.getText().toString().trim().toLowerCase(Locale.ROOT)
                : "";
        toFilter = binding.etTo.getText() != null
                ? binding.etTo.getText().toString().trim().toLowerCase(Locale.ROOT)
                : "";
        boolean hasFilter = !fromFilter.isEmpty() || !toFilter.isEmpty();
        binding.btnClearFilter.setVisibility(hasFilter ? View.VISIBLE : View.GONE);
        renderRoutes();
    }

    private void renderRoutes() {
        if (binding == null) {
            return;
        }
        boolean hasFilter = !fromFilter.isEmpty() || !toFilter.isEmpty();
        List<RouteEntity> filtered = new ArrayList<>();
        for (RouteEntity route : allRoutes) {
            if (!hasFilter || matchesFilter(route)) {
                filtered.add(route);
            }
        }

        routeAdapter.submitData(
                filtered,
                stopMap,
                busLabelsByRoute,
                serviceClassByRoute,
                mixedServiceClassRoutes,
                routeStopsByRoute);

        if (filtered.isEmpty()) {
            binding.rvRoutes.setVisibility(View.GONE);
            binding.emptyStateCard.setVisibility(View.VISIBLE);
            if (hasFilter && !allRoutes.isEmpty()) {
                binding.tvEmptyTitle.setText(R.string.home_no_matching_routes);
                binding.tvEmptyBody.setVisibility(View.GONE);
            } else {
                binding.tvEmptyTitle.setText(R.string.home_empty_title);
                binding.tvEmptyBody.setVisibility(View.VISIBLE);
                binding.tvEmptyBody.setText(R.string.home_empty_body);
            }
        } else {
            binding.emptyStateCard.setVisibility(View.GONE);
            binding.rvRoutes.setVisibility(View.VISIBLE);
        }
    }

    private boolean matchesFilter(@NonNull RouteEntity route) {
        StopEntity origin = stopMap.get(route.originStopId);
        StopEntity dest = stopMap.get(route.destinationStopId);
        String routeName = route.routeName != null
                ? route.routeName.toLowerCase(Locale.ROOT) : "";

        boolean fromOk = fromFilter.isEmpty() || matchesStop(origin, fromFilter)
                || routeName.contains(fromFilter);
        boolean toOk = toFilter.isEmpty() || matchesStop(dest, toFilter)
                || routeName.contains(toFilter);
        return fromOk && toOk;
    }

    private boolean matchesStop(@Nullable StopEntity stop, @NonNull String query) {
        if (stop == null) {
            return false;
        }
        if (stop.stopName != null && stop.stopName.toLowerCase(Locale.ROOT).contains(query)) {
            return true;
        }
        return stop.stopCode != null && stop.stopCode.toLowerCase(Locale.ROOT).contains(query);
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        binding = null;
    }
}
