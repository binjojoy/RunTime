package com.titandev.runtime.ui.corridor;

import android.database.sqlite.SQLiteConstraintException;
import android.os.Bundle;
import android.util.Log;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Spinner;

import androidx.activity.EdgeToEdge;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.recyclerview.widget.LinearLayoutManager;

import com.google.android.material.snackbar.Snackbar;
import com.titandev.runtime.R;
import com.titandev.runtime.RunTimeApplication;
import com.titandev.runtime.data.local.AppDatabase;
import com.titandev.runtime.data.local.AppExecutors;
import com.titandev.runtime.data.local.entity.BusEntity;
import com.titandev.runtime.data.local.entity.RouteEntity;
import com.titandev.runtime.data.local.entity.RouteStopEntity;
import com.titandev.runtime.data.local.entity.StopEntity;
import com.titandev.runtime.data.map.CorridorStop;
import com.titandev.runtime.data.map.FetchedCorridor;
import com.titandev.runtime.data.map.MapProvider;
import com.titandev.runtime.data.map.MapResult;
import com.titandev.runtime.data.map.PlaceCandidate;
import com.titandev.runtime.databinding.ActivityAddCorridorBinding;
import com.titandev.runtime.domain.Operator;
import com.titandev.runtime.domain.ServiceClass;
import com.titandev.runtime.domain.StopType;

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

        setupPickersAndPreview();
        setupListeners();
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
    }

    private void setupListeners() {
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
                    binding.previewSection.setVisibility(View.VISIBLE);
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
                            cs.source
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
                        busToSave.primaryRouteId = routeId;
                        database.busDao().insert(busToSave);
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

        LinearLayout container = new LinearLayout(this);
        container.setOrientation(LinearLayout.VERTICAL);
        int pad = getResources().getDimensionPixelSize(R.dimen.rt_space_lg);
        container.setPadding(pad, pad, pad, 0);

        EditText etName = new EditText(this);
        etName.setHint(R.string.manual_stop_name_hint);
        if (existing != null) {
            etName.setText(existing.stopName);
        }
        container.addView(etName);

        Spinner spType = new Spinner(this);
        ArrayAdapter<StopType> typeAdapter = new ArrayAdapter<>(
                this, android.R.layout.simple_spinner_dropdown_item, StopType.values());
        spType.setAdapter(typeAdapter);
        container.addView(spType);

        EditText etCode = new EditText(this);
        etCode.setHint(R.string.manual_stop_code_hint);
        if (existing != null && existing.stopCode != null && !existing.stopCode.isEmpty()) {
            etCode.setText(existing.stopCode);
        }
        container.addView(etCode);

        StopType initialType = existing != null ? existing.stopType : StopType.PASSING_STOP;
        spType.setSelection(initialType.ordinal());
        etCode.setVisibility(initialType == StopType.PASSING_STOP ? View.GONE : View.VISIBLE);
        spType.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                StopType selected = (StopType) spType.getSelectedItem();
                if (selected == StopType.PASSING_STOP) {
                    etCode.setText("");
                    etCode.setVisibility(View.GONE);
                } else {
                    etCode.setVisibility(View.VISIBLE);
                }
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {
            }
        });

        Spinner spPosition = null;
        if (!isEdit) {
            spPosition = new Spinner(this);
            List<String> positionOptions = new ArrayList<>();
            positionOptions.add(getString(R.string.manual_stop_position_end));
            for (int i = 0; i < currentItems.size(); i++) {
                positionOptions.add(getString(
                        R.string.manual_stop_position_format,
                        i + 1,
                        currentItems.get(i).stop.stopName));
            }
            spPosition.setAdapter(new ArrayAdapter<>(
                    this, android.R.layout.simple_spinner_dropdown_item, positionOptions));
            container.addView(spPosition);
        }

        final Spinner positionSpinner = spPosition;
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(isEdit ? R.string.manual_stop_edit_title : R.string.manual_stop_dialog_title)
                .setView(container)
                .setPositiveButton(isEdit ? R.string.manual_stop_save : R.string.manual_stop_add, null)
                .setNegativeButton(R.string.manual_stop_cancel, null)
                .create();

        dialog.setOnShowListener(ignored -> dialog.getButton(AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener(v -> {
                    String name = etName.getText() != null
                            ? etName.getText().toString().trim()
                            : "";
                    if (name.isEmpty()) {
                        etName.setError(getString(R.string.manual_stop_name_required));
                        return;
                    }
                    StopType type = (StopType) spType.getSelectedItem();
                    if (type == null) {
                        type = StopType.PASSING_STOP;
                    }
                    String rawCode = type == StopType.PASSING_STOP
                            ? ""
                            : (etCode.getText() != null ? etCode.getText().toString().trim() : "");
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
                        if (positionSpinner != null) {
                            int selectedPosition = positionSpinner.getSelectedItemPosition();
                            if (selectedPosition > 0) {
                                insertionIndex = Math.min(selectedPosition, currentItems.size());
                            }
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
        LinearLayout container = new LinearLayout(this);
        container.setOrientation(LinearLayout.VERTICAL);
        int pad = getResources().getDimensionPixelSize(R.dimen.rt_space_lg);
        container.setPadding(pad, pad, pad, 0);

        EditText etName = new EditText(this);
        etName.setHint(R.string.add_bus_name_hint);
        container.addView(etName);

        EditText etReg = new EditText(this);
        etReg.setHint(R.string.add_bus_reg_hint);
        container.addView(etReg);

        Spinner spOperator = new Spinner(this);
        spOperator.setAdapter(new ArrayAdapter<>(
                this, android.R.layout.simple_spinner_dropdown_item, Operator.values()));
        container.addView(spOperator);

        Spinner spServiceClass = new Spinner(this);
        spServiceClass.setAdapter(new ArrayAdapter<>(
                this, android.R.layout.simple_spinner_dropdown_item, ServiceClass.values()));
        container.addView(spServiceClass);

        new AlertDialog.Builder(this)
                .setTitle(R.string.add_bus_dialog_title)
                .setView(container)
                .setPositiveButton(R.string.manual_stop_add, (dialog, which) -> {
                    String name = etName.getText() != null ? etName.getText().toString().trim() : "";
                    if (name.isEmpty()) {
                        return;
                    }
                    String reg = etReg.getText() != null ? etReg.getText().toString().trim() : "";
                    Operator operator = (Operator) spOperator.getSelectedItem();
                    ServiceClass serviceClass = (ServiceClass) spServiceClass.getSelectedItem();

                    pendingBus = new BusEntity(
                            name,
                            reg.isEmpty() ? null : reg,
                            operator,
                            serviceClass,
                            null,
                            null,
                            null
                    );
                    binding.tvAttachedBus.setVisibility(View.VISIBLE);
                    binding.tvAttachedBus.setText(getString(
                            R.string.add_bus_attached_format,
                            name,
                            operator.name(),
                            serviceClass.name()));
                })
                .setNegativeButton(R.string.manual_stop_cancel, null)
                .show();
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
            case INVALID_INPUT:
            default:
                resId = R.string.add_corridor_error_invalid;
                break;
        }
        String msg = getString(resId);
        if (detail != null && !detail.trim().isEmpty() && status == MapResult.Status.SERVER_ERROR) {
            msg = msg + " (" + detail.trim() + ")";
        }
        showErrorMessage(msg);
    }

    private void showErrorMessage(@NonNull String message) {
        binding.errorBanner.setVisibility(View.VISIBLE);
        binding.tvErrorMessage.setText(message);
    }

    private void hideError() {
        binding.errorBanner.setVisibility(View.GONE);
    }
}
