package com.titandev.runtime.ui.home;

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
import com.titandev.runtime.data.local.entity.RouteEntity;
import com.titandev.runtime.data.local.entity.StopEntity;
import com.titandev.runtime.databinding.FragmentHomeBinding;
import com.titandev.runtime.ui.corridor.AddCorridorActivity;
import com.titandev.runtime.ui.timeline.TimelineActivity;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public class HomeFragment extends Fragment {

    private FragmentHomeBinding binding;
    private RouteAdapter routeAdapter;

    private List<RouteEntity> allRoutes = Collections.emptyList();
    private Map<String, StopEntity> stopMap = Collections.emptyMap();
    private String fromFilter = "";
    private String toFilter = "";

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

        binding.rvRoutes.setLayoutManager(new LinearLayoutManager(requireContext()));
        binding.rvRoutes.setAdapter(routeAdapter);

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

        routeAdapter.submitData(filtered, stopMap);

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

        boolean fromOk = fromFilter.isEmpty() || matchesStop(origin, fromFilter)
                || route.routeName.toLowerCase(Locale.ROOT).contains(fromFilter);
        boolean toOk = toFilter.isEmpty() || matchesStop(dest, toFilter)
                || route.routeName.toLowerCase(Locale.ROOT).contains(toFilter);
        return fromOk && toOk;
    }

    private boolean matchesStop(@Nullable StopEntity stop, @NonNull String query) {
        if (stop == null) {
            return false;
        }
        if (stop.stopName.toLowerCase(Locale.ROOT).contains(query)) {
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
