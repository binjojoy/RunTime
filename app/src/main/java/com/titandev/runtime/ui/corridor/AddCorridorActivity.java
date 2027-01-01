package com.titandev.runtime.ui.corridor;

import android.app.Dialog;
import android.content.Context;
import android.content.Intent;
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
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.DrawableRes;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.lifecycle.ViewModelProvider;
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
import com.titandev.runtime.data.map.OsmMapProvider;
import com.titandev.runtime.data.map.PlaceCandidate;
import com.titandev.runtime.data.seed.SavedRouteSeed;
import com.titandev.runtime.databinding.ActivityAddCorridorBinding;
import com.titandev.runtime.databinding.DialogManualStopBinding;
import com.titandev.runtime.domain.LatLngPoint;
import com.titandev.runtime.domain.ManualStopPlacement;
import com.titandev.runtime.domain.NetworkReachability;
import com.titandev.runtime.domain.OfflineRetryPolicy;
import com.titandev.runtime.domain.Operator;
import com.titandev.runtime.domain.PolylineCodec;
import com.titandev.runtime.domain.RouteStopOrder;
import com.titandev.runtime.domain.ServiceClass;
import com.titandev.runtime.domain.StopCodeRules;
import com.titandev.runtime.domain.StopCoordinatePolicy;
import com.titandev.runtime.domain.StopType;
import com.titandev.runtime.ui.RunTimeTypography;
import com.titandev.runtime.ui.bus.BusFormContract;
import com.titandev.runtime.ui.bus.BusFormHelper;
import com.titandev.runtime.ui.bus.BusFormResult;
import com.titandev.runtime.ui.routes.RouteScheduleFormatter;
import com.titandev.runtime.ui.widget.RunTimeConfirmDialog;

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
    private static final String STATE_DRAFT_JSON = "state_add_corridor_draft_json";
    private static final String STATE_EDIT_ROUTE_ID = "state_add_corridor_edit_route_id";

    private ActivityAddCorridorBinding binding;
    private AppExecutors executors;
    private AppDatabase database;
    private MapProvider mapProvider;
    private Handler mainHandler;

    private PlaceCandidateAdapter autocompleteAdapter;
    private CorridorStopPreviewAdapter stopPreviewAdapter;
    private SavedRouteCatalogueAdapter catalogueAdapter;

    private AddCorridorViewModel viewModel;
    private CorridorEditorState state;
    @Nullable
    private AddCorridorViewModel.Listener editorStateListener;

    private final ActivityResultLauncher<Intent> addBusLauncher =
            registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), result -> {
                if (result.getResultCode() != RESULT_OK) {
                    return;
                }
                BusFormResult busResult = BusFormContract.readResult(result.getData());
                if (busResult != null) {
                    handleBusResult(busResult);
                }
            });

    @Nullable
    private ConnectivityManager connectivityManager;
    @Nullable
    private ConnectivityManager.NetworkCallback networkCallback;
    private boolean networkAvailable = true;

    @Nullable
    private Runnable pendingAutocompleteRunnable;
    @Nullable
    private Runnable saveFinishRunnable;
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

        setupPickersAndPreview();
        setupListeners();

        viewModel = new ViewModelProvider(this).get(AddCorridorViewModel.class);
        state = viewModel.getEditorState();
        editorStateListener = this::handleEditorStateChanged;
        viewModel.setListener(editorStateListener);

        String requestedRouteId = getIntent().getStringExtra(EXTRA_ROUTE_ID);
        if ((requestedRouteId == null || requestedRouteId.trim().isEmpty())
                && savedInstanceState != null) {
            requestedRouteId = savedInstanceState.getString(STATE_EDIT_ROUTE_ID);
        }
        boolean openCatalogue = getIntent().getBooleanExtra(EXTRA_OPEN_CATALOGUE, false);
        boolean retainedFromConfiguration = viewModel.isInitialized();
        if (!retainedFromConfiguration) {
            if (requestedRouteId != null && !requestedRouteId.trim().isEmpty()) {
                state.initEditRoute(requestedRouteId.trim());
                applyModeUi();
                restoreUiFromState();
                loadRouteForEdit(state.editRouteId);
            } else {
                CorridorEditorState restored = savedInstanceState != null
                        ? CorridorEditorState.fromSavedDraftJson(
                        savedInstanceState.getString(STATE_DRAFT_JSON))
                        : null;
                if (restored != null) {
                    viewModel.replaceEditorState(restored);
                    state = restored;
                } else {
                    state.initAddDraft(openCatalogue);
                }
                applyModeUi();
                restoreUiFromState();
                loadSavedRoutes();
                if (restored != null) {
                    checkCommittedDraftSave();
                }
            }
        } else {
            if ((!state.isEditMode || state.isUnsavedEditDraft)
                    && state.savedRouteDocument == null && !state.catalogueLoading) {
                loadSavedRoutes();
            } else if (state.savedRouteDocument != null) {
                syncCatalogueFromState();
            }
            if (state.pendingCatalogueGeometryRestore && state.savedRouteDocument != null) {
                restoreCatalogueGeometryFromState();
            }
            applyModeUi();
            restoreUiFromState();
        }
        if (state.pendingCatalogueGeometryRestore && state.savedRouteDocument != null) {
            restoreCatalogueGeometryFromState();
        }
        renderBannersFromState();
        renderSaveFeedbackFromState();
        showPendingNoticeFromState();
        refreshUi();
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        if (state == null) {
            return;
        }
        if (state.isEditMode && !state.isUnsavedEditDraft) {
            // Durable saved-route edit mode is never serialized as a draft; only the route id
            // is kept so process recreation reloads the route from Room.
            if (state.editRouteId != null && !state.editRouteId.trim().isEmpty()) {
                outState.putString(STATE_EDIT_ROUTE_ID, state.editRouteId.trim());
            }
            return;
        }
        if (binding != null) {
            state.originQuery = rawTextOf(binding.etOriginQuery);
            state.destinationQuery = rawTextOf(binding.etDestQuery);
            state.catalogueSearchQuery = rawTextOf(binding.etCatalogueSearch);
        }
        // Minimal compact draft only: corridor polyline geometry stays in the ViewModel for
        // configuration changes and is never written into the Bundle.
        outState.putString(STATE_DRAFT_JSON, state.toSavedDraftJson());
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
                runOnUiThread(AddCorridorActivity.this::handleNetworkLost);
            }

            @Override
            public void onCapabilitiesChanged(
                    @NonNull Network network,
                    @NonNull NetworkCapabilities networkCapabilities) {
                runOnUiThread(AddCorridorActivity.this::handleNetworkAvailable);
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
            NetworkCapabilities capabilities = active == null
                    ? null : connectivityManager.getNetworkCapabilities(active);
            boolean hasInternet = capabilities != null
                    && capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET);
            boolean hasValidated = capabilities != null
                    && capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED);
            return NetworkReachability.isOnline(
                    active != null,
                    hasInternet,
                    hasValidated,
                    OsmMapProvider.isLocalOsmOverrideConfigured());
        } catch (RuntimeException ignored) {
            return true;
        }
    }

    private void handleNetworkLost() {
        if (binding == null || state == null || isFinishing() || isDestroyed()) {
            return;
        }
        boolean nowOnline = isNetworkCurrentlyOnline();
        if (nowOnline == networkAvailable) {
            return;
        }
        networkAvailable = nowOnline;
        if (!nowOnline) {
            renderBannersFromState();
        }
    }

    private void handleNetworkAvailable() {
        if (binding == null || state == null || isFinishing() || isDestroyed()) {
            return;
        }
        boolean wasOffline = !networkAvailable;
        boolean nowOnline = isNetworkCurrentlyOnline();
        if (!nowOnline) {
            networkAvailable = false;
            if (!wasOffline) {
                renderBannersFromState();
            }
            return;
        }
        networkAvailable = true;
        boolean hasPendingAction = hasPendingRetryAction();
        boolean shouldRetry = OfflineRetryPolicy.shouldAutoRetry(
                state.lastFailureWasOffline, true, state.requestInFlight, hasPendingAction);
        if (!wasOffline && !shouldRetry) {
            return;
        }
        if (shouldRetry) {
            state.lastFailureWasOffline = false;
            showNetworkBanner(
                    R.drawable.ic_sync,
                    R.string.add_corridor_network_retrying_title,
                    R.string.add_corridor_network_retrying_desc,
                    false);
            Snackbar.make(binding.getRoot(), R.string.add_corridor_network_restored,
                    Snackbar.LENGTH_SHORT).show();
            runPendingRetry();
        } else if (wasOffline) {
            // Keep any recovery notice visible after connectivity returns; only hide the
            // transient offline banner when there is nothing left to recover.
            renderBannersFromState();
        }
    }

    private boolean hasPendingRetryAction() {
        if (state.checkingCommittedSave) {
            return false;
        }
        return state.committedSaveUnverified
                || state.retryAction != CorridorEditorState.RetryAction.NONE
                || state.needsRecoveryNotice();
    }

    private void runPendingRetry() {
        if (state.checkingCommittedSave) {
            return;
        }
        if (state.committedSaveUnverified
                || state.retryAction == CorridorEditorState.RetryAction.CHECK_SAVE) {
            checkCommittedDraftSave();
            return;
        }
        if (state.needsRecoveryNotice() && state.fetchedCorridor == null) {
            fetchCorridor();
            return;
        }
        CorridorEditorState.RetryAction action = state.retryAction;
        if (action == CorridorEditorState.RetryAction.FETCH || state.needsRecoveryNotice()) {
            fetchCorridor();
            return;
        }
        if (action == CorridorEditorState.RetryAction.SAVE) {
            if (state.fetchedCorridor == null) {
                fetchCorridor();
            } else {
                saveCorridor();
            }
            return;
        }
        if (action == CorridorEditorState.RetryAction.AUTOCOMPLETE_ORIGIN) {
            String query = textOf(binding.etOriginQuery);
            if (!query.isEmpty()) {
                state.autocompleteForOrigin = true;
                triggerAutocompleteNow(true, query);
            }
            return;
        }
        if (action == CorridorEditorState.RetryAction.AUTOCOMPLETE_DEST) {
            String query = textOf(binding.etDestQuery);
            if (!query.isEmpty()) {
                state.autocompleteForOrigin = false;
                triggerAutocompleteNow(false, query);
            }
        }
    }

    @Override
    protected void onDestroy() {
        if (viewModel != null && editorStateListener != null) {
            viewModel.clearListener(editorStateListener);
        }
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
        state.activeRequests++;
        state.requestInFlight = true;
    }

    private void endRequest() {
        state.activeRequests = Math.max(0, state.activeRequests - 1);
        state.requestInFlight = state.activeRequests > 0;
    }

    private void handleBusResult(@NonNull BusFormResult result) {
        if (result.deleted) {
            state.pendingBus = null;
            state.pendingBusRouteIds = new ArrayList<>();
            viewModel.notifyStateChanged();
            return;
        }
        String name = BusFormHelper.trimToNull(result.displayName);
        if (name == null) {
            return;
        }
        state.pendingBus = new BusEntity(
                name,
                BusFormHelper.trimToNull(result.fleetOrRegNumber),
                result.operator,
                result.serviceClass,
                result.usualDepartureMinuteOfDay,
                BusFormHelper.trimToNull(result.notes));
        state.pendingBusRouteIds = new ArrayList<>(result.routeIds);
        viewModel.notifyStateChanged();
    }

    private void syncStopsStateFromAdapter() {
        if (stopPreviewAdapter == null || state == null) {
            return;
        }
        state.setStops(stopPreviewAdapter.getEffectiveStops());
        if (binding != null && !isFinishing() && !isDestroyed()) {
            refreshUi();
        }
    }

    private void handleEditorStateChanged() {
        if (binding == null || state == null || isFinishing() || isDestroyed()) {
            return;
        }
        if (state.pendingCatalogueGeometryRestore && state.savedRouteDocument != null) {
            restoreCatalogueGeometryFromState();
        }
        applyModeUi();
        restoreUiFromState();
        renderBannersFromState();
        renderSaveFeedbackFromState();
        showPendingNoticeFromState();
        refreshUi();
    }

    private void showPendingNoticeFromState() {
        if (binding == null || state == null || state.pendingNoticeMessage == null) {
            return;
        }
        String message = state.pendingNoticeMessage;
        boolean isLong = state.pendingNoticeLong;
        state.pendingNoticeMessage = null;
        state.pendingNoticeLong = false;
        if (isFinishing() || isDestroyed()) {
            return;
        }
        Snackbar.make(binding.getRoot(), message,
                isLong ? Snackbar.LENGTH_LONG : Snackbar.LENGTH_SHORT).show();
    }

    /**
     * Re-applies retained ViewModel state to freshly inflated views. Called on configuration
     * change and after background work completes on behalf of a recreated Activity.
     */
    private void restoreUiFromState() {
        if (binding == null || state == null) {
            return;
        }
        String expectedOrigin = state.originQuery != null ? state.originQuery : "";
        if (expectedOrigin.isEmpty() && state.selectedOrigin != null) {
            expectedOrigin = state.selectedOrigin.shortName;
        }
        if (!expectedOrigin.equals(rawTextOf(binding.etOriginQuery))) {
            setEndpointQuery(binding.etOriginQuery, expectedOrigin);
        }
        String expectedDest = state.destinationQuery != null ? state.destinationQuery : "";
        if (expectedDest.isEmpty() && state.selectedDestination != null) {
            expectedDest = state.selectedDestination.shortName;
        }
        if (!expectedDest.equals(rawTextOf(binding.etDestQuery))) {
            setEndpointQuery(binding.etDestQuery, expectedDest);
        }
        String catalogueQuery = state.catalogueSearchQuery != null
                ? state.catalogueSearchQuery : "";
        if (!catalogueQuery.equals(rawTextOf(binding.etCatalogueSearch))) {
            binding.etCatalogueSearch.setText(catalogueQuery);
            binding.etCatalogueSearch.setSelection(catalogueQuery.length());
        }
        if (state.savedRouteDocument != null) {
            syncCatalogueFromState();
        }
        if (stopPreviewAdapter != null && !stopsMatch(state.stops)) {
            stopPreviewAdapter.submitStops(new ArrayList<>(state.stops));
        }
        if (stopPreviewAdapter != null) {
            boolean editable = !state.isLoadingRoute && !state.routeInUse
                    && state.fetchedCorridor != null;
            stopPreviewAdapter.setActionsEnabled(editable);
        }
        renderAutocompleteUiFromState();
    }

    private boolean stopsMatch(@NonNull List<CorridorStop> expected) {
        if (stopPreviewAdapter == null) {
            return expected.isEmpty();
        }
        List<CorridorStop> current = stopPreviewAdapter.getEffectiveStops();
        if (current.size() != expected.size()) {
            return false;
        }
        for (int i = 0; i < current.size(); i++) {
            CorridorStop a = current.get(i);
            CorridorStop b = expected.get(i);
            if (a == b) {
                continue;
            }
            if (!equalsNullable(a.stopId, b.stopId)
                    || !equalsNullable(a.stopName, b.stopName)
                    || !equalsNullable(a.stopCode, b.stopCode)
                    || a.stopType != b.stopType
                    || a.isFareStage != b.isFareStage
                    || Double.compare(a.latitude, b.latitude) != 0
                    || Double.compare(a.longitude, b.longitude) != 0
                    || a.hasCoordinates != b.hasCoordinates
                    || !equalsNullable(a.coordinateStatus, b.coordinateStatus)
                    || a.sequenceOrder != b.sequenceOrder
                    || Double.compare(a.distanceFromOriginKm, b.distanceFromOriginKm) != 0
                    || a.mapBaselineOffsetSec != b.mapBaselineOffsetSec
                    || !equalsNullable(a.source, b.source)) {
                return false;
            }
        }
        return true;
    }

    private static boolean equalsNullable(@Nullable String first, @Nullable String second) {
        return first == null ? second == null : first.equals(second);
    }

    private void setupPickersAndPreview() {
        autocompleteAdapter = new PlaceCandidateAdapter(this::handleAutocompleteSelected);
        binding.rvAutocompleteResults.setLayoutManager(new LinearLayoutManager(this));
        binding.rvAutocompleteResults.setAdapter(autocompleteAdapter);

        stopPreviewAdapter = new CorridorStopPreviewAdapter();
        stopPreviewAdapter.setOnStopsChangedListener(this::syncStopsStateFromAdapter);
        stopPreviewAdapter.setOnStopActionListener(new CorridorStopPreviewAdapter.OnStopActionListener() {
            @Override
            public void onEditStop(int position) {
                if (!state.routeInUse) {
                    showManualStopDialog(position);
                }
            }

            @Override
            public void onMoveStop(int fromPosition, int toPosition) {
                if (state.routeInUse) {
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
        binding.btnCatalogueViewAll.setOnClickListener(v -> setCatalogueOpen(!state.catalogueOpen));
        binding.etCatalogueSearch.setOnFocusChangeListener((v, hasFocus) -> {
            if (hasFocus && !state.isEditMode && !state.catalogueOpen) {
                setCatalogueOpen(true);
            }
        });
        binding.etCatalogueSearch.setOnClickListener(v -> {
            if (!state.isEditMode && !state.catalogueOpen) {
                setCatalogueOpen(true);
            }
        });
        binding.etCatalogueSearch.addTextChangedListener(new SimpleTextWatcher() {
            @Override
            public void afterTextChanged(Editable s) {
                String query = s == null ? "" : s.toString();
                state.catalogueSearchQuery = query;
                if (catalogueAdapter == null) {
                    return;
                }
                catalogueAdapter.setQuery(query);
                if (!state.isEditMode && !state.catalogueOpen && !query.trim().isEmpty()) {
                    state.catalogueOpen = true;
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
            runPendingRetry();
        });
    }

    private void attachEndpointWatcher(@NonNull EditText editText, boolean forOrigin) {
        editText.addTextChangedListener(new SimpleTextWatcher() {
            @Override
            public void afterTextChanged(Editable s) {
                if (suppressEndpointWatcher) {
                    return;
                }
                if (state.isEditMode || state.routeInUse || state.historyLocked) {
                    updateEndpointClearButtons();
                    return;
                }
                String raw = s == null ? "" : s.toString();
                String text = raw.trim();
                if (forOrigin) {
                    state.originQuery = raw;
                } else {
                    state.destinationQuery = raw;
                }
                PlaceCandidate current = forOrigin ? state.selectedOrigin : state.selectedDestination;
                if (current != null && !text.equals(current.shortName)) {
                    if (forOrigin) {
                        state.selectedOrigin = null;
                    } else {
                        state.selectedDestination = null;
                    }
                    invalidateInFlightFetch();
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
        if (binding != null && editText == binding.etOriginQuery) {
            state.originQuery = safeText;
        } else if (binding != null && editText == binding.etDestQuery) {
            state.destinationQuery = safeText;
        }
    }

    @NonNull
    private String textOf(@NonNull EditText editText) {
        return editText.getText() == null ? "" : editText.getText().toString().trim();
    }

    @NonNull
    private String rawTextOf(@NonNull EditText editText) {
        return editText.getText() == null ? "" : editText.getText().toString();
    }

    private void updateEndpointClearButtons() {
        if (binding == null) {
            return;
        }
        boolean showOrigin = !state.isEditMode && !textOf(binding.etOriginQuery).isEmpty();
        boolean showDest = !state.isEditMode && !textOf(binding.etDestQuery).isEmpty();
        binding.btnClearOrigin.setVisibility(showOrigin ? View.VISIBLE : View.GONE);
        binding.btnClearDest.setVisibility(showDest ? View.VISIBLE : View.GONE);
    }

    private void clearEndpoint(boolean origin) {
        if (state.isEditMode || state.routeInUse || state.historyLocked) {
            return;
        }
        cancelPendingAutocomplete();
        hideAutocomplete();
        if (origin) {
            state.selectedOrigin = null;
            setEndpointQuery(binding.etOriginQuery, "");
        } else {
            state.selectedDestination = null;
            setEndpointQuery(binding.etDestQuery, "");
        }
        invalidateInFlightFetch();
        refreshUi();
    }

    /**
     * Cancels the editor's interest in an in-flight fetch after the endpoint selection changed.
     * The network request may still complete, but its stale result is ignored and the user can
     * request a fresh route without being stuck in a fetching state.
     */
    private void invalidateInFlightFetch() {
        if (state == null || !state.isFetching) {
            return;
        }
        state.fetchGeneration++;
        state.isFetching = false;
        state.retryAction = CorridorEditorState.RetryAction.NONE;
        state.lastFailureWasOffline = false;
        state.lastMapFailureStatus = null;
        state.lastFetchNoRoute = false;
        state.lastFetchNoStops = false;
    }

    private void handleAutocompleteSelected(@NonNull PlaceCandidate candidate) {
        if (state.isEditMode || state.routeInUse || state.historyLocked) {
            return;
        }
        boolean forOrigin = state.autocompleteForOrigin;
        cancelPendingAutocomplete();
        hideAutocomplete();
        invalidateInFlightFetch();
        if (forOrigin) {
            state.selectedOrigin = candidate;
            setEndpointQuery(binding.etOriginQuery, candidate.shortName);
        } else {
            state.selectedDestination = candidate;
            setEndpointQuery(binding.etDestQuery, candidate.shortName);
        }
        state.lastFetchNoRoute = false;
        refreshUi();
    }

    private void scheduleAutocomplete(boolean forOrigin, @NonNull String query) {
        cancelPendingAutocomplete();
        if (state.isEditMode || state.routeInUse || state.historyLocked || query.isEmpty()) {
            return;
        }
        if (!binding.etOriginQuery.hasFocus() && !binding.etDestQuery.hasFocus()) {
            return;
        }
        final int generation = state.autocompleteGeneration;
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
        if (state.isEditMode || state.routeInUse || state.historyLocked || query.isEmpty()) {
            return;
        }
        performEndpointSearch(forOrigin, query, state.autocompleteGeneration);
    }

    private void cancelPendingAutocomplete() {
        if (pendingAutocompleteRunnable != null && mainHandler != null) {
            mainHandler.removeCallbacks(pendingAutocompleteRunnable);
            pendingAutocompleteRunnable = null;
        }
        state.autocompleteGeneration++;
    }

    private void hideAutocomplete() {
        state.autocompleteVisible = false;
        state.autocompleteIsError = false;
        state.autocompleteInFlight = false;
        state.autocompleteStatus = null;
        state.autocompleteResults = new ArrayList<>();
        renderAutocompleteUiFromState();
    }

    private void showAutocompleteStatus(@NonNull String message, boolean isError) {
        state.autocompleteVisible = true;
        state.autocompleteStatus = message;
        state.autocompleteIsError = isError;
        renderAutocompleteUiFromState();
    }

    private void renderAutocompleteUiFromState() {
        if (binding == null) {
            return;
        }
        if (!state.autocompleteVisible) {
            binding.autocompleteCard.setVisibility(View.GONE);
            binding.rvAutocompleteResults.setVisibility(View.GONE);
            if (autocompleteAdapter != null) {
                autocompleteAdapter.submitList(Collections.emptyList());
            }
            return;
        }
        binding.autocompleteCard.setVisibility(View.VISIBLE);
        if (state.autocompleteStatus != null && !state.autocompleteStatus.isEmpty()) {
            binding.tvAutocompleteStatus.setVisibility(View.VISIBLE);
            binding.tvAutocompleteStatus.setText(state.autocompleteStatus);
            binding.tvAutocompleteStatus.setTextColor(ContextCompat.getColor(
                    this, state.autocompleteIsError ? R.color.rt_error_text
                            : R.color.rt_on_surface_variant));
        } else {
            binding.tvAutocompleteStatus.setVisibility(View.GONE);
        }
        if (autocompleteAdapter != null) {
            autocompleteAdapter.submitList(state.autocompleteResults);
        }
        boolean showResults = !state.autocompleteInFlight && !state.autocompleteResults.isEmpty();
        binding.rvAutocompleteResults.setVisibility(showResults ? View.VISIBLE : View.GONE);
    }

    private void performEndpointSearch(boolean forOrigin, @NonNull String query, int generation) {
        if (state.isEditMode || state.routeInUse || state.historyLocked || query.isEmpty()) {
            return;
        }
        state.autocompleteForOrigin = forOrigin;
        state.autocompleteInFlight = true;
        state.autocompleteVisible = true;
        state.autocompleteIsError = false;
        state.autocompleteStatus = getApplicationContext().getString(
                R.string.add_corridor_searching);
        state.autocompleteResults = new ArrayList<>();
        state.retryAction = forOrigin
                ? CorridorEditorState.RetryAction.AUTOCOMPLETE_ORIGIN
                : CorridorEditorState.RetryAction.AUTOCOMPLETE_DEST;
        renderAutocompleteUiFromState();

        beginRequest();
        executors.networkIO().execute(() -> {
            MapResult<List<PlaceCandidate>> result = mapProvider.searchPlaces(query, null, null);
            executors.mainThread().execute(() -> {
                endRequest();
                if (generation != state.autocompleteGeneration || state.isEditMode
                        || state.routeInUse || state.historyLocked) {
                    viewModel.notifyStateChanged();
                    return;
                }
                state.autocompleteInFlight = false;
                if (result.isSuccess() && result.data != null) {
                    state.lastFailureWasOffline = false;
                    state.lastMapFailureStatus = null;
                    if (state.retryAction == CorridorEditorState.RetryAction.AUTOCOMPLETE_ORIGIN
                            || state.retryAction
                            == CorridorEditorState.RetryAction.AUTOCOMPLETE_DEST) {
                        state.retryAction = CorridorEditorState.RetryAction.NONE;
                    }
                    state.autocompleteVisible = true;
                    if (result.data.isEmpty()) {
                        state.autocompleteResults = new ArrayList<>();
                        state.autocompleteStatus = getApplicationContext().getString(
                                R.string.add_corridor_autocomplete_no_results, query);
                        state.autocompleteIsError = true;
                    } else {
                        state.autocompleteResults = new ArrayList<>(result.data);
                        state.autocompleteStatus = getApplicationContext().getString(
                                R.string.add_corridor_autocomplete_matches);
                        state.autocompleteIsError = false;
                    }
                } else if (result.status == MapResult.Status.INVALID_INPUT) {
                    state.autocompleteResults = new ArrayList<>();
                    state.autocompleteStatus =
                            describeMapFailure(result.status, result.errorMessage);
                    state.autocompleteIsError = true;
                } else {
                    state.lastFailureWasOffline = OfflineRetryPolicy.isOfflineStatus(
                            result.status == MapResult.Status.NETWORK_OFFLINE);
                    state.retryAction = forOrigin
                            ? CorridorEditorState.RetryAction.AUTOCOMPLETE_ORIGIN
                            : CorridorEditorState.RetryAction.AUTOCOMPLETE_DEST;
                    state.lastMapFailureStatus = result.status.name();
                    state.autocompleteResults = new ArrayList<>();
                    state.autocompleteStatus =
                            describeMapFailure(result.status, result.errorMessage);
                    state.autocompleteIsError = true;
                }
                viewModel.notifyStateChanged();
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
        if (state.isEditMode || state.routeInUse || state.historyLocked) {
            return;
        }
        cancelPendingAutocomplete();
        hideAutocomplete();
        invalidateInFlightFetch();
        String originText = textOf(binding.etOriginQuery);
        String destText = textOf(binding.etDestQuery);
        PlaceCandidate previousOrigin = state.selectedOrigin;
        state.selectedOrigin = state.selectedDestination;
        state.selectedDestination = previousOrigin;
        setEndpointQuery(binding.etOriginQuery, destText);
        setEndpointQuery(binding.etDestQuery, originText);
        if (state.fetchedCorridor != null) {
            reverseCorridorAndStops();
        }
        state.lastFetchNoRoute = false;
        refreshUi();
    }

    private void reverseCorridorAndStops() {
        FetchedCorridor corridor = state.fetchedCorridor;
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
        state.fetchedCorridor = reversed;
        state.setCorridorEndpoints(newOrigin, newDestination);
        state.hasFetchedCorridor = true;
        state.geometryNeedsRefresh = false;
        state.selectedOrigin = newOrigin;
        state.selectedDestination = newDestination;
        setEndpointQuery(binding.etOriginQuery, newOrigin.shortName);
        setEndpointQuery(binding.etDestQuery, newDestination.shortName);
        stopPreviewAdapter.submitStops(reversedStops);
        stopPreviewAdapter.recalculateStops(
                reversed.polylinePoints,
                reversed.totalDistanceKm,
                reversed.carBaselineDurationSec);
        if (reversed.orderedStops.size() == 0) {
            state.lastFetchNoStops = true;
        }
    }

    private void applyModeUi() {
        if (binding == null) {
            return;
        }
        binding.topBar.tvHeaderTitle.setText(
                state.isEditMode ? R.string.edit_corridor_title : R.string.add_corridor_title);
        binding.editRouteHeaderCard.setVisibility(state.isEditMode ? View.VISIBLE : View.GONE);
        binding.catalogueSection.setVisibility(state.isEditMode ? View.GONE : View.VISIBLE);
        binding.setupEndpointsSection.setVisibility(state.isEditMode ? View.GONE : View.VISIBLE);
        if (state.isEditMode) {
            if (state.isLoadingRoute) {
                binding.tvEditRouteTitle.setText(R.string.edit_corridor_loading);
            } else if (state.editLoadFailed) {
                binding.tvEditRouteTitle.setText(R.string.edit_corridor_load_failed_title);
            } else {
                binding.tvEditRouteTitle.setText(routeTitleText());
            }
            binding.tvEditRouteDesc.setText(R.string.add_corridor_edit_header_desc);
            hideAutocomplete();
        }
        if (stopPreviewAdapter != null) {
            stopPreviewAdapter.setActionsEnabled(
                    !state.isLoadingRoute && !state.routeInUse && state.fetchedCorridor != null);
        }
        refreshUi();
    }

    @NonNull
    private String routeTitleText() {
        if (state.fetchedCorridor != null) {
            return state.fetchedCorridor.origin.shortName + " \u2192 "
                    + state.fetchedCorridor.destination.shortName;
        }
        if (state.editingRoute != null && state.editingRoute.routeName != null
                && !state.editingRoute.routeName.trim().isEmpty()) {
            return state.editingRoute.routeName.trim();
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
        if (!state.isEditMode) {
            updateCatalogueOpenUi();
        }
    }

    private void updateLockBanners() {
        binding.inUseBanner.setVisibility(state.routeInUse ? View.VISIBLE : View.GONE);
        binding.historyBanner.setVisibility(
                state.historyLocked && !state.routeInUse ? View.VISIBLE : View.GONE);
    }

    private void updateEndpointControls() {
        boolean lockEndpoints = state.isEditMode || state.routeInUse || state.historyLocked;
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
        boolean showEndpointError = !state.isEditMode
                && (state.selectedOrigin == null || state.selectedDestination == null);
        binding.tvEndpointError.setVisibility(showEndpointError ? View.VISIBLE : View.GONE);
        binding.tvEndpointError.setText(R.string.add_corridor_endpoints_required);
    }

    private void updateAttachedBus() {
        if (state.pendingBus != null) {
            binding.tvAttachedBusHeading.setText(state.pendingBus.displayName);
            String operatorLabel = RouteScheduleFormatter.operatorLabel(this, state.pendingBus.operator);
            String serviceLabel = RouteScheduleFormatter.serviceClassLabel(state.pendingBus.serviceClass);
            String desc;
            if (state.pendingBus.usualDepartureMinuteOfDay != null) {
                String departure = getString(
                        R.string.routes_evidence_usual_departure,
                        RouteScheduleFormatter.formatDeparture12Hour(
                                state.pendingBus.usualDepartureMinuteOfDay));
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
        boolean busEnabled = !state.routeInUse;
        binding.btnAddBus.setEnabled(busEnabled);
        binding.btnAddBus.setAlpha(busEnabled ? 1f : 0.4f);
    }

    private void updateFetchButtonState() {
        boolean canFetch = !state.isEditMode && !state.routeInUse && !state.isFetching
                && !state.isLoadingRoute && !state.checkingCommittedSave
                && state.selectedOrigin != null && state.selectedDestination != null;
        binding.btnFetchCorridor.setEnabled(canFetch);
        binding.btnFetchCorridor.setAlpha(canFetch ? 1f : 0.4f);
        binding.ivFetchIcon.setImageResource(
                state.isFetching ? R.drawable.ic_sync : R.drawable.ic_route);
        binding.tvFetchLabel.setText(state.isFetching
                ? R.string.add_corridor_fetching_label
                : R.string.add_corridor_fetch_button);
    }

    private void updateStopsDisplay() {
        int count = stopPreviewAdapter == null ? 0 : stopPreviewAdapter.getItemCount();
        boolean empty = count == 0;
        binding.rvStopsPreview.setVisibility(empty ? View.GONE : View.VISIBLE);
        binding.emptyStopsState.setVisibility(empty ? View.VISIBLE : View.GONE);
        if (empty) {
            binding.tvEmptyStopsDesc.setText(state.lastFetchNoStops
                    ? R.string.add_corridor_empty_stops_no_stops_desc
                    : R.string.add_corridor_empty_stops_desc);
        }
    }

    private void updateGeometrySummary() {
        if (state.lastFetchNoRoute) {
            binding.tvGeometrySummary.setVisibility(View.VISIBLE);
            binding.tvGeometrySummary.setText(R.string.add_corridor_no_driving_route);
            return;
        }
        int count = stopPreviewAdapter == null ? 0 : stopPreviewAdapter.getItemCount();
        FetchedCorridor corridor = state.fetchedCorridor;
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
        boolean enabled = !state.routeInUse && !state.isLoadingRoute && state.fetchedCorridor != null;
        binding.btnAddManualStop.setEnabled(enabled);
        binding.btnAddManualStop.setAlpha(enabled ? 1f : 0.4f);
    }

    private void updateSaveButtonState() {
        if (binding == null) {
            return;
        }
        if (state.isSaving) {
            binding.btnSaveCorridor.setText(state.isEditMode
                    ? R.string.add_corridor_saving_changes
                    : R.string.add_corridor_saving_route);
        } else {
            binding.btnSaveCorridor.setText(state.isEditMode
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
        boolean canSave = !state.isSaving && !state.saveSucceeded && !state.isFetching
                && !state.isLoadingRoute && !state.routeInUse && !state.checkingCommittedSave
                && !state.committedSaveUnverified && !state.saveRecoveryPending
                && state.fetchedCorridor != null && !hasBlocking;
        binding.btnSaveCorridor.setEnabled(canSave);
        binding.btnSaveCorridor.setAlpha(canSave ? 1f : 0.4f);
    }

    @NonNull
    private List<ValidationIssue> collectValidationIssues() {
        List<ValidationIssue> issues = new ArrayList<>();
        if (state.routeInUse) {
            issues.add(new ValidationIssue(
                    R.string.add_corridor_validation_route_locked_title,
                    R.string.add_corridor_validation_route_locked_desc,
                    true));
        }
        if (!state.isEditMode && (state.selectedOrigin == null || state.selectedDestination == null)) {
            issues.add(new ValidationIssue(
                    R.string.add_corridor_validation_missing_endpoints_title,
                    R.string.add_corridor_validation_missing_endpoints_desc,
                    true));
        }
        if (state.lastFetchNoRoute) {
            issues.add(new ValidationIssue(
                    R.string.add_corridor_validation_no_route_title,
                    R.string.add_corridor_validation_no_route_desc,
                    true));
        }
        List<CorridorStop> stops = stopPreviewAdapter == null
                ? Collections.emptyList()
                : stopPreviewAdapter.getEffectiveStops();
        boolean hasStopsContext = state.fetchedCorridor != null || !stops.isEmpty();
        if (state.lastFetchNoStops
                || (state.fetchedCorridor != null && stops.isEmpty() && !state.lastFetchNoRoute)) {
            issues.add(new ValidationIssue(
                    R.string.add_corridor_validation_no_stops_title,
                    R.string.add_corridor_validation_no_stops_desc,
                    true));
        } else if (hasStopsContext && stops.size() < 2 && !state.lastFetchNoRoute) {
            issues.add(new ValidationIssue(
                    R.string.add_corridor_validation_fewer_stops_title,
                    R.string.add_corridor_validation_fewer_stops_desc,
                    true));
        }
        if (stops.size() >= 2) {
            CorridorStop first = stops.get(0);
            CorridorStop last = stops.get(stops.size() - 1);
            // Unresolved or conflicting endpoints cannot be saved; unresolved intermediate stops
            // remain allowed and are preserved as explicitly unresolved rows.
            if (!isEndpointUsable(first) || !isEndpointUsable(last)) {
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
            boolean approximatePins = false;
            for (CorridorStop stop : stops) {
                String id = stop.stopId == null ? "" : stop.stopId.trim();
                if (id.isEmpty() || !stopIds.add(id)) {
                    duplicateIds = true;
                }
                if (stop.stopName == null || stop.stopName.trim().isEmpty()) {
                    missingName = true;
                }
                String status = StopCoordinatePolicy.normalizeStatus(
                        stop.hasCoordinates,
                        stop.latitude,
                        stop.longitude,
                        stop.coordinateStatus);
                if (StopCoordinatePolicy.STATUS_INVALID.equals(status)) {
                    invalidCoordinates = true;
                }
                StopCoordinatePolicy.Quality quality = StopCoordinatePolicy.classify(
                        stop.hasCoordinates,
                        stop.latitude,
                        stop.longitude,
                        stop.coordinateStatus);
                if (quality == StopCoordinatePolicy.Quality.CONFLICT
                        || "candidate_match".equals(status)
                        || "multiple_platform_candidate".equals(status)) {
                    needsConfirmation = true;
                } else if (quality == StopCoordinatePolicy.Quality.APPROXIMATE) {
                    approximatePins = true;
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
            if (approximatePins) {
                issues.add(new ValidationIssue(
                        R.string.add_corridor_validation_approximate_title,
                        R.string.add_corridor_validation_approximate_desc,
                        false));
            }
        }
        if (state.fetchedCorridor != null && !state.lastFetchNoRoute) {
            boolean geometryMissing = state.fetchedCorridor.polylineEncoded == null
                    || state.fetchedCorridor.polylineEncoded.trim().isEmpty()
                    || state.fetchedCorridor.polylinePoints == null
                    || state.fetchedCorridor.polylinePoints.size() < 2;
            if (geometryMissing) {
                issues.add(new ValidationIssue(
                        R.string.add_corridor_validation_geometry_missing_title,
                        R.string.add_corridor_saved_route_missing_geometry,
                        true));
            }
        }
        return issues;
    }

    private static boolean isEndpointUsable(@Nullable CorridorStop stop) {
        if (stop == null) {
            return false;
        }
        return StopCoordinatePolicy.isUsableAnchor(
                stop.hasCoordinates,
                stop.latitude,
                stop.longitude,
                stop.coordinateStatus)
                && !StopCoordinatePolicy.isConflict(
                stop.hasCoordinates,
                stop.latitude,
                stop.longitude,
                stop.coordinateStatus);
    }

    private static boolean isOutOfOrder(@NonNull List<CorridorStop> stops) {
        for (int index = 1; index < stops.size(); index++) {
            CorridorStop previous = stops.get(index - 1);
            CorridorStop current = stops.get(index);
            if (StopCoordinatePolicy.isUsableAnchor(
                    previous.hasCoordinates,
                    previous.latitude,
                    previous.longitude,
                    previous.coordinateStatus)
                    && StopCoordinatePolicy.isUsableAnchor(
                    current.hasCoordinates,
                    current.latitude,
                    current.longitude,
                    current.coordinateStatus)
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
        if (state.routeInUse || display == null) {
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
        if (binding == null || state.isEditMode) {
            return;
        }
        binding.btnCatalogueViewAll.setText(state.catalogueOpen
                ? R.string.add_corridor_catalogue_hide
                : R.string.add_corridor_catalogue_view_all);
        binding.btnCatalogueViewAll.setContentDescription(
                getString(R.string.add_corridor_catalogue_toggle_cd));
        boolean showContent = state.catalogueOpen;
        if (state.catalogueLoading) {
            binding.rvCatalogue.setVisibility(View.GONE);
            if (showContent) {
                binding.tvCatalogueEmpty.setVisibility(View.VISIBLE);
                binding.tvCatalogueEmpty.setText(R.string.add_corridor_catalogue_loading);
            } else {
                binding.tvCatalogueEmpty.setVisibility(View.GONE);
            }
            return;
        }
        if (state.catalogueLoadFailed) {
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
        if (state.isEditMode) {
            return;
        }
        state.catalogueOpen = open;
        if (open && state.catalogueLoadFailed && !state.catalogueLoading) {
            loadSavedRoutes();
            return;
        }
        updateCatalogueOpenUi();
    }

    private void loadSavedRoutes() {
        if (state.catalogueLoading) {
            return;
        }
        state.catalogueLoading = true;
        state.catalogueLoadFailed = false;
        if (binding != null) {
            updateCatalogueOpenUi();
        }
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
                state.catalogueLoading = false;
                if (loadFailure != null || loadedDocument == null) {
                    Log.e(TAG, "Failed to load offline saved routes", loadFailure);
                    state.catalogueLoadFailed = true;
                    state.savedRouteDocument = null;
                    if (state.pendingCatalogueGeometryRestore) {
                        state.pendingCatalogueGeometryRestore = false;
                        state.geometryNeedsRefresh = true;
                        state.retryAction = CorridorEditorState.RetryAction.FETCH;
                    }
                } else {
                    state.savedRouteDocument = loadedDocument;
                    state.catalogueLoadFailed = false;
                }
                viewModel.notifyStateChanged();
            });
        });
    }

    private void syncCatalogueFromState() {
        if (binding == null || catalogueAdapter == null) {
            return;
        }
        SavedRouteSeed.Document document = state.savedRouteDocument;
        List<SavedRouteSeed.Route> routes = document != null && document.routes != null
                ? document.routes : Collections.emptyList();
        catalogueAdapter.submitRoutes(routes);
        catalogueAdapter.setQuery(state.catalogueSearchQuery);
        catalogueAdapter.setLoadedRouteId(state.selectedCatalogueRouteId);
        updateCatalogueOpenUi();
    }

    /**
     * Rebuilds catalogue geometry from the packaged offline asset after process recreation while
     * preserving every user-authored stop edit and the selected order.
     */
    private static boolean samePlace(@NonNull PlaceCandidate first,
                                    @NonNull PlaceCandidate second) {
        if (!first.placeId.trim().isEmpty() && !second.placeId.trim().isEmpty()) {
            return first.placeId.equals(second.placeId);
        }
        return first.shortName.equals(second.shortName);
    }

    @NonNull
    private static FetchedCorridor reverseFetchedCorridor(@NonNull FetchedCorridor corridor) {
        List<LatLngPoint> reversedPoints = new ArrayList<>(corridor.polylinePoints);
        Collections.reverse(reversedPoints);
        List<CorridorStop> reversedStops = new ArrayList<>(corridor.orderedStops);
        Collections.reverse(reversedStops);
        return new FetchedCorridor(
                corridor.destination,
                corridor.origin,
                PolylineCodec.encode(reversedPoints),
                reversedPoints,
                corridor.totalDistanceKm,
                corridor.carBaselineDurationSec,
                reversedStops,
                corridor.attribution,
                corridor.stopEnrichmentWarning);
    }

    private void restoreCatalogueGeometryFromState() {
        if (!state.pendingCatalogueGeometryRestore) {
            return;
        }
        SavedRouteSeed.Document document = state.savedRouteDocument;
        SavedRouteSeed.Route match = null;
        if (document != null && document.routes != null && state.selectedCatalogueRouteId != null) {
            for (SavedRouteSeed.Route route : document.routes) {
                if (route != null && state.selectedCatalogueRouteId.equals(route.routeId)) {
                    match = route;
                    break;
                }
            }
        }
        if (match == null) {
            state.pendingCatalogueGeometryRestore = false;
            state.geometryNeedsRefresh = true;
            state.retryAction = CorridorEditorState.RetryAction.FETCH;
            return;
        }
        FetchedCorridor corridor;
        try {
            String attribution = document.attribution;
            corridor = match.toEditableCorridor(attribution);
        } catch (IllegalStateException | IllegalArgumentException exception) {
            Log.w(TAG, "Failed to restore catalogue corridor geometry", exception);
            state.pendingCatalogueGeometryRestore = false;
            state.geometryNeedsRefresh = true;
            state.retryAction = CorridorEditorState.RetryAction.FETCH;
            return;
        }
        boolean swapped = state.selectedOrigin != null && state.selectedDestination != null
                && samePlace(state.selectedOrigin, corridor.destination)
                && samePlace(state.selectedDestination, corridor.origin)
                && !(samePlace(state.selectedOrigin, corridor.origin)
                && samePlace(state.selectedDestination, corridor.destination));
        if (swapped) {
            corridor = reverseFetchedCorridor(corridor);
        }
        boolean hadOrigin = state.selectedOrigin != null;
        boolean hadDestination = state.selectedDestination != null;
        state.applyRecoveredGeometry(corridor);
        // Catalogue geometry can be rebuilt offline, but a deliberately cleared endpoint
        // choice must not be resurrected just because the geometry is available.
        if (!hadOrigin) {
            state.selectedOrigin = null;
        }
        if (!hadDestination) {
            state.selectedDestination = null;
        }
        state.corridorSource = CorridorEditorState.CorridorSource.CATALOGUE;
        if (state.retryAction == CorridorEditorState.RetryAction.FETCH) {
            state.retryAction = CorridorEditorState.RetryAction.NONE;
        }
        if (state.stops.isEmpty()) {
            state.setStops(corridor.orderedStops);
        }
        state.lastFetchNoStops = state.stops.isEmpty();
        if (hadOrigin && state.originQuery.trim().isEmpty() && state.selectedOrigin != null) {
            state.originQuery = state.selectedOrigin.shortName;
        }
        if (hadDestination && state.destinationQuery.trim().isEmpty()
                && state.selectedDestination != null) {
            state.destinationQuery = state.selectedDestination.shortName;
        }
    }

    /**
     * Verifies a restored draft's stable route id against Room before allowing another save.
     * If the previous save committed before the process stopped, the editor shows success and
     * never writes the route or attached bus a second time.
     */
    private void checkCommittedDraftSave() {
        if (state == null) {
            return;
        }
        if (state.saveSucceeded) {
            state.checkingCommittedSave = false;
            return;
        }
        if (state.isEditMode && !state.isUnsavedEditDraft) {
            state.checkingCommittedSave = false;
            return;
        }
        String identity = state.editRouteId != null ? state.editRouteId : state.draftRouteId;
        if (identity == null || identity.trim().isEmpty()) {
            state.checkingCommittedSave = false;
            return;
        }
        if (state.committedSaveCheckRunning) {
            return;
        }
        state.committedSaveCheckRunning = true;
        state.checkingCommittedSave = true;
        state.committedSaveUnverified = false;
        final String routeId = identity.trim();
        if (binding != null && !isDestroyed()) {
            renderBannersFromState();
            refreshUi();
        }
        executors.diskIO().execute(() -> {
            RouteEntity loadedRoute = null;
            int stopCount = 0;
            Exception failure = null;
            try {
                loadedRoute = database.routeDao().getRouteByIdSync(routeId);
                if (loadedRoute != null) {
                    List<RouteStopEntity> routeStops =
                            database.routeDao().getRouteStopsSync(routeId);
                    stopCount = routeStops == null ? 0 : routeStops.size();
                }
            } catch (Exception exception) {
                failure = exception;
            }
            final RouteEntity foundRoute = loadedRoute;
            final int foundStopCount = stopCount;
            final Exception queryFailure = failure;
            executors.mainThread().execute(() -> {
                state.committedSaveCheckRunning = false;
                state.checkingCommittedSave = false;
                if (queryFailure != null) {
                    Log.e(TAG, "Failed to verify restored draft save state", queryFailure);
                    state.committedSaveUnverified = true;
                    state.retryAction = CorridorEditorState.RetryAction.CHECK_SAVE;
                    if (state.saveRecoveryPending) {
                        state.saveFailed = true;
                        state.saveFailedConflict = false;
                        state.saveFailedInUse = false;
                        state.saveErrorMessage = getApplicationContext().getString(
                                R.string.add_corridor_recovery_check_failed_desc);
                    }
                } else if (foundRoute != null) {
                    state.isSaving = false;
                    state.saveSucceeded = true;
                    state.saveResultDegraded = state.savedWithDegradedGeometry;
                    String label = "";
                    if (state.selectedOrigin != null && state.selectedDestination != null) {
                        label = state.selectedOrigin.shortName + " \u2192 "
                                + state.selectedDestination.shortName;
                    }
                    if (label.replace("\u2192", "").trim().isEmpty()) {
                        label = foundRoute.routeName != null ? foundRoute.routeName : "";
                    }
                    state.saveSuccessLabel = label;
                    state.saveSuccessStopCount = foundStopCount > 0
                            ? foundStopCount : state.stops.size();
                    state.saveFailed = false;
                    state.saveFailedConflict = false;
                    state.saveFailedInUse = false;
                    state.saveErrorMessage = null;
                    state.saveRecoveryPending = false;
                    state.retryAction = CorridorEditorState.RetryAction.NONE;
                    state.lastMapFailureStatus = null;
                    state.lastFailureWasOffline = false;
                    state.geometryNeedsRefresh = false;
                    state.fetchInterrupted = false;
                    state.pendingCatalogueGeometryRestore = false;
                } else {
                    if (state.saveRecoveryPending) {
                        state.saveFailed = true;
                        state.saveFailedConflict = false;
                        state.saveFailedInUse = false;
                        state.saveErrorMessage = getApplicationContext().getString(
                                R.string.add_corridor_save_recovery_not_saved);
                        boolean geometryReady = !state.needsRecoveryNotice()
                                && (state.fetchedCorridor != null
                                || state.pendingCatalogueGeometryRestore);
                        state.retryAction = geometryReady
                                ? CorridorEditorState.RetryAction.SAVE
                                : CorridorEditorState.RetryAction.FETCH;
                        state.saveRecoveryPending = false;
                    } else if (state.retryAction
                            == CorridorEditorState.RetryAction.CHECK_SAVE) {
                        state.retryAction = state.needsRecoveryNotice()
                                ? CorridorEditorState.RetryAction.FETCH
                                : CorridorEditorState.RetryAction.NONE;
                    }
                }
                viewModel.notifyStateChanged();
            });
        });
    }

    private void handleCatalogueEdit(@NonNull SavedRouteSeed.Route route) {
        if (state.routeInUse) {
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
                if (savedExists) {
                    loadRouteForEdit(routeId);
                } else {
                    // Keep the retained draft update independent of this Activity instance so
                    // a rotation during the Room check still opens the catalogue draft.
                    loadCatalogueRoute(route, true);
                }
            });
        });
    }

    private void loadCatalogueRoute(@NonNull SavedRouteSeed.Route route,
                                    boolean editSemantics) {
        if (state.routeInUse) {
            return;
        }
        String attribution = state.savedRouteDocument != null
                ? state.savedRouteDocument.attribution : null;
        FetchedCorridor corridor;
        try {
            corridor = route.toEditableCorridor(attribution);
        } catch (IllegalStateException | IllegalArgumentException exception) {
            Log.w(TAG, "Saved route cannot be loaded into the editor", exception);
            if (binding != null && !isFinishing() && !isDestroyed()) {
                showSaveFeedbackError(
                        R.string.add_corridor_catalogue_load_failed_title,
                        getString(R.string.add_corridor_saved_route_missing_geometry),
                        false,
                        true);
                refreshUi();
            }
            return;
        }
        cancelPendingAutocomplete();
        state.fetchGeneration++;
        state.pendingBus = null;
        state.pendingBusRouteIds = new ArrayList<>();
        state.pendingDegradedSave = false;
        state.savedWithDegradedGeometry = false;
        state.isFetching = false;
        state.isLoadingRoute = false;
        state.editLoadFailed = false;
        state.lastFetchNoRoute = false;
        state.lastFetchNoStops = false;
        state.routeInUse = false;
        state.historyLocked = false;
        state.editingRoute = null;
        state.saveFailed = false;
        state.saveFailedConflict = false;
        state.saveFailedInUse = false;
        state.saveErrorMessage = null;
        state.saveSucceeded = false;
        state.checkingCommittedSave = false;
        state.committedSaveUnverified = false;
        state.saveRecoveryPending = false;
        state.retryAction = CorridorEditorState.RetryAction.NONE;
        state.lastMapFailureStatus = null;
        state.lastFailureWasOffline = false;
        state.geometryNeedsRefresh = false;
        state.fetchInterrupted = false;
        state.pendingCatalogueGeometryRestore = false;
        state.corridorSource = CorridorEditorState.CorridorSource.CATALOGUE;
        state.hasFetchedCorridor = true;
        String catalogueRouteId = route.routeId != null && !route.routeId.trim().isEmpty()
                ? route.routeId.trim() : null;
        state.selectedCatalogueRouteId = catalogueRouteId;
        if (editSemantics) {
            state.editRouteId = catalogueRouteId != null
                    ? catalogueRouteId : UUID.randomUUID().toString();
            state.draftRouteId = state.editRouteId;
            state.isEditMode = true;
            state.isUnsavedEditDraft = true;
        } else {
            state.editRouteId = null;
            state.isEditMode = false;
            state.isUnsavedEditDraft = false;
            if (state.draftRouteId == null) {
                state.draftRouteId = UUID.randomUUID().toString();
            }
        }
        state.fetchedCorridor = corridor;
        state.setCorridorEndpoints(corridor.origin, corridor.destination);
        state.selectedOrigin = corridor.origin;
        state.selectedDestination = corridor.destination;
        state.originQuery = corridor.origin.shortName;
        state.destinationQuery = corridor.destination.shortName;
        state.setStops(corridor.orderedStops);
        if (binding != null && !isFinishing() && !isDestroyed()) {
            setCatalogueOpen(false);
            if (catalogueAdapter != null) {
                catalogueAdapter.setLoadedRouteId(route.routeId);
            }
            hideAutocomplete();
            hideSaveFeedback();
            hideNetworkBanner();
            setEndpointQuery(binding.etOriginQuery, corridor.origin.shortName);
            setEndpointQuery(binding.etDestQuery, corridor.destination.shortName);
            if (stopPreviewAdapter != null) {
                stopPreviewAdapter.setActionsEnabled(true);
                stopPreviewAdapter.submitStops(corridor.orderedStops);
            }
            applyModeUi();
            renderBannersFromState();
            renderSaveFeedbackFromState();
            List<String> unmappedStops = route.getUnresolvedStopNames();
            if (!unmappedStops.isEmpty()) {
                Snackbar.make(
                        binding.getRoot(),
                        getString(R.string.add_corridor_saved_route_partial, unmappedStops.size()),
                        Snackbar.LENGTH_LONG).show();
            }
        } else {
            state.catalogueOpen = false;
            state.autocompleteVisible = false;
            state.autocompleteIsError = false;
            state.autocompleteInFlight = false;
            state.autocompleteStatus = null;
            state.autocompleteResults = new ArrayList<>();
        }
        viewModel.notifyStateChanged();
    }

    private void loadRouteForEdit(@NonNull String routeId) {
        state.initEditRoute(routeId);
        state.fetchGeneration++;
        final int generation = ++state.routeLoadGeneration;
        if (binding != null && !isDestroyed()) {
            if (stopPreviewAdapter != null) {
                stopPreviewAdapter.setActionsEnabled(false);
                stopPreviewAdapter.submitStops(Collections.emptyList());
            }
            hideSaveFeedback();
            hideNetworkBanner();
            applyModeUi();
        }
        viewModel.notifyStateChanged();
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
                if (generation != state.routeLoadGeneration) {
                    return;
                }
                state.isLoadingRoute = false;
                if (loadFailure != null || loadedRoute == null || loadedCorridor == null) {
                    Log.e(TAG, "Failed to load saved route for editing", loadFailure);
                    state.editLoadFailed = true;
                    state.editRouteId = routeId;
                    state.isEditMode = true;
                    state.isUnsavedEditDraft = false;
                    state.editingRoute = null;
                    state.fetchedCorridor = null;
                    state.setStops(Collections.emptyList());
                    state.retryAction = CorridorEditorState.RetryAction.NONE;
                    viewModel.notifyStateChanged();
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
        state.isLoadingRoute = false;
        state.editLoadFailed = false;
        state.isEditMode = true;
        state.isUnsavedEditDraft = false;
        state.editingRoute = route;
        state.editRouteId = route.routeId;
        state.selectedOrigin = corridor.origin;
        state.selectedDestination = corridor.destination;
        state.corridorOrigin = corridor.origin;
        state.corridorDestination = corridor.destination;
        state.routeInUse = inUse;
        state.historyLocked = hasHistory;
        state.fetchedCorridor = corridor;
        state.setCorridorEndpoints(corridor.origin, corridor.destination);
        state.hasFetchedCorridor = true;
        state.corridorSource = CorridorEditorState.CorridorSource.ONLINE_FETCH;
        state.pendingBus = null;
        state.pendingBusRouteIds = new ArrayList<>();
        state.pendingDegradedSave = false;
        state.savedWithDegradedGeometry = false;
        state.isFetching = false;
        state.lastFetchNoRoute = false;
        state.lastFetchNoStops = corridor.orderedStops.isEmpty();
        state.selectedOrigin = corridor.origin;
        state.selectedDestination = corridor.destination;
        state.originQuery = corridor.origin.shortName;
        state.destinationQuery = corridor.destination.shortName;
        state.setStops(corridor.orderedStops);
        state.pendingCatalogueGeometryRestore = false;
        state.geometryNeedsRefresh = false;
        state.fetchInterrupted = false;
        state.retryAction = CorridorEditorState.RetryAction.NONE;
        state.lastMapFailureStatus = null;
        state.lastFailureWasOffline = false;
        state.saveFailed = false;
        state.saveFailedConflict = false;
        state.saveFailedInUse = false;
        state.saveErrorMessage = null;
        state.saveSucceeded = false;
        state.isSaving = false;
        state.checkingCommittedSave = false;
        state.committedSaveUnverified = false;
        state.saveRecoveryPending = false;
        viewModel.notifyStateChanged();
        if (binding != null && !isFinishing() && !isDestroyed()) {
            int unresolvedCount = 0;
            for (CorridorStop stop : corridor.orderedStops) {
                if (StopCoordinatePolicy.classify(
                        stop.hasCoordinates,
                        stop.latitude,
                        stop.longitude,
                        stop.coordinateStatus) == StopCoordinatePolicy.Quality.UNRESOLVED) {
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

    private void renderBannersFromState() {
        if (binding == null || state == null) {
            return;
        }
        if (state.checkingCommittedSave) {
            if (state.saveRecoveryPending) {
                showNetworkBanner(
                        R.drawable.ic_hourglass_top,
                        R.string.add_corridor_recovery_checking_title,
                        R.string.add_corridor_recovery_checking_desc,
                        false);
            } else {
                // Quietly reconcile a restored draft whose save was not in flight; recovery
                // banners appear only if the check itself fails or geometry is missing.
                hideNetworkBanner();
            }
            return;
        }
        if (state.committedSaveUnverified) {
            showNetworkBanner(
                    R.drawable.ic_cloud_alert,
                    R.string.add_corridor_recovery_check_failed_title,
                    R.string.add_corridor_recovery_check_failed_desc,
                    true);
            return;
        }
        if (state.lastFailureWasOffline) {
            showNetworkBanner(
                    R.drawable.ic_cloud_off,
                    R.string.add_corridor_network_offline_title,
                    R.string.add_corridor_network_offline_desc,
                    true);
            return;
        }
        if (state.lastMapFailureStatus != null && !state.lastMapFailureStatus.trim().isEmpty()) {
            MapResult.Status status = parseMapStatus(state.lastMapFailureStatus);
            if (status != null) {
                showMapStatusBanner(status);
                return;
            }
        }
        if (!networkAvailable) {
            showNetworkBanner(
                    R.drawable.ic_cloud_off,
                    R.string.add_corridor_network_offline_title,
                    R.string.add_corridor_network_offline_desc,
                    true);
            return;
        }
        if (state.needsRecoveryNotice()) {
            showNetworkBanner(
                    R.drawable.ic_route,
                    R.string.add_corridor_recovery_geometry_title,
                    R.string.add_corridor_recovery_geometry_desc,
                    true);
            return;
        }
        hideNetworkBanner();
    }

    @Nullable
    private static MapResult.Status parseMapStatus(@Nullable String raw) {
        if (raw == null) {
            return null;
        }
        try {
            return MapResult.Status.valueOf(raw.trim());
        } catch (IllegalArgumentException exception) {
            return null;
        }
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
        if (hasPendingRetryAction()) {
            state.lastFailureWasOffline = false;
            state.lastMapFailureStatus = null;
            showNetworkBanner(
                    R.drawable.ic_sync,
                    R.string.add_corridor_network_retrying_title,
                    R.string.add_corridor_network_retrying_desc,
                    false);
            runPendingRetry();
        } else {
            hideNetworkBanner();
        }
    }

    private void fetchCorridor() {
        if (state.isFetching || state.isLoadingRoute || state.routeInUse
                || state.checkingCommittedSave) {
            return;
        }
        if (state.selectedOrigin == null || state.selectedDestination == null) {
            refreshUi();
            Snackbar.make(
                    binding.getRoot(),
                    R.string.add_corridor_endpoints_required,
                    Snackbar.LENGTH_SHORT).show();
            return;
        }
        final boolean recoveringGeometry = state.hasFetchedCorridor
                && (state.needsRecoveryNotice() || state.fetchedCorridor == null)
                && state.matchesCorridorEndpoints(state.selectedOrigin, state.selectedDestination);
        cancelPendingAutocomplete();
        hideAutocomplete();
        hideSaveFeedback();
        state.isFetching = true;
        state.retryAction = CorridorEditorState.RetryAction.NONE;
        state.geometryNeedsRefresh = false;
        state.fetchInterrupted = false;
        state.pendingCatalogueGeometryRestore = false;
        state.lastFailureWasOffline = false;
        state.lastMapFailureStatus = null;
        state.lastFetchNoRoute = false;
        state.lastFetchNoStops = false;
        state.pendingDegradedSave = false;
        state.savedWithDegradedGeometry = false;
        state.saveFailed = false;
        state.saveFailedConflict = false;
        state.saveFailedInUse = false;
        state.saveErrorMessage = null;
        final int generation = ++state.fetchGeneration;
        beginRequest();
        refreshUi();
        renderBannersFromState();

        final PlaceCandidate origin = state.selectedOrigin;
        final PlaceCandidate dest = state.selectedDestination;
        executors.networkIO().execute(() -> {
            MapResult<FetchedCorridor> result = mapProvider.fetchCorridorRoute(origin, dest);
            executors.mainThread().execute(() -> {
                endRequest();
                if (generation != state.fetchGeneration) {
                    viewModel.notifyStateChanged();
                    return;
                }
                state.isFetching = false;
                if (result.isSuccess() && result.data != null) {
                    state.lastFailureWasOffline = false;
                    state.retryAction = CorridorEditorState.RetryAction.NONE;
                    state.lastMapFailureStatus = null;
                    if (recoveringGeometry) {
                        // Keep every user-authored stop/order change, attach fresh geometry and
                        // recompute progress metadata in shared state only. The attached Activity
                        // (current or recreated after rotation) renders the updated stops.
                        state.applyRecoveredGeometry(result.data);
                        List<CorridorStop> currentStops = new ArrayList<>(state.stops);
                        if (currentStops.isEmpty()) {
                            List<CorridorStop> fetchedStops = result.data.orderedStops;
                            currentStops = fetchedStops == null
                                    ? new ArrayList<>() : new ArrayList<>(fetchedStops);
                        } else {
                            currentStops = new ArrayList<>(RouteStopOrder.recalculate(
                                    currentStops,
                                    result.data.polylinePoints,
                                    result.data.totalDistanceKm,
                                    result.data.carBaselineDurationSec));
                        }
                        state.setStops(currentStops);
                        state.pendingDegradedSave = !result.data.hasIntermediateStops()
                                && currentStops.isEmpty();
                        state.lastFetchNoStops = state.stops.isEmpty();
                        state.lastFetchNoRoute = false;
                    } else {
                        state.applyFetchedCorridor(
                                result.data, CorridorEditorState.CorridorSource.ONLINE_FETCH);
                        state.pendingDegradedSave = !result.data.hasIntermediateStops();
                        List<CorridorStop> fetchedStops = result.data.orderedStops;
                        state.setStops(fetchedStops == null
                                ? Collections.emptyList() : fetchedStops);
                        state.lastFetchNoStops = state.stops.isEmpty();
                        state.lastFetchNoRoute = false;
                    }
                    if (result.data.stopEnrichmentWarning != null) {
                        int warningResId = result.data.hasIntermediateStops()
                                ? R.string.add_corridor_enrichment_partial
                                : R.string.add_corridor_enrichment_empty;
                        state.pendingNoticeMessage = getApplicationContext().getString(
                                warningResId, result.data.stopEnrichmentWarning);
                        state.pendingNoticeLong = true;
                    } else if (state.pendingDegradedSave) {
                        state.pendingNoticeMessage = getApplicationContext().getString(
                                R.string.add_corridor_degraded_no_stops);
                        state.pendingNoticeLong = true;
                    }
                    viewModel.notifyStateChanged();
                    return;
                }
                state.lastFailureWasOffline = OfflineRetryPolicy.isOfflineStatus(
                        result.status == MapResult.Status.NETWORK_OFFLINE);
                state.retryAction = CorridorEditorState.RetryAction.FETCH;
                state.geometryNeedsRefresh = state.hasFetchedCorridor
                        && state.fetchedCorridor == null;
                if (result.status == MapResult.Status.NO_ROUTE) {
                    state.lastFetchNoRoute = true;
                    state.lastFetchNoStops = false;
                    state.lastMapFailureStatus = null;
                    viewModel.notifyStateChanged();
                    return;
                }
                if (result.status == MapResult.Status.INVALID_INPUT) {
                    state.lastMapFailureStatus = null;
                    state.pendingNoticeMessage = describeMapFailure(
                            result.status, result.errorMessage);
                    state.pendingNoticeLong = true;
                    viewModel.notifyStateChanged();
                    return;
                }
                state.lastMapFailureStatus = result.status.name();
                viewModel.notifyStateChanged();
            });
        });
    }

    private void recalculatePreviewStops() {
        if (state.fetchedCorridor == null || stopPreviewAdapter == null) {
            refreshUi();
            return;
        }
        stopPreviewAdapter.recalculateStops(
                state.fetchedCorridor.polylinePoints,
                state.fetchedCorridor.totalDistanceKm,
                state.fetchedCorridor.carBaselineDurationSec);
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
        if (state.isSaving || state.saveSucceeded || state.isFetching || state.isLoadingRoute
                || state.checkingCommittedSave || state.committedSaveUnverified
                || state.saveRecoveryPending) {
            return;
        }
        if (state.routeInUse || state.fetchedCorridor == null) {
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
        if (state.fetchedCorridor.polylineEncoded == null
                || state.fetchedCorridor.polylineEncoded.trim().isEmpty()
                || state.fetchedCorridor.polylinePoints == null
                || state.fetchedCorridor.polylinePoints.size() < 2) {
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
        if (state.editRouteId == null && state.pendingDegradedSave) {
            showDegradedSaveDialog();
            return;
        }
        state.retryAction = CorridorEditorState.RetryAction.NONE;
        state.saveFailed = false;
        state.saveFailedConflict = false;
        state.saveFailedInUse = false;
        state.saveErrorMessage = null;
        state.saveRecoveryPending = false;
        state.committedSaveUnverified = false;
        if (state.editRouteId == null && state.draftRouteId == null) {
            state.draftRouteId = UUID.randomUUID().toString();
        }

        final FetchedCorridor corridor = state.fetchedCorridor;
        final List<CorridorStop> stopsSnapshot = new ArrayList<>(effectiveStops);
        final BusEntity busToSave = state.pendingBus;
        final String routeId = state.editRouteId != null
                ? state.editRouteId : state.draftRouteId;
        final String routeName = state.editingRoute != null
                && state.editingRoute.routeName != null && !state.editingRoute.routeName.trim().isEmpty()
                ? state.editingRoute.routeName
                : corridor.origin.shortName + " - " + corridor.destination.shortName;
        final String mapProviderSource = state.editingRoute != null
                && state.editingRoute.mapProviderSource != null
                && !state.editingRoute.mapProviderSource.trim().isEmpty()
                ? state.editingRoute.mapProviderSource
                : corridor.attribution;
        final long lastSyncedMillis = state.editingRoute != null
                ? state.editingRoute.lastSyncedMillis : System.currentTimeMillis();
        final boolean degradedSave = state.savedWithDegradedGeometry;

        state.isSaving = true;
        state.saveSucceeded = false;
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
                    state.isSaving = false;
                    state.saveSucceeded = true;
                    state.saveResultDegraded = degradedSave;
                    state.saveSuccessLabel = corridor.origin.shortName + " \u2192 "
                            + corridor.destination.shortName;
                    state.saveSuccessStopCount = stopsSnapshot.size();
                    state.retryAction = CorridorEditorState.RetryAction.NONE;
                    state.saveFailed = false;
                    state.saveErrorMessage = null;
                    state.lastMapFailureStatus = null;
                    viewModel.notifyStateChanged();
                });
            } catch (CorridorSaveRepository.RouteInUseException e) {
                Log.w(TAG, "Route edit rejected while route is in use", e);
                String message = getApplicationContext().getString(
                        R.string.edit_corridor_route_in_use);
                executors.mainThread().execute(() -> onSaveFailed(
                        message, false, true));
            } catch (SQLiteConstraintException e) {
                Log.e(TAG, "Constraint failure while saving corridor", e);
                String message = getApplicationContext().getString(
                        R.string.add_corridor_error_constraint);
                executors.mainThread().execute(() -> onSaveFailed(
                        message, true, false));
            } catch (Exception e) {
                Log.e(TAG, "Failed to save corridor", e);
                String message = getApplicationContext().getString(
                        R.string.add_corridor_error_save);
                executors.mainThread().execute(() -> onSaveFailed(
                        message, false, false));
            }
        });
    }

    private void showDegradedSaveDialog() {
        RunTimeConfirmDialog.show(
                this,
                getString(R.string.add_corridor_degraded_dialog_title),
                getString(R.string.add_corridor_degraded_dialog_message),
                getString(R.string.add_corridor_degraded_dialog_negative),
                getString(R.string.add_corridor_degraded_dialog_positive),
                () -> {
                    state.savedWithDegradedGeometry = true;
                    state.pendingDegradedSave = false;
                    saveCorridor();
                });
    }

    private void onSaveFailed(@NonNull String message, boolean conflict, boolean inUse) {
        state.isSaving = false;
        state.saveSucceeded = false;
        state.saveRecoveryPending = false;
        state.retryAction = CorridorEditorState.RetryAction.SAVE;
        state.saveFailed = true;
        state.saveFailedConflict = conflict;
        state.saveFailedInUse = inUse;
        state.saveErrorMessage = message;
        if (inUse) {
            state.routeInUse = true;
        }
        viewModel.notifyStateChanged();
        if (binding != null && !isFinishing() && !isDestroyed()) {
            Snackbar.make(binding.getRoot(), message, Snackbar.LENGTH_LONG).show();
        }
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
        int titleRes = state.isEditMode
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

    private void renderSaveFeedbackFromState() {
        if (binding == null) {
            return;
        }
        if (state.editLoadFailed) {
            showSaveFeedbackError(
                    R.string.edit_corridor_load_failed_title,
                    getString(R.string.edit_corridor_load_failed),
                    false,
                    true);
            return;
        }
        if (state.saveSucceeded) {
            String routeLabel = state.saveSuccessLabel != null
                    ? state.saveSuccessLabel : routeTitleText();
            showSaveSuccessFeedback(routeLabel, state.saveSuccessStopCount,
                    state.saveResultDegraded || state.savedWithDegradedGeometry);
            scheduleSaveSuccessFinish();
            return;
        }
        if (state.saveFailed) {
            String message = state.saveErrorMessage != null
                    ? state.saveErrorMessage : getString(R.string.add_corridor_error_save);
            if (state.saveFailedInUse) {
                showSaveFeedbackError(
                        R.string.add_corridor_in_use_title,
                        message,
                        false,
                        true);
            } else if (state.saveFailedConflict) {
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
            return;
        }
        hideSaveFeedback();
    }

    private void scheduleSaveSuccessFinish() {
        if (mainHandler == null || saveFinishRunnable != null
                || isFinishing() || isDestroyed()) {
            return;
        }
        saveFinishRunnable = () -> {
            saveFinishRunnable = null;
            if (!isFinishing() && !isDestroyed()) {
                finish();
            }
        };
        mainHandler.postDelayed(saveFinishRunnable, SAVE_SUCCESS_FINISH_DELAY_MS);
    }

    private void showAddBusDialog() {
        if (state.routeInUse) {
            return;
        }
        String corridorLabel = null;
        if (state.fetchedCorridor != null) {
            corridorLabel = state.fetchedCorridor.origin.shortName + " \u2192 "
                    + state.fetchedCorridor.destination.shortName;
        }
        String currentRouteId = state.isEditMode ? state.editRouteId : null;
        addBusLauncher.launch(BusFormContract.pendingBusIntent(
                this, state.pendingBus, currentRouteId, corridorLabel,
                state.pendingBusRouteIds));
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
        String message = getApplicationContext().getString(resId);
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
        if (state.fetchedCorridor == null || state.routeInUse) {
            return;
        }
        final FetchedCorridor corridor = state.fetchedCorridor;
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
        if (existing != null && StopCoordinatePolicy.hasPin(
                existing.hasCoordinates,
                existing.latitude,
                existing.longitude,
                existing.coordinateStatus)) {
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

        final int[] searchGeneration = {0};
        dialog.setOnDismissListener(d -> searchGeneration[0]++);
        final Runnable runSearch = () -> {
            String query = textOf(dialogBinding.etManualStopSearch);
            if (query.isEmpty()) {
                setManualStopSearchStatus(
                        dialogBinding,
                        getString(R.string.manual_stop_search_query_required),
                        true);
                return;
            }
            final int requestGeneration = ++searchGeneration[0];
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
            if (previous != null && StopCoordinatePolicy.isUsableAnchor(
                    previous.hasCoordinates,
                    previous.latitude,
                    previous.longitude,
                    previous.coordinateStatus)) {
                biasLat = previous.latitude;
                biasLon = previous.longitude;
            } else if (next != null && StopCoordinatePolicy.isUsableAnchor(
                    next.hasCoordinates,
                    next.latitude,
                    next.longitude,
                    next.coordinateStatus)) {
                biasLat = next.latitude;
                biasLon = next.longitude;
            }
            final Double finalBiasLat = biasLat;
            final Double finalBiasLon = biasLon;
            executors.networkIO().execute(() -> {
                MapResult<List<PlaceCandidate>> result =
                        mapProvider.searchPlaces(query, finalBiasLat, finalBiasLon);
                executors.mainThread().execute(() -> {
                    if (binding == null || isFinishing() || isDestroyed()
                            || requestGeneration != searchGeneration[0]
                            || !dialog.isShowing()) {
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
                    || !StopCoordinatePolicy.isUsableAnchor(
                            existing.hasCoordinates,
                            existing.latitude,
                            existing.longitude,
                            existing.coordinateStatus)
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
                hasCoordinates = StopCoordinatePolicy.hasPin(
                        existing.hasCoordinates,
                        existing.latitude,
                        existing.longitude,
                        existing.coordinateStatus);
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
