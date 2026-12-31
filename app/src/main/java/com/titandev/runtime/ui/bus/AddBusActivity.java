package com.titandev.runtime.ui.bus;

import android.app.Dialog;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.ArrayAdapter;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.activity.EdgeToEdge;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.titandev.runtime.R;
import com.titandev.runtime.RunTimeApplication;
import com.titandev.runtime.data.local.AppDatabase;
import com.titandev.runtime.data.local.AppExecutors;
import com.titandev.runtime.data.local.BusRouteRepository;
import com.titandev.runtime.data.local.entity.BusEntity;
import com.titandev.runtime.data.local.entity.BusRouteEntity;
import com.titandev.runtime.data.local.entity.RouteEntity;
import com.titandev.runtime.data.local.entity.RouteStopEntity;
import com.titandev.runtime.data.local.entity.StopEntity;
import com.titandev.runtime.databinding.ActivityAddBusBinding;
import com.titandev.runtime.databinding.DialogBusConfirmBinding;
import com.titandev.runtime.databinding.ItemBusRouteOptionBinding;
import com.titandev.runtime.domain.Operator;
import com.titandev.runtime.domain.ServiceClass;
import com.titandev.runtime.ui.RunTimeTypography;
import com.titandev.runtime.ui.routes.RouteBusesBottomSheet;
import com.titandev.runtime.ui.routes.RouteScheduleFormatter;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * UI-09 full-page Add/Edit Bus form.
 *
 * <p>All validation, 12-hour parsing/formatting, enum labeling, route-scope copy and result
 * serialization live in {@link BusFormHelper} and {@link BusFormContract}. This activity only
 * renders the form, observes real saved routes, and delegates persistence to
 * {@link BusRouteRepository} (or returns a draft in pending Add/Edit Route mode).</p>
 */
public class AddBusActivity extends AppCompatActivity {

    private static final String STATE_FORM_LOADED = "state_form_loaded";
    private static final String STATE_IS_PM = "state_is_pm";
    private static final String STATE_SELECTED_ROUTE_IDS = "state_selected_route_ids";
    private static final String STATE_EDITING_BUS_ID = "state_editing_bus_id";
    private static final String STATE_EDITING_BUS_NAME = "state_editing_bus_name";
    private static final String STATE_BUS_NAME = "state_bus_name";
    private static final String STATE_BUS_REG = "state_bus_reg";
    private static final String STATE_BUS_TIME = "state_bus_time";
    private static final String STATE_BUS_NOTES = "state_bus_notes";
    private static final String STATE_OPERATOR_POSITION = "state_operator_position";
    private static final String STATE_SERVICE_POSITION = "state_service_position";

    private ActivityAddBusBinding binding;
    private AppDatabase database;
    private AppExecutors executors;

    private boolean pendingMode;
    @Nullable
    private String currentRouteId;
    private long editingBusId;
    @Nullable
    private String editingBusName;

    private boolean isLoadingExisting;
    private boolean isSaving;
    private boolean isPm;
    private boolean routesEmittedOnce;
    private boolean formLoaded;

    private final Set<String> selectedRouteIds = new LinkedHashSet<>();

    private List<RouteEntity> allRoutes = Collections.emptyList();
    private List<RouteStopEntity> allRouteStops = Collections.emptyList();
    private List<StopEntity> allStops = Collections.emptyList();

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        EdgeToEdge.enable(this);
        super.onCreate(savedInstanceState);
        binding = ActivityAddBusBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());
        applyStaticTypography();

        ViewGroup.MarginLayoutParams titleParams =
                (ViewGroup.MarginLayoutParams) binding.topBar.tvHeaderTitle.getLayoutParams();
        titleParams.setMarginStart(getResources().getDimensionPixelSize(R.dimen.rt_space_sm));
        binding.topBar.tvHeaderTitle.setLayoutParams(titleParams);

        ViewCompat.setOnApplyWindowInsetsListener(binding.addBusRoot, (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom);
            return insets;
        });

        RunTimeApplication app = (RunTimeApplication) getApplication();
        database = app.getDatabase();
        executors = app.getExecutors();

        pendingMode = BusFormContract.isPendingMode(getIntent());
        currentRouteId = BusFormContract.requestCurrentRouteId(getIntent());
        long requestedBusId = BusFormContract.requestBusId(getIntent());

        setupSpinners();
        setupListeners();
        observeRoutesAndStops();

        boolean restoredForm = savedInstanceState != null
                && savedInstanceState.getBoolean(STATE_FORM_LOADED, false);
        if (restoredForm) {
            restoreFormState(savedInstanceState);
            isLoadingExisting = false;
            applyModeUi();
            updateBusyUi();
            renderRoutes();
        } else if (requestedBusId > 0L && !pendingMode) {
            loadExistingBus(requestedBusId);
        } else {
            isLoadingExisting = false;
            BusFormResult pendingDraft = BusFormContract.readPendingDraft(getIntent());
            if (pendingDraft != null) {
                loadDraftIntoForm(pendingDraft);
            } else {
                loadNewBusIntoForm(null);
            }
            applyModeUi();
            renderRoutes();
        }
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putBoolean(STATE_FORM_LOADED, formLoaded);
        outState.putBoolean(STATE_IS_PM, isPm);
        outState.putStringArrayList(STATE_SELECTED_ROUTE_IDS,
                new ArrayList<>(selectedRouteIds));
        outState.putLong(STATE_EDITING_BUS_ID, editingBusId);
        if (editingBusName != null) {
            outState.putString(STATE_EDITING_BUS_NAME, editingBusName);
        }
        if (binding != null && formLoaded) {
            outState.putString(STATE_BUS_NAME, textOf(binding.etBusName));
            outState.putString(STATE_BUS_REG, textOf(binding.etBusReg));
            outState.putString(STATE_BUS_TIME, textOf(binding.etBusTime));
            outState.putString(STATE_BUS_NOTES, textOf(binding.etBusNotes));
            outState.putInt(STATE_OPERATOR_POSITION,
                    binding.spOperator.getSelectedItemPosition());
            outState.putInt(STATE_SERVICE_POSITION,
                    binding.spServiceClass.getSelectedItemPosition());
        }
    }

    private void restoreFormState(@NonNull Bundle savedInstanceState) {
        formLoaded = true;
        isPm = savedInstanceState.getBoolean(STATE_IS_PM, BusFormHelper.DEFAULT_NEW_IS_PM);
        editingBusId = savedInstanceState.getLong(STATE_EDITING_BUS_ID, 0L);
        editingBusName = savedInstanceState.getString(STATE_EDITING_BUS_NAME);
        ArrayList<String> restoredRoutes =
                savedInstanceState.getStringArrayList(STATE_SELECTED_ROUTE_IDS);
        if (binding != null) {
            if (savedInstanceState.containsKey(STATE_BUS_NAME)) {
                binding.etBusName.setText(savedInstanceState.getString(
                        STATE_BUS_NAME, ""));
                binding.etBusReg.setText(savedInstanceState.getString(
                        STATE_BUS_REG, ""));
                binding.etBusTime.setText(savedInstanceState.getString(
                        STATE_BUS_TIME, ""));
                binding.etBusNotes.setText(savedInstanceState.getString(
                        STATE_BUS_NOTES, ""));
                setSpinnerSelection(binding.spOperator,
                        savedInstanceState.getInt(STATE_OPERATOR_POSITION, 0));
                setSpinnerSelection(binding.spServiceClass,
                        savedInstanceState.getInt(STATE_SERVICE_POSITION, 0));
            } else {
                BusFormResult pendingDraft = BusFormContract.readPendingDraft(getIntent());
                if (pendingDraft != null) {
                    loadDraftIntoForm(pendingDraft);
                } else {
                    loadNewBusIntoForm(null);
                }
            }
            if (restoredRoutes != null) {
                selectedRouteIds.clear();
                for (String routeId : restoredRoutes) {
                    String trimmed = BusFormHelper.trimToNull(routeId);
                    if (trimmed != null) {
                        selectedRouteIds.add(trimmed);
                    }
                }
            }
            hideValidationErrors();
            hideFeedback();
            updateAmPmUi();
        } else if (restoredRoutes != null) {
            selectedRouteIds.clear();
            for (String routeId : restoredRoutes) {
                String trimmed = BusFormHelper.trimToNull(routeId);
                if (trimmed != null) {
                    selectedRouteIds.add(trimmed);
                }
            }
        }
    }

    private static void setSpinnerSelection(@NonNull android.widget.Spinner spinner,
                                            int position) {
        int count = spinner.getAdapter() == null ? 0 : spinner.getAdapter().getCount();
        if (count <= 0) {
            return;
        }
        spinner.setSelection(Math.max(0, Math.min(position, count - 1)));
    }

    private void applyStaticTypography() {
        RunTimeTypography.apply(binding.topBar.tvHeaderTitle,
                R.font.dm_sans_medium, 20f, 26f, -0.015f, false);
        RunTimeTypography.apply(binding.tvFeedbackTitle,
                R.font.dm_sans_medium, 15f, 20f, 0f, false);
        RunTimeTypography.apply(binding.tvFeedbackDesc,
                R.font.dm_sans_regular, 13f, 18f, 0f, false);
        RunTimeTypography.apply(binding.btnFeedbackViewBuses,
                R.font.dm_sans_medium, 12f, 16f, 0f, false);
        RunTimeTypography.apply(binding.tvSaveBusLabel,
                R.font.dm_sans_medium, 14f, 20f, 0f, false);
    }

    private void setupSpinners() {
        ArrayAdapter<String> operatorAdapter = new ArrayAdapter<>(
                this,
                R.layout.item_bus_spinner_selected,
                BusFormHelper.operatorLabels());
        operatorAdapter.setDropDownViewResource(R.layout.item_bus_spinner_dropdown);
        binding.spOperator.setAdapter(operatorAdapter);

        ArrayAdapter<String> serviceAdapter = new ArrayAdapter<>(
                this,
                R.layout.item_bus_spinner_selected,
                BusFormHelper.serviceClassLabels());
        serviceAdapter.setDropDownViewResource(R.layout.item_bus_spinner_dropdown);
        binding.spServiceClass.setAdapter(serviceAdapter);
    }

    private void setupListeners() {
        binding.topBar.btnBack.setOnClickListener(v -> cancelAndFinish());
        binding.btnCancelBus.setOnClickListener(v -> cancelAndFinish());
        binding.btnSaveBus.setOnClickListener(v -> attemptSave());
        binding.btnClearTime.setOnClickListener(v -> clearTime());
        binding.btnAmPmAm.setOnClickListener(v -> setAmPm(false));
        binding.btnAmPmPm.setOnClickListener(v -> setAmPm(true));
        binding.rowDeleteBus.setOnClickListener(v -> {
            if (pendingMode || editingBusId <= 0L || isSaving || isLoadingExisting) {
                return;
            }
            showDeleteConfirmDialog();
        });
        binding.btnFeedbackViewBuses.setOnClickListener(v -> handleViewBuses());

        binding.etBusName.addTextChangedListener(new SimpleTextWatcher() {
            @Override
            public void afterTextChanged(Editable s) {
                if (binding != null && binding.tvBusNameError.getVisibility() == View.VISIBLE) {
                    binding.tvBusNameError.setVisibility(View.GONE);
                }
            }
        });
        binding.etBusTime.addTextChangedListener(new SimpleTextWatcher() {
            @Override
            public void afterTextChanged(Editable s) {
                if (binding != null && binding.tvBusTimeError.getVisibility() == View.VISIBLE) {
                    binding.tvBusTimeError.setVisibility(View.GONE);
                }
            }
        });
    }

    private void observeRoutesAndStops() {
        database.routeDao().observeAllRoutes().observe(this, routes -> {
            allRoutes = routes != null ? routes : Collections.emptyList();
            routesEmittedOnce = true;
            renderRoutes();
        });
        database.routeDao().observeAllRouteStops().observe(this, stops -> {
            allRouteStops = stops != null ? stops : Collections.emptyList();
            renderRoutes();
        });
        database.stopDao().observeAllStops().observe(this, stops -> {
            allStops = stops != null ? stops : Collections.emptyList();
            renderRoutes();
        });
    }

    private void loadExistingBus(long busId) {
        editingBusId = 0L;
        editingBusName = null;
        setLoadingExisting(true);
        executors.diskIO().execute(() -> {
            BusEntity bus = database.busDao().getByIdSync(busId);
            List<BusRouteEntity> links = bus != null
                    ? database.busDao().getRouteLinksForBusSync(busId)
                    : Collections.<BusRouteEntity>emptyList();
            executors.mainThread().execute(() -> {
                if (binding == null || isFinishing() || isDestroyed()) {
                    return;
                }
                if (bus == null) {
                    isLoadingExisting = false;
                    finish();
                    return;
                }
                editingBusId = bus.busId;
                editingBusName = bus.displayName;
                populateFromBus(bus, links);
                applyModeUi();
                setLoadingExisting(false);
                renderRoutes();
            });
        });
    }

    private void applyModeUi() {
        if (binding == null) {
            return;
        }
        boolean editing = editingBusId > 0L && !pendingMode;
        binding.topBar.tvHeaderTitle.setText(editing
                ? R.string.bus_title_edit : R.string.bus_title_add);
        updateSaveLabel();
        binding.rowDeleteBus.setVisibility(editing ? View.VISIBLE : View.GONE);
    }

    private void loadNewBusIntoForm(@Nullable BusFormResult draft) {
        if (binding == null) {
            return;
        }
        editingBusId = 0L;
        editingBusName = null;
        binding.etBusName.setText(draft != null && draft.displayName != null
                ? draft.displayName : "");
        binding.etBusReg.setText(draft != null && draft.fleetOrRegNumber != null
                ? draft.fleetOrRegNumber : "");
        String timeText = draft != null
                ? BusFormHelper.formatTimeInput(draft.usualDepartureMinuteOfDay)
                : "";
        binding.etBusTime.setText(timeText);
        binding.etBusNotes.setText(draft != null && draft.notes != null ? draft.notes : "");
        binding.spOperator.setSelection(BusFormHelper.operatorIndex(
                draft != null ? draft.operator : BusFormHelper.DEFAULT_NEW_OPERATOR));
        binding.spServiceClass.setSelection(BusFormHelper.serviceClassIndex(
                draft != null ? draft.serviceClass : BusFormHelper.DEFAULT_NEW_SERVICE_CLASS));
        isPm = draft != null && BusFormHelper.isPm(draft.usualDepartureMinuteOfDay);
        updateAmPmUi();

        selectedRouteIds.clear();
        if (draft != null && !draft.routeIds.isEmpty()) {
            selectedRouteIds.addAll(draft.routeIds);
        } else if (currentRouteId != null && !currentRouteId.isEmpty()) {
            selectedRouteIds.add(currentRouteId);
        }
        formLoaded = true;
        hideValidationErrors();
        hideFeedback();
    }

    private void loadDraftIntoForm(@NonNull BusFormResult draft) {
        loadNewBusIntoForm(draft);
    }

    private void populateFromBus(@NonNull BusEntity bus,
                                 @Nullable List<BusRouteEntity> links) {
        if (binding == null) {
            return;
        }
        binding.etBusName.setText(bus.displayName != null ? bus.displayName : "");
        binding.etBusReg.setText(bus.fleetOrRegNumber != null ? bus.fleetOrRegNumber : "");
        binding.etBusTime.setText(BusFormHelper.formatTimeInput(
                bus.usualDepartureMinuteOfDay));
        binding.etBusNotes.setText(bus.notes != null ? bus.notes : "");
        binding.spOperator.setSelection(BusFormHelper.operatorIndex(bus.operator));
        binding.spServiceClass.setSelection(BusFormHelper.serviceClassIndex(bus.serviceClass));
        isPm = BusFormHelper.isPm(bus.usualDepartureMinuteOfDay);
        updateAmPmUi();

        selectedRouteIds.clear();
        if (links != null) {
            for (BusRouteEntity link : links) {
                if (link != null && link.routeId != null && !link.routeId.trim().isEmpty()) {
                    selectedRouteIds.add(link.routeId.trim());
                }
            }
        }
        formLoaded = true;
        hideValidationErrors();
        hideFeedback();
    }

    private void renderRoutes() {
        if (binding == null) {
            return;
        }
        Map<String, RouteEntity> routesById = new LinkedHashMap<>();
        for (RouteEntity route : allRoutes) {
            if (route != null && route.routeId != null && !route.routeId.trim().isEmpty()) {
                routesById.put(route.routeId, route);
            }
        }
        if (routesEmittedOnce) {
            selectedRouteIds.retainAll(routesById.keySet());
        }

        Map<String, StopEntity> stopsById = new HashMap<>();
        for (StopEntity stop : allStops) {
            if (stop != null && stop.stopId != null) {
                stopsById.put(stop.stopId, stop);
            }
        }
        Map<String, Integer> stopCounts = new HashMap<>();
        for (RouteStopEntity routeStop : allRouteStops) {
            if (routeStop == null || routeStop.routeId == null) {
                continue;
            }
            Integer current = stopCounts.get(routeStop.routeId);
            stopCounts.put(routeStop.routeId, current == null ? 1 : current + 1);
        }

        binding.llRoutesServed.removeAllViews();
        boolean hasRoutes = !allRoutes.isEmpty();
        binding.tvRoutesEmpty.setVisibility(hasRoutes ? View.GONE : View.VISIBLE);
        binding.llRoutesServed.setVisibility(hasRoutes ? View.VISIBLE : View.GONE);

        LayoutInflater inflater = LayoutInflater.from(this);
        int cardGap = getResources().getDimensionPixelSize(R.dimen.rt_space_sm);
        boolean first = true;
        for (RouteEntity route : allRoutes) {
            if (route == null || route.routeId == null || route.routeId.trim().isEmpty()) {
                continue;
            }
            final String routeId = route.routeId;
            ItemBusRouteOptionBinding itemBinding = ItemBusRouteOptionBinding.inflate(
                    inflater, binding.llRoutesServed, false);
            String label = RouteScheduleFormatter.routeLabel(
                    route,
                    stopsById.get(route.originStopId),
                    stopsById.get(route.destinationStopId));
            itemBinding.tvBusRouteTitle.setText(label);
            Integer stopCount = stopCounts.get(routeId);
            itemBinding.tvBusRouteMeta.setText(BusFormHelper.routeStopsDistanceLabel(
                    stopCount != null ? stopCount : 0,
                    route.totalDistanceKm));
            boolean isCurrent = currentRouteId != null && currentRouteId.equals(routeId);
            itemBinding.tvBusRouteCurrent.setVisibility(isCurrent ? View.VISIBLE : View.GONE);
            itemBinding.tvBusRouteCurrent.setText(BusFormHelper.currentRouteSuffix().trim());
            itemBinding.cbRoute.setOnCheckedChangeListener(null);
            itemBinding.cbRoute.setChecked(selectedRouteIds.contains(routeId));
            itemBinding.cbRoute.setOnCheckedChangeListener((buttonView, isChecked) -> {
                if (isChecked) {
                    selectedRouteIds.add(routeId);
                } else {
                    selectedRouteIds.remove(routeId);
                }
                updateScopeStatus();
            });
            itemBinding.getRoot().setOnClickListener(v -> itemBinding.cbRoute.toggle());
            if (!first) {
                LinearLayout.LayoutParams params =
                        (LinearLayout.LayoutParams) itemBinding.getRoot().getLayoutParams();
                params.topMargin = cardGap;
                itemBinding.getRoot().setLayoutParams(params);
            }
            first = false;
            binding.llRoutesServed.addView(itemBinding.getRoot());
        }
        updateScopeStatus();
    }

    private void updateScopeStatus() {
        if (binding == null) {
            return;
        }
        boolean containsCurrent = currentRouteId != null
                && !currentRouteId.isEmpty()
                && selectedRouteIds.contains(currentRouteId);
        binding.tvBusScopeStatus.setText(BusFormHelper.scopeStatus(
                selectedRouteIds.size(), containsCurrent));
    }

    private void setAmPm(boolean pm) {
        if (isSaving || isLoadingExisting) {
            return;
        }
        isPm = pm;
        updateAmPmUi();
    }

    private void updateAmPmUi() {
        if (binding == null) {
            return;
        }
        binding.btnAmPmAm.setBackgroundResource(isPm
                ? R.drawable.bg_bus_ampm_inactive : R.drawable.bg_bus_ampm_active);
        binding.btnAmPmAm.setTextColor(ContextCompat.getColor(this,
                isPm ? R.color.rt_on_surface_variant : R.color.rt_on_primary_container));
        binding.btnAmPmPm.setBackgroundResource(isPm
                ? R.drawable.bg_bus_ampm_active : R.drawable.bg_bus_ampm_inactive);
        binding.btnAmPmPm.setTextColor(ContextCompat.getColor(this,
                isPm ? R.color.rt_on_primary_container : R.color.rt_on_surface_variant));
        binding.btnAmPmAm.setSelected(!isPm);
        binding.btnAmPmPm.setSelected(isPm);
    }

    private void clearTime() {
        if (binding == null || isSaving || isLoadingExisting) {
            return;
        }
        binding.etBusTime.setText("");
        binding.tvBusTimeError.setVisibility(View.GONE);
    }

    private void attemptSave() {
        if (binding == null || isSaving || isLoadingExisting) {
            return;
        }
        BusFormHelper.ValidationResult validation = BusFormHelper.validate(
                textOf(binding.etBusName), textOf(binding.etBusTime), isPm);
        binding.tvBusNameError.setVisibility(validation.nameError ? View.VISIBLE : View.GONE);
        binding.tvBusTimeError.setVisibility(validation.timeError ? View.VISIBLE : View.GONE);
        if (!validation.valid) {
            showFeedback(false,
                    BusFormHelper.VALIDATION_TITLE,
                    BusFormHelper.VALIDATION_DESC,
                    R.drawable.ic_error_filled,
                    R.color.rt_error_text);
            if (validation.nameError) {
                binding.etBusName.requestFocus();
            } else if (validation.timeError) {
                binding.etBusTime.requestFocus();
            }
            scrollToTop();
            return;
        }

        String name = validation.trimmedName;
        String fleet = BusFormHelper.trimToNull(textOf(binding.etBusReg));
        Operator operator = BusFormHelper.operatorAt(
                binding.spOperator.getSelectedItemPosition());
        ServiceClass serviceClass = BusFormHelper.serviceClassAt(
                binding.spServiceClass.getSelectedItemPosition());
        Integer departure = validation.departureMinuteOfDay;
        String notes = BusFormHelper.trimToNull(textOf(binding.etBusNotes));
        List<String> routeIds = new ArrayList<>(selectedRouteIds);

        if (pendingMode) {
            BusFormResult result = BusFormResult.forDraft(
                    name,
                    fleet,
                    operator,
                    serviceClass,
                    departure,
                    notes,
                    routeIds,
                    routeIds.size());
            setResult(RESULT_OK, BusFormContract.resultIntent(result));
            finish();
            return;
        }

        final BusEntity draft = new BusEntity(
                name, fleet, operator, serviceClass, departure, notes);
        final long existingId = editingBusId;
        setSaving(true);
        scrollToTop();
        executors.diskIO().execute(() -> {
            try {
                BusRouteRepository.SaveResult saved =
                        BusRouteRepository.saveBusWithRoutes(
                                database, existingId, draft, routeIds);
                executors.mainThread().execute(() -> {
                    if (binding == null || isFinishing() || isDestroyed()) {
                        return;
                    }
                    onSaveSuccess(saved, draft);
                });
            } catch (Exception exception) {
                executors.mainThread().execute(() -> {
                    if (binding == null || isFinishing() || isDestroyed()) {
                        return;
                    }
                    setSaving(false);
                    showFeedback(false,
                            BusFormHelper.SAVE_FAILED_TITLE,
                            BusFormHelper.SAVE_FAILED_DESC,
                            R.drawable.ic_error_filled,
                            R.color.rt_error_text);
                    scrollToTop();
                });
            }
        });
    }

    private void onSaveSuccess(@NonNull BusRouteRepository.SaveResult saved,
                               @NonNull BusEntity draft) {
        editingBusId = saved.busId;
        editingBusName = draft.displayName;
        updateAmPmUi();
        binding.etBusName.setText(draft.displayName);
        binding.etBusReg.setText(draft.fleetOrRegNumber != null ? draft.fleetOrRegNumber : "");
        binding.etBusNotes.setText(draft.notes != null ? draft.notes : "");
        binding.etBusTime.setText(BusFormHelper.formatTimeInput(draft.usualDepartureMinuteOfDay));
        hideValidationErrors();
        setSaving(false);
        applyModeUi();
        showFeedback(true,
                BusFormHelper.SAVED_TITLE,
                BusFormHelper.feedbackSavedDesc(saved.linkedRouteCount),
                R.drawable.ic_check_circle_filled,
                R.color.rt_primary);
        scrollToTop();
    }

    private void setSaving(boolean saving) {
        isSaving = saving;
        updateBusyUi();
    }

    private void setLoadingExisting(boolean loading) {
        isLoadingExisting = loading;
        updateBusyUi();
    }

    private void updateBusyUi() {
        if (binding == null) {
            return;
        }
        boolean busy = isSaving || isLoadingExisting;
        binding.btnSaveBus.setEnabled(!busy);
        binding.btnSaveBus.setClickable(!busy);
        binding.btnSaveBus.setAlpha(busy ? 0.6f : 1f);
        binding.btnCancelBus.setEnabled(!busy);
        binding.btnFeedbackViewBuses.setEnabled(!busy);
        if (isSaving) {
            binding.tvSaveBusLabel.setText(R.string.bus_saving);
        } else {
            updateSaveLabel();
        }
    }

    private void updateSaveLabel() {
        if (binding == null) {
            return;
        }
        boolean editing = editingBusId > 0L && !pendingMode;
        binding.tvSaveBusLabel.setText(editing
                ? R.string.bus_save_changes : R.string.bus_save);
    }

    private void showDeleteConfirmDialog() {
        if (binding == null || editingBusId <= 0L || isSaving) {
            return;
        }
        final long busId = editingBusId;
        final String name = editingBusName;
        DialogBusConfirmBinding dialogBinding =
                DialogBusConfirmBinding.inflate(getLayoutInflater());
        final Dialog dialog = new Dialog(this);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setContentView(dialogBinding.getRoot());
        dialog.setCanceledOnTouchOutside(true);

        dialogBinding.tvConfirmTitle.setText(BusFormHelper.deleteConfirmTitle(name));
        dialogBinding.tvConfirmDesc.setText(BusFormHelper.DELETE_CONFIRM_DESC);
        dialogBinding.btnConfirmProceed.setText(R.string.bus_confirm_delete);
        dialogBinding.btnConfirmCancel.setOnClickListener(v -> dialog.dismiss());
        dialogBinding.btnConfirmProceed.setOnClickListener(v -> {
            dialog.dismiss();
            deleteBus(busId);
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

    private void deleteBus(long busId) {
        if (isSaving || isLoadingExisting) {
            return;
        }
        setSaving(true);
        executors.diskIO().execute(() -> {
            boolean deleted;
            try {
                deleted = BusRouteRepository.deleteBus(database, busId);
            } catch (Exception exception) {
                deleted = false;
            }
            final boolean wasDeleted = deleted;
            executors.mainThread().execute(() -> {
                if (binding == null || isFinishing() || isDestroyed()) {
                    return;
                }
                if (!wasDeleted) {
                    setSaving(false);
                    showFeedback(false,
                            BusFormHelper.DELETE_FAILED_TITLE,
                            BusFormHelper.DELETE_FAILED_DESC,
                            R.drawable.ic_error_filled,
                            R.color.rt_error_text);
                    scrollToTop();
                    return;
                }
                loadNewBusIntoForm(null);
                setSaving(false);
                applyModeUi();
                renderRoutes();
                showFeedback(true,
                        BusFormHelper.DELETED_TITLE,
                        BusFormHelper.DELETED_DESC,
                        R.drawable.ic_check_circle_filled,
                        R.color.rt_primary);
                scrollToTop();
            });
        });
    }

    private void handleViewBuses() {
        if (binding == null || isSaving || isLoadingExisting) {
            return;
        }
        if (pendingMode) {
            BusFormHelper.ValidationResult validation = BusFormHelper.validate(
                    textOf(binding.etBusName), textOf(binding.etBusTime), isPm);
            if (!validation.valid) {
                binding.tvBusNameError.setVisibility(validation.nameError
                        ? View.VISIBLE : View.GONE);
                binding.tvBusTimeError.setVisibility(validation.timeError
                        ? View.VISIBLE : View.GONE);
                showFeedback(false,
                        BusFormHelper.VALIDATION_TITLE,
                        BusFormHelper.VALIDATION_DESC,
                        R.drawable.ic_error_filled,
                        R.color.rt_error_text);
                scrollToTop();
                return;
            }
            Operator operator = BusFormHelper.operatorAt(
                    binding.spOperator.getSelectedItemPosition());
            ServiceClass serviceClass = BusFormHelper.serviceClassAt(
                    binding.spServiceClass.getSelectedItemPosition());
            List<String> routeIds = new ArrayList<>(selectedRouteIds);
            BusFormResult result = BusFormResult.forDraft(
                    validation.trimmedName,
                    BusFormHelper.trimToNull(textOf(binding.etBusReg)),
                    operator,
                    serviceClass,
                    validation.departureMinuteOfDay,
                    BusFormHelper.trimToNull(textOf(binding.etBusNotes)),
                    routeIds,
                    routeIds.size());
            setResult(RESULT_OK, BusFormContract.resultIntent(result));
            finish();
            return;
        }
        String targetRouteId = pickManageRouteId();
        RouteBusesBottomSheet.newInstance(targetRouteId)
                .show(getSupportFragmentManager(), "route_buses_sheet");
    }

    @NonNull
    private String pickManageRouteId() {
        if (currentRouteId != null && !currentRouteId.isEmpty()
                && selectedRouteIds.contains(currentRouteId)) {
            return currentRouteId;
        }
        for (String routeId : selectedRouteIds) {
            if (routeExists(routeId)) {
                return routeId;
            }
        }
        if (currentRouteId != null && !currentRouteId.isEmpty()
                && routeExists(currentRouteId)) {
            return currentRouteId;
        }
        for (RouteEntity route : allRoutes) {
            if (route != null && route.routeId != null && !route.routeId.trim().isEmpty()) {
                return route.routeId;
            }
        }
        return "";
    }

    private boolean routeExists(@Nullable String routeId) {
        if (routeId == null) {
            return false;
        }
        for (RouteEntity route : allRoutes) {
            if (route != null && routeId.equals(route.routeId)) {
                return true;
            }
        }
        return false;
    }

    private void showFeedback(boolean success,
                              @NonNull String title,
                              @NonNull String description,
                              int iconRes,
                              int tintColorRes) {
        if (binding == null) {
            return;
        }
        binding.formFeedbackBanner.setVisibility(View.VISIBLE);
        binding.ivFeedbackIcon.setImageResource(iconRes);
        binding.ivFeedbackIcon.setImageTintList(ColorStateList.valueOf(
                ContextCompat.getColor(this, tintColorRes)));
        binding.tvFeedbackTitle.setText(title);
        binding.tvFeedbackDesc.setText(description);
    }

    private void hideFeedback() {
        if (binding != null) {
            binding.formFeedbackBanner.setVisibility(View.GONE);
        }
    }

    private void hideValidationErrors() {
        if (binding != null) {
            binding.tvBusNameError.setVisibility(View.GONE);
            binding.tvBusTimeError.setVisibility(View.GONE);
        }
    }

    private void scrollToTop() {
        if (binding != null) {
            binding.scrollAddBus.smoothScrollTo(0, 0);
        }
    }

    private void cancelAndFinish() {
        if (isSaving) {
            return;
        }
        finish();
    }

    @NonNull
    private static String textOf(@Nullable EditText editText) {
        if (editText == null || editText.getText() == null) {
            return "";
        }
        return editText.getText().toString();
    }

    private abstract static class SimpleTextWatcher implements TextWatcher {
        @Override
        public void beforeTextChanged(CharSequence s, int start, int count, int after) {
        }

        @Override
        public void onTextChanged(CharSequence s, int start, int before, int count) {
        }
    }
}
