package com.titandev.runtime.ui.corridor;

import android.content.Context;
import android.database.sqlite.SQLiteConstraintException;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.os.Bundle;
import android.util.Log;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.TextView;

import androidx.activity.EdgeToEdge;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.recyclerview.widget.ItemTouchHelper;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.snackbar.Snackbar;
import com.titandev.runtime.R;
import com.titandev.runtime.RunTimeApplication;
import com.titandev.runtime.data.local.AppDatabase;
import com.titandev.runtime.data.local.AppExecutors;
import com.titandev.runtime.data.local.CorridorSaveRepository;
import com.titandev.runtime.data.local.RouteUsageGuard;
import com.titandev.runtime.data.local.StoredRouteCorridor;
import com.titandev.runtime.data.local.entity.BusEntity;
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
import com.titandev.runtime.domain.ManualStopPlacement;
import com.titandev.runtime.domain.OfflineRetryPolicy;
import com.titandev.runtime.domain.Operator;
import com.titandev.runtime.domain.ServiceClass;
import com.titandev.runtime.domain.StopCodeRules;
import com.titandev.runtime.domain.StopType;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Corridor creation and saved-route editing activity: explicit Nominatim place search,
 * OSRM/Overpass corridor fetch, manual stop placement with real selected locations, complete
 * stop editing/reorder/delete, stopCode enforcement (STAND/MAJOR_HUB only), BusEntity
 * attachment, and transactional Room save.
 */
public class AddCorridorActivity extends AppCompatActivity {

    public static final String EXTRA_ROUTE_ID = "extra_route_id";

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
    private String editRouteId;
    @Nullable
    private RouteEntity editingRoute;

    @Nullable
    private Runnable lastFailedAction;
    private boolean isSaving = false;
    private boolean pendingDegradedSave = false;
    @Nullable
    private ConnectivityManager connectivityManager;
    @Nullable
    private ConnectivityManager.NetworkCallback networkCallback;
    private boolean networkAvailable = true;
    private boolean lastFailureWasOffline = false;
    private boolean requestInFlight = false;

    private static final class ManualLocationSelection {
        double latitude;
        double longitude;
        @NonNull
        String label = "";
        boolean hasSelection = false;
        boolean locationChanged = false;
    }

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        EdgeToEdge.enable(this);
        super.onCreate(savedInstanceState);
        binding = ActivityAddCorridorBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        ViewGroup.MarginLayoutParams titleParams =
                (ViewGroup.MarginLayoutParams) binding.topBar.tvHeaderTitle.getLayoutParams();
        titleParams.setMarginStart(getResources().getDimensionPixelSize(R.dimen.rt_space_sm));
        binding.topBar.tvHeaderTitle.setLayoutParams(titleParams);

        ViewCompat.setOnApplyWindowInsetsListener(binding.addCorridorRoot, (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom);
            return insets;
        });

        RunTimeApplication app = (RunTimeApplication) getApplication();
        executors = app.getExecutors();
        database = app.getDatabase();
        mapProvider = app.getMapProvider();
        setupConnectivityRecovery();

        binding.topBar.tvHeaderTitle.setText(R.string.add_corridor_title);
        binding.topBar.btnBack.setOnClickListener(v -> finish());

        getSupportFragmentManager().setFragmentResultListener(
                AddBusBottomSheet.RESULT_KEY, this, (requestKey, result) -> handleBusResult(result));

        String requestedRouteId = getIntent().getStringExtra(EXTRA_ROUTE_ID);
        if (requestedRouteId != null && !requestedRouteId.trim().isEmpty()) {
            editRouteId = requestedRouteId.trim();
        }

        setupPickersAndPreview();
        setupListeners();
        if (editRouteId != null) {
            binding.topBar.tvHeaderTitle.setText(R.string.edit_corridor_title);
            binding.routeSetupCard.setVisibility(View.GONE);
            binding.btnSaveCorridor.setText(R.string.edit_corridor_save_button);
            setPreviewControlsEnabled(false);
            loadRouteForEdit(editRouteId);
        } else {
            loadSavedRoutes();
        }
    }

    private void setupConnectivityRecovery() {
        connectivityManager = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
        networkAvailable = isNetworkCurrentlyOnline();
        if (connectivityManager == null) {
            return;
        }
        networkCallback = new ConnectivityManager.NetworkCallback() {
            @Override
            public void onAvailable(@NonNull Network network) {
                runOnUiThread(() -> handleNetworkAvailable());
            }

            @Override
            public void onLost(@NonNull Network network) {
                runOnUiThread(() -> {
                    networkAvailable = isNetworkCurrentlyOnline();
                });
            }
        };
        try {
            connectivityManager.registerDefaultNetworkCallback(networkCallback);
        } catch (RuntimeException ignored) {
            networkCallback = null;
        }
    }

    private boolean isNetworkCurrentlyOnline() {
        if (connectivityManager == null) {
            return true;
        }
        try {
            Network active = connectivityManager.getActiveNetwork();
            if (active == null) {
                return false;
            }
            NetworkCapabilities capabilities =
                    connectivityManager.getNetworkCapabilities(active);
            return capabilities != null
                    && capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET);
        } catch (RuntimeException ignored) {
            return true;
        }
    }

    private void handleNetworkAvailable() {
        if (binding == null || isFinishing() || isDestroyed()) {
            return;
        }
        boolean wasOffline = !networkAvailable;
        networkAvailable = isNetworkCurrentlyOnline();
        if (!networkAvailable) {
            return;
        }
        boolean hasPendingAction = lastFailedAction != null;
        boolean shouldRetry = OfflineRetryPolicy.shouldAutoRetry(
                lastFailureWasOffline, true, requestInFlight, hasPendingAction);
        if (!wasOffline && !shouldRetry) {
            return;
        }
        if (shouldRetry) {
            lastFailureWasOffline = false;
            Snackbar.make(binding.getRoot(), R.string.add_corridor_network_restored,
                    Snackbar.LENGTH_SHORT).show();
            lastFailedAction.run();
        }
    }

    @Override
    protected void onDestroy() {
        if (connectivityManager != null && networkCallback != null) {
            try {
                connectivityManager.unregisterNetworkCallback(networkCallback);
            } catch (RuntimeException ignored) {
                // Best-effort cleanup.
            }
            networkCallback = null;
        }
        super.onDestroy();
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
        final ItemTouchHelper itemTouchHelper = new ItemTouchHelper(
                new ItemTouchHelper.SimpleCallback(
                        ItemTouchHelper.UP | ItemTouchHelper.DOWN, 0) {
                    @Override
                    public boolean isLongPressDragEnabled() {
                        return false;
                    }

                    @Override
                    public boolean onMove(@NonNull RecyclerView recyclerView,
                                          @NonNull RecyclerView.ViewHolder viewHolder,
                                          @NonNull RecyclerView.ViewHolder target) {
                        int fromPosition = viewHolder.getBindingAdapterPosition();
                        int toPosition = target.getBindingAdapterPosition();
                        if (fromPosition == RecyclerView.NO_POSITION
                                || toPosition == RecyclerView.NO_POSITION) {
                            return false;
                        }
                        stopPreviewAdapter.moveStop(fromPosition, toPosition);
                        return true;
                    }

                    @Override
                    public void onSwiped(@NonNull RecyclerView.ViewHolder viewHolder, int direction) {
                        // Swipe-to-delete is intentionally not used; deletes go through the
                        // explicit Remove action to avoid accidental route changes.
                    }

                    @Override
                    public void clearView(@NonNull RecyclerView recyclerView,
                                          @NonNull RecyclerView.ViewHolder viewHolder) {
                        super.clearView(recyclerView, viewHolder);
                        recalculatePreviewStops();
                    }
                });
        itemTouchHelper.attachToRecyclerView(binding.rvStopsPreview);
        stopPreviewAdapter.setOnStopActionListener(new CorridorStopPreviewAdapter.OnStopActionListener() {
            @Override
            public void onEditStop(int position) {
                showManualStopDialog(position);
            }

            @Override
            public void onDeleteStop(int position) {
                if (stopPreviewAdapter.getItemCount() <= 2) {
                    Snackbar.make(binding.getRoot(),
                            R.string.stop_delete_min_two,
                            Snackbar.LENGTH_SHORT).show();
                    return;
                }
                stopPreviewAdapter.removeStop(position);
                recalculatePreviewStops();
            }

            @Override
            public void onMoveStop(int fromPosition, int toPosition) {
                stopPreviewAdapter.moveStop(fromPosition, toPosition);
                recalculatePreviewStops();
            }

            @Override
            public void onStartDrag(@NonNull RecyclerView.ViewHolder holder) {
                itemTouchHelper.startDrag(holder);
            }
        });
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

    private void loadRouteForEdit(@NonNull String routeId) {
        showLoading(getString(R.string.edit_corridor_loading));
        executors.diskIO().execute(() -> {
            if (RouteUsageGuard.isRouteInUse(getApplicationContext(), database, routeId)) {
                executors.mainThread().execute(() -> {
                    if (isFinishing() || isDestroyed()) {
                        return;
                    }
                    hideLoading();
                    binding.previewSection.setVisibility(View.GONE);
                    setPreviewControlsEnabled(false);
                    showErrorMessage(getString(R.string.edit_corridor_route_in_use));
                });
                return;
            }
            RouteEntity route = null;
            FetchedCorridor corridor = null;
            Exception failure = null;
            try {
                route = database.routeDao().getRouteByIdSync(routeId);
                if (route == null) {
                    throw new IllegalStateException("Saved route not found: " + routeId);
                }
                List<RouteStopEntity> routeStops = database.routeDao().getRouteStopsSync(routeId);
                Map<String, StopEntity> stopsById = new HashMap<>();
                if (routeStops != null) {
                    for (RouteStopEntity routeStop : routeStops) {
                        if (routeStop == null || routeStop.stopId == null) {
                            continue;
                        }
                        StopEntity stop = database.stopDao().getByIdSync(routeStop.stopId);
                        if (stop != null) {
                            stopsById.put(stop.stopId, stop);
                        }
                    }
                }
                corridor = StoredRouteCorridor.build(route, routeStops, stopsById);
            } catch (Exception exception) {
                failure = exception;
            }
            final RouteEntity loadedRoute = route;
            final FetchedCorridor loadedCorridor = corridor;
            final Exception loadFailure = failure;
            executors.mainThread().execute(() -> {
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                hideLoading();
                if (loadFailure != null || loadedRoute == null || loadedCorridor == null) {
                    Log.e(TAG, "Failed to load saved route for editing", loadFailure);
                    binding.previewSection.setVisibility(View.GONE);
                    setPreviewControlsEnabled(false);
                    showErrorMessage(getString(R.string.edit_corridor_load_failed));
                    return;
                }
                applyLoadedRoute(loadedRoute, loadedCorridor);
            });
        });
    }

    private void applyLoadedRoute(@NonNull RouteEntity route, @NonNull FetchedCorridor corridor) {
        editingRoute = route;
        fetchedCorridor = corridor;
        pendingBus = null;
        pendingDegradedSave = false;
        selectedOrigin = corridor.origin;
        selectedDestination = corridor.destination;
        binding.etOriginQuery.setText(selectedOrigin.shortName);
        binding.etDestQuery.setText(selectedDestination.shortName);
        binding.btnSaveCorridor.setText(R.string.edit_corridor_save_button);
        stopPreviewAdapter.submitStops(corridor.orderedStops);
        binding.rvStopsPreview.setVisibility(View.VISIBLE);
        binding.rvSavedRouteStopsPreview.setVisibility(View.GONE);
        binding.previewSection.setVisibility(View.VISIBLE);
        setPreviewControlsEnabled(true);
        updateFetchButtonState();
        hideError();
        int unresolvedCount = 0;
        for (CorridorStop stop : corridor.orderedStops) {
            if (!stop.hasCoordinates) {
                unresolvedCount++;
            }
        }
        if (unresolvedCount > 0) {
            Snackbar.make(binding.getRoot(),
                    getString(R.string.edit_corridor_unresolved_warning, unresolvedCount),
                    Snackbar.LENGTH_LONG).show();
        }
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
        if (route.stops != null && route.stops.size() >= 2) {
            binding.etOriginQuery.setText(route.stops.get(0).name);
            binding.etDestQuery.setText(route.stops.get(route.stops.size() - 1).name);
        }

        String attribution = savedRouteDocument != null ? savedRouteDocument.attribution : null;
        try {
            fetchedCorridor = route.toEditableCorridor(attribution);
        } catch (IllegalStateException | IllegalArgumentException exception) {
            Log.w(TAG, "Saved route cannot be loaded into the editor", exception);
            if (route.stops != null) {
                savedRoutePreviewAdapter.submitStops(route.stops);
            }
            binding.rvStopsPreview.setVisibility(View.GONE);
            binding.rvSavedRouteStopsPreview.setVisibility(View.VISIBLE);
            binding.previewSection.setVisibility(View.VISIBLE);
            setPreviewControlsEnabled(false);
            showErrorMessage(getString(R.string.add_corridor_saved_route_missing_geometry));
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
        lastFailureWasOffline = false;
        requestInFlight = true;
        showLoading(getString(R.string.add_corridor_searching));
        executors.networkIO().execute(() -> {
            MapResult<List<PlaceCandidate>> result = mapProvider.searchPlaces(query, null, null);
            executors.mainThread().execute(() -> {
                requestInFlight = false;
                hideLoading();
                if (result.isSuccess() && result.data != null) {
                    lastFailureWasOffline = false;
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
        lastFailureWasOffline = false;
        requestInFlight = true;
        showLoading(getString(R.string.add_corridor_searching));
        executors.networkIO().execute(() -> {
            MapResult<List<PlaceCandidate>> result = mapProvider.searchPlaces(query, null, null);
            executors.mainThread().execute(() -> {
                requestInFlight = false;
                hideLoading();
                if (result.isSuccess() && result.data != null) {
                    lastFailureWasOffline = false;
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
        lastFailureWasOffline = false;
        requestInFlight = true;
        showLoading(getString(R.string.add_corridor_fetching));
        final PlaceCandidate origin = selectedOrigin;
        final PlaceCandidate dest = selectedDestination;
        executors.networkIO().execute(() -> {
            MapResult<FetchedCorridor> result = mapProvider.fetchCorridorRoute(origin, dest);
            executors.mainThread().execute(() -> {
                requestInFlight = false;
                hideLoading();
                if (result.isSuccess() && result.data != null) {
                    lastFailureWasOffline = false;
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

    private void recalculatePreviewStops() {
        if (fetchedCorridor == null || stopPreviewAdapter == null) {
            return;
        }
        stopPreviewAdapter.recalculateStops(
                fetchedCorridor.polylinePoints,
                fetchedCorridor.totalDistanceKm,
                fetchedCorridor.carBaselineDurationSec);
    }

    @Nullable
    private String validateStopsForSave(@NonNull List<CorridorStop> stops) {
        if (stops.size() < 2) {
            return getString(R.string.add_corridor_error_two_stops);
        }
        Set<String> stopIds = new HashSet<>();
        for (CorridorStop stop : stops) {
            if (stop.stopId == null || stop.stopId.trim().isEmpty()
                    || !stopIds.add(stop.stopId.trim())) {
                return getString(R.string.add_corridor_error_duplicate_stops);
            }
            if (stop.stopName == null || stop.stopName.trim().isEmpty()) {
                return getString(R.string.add_corridor_error_stop_name);
            }
            if (stop.stopType == null) {
                return getString(R.string.add_corridor_error_save);
            }
            if (stop.hasCoordinates
                    && !ManualStopPlacement.isValidCoordinate(stop.latitude, stop.longitude)) {
                return getString(R.string.add_corridor_error_invalid_coordinates);
            }
        }
        CorridorStop first = stops.get(0);
        CorridorStop last = stops.get(stops.size() - 1);
        if (!first.hasCoordinates || !last.hasCoordinates) {
            return getString(R.string.add_corridor_error_endpoints_unmapped);
        }
        return null;
    }

    private void saveCorridor() {
        if (isSaving || fetchedCorridor == null) {
            return;
        }
        List<CorridorStop> effectiveStops = stopPreviewAdapter.getEffectiveStops();
        String validationError = validateStopsForSave(effectiveStops);
        if (validationError != null) {
            showErrorMessage(validationError);
            return;
        }
        if (fetchedCorridor.polylineEncoded == null
                || fetchedCorridor.polylineEncoded.trim().isEmpty()
                || fetchedCorridor.polylinePoints == null
                || fetchedCorridor.polylinePoints.size() < 2) {
            showErrorMessage(getString(R.string.add_corridor_saved_route_missing_geometry));
            return;
        }
        if (editRouteId == null && pendingDegradedSave) {
            showDegradedSaveDialog();
            return;
        }
        lastFailedAction = this::saveCorridor;

        final FetchedCorridor corridor = fetchedCorridor;
        final List<CorridorStop> stopsSnapshot = new ArrayList<>(effectiveStops);
        final BusEntity busToSave = pendingBus;
        final String routeId = editRouteId != null ? editRouteId : UUID.randomUUID().toString();
        final String routeName = editingRoute != null
                && editingRoute.routeName != null && !editingRoute.routeName.trim().isEmpty()
                ? editingRoute.routeName
                : corridor.origin.shortName + " - " + corridor.destination.shortName;
        final String mapProviderSource = editingRoute != null
                && editingRoute.mapProviderSource != null
                && !editingRoute.mapProviderSource.trim().isEmpty()
                ? editingRoute.mapProviderSource
                : corridor.attribution;
        final long lastSyncedMillis = editingRoute != null
                ? editingRoute.lastSyncedMillis : System.currentTimeMillis();

        isSaving = true;
        binding.btnSaveCorridor.setEnabled(false);
        binding.btnSaveCorridor.setText(R.string.add_corridor_saving);
        hideError();

        executors.diskIO().execute(() -> {
            try {
                List<CorridorSaveRepository.StopDraft> drafts =
                        new ArrayList<>(stopsSnapshot.size());
                for (CorridorStop cs : stopsSnapshot) {
                    drafts.add(new CorridorSaveRepository.StopDraft(
                            cs.stopId.trim(),
                            cs.stopName.trim(),
                            StopCodeRules.normalizeCode(cs.stopCode, cs.stopType),
                            cs.stopType,
                            cs.isFareStage,
                            cs.latitude,
                            cs.longitude,
                            cs.hasCoordinates,
                            cs.coordinateStatus,
                            cs.source,
                            cs.distanceFromOriginKm,
                            cs.mapBaselineOffsetSec));
                }
                CorridorSaveRepository.SaveRequest request =
                        new CorridorSaveRepository.SaveRequest(
                                routeId,
                                routeName,
                                corridor.polylineEncoded,
                                corridor.totalDistanceKm,
                                corridor.carBaselineDurationSec,
                                mapProviderSource,
                                lastSyncedMillis,
                                drafts,
                                busToSave);
                CorridorSaveRepository.save(getApplicationContext(), database, request);
                executors.mainThread().execute(() -> {
                    if (isFinishing() || isDestroyed()) {
                        return;
                    }
                    isSaving = false;
                    finish();
                });
            } catch (CorridorSaveRepository.RouteInUseException e) {
                Log.w(TAG, "Route edit rejected while route is in use", e);
                executors.mainThread().execute(() ->
                        onSaveFailed(getString(R.string.edit_corridor_route_in_use)));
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

    private int saveButtonLabelRes() {
        return editRouteId != null
                ? R.string.edit_corridor_save_button : R.string.add_corridor_save_button;
    }

    private void onSaveFailed(@NonNull String message) {
        if (isFinishing() || isDestroyed()) {
            return;
        }
        isSaving = false;
        binding.btnSaveCorridor.setEnabled(true);
        binding.btnSaveCorridor.setText(saveButtonLabelRes());
        lastFailedAction = this::saveCorridor;
        showErrorMessage(message);
        Snackbar.make(binding.getRoot(), message, Snackbar.LENGTH_LONG).show();
    }

    private void showManualStopDialog(int editPosition) {
        if (fetchedCorridor == null) {
            return;
        }
        final List<CorridorStopPreviewAdapter.EditableStop> currentItems =
                new ArrayList<>();
        for (CorridorStop effective : stopPreviewAdapter.getEffectiveStops()) {
            currentItems.add(new CorridorStopPreviewAdapter.EditableStop(effective));
        }
        final boolean isEdit = editPosition >= 0 && editPosition < currentItems.size();
        final CorridorStop existing = isEdit ? currentItems.get(editPosition).stop : null;
        final DialogManualStopBinding dialogBinding =
                DialogManualStopBinding.inflate(getLayoutInflater());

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

        final ManualLocationSelection selection = new ManualLocationSelection();
        if (existing != null && existing.hasCoordinates
                && ManualStopPlacement.isValidCoordinate(existing.latitude, existing.longitude)) {
            selection.latitude = existing.latitude;
            selection.longitude = existing.longitude;
            selection.label = existing.stopName != null && !existing.stopName.trim().isEmpty()
                    ? existing.stopName : getString(R.string.corridor_stop_location_selected);
            selection.hasSelection = true;
            selection.locationChanged = false;
        }
        renderManualStopLocation(dialogBinding.tvManualStopLocation, selection);

        final PlaceCandidateAdapter manualStopSearchAdapter = new PlaceCandidateAdapter(candidate -> {
            selection.latitude = candidate.latitude;
            selection.longitude = candidate.longitude;
            selection.label = candidate.shortName != null && !candidate.shortName.trim().isEmpty()
                    ? candidate.shortName.trim() : candidate.displayName;
            selection.hasSelection = true;
            selection.locationChanged = true;
            renderManualStopLocation(dialogBinding.tvManualStopLocation, selection);
            dialogBinding.tvManualStopSearchStatus.setVisibility(View.GONE);
            dialogBinding.rvManualStopSearchResults.setVisibility(View.GONE);
            if (dialogBinding.etManualStopName.getText() == null
                    || dialogBinding.etManualStopName.getText().toString().trim().isEmpty()) {
                dialogBinding.etManualStopName.setText(selection.label);
                dialogBinding.tilManualStopName.setError(null);
            }
        });
        dialogBinding.rvManualStopSearchResults.setLayoutManager(new LinearLayoutManager(this));
        dialogBinding.rvManualStopSearchResults.setAdapter(manualStopSearchAdapter);

        final AlertDialog dialog = new MaterialAlertDialogBuilder(this)
                .setTitle(isEdit ? R.string.manual_stop_edit_title : R.string.manual_stop_dialog_title)
                .setView(dialogBinding.getRoot())
                .setPositiveButton(isEdit ? R.string.manual_stop_save : R.string.manual_stop_add, null)
                .setNegativeButton(R.string.manual_stop_cancel, null)
                .create();

        final boolean[] searching = {false};
        final Runnable runSearch = () -> {
            if (searching[0]) {
                return;
            }
            String query = dialogBinding.etManualStopSearch.getText() != null
                    ? dialogBinding.etManualStopSearch.getText().toString().trim()
                    : "";
            if (query.isEmpty()) {
                setManualStopDialogMessage(dialogBinding,
                        getString(R.string.manual_stop_search_query_required), true);
                return;
            }
            searching[0] = true;
            dialogBinding.btnSearchManualStop.setEnabled(false);
            setManualStopDialogMessage(dialogBinding,
                    getString(R.string.manual_stop_searching), false);

            int insertionIndex = isEdit
                    ? editPosition
                    : resolveInsertionIndex(
                            dialogBinding.spManualStopPosition.getSelectedItemPosition(),
                            currentItems.size());
            Double biasLat = null;
            Double biasLon = null;
            CorridorStop previous = insertionIndex > 0 && insertionIndex - 1 < currentItems.size()
                    ? currentItems.get(insertionIndex - 1).stop : null;
            CorridorStop next = insertionIndex >= 0 && insertionIndex < currentItems.size()
                    ? currentItems.get(insertionIndex).stop : null;
            if (previous != null && previous.hasCoordinates
                    && ManualStopPlacement.isValidCoordinate(previous.latitude, previous.longitude)) {
                biasLat = previous.latitude;
                biasLon = previous.longitude;
            } else if (next != null && next.hasCoordinates
                    && ManualStopPlacement.isValidCoordinate(next.latitude, next.longitude)) {
                biasLat = next.latitude;
                biasLon = next.longitude;
            }
            final Double finalBiasLat = biasLat;
            final Double finalBiasLon = biasLon;
            executors.networkIO().execute(() -> {
                MapResult<List<PlaceCandidate>> result =
                        mapProvider.searchPlaces(query, finalBiasLat, finalBiasLon);
                executors.mainThread().execute(() -> {
                    searching[0] = false;
                    if (!dialog.isShowing() || isFinishing() || isDestroyed()) {
                        return;
                    }
                    dialogBinding.btnSearchManualStop.setEnabled(true);
                    if (result.isSuccess() && result.data != null) {
                        if (result.data.isEmpty()) {
                            manualStopSearchAdapter.submitList(Collections.emptyList());
                            dialogBinding.rvManualStopSearchResults.setVisibility(View.GONE);
                            setManualStopDialogMessage(dialogBinding,
                                    getString(R.string.manual_stop_search_no_results), true);
                        } else {
                            manualStopSearchAdapter.submitList(result.data);
                            dialogBinding.rvManualStopSearchResults.setVisibility(View.VISIBLE);
                            dialogBinding.tvManualStopSearchStatus.setVisibility(View.GONE);
                        }
                    } else {
                        manualStopSearchAdapter.submitList(Collections.emptyList());
                        dialogBinding.rvManualStopSearchResults.setVisibility(View.GONE);
                        setManualStopDialogMessage(dialogBinding,
                                describeMapFailure(result.status, result.errorMessage), true);
                    }
                });
            });
        };
        dialogBinding.btnSearchManualStop.setOnClickListener(v -> runSearch.run());
        dialogBinding.etManualStopSearch.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                runSearch.run();
                return true;
            }
            return false;
        });
        dialogBinding.rvManualStopSearchResults.addOnLayoutChangeListener(
                (v, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) -> {
                    // Keep nested dialog scrolling usable when results are shown.
                });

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
                    String code = StopCodeRules.normalizeCode(rawCode, type);

                    if (!selection.hasSelection
                            || !ManualStopPlacement.isValidCoordinate(
                                    selection.latitude, selection.longitude)) {
                        setManualStopDialogMessage(dialogBinding,
                                getString(R.string.manual_stop_location_required), true);
                        return;
                    }

                    int insertionIndex = isEdit
                            ? editPosition
                            : resolveInsertionIndex(
                                    dialogBinding.spManualStopPosition.getSelectedItemPosition(),
                                    currentItems.size());
                    Double previousDistanceKm = null;
                    Double nextDistanceKm = null;
                    if (isEdit) {
                        if (editPosition > 0) {
                            previousDistanceKm =
                                    currentItems.get(editPosition - 1).stop.distanceFromOriginKm;
                        }
                        if (editPosition + 1 < currentItems.size()) {
                            nextDistanceKm =
                                    currentItems.get(editPosition + 1).stop.distanceFromOriginKm;
                        }
                    } else {
                        if (insertionIndex > 0 && insertionIndex - 1 < currentItems.size()) {
                            previousDistanceKm =
                                    currentItems.get(insertionIndex - 1).stop.distanceFromOriginKm;
                        }
                        if (insertionIndex < currentItems.size()) {
                            nextDistanceKm =
                                    currentItems.get(insertionIndex).stop.distanceFromOriginKm;
                        }
                    }

                    boolean needsPlacementValidation = !isEdit
                            || existing == null
                            || !existing.hasCoordinates
                            || selection.locationChanged;
                    double distanceKm;
                    long offsetSec;
                    String coordinateStatus;
                    String source;
                    boolean hasCoordinates;
                    if (needsPlacementValidation) {
                        ManualStopPlacement.Result placement = ManualStopPlacement.evaluate(
                                selection.latitude,
                                selection.longitude,
                                fetchedCorridor.polylinePoints,
                                fetchedCorridor.totalDistanceKm,
                                fetchedCorridor.carBaselineDurationSec,
                                previousDistanceKm,
                                nextDistanceKm);
                        if (!placement.isSuccess()) {
                            String message;
                            switch (placement.status) {
                                case INVALID_COORDINATES:
                                    message = getString(R.string.manual_stop_error_invalid_location);
                                    break;
                                case NO_ROUTE_GEOMETRY:
                                    message = getString(
                                            R.string.add_corridor_saved_route_missing_geometry);
                                    break;
                                case OFF_ROUTE:
                                    message = getString(
                                            R.string.manual_stop_error_off_route,
                                            placement.distanceOffRouteMeters,
                                            ManualStopPlacement.MAX_OFF_ROUTE_METERS);
                                    break;
                                case OK:
                                default:
                                    message = getString(R.string.manual_stop_location_required);
                                    break;
                            }
                            setManualStopDialogMessage(dialogBinding, message, true);
                            return;
                        }
                        if (placement.orderConflict) {
                            setManualStopDialogMessage(dialogBinding,
                                    getString(R.string.manual_stop_error_order_conflict), true);
                            return;
                        }
                        distanceKm = placement.distanceFromOriginKm;
                        offsetSec = placement.mapBaselineOffsetSec;
                        coordinateStatus = ManualStopPlacement.COORDINATE_STATUS_MANUAL_PROJECTED;
                        source = "manual";
                        hasCoordinates = true;
                    } else {
                        distanceKm = existing.distanceFromOriginKm;
                        offsetSec = existing.mapBaselineOffsetSec;
                        coordinateStatus = existing.coordinateStatus;
                        source = existing.source;
                        hasCoordinates = true;
                    }

                    boolean isFareStage = type != StopType.PASSING_STOP;
                    if (isEdit && existing != null) {
                        CorridorStop updated = new CorridorStop(
                                existing.stopId,
                                name,
                                code,
                                type,
                                isFareStage,
                                selection.latitude,
                                selection.longitude,
                                editPosition,
                                distanceKm,
                                offsetSec,
                                source,
                                hasCoordinates,
                                coordinateStatus);
                        stopPreviewAdapter.updateStop(editPosition, updated);
                    } else {
                        CorridorStop manual = new CorridorStop(
                                "manual_" + UUID.randomUUID().toString(),
                                name,
                                code,
                                type,
                                isFareStage,
                                selection.latitude,
                                selection.longitude,
                                insertionIndex,
                                Math.max(0.0, distanceKm),
                                Math.max(0L, offsetSec),
                                source,
                                hasCoordinates,
                                coordinateStatus);
                        stopPreviewAdapter.insertStop(insertionIndex, manual);
                    }
                    dialog.dismiss();
                    recalculatePreviewStops();
                    hideError();
                }));
        dialog.show();
    }

    private static int resolveInsertionIndex(int selectedPosition, int itemCount) {
        if (selectedPosition <= 0) {
            return itemCount;
        }
        return Math.max(0, Math.min(selectedPosition, itemCount));
    }

    private void renderManualStopLocation(@NonNull TextView view,
                                          @NonNull ManualLocationSelection selection) {
        if (!selection.hasSelection) {
            view.setText(R.string.manual_stop_location_none);
        } else {
            view.setText(getString(
                    R.string.manual_stop_location_format,
                    selection.label,
                    selection.latitude,
                    selection.longitude));
        }
    }

    private void setManualStopDialogMessage(@NonNull DialogManualStopBinding dialogBinding,
                                            @NonNull String message,
                                            boolean isError) {
        dialogBinding.tvManualStopSearchStatus.setVisibility(View.VISIBLE);
        dialogBinding.tvManualStopSearchStatus.setText(message);
        dialogBinding.tvManualStopSearchStatus.setTextColor(
                getColor(isError ? R.color.rt_error : R.color.rt_on_surface_variant));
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

    @NonNull
    private String describeMapFailure(@NonNull MapResult.Status status, @Nullable String detail) {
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
        String message = getString(resId);
        if (detail != null && !detail.trim().isEmpty()
                && (status == MapResult.Status.SERVER_ERROR
                || status == MapResult.Status.INVALID_RESPONSE
                || status == MapResult.Status.TIMEOUT
                || status == MapResult.Status.HTTP_NOT_ACCEPTABLE)) {
            message = message + " (" + detail.trim() + ")";
        }
        return message;
    }

    private void showError(@NonNull MapResult.Status status, @Nullable String detail) {
        lastFailureWasOffline = OfflineRetryPolicy.isOfflineStatus(
                status == MapResult.Status.NETWORK_OFFLINE);
        showErrorMessage(describeMapFailure(status, detail));
    }

    private void showErrorMessage(@NonNull String message) {
        binding.errorBanner.setVisibility(View.VISIBLE);
        binding.tvErrorMessage.setText(message);
        binding.btnRetry.setVisibility(lastFailedAction == null ? View.GONE : View.VISIBLE);
    }

    private void hideError() {
        lastFailureWasOffline = false;
        binding.errorBanner.setVisibility(View.GONE);
    }
}
