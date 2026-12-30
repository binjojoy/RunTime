package com.titandev.runtime.ui.corridor;

import android.app.Dialog;
import android.content.Context;
import android.content.res.ColorStateList;
import android.database.sqlite.SQLiteConstraintException;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.TextView;

import androidx.activity.EdgeToEdge;
import androidx.annotation.DrawableRes;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.recyclerview.widget.LinearLayoutManager;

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
import com.titandev.runtime.domain.LatLngPoint;
import com.titandev.runtime.domain.ManualStopPlacement;
import com.titandev.runtime.domain.OfflineRetryPolicy;
import com.titandev.runtime.domain.Operator;
import com.titandev.runtime.domain.PolylineCodec;
import com.titandev.runtime.domain.ServiceClass;
import com.titandev.runtime.domain.StopCodeRules;
import com.titandev.runtime.domain.StopType;
import com.titandev.runtime.ui.RunTimeTypography;
import com.titandev.runtime.ui.routes.RouteScheduleFormatter;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Corridor creation and saved-route editing activity (UI-08).
 *
 * <p>Preserves the existing corridor fetch/save/edit pipeline: explicit Nominatim place search,
 * OSRM/Overpass corridor fetch, manual stop placement with real selected locations, complete
 * stop editing/reorder/delete, stopCode enforcement (STAND/MAJOR_HUB only), BusEntity
 * attachment, in-use edit guard, and transactional Room save.</p>
 */
public class AddCorridorActivity extends AppCompatActivity {

    public static final String EXTRA_ROUTE_ID = "extra_route_id";
    public static final String EXTRA_OPEN_CATALOGUE = "extra_open_catalogue";

    private static final String TAG = "AddCorridorActivity";
    private static final long AUTOCOMPLETE_DEBOUNCE_MS = 350L;
    private static final long SAVE_SUCCESS_FINISH_DELAY_MS = 800L;

    private ActivityAddCorridorBinding binding;
    private AppExecutors executors;
    private AppDatabase database;
    private MapProvider mapProvider;
    private Handler mainHandler;

    private PlaceCandidateAdapter autocompleteAdapter;
    private CorridorStopPreviewAdapter stopPreviewAdapter;
    private SavedRouteCatalogueAdapter catalogueAdapter;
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
    private boolean saveSucceeded = false;
    private boolean pendingDegradedSave = false;
    private boolean savedWithDegradedGeometry = false;
    private boolean isFetching = false;
    private boolean isLoadingRoute = false;
    @Nullable
    private ConnectivityManager connectivityManager;
    @Nullable
    private ConnectivityManager.NetworkCallback networkCallback;
    private boolean networkAvailable = true;
    private boolean lastFailureWasOffline = false;
    private int activeRequests = 0;
    private boolean requestInFlight = false;

    private boolean isEditMode = false;
    private boolean routeInUse = false;
    private boolean historyLocked = false;
    private boolean lastFetchNoRoute = false;
    private boolean lastFetchNoStops = false;

    private boolean catalogueOpen = false;
    private boolean catalogueLoading = false;
    private boolean catalogueLoadFailed = false;

    @Nullable
    private Runnable pendingAutocompleteRunnable;
    @Nullable
    private Runnable saveFinishRunnable;
    private int autocompleteGeneration = 0;
    private boolean autocompleteForOrigin = true;
    private boolean suppressEndpointWatcher = false;

    private static final class ManualLocationSelection {
        double latitude;
        double longitude;
        @NonNull
        String label = "";
        boolean hasSelection = false;
        boolean locationChanged = false;
    }

    private static final class ValidationIssue {
        @StringRes
        final int titleRes;
        @StringRes
        final int descRes;
        final boolean blocking;

        ValidationIssue(@StringRes int titleRes, @StringRes int descRes, boolean blocking) {
            this.titleRes = titleRes;
            this.descRes = descRes;
            this.blocking = blocking;
        }
    }

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        EdgeToEdge.enable(this);
        super.onCreate(savedInstanceState);
        binding = ActivityAddCorridorBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());
        applyStaticTypography();
        mainHandler = new Handler(Looper.getMainLooper());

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

        setupPickersAndPreview();
        setupListeners();

        String requestedRouteId = getIntent().getStringExtra(EXTRA_ROUTE_ID);
        boolean openCatalogue = getIntent().getBooleanExtra(EXTRA_OPEN_CATALOGUE, false);
        if (requestedRouteId != null && !requestedRouteId.trim().isEmpty()) {
            editRouteId = requestedRouteId.trim();
            isEditMode = true;
            loadRouteForEdit(editRouteId);
        } else {
            isEditMode = false;
            catalogueOpen = openCatalogue;
            applyModeUi();
            loadSavedRoutes();
        }

        if (!networkAvailable) {
            showNetworkBanner(
                    R.drawable.ic_cloud_off,
                    R.string.add_corridor_network_offline_title,
                    R.string.add_corridor_network_offline_desc,
                    true);
        }
        refreshUi();
    }

    private void applyStaticTypography() {
        RunTimeTypography.apply(binding.topBar.tvHeaderTitle,
                R.font.dm_sans_medium, 20f, 26f, -0.015f, false);
        RunTimeTypography.apply(binding.tvCatalogueHeading,
                R.font.dm_sans_medium, 15f, 20f, 0f, false);
        RunTimeTypography.apply(binding.tvAddRouteHeading,
                R.font.dm_sans_medium, 16f, 22f, 0f, false);
        RunTimeTypography.apply(binding.tvRouteStopsHeading,
                R.font.dm_sans_medium, 16f, 22f, 0f, false);
        RunTimeTypography.apply(binding.tvEmptyStopsHeading,
                R.font.dm_sans_medium, 15f, 20f, 0f, false);
        RunTimeTypography.apply(binding.tvAttachedBusHeading,
                R.font.dm_sans_medium, 15f, 20f, 0f, false);
        RunTimeTypography.apply(binding.tvCatalogueEmpty,
                R.font.dm_sans_regular, 13f, 18f, 0f, false);
        RunTimeTypography.apply(binding.tvGeometrySummary,
                R.font.ibm_plex_sans_regular, 12f, 16f, 0f, true);
        RunTimeTypography.apply(binding.btnCatalogueViewAll,
                R.font.dm_sans_medium, 12f, 16f, 0f, false);
        RunTimeTypography.apply(binding.tvFetchLabel,
                R.font.dm_sans_medium, 14f, 20f, 0f, false);
        RunTimeTypography.apply(binding.tvAttachBusCta,
                R.font.dm_sans_medium, 12f, 16f, 0f, false);
        RunTimeTypography.apply(binding.btnSaveCorridor,
                R.font.dm_sans_medium, 14f, 20f, 0f, false);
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
            showNetworkBanner(
                    R.drawable.ic_sync,
                    R.string.add_corridor_network_retrying_title,
                    R.string.add_corridor_network_retrying_desc,
                    false);
            Snackbar.make(binding.getRoot(), R.string.add_corridor_network_restored,
                    Snackbar.LENGTH_SHORT).show();
            Runnable action = lastFailedAction;
            if (action != null) {
                action.run();
            }
        } else if (wasOffline) {
            hideNetworkBanner();
        }
    }

    @Override
    protected void onDestroy() {
        if (mainHandler != null) {
            mainHandler.removeCallbacksAndMessages(null);
        }
        pendingAutocompleteRunnable = null;
        saveFinishRunnable = null;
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

    private void beginRequest() {
        activeRequests++;
        requestInFlight = true;
    }

    private void endRequest() {
        activeRequests = Math.max(0, activeRequests - 1);
        requestInFlight = activeRequests > 0;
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
        refreshUi();
    }

    private void setupPickersAndPreview() {
        autocompleteAdapter = new PlaceCandidateAdapter(this::handleAutocompleteSelected);
        binding.rvAutocompleteResults.setLayoutManager(new LinearLayoutManager(this));
        binding.rvAutocompleteResults.setAdapter(autocompleteAdapter);

        stopPreviewAdapter = new CorridorStopPreviewAdapter();
        stopPreviewAdapter.setOnStopActionListener(new CorridorStopPreviewAdapter.OnStopActionListener() {
            @Override
            public void onEditStop(int position) {
                if (!routeInUse) {
                    showManualStopDialog(position);
                }
            }

            @Override
            public void onMoveStop(int fromPosition, int toPosition) {
                if (routeInUse) {
                    return;
                }
                stopPreviewAdapter.moveStop(fromPosition, toPosition);
                recalculatePreviewStops();
            }
        });
        binding.rvStopsPreview.setLayoutManager(new LinearLayoutManager(this));
        binding.rvStopsPreview.setAdapter(stopPreviewAdapter);

        catalogueAdapter = new SavedRouteCatalogueAdapter(new SavedRouteCatalogueAdapter.Listener() {
            @Override
            public void onLoadRoute(@NonNull SavedRouteSeed.Route route) {
                loadCatalogueRoute(route, false);
            }

            @Override
            public void onEditRoute(@NonNull SavedRouteSeed.Route route) {
                handleCatalogueEdit(route);
            }
        });
        binding.rvCatalogue.setLayoutManager(new LinearLayoutManager(this));
        binding.rvCatalogue.setAdapter(catalogueAdapter);
    }

    private void setupListeners() {
        binding.btnCatalogueViewAll.setOnClickListener(v -> setCatalogueOpen(!catalogueOpen));
        binding.etCatalogueSearch.setOnFocusChangeListener((v, hasFocus) -> {
            if (hasFocus && !isEditMode && !catalogueOpen) {
                setCatalogueOpen(true);
            }
        });
        binding.etCatalogueSearch.setOnClickListener(v -> {
            if (!isEditMode && !catalogueOpen) {
                setCatalogueOpen(true);
            }
        });
        binding.etCatalogueSearch.addTextChangedListener(new SimpleTextWatcher() {
            @Override
            public void afterTextChanged(Editable s) {
                if (catalogueAdapter == null) {
                    return;
                }
                String query = s == null ? "" : s.toString();
                catalogueAdapter.setQuery(query);
                if (!isEditMode && !catalogueOpen && !query.trim().isEmpty()) {
                    catalogueOpen = true;
                    updateCatalogueOpenUi();
                } else {
                    updateCatalogueOpenUi();
                }
            }
        });

        attachEndpointWatcher(binding.etOriginQuery, true);
        attachEndpointWatcher(binding.etDestQuery, false);
        binding.etOriginQuery.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                String query = textOf(binding.etOriginQuery);
                if (!query.isEmpty()) {
                    triggerAutocompleteNow(true, query);
                }
                return true;
            }
            return false;
        });
        binding.etDestQuery.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                String query = textOf(binding.etDestQuery);
                if (!query.isEmpty()) {
                    triggerAutocompleteNow(false, query);
                }
                return true;
            }
            return false;
        });
        binding.btnClearOrigin.setOnClickListener(v -> clearEndpoint(true));
        binding.btnClearDest.setOnClickListener(v -> clearEndpoint(false));
        binding.btnSwapEndpoints.setOnClickListener(v -> swapEndpoints());

        binding.btnFetchCorridor.setOnClickListener(v -> fetchCorridor());
        binding.btnNetworkRetry.setOnClickListener(v -> handleNetworkRetryClick());
        binding.btnAddManualStop.setOnClickListener(v -> showManualStopDialog(-1));
        binding.btnAddBus.setOnClickListener(v -> showAddBusDialog());
        binding.btnSaveCorridor.setOnClickListener(v -> saveCorridor());
        binding.btnSaveRetry.setOnClickListener(v -> {
            hideSaveFeedback();
            Runnable action = lastFailedAction;
            if (action != null) {
                action.run();
            }
        });
    }

    private void attachEndpointWatcher(@NonNull EditText editText, boolean forOrigin) {
        editText.addTextChangedListener(new SimpleTextWatcher() {
            @Override
            public void afterTextChanged(Editable s) {
                if (suppressEndpointWatcher) {
                    return;
                }
                if (isEditMode || routeInUse || historyLocked) {
                    updateEndpointClearButtons();
                    return;
                }
                String text = s == null ? "" : s.toString().trim();
                PlaceCandidate current = forOrigin ? selectedOrigin : selectedDestination;
                if (current != null && !text.equals(current.shortName)) {
                    if (forOrigin) {
                        selectedOrigin = null;
                    } else {
                        selectedDestination = null;
                    }
                }
                updateEndpointClearButtons();
                if (text.isEmpty()) {
                    cancelPendingAutocomplete();
                    hideAutocomplete();
                } else {
                    scheduleAutocomplete(forOrigin, text);
                }
                refreshUi();
            }
        });
    }

    private void setEndpointQuery(@NonNull EditText editText, @Nullable String text) {
        suppressEndpointWatcher = true;
        String safeText = text == null ? "" : text;
        editText.setText(safeText);
        editText.setSelection(safeText.length());
        suppressEndpointWatcher = false;
    }

    @NonNull
    private String textOf(@NonNull EditText editText) {
        return editText.getText() == null ? "" : editText.getText().toString().trim();
    }

    private void updateEndpointClearButtons() {
        if (binding == null) {
            return;
        }
        boolean showOrigin = !isEditMode && !textOf(binding.etOriginQuery).isEmpty();
        boolean showDest = !isEditMode && !textOf(binding.etDestQuery).isEmpty();
        binding.btnClearOrigin.setVisibility(showOrigin ? View.VISIBLE : View.GONE);
        binding.btnClearDest.setVisibility(showDest ? View.VISIBLE : View.GONE);
    }

    private void clearEndpoint(boolean origin) {
        if (isEditMode || routeInUse || historyLocked) {
            return;
        }
        cancelPendingAutocomplete();
        hideAutocomplete();
        if (origin) {
            selectedOrigin = null;
            setEndpointQuery(binding.etOriginQuery, "");
        } else {
            selectedDestination = null;
            setEndpointQuery(binding.etDestQuery, "");
        }
        refreshUi();
    }

    private void handleAutocompleteSelected(@NonNull PlaceCandidate candidate) {
        if (isEditMode || routeInUse || historyLocked) {
            return;
        }
        boolean forOrigin = autocompleteForOrigin;
        cancelPendingAutocomplete();
        hideAutocomplete();
        if (forOrigin) {
            selectedOrigin = candidate;
            setEndpointQuery(binding.etOriginQuery, candidate.shortName);
        } else {
            selectedDestination = candidate;
            setEndpointQuery(binding.etDestQuery, candidate.shortName);
        }
        lastFetchNoRoute = false;
        refreshUi();
    }

    private void scheduleAutocomplete(boolean forOrigin, @NonNull String query) {
        cancelPendingAutocomplete();
        if (isEditMode || routeInUse || historyLocked || query.isEmpty()) {
            return;
        }
        if (!binding.etOriginQuery.hasFocus() && !binding.etDestQuery.hasFocus()) {
            return;
        }
        final int generation = autocompleteGeneration;
        pendingAutocompleteRunnable = () -> {
            pendingAutocompleteRunnable = null;
            if (binding == null || isFinishing() || isDestroyed()) {
                return;
            }
            performEndpointSearch(forOrigin, query, generation);
        };
        mainHandler.postDelayed(pendingAutocompleteRunnable, AUTOCOMPLETE_DEBOUNCE_MS);
    }

    private void triggerAutocompleteNow(boolean forOrigin, @NonNull String query) {
        cancelPendingAutocomplete();
        if (isEditMode || routeInUse || historyLocked || query.isEmpty()) {
            return;
        }
        performEndpointSearch(forOrigin, query, autocompleteGeneration);
    }

    private void cancelPendingAutocomplete() {
        if (pendingAutocompleteRunnable != null && mainHandler != null) {
            mainHandler.removeCallbacks(pendingAutocompleteRunnable);
            pendingAutocompleteRunnable = null;
        }
        autocompleteGeneration++;
    }

    private void hideAutocomplete() {
        if (binding == null) {
            return;
        }
        binding.autocompleteCard.setVisibility(View.GONE);
        binding.rvAutocompleteResults.setVisibility(View.GONE);
        if (autocompleteAdapter != null) {
            autocompleteAdapter.submitList(Collections.emptyList());
        }
    }

    private void showAutocompleteStatus(@NonNull String message, boolean isError) {
        if (binding == null) {
            return;
        }
        binding.autocompleteCard.setVisibility(View.VISIBLE);
        binding.tvAutocompleteStatus.setVisibility(View.VISIBLE);
        binding.tvAutocompleteStatus.setText(message);
        binding.tvAutocompleteStatus.setTextColor(ContextCompat.getColor(
                this, isError ? R.color.rt_error_text : R.color.rt_on_surface_variant));
    }

    private void performEndpointSearch(boolean forOrigin, @NonNull String query, int generation) {
        if (isEditMode || routeInUse || historyLocked || query.isEmpty()) {
            return;
        }
        autocompleteForOrigin = forOrigin;
        binding.rvAutocompleteResults.setVisibility(View.GONE);
        showAutocompleteStatus(getString(R.string.add_corridor_searching), false);

        lastFailedAction = () -> {
            String current = currentEndpointQuery(forOrigin);
            if (!current.isEmpty()) {
                triggerAutocompleteNow(forOrigin, current);
            }
        };
        beginRequest();
        executors.networkIO().execute(() -> {
            MapResult<List<PlaceCandidate>> result = mapProvider.searchPlaces(query, null, null);
            executors.mainThread().execute(() -> {
                endRequest();
                if (binding == null || isFinishing() || isDestroyed()
                        || generation != autocompleteGeneration || isEditMode
                        || routeInUse || historyLocked) {
                    return;
                }
                if (result.isSuccess() && result.data != null) {
                    lastFailureWasOffline = false;
                    lastFailedAction = null;
                    hideNetworkBanner();
                    if (result.data.isEmpty()) {
                        autocompleteAdapter.submitList(Collections.emptyList());
                        binding.rvAutocompleteResults.setVisibility(View.GONE);
                        showAutocompleteStatus(getString(
                                R.string.add_corridor_autocomplete_no_results, query), true);
                    } else {
                        autocompleteAdapter.submitList(result.data);
                        binding.autocompleteCard.setVisibility(View.VISIBLE);
                        binding.tvAutocompleteStatus.setVisibility(View.VISIBLE);
                        binding.tvAutocompleteStatus.setText(R.string.add_corridor_autocomplete_matches);
                        binding.tvAutocompleteStatus.setTextColor(ContextCompat.getColor(
                                this, R.color.rt_on_surface_variant));
                        binding.rvAutocompleteResults.setVisibility(View.VISIBLE);
                    }
                } else if (result.status == MapResult.Status.INVALID_INPUT) {
                    autocompleteAdapter.submitList(Collections.emptyList());
                    binding.rvAutocompleteResults.setVisibility(View.GONE);
                    showAutocompleteStatus(
                            describeMapFailure(result.status, result.errorMessage), true);
                } else {
                    lastFailureWasOffline = OfflineRetryPolicy.isOfflineStatus(
                            result.status == MapResult.Status.NETWORK_OFFLINE);
                    autocompleteAdapter.submitList(Collections.emptyList());
                    binding.rvAutocompleteResults.setVisibility(View.GONE);
                    showAutocompleteStatus(
                            describeMapFailure(result.status, result.errorMessage), true);
                    showMapStatusBanner(result.status);
                }
            });
        });
    }

    @NonNull
    private String currentEndpointQuery(boolean forOrigin) {
        if (binding == null) {
            return "";
        }
        return forOrigin ? textOf(binding.etOriginQuery) : textOf(binding.etDestQuery);
    }

    private void swapEndpoints() {
        if (isEditMode || routeInUse || historyLocked) {
            return;
        }
        cancelPendingAutocomplete();
        hideAutocomplete();
        String originText = textOf(binding.etOriginQuery);
        String destText = textOf(binding.etDestQuery);
        PlaceCandidate previousOrigin = selectedOrigin;
        selectedOrigin = selectedDestination;
        selectedDestination = previousOrigin;
        setEndpointQuery(binding.etOriginQuery, destText);
        setEndpointQuery(binding.etDestQuery, originText);
        if (fetchedCorridor != null) {
            reverseCorridorAndStops();
        }
        lastFetchNoRoute = false;
        refreshUi();
    }

    private void reverseCorridorAndStops() {
        FetchedCorridor corridor = fetchedCorridor;
        if (corridor == null) {
            return;
        }
        List<LatLngPoint> reversedPoints = new ArrayList<>(corridor.polylinePoints);
        Collections.reverse(reversedPoints);
        List<CorridorStop> reversedStops = new ArrayList<>(stopPreviewAdapter.getEffectiveStops());
        Collections.reverse(reversedStops);
        PlaceCandidate newOrigin = corridor.destination;
        PlaceCandidate newDestination = corridor.origin;
        FetchedCorridor reversed = new FetchedCorridor(
                newOrigin,
                newDestination,
                PolylineCodec.encode(reversedPoints),
                reversedPoints,
                corridor.totalDistanceKm,
                corridor.carBaselineDurationSec,
                reversedStops,
                corridor.attribution,
                corridor.stopEnrichmentWarning);
        fetchedCorridor = reversed;
        selectedOrigin = newOrigin;
        selectedDestination = newDestination;
        setEndpointQuery(binding.etOriginQuery, newOrigin.shortName);
        setEndpointQuery(binding.etDestQuery, newDestination.shortName);
        stopPreviewAdapter.submitStops(reversedStops);
        stopPreviewAdapter.recalculateStops(
                reversed.polylinePoints,
                reversed.totalDistanceKm,
                reversed.carBaselineDurationSec);
        if (reversed.orderedStops.size() == 0) {
            lastFetchNoStops = true;
        }
    }

    private void applyModeUi() {
        if (binding == null) {
            return;
        }
        binding.topBar.tvHeaderTitle.setText(
                isEditMode ? R.string.edit_corridor_title : R.string.add_corridor_title);
        binding.editRouteHeaderCard.setVisibility(isEditMode ? View.VISIBLE : View.GONE);
        binding.catalogueSection.setVisibility(isEditMode ? View.GONE : View.VISIBLE);
        binding.setupEndpointsSection.setVisibility(isEditMode ? View.GONE : View.VISIBLE);
        if (isEditMode) {
            binding.tvEditRouteTitle.setText(isLoadingRoute
                    ? getString(R.string.edit_corridor_loading)
                    : routeTitleText());
            binding.tvEditRouteDesc.setText(R.string.add_corridor_edit_header_desc);
            hideAutocomplete();
        }
        if (stopPreviewAdapter != null) {
            stopPreviewAdapter.setActionsEnabled(
                    !isLoadingRoute && !routeInUse && fetchedCorridor != null);
        }
        refreshUi();
    }

    @NonNull
    private String routeTitleText() {
        if (fetchedCorridor != null) {
            return fetchedCorridor.origin.shortName + " \u2192 "
                    + fetchedCorridor.destination.shortName;
        }
        if (editingRoute != null && editingRoute.routeName != null
                && !editingRoute.routeName.trim().isEmpty()) {
            return editingRoute.routeName.trim();
        }
        return "";
    }

    private void refreshUi() {
        if (binding == null) {
            return;
        }
        updateLockBanners();
        updateEndpointControls();
        updateEndpointClearButtons();
        updateAttachedBus();
        updateFetchButtonState();
        updateStopsDisplay();
        updateGeometrySummary();
        updateValidationBanner();
        updateSaveButtonState();
        updateAddStopButton();
        if (!isEditMode) {
            updateCatalogueOpenUi();
        }
    }

    private void updateLockBanners() {
        binding.inUseBanner.setVisibility(routeInUse ? View.VISIBLE : View.GONE);
        binding.historyBanner.setVisibility(
                historyLocked && !routeInUse ? View.VISIBLE : View.GONE);
    }

    private void updateEndpointControls() {
        boolean lockEndpoints = isEditMode || routeInUse || historyLocked;
        binding.etOriginQuery.setEnabled(!lockEndpoints);
        binding.etDestQuery.setEnabled(!lockEndpoints);
        binding.btnClearOrigin.setEnabled(!lockEndpoints);
        binding.btnClearDest.setEnabled(!lockEndpoints);
        binding.btnSwapEndpoints.setEnabled(!lockEndpoints);
        binding.btnSwapEndpoints.setAlpha(lockEndpoints ? 0.4f : 1f);
        if (lockEndpoints) {
            binding.btnClearOrigin.setVisibility(View.GONE);
            binding.btnClearDest.setVisibility(View.GONE);
        }
        boolean showEndpointError = !isEditMode
                && (selectedOrigin == null || selectedDestination == null);
        binding.tvEndpointError.setVisibility(showEndpointError ? View.VISIBLE : View.GONE);
        binding.tvEndpointError.setText(R.string.add_corridor_endpoints_required);
    }

    private void updateAttachedBus() {
        if (pendingBus != null) {
            binding.tvAttachedBusHeading.setText(pendingBus.displayName);
            String operatorLabel = RouteScheduleFormatter.operatorLabel(this, pendingBus.operator);
            String serviceLabel = RouteScheduleFormatter.serviceClassLabel(pendingBus.serviceClass);
            String desc;
            if (pendingBus.usualDepartureMinuteOfDay != null) {
                String departure = getString(
                        R.string.routes_evidence_usual_departure,
                        RouteScheduleFormatter.formatDeparture12Hour(
                                pendingBus.usualDepartureMinuteOfDay));
                desc = getString(
                        R.string.add_corridor_attach_bus_meta_departure_format,
                        operatorLabel,
                        serviceLabel,
                        departure);
            } else {
                desc = getString(
                        R.string.add_corridor_attach_bus_meta_format,
                        operatorLabel,
                        serviceLabel);
            }
            binding.tvAttachedBusDesc.setText(desc);
            binding.tvAttachBusCta.setText(R.string.add_corridor_attach_manage);
        } else {
            binding.tvAttachedBusHeading.setText(R.string.add_corridor_attach_title);
            binding.tvAttachedBusDesc.setText(R.string.add_corridor_attach_desc);
            binding.tvAttachBusCta.setText(R.string.add_corridor_attach_cta);
        }
        boolean busEnabled = !routeInUse;
        binding.btnAddBus.setEnabled(busEnabled);
        binding.btnAddBus.setAlpha(busEnabled ? 1f : 0.4f);
    }

    private void updateFetchButtonState() {
        boolean canFetch = !isEditMode && !routeInUse && !isFetching && !isLoadingRoute
                && selectedOrigin != null && selectedDestination != null;
        binding.btnFetchCorridor.setEnabled(canFetch);
        binding.btnFetchCorridor.setAlpha(canFetch ? 1f : 0.4f);
        binding.ivFetchIcon.setImageResource(
                isFetching ? R.drawable.ic_sync : R.drawable.ic_route);
        binding.tvFetchLabel.setText(isFetching
                ? R.string.add_corridor_fetching_label
                : R.string.add_corridor_fetch_button);
    }

    private void updateStopsDisplay() {
        int count = stopPreviewAdapter == null ? 0 : stopPreviewAdapter.getItemCount();
        boolean empty = count == 0;
        binding.rvStopsPreview.setVisibility(empty ? View.GONE : View.VISIBLE);
        binding.emptyStopsState.setVisibility(empty ? View.VISIBLE : View.GONE);
        if (empty) {
            binding.tvEmptyStopsDesc.setText(lastFetchNoStops
                    ? R.string.add_corridor_empty_stops_no_stops_desc
                    : R.string.add_corridor_empty_stops_desc);
        }
    }

    private void updateGeometrySummary() {
        if (lastFetchNoRoute) {
            binding.tvGeometrySummary.setVisibility(View.VISIBLE);
            binding.tvGeometrySummary.setText(R.string.add_corridor_no_driving_route);
            return;
        }
        int count = stopPreviewAdapter == null ? 0 : stopPreviewAdapter.getItemCount();
        FetchedCorridor corridor = fetchedCorridor;
        if (corridor == null && count == 0) {
            binding.tvGeometrySummary.setVisibility(View.GONE);
            return;
        }
        binding.tvGeometrySummary.setVisibility(View.VISIBLE);
        if (corridor == null || corridor.polylineEncoded == null
                || corridor.polylineEncoded.trim().isEmpty()
                || corridor.polylinePoints == null || corridor.polylinePoints.size() < 2) {
            binding.tvGeometrySummary.setText(
                    getString(R.string.add_corridor_geometry_missing, count));
            return;
        }
        binding.tvGeometrySummary.setText(getString(
                R.string.add_corridor_geometry_summary,
                count,
                getString(R.string.routes_card_distance_format, corridor.totalDistanceKm)));
    }

    private void updateAddStopButton() {
        boolean enabled = !routeInUse && !isLoadingRoute && fetchedCorridor != null;
        binding.btnAddManualStop.setEnabled(enabled);
        binding.btnAddManualStop.setAlpha(enabled ? 1f : 0.4f);
    }

    private void updateSaveButtonState() {
        if (binding == null) {
            return;
        }
        if (isSaving) {
            binding.btnSaveCorridor.setText(isEditMode
                    ? R.string.add_corridor_saving_changes
                    : R.string.add_corridor_saving_route);
        } else {
            binding.btnSaveCorridor.setText(isEditMode
                    ? R.string.edit_corridor_save_button
                    : R.string.add_corridor_save_button);
        }
        List<ValidationIssue> issues = collectValidationIssues();
        boolean hasBlocking = false;
        for (ValidationIssue issue : issues) {
            if (issue.blocking) {
                hasBlocking = true;
                break;
            }
        }
        boolean canSave = !isSaving && !saveSucceeded && !isFetching && !isLoadingRoute
                && !routeInUse && fetchedCorridor != null && !hasBlocking;
        binding.btnSaveCorridor.setEnabled(canSave);
        binding.btnSaveCorridor.setAlpha(canSave ? 1f : 0.4f);
    }

    @NonNull
    private List<ValidationIssue> collectValidationIssues() {
        List<ValidationIssue> issues = new ArrayList<>();
        if (routeInUse) {
            issues.add(new ValidationIssue(
                    R.string.add_corridor_validation_route_locked_title,
                    R.string.add_corridor_validation_route_locked_desc,
                    true));
        }
        if (!isEditMode && (selectedOrigin == null || selectedDestination == null)) {
            issues.add(new ValidationIssue(
                    R.string.add_corridor_validation_missing_endpoints_title,
                    R.string.add_corridor_validation_missing_endpoints_desc,
                    true));
        }
        if (lastFetchNoRoute) {
            issues.add(new ValidationIssue(
                    R.string.add_corridor_validation_no_route_title,
                    R.string.add_corridor_validation_no_route_desc,
                    true));
        }
        List<CorridorStop> stops = stopPreviewAdapter == null
                ? Collections.emptyList()
                : stopPreviewAdapter.getEffectiveStops();
        boolean hasStopsContext = fetchedCorridor != null || !stops.isEmpty();
        if (lastFetchNoStops
                || (fetchedCorridor != null && stops.isEmpty() && !lastFetchNoRoute)) {
            issues.add(new ValidationIssue(
                    R.string.add_corridor_validation_no_stops_title,
                    R.string.add_corridor_validation_no_stops_desc,
                    true));
        } else if (hasStopsContext && stops.size() < 2 && !lastFetchNoRoute) {
            issues.add(new ValidationIssue(
                    R.string.add_corridor_validation_fewer_stops_title,
                    R.string.add_corridor_validation_fewer_stops_desc,
                    true));
        }
        if (stops.size() >= 2) {
            CorridorStop first = stops.get(0);
            CorridorStop last = stops.get(stops.size() - 1);
            if (!first.hasCoordinates || !last.hasCoordinates) {
                issues.add(new ValidationIssue(
                        R.string.add_corridor_validation_unmapped_endpoints_title,
                        R.string.add_corridor_validation_unmapped_endpoints_desc,
                        true));
            }
            Set<String> stopIds = new HashSet<>();
            boolean duplicateIds = false;
            boolean missingName = false;
            boolean invalidCoordinates = false;
            boolean needsConfirmation = false;
            for (CorridorStop stop : stops) {
                String id = stop.stopId == null ? "" : stop.stopId.trim();
                if (id.isEmpty() || !stopIds.add(id)) {
                    duplicateIds = true;
                }
                if (stop.stopName == null || stop.stopName.trim().isEmpty()) {
                    missingName = true;
                }
                if (stop.hasCoordinates
                        && !ManualStopPlacement.isValidCoordinate(
                                stop.latitude, stop.longitude)) {
                    invalidCoordinates = true;
                }
                String status = stop.coordinateStatus == null ? "" : stop.coordinateStatus;
                if ("location_conflict".equals(status)
                        || "route_geometry_conflict".equals(status)
                        || "manual_confirmation_required".equals(status)
                        || "candidate_match".equals(status)
                        || "multiple_platform_candidate".equals(status)) {
                    needsConfirmation = true;
                }
            }
            if (duplicateIds) {
                issues.add(new ValidationIssue(
                        R.string.add_corridor_validation_duplicate_title,
                        R.string.add_corridor_validation_duplicate_desc,
                        true));
            }
            if (isOutOfOrder(stops)) {
                issues.add(new ValidationIssue(
                        R.string.add_corridor_validation_outside_title,
                        R.string.add_corridor_validation_outside_desc,
                        true));
            }
            if (missingName) {
                issues.add(new ValidationIssue(
                        R.string.add_corridor_validation_stop_name_title,
                        R.string.add_corridor_error_stop_name,
                        true));
            }
            if (invalidCoordinates) {
                issues.add(new ValidationIssue(
                        R.string.add_corridor_validation_invalid_coordinates_title,
                        R.string.add_corridor_error_invalid_coordinates,
                        true));
            }
            if (needsConfirmation) {
                issues.add(new ValidationIssue(
                        R.string.add_corridor_validation_confirm_title,
                        R.string.add_corridor_validation_confirm_desc,
                        false));
            }
        }
        if (fetchedCorridor != null && !lastFetchNoRoute) {
            boolean geometryMissing = fetchedCorridor.polylineEncoded == null
                    || fetchedCorridor.polylineEncoded.trim().isEmpty()
                    || fetchedCorridor.polylinePoints == null
                    || fetchedCorridor.polylinePoints.size() < 2;
            if (geometryMissing) {
                issues.add(new ValidationIssue(
                        R.string.add_corridor_validation_geometry_missing_title,
                        R.string.add_corridor_saved_route_missing_geometry,
                        true));
            }
        }
        return issues;
    }

    private static boolean isOutOfOrder(@NonNull List<CorridorStop> stops) {
        for (int index = 1; index < stops.size(); index++) {
            CorridorStop previous = stops.get(index - 1);
            CorridorStop current = stops.get(index);
            if (previous.hasCoordinates && current.hasCoordinates
                    && Double.isFinite(previous.distanceFromOriginKm)
                    && Double.isFinite(current.distanceFromOriginKm)
                    && current.distanceFromOriginKm + 0.01 < previous.distanceFromOriginKm) {
                return true;
            }
        }
        return false;
    }

    private void updateValidationBanner() {
        List<ValidationIssue> issues = collectValidationIssues();
        ValidationIssue display = null;
        for (ValidationIssue issue : issues) {
            if (issue.blocking) {
                display = issue;
                break;
            }
        }
        if (display == null && !issues.isEmpty()) {
            display = issues.get(0);
        }
        if (routeInUse || display == null) {
            binding.stopsErrorBanner.setVisibility(View.GONE);
            return;
        }
        binding.stopsErrorBanner.setVisibility(View.VISIBLE);
        binding.tvStopsErrorTitle.setText(display.titleRes);
        binding.tvStopsErrorDesc.setText(display.descRes);
        if (display.blocking) {
            binding.stopsErrorBanner.setCardBackgroundColor(
                    ContextCompat.getColor(this, R.color.rt_alert_surface));
            binding.ivStopsError.setImageResource(R.drawable.ic_error);
            binding.ivStopsError.setImageTintList(ColorStateList.valueOf(
                    ContextCompat.getColor(this, R.color.rt_error_text)));
            binding.tvStopsErrorTitle.setTextColor(
                    ContextCompat.getColor(this, R.color.rt_on_alert_surface));
        } else {
            binding.stopsErrorBanner.setCardBackgroundColor(
                    ContextCompat.getColor(this, R.color.rt_surface_container));
            binding.ivStopsError.setImageResource(R.drawable.ic_warning_filled);
            binding.ivStopsError.setImageTintList(ColorStateList.valueOf(
                    ContextCompat.getColor(this, R.color.rt_warning)));
            binding.tvStopsErrorTitle.setTextColor(
                    ContextCompat.getColor(this, R.color.rt_on_surface));
        }
        binding.ivStopsError.setVisibility(View.VISIBLE);
    }

    private void updateCatalogueOpenUi() {
        if (binding == null || isEditMode) {
            return;
        }
        binding.btnCatalogueViewAll.setText(catalogueOpen
                ? R.string.add_corridor_catalogue_hide
                : R.string.add_corridor_catalogue_view_all);
        binding.btnCatalogueViewAll.setContentDescription(
                getString(R.string.add_corridor_catalogue_toggle_cd));
        boolean showContent = catalogueOpen;
        if (catalogueLoading) {
            binding.rvCatalogue.setVisibility(View.GONE);
            if (showContent) {
                binding.tvCatalogueEmpty.setVisibility(View.VISIBLE);
                binding.tvCatalogueEmpty.setText(R.string.add_corridor_catalogue_loading);
            } else {
                binding.tvCatalogueEmpty.setVisibility(View.GONE);
            }
            return;
        }
        if (catalogueLoadFailed) {
            binding.rvCatalogue.setVisibility(View.GONE);
            binding.tvCatalogueEmpty.setVisibility(View.VISIBLE);
            binding.tvCatalogueEmpty.setText(
                    getString(R.string.add_corridor_catalogue_load_failed_title)
                            + "\n" + getString(R.string.add_corridor_error_saved_routes));
            return;
        }
        if (!showContent) {
            binding.rvCatalogue.setVisibility(View.GONE);
            binding.tvCatalogueEmpty.setVisibility(View.GONE);
            return;
        }
        boolean hasVisible = catalogueAdapter != null && catalogueAdapter.hasVisibleRoutes();
        if (hasVisible) {
            binding.rvCatalogue.setVisibility(View.VISIBLE);
            binding.tvCatalogueEmpty.setVisibility(View.GONE);
        } else {
            binding.rvCatalogue.setVisibility(View.GONE);
            binding.tvCatalogueEmpty.setVisibility(View.VISIBLE);
            boolean hasAny = catalogueAdapter != null && catalogueAdapter.hasRoutes();
            binding.tvCatalogueEmpty.setText(hasAny
                    ? R.string.add_corridor_catalogue_no_matches
                    : R.string.add_corridor_catalogue_empty);
        }
    }

    private void setCatalogueOpen(boolean open) {
        if (isEditMode) {
            return;
        }
        catalogueOpen = open;
        if (open && catalogueLoadFailed && !catalogueLoading) {
            loadSavedRoutes();
            return;
        }
        updateCatalogueOpenUi();
    }

    private void loadSavedRoutes() {
        catalogueLoading = true;
        catalogueLoadFailed = false;
        updateCatalogueOpenUi();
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
                if (binding == null || isFinishing() || isDestroyed()) {
                    return;
                }
                catalogueLoading = false;
                if (loadFailure != null || loadedDocument == null) {
                    Log.e(TAG, "Failed to load offline saved routes", loadFailure);
                    catalogueLoadFailed = true;
                    catalogueAdapter.submitRoutes(Collections.emptyList());
                    updateCatalogueOpenUi();
                    return;
                }
                savedRouteDocument = loadedDocument;
                List<SavedRouteSeed.Route> routes = loadedDocument.routes != null
                        ? loadedDocument.routes : Collections.emptyList();
                catalogueAdapter.submitRoutes(routes);
                updateCatalogueOpenUi();
            });
        });
    }

    private void handleCatalogueEdit(@NonNull SavedRouteSeed.Route route) {
        if (routeInUse) {
            return;
        }
        String routeId = route.routeId == null ? "" : route.routeId.trim();
        if (routeId.isEmpty()) {
            loadCatalogueRoute(route, true);
            return;
        }
        executors.diskIO().execute(() -> {
            boolean exists = false;
            try {
                exists = database.routeDao().getRouteByIdSync(routeId) != null;
            } catch (RuntimeException exception) {
                Log.w(TAG, "Failed to query saved route before catalogue edit", exception);
            }
            final boolean savedExists = exists;
            executors.mainThread().execute(() -> {
                if (binding == null || isFinishing() || isDestroyed()) {
                    return;
                }
                if (savedExists) {
                    editRouteId = routeId;
                    isEditMode = true;
                    loadRouteForEdit(routeId);
                } else {
                    loadCatalogueRoute(route, true);
                }
            });
        });
    }

    private void loadCatalogueRoute(@NonNull SavedRouteSeed.Route route,
                                    boolean editSemantics) {
        if (routeInUse) {
            return;
        }
        String attribution = savedRouteDocument != null
                ? savedRouteDocument.attribution : null;
        FetchedCorridor corridor;
        try {
            corridor = route.toEditableCorridor(attribution);
        } catch (IllegalStateException | IllegalArgumentException exception) {
            Log.w(TAG, "Saved route cannot be loaded into the editor", exception);
            showSaveFeedbackError(
                    R.string.add_corridor_catalogue_load_failed_title,
                    getString(R.string.add_corridor_saved_route_missing_geometry),
                    false,
                    true);
            refreshUi();
            return;
        }
        setCatalogueOpen(false);
        catalogueAdapter.setLoadedRouteId(route.routeId);
        cancelPendingAutocomplete();
        hideAutocomplete();
        hideSaveFeedback();
        hideNetworkBanner();
        pendingBus = null;
        pendingDegradedSave = false;
        savedWithDegradedGeometry = false;
        isFetching = false;
        isLoadingRoute = false;
        lastFetchNoRoute = false;
        lastFetchNoStops = false;
        routeInUse = false;
        historyLocked = false;
        editingRoute = null;
        if (editSemantics) {
            editRouteId = route.routeId != null && !route.routeId.trim().isEmpty()
                    ? route.routeId.trim() : UUID.randomUUID().toString();
            isEditMode = true;
        } else {
            editRouteId = null;
            isEditMode = false;
        }
        fetchedCorridor = corridor;
        selectedOrigin = corridor.origin;
        selectedDestination = corridor.destination;
        setEndpointQuery(binding.etOriginQuery, corridor.origin.shortName);
        setEndpointQuery(binding.etDestQuery, corridor.destination.shortName);
        stopPreviewAdapter.setActionsEnabled(true);
        stopPreviewAdapter.submitStops(corridor.orderedStops);
        applyModeUi();
        List<String> unmappedStops = route.getUnresolvedStopNames();
        if (!unmappedStops.isEmpty()) {
            Snackbar.make(
                    binding.getRoot(),
                    getString(R.string.add_corridor_saved_route_partial, unmappedStops.size()),
                    Snackbar.LENGTH_LONG).show();
        }
    }

    private void loadRouteForEdit(@NonNull String routeId) {
        isLoadingRoute = true;
        isEditMode = true;
        editRouteId = routeId;
        fetchedCorridor = null;
        editingRoute = null;
        selectedOrigin = null;
        selectedDestination = null;
        pendingBus = null;
        pendingDegradedSave = false;
        savedWithDegradedGeometry = false;
        isFetching = false;
        lastFetchNoRoute = false;
        lastFetchNoStops = false;
        routeInUse = false;
        historyLocked = false;
        if (stopPreviewAdapter != null) {
            stopPreviewAdapter.setActionsEnabled(false);
            stopPreviewAdapter.submitStops(Collections.emptyList());
        }
        hideSaveFeedback();
        hideNetworkBanner();
        applyModeUi();
        executors.diskIO().execute(() -> {
            boolean inUse = false;
            boolean hasHistory = false;
            RouteEntity route = null;
            FetchedCorridor corridor = null;
            Exception failure = null;
            try {
                inUse = RouteUsageGuard.isRouteInUse(
                        getApplicationContext(), database, routeId);
                hasHistory = database.tripDao().countTripsByRouteIdSync(routeId) > 0;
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
            final boolean finalInUse = inUse;
            final boolean finalHasHistory = hasHistory;
            final RouteEntity loadedRoute = route;
            final FetchedCorridor loadedCorridor = corridor;
            final Exception loadFailure = failure;
            executors.mainThread().execute(() -> {
                if (binding == null || isFinishing() || isDestroyed()) {
                    return;
                }
                isLoadingRoute = false;
                if (loadFailure != null || loadedRoute == null || loadedCorridor == null) {
                    Log.e(TAG, "Failed to load saved route for editing", loadFailure);
                    stopPreviewAdapter.setActionsEnabled(false);
                    editRouteId = routeId;
                    isEditMode = true;
                    applyModeUi();
                    binding.tvEditRouteTitle.setText(R.string.edit_corridor_load_failed_title);
                    showSaveFeedbackError(
                            R.string.edit_corridor_load_failed_title,
                            getString(R.string.edit_corridor_load_failed),
                            false,
                            true);
                    refreshUi();
                    return;
                }
                applyLoadedRoute(loadedRoute, loadedCorridor, finalInUse, finalHasHistory);
            });
        });
    }

    private void applyLoadedRoute(@NonNull RouteEntity route,
                                  @NonNull FetchedCorridor corridor,
                                  boolean inUse,
                                  boolean hasHistory) {
        isLoadingRoute = false;
        isEditMode = true;
        editingRoute = route;
        editRouteId = route.routeId;
        routeInUse = inUse;
        historyLocked = hasHistory;
        fetchedCorridor = corridor;
        pendingBus = null;
        pendingDegradedSave = false;
        savedWithDegradedGeometry = false;
        isFetching = false;
        lastFetchNoRoute = false;
        lastFetchNoStops = false;
        selectedOrigin = corridor.origin;
        selectedDestination = corridor.destination;
        setEndpointQuery(binding.etOriginQuery, selectedOrigin.shortName);
        setEndpointQuery(binding.etDestQuery, selectedDestination.shortName);
        stopPreviewAdapter.setActionsEnabled(!routeInUse);
        stopPreviewAdapter.submitStops(corridor.orderedStops);
        hideSaveFeedback();
        hideNetworkBanner();
        applyModeUi();
        int unresolvedCount = 0;
        for (CorridorStop stop : corridor.orderedStops) {
            if (!stop.hasCoordinates) {
                unresolvedCount++;
            }
        }
        if (unresolvedCount > 0) {
            Snackbar.make(
                    binding.getRoot(),
                    getString(R.string.edit_corridor_unresolved_warning, unresolvedCount),
                    Snackbar.LENGTH_LONG).show();
        }
    }

    private void showNetworkBanner(@DrawableRes int iconRes,
                                   @StringRes int titleRes,
                                   @StringRes int descRes,
                                   boolean showRetry) {
        if (binding == null) {
            return;
        }
        binding.networkBanner.setVisibility(View.VISIBLE);
        binding.ivNetworkBannerIcon.setImageResource(iconRes);
        binding.ivNetworkBannerIcon.setImageTintList(ColorStateList.valueOf(
                ContextCompat.getColor(this, R.color.rt_on_surface_variant)));
        binding.tvNetworkBannerTitle.setText(titleRes);
        binding.tvNetworkBannerDesc.setText(descRes);
        binding.btnNetworkRetry.setVisibility(showRetry ? View.VISIBLE : View.GONE);
    }

    private void hideNetworkBanner() {
        if (binding == null) {
            return;
        }
        binding.networkBanner.setVisibility(View.GONE);
        binding.btnNetworkRetry.setVisibility(View.GONE);
    }

    private void showMapStatusBanner(@NonNull MapResult.Status status) {
        switch (status) {
            case NETWORK_OFFLINE:
                showNetworkBanner(
                        R.drawable.ic_cloud_off,
                        R.string.add_corridor_network_offline_title,
                        R.string.add_corridor_network_offline_desc,
                        true);
                break;
            case RATE_LIMITED:
                showNetworkBanner(
                        R.drawable.ic_hourglass_top,
                        R.string.add_corridor_network_rate_title,
                        R.string.add_corridor_network_rate_desc,
                        true);
                break;
            case SERVER_ERROR:
            case TIMEOUT:
            case INVALID_RESPONSE:
            case HTTP_NOT_ACCEPTABLE:
                showNetworkBanner(
                        R.drawable.ic_cloud_alert,
                        R.string.add_corridor_network_error_title,
                        R.string.add_corridor_network_error_desc,
                        true);
                break;
            default:
                hideNetworkBanner();
                break;
        }
    }

    private void handleNetworkRetryClick() {
        networkAvailable = isNetworkCurrentlyOnline();
        if (!networkAvailable) {
            showNetworkBanner(
                    R.drawable.ic_cloud_off,
                    R.string.add_corridor_network_offline_title,
                    R.string.add_corridor_network_offline_desc,
                    true);
            return;
        }
        Runnable action = lastFailedAction;
        if (action != null) {
            lastFailureWasOffline = false;
            showNetworkBanner(
                    R.drawable.ic_sync,
                    R.string.add_corridor_network_retrying_title,
                    R.string.add_corridor_network_retrying_desc,
                    false);
            action.run();
        } else {
            hideNetworkBanner();
        }
    }

    private void fetchCorridor() {
        if (isFetching || isLoadingRoute || routeInUse) {
            return;
        }
        if (selectedOrigin == null || selectedDestination == null) {
            refreshUi();
            Snackbar.make(
                    binding.getRoot(),
                    R.string.add_corridor_endpoints_required,
                    Snackbar.LENGTH_SHORT).show();
            return;
        }
        cancelPendingAutocomplete();
        hideAutocomplete();
        hideSaveFeedback();
        isFetching = true;
        lastFetchNoRoute = false;
        lastFetchNoStops = false;
        pendingDegradedSave = false;
        savedWithDegradedGeometry = false;
        lastFailedAction = this::fetchCorridor;
        lastFailureWasOffline = false;
        beginRequest();
        refreshUi();

        final PlaceCandidate origin = selectedOrigin;
        final PlaceCandidate dest = selectedDestination;
        executors.networkIO().execute(() -> {
            MapResult<FetchedCorridor> result = mapProvider.fetchCorridorRoute(origin, dest);
            executors.mainThread().execute(() -> {
                endRequest();
                if (binding == null || isFinishing() || isDestroyed()) {
                    return;
                }
                isFetching = false;
                if (result.isSuccess() && result.data != null) {
                    lastFailureWasOffline = false;
                    lastFailedAction = null;
                    hideNetworkBanner();
                    fetchedCorridor = result.data;
                    pendingDegradedSave = !result.data.hasIntermediateStops();
                    List<CorridorStop> fetchedStops = result.data.orderedStops;
                    lastFetchNoStops = fetchedStops == null || fetchedStops.isEmpty();
                    lastFetchNoRoute = false;
                    stopPreviewAdapter.setActionsEnabled(true);
                    stopPreviewAdapter.submitStops(fetchedStops == null
                            ? Collections.emptyList() : fetchedStops);
                    hideSaveFeedback();
                    refreshUi();
                    if (result.data.stopEnrichmentWarning != null) {
                        int warningResId = result.data.hasIntermediateStops()
                                ? R.string.add_corridor_enrichment_partial
                                : R.string.add_corridor_enrichment_empty;
                        Snackbar.make(
                                binding.getRoot(),
                                getString(warningResId, result.data.stopEnrichmentWarning),
                                Snackbar.LENGTH_LONG).show();
                    } else if (pendingDegradedSave) {
                        Snackbar.make(
                                binding.getRoot(),
                                R.string.add_corridor_degraded_no_stops,
                                Snackbar.LENGTH_LONG).show();
                    }
                    return;
                }
                lastFailedAction = this::fetchCorridor;
                lastFailureWasOffline = OfflineRetryPolicy.isOfflineStatus(
                        result.status == MapResult.Status.NETWORK_OFFLINE);
                if (result.status == MapResult.Status.NO_ROUTE) {
                    lastFetchNoRoute = true;
                    lastFetchNoStops = false;
                    hideNetworkBanner();
                    refreshUi();
                    return;
                }
                if (result.status == MapResult.Status.INVALID_INPUT) {
                    hideNetworkBanner();
                    Snackbar.make(
                            binding.getRoot(),
                            describeMapFailure(result.status, result.errorMessage),
                            Snackbar.LENGTH_LONG).show();
                    refreshUi();
                    return;
                }
                showMapStatusBanner(result.status);
                refreshUi();
            });
        });
    }

    private void recalculatePreviewStops() {
        if (fetchedCorridor == null || stopPreviewAdapter == null) {
            refreshUi();
            return;
        }
        stopPreviewAdapter.recalculateStops(
                fetchedCorridor.polylinePoints,
                fetchedCorridor.totalDistanceKm,
                fetchedCorridor.carBaselineDurationSec);
        refreshUi();
    }

    @Nullable
    private ValidationIssue firstBlockingIssue() {
        List<ValidationIssue> issues = collectValidationIssues();
        for (ValidationIssue issue : issues) {
            if (issue.blocking) {
                return issue;
            }
        }
        return null;
    }

    private void saveCorridor() {
        if (isSaving || saveSucceeded || isFetching || isLoadingRoute) {
            return;
        }
        if (routeInUse || fetchedCorridor == null) {
            refreshUi();
            return;
        }
        ValidationIssue blocking = firstBlockingIssue();
        if (blocking != null) {
            String message = getString(blocking.descRes);
            refreshUi();
            Snackbar.make(binding.getRoot(), message, Snackbar.LENGTH_LONG).show();
            return;
        }
        List<CorridorStop> effectiveStops = stopPreviewAdapter.getEffectiveStops();
        if (effectiveStops.size() < 2) {
            Snackbar.make(
                    binding.getRoot(),
                    R.string.add_corridor_error_two_stops,
                    Snackbar.LENGTH_LONG).show();
            return;
        }
        if (fetchedCorridor.polylineEncoded == null
                || fetchedCorridor.polylineEncoded.trim().isEmpty()
                || fetchedCorridor.polylinePoints == null
                || fetchedCorridor.polylinePoints.size() < 2) {
            showSaveFeedbackError(
                    R.string.add_corridor_validation_geometry_missing_title,
                    getString(R.string.add_corridor_saved_route_missing_geometry),
                    false,
                    true);
            Snackbar.make(
                    binding.getRoot(),
                    R.string.add_corridor_saved_route_missing_geometry,
                    Snackbar.LENGTH_LONG).show();
            refreshUi();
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
        final String routeId = editRouteId != null
                ? editRouteId : UUID.randomUUID().toString();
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
        final boolean degradedSave = savedWithDegradedGeometry;

        isSaving = true;
        saveSucceeded = false;
        hideSaveFeedback();
        refreshUi();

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
                    if (binding == null || isFinishing() || isDestroyed()) {
                        return;
                    }
                    isSaving = false;
                    saveSucceeded = true;
                    lastFailedAction = null;
                    hideNetworkBanner();
                    String routeLabel = corridor.origin.shortName + " \u2192 "
                            + corridor.destination.shortName;
                    showSaveSuccessFeedback(routeLabel, stopsSnapshot.size(), degradedSave);
                    refreshUi();
                    if (saveFinishRunnable != null && mainHandler != null) {
                        mainHandler.removeCallbacks(saveFinishRunnable);
                    }
                    saveFinishRunnable = () -> {
                        saveFinishRunnable = null;
                        if (!isFinishing() && !isDestroyed()) {
                            finish();
                        }
                    };
                    mainHandler.postDelayed(saveFinishRunnable, SAVE_SUCCESS_FINISH_DELAY_MS);
                });
            } catch (CorridorSaveRepository.RouteInUseException e) {
                Log.w(TAG, "Route edit rejected while route is in use", e);
                executors.mainThread().execute(() -> onSaveFailed(
                        getString(R.string.edit_corridor_route_in_use), false, true));
            } catch (SQLiteConstraintException e) {
                Log.e(TAG, "Constraint failure while saving corridor", e);
                executors.mainThread().execute(() -> onSaveFailed(
                        getString(R.string.add_corridor_error_constraint), true, false));
            } catch (Exception e) {
                Log.e(TAG, "Failed to save corridor", e);
                executors.mainThread().execute(() -> onSaveFailed(
                        getString(R.string.add_corridor_error_save), false, false));
            }
        });
    }

    private void showDegradedSaveDialog() {
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(R.string.add_corridor_degraded_dialog_title)
                .setMessage(R.string.add_corridor_degraded_dialog_message)
                .setPositiveButton(R.string.add_corridor_degraded_dialog_positive, (dialog1, which) -> {
                    savedWithDegradedGeometry = true;
                    pendingDegradedSave = false;
                    saveCorridor();
                })
                .setNegativeButton(R.string.add_corridor_degraded_dialog_negative, null)
                .create();
        dialog.show();
    }

    private void onSaveFailed(@NonNull String message, boolean conflict, boolean inUse) {
        if (binding == null || isFinishing() || isDestroyed()) {
            return;
        }
        isSaving = false;
        saveSucceeded = false;
        if (inUse) {
            routeInUse = true;
            applyModeUi();
        }
        lastFailedAction = this::saveCorridor;
        if (inUse) {
            showSaveFeedbackError(
                    R.string.add_corridor_in_use_title,
                    message,
                    false,
                    true);
        } else if (conflict) {
            showSaveFeedbackError(
                    R.string.add_corridor_save_feedback_conflict_title,
                    getString(R.string.add_corridor_save_feedback_conflict_desc),
                    true,
                    true);
        } else {
            showSaveFeedbackError(
                    R.string.add_corridor_save_feedback_failed_title,
                    message,
                    false,
                    true);
        }
        Snackbar.make(binding.getRoot(), message, Snackbar.LENGTH_LONG).show();
        refreshUi();
    }

    private void showSaveFeedback(
            @DrawableRes int iconRes,
            int tintColorRes,
            int cardBgColorRes,
            int titleColorRes,
            @StringRes int titleRes,
            @NonNull String desc,
            boolean showRetry) {
        binding.saveFeedbackBanner.setVisibility(View.VISIBLE);
        binding.saveFeedbackBanner.setCardBackgroundColor(
                ContextCompat.getColor(this, cardBgColorRes));
        binding.ivSaveFeedbackIcon.setImageResource(iconRes);
        binding.ivSaveFeedbackIcon.setImageTintList(ColorStateList.valueOf(
                ContextCompat.getColor(this, tintColorRes)));
        binding.tvSaveFeedbackTitle.setText(titleRes);
        binding.tvSaveFeedbackTitle.setTextColor(
                ContextCompat.getColor(this, titleColorRes));
        binding.tvSaveFeedbackDesc.setText(desc);
        binding.btnSaveRetry.setVisibility(showRetry ? View.VISIBLE : View.GONE);
    }

    private void showSaveFeedbackError(@StringRes int titleRes,
                                       @NonNull String desc,
                                       boolean showRetry,
                                       boolean alertStyle) {
        if (alertStyle) {
            showSaveFeedback(
                    R.drawable.ic_error,
                    R.color.rt_error_text,
                    R.color.rt_alert_surface,
                    R.color.rt_on_alert_surface,
                    titleRes,
                    desc,
                    showRetry);
        } else {
            showSaveFeedback(
                    R.drawable.ic_warning_filled,
                    R.color.rt_warning,
                    R.color.rt_surface_container,
                    R.color.rt_on_surface,
                    titleRes,
                    desc,
                    showRetry);
        }
    }

    private void showSaveSuccessFeedback(@NonNull String routeLabel,
                                         int stopCount,
                                         boolean degradedSave) {
        if (degradedSave) {
            showSaveFeedback(
                    R.drawable.ic_warning_filled,
                    R.color.rt_warning,
                    R.color.rt_surface_container,
                    R.color.rt_on_surface,
                    R.string.add_corridor_save_feedback_degraded_title,
                    getString(R.string.add_corridor_save_feedback_degraded_desc),
                    false);
            return;
        }
        int titleRes = isEditMode
                ? R.string.add_corridor_save_feedback_edited_title
                : R.string.add_corridor_save_feedback_saved_title;
        showSaveFeedback(
                R.drawable.ic_check_circle,
                R.color.rt_primary,
                R.color.rt_surface_container,
                R.color.rt_on_surface,
                titleRes,
                getString(R.string.add_corridor_save_feedback_saved_desc, routeLabel, stopCount),
                false);
    }

    private void hideSaveFeedback() {
        if (binding == null) {
            return;
        }
        binding.saveFeedbackBanner.setVisibility(View.GONE);
        binding.btnSaveRetry.setVisibility(View.GONE);
    }

    private void showAddBusDialog() {
        if (routeInUse) {
            return;
        }
        String corridorLabel = null;
        if (fetchedCorridor != null) {
            corridorLabel = fetchedCorridor.origin.shortName + " \u2192 "
                    + fetchedCorridor.destination.shortName;
        }
        AddBusBottomSheet.newInstance(pendingBus, corridorLabel)
                .show(getSupportFragmentManager(), "add_bus_sheet");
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

    private void showManualStopDialog(int editPosition) {
        if (fetchedCorridor == null || routeInUse) {
            return;
        }
        final FetchedCorridor corridor = fetchedCorridor;
        final List<CorridorStop> currentItems =
                new ArrayList<>(stopPreviewAdapter.getEffectiveStops());
        final boolean isEdit = editPosition >= 0 && editPosition < currentItems.size();
        final CorridorStop existing = isEdit ? currentItems.get(editPosition) : null;
        final DialogManualStopBinding dialogBinding =
                DialogManualStopBinding.inflate(getLayoutInflater());
        RunTimeTypography.apply(dialogBinding.tvManualStopDialogTitle,
                R.font.dm_sans_medium, 16f, 22f, 0f, false);
        final Dialog dialog = new Dialog(this);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setContentView(dialogBinding.getRoot());
        dialog.setCanceledOnTouchOutside(true);
        if (dialog.getWindow() != null) {
            dialog.getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            dialog.getWindow().setSoftInputMode(
                    WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        }

        dialogBinding.tvManualStopDialogTitle.setText(isEdit
                ? R.string.manual_stop_edit_title
                : R.string.manual_stop_dialog_title);
        dialogBinding.btnRemoveManualStop.setVisibility(
                isEdit ? View.VISIBLE : View.GONE);

        if (existing != null) {
            dialogBinding.etManualStopName.setText(existing.stopName);
            String existingCode = StopCodeRules.normalizeCode(
                    existing.stopCode, existing.stopType);
            dialogBinding.etManualStopCode.setText(existingCode == null ? "" : existingCode);
        }

        final StopType[] stopTypes = StopType.values();
        List<String> typeOptions = new ArrayList<>();
        for (StopType type : stopTypes) {
            typeOptions.add(formatStopTypeLabel(type));
        }
        ArrayAdapter<String> typeAdapter = new ArrayAdapter<>(
                this, android.R.layout.simple_spinner_item, typeOptions);
        typeAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        dialogBinding.spManualStopType.setAdapter(typeAdapter);
        final StopType initialType = existing != null && existing.stopType != null
                ? existing.stopType : StopType.STAND;
        dialogBinding.spManualStopType.setSelection(Math.max(0, initialType.ordinal()));
        dialogBinding.manualStopCodeGroup.setVisibility(
                initialType == StopType.PASSING_STOP ? View.GONE : View.VISIBLE);
        dialogBinding.spManualStopType.setOnItemSelectedListener(
                new AdapterView.OnItemSelectedListener() {
                    @Override
                    public void onItemSelected(AdapterView<?> parent,
                                               View view,
                                               int position,
                                               long id) {
                        StopType selected = position >= 0 && position < stopTypes.length
                                ? stopTypes[position] : StopType.PASSING_STOP;
                        if (selected == StopType.PASSING_STOP) {
                            dialogBinding.etManualStopCode.setText("");
                            dialogBinding.manualStopCodeGroup.setVisibility(View.GONE);
                        } else {
                            dialogBinding.manualStopCodeGroup.setVisibility(View.VISIBLE);
                        }
                    }

                    @Override
                    public void onNothingSelected(AdapterView<?> parent) {
                    }
                });

        final int stopCount = currentItems.size();
        final int maxPosition = isEdit ? Math.max(0, stopCount - 1) : stopCount;
        List<String> positionOptions = new ArrayList<>();
        for (int i = 0; i <= maxPosition; i++) {
            String positionLabel;
            if (i == 0) {
                positionLabel = getString(R.string.manual_stop_position_start);
            } else if (i == maxPosition) {
                positionLabel = getString(
                        R.string.manual_stop_position_end_fmt,
                        String.format(Locale.US, "%02d", i + 1));
            } else {
                positionLabel = getString(
                        R.string.manual_stop_position_fmt,
                        String.format(Locale.US, "%02d", i + 1));
            }
            positionOptions.add(positionLabel);
        }
        ArrayAdapter<String> positionAdapter = new ArrayAdapter<>(
                this, android.R.layout.simple_spinner_item, positionOptions);
        positionAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        dialogBinding.spManualStopPosition.setAdapter(positionAdapter);
        int initialPosition = isEdit ? editPosition : stopCount;
        initialPosition = Math.max(0, Math.min(initialPosition, maxPosition));
        dialogBinding.spManualStopPosition.setSelection(initialPosition);

        final ManualLocationSelection selection = new ManualLocationSelection();
        if (existing != null && existing.hasCoordinates
                && ManualStopPlacement.isValidCoordinate(
                existing.latitude, existing.longitude)) {
            selection.latitude = existing.latitude;
            selection.longitude = existing.longitude;
            selection.label = existing.stopName != null && !existing.stopName.trim().isEmpty()
                    ? existing.stopName.trim() : getString(R.string.corridor_stop_location_selected);
            selection.hasSelection = true;
            selection.locationChanged = false;
        }
        renderManualStopLocation(dialogBinding.tvManualStopLocation, selection);

        final PlaceCandidateAdapter manualStopSearchAdapter = new PlaceCandidateAdapter(candidate -> {
            selection.latitude = candidate.latitude;
            selection.longitude = candidate.longitude;
            selection.label = candidate.shortName != null
                    && !candidate.shortName.trim().isEmpty()
                    ? candidate.shortName.trim() : candidate.displayName;
            selection.hasSelection = true;
            selection.locationChanged = true;
            renderManualStopLocation(dialogBinding.tvManualStopLocation, selection);
            setManualStopSearchStatus(dialogBinding, null, false);
            dialogBinding.rvManualStopSearchResults.setVisibility(View.GONE);
            clearManualStopValidation(dialogBinding);
            if (textOf(dialogBinding.etManualStopName).isEmpty()) {
                dialogBinding.etManualStopName.setText(selection.label);
            }
        });
        dialogBinding.rvManualStopSearchResults.setLayoutManager(new LinearLayoutManager(this));
        dialogBinding.rvManualStopSearchResults.setAdapter(manualStopSearchAdapter);

        final boolean[] searching = {false};
        final Runnable runSearch = () -> {
            if (searching[0]) {
                return;
            }
            String query = textOf(dialogBinding.etManualStopSearch);
            if (query.isEmpty()) {
                setManualStopSearchStatus(
                        dialogBinding,
                        getString(R.string.manual_stop_search_query_required),
                        true);
                return;
            }
            searching[0] = true;
            setManualStopSearchStatus(
                    dialogBinding,
                    getString(R.string.manual_stop_searching),
                    false);
            dialogBinding.rvManualStopSearchResults.setVisibility(View.GONE);
            manualStopSearchAdapter.submitList(Collections.emptyList());

            int selectedPosition = dialogBinding.spManualStopPosition.getSelectedItemPosition();
            int target = Math.max(0, Math.min(selectedPosition, maxPosition));
            List<CorridorStop> neighbors = new ArrayList<>(currentItems);
            if (isEdit) {
                neighbors.remove(editPosition);
            }
            int insertionIndex = Math.max(0, Math.min(target, neighbors.size()));
            Double biasLat = null;
            Double biasLon = null;
            CorridorStop previous = insertionIndex > 0 && insertionIndex - 1 < neighbors.size()
                    ? neighbors.get(insertionIndex - 1) : null;
            CorridorStop next = insertionIndex >= 0 && insertionIndex < neighbors.size()
                    ? neighbors.get(insertionIndex) : null;
            if (previous != null && previous.hasCoordinates
                    && ManualStopPlacement.isValidCoordinate(
                    previous.latitude, previous.longitude)) {
                biasLat = previous.latitude;
                biasLon = previous.longitude;
            } else if (next != null && next.hasCoordinates
                    && ManualStopPlacement.isValidCoordinate(
                    next.latitude, next.longitude)) {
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
                    if (!dialog.isShowing() || binding == null
                            || isFinishing() || isDestroyed()) {
                        return;
                    }
                    if (result.isSuccess() && result.data != null) {
                        if (result.data.isEmpty()) {
                            manualStopSearchAdapter.submitList(Collections.emptyList());
                            dialogBinding.rvManualStopSearchResults.setVisibility(View.GONE);
                            setManualStopSearchStatus(
                                    dialogBinding,
                                    getString(R.string.manual_stop_search_no_results),
                                    true);
                        } else {
                            manualStopSearchAdapter.submitList(result.data);
                            dialogBinding.rvManualStopSearchResults.setVisibility(View.VISIBLE);
                            setManualStopSearchStatus(dialogBinding, null, false);
                        }
                    } else {
                        manualStopSearchAdapter.submitList(Collections.emptyList());
                        dialogBinding.rvManualStopSearchResults.setVisibility(View.GONE);
                        setManualStopSearchStatus(
                                dialogBinding,
                                describeMapFailure(result.status, result.errorMessage),
                                true);
                    }
                });
            });
        };
        dialogBinding.etManualStopSearch.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                runSearch.run();
                return true;
            }
            return false;
        });

        dialogBinding.btnCloseManualStop.setOnClickListener(v -> dialog.dismiss());
        dialogBinding.btnCancelManualStop.setOnClickListener(v -> dialog.dismiss());
        dialogBinding.btnRemoveManualStop.setOnClickListener(v -> {
            if (!isEdit || editPosition >= currentItems.size()) {
                return;
            }
            if (currentItems.size() <= 2) {
                setManualStopValidation(
                        dialogBinding,
                        getString(R.string.stop_delete_min_two));
                return;
            }
            List<CorridorStop> updated =
                    new ArrayList<>(stopPreviewAdapter.getEffectiveStops());
            if (editPosition < 0 || editPosition >= updated.size()) {
                return;
            }
            updated.remove(editPosition);
            stopPreviewAdapter.submitStops(updated);
            dialog.dismiss();
            hideSaveFeedback();
            recalculatePreviewStops();
        });
        dialogBinding.btnSaveManualStop.setOnClickListener(v -> {
            clearManualStopValidation(dialogBinding);
            String name = textOf(dialogBinding.etManualStopName);
            if (name.isEmpty()) {
                setManualStopValidation(
                        dialogBinding,
                        getString(R.string.manual_stop_name_required));
                dialogBinding.etManualStopName.requestFocus();
                return;
            }
            StopType type = selectedStopType(dialogBinding, stopTypes);
            String rawCode = type == StopType.PASSING_STOP
                    ? "" : textOf(dialogBinding.etManualStopCode);
            String code = StopCodeRules.normalizeCode(rawCode, type);
            if (code != null) {
                for (int i = 0; i < currentItems.size(); i++) {
                    if (isEdit && i == editPosition) {
                        continue;
                    }
                    CorridorStop other = currentItems.get(i);
                    String otherCode = StopCodeRules.normalizeCode(
                            other.stopCode, other.stopType);
                    if (otherCode != null && otherCode.equalsIgnoreCase(code)) {
                        setManualStopValidation(
                                dialogBinding,
                                getString(R.string.manual_stop_code_duplicate));
                        return;
                    }
                }
            }
            if (!selection.hasSelection
                    || !ManualStopPlacement.isValidCoordinate(
                    selection.latitude, selection.longitude)) {
                setManualStopValidation(
                        dialogBinding,
                        getString(R.string.manual_stop_location_required_select));
                return;
            }
            int selectedPosition = dialogBinding.spManualStopPosition.getSelectedItemPosition();
            int target = Math.max(0, Math.min(selectedPosition, maxPosition));
            boolean needsPlacementValidation = !isEdit
                    || existing == null
                    || !existing.hasCoordinates
                    || selection.locationChanged
                    || target != editPosition;
            List<CorridorStop> neighbors = new ArrayList<>(currentItems);
            if (isEdit) {
                neighbors.remove(editPosition);
            }
            int insertionIndex = Math.max(0, Math.min(target, neighbors.size()));
            Double previousDistanceKm = insertionIndex > 0
                    ? neighbors.get(insertionIndex - 1).distanceFromOriginKm : null;
            Double nextDistanceKm = insertionIndex < neighbors.size()
                    ? neighbors.get(insertionIndex).distanceFromOriginKm : null;

            double distanceKm;
            long offsetSec;
            String coordinateStatus;
            String source;
            boolean hasCoordinates;
            if (needsPlacementValidation) {
                ManualStopPlacement.Result placement = ManualStopPlacement.evaluate(
                        selection.latitude,
                        selection.longitude,
                        corridor.polylinePoints,
                        corridor.totalDistanceKm,
                        corridor.carBaselineDurationSec,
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
                            message = getString(R.string.manual_stop_location_required_select);
                            break;
                    }
                    setManualStopValidation(dialogBinding, message);
                    return;
                }
                if (placement.orderConflict) {
                    setManualStopValidation(
                            dialogBinding,
                            getString(R.string.manual_stop_error_order_conflict));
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
                        target,
                        Math.max(0.0, distanceKm),
                        Math.max(0L, offsetSec),
                        source,
                        hasCoordinates,
                        coordinateStatus);
                List<CorridorStop> updatedList =
                        new ArrayList<>(stopPreviewAdapter.getEffectiveStops());
                if (editPosition < updatedList.size()) {
                    updatedList.remove(editPosition);
                }
                int insertAt = Math.max(0, Math.min(target, updatedList.size()));
                updatedList.add(insertAt, updated);
                stopPreviewAdapter.submitStops(updatedList);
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
            hideSaveFeedback();
            recalculatePreviewStops();
        });

        dialog.show();
        Window dialogWindow = dialog.getWindow();
        if (dialogWindow != null) {
            dialogWindow.setLayout(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            dialogWindow.setGravity(Gravity.CENTER);
            WindowManager.LayoutParams params = dialogWindow.getAttributes();
            params.width = ViewGroup.LayoutParams.MATCH_PARENT;
            params.height = ViewGroup.LayoutParams.WRAP_CONTENT;
            dialogWindow.setAttributes(params);
        }
    }

    @NonNull
    private static StopType selectedStopType(@NonNull DialogManualStopBinding dialogBinding,
                                             @NonNull StopType[] stopTypes) {
        int position = dialogBinding.spManualStopType.getSelectedItemPosition();
        if (position >= 0 && position < stopTypes.length) {
            return stopTypes[position];
        }
        return StopType.PASSING_STOP;
    }

    private void renderManualStopLocation(@NonNull TextView view,
                                          @NonNull ManualLocationSelection selection) {
        if (!selection.hasSelection) {
            view.setText(R.string.manual_stop_location_none);
        } else {
            String label = selection.label == null || selection.label.trim().isEmpty()
                    ? getString(R.string.corridor_stop_location_selected)
                    : selection.label;
            view.setText(getString(
                    R.string.manual_stop_location_selected_format,
                    label,
                    selection.latitude,
                    selection.longitude));
        }
    }

    private void setManualStopValidation(@NonNull DialogManualStopBinding dialogBinding,
                                         @NonNull String message) {
        dialogBinding.tvManualStopValidation.setVisibility(View.VISIBLE);
        dialogBinding.tvManualStopValidation.setText(message);
    }

    private void clearManualStopValidation(@NonNull DialogManualStopBinding dialogBinding) {
        dialogBinding.tvManualStopValidation.setVisibility(View.GONE);
    }

    private void setManualStopSearchStatus(@NonNull DialogManualStopBinding dialogBinding,
                                           @Nullable String message,
                                           boolean isError) {
        if (message == null || message.trim().isEmpty()) {
            dialogBinding.tvManualStopSearchStatus.setVisibility(View.GONE);
            return;
        }
        dialogBinding.tvManualStopSearchStatus.setVisibility(View.VISIBLE);
        dialogBinding.tvManualStopSearchStatus.setText(message);
        dialogBinding.tvManualStopSearchStatus.setTextColor(ContextCompat.getColor(
                this, isError ? R.color.rt_error_text : R.color.rt_on_surface_variant));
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

    private abstract static class SimpleTextWatcher implements TextWatcher {
        @Override
        public void beforeTextChanged(CharSequence s, int start, int count, int after) {
        }

        @Override
        public void onTextChanged(CharSequence s, int start, int before, int count) {
        }
    }
}
