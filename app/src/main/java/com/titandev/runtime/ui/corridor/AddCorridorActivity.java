package com.titandev.runtime.ui.corridor;

import android.database.sqlite.SQLiteConstraintException;
import android.os.Bundle;
import android.util.Log;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;

import androidx.activity.EdgeToEdge;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.recyclerview.widget.LinearLayoutManager;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.snackbar.Snackbar;
import com.titandev.runtime.R;
import com.titandev.runtime.RunTimeApplication;
import com.titandev.runtime.data.local.AppDatabase;
import com.titandev.runtime.data.local.AppExecutors;
import com.titandev.runtime.data.local.entity.BusEntity;
import com.titandev.runtime.data.local.entity.BusRouteEntity;
import com.titandev.runtime.data.local.entity.RouteEntity;
import com.titandev.runtime.data.local.entity.RouteStopEntity;
import com.titandev.runtime.data.local.entity.StopEntity;
import com.titandev.runtime.data.map.CorridorStop;
import com.titandev.runtime.data.map.FetchedCorridor;
import com.titandev.runtime.data.map.MapProvider;
import com.titandev.runtime.data.map.MapResult;
import com.titandev.runtime.data.map.PlaceCandidate;
import com.titandev.runtime.data.seed.SavedRouteSeed;
import com.titandev.runtime.databinding.ActivityAddCorridorBinding;
import com.titandev.runtime.databinding.DialogManualStopBinding;
import com.titandev.runtime.domain.Operator;
import com.titandev.runtime.domain.ServiceClass;
import com.titandev.runtime.domain.StopType;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.UUID;

/**
 * Corridor creation activity: explicit Nominatim place search, OSRM/Overpass corridor fetch,
 * stopCode editing (STAND/MAJOR_HUB only), manual stop / BusEntity attachment, and Room save.
 */
public class AddCorridorActivity extends AppCompatActivity {

    private static final String TAG = "AddCorridorActivity";

    private ActivityAddCorridorBinding binding;
    private AppExecutors executors;
    private AppDatabase database;
    private MapProvider mapProvider;

    private PlaceCandidateAdapter originAdapter;
    private PlaceCandidateAdapter destAdapter;
    private CorridorStopPreviewAdapter stopPreviewAdapter;
    private SavedRouteSeedPreviewAdapter savedRoutePreviewAdapter;
    @Nullable
    private SavedRouteSeed.Document savedRouteDocument;

    @Nullable
    private PlaceCandidate selectedOrigin;
    @Nullable
    private PlaceCandidate selectedDestination;
    @Nullable
    private FetchedCorridor fetchedCorridor;
    @Nullable
    private BusEntity pendingBus;

    @Nullable
    private Runnable lastFailedAction;
    private boolean isSaving = false;
    private boolean pendingDegradedSave = false;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        EdgeToEdge.enable(this);
        super.onCreate(savedInstanceState);
        binding = ActivityAddCorridorBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        ViewCompat.setOnApplyWindowInsetsListener(binding.addCorridorRoot, (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom);
            return insets;
        });

        RunTimeApplication app = (RunTimeApplication) getApplication();
        executors = app.getExecutors();
        database = app.getDatabase();
        mapProvider = app.getMapProvider();

        binding.toolbar.setNavigationOnClickListener(v -> finish());

        getSupportFragmentManager().setFragmentResultListener(
                AddBusBottomSheet.RESULT_KEY, this, (requestKey, result) -> handleBusResult(result));

        setupPickersAndPreview();
        setupListeners();
        loadSavedRoutes();
    }

    private void handleBusResult(@NonNull Bundle result) {
        String name = result.getString(AddBusBottomSheet.KEY_DISPLAY_NAME);
        if (name == null || name.trim().isEmpty()) {
            return;
        }
        name = name.trim();
        String fleet = result.getString(AddBusBottomSheet.KEY_FLEET);

        Operator operator = Operator.KSRTC;
        String operatorName = result.getString(AddBusBottomSheet.KEY_OPERATOR);
        if (operatorName != null) {
            try {
                operator = Operator.valueOf(operatorName);
            } catch (IllegalArgumentException ignored) {
                // Fall back to KSRTC if a malformed persisted value arrives.
            }
        }

        ServiceClass serviceClass = ServiceClass.ORD;
        String serviceName = result.getString(AddBusBottomSheet.KEY_SERVICE_CLASS);
        if (serviceName != null) {
            try {
                serviceClass = ServiceClass.valueOf(serviceName);
            } catch (IllegalArgumentException ignored) {
                // Fall back to ORD if a malformed persisted value arrives.
            }
        }

        int departureValue = result.getInt(AddBusBottomSheet.KEY_DEPARTURE_MINUTE, -1);
        Integer departureMinute = (departureValue >= 0 && departureValue < 24 * 60)
                ? departureValue : null;
        String notes = result.getString(AddBusBottomSheet.KEY_NOTES);

        pendingBus = new BusEntity(
                name,
                fleet,
                operator,
                serviceClass,
                departureMinute,
                notes);
        binding.tvAttachedBus.setVisibility(View.VISIBLE);
        if (departureMinute != null) {
            binding.tvAttachedBus.setText(getString(
                    R.string.add_bus_attached_departure_format,
                    name,
                    formatOperator(operator),
                    serviceClass.name(),
                    AddBusBottomSheet.formatDeparture(departureMinute)));
        } else {
            binding.tvAttachedBus.setText(getString(
                    R.string.add_bus_attached_format,
                    name,
                    formatOperator(operator),
                    serviceClass.name()));
        }
    }

    @NonNull
    private String formatOperator(@NonNull Operator operator) {
        if (operator == Operator.KSRTC) {
            return getString(R.string.add_bus_operator_ksrtc);
        }
        if (operator == Operator.PRIVATE) {
            return getString(R.string.add_bus_operator_private);
        }
        return getString(R.string.add_bus_operator_other);
    }

    private void setupPickersAndPreview() {
        originAdapter = new PlaceCandidateAdapter(candidate -> {
            selectedOrigin = candidate;
            binding.etOriginQuery.setText(candidate.shortName);
            binding.rvOriginResults.setVisibility(View.GONE);
            updateFetchButtonState();
        });
        binding.rvOriginResults.setLayoutManager(new LinearLayoutManager(this));
        binding.rvOriginResults.setAdapter(originAdapter);

        destAdapter = new PlaceCandidateAdapter(candidate -> {
            selectedDestination = candidate;
            binding.etDestQuery.setText(candidate.shortName);
            binding.rvDestResults.setVisibility(View.GONE);
            updateFetchButtonState();
        });
        binding.rvDestResults.setLayoutManager(new LinearLayoutManager(this));
        binding.rvDestResults.setAdapter(destAdapter);

        stopPreviewAdapter = new CorridorStopPreviewAdapter();
        stopPreviewAdapter.setOnManualStopEditListener(this::showEditManualStopDialog);
        binding.rvStopsPreview.setLayoutManager(new LinearLayoutManager(this));
        binding.rvStopsPreview.setAdapter(stopPreviewAdapter);

        savedRoutePreviewAdapter = new SavedRouteSeedPreviewAdapter();
        binding.rvSavedRouteStopsPreview.setLayoutManager(new LinearLayoutManager(this));
        binding.rvSavedRouteStopsPreview.setAdapter(savedRoutePreviewAdapter);
    }

    private void setupListeners() {
        binding.actvSavedRoute.setOnItemClickListener((parent, view, position, id) -> {
            if (savedRouteDocument != null && savedRouteDocument.routes != null
                    && position >= 0 && position < savedRouteDocument.routes.size()) {
                selectSavedRoute(savedRouteDocument.routes.get(position));
            }
        });
        binding.btnSearchOrigin.setOnClickListener(v -> searchOrigin());
        binding.etOriginQuery.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                searchOrigin();
                return true;
            }
            return false;
        });

        binding.btnSearchDest.setOnClickListener(v -> searchDestination());
        binding.etDestQuery.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                searchDestination();
                return true;
            }
            return false;
        });

        binding.btnFetchCorridor.setOnClickListener(v -> fetchCorridor());
        binding.btnRetry.setOnClickListener(v -> {
            if (lastFailedAction != null) {
                lastFailedAction.run();
            }
        });

        binding.btnAddManualStop.setOnClickListener(v -> showManualStopDialog(-1));
        binding.btnAddBus.setOnClickListener(v -> showAddBusDialog());
        binding.btnSaveCorridor.setOnClickListener(v -> saveCorridor());
    }

    private void loadSavedRoutes() {
        executors.diskIO().execute(() -> {
            SavedRouteSeed.Document document = null;
            Exception failure = null;
            try {
                document = SavedRouteSeed.load(getAssets());
            } catch (IOException | IllegalArgumentException exception) {
                failure = exception;
            }
            final SavedRouteSeed.Document loadedDocument = document;
            final Exception loadFailure = failure;
            executors.mainThread().execute(() -> {
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                if (loadFailure != null) {
                    Log.e(TAG, "Failed to load offline saved routes", loadFailure);
                    showErrorMessage(getString(R.string.add_corridor_error_saved_routes));
                    return;
                }
                savedRouteDocument = loadedDocument;
                List<String> routeNames = new ArrayList<>();
                for (SavedRouteSeed.Route route : loadedDocument.routes) {
                    routeNames.add(route.name);
                }
                binding.actvSavedRoute.setAdapter(new ArrayAdapter<>(
                        this, android.R.layout.simple_list_item_1, routeNames));
            });
        });
    }

    private void selectSavedRoute(@NonNull SavedRouteSeed.Route route) {
        fetchedCorridor = null;
        selectedOrigin = null;
        selectedDestination = null;
        lastFailedAction = null;
        pendingDegradedSave = false;
        stopPreviewAdapter.submitStops(new ArrayList<>());
        binding.previewSection.setVisibility(View.GONE);
        binding.rvOriginResults.setVisibility(View.GONE);
        binding.rvDestResults.setVisibility(View.GONE);
        updateFetchButtonState();
        if (route.stops.size() >= 2) {
            binding.etOriginQuery.setText(route.stops.get(0).name);
            binding.etDestQuery.setText(route.stops.get(route.stops.size() - 1).name);
        }

        if (!route.isSaveable()) {
            List<String> missing = route.getUnresolvedStopNames();
            int count = missing.size();
            StringBuilder names = new StringBuilder();
            int displayedCount = Math.min(5, missing.size());
            for (int i = 0; i < displayedCount; i++) {
                if (i > 0) {
                    names.append(", ");
                }
                names.append(missing.get(i));
            }
            if (missing.size() > displayedCount) {
                if (names.length() > 0) {
                    names.append(", ");
                }
                names.append(getString(
                        R.string.add_corridor_saved_route_more,
                        missing.size() - displayedCount));
            }
            if (names.length() == 0) {
                names.append(getString(R.string.add_corridor_saved_route_missing_geometry));
            }
            savedRoutePreviewAdapter.submitStops(route.stops);
            binding.rvStopsPreview.setVisibility(View.GONE);
            binding.rvSavedRouteStopsPreview.setVisibility(View.VISIBLE);
            binding.previewSection.setVisibility(View.VISIBLE);
            setPreviewControlsEnabled(false);
            showErrorMessage(getString(
                    R.string.add_corridor_saved_route_missing, count, names.toString()));
            return;
        }

        try {
            fetchedCorridor = route.toFetchedCorridor(savedRouteDocument.attribution);
        } catch (IllegalStateException exception) {
            Log.e(TAG, "Saved route passed validation but could not be loaded", exception);
            showErrorMessage(getString(R.string.add_corridor_error_saved_routes));
            return;
        }
        selectedOrigin = fetchedCorridor.origin;
        selectedDestination = fetchedCorridor.destination;
        binding.etOriginQuery.setText(selectedOrigin.shortName);
        binding.etDestQuery.setText(selectedDestination.shortName);
        stopPreviewAdapter.submitStops(fetchedCorridor.orderedStops);
        binding.rvStopsPreview.setVisibility(View.VISIBLE);
        binding.rvSavedRouteStopsPreview.setVisibility(View.GONE);
        binding.previewSection.setVisibility(View.VISIBLE);
        setPreviewControlsEnabled(true);
        updateFetchButtonState();
        hideError();
        List<String> unmappedStops = route.getUnresolvedStopNames();
        if (!unmappedStops.isEmpty()) {
            binding.btnAddManualStop.setVisibility(View.GONE);
            showErrorMessage(getString(
                    R.string.add_corridor_saved_route_partial,
                    unmappedStops.size()));
        }
    }

    private void setPreviewControlsEnabled(boolean enabled) {
        binding.btnAddManualStop.setVisibility(enabled ? View.VISIBLE : View.GONE);
        binding.btnAddBus.setVisibility(enabled ? View.VISIBLE : View.GONE);
        binding.btnSaveCorridor.setEnabled(enabled);
    }

    private void searchOrigin() {
        String query = binding.etOriginQuery.getText() != null
                ? binding.etOriginQuery.getText().toString().trim()
                : "";
        if (query.isEmpty()) {
            showError(MapResult.Status.INVALID_INPUT, null);
            return;
        }
        lastFailedAction = this::searchOrigin;
        showLoading(getString(R.string.add_corridor_searching));
        executors.networkIO().execute(() -> {
            MapResult<List<PlaceCandidate>> result = mapProvider.searchPlaces(query, null, null);
            executors.mainThread().execute(() -> {
                hideLoading();
                if (result.isSuccess() && result.data != null) {
                    if (result.data.isEmpty()) {
                        showErrorMessage(getString(R.string.add_corridor_no_places));
                        binding.rvOriginResults.setVisibility(View.GONE);
                    } else {
                        hideError();
                        originAdapter.submitList(result.data);
                        binding.rvOriginResults.setVisibility(View.VISIBLE);
                    }
                } else {
                    showError(result.status, result.errorMessage);
                }
            });
        });
    }

    private void searchDestination() {
        String query = binding.etDestQuery.getText() != null
                ? binding.etDestQuery.getText().toString().trim()
                : "";
        if (query.isEmpty()) {
            showError(MapResult.Status.INVALID_INPUT, null);
            return;
        }
        lastFailedAction = this::searchDestination;
        showLoading(getString(R.string.add_corridor_searching));
        executors.networkIO().execute(() -> {
            MapResult<List<PlaceCandidate>> result = mapProvider.searchPlaces(query, null, null);
            executors.mainThread().execute(() -> {
                hideLoading();
                if (result.isSuccess() && result.data != null) {
                    if (result.data.isEmpty()) {
                        showErrorMessage(getString(R.string.add_corridor_no_places));
                        binding.rvDestResults.setVisibility(View.GONE);
                    } else {
                        hideError();
                        destAdapter.submitList(result.data);
                        binding.rvDestResults.setVisibility(View.VISIBLE);
                    }
                } else {
                    showError(result.status, result.errorMessage);
                }
            });
        });
    }

    private void fetchCorridor() {
        if (selectedOrigin == null || selectedDestination == null) {
            showError(MapResult.Status.INVALID_INPUT, null);
            return;
        }
        lastFailedAction = this::fetchCorridor;
        showLoading(getString(R.string.add_corridor_fetching));
        final PlaceCandidate origin = selectedOrigin;
        final PlaceCandidate dest = selectedDestination;
        executors.networkIO().execute(() -> {
            MapResult<FetchedCorridor> result = mapProvider.fetchCorridorRoute(origin, dest);
            executors.mainThread().execute(() -> {
                hideLoading();
                if (result.isSuccess() && result.data != null) {
                    hideError();
                    fetchedCorridor = result.data;
                    stopPreviewAdapter.submitStops(result.data.orderedStops);
                    binding.rvStopsPreview.setVisibility(View.VISIBLE);
                    binding.rvSavedRouteStopsPreview.setVisibility(View.GONE);
                    binding.previewSection.setVisibility(View.VISIBLE);
                    setPreviewControlsEnabled(true);
                    if (result.data.hasIntermediateStops()) {
                        pendingDegradedSave = false;
                    } else {
                        // Explicit informed fallback: a route without intermediate
                        // stops may only be saved after the user confirms.
                        pendingDegradedSave = true;
                    }
                    if (result.data.stopEnrichmentWarning != null) {
                        int warningResId = result.data.hasIntermediateStops()
                                ? R.string.add_corridor_enrichment_partial
                                : R.string.add_corridor_enrichment_empty;
                        showErrorMessage(getString(warningResId,
                                result.data.stopEnrichmentWarning));
                    } else if (pendingDegradedSave) {
                        showErrorMessage(getString(R.string.add_corridor_degraded_no_stops));
                    }
                } else {
                    showError(result.status, result.errorMessage);
                }
            });
        });
    }

    private void saveCorridor() {
        if (isSaving || fetchedCorridor == null) {
            return;
        }
        if (fetchedCorridor.orderedStops.size() < 2
                || !fetchedCorridor.orderedStops.get(0).hasCoordinates
                || !fetchedCorridor.orderedStops.get(
                        fetchedCorridor.orderedStops.size() - 1).hasCoordinates) {
            showErrorMessage(getString(R.string.add_corridor_saved_route_missing_geometry));
            return;
        }
        for (CorridorStop stop : fetchedCorridor.orderedStops) {
            if (stop.hasCoordinates
                    && (!Double.isFinite(stop.latitude) || !Double.isFinite(stop.longitude)
                    || stop.latitude < -90.0 || stop.latitude > 90.0
                    || stop.longitude < -180.0 || stop.longitude > 180.0)) {
                showErrorMessage(getString(R.string.add_corridor_saved_route_missing_geometry));
                return;
            }
        }
        if (pendingDegradedSave) {
            showDegradedSaveDialog();
            return;
        }
        lastFailedAction = this::saveCorridor;
        List<CorridorStopPreviewAdapter.EditableStop> previewItems = stopPreviewAdapter.getItems();
        if (previewItems.isEmpty()) {
            showErrorMessage(getString(R.string.add_corridor_error_empty_stops));
            return;
        }

        isSaving = true;
        binding.btnSaveCorridor.setEnabled(false);
        binding.btnSaveCorridor.setText(R.string.add_corridor_saving);
        hideError();

        final FetchedCorridor corridor = fetchedCorridor;
        final List<CorridorStopPreviewAdapter.EditableStop> itemsSnapshot = new ArrayList<>(previewItems);
        final BusEntity busToSave = pendingBus;

        executors.diskIO().execute(() -> {
            try {
                String routeId = UUID.randomUUID().toString();
                String routeName = corridor.origin.shortName + " - " + corridor.destination.shortName;

                // Keep one row per stop id. Duplicate stop ids in the preview would otherwise
                // violate both the stops primary key and the route_stops composite key.
                LinkedHashMap<String, StopEntity> uniqueStops = new LinkedHashMap<>();
                List<RouteStopEntity> routeStopEntities = new ArrayList<>(itemsSnapshot.size());

                for (int i = 0; i < itemsSnapshot.size(); i++) {
                    CorridorStopPreviewAdapter.EditableStop item = itemsSnapshot.get(i);
                    CorridorStop cs = item.stop;
                    if (cs.stopId == null || cs.stopId.trim().isEmpty()) {
                        throw new IllegalStateException("Stop id is missing at index " + i);
                    }
                    String stopId = cs.stopId.trim();
                    if (uniqueStops.containsKey(stopId)) {
                        Log.w(TAG, "Skipping duplicate stop id " + stopId + " at index " + i);
                        continue;
                    }
                    String finalCode = (cs.stopType == StopType.PASSING_STOP) ? null : item.editedStopCode;

                    uniqueStops.put(stopId, new StopEntity(
                            stopId,
                            cs.stopName,
                            finalCode,
                            cs.stopType,
                            cs.isFareStage,
                            cs.latitude,
                            cs.longitude,
                            defaultDwellForType(cs.stopType),
                            null,
                            cs.source,
                            cs.hasCoordinates,
                            cs.coordinateStatus
                    ));

                    routeStopEntities.add(new RouteStopEntity(
                            routeId,
                            stopId,
                            routeStopEntities.size(),
                            Math.max(0.0, cs.distanceFromOriginKm),
                            Math.max(0L, cs.mapBaselineOffsetSec),
                            cs.stopType != StopType.PASSING_STOP
                    ));
                }

                if (uniqueStops.isEmpty()) {
                    throw new IllegalStateException("Corridor has no valid stops");
                }

                List<StopEntity> stopEntities = new ArrayList<>(uniqueStops.values());
                StopEntity originStop = stopEntities.get(0);
                StopEntity destinationStop = stopEntities.get(stopEntities.size() - 1);

                RouteEntity routeEntity = new RouteEntity(
                        routeId,
                        routeName,
                        originStop.stopId,
                        destinationStop.stopId,
                        Math.max(0.0, corridor.totalDistanceKm),
                        Math.max(0L, corridor.carBaselineDurationSec),
                        corridor.polylineEncoded,
                        corridor.attribution,
                        System.currentTimeMillis()
                );

                database.runInTransaction(() -> {
                    // Foreign-key order: stops first, route second, join rows third, bus last.
                    // @Upsert updates existing rows without DELETE, so RESTRICT FKs from trips
                    // or other routes are never tripped while re-saving a shared stop.
                    database.stopDao().upsertAll(stopEntities);
                    database.routeDao().upsertRoute(routeEntity);
                    database.routeDao().upsertRouteStops(routeStopEntities);
                    if (busToSave != null) {
                        long newBusId = database.busDao().insert(busToSave);
                        database.busDao().insertBusRoute(new BusRouteEntity(newBusId, routeId));
                    }
                });

                executors.mainThread().execute(() -> {
                    if (isFinishing() || isDestroyed()) {
                        return;
                    }
                    isSaving = false;
                    finish();
                });
            } catch (SQLiteConstraintException e) {
                Log.e(TAG, "Constraint failure while saving corridor", e);
                executors.mainThread().execute(() ->
                        onSaveFailed(getString(R.string.add_corridor_error_constraint)));
            } catch (Exception e) {
                Log.e(TAG, "Failed to save corridor", e);
                executors.mainThread().execute(() ->
                        onSaveFailed(getString(R.string.add_corridor_error_save)));
            }
        });
    }

    private void showDegradedSaveDialog() {
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(R.string.add_corridor_degraded_dialog_title)
                .setMessage(R.string.add_corridor_degraded_dialog_message)
                .setPositiveButton(R.string.add_corridor_degraded_dialog_positive, (dialog1, which) -> {
                    pendingDegradedSave = false;
                    saveCorridor();
                })
                .setNegativeButton(R.string.add_corridor_degraded_dialog_negative, null)
                .create();
        dialog.show();
    }

    private void onSaveFailed(@NonNull String message) {
        if (isFinishing() || isDestroyed()) {
            return;
        }
        isSaving = false;
        binding.btnSaveCorridor.setEnabled(true);
        binding.btnSaveCorridor.setText(R.string.add_corridor_save_button);
        lastFailedAction = this::saveCorridor;
        showErrorMessage(message);
        Snackbar.make(binding.getRoot(), message, Snackbar.LENGTH_LONG).show();
    }

    private int defaultDwellForType(@NonNull StopType type) {
        switch (type) {
            case STAND:
                return 90;
            case MAJOR_HUB:
                return 45;
            case PASSING_STOP:
            default:
                return 25;
        }
    }

    private void showEditManualStopDialog(int position) {
        showManualStopDialog(position);
    }

    private void showManualStopDialog(int editPosition) {
        if (fetchedCorridor == null) {
            return;
        }
        final List<CorridorStopPreviewAdapter.EditableStop> currentItems =
                new ArrayList<>(stopPreviewAdapter.getItems());
        final boolean isEdit = editPosition >= 0 && editPosition < currentItems.size();
        final CorridorStop existing = isEdit ? currentItems.get(editPosition).stop : null;
        final DialogManualStopBinding dialogBinding = DialogManualStopBinding.inflate(getLayoutInflater());

        if (existing != null) {
            dialogBinding.etManualStopName.setText(existing.stopName);
            if (existing.stopCode != null && !existing.stopCode.isEmpty()) {
                dialogBinding.etManualStopCode.setText(existing.stopCode);
            }
        }

        final StopType[] stopTypes = StopType.values();
        List<String> typeOptions = new ArrayList<>();
        for (StopType type : stopTypes) {
            typeOptions.add(formatStopTypeLabel(type));
        }
        dialogBinding.spManualStopType.setAdapter(new ArrayAdapter<>(
                this, android.R.layout.simple_spinner_dropdown_item, typeOptions));

        final StopType initialType = existing != null ? existing.stopType : StopType.PASSING_STOP;
        dialogBinding.spManualStopType.setSelection(Math.max(0, initialType.ordinal()));
        dialogBinding.tilManualStopCode.setVisibility(
                initialType == StopType.PASSING_STOP ? View.GONE : View.VISIBLE);
        dialogBinding.spManualStopType.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                StopType selected = position >= 0 && position < stopTypes.length
                        ? stopTypes[position] : StopType.PASSING_STOP;
                if (selected == StopType.PASSING_STOP) {
                    dialogBinding.etManualStopCode.setText("");
                    dialogBinding.tilManualStopCode.setVisibility(View.GONE);
                } else {
                    dialogBinding.tilManualStopCode.setVisibility(View.VISIBLE);
                }
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {
            }
        });

        if (!isEdit) {
            List<String> positionOptions = new ArrayList<>();
            positionOptions.add(getString(R.string.manual_stop_position_end));
            for (int i = 0; i < currentItems.size(); i++) {
                positionOptions.add(getString(
                        R.string.manual_stop_position_format,
                        i + 1,
                        currentItems.get(i).stop.stopName));
            }
            dialogBinding.spManualStopPosition.setAdapter(new ArrayAdapter<>(
                    this, android.R.layout.simple_spinner_dropdown_item, positionOptions));
        } else {
            dialogBinding.tvManualStopPositionLabel.setVisibility(View.GONE);
            dialogBinding.spManualStopPosition.setVisibility(View.GONE);
        }

        AlertDialog dialog = new MaterialAlertDialogBuilder(this)
                .setTitle(isEdit ? R.string.manual_stop_edit_title : R.string.manual_stop_dialog_title)
                .setView(dialogBinding.getRoot())
                .setPositiveButton(isEdit ? R.string.manual_stop_save : R.string.manual_stop_add, null)
                .setNegativeButton(R.string.manual_stop_cancel, null)
                .create();

        dialog.setOnShowListener(ignored -> dialog.getButton(AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener(v -> {
                    String name = dialogBinding.etManualStopName.getText() != null
                            ? dialogBinding.etManualStopName.getText().toString().trim()
                            : "";
                    if (name.isEmpty()) {
                        dialogBinding.tilManualStopName.setError(
                                getString(R.string.manual_stop_name_required));
                        dialogBinding.etManualStopName.requestFocus();
                        return;
                    }
                    dialogBinding.tilManualStopName.setError(null);
                    int typePosition = dialogBinding.spManualStopType.getSelectedItemPosition();
                    StopType type = typePosition >= 0 && typePosition < stopTypes.length
                            ? stopTypes[typePosition] : StopType.PASSING_STOP;
                    String rawCode = type == StopType.PASSING_STOP
                            ? ""
                            : (dialogBinding.etManualStopCode.getText() != null
                                    ? dialogBinding.etManualStopCode.getText().toString().trim() : "");
                    String code = rawCode.isEmpty() ? null : rawCode;

                    if (isEdit && existing != null) {
                        CorridorStop updated = new CorridorStop(
                                existing.stopId,
                                name,
                                code,
                                type,
                                type != StopType.PASSING_STOP,
                                existing.latitude,
                                existing.longitude,
                                editPosition,
                                existing.distanceFromOriginKm,
                                existing.mapBaselineOffsetSec,
                                existing.source
                        );
                        stopPreviewAdapter.updateManualStop(editPosition, updated);
                    } else {
                        int insertionIndex = currentItems.size();
                        int selectedPosition = dialogBinding.spManualStopPosition.getSelectedItemPosition();
                        if (selectedPosition > 0) {
                            insertionIndex = Math.min(selectedPosition, currentItems.size());
                        }
                        CorridorStop manual = buildManualStop(
                                name, code, type, insertionIndex, currentItems);
                        stopPreviewAdapter.insertManualStop(insertionIndex, manual);
                    }
                    dialog.dismiss();
                }));
        dialog.show();
    }

    @NonNull
    private String formatStopTypeLabel(@NonNull StopType type) {
        switch (type) {
            case STAND:
                return getString(R.string.stop_type_stand);
            case MAJOR_HUB:
                return getString(R.string.stop_type_major_hub);
            case PASSING_STOP:
            default:
                return getString(R.string.stop_type_passing_stop);
        }
    }

    @NonNull
    private CorridorStop buildManualStop(@NonNull String name,
                                         @Nullable String code,
                                         @NonNull StopType type,
                                         int insertionIndex,
                                         @NonNull List<CorridorStopPreviewAdapter.EditableStop> currentItems) {
        CorridorStop previous = insertionIndex > 0
                ? currentItems.get(insertionIndex - 1).stop
                : null;
        CorridorStop next = insertionIndex < currentItems.size()
                ? currentItems.get(insertionIndex).stop
                : null;

        double lat;
        double lon;
        double distanceKm;
        long offsetSec;
        if (previous != null && next != null) {
            lat = (previous.latitude + next.latitude) / 2.0;
            lon = (previous.longitude + next.longitude) / 2.0;
            distanceKm = (previous.distanceFromOriginKm + next.distanceFromOriginKm) / 2.0;
            offsetSec = (previous.mapBaselineOffsetSec + next.mapBaselineOffsetSec) / 2L;
        } else if (previous != null) {
            lat = previous.latitude;
            lon = previous.longitude;
            distanceKm = previous.distanceFromOriginKm;
            offsetSec = previous.mapBaselineOffsetSec;
        } else if (next != null) {
            lat = next.latitude;
            lon = next.longitude;
            distanceKm = next.distanceFromOriginKm;
            offsetSec = next.mapBaselineOffsetSec;
        } else {
            lat = selectedDestination != null ? selectedDestination.latitude : 0.0;
            lon = selectedDestination != null ? selectedDestination.longitude : 0.0;
            distanceKm = fetchedCorridor != null ? fetchedCorridor.totalDistanceKm : 0.0;
            offsetSec = fetchedCorridor != null ? fetchedCorridor.carBaselineDurationSec : 0L;
        }

        return new CorridorStop(
                "manual_" + UUID.randomUUID().toString(),
                name,
                code,
                type,
                type != StopType.PASSING_STOP,
                lat,
                lon,
                insertionIndex,
                Math.max(0.0, distanceKm),
                Math.max(0L, offsetSec),
                "manual"
        );
    }

    private void showAddBusDialog() {
        String corridorLabel = null;
        if (fetchedCorridor != null) {
            corridorLabel = fetchedCorridor.origin.shortName + " \u2192 "
                    + fetchedCorridor.destination.shortName;
        }
        AddBusBottomSheet.newInstance(pendingBus, corridorLabel)
                .show(getSupportFragmentManager(), "add_bus_sheet");
    }

    private void updateFetchButtonState() {
        binding.btnFetchCorridor.setEnabled(selectedOrigin != null && selectedDestination != null);
    }

    private void showLoading(@NonNull String message) {
        binding.loadingRow.setVisibility(View.VISIBLE);
        binding.tvLoadingStatus.setText(message);
        binding.errorBanner.setVisibility(View.GONE);
    }

    private void hideLoading() {
        binding.loadingRow.setVisibility(View.GONE);
    }

    private void showError(@NonNull MapResult.Status status, @Nullable String detail) {
        int resId;
        switch (status) {
            case NETWORK_OFFLINE:
                resId = R.string.add_corridor_error_offline;
                break;
            case RATE_LIMITED:
                resId = R.string.add_corridor_error_rate_limited;
                break;
            case SERVER_ERROR:
                resId = R.string.add_corridor_error_server;
                break;
            case NO_ROUTE:
                resId = R.string.add_corridor_error_no_route;
                break;
            case TIMEOUT:
                resId = R.string.add_corridor_error_timeout;
                break;
            case INVALID_RESPONSE:
                resId = R.string.add_corridor_error_invalid_response;
                break;
            case HTTP_NOT_ACCEPTABLE:
                resId = R.string.add_corridor_error_not_acceptable;
                break;
            case INVALID_INPUT:
            default:
                resId = R.string.add_corridor_error_invalid;
                break;
        }
        String msg = getString(resId);
        if (detail != null && !detail.trim().isEmpty()
                && (status == MapResult.Status.SERVER_ERROR
                || status == MapResult.Status.INVALID_RESPONSE
                || status == MapResult.Status.TIMEOUT
                || status == MapResult.Status.HTTP_NOT_ACCEPTABLE)) {
            msg = msg + " (" + detail.trim() + ")";
        }
        showErrorMessage(msg);
    }

    private void showErrorMessage(@NonNull String message) {
        binding.errorBanner.setVisibility(View.VISIBLE);
        binding.tvErrorMessage.setText(message);
        binding.btnRetry.setVisibility(lastFailedAction == null ? View.GONE : View.VISIBLE);
    }

    private void hideError() {
        binding.errorBanner.setVisibility(View.GONE);
    }
}
