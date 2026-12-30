package com.titandev.runtime.ui.routes;

import android.app.Dialog;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.drawable.ColorDrawable;
import android.os.Bundle;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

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
import com.titandev.runtime.databinding.DialogBusConfirmBinding;
import com.titandev.runtime.databinding.SheetRouteBusesBinding;
import com.titandev.runtime.ui.bus.BusFormContract;
import com.titandev.runtime.ui.bus.BusFormHelper;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * UI-09 Buses manage sheet. Shows real Room buses attached to and detached from the managed
 * route, lets the user switch routes, attach/detach only the selected route link, and opens the
 * shared {@code AddBusActivity} for Add/Edit. Room observers keep the list live.
 */
public class RouteBusesBottomSheet extends BottomSheetDialogFragment {

    private static final String ARG_ROUTE_ID = "arg_route_id";

    private SheetRouteBusesBinding binding;
    private RouteBusesAdapter attachedAdapter;
    private RouteBusesAdapter unattachedAdapter;
    private ArrayAdapter<String> routeAdapter;
    private AppDatabase database;
    private AppExecutors executors;

    private String selectedRouteId = "";
    private final List<String> routeOptionIds = new ArrayList<>();
    private final List<String> routeOptionLabels = new ArrayList<>();
    private boolean updatingRouteSpinner;
    private boolean linkOperationInFlight;

    private List<BusEntity> allBuses = Collections.emptyList();
    private List<BusRouteEntity> allLinks = Collections.emptyList();
    private List<RouteEntity> allRoutes = Collections.emptyList();
    private List<StopEntity> allStops = Collections.emptyList();

    private final ActivityResultLauncher<Intent> addBusLauncher =
            registerForActivityResult(new ActivityResultContracts.StartActivityForResult(),
                    result -> {
                        // AddBusActivity persists directly; Room observers refresh this sheet.
                    });

    public static RouteBusesBottomSheet newInstance(@Nullable String routeId) {
        RouteBusesBottomSheet sheet = new RouteBusesBottomSheet();
        Bundle args = new Bundle();
        args.putString(ARG_ROUTE_ID, routeId != null ? routeId : "");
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
        String initialRouteId = args != null ? args.getString(ARG_ROUTE_ID, "") : "";
        selectedRouteId = initialRouteId != null ? initialRouteId.trim() : "";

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

        RouteBusesAdapter.Listener listener = new RouteBusesAdapter.Listener() {
            @Override
            public void onEditBus(@NonNull BusEntity bus) {
                openBusEditor(bus);
            }

            @Override
            public void onDetachBus(@NonNull BusEntity bus) {
                showDetachConfirmDialog(bus);
            }

            @Override
            public void onAttachBus(@NonNull BusEntity bus) {
                attachBus(bus);
            }
        };
        attachedAdapter = new RouteBusesAdapter(true, listener);
        unattachedAdapter = new RouteBusesAdapter(false, listener);
        binding.rvAttachedBuses.setLayoutManager(new LinearLayoutManager(requireContext()));
        binding.rvAttachedBuses.setAdapter(attachedAdapter);
        binding.rvAttachedBuses.addItemDecoration(new VerticalSpacingDecoration(
                getResources().getDimensionPixelSize(R.dimen.rt_space_sm)));
        binding.rvUnattachedBuses.setLayoutManager(new LinearLayoutManager(requireContext()));
        binding.rvUnattachedBuses.setAdapter(unattachedAdapter);
        binding.rvUnattachedBuses.addItemDecoration(new VerticalSpacingDecoration(
                getResources().getDimensionPixelSize(R.dimen.rt_space_sm)));

        setupRouteSpinner();
        binding.btnCloseManageBuses.setOnClickListener(v -> dismiss());
        binding.btnAddNewBus.setOnClickListener(v -> openNewBus());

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
    }

    private void setupRouteSpinner() {
        routeAdapter = new ArrayAdapter<>(
                requireContext(),
                R.layout.item_bus_sheet_spinner_selected,
                new ArrayList<>());
        routeAdapter.setDropDownViewResource(R.layout.item_bus_sheet_spinner_dropdown);
        binding.spManageRoute.setAdapter(routeAdapter);
        binding.spManageRoute.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                if (updatingRouteSpinner || position < 0 || position >= routeOptionIds.size()) {
                    return;
                }
                String newRouteId = routeOptionIds.get(position);
                if (!newRouteId.equals(selectedRouteId)) {
                    selectedRouteId = newRouteId;
                    renderManageContent();
                }
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {
            }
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
                int maxHeight = (int) (getResources().getDisplayMetrics().heightPixels * 0.85f);
                behavior.setMaxHeight(maxHeight);
                behavior.setFitToContents(true);
                behavior.setSkipCollapsed(true);
                behavior.setState(BottomSheetBehavior.STATE_EXPANDED);
            }
        }
    }

    private void render() {
        if (binding == null || !isAdded()) {
            return;
        }
        Map<String, StopEntity> stopsById = new HashMap<>();
        for (StopEntity stop : allStops) {
            if (stop != null && stop.stopId != null) {
                stopsById.put(stop.stopId, stop);
            }
        }

        List<String> newIds = new ArrayList<>();
        List<String> newLabels = new ArrayList<>();
        for (RouteEntity route : allRoutes) {
            if (route == null || route.routeId == null || route.routeId.trim().isEmpty()) {
                continue;
            }
            newIds.add(route.routeId);
            newLabels.add(RouteScheduleFormatter.routeLabel(
                    route,
                    stopsById.get(route.originStopId),
                    stopsById.get(route.destinationStopId)));
        }
        if (!newIds.equals(routeOptionIds) || !newLabels.equals(routeOptionLabels)) {
            routeOptionIds.clear();
            routeOptionIds.addAll(newIds);
            routeOptionLabels.clear();
            routeOptionLabels.addAll(newLabels);
            updatingRouteSpinner = true;
            routeAdapter.clear();
            routeAdapter.addAll(routeOptionLabels);
            routeAdapter.notifyDataSetChanged();
            if (routeOptionIds.isEmpty()) {
                selectedRouteId = "";
            } else if (!routeOptionIds.contains(selectedRouteId)) {
                selectedRouteId = routeOptionIds.get(0);
            }
            int selectedIndex = routeOptionIds.indexOf(selectedRouteId);
            if (selectedIndex >= 0) {
                binding.spManageRoute.setSelection(selectedIndex, false);
            }
            binding.spManageRoute.setEnabled(!routeOptionIds.isEmpty());
            binding.spManageRoute.setAlpha(routeOptionIds.isEmpty() ? 0.5f : 1f);
            updatingRouteSpinner = false;
        }
        renderManageContent();
    }

    private void renderManageContent() {
        if (binding == null || !isAdded()) {
            return;
        }
        Map<String, RouteEntity> routesById = new LinkedHashMap<>();
        for (RouteEntity route : allRoutes) {
            if (route != null && route.routeId != null && !route.routeId.trim().isEmpty()) {
                routesById.put(route.routeId, route);
            }
        }
        Map<String, StopEntity> stopsById = new HashMap<>();
        for (StopEntity stop : allStops) {
            if (stop != null && stop.stopId != null) {
                stopsById.put(stop.stopId, stop);
            }
        }
        String routeContext;
        if (selectedRouteId.isEmpty() || !routesById.containsKey(selectedRouteId)) {
            routeContext = getString(R.string.bus_manage_no_routes);
        } else {
            routeContext = currentRouteLabel(routesById, stopsById);
        }
        binding.tvManageRouteContext.setText(routeContext);

        boolean noBusesInApp = allBuses.isEmpty();
        List<BusEntity> attached = BusFormHelper.attachedBuses(
                allBuses, allLinks, selectedRouteId);
        List<BusEntity> unattached = BusFormHelper.unattachedBuses(
                allBuses, allLinks, selectedRouteId);
        boolean hasRoute = !selectedRouteId.isEmpty() && routesById.containsKey(selectedRouteId);
        boolean showAttachSection = !noBusesInApp && hasRoute && !unattached.isEmpty();

        binding.emptyNoBusesApp.setVisibility(noBusesInApp ? View.VISIBLE : View.GONE);

        if (noBusesInApp) {
            binding.rvAttachedBuses.setVisibility(View.GONE);
            binding.emptyNoBusesRoute.setVisibility(View.GONE);
            binding.attachExistingSection.setVisibility(View.GONE);
            attachedAdapter.submitItems(Collections.emptyList());
            unattachedAdapter.submitItems(Collections.emptyList());
            return;
        }

        boolean showAttached = !attached.isEmpty();
        binding.rvAttachedBuses.setVisibility(showAttached ? View.VISIBLE : View.GONE);
        attachedAdapter.submitItems(attached);
        binding.emptyNoBusesRoute.setVisibility(showAttached ? View.GONE : View.VISIBLE);

        binding.attachExistingSection.setVisibility(
                showAttachSection ? View.VISIBLE : View.GONE);
        unattachedAdapter.submitItems(showAttachSection
                ? unattached : Collections.emptyList());
    }

    @NonNull
    private String currentRouteLabel(@NonNull Map<String, RouteEntity> routesById,
                                     @NonNull Map<String, StopEntity> stopsById) {
        return RouteScheduleFormatter.routeLabel(
                selectedRouteId, routesById, stopsById);
    }

    private void openBusEditor(@NonNull BusEntity bus) {
        if (!isAdded()) {
            return;
        }
        Intent intent = BusFormContract.manageBusIntent(
                requireContext(), bus.busId, selectedRouteId);
        dismissAllowingStateLoss();
        addBusLauncher.launch(intent);
    }

    private void openNewBus() {
        if (!isAdded()) {
            return;
        }
        Intent intent = BusFormContract.newBusIntent(requireContext(), selectedRouteId);
        dismissAllowingStateLoss();
        addBusLauncher.launch(intent);
    }

    private void attachBus(@NonNull BusEntity bus) {
        String routeId = selectedRouteId;
        if (routeId.isEmpty() || linkOperationInFlight) {
            return;
        }
        updateBusRouteLink(bus.busId, routeId, true);
    }

    private void showDetachConfirmDialog(@NonNull BusEntity bus) {
        if (binding == null || !isAdded() || selectedRouteId.isEmpty()) {
            return;
        }
        final String routeId = selectedRouteId;
        Map<String, RouteEntity> routesById = new LinkedHashMap<>();
        for (RouteEntity route : allRoutes) {
            if (route != null && route.routeId != null && !route.routeId.trim().isEmpty()) {
                routesById.put(route.routeId, route);
            }
        }
        Map<String, StopEntity> stopsById = new HashMap<>();
        for (StopEntity stop : allStops) {
            if (stop != null && stop.stopId != null) {
                stopsById.put(stop.stopId, stop);
            }
        }
        String routeLabel = currentRouteLabel(routesById, stopsById);

        DialogBusConfirmBinding dialogBinding =
                DialogBusConfirmBinding.inflate(getLayoutInflater());
        final Dialog dialog = new Dialog(requireContext());
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setContentView(dialogBinding.getRoot());
        dialog.setCanceledOnTouchOutside(true);

        dialogBinding.tvConfirmTitle.setText(
                BusFormHelper.detachConfirmTitle(bus.displayName));
        dialogBinding.tvConfirmDesc.setText(BusFormHelper.detachConfirmDesc(routeLabel));
        dialogBinding.btnConfirmProceed.setText(R.string.bus_confirm_detach);
        dialogBinding.btnConfirmCancel.setOnClickListener(v -> dialog.dismiss());
        dialogBinding.btnConfirmProceed.setOnClickListener(v -> {
            dialog.dismiss();
            updateBusRouteLink(bus.busId, routeId, false);
        });

        dialog.show();
        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            DisplayMetrics metrics = getResources().getDisplayMetrics();
            int maxWidth = (int) (360f * metrics.density);
            int screenWidth = metrics.widthPixels;
            int margin = (int) (32f * metrics.density);
            int width = Math.min(maxWidth, Math.max(0, screenWidth - margin));
            window.setLayout(width, ViewGroup.LayoutParams.WRAP_CONTENT);
            window.setGravity(Gravity.CENTER);
        }
    }

    private void updateBusRouteLink(long busId, @NonNull String routeId, boolean linked) {
        if (routeId.isEmpty() || linkOperationInFlight) {
            return;
        }
        linkOperationInFlight = true;
        executors.diskIO().execute(() -> {
            boolean succeeded = true;
            try {
                BusRouteRepository.setBusRouteLinked(database, busId, routeId, linked);
            } catch (Exception exception) {
                succeeded = false;
            }
            final boolean ok = succeeded;
            executors.mainThread().execute(() -> {
                linkOperationInFlight = false;
                if (binding == null || !isAdded()) {
                    return;
                }
                if (!ok) {
                    showMessage(R.string.routes_bus_link_failed);
                }
            });
        });
    }

    private void showMessage(int stringRes) {
        if (binding == null) {
            return;
        }
        Snackbar.make(binding.getRoot(), stringRes, Snackbar.LENGTH_LONG).show();
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        binding = null;
    }

    /**
     * Applies the design's {@code gap-sm} only between bus cards so the last card never adds an
     * extra gap before the sheet's next section.
     */
    private static final class VerticalSpacingDecoration extends RecyclerView.ItemDecoration {
        private final int spacingPx;

        VerticalSpacingDecoration(int spacingPx) {
            this.spacingPx = spacingPx;
        }

        @Override
        public void getItemOffsets(@NonNull Rect outRect,
                                   @NonNull View view,
                                   @NonNull RecyclerView parent,
                                   @NonNull RecyclerView.State state) {
            int position = parent.getChildAdapterPosition(view);
            int itemCount = state.getItemCount();
            outRect.top = position > 0 ? spacingPx : 0;
            outRect.bottom = 0;
        }
    }
}
