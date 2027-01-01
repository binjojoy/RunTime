package com.titandev.runtime.ui.search;

import android.content.Context;
import android.content.Intent;
import android.graphics.Typeface;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.LinearLayout;
import android.widget.Spinner;
import android.widget.TextView;

import androidx.activity.EdgeToEdge;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.res.ResourcesCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.google.android.material.chip.Chip;
import com.google.android.material.chip.ChipGroup;
import com.google.android.material.snackbar.Snackbar;
import com.titandev.runtime.MainActivity;
import com.titandev.runtime.R;
import com.titandev.runtime.RunTimeApplication;
import com.titandev.runtime.data.local.AppDatabase;
import com.titandev.runtime.data.local.AppExecutors;
import com.titandev.runtime.data.map.OsmMapProvider;
import com.titandev.runtime.data.seed.SavedRouteSeed;
import com.titandev.runtime.databinding.ActivitySearchResultsBinding;
import com.titandev.runtime.databinding.ItemActiveFilterChipBinding;
import com.titandev.runtime.databinding.ItemSearchResultFeaturedBinding;
import com.titandev.runtime.databinding.ItemSearchResultNormalBinding;
import com.titandev.runtime.databinding.ViewBottomNavBinding;
import com.titandev.runtime.domain.NetworkReachability;
import com.titandev.runtime.domain.Operator;
import com.titandev.runtime.domain.ServiceClass;
import com.titandev.runtime.tracking.TrackingSessionStore;
import com.titandev.runtime.ui.corridor.AddCorridorActivity;
import com.titandev.runtime.ui.timeline.TimelineActivity;

import java.io.IOException;
import java.io.Serializable;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;

/**
 * UI-06 "Available buses" / Search Results screen.
 *
 * <p>Shows only locally saved routes, linked saved buses and real {@link
 * com.titandev.runtime.domain.ScheduleEvidence} schedule evidence. Never fabricates buses,
 * timetables or live vehicle data, never starts tracking from this screen, and never opens an
 * unrelated route for live tracking.</p>
 */
public class SearchResultsActivity extends AppCompatActivity {

    public static final String EXTRA_SOURCE_ENDPOINT = "search_source_endpoint";
    public static final String EXTRA_DESTINATION_ENDPOINT = "search_destination_endpoint";
    public static final String EXTRA_SELECTED_TAB = "search_selected_tab";

    private static final String STATE_SOURCE_ENDPOINT = "results_source_endpoint";
    private static final String STATE_DEST_ENDPOINT = "results_destination_endpoint";
    private static final String STATE_FILTER_ROUTES = "results_filter_routes";
    private static final String STATE_FILTER_OPERATORS = "results_filter_operators";
    private static final String STATE_FILTER_SERVICES = "results_filter_services";
    private static final String STATE_FILTER_BUSES = "results_filter_buses";
    private static final String STATE_FILTER_EVIDENCE = "results_filter_evidence";
    private static final String STATE_FILTERS_OPEN = "results_filters_open";
    private static final String STATE_TRACK_OPEN = "results_track_open";
    private static final String STATE_TRACK_CLASS = "results_track_class";
    private static final String STATE_TRACK_BUS = "results_track_bus";

    private ActivitySearchResultsBinding binding;
    private AppExecutors executors;
    private AppDatabase database;

    @Nullable
    private SearchEndpoint currentSource;
    @Nullable
    private SearchEndpoint currentDestination;
    @Nullable
    private SearchLocalData localData;
    @Nullable
    private SearchLocalIndex localIndex;

    private final SearchResultsModel.FilterState filters = new SearchResultsModel.FilterState();
    @Nullable
    private SearchResultsModel.Evaluation evaluation;

    private boolean loading = true;
    private boolean loadError = false;
    private boolean filtersSheetOpen = false;
    private boolean trackStepOpen = false;
    @Nullable
    private ServiceClass trackSelectedClass;
    private long trackSelectedBusId = -1L;
    private boolean suppressTrackSpinnerCallbacks = false;

    private int loadGeneration = 0;
    private int selectedTabId = R.id.nav_home;

    @Nullable
    private TrackingSessionStore.LiveSnapshot liveSnapshot;

    @Nullable
    private ConnectivityManager connectivityManager;
    @Nullable
    private ConnectivityManager.NetworkCallback networkCallback;
    private boolean networkAvailable = true;

    @Nullable
    private Typeface mediumTypeface;
    @Nullable
    private Typeface regularTypeface;
    @Nullable
    private Typeface numericRegularTypeface;
    @Nullable
    private Typeface numericMediumTypeface;

    @NonNull
    public static Intent createIntent(
            @NonNull Context context,
            @NonNull SearchEndpoint source,
            @NonNull SearchEndpoint destination,
            int selectedTabId) {
        Intent intent = new Intent(context, SearchResultsActivity.class);
        intent.putExtra(EXTRA_SOURCE_ENDPOINT, source);
        intent.putExtra(EXTRA_DESTINATION_ENDPOINT, destination);
        intent.putExtra(EXTRA_SELECTED_TAB, selectedTabId);
        return intent;
    }

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        EdgeToEdge.enable(this);
        super.onCreate(savedInstanceState);
        binding = ActivitySearchResultsBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        RunTimeApplication app = (RunTimeApplication) getApplication();
        database = app.getDatabase();
        executors = app.getExecutors();

        selectedTabId = normalizeTabId(
                getIntent().getIntExtra(EXTRA_SELECTED_TAB, R.id.nav_home));
        restoreState(savedInstanceState);

        applyTypography();
        applyWindowInsets();
        setupTopBarAndHeader();
        setupLiveInvitation();
        setupFiltersAndStates();
        setupBottomNav();
        setupConnectivity();

        TrackingSessionStore.getLiveSnapshot().observe(this, snapshot -> {
            liveSnapshot = snapshot;
            updateActiveSessionBanner();
        });
        updateActiveSessionBanner();

        loading = true;
        loadError = false;
        reevaluateAndRender();
        loadLocalData(true);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (localData != null && !loading) {
            // Refresh silently after returning from add/edit/timeline screens so saved
            // buses and evidence stay current without flashing a skeleton.
            loadLocalData(false);
        }
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        if (currentSource != null) {
            outState.putSerializable(STATE_SOURCE_ENDPOINT, currentSource);
        }
        if (currentDestination != null) {
            outState.putSerializable(STATE_DEST_ENDPOINT, currentDestination);
        }
        outState.putStringArrayList(STATE_FILTER_ROUTES, new ArrayList<>(filters.routeIds));
        ArrayList<String> operators = new ArrayList<>();
        for (Operator operator : filters.operators) {
            operators.add(operator.name());
        }
        outState.putStringArrayList(STATE_FILTER_OPERATORS, operators);
        ArrayList<String> services = new ArrayList<>();
        for (ServiceClass serviceClass : filters.serviceClasses) {
            services.add(serviceClass.name());
        }
        outState.putStringArrayList(STATE_FILTER_SERVICES, services);
        ArrayList<Long> busIds = new ArrayList<>(filters.busIds);
        long[] busArray = new long[busIds.size()];
        for (int i = 0; i < busIds.size(); i++) {
            busArray[i] = busIds.get(i) != null ? busIds.get(i) : 0L;
        }
        outState.putLongArray(STATE_FILTER_BUSES, busArray);
        ArrayList<String> evidence = new ArrayList<>();
        for (SearchResultsModel.EvidenceKind kind : filters.evidenceKinds) {
            evidence.add(kind.name());
        }
        outState.putStringArrayList(STATE_FILTER_EVIDENCE, evidence);
        outState.putBoolean(STATE_FILTERS_OPEN, filtersSheetOpen);
        outState.putBoolean(STATE_TRACK_OPEN, trackStepOpen);
        if (trackSelectedClass != null) {
            outState.putString(STATE_TRACK_CLASS, trackSelectedClass.name());
        }
        outState.putLong(STATE_TRACK_BUS, trackSelectedBusId);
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

    private void restoreState(@Nullable Bundle savedInstanceState) {
        if (savedInstanceState != null) {
            currentSource = readEndpointFromBundle(savedInstanceState, STATE_SOURCE_ENDPOINT);
            currentDestination = readEndpointFromBundle(
                    savedInstanceState, STATE_DEST_ENDPOINT);
            List<String> routeIds = savedInstanceState.getStringArrayList(STATE_FILTER_ROUTES);
            if (routeIds != null) {
                filters.routeIds.addAll(routeIds);
            }
            List<String> operators = savedInstanceState.getStringArrayList(
                    STATE_FILTER_OPERATORS);
            if (operators != null) {
                for (String name : operators) {
                    try {
                        filters.operators.add(Operator.valueOf(name));
                    } catch (IllegalArgumentException ignored) {
                        // Ignore stale saved filter values.
                    }
                }
            }
            List<String> services = savedInstanceState.getStringArrayList(
                    STATE_FILTER_SERVICES);
            if (services != null) {
                for (String name : services) {
                    try {
                        filters.serviceClasses.add(ServiceClass.valueOf(name));
                    } catch (IllegalArgumentException ignored) {
                        // Ignore stale saved filter values.
                    }
                }
            }
            long[] busIds = savedInstanceState.getLongArray(STATE_FILTER_BUSES);
            if (busIds != null) {
                for (long busId : busIds) {
                    if (busId > 0L) {
                        filters.busIds.add(busId);
                    }
                }
            }
            List<String> evidence = savedInstanceState.getStringArrayList(
                    STATE_FILTER_EVIDENCE);
            if (evidence != null) {
                for (String name : evidence) {
                    try {
                        filters.evidenceKinds.add(SearchResultsModel.EvidenceKind.valueOf(name));
                    } catch (IllegalArgumentException ignored) {
                        // Ignore stale saved filter values.
                    }
                }
            }
            filtersSheetOpen = savedInstanceState.getBoolean(STATE_FILTERS_OPEN, false);
            trackStepOpen = savedInstanceState.getBoolean(STATE_TRACK_OPEN, false);
            String classRaw = savedInstanceState.getString(STATE_TRACK_CLASS);
            if (classRaw != null) {
                try {
                    trackSelectedClass = ServiceClass.valueOf(classRaw);
                } catch (IllegalArgumentException ignored) {
                    trackSelectedClass = null;
                }
            }
            trackSelectedBusId = savedInstanceState.getLong(STATE_TRACK_BUS, -1L);
            return;
        }
        currentSource = readEndpoint(getIntent(), EXTRA_SOURCE_ENDPOINT);
        currentDestination = readEndpoint(getIntent(), EXTRA_DESTINATION_ENDPOINT);
    }

    // ---------------------------------------------------------------------------------------
    // Setup
    // ---------------------------------------------------------------------------------------

    private void applyTypography() {
        mediumTypeface = ResourcesCompat.getFont(this, R.font.dm_sans_medium);
        regularTypeface = ResourcesCompat.getFont(this, R.font.dm_sans_regular);
        numericRegularTypeface = ResourcesCompat.getFont(this, R.font.ibm_plex_sans_regular);
        numericMediumTypeface = ResourcesCompat.getFont(this, R.font.ibm_plex_sans_medium);
        if (mediumTypeface != null) {
            binding.tvResultsTitle.setTypeface(mediumTypeface);
            binding.tvRouteSummary.setTypeface(mediumTypeface);
            binding.tvApplyRouteEdit.setTypeface(mediumTypeface);
        }
        if (regularTypeface != null) {
            binding.tvRouteEditError.setTypeface(regularTypeface);
        }
    }

    private void applyWindowInsets() {
        final int contentLeft = binding.searchResultsContent.getPaddingLeft();
        final int contentTop = binding.searchResultsContent.getPaddingTop();
        final int contentRight = binding.searchResultsContent.getPaddingRight();
        final int contentBottom = binding.searchResultsContent.getPaddingBottom();
        final ViewBottomNavBinding nav = binding.bottomNav;
        final int navLeft = nav.bottomNavItems.getPaddingLeft();
        final int navTop = nav.bottomNavItems.getPaddingTop();
        final int navRight = nav.bottomNavItems.getPaddingRight();
        final int navBottom = nav.bottomNavItems.getPaddingBottom();

        ViewCompat.setOnApplyWindowInsetsListener(binding.searchResultsRoot, (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            binding.searchResultsContent.setPadding(
                    contentLeft + systemBars.left,
                    contentTop + systemBars.top,
                    contentRight + systemBars.right,
                    contentBottom);
            nav.bottomNavItems.setPadding(
                    navLeft + systemBars.left,
                    navTop,
                    navRight + systemBars.right,
                    navBottom + systemBars.bottom);
            return insets;
        });
    }

    private void setupTopBarAndHeader() {
        binding.btnResultsBack.setOnClickListener(v -> finish());
        binding.btnEditRoute.setOnClickListener(v -> {
            if (binding.routeEditPanel.getVisibility() == View.VISIBLE) {
                closeRouteEditPanel();
            } else {
                openRouteEditPanel();
            }
        });
        binding.btnSwapRoute.setOnClickListener(v -> swapRoute());
        binding.btnCancelRouteEdit.setOnClickListener(v -> closeRouteEditPanel());
        binding.btnApplyRouteEdit.setOnClickListener(v -> applyRouteEdit());
        binding.etEditDestination.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                applyRouteEdit();
                return true;
            }
            return false;
        });
        binding.activeSessionBanner.setOnClickListener(v -> openActiveSession());
        binding.routeEditPanel.setVisibility(View.GONE);
    }

    private void setupLiveInvitation() {
        binding.btnOpenTrackLive.setOnClickListener(v -> toggleTrackStep());
        binding.btnCloseTrackLive.setOnClickListener(v -> {
            trackStepOpen = false;
            renderTrackStep();
            binding.trackLiveStep.setVisibility(View.GONE);
        });
        binding.btnVerifyAndTrack.setOnClickListener(v -> verifyAndOpenTimeline());
        binding.trackLiveStep.setVisibility(View.GONE);
    }

    private void setupFiltersAndStates() {
        binding.btnClearFilters.setOnClickListener(v -> clearFilters());
        binding.btnToggleFilters.setOnClickListener(v -> {
            filtersSheetOpen = !filtersSheetOpen;
            renderFilterSheet(evaluation != null ? evaluation.options : null);
        });
        binding.btnEmptyClearFilters.setOnClickListener(v -> clearFilters());
        binding.btnEmptyEditRoute.setOnClickListener(v -> openRouteEditPanel());
        binding.btnEmptySaveRoute.setOnClickListener(v -> {
            startActivity(new Intent(this, AddCorridorActivity.class));
        });
        binding.btnManageBuses.setOnClickListener(v -> {
            startActivity(MainActivity.createTabIntent(this, R.id.nav_routes));
            finish();
        });
        binding.btnRetry.setOnClickListener(v -> {
            loading = true;
            loadError = false;
            renderEvaluation();
            loadLocalData(true);
        });
        binding.filterSheet.setVisibility(View.GONE);
    }

    private void setupBottomNav() {
        ViewBottomNavBinding nav = binding.bottomNav;
        nav.navHome.setOnClickListener(v -> navigateToMainTab(R.id.nav_home));
        nav.navHistory.setOnClickListener(v -> navigateToMainTab(R.id.nav_history));
        nav.navRoutes.setOnClickListener(v -> navigateToMainTab(R.id.nav_routes));
        updateBottomNavSelection();
    }

    private void updateBottomNavSelection() {
        ViewBottomNavBinding nav = binding.bottomNav;
        bindBottomNavItem(nav.navHome, nav.navHomePill, nav.navHomeIcon, nav.navHomeLabel,
                selectedTabId == R.id.nav_home, R.drawable.ic_home, R.drawable.ic_home_filled);
        bindBottomNavItem(nav.navHistory, nav.navHistoryPill, nav.navHistoryIcon,
                nav.navHistoryLabel, selectedTabId == R.id.nav_history,
                R.drawable.ic_history, R.drawable.ic_history_filled);
        bindBottomNavItem(nav.navRoutes, nav.navRoutesPill, nav.navRoutesIcon,
                nav.navRoutesLabel, selectedTabId == R.id.nav_routes,
                R.drawable.ic_alt_route, R.drawable.ic_alt_route_filled);
    }

    private static void bindBottomNavItem(
            @NonNull View item,
            @NonNull View pill,
            @NonNull View icon,
            @NonNull TextView label,
            boolean selected,
            int outlinedIcon,
            int filledIcon) {
        item.setSelected(selected);
        pill.setSelected(selected);
        label.setSelected(selected);
        icon.setSelected(selected);
        if (icon instanceof android.widget.ImageView) {
            ((android.widget.ImageView) icon).setImageResource(
                    selected ? filledIcon : outlinedIcon);
        }
    }

    private static int normalizeTabId(int tabId) {
        if (tabId == R.id.nav_home || tabId == R.id.nav_history || tabId == R.id.nav_routes) {
            return tabId;
        }
        return R.id.nav_home;
    }

    private void navigateToMainTab(int tabId) {
        startActivity(MainActivity.createTabIntent(this, tabId));
        finish();
    }

    // ---------------------------------------------------------------------------------------
    // Local data and evaluation
    // ---------------------------------------------------------------------------------------

    private void loadLocalData(boolean showLoading) {
        final int generation = ++loadGeneration;
        if (showLoading) {
            loading = true;
            loadError = false;
            reevaluateAndRender();
        }
        executors.diskIO().execute(() -> {
            SearchLocalData snapshot = SearchLocalData.empty();
            boolean failed = false;
            try {
                snapshot = loadLocalData(database);
            } catch (RuntimeException ignored) {
                failed = true;
            }
            SavedRouteSeed.Document catalogue = null;
            try {
                catalogue = SavedRouteSeed.load(getApplicationContext().getAssets());
            } catch (IOException | RuntimeException ignored) {
                catalogue = null;
            }
            final SearchLocalData finalSnapshot = snapshot;
            final SearchLocalIndex index = new SearchLocalIndex(finalSnapshot.stops, catalogue);
            final boolean finalFailed = failed;
            executors.mainThread().execute(() -> {
                if (binding == null || isFinishing() || isDestroyed()
                        || generation != loadGeneration) {
                    return;
                }
                localData = finalSnapshot;
                localIndex = index;
                loading = false;
                loadError = finalFailed;
                reevaluateAndRender();
            });
        });
    }

    private int currentMinuteOfDay() {
        return LocalTime.now(ZoneId.systemDefault()).toSecondOfDay() / 60;
    }

    private void reevaluateAndRender() {
        if (binding == null) {
            return;
        }
        SearchLocalData data = localData != null ? localData : SearchLocalData.empty();
        SearchResultsModel.Evaluation next = SearchResultsModel.evaluate(
                data,
                currentSource,
                currentDestination,
                filters,
                currentMinuteOfDay(),
                ZoneId.systemDefault(),
                loading,
                loadError);
        if (!loading && !loadError && filters.prune(next.options)) {
            next = SearchResultsModel.evaluate(
                    data,
                    currentSource,
                    currentDestination,
                    filters,
                    currentMinuteOfDay(),
                    ZoneId.systemDefault(),
                    false,
                    false);
        }
        evaluation = next;
        renderEvaluation();
    }

    // ---------------------------------------------------------------------------------------
    // Rendering
    // ---------------------------------------------------------------------------------------

    private void renderEvaluation() {
        if (binding == null || evaluation == null) {
            return;
        }
        SearchResultsModel.Evaluation eval = evaluation;
        updateRouteSummary();
        renderResultHeader(eval);
        renderFilterSummary(eval);
        renderFilterSheet(eval.options);
        renderResultStates(eval);
        renderTrackStep();
    }

    private void updateRouteSummary() {
        if (binding == null) {
            return;
        }
        boolean hasEndpoints = currentSource != null && currentDestination != null;
        if (hasEndpoints) {
            binding.tvRouteSummary.setText(currentSource.label + " \u2192 "
                    + currentDestination.label);
        } else {
            binding.tvRouteSummary.setText(R.string.search_results_missing_endpoints);
        }
        binding.btnSwapRoute.setEnabled(hasEndpoints);
        binding.btnSwapRoute.setAlpha(hasEndpoints ? 1f : 0.4f);
    }

    private void renderResultHeader(@NonNull SearchResultsModel.Evaluation eval) {
        String count;
        if (eval.state == SearchResultsModel.State.LOADING
                || eval.state == SearchResultsModel.State.ERROR) {
            count = "";
        } else if (eval.state == SearchResultsModel.State.CONTENT) {
            count = getResources().getQuantityString(
                    R.plurals.search_results_bus_count,
                    eval.filteredCount(),
                    eval.filteredCount());
        } else {
            count = getString(R.string.search_results_count_zero);
        }
        binding.tvResultsCount.setText(count);
        if (numericRegularTypeface != null) {
            binding.tvResultsCount.setTypeface(numericRegularTypeface);
        }
    }

    private void renderFilterSummary(@NonNull SearchResultsModel.Evaluation eval) {
        int activeCount = filters.activeCount();
        boolean hasActive = activeCount > 0;
        binding.btnClearFilters.setVisibility(hasActive ? View.VISIBLE : View.GONE);
        if (hasActive) {
            binding.tvActiveFilterCount.setVisibility(View.VISIBLE);
            binding.tvActiveFilterCount.setText(
                    getString(R.string.search_results_filter_active_count_fmt, activeCount));
            if (numericRegularTypeface != null) {
                binding.tvActiveFilterCount.setTypeface(numericRegularTypeface);
            }
        } else {
            binding.tvActiveFilterCount.setVisibility(View.GONE);
        }

        ChipGroup chipGroup = binding.activeFilterChips;
        chipGroup.removeAllViews();
        if (!hasActive) {
            chipGroup.setVisibility(View.GONE);
            return;
        }
        chipGroup.setVisibility(View.VISIBLE);
        for (String routeId : filters.routeIds) {
            String label = routeId;
            for (SearchResultsModel.RouteRef route : eval.options.routes) {
                if (route.routeId.equals(routeId)) {
                    label = route.label;
                    break;
                }
            }
            addActiveFilterChip(chipGroup, label, () -> filters.routeIds.remove(routeId));
        }
        for (Operator operator : filters.operators) {
            addActiveFilterChip(chipGroup, SearchResultsModel.operatorLabel(operator),
                    () -> filters.operators.remove(operator));
        }
        for (ServiceClass serviceClass : filters.serviceClasses) {
            addActiveFilterChip(chipGroup, SearchResultsModel.serviceClassLabel(serviceClass),
                    () -> filters.serviceClasses.remove(serviceClass));
        }
        for (Long busId : filters.busIds) {
            String label = "Bus #" + busId;
            for (SearchResultsModel.ResultItem item : eval.options.buses) {
                if (item.busId == busId) {
                    label = item.busLabel;
                    break;
                }
            }
            addActiveFilterChip(chipGroup, label, () -> filters.busIds.remove(busId));
        }
        for (SearchResultsModel.EvidenceKind kind : filters.evidenceKinds) {
            addActiveFilterChip(chipGroup,
                    SearchResultsModel.evidenceKindLabel(kind),
                    () -> filters.evidenceKinds.remove(kind));
        }
    }

    private void addActiveFilterChip(
            @NonNull ChipGroup group,
            @NonNull String label,
            @NonNull Runnable onRemove) {
        ItemActiveFilterChipBinding chip = ItemActiveFilterChipBinding.inflate(
                LayoutInflater.from(this), group, false);
        chip.tvActiveChipLabel.setText(label);
        if (regularTypeface != null) {
            chip.tvActiveChipLabel.setTypeface(regularTypeface);
        }
        chip.activeChipRoot.setOnClickListener(v -> {
            onRemove.run();
            reevaluateAndRender();
        });
        group.addView(chip.getRoot());
    }

    private void renderFilterSheet(@Nullable SearchResultsModel.FilterOptions options) {
        binding.filterSheet.setVisibility(filtersSheetOpen ? View.VISIBLE : View.GONE);
        if (!filtersSheetOpen || options == null) {
            return;
        }
        boolean empty = options.isEmpty();
        binding.tvFilterEmpty.setVisibility(empty ? View.VISIBLE : View.GONE);
        binding.filterRouteSection.setVisibility(
                options.routes.isEmpty() ? View.GONE : View.VISIBLE);
        binding.filterOperatorSection.setVisibility(
                options.operators.isEmpty() ? View.GONE : View.VISIBLE);
        binding.filterServiceSection.setVisibility(
                options.serviceClasses.isEmpty() ? View.GONE : View.VISIBLE);
        binding.filterBusSection.setVisibility(
                options.buses.isEmpty() ? View.GONE : View.VISIBLE);
        binding.filterEvidenceSection.setVisibility(
                options.evidenceKinds.isEmpty() ? View.GONE : View.VISIBLE);

        populateFilterChipGroup(binding.chipGroupFilterRoute, options.routes.size(),
                (group, index) -> {
                    SearchResultsModel.RouteRef route = options.routes.get(index);
                    return new FilterChipSpec(
                            route.label,
                            filters.routeIds.contains(route.routeId),
                            () -> toggleSet(filters.routeIds, route.routeId));
                });
        populateFilterChipGroup(binding.chipGroupFilterOperator, options.operators.size(),
                (group, index) -> {
                    Operator operator = options.operators.get(index);
                    return new FilterChipSpec(
                            SearchResultsModel.operatorLabel(operator),
                            filters.operators.contains(operator),
                            () -> toggleSet(filters.operators, operator));
                });
        populateFilterChipGroup(binding.chipGroupFilterService, options.serviceClasses.size(),
                (group, index) -> {
                    ServiceClass serviceClass = options.serviceClasses.get(index);
                    return new FilterChipSpec(
                            SearchResultsModel.serviceClassLabel(serviceClass),
                            filters.serviceClasses.contains(serviceClass),
                            () -> toggleSet(filters.serviceClasses, serviceClass));
                });
        populateFilterChipGroup(binding.chipGroupFilterBus, options.buses.size(),
                (group, index) -> {
                    SearchResultsModel.ResultItem item = options.buses.get(index);
                    return new FilterChipSpec(
                            item.busLabel,
                            filters.busIds.contains(item.busId),
                            () -> toggleSet(filters.busIds, item.busId));
                });
        populateFilterChipGroup(binding.chipGroupFilterEvidence, options.evidenceKinds.size(),
                (group, index) -> {
                    SearchResultsModel.EvidenceKind kind = options.evidenceKinds.get(index);
                    return new FilterChipSpec(
                            SearchResultsModel.evidenceKindLabel(kind),
                            filters.evidenceKinds.contains(kind),
                            () -> toggleSet(filters.evidenceKinds, kind));
                });
    }

    private interface FilterChipSpecFactory {
        @NonNull
        FilterChipSpec create(@NonNull ChipGroup group, int index);
    }

    private static final class FilterChipSpec {
        final String label;
        final boolean checked;
        final Runnable onToggle;

        FilterChipSpec(String label, boolean checked, Runnable onToggle) {
            this.label = label;
            this.checked = checked;
            this.onToggle = onToggle;
        }
    }

    private void populateFilterChipGroup(
            @NonNull ChipGroup group,
            int count,
            @NonNull FilterChipSpecFactory factory) {
        group.removeAllViews();
        LayoutInflater inflater = LayoutInflater.from(this);
        for (int i = 0; i < count; i++) {
            FilterChipSpec spec = factory.create(group, i);
            Chip chip = (Chip) inflater.inflate(R.layout.chip_filter_option, group, false);
            chip.setText(spec.label);
            chip.setChecked(spec.checked);
            chip.setOnCheckedChangeListener((buttonView, isChecked) -> {
                spec.onToggle.run();
                reevaluateAndRender();
            });
            group.addView(chip);
        }
    }

    private <T> void toggleSet(@NonNull java.util.Set<T> set, @NonNull T value) {
        if (!set.remove(value)) {
            set.add(value);
        }
    }

    private void clearFilters() {
        filters.clear();
        reevaluateAndRender();
    }

    private void renderResultStates(@NonNull SearchResultsModel.Evaluation eval) {
        binding.resultsList.setVisibility(View.GONE);
        binding.loadingState.setVisibility(View.GONE);
        binding.noSavedBusState.setVisibility(View.GONE);
        binding.emptyResultsState.setVisibility(View.GONE);
        binding.errorRetryState.setVisibility(View.GONE);
        binding.resultsList.removeAllViews();

        switch (eval.state) {
            case LOADING:
                binding.loadingState.setVisibility(View.VISIBLE);
                return;
            case ERROR:
                binding.errorRetryState.setVisibility(View.VISIBLE);
                return;
            case NO_SAVED_BUSES:
                binding.noSavedBusState.setVisibility(View.VISIBLE);
                return;
            case NO_ROUTE_MATCH:
                renderEmptyState(eval, false);
                return;
            case FILTERED_EMPTY:
                renderEmptyState(eval, true);
                return;
            case CONTENT:
            default:
                renderResultsList(eval);
                return;
        }
    }

    private void renderEmptyState(
            @NonNull SearchResultsModel.Evaluation eval, boolean filteredEmpty) {
        binding.emptyResultsState.setVisibility(View.VISIBLE);
        boolean hasEndpoints = currentSource != null && currentDestination != null;
        String title;
        String body;
        boolean showClear;
        if (!hasEndpoints) {
            title = getString(R.string.search_results_missing_title);
            body = getString(R.string.search_results_missing_body);
            showClear = false;
        } else if (filteredEmpty) {
            title = getString(R.string.search_results_filtered_title);
            body = getString(R.string.search_results_filtered_body);
            showClear = true;
        } else {
            title = getString(R.string.search_results_no_match_title);
            body = getString(R.string.search_results_no_match_body);
            showClear = filters.activeCount() > 0;
        }
        binding.tvEmptyTitle.setText(title);
        binding.tvEmptyBody.setText(body);
        binding.btnEmptyClearFilters.setVisibility(showClear ? View.VISIBLE : View.GONE);
        binding.btnEmptyClearFilters.setOnClickListener(v -> clearFilters());
    }

    private void renderResultsList(@NonNull SearchResultsModel.Evaluation eval) {
        binding.resultsList.setVisibility(View.VISIBLE);
        boolean firstChild = true;
        if (eval.primary != null) {
            View primaryView = createResultCard(eval.primary, eval.primaryFeatured);
            addResultChild(primaryView, firstChild, 0);
            firstChild = false;
        }
        if (!eval.otherItems.isEmpty()) {
            TextView heading = new TextView(this);
            heading.setText(R.string.search_results_other_timings);
            if (mediumTypeface != null) {
                heading.setTypeface(mediumTypeface);
            }
            heading.setTextSize(12f);
            heading.setTextColor(getColor(R.color.rt_on_surface_variant));
            heading.setLineHeight(dp(16));
            heading.setPadding(0, dp(4), 0, 0);
            addResultChild(heading, firstChild, 0);
            firstChild = false;
            for (SearchResultsModel.ResultItem item : eval.otherItems) {
                View card = createResultCard(item, false);
                addResultChild(card, firstChild, 0);
                firstChild = false;
            }
        }
    }

    private void addResultChild(@NonNull View child, boolean firstChild, int extraTopDp) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        if (!firstChild) {
            params.topMargin = dp(12 + extraTopDp);
        } else if (extraTopDp > 0) {
            params.topMargin = dp(extraTopDp);
        }
        binding.resultsList.addView(child, params);
    }

    @NonNull
    private View createResultCard(
            @NonNull SearchResultsModel.ResultItem item, boolean featured) {
        LayoutInflater inflater = LayoutInflater.from(this);
        if (featured) {
            ItemSearchResultFeaturedBinding card = ItemSearchResultFeaturedBinding.inflate(
                    inflater, binding.resultsList, false);
            card.tvBusName.setText(item.busLabel);
            card.tvServiceClass.setText(item.serviceClassLabel());
            card.tvServiceClass.setVisibility(
                    item.serviceClassLabel().equalsIgnoreCase(item.busLabel)
                            ? View.GONE : View.VISIBLE);
            card.tvMeta.setText(item.metaText());
            if (mediumTypeface != null) {
                card.tvNextBusLabel.setTypeface(mediumTypeface);
                card.tvBusName.setTypeface(mediumTypeface);
            }
            if (regularTypeface != null) {
                card.tvServiceClass.setTypeface(regularTypeface);
                card.tvMeta.setTypeface(regularTypeface);
                card.tvEvidence.setTypeface(regularTypeface);
            }
            if (numericMediumTypeface != null) {
                card.tvDepartureTime.setTypeface(numericMediumTypeface);
            }
            if (item.hasTimeEvidence()) {
                card.tvDepartureTime.setText(item.timeLabel);
                card.tvDepartureTime.setVisibility(View.VISIBLE);
            } else {
                card.tvDepartureTime.setVisibility(View.GONE);
            }
            card.tvEvidence.setText(item.evidenceText);
            card.resultCardRoot.setOnClickListener(v -> openTimelineForItem(item));
            return card.getRoot();
        }
        ItemSearchResultNormalBinding card = ItemSearchResultNormalBinding.inflate(
                inflater, binding.resultsList, false);
        card.tvBusName.setText(item.busLabel);
        card.tvServiceClass.setText(item.serviceClassLabel());
        card.tvServiceClass.setVisibility(
                item.serviceClassLabel().equalsIgnoreCase(item.busLabel)
                        ? View.GONE : View.VISIBLE);
        card.tvMeta.setText(item.metaText());
        if (mediumTypeface != null) {
            card.tvBusName.setTypeface(mediumTypeface);
        }
        if (regularTypeface != null) {
            card.tvServiceClass.setTypeface(regularTypeface);
            card.tvMeta.setTypeface(regularTypeface);
            card.tvEvidence.setTypeface(regularTypeface);
        }
        if (numericMediumTypeface != null) {
            card.tvDepartureTime.setTypeface(numericMediumTypeface);
        }
        if (item.hasTimeEvidence()) {
            card.tvDepartureTime.setText(item.timeLabel);
            card.tvDepartureTime.setVisibility(View.VISIBLE);
        } else {
            card.tvDepartureTime.setVisibility(View.GONE);
        }
        card.tvEvidence.setText(item.evidenceText);
        card.resultCardRoot.setOnClickListener(v -> openTimelineForItem(item));
        return card.getRoot();
    }

    // ---------------------------------------------------------------------------------------
    // Track live selection
    // ---------------------------------------------------------------------------------------

    private void toggleTrackStep() {
        if (evaluation == null || evaluation.allItems.isEmpty()) {
            Snackbar.make(binding.getRoot(),
                    R.string.search_results_track_unavailable, Snackbar.LENGTH_LONG).show();
            return;
        }
        if (trackStepOpen) {
            trackStepOpen = false;
            renderTrackStep();
            binding.trackLiveStep.setVisibility(View.GONE);
            return;
        }
        List<ServiceClass> classes = SearchResultsModel.trackableServiceClasses(evaluation);
        if (classes.isEmpty()) {
            Snackbar.make(binding.getRoot(),
                    R.string.search_results_track_unavailable, Snackbar.LENGTH_LONG).show();
            return;
        }
        trackStepOpen = true;
        trackSelectedBusId = -1L;
        if (evaluation.primary != null
                && classes.contains(evaluation.primary.serviceClass)) {
            trackSelectedClass = evaluation.primary.serviceClass;
        } else {
            trackSelectedClass = classes.get(0);
        }
        renderTrackStep();
    }

    private void renderTrackStep() {
        if (binding == null) {
            return;
        }
        if (!trackStepOpen || evaluation == null || evaluation.allItems.isEmpty()) {
            binding.trackLiveStep.setVisibility(View.GONE);
            return;
        }
        List<ServiceClass> classes = SearchResultsModel.trackableServiceClasses(evaluation);
        if (classes.isEmpty()) {
            trackStepOpen = false;
            binding.trackLiveStep.setVisibility(View.GONE);
            return;
        }
        if (trackSelectedClass == null || !classes.contains(trackSelectedClass)) {
            trackSelectedClass = evaluation.primary != null
                    && classes.contains(evaluation.primary.serviceClass)
                    ? evaluation.primary.serviceClass : classes.get(0);
            trackSelectedBusId = -1L;
        }
        binding.trackLiveStep.setVisibility(View.VISIBLE);
        buildTrackClassChips(classes);
        populateTrackBusSpinner();
    }

    private void buildTrackClassChips(@NonNull List<ServiceClass> classes) {
        ChipGroup group = binding.chipGroupTrackClass;
        group.removeAllViews();
        LayoutInflater inflater = LayoutInflater.from(this);
        for (ServiceClass serviceClass : classes) {
            Chip chip = (Chip) inflater.inflate(R.layout.chip_filter_option, group, false);
            chip.setText(SearchResultsModel.serviceClassLabel(serviceClass));
            boolean selected = serviceClass == trackSelectedClass;
            chip.setChecked(selected);
            chip.setOnCheckedChangeListener((buttonView, isChecked) -> {
                if (!isChecked) {
                    return;
                }
                trackSelectedClass = serviceClass;
                trackSelectedBusId = -1L;
                populateTrackBusSpinner();
            });
            group.addView(chip);
        }
    }

    private void populateTrackBusSpinner() {
        Spinner spinner = binding.spinnerTrackBus;
        List<String> labels = new ArrayList<>();
        List<Long> busIds = new ArrayList<>();
        ServiceClass selectedClass = trackSelectedClass;
        List<SearchResultsModel.ResultItem> buses = evaluation != null
                ? SearchResultsModel.trackableBusesForClass(evaluation, selectedClass)
                : new ArrayList<>();
        if (selectedClass != null) {
            labels.add(getString(
                    R.string.search_results_track_any_bus_fmt,
                    SearchResultsModel.serviceClassLabel(selectedClass)));
            busIds.add(-1L);
        }
        int selectedIndex = 0;
        for (int i = 0; i < buses.size(); i++) {
            SearchResultsModel.ResultItem item = buses.get(i);
            StringBuilder option = new StringBuilder(item.busLabel);
            option.append(" \u00b7 ").append(item.operatorLabel());
            if (item.hasTimeEvidence()) {
                option.append(" \u00b7 ").append(item.timeLabel);
            }
            labels.add(option.toString());
            busIds.add(item.busId);
            if (trackSelectedBusId > 0L && item.busId == trackSelectedBusId) {
                selectedIndex = i + 1;
            }
        }
        ArrayAdapter<String> adapter = new ArrayAdapter<>(
                this, R.layout.item_spinner_option, labels);
        adapter.setDropDownViewResource(R.layout.item_spinner_option);
        suppressTrackSpinnerCallbacks = true;
        spinner.setAdapter(adapter);
        spinner.setSelection(selectedIndex, false);
        spinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                if (suppressTrackSpinnerCallbacks) {
                    return;
                }
                if (position >= 0 && position < busIds.size()) {
                    Long busId = busIds.get(position);
                    trackSelectedBusId = busId != null ? busId : -1L;
                }
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {
            }
        });
        spinner.post(() -> suppressTrackSpinnerCallbacks = false);
    }

    private void verifyAndOpenTimeline() {
        if (evaluation == null || trackSelectedClass == null) {
            toggleTrackStep();
            return;
        }
        Long specificBusId = trackSelectedBusId > 0L ? trackSelectedBusId : null;
        SearchResultsModel.ResultItem chosen = SearchResultsModel.resolveTrackSelection(
                evaluation, trackSelectedClass, specificBusId);
        if (chosen == null) {
            Snackbar.make(binding.getRoot(),
                    R.string.search_results_track_pick_bus, Snackbar.LENGTH_LONG).show();
            return;
        }
        openTimelineForItem(chosen);
    }

    private void openTimelineForItem(@NonNull SearchResultsModel.ResultItem item) {
        startActivity(TimelineActivity.createSelectionIntent(
                this,
                item.routeId,
                item.busId,
                item.serviceClass,
                item.operator));
    }

    private void openActiveSession() {
        TrackingSessionStore.LiveSnapshot snapshot = liveSnapshot;
        if (snapshot == null || snapshot.routeId == null
                || snapshot.routeId.trim().isEmpty()) {
            return;
        }
        Intent intent = new Intent(this, TimelineActivity.class);
        intent.putExtra(TimelineActivity.EXTRA_ROUTE_ID, snapshot.routeId);
        startActivity(intent);
    }

    private void updateActiveSessionBanner() {
        if (binding == null) {
            return;
        }
        TrackingSessionStore.LiveSnapshot snapshot = liveSnapshot;
        boolean visible = snapshot != null
                && snapshot.routeId != null
                && !snapshot.routeId.trim().isEmpty()
                && !snapshot.finalized
                && snapshot.journeyStatus != null
                && snapshot.journeyStatus.isRecoverable();
        binding.activeSessionBanner.setVisibility(visible ? View.VISIBLE : View.GONE);
    }

    // ---------------------------------------------------------------------------------------
    // Inline route edit / swap
    // ---------------------------------------------------------------------------------------

    private void openRouteEditPanel() {
        binding.etEditSource.setText(currentSource != null ? currentSource.label : "");
        binding.etEditDestination.setText(
                currentDestination != null ? currentDestination.label : "");
        binding.tvRouteEditError.setVisibility(View.GONE);
        binding.routeEditPanel.setVisibility(View.VISIBLE);
        binding.searchResultsScroll.post(() -> binding.searchResultsScroll.smoothScrollTo(0, 0));
        binding.etEditSource.requestFocus();
    }

    private void closeRouteEditPanel() {
        binding.routeEditPanel.setVisibility(View.GONE);
        binding.tvRouteEditError.setVisibility(View.GONE);
        binding.etEditSource.clearFocus();
        binding.etEditDestination.clearFocus();
        hideKeyboard();
    }

    private void applyRouteEdit() {
        String sourceText = textOf(binding.etEditSource);
        String destText = textOf(binding.etEditDestination);
        SearchResultsModel.EditResolution sourceResolution =
                SearchResultsModel.resolveEndpoint(localIndex, sourceText, currentSource);
        SearchResultsModel.EditResolution destResolution =
                SearchResultsModel.resolveEndpoint(localIndex, destText, currentDestination);
        String error = validateRouteEdit(sourceResolution, destResolution);
        if (error != null) {
            binding.tvRouteEditError.setText(error);
            binding.tvRouteEditError.setVisibility(View.VISIBLE);
            return;
        }
        SearchEndpoint nextSource = sourceResolution.endpoint;
        SearchEndpoint nextDestination = destResolution.endpoint;
        if (nextSource == null || nextDestination == null) {
            return;
        }
        boolean changed = !sameEndpoint(currentSource, nextSource)
                || !sameEndpoint(currentDestination, nextDestination);
        currentSource = nextSource;
        currentDestination = nextDestination;
        if (changed) {
            filters.clear();
            resetTrackStepSelection();
        }
        closeRouteEditPanel();
        reevaluateAndRender();
    }

    @Nullable
    private String validateRouteEdit(
            @NonNull SearchResultsModel.EditResolution sourceResolution,
            @NonNull SearchResultsModel.EditResolution destResolution) {
        if (sourceResolution.code == SearchResultsModel.EditCode.BLANK) {
            return getString(R.string.search_results_edit_source_blank);
        }
        if (destResolution.code == SearchResultsModel.EditCode.BLANK) {
            return getString(R.string.search_results_edit_dest_blank);
        }
        if (sourceResolution.code == SearchResultsModel.EditCode.AMBIGUOUS) {
            return getString(R.string.search_results_edit_source_ambiguous);
        }
        if (sourceResolution.code == SearchResultsModel.EditCode.UNRESOLVED) {
            return getString(R.string.search_results_edit_source_unresolved);
        }
        if (destResolution.code == SearchResultsModel.EditCode.AMBIGUOUS) {
            return getString(R.string.search_results_edit_dest_ambiguous);
        }
        if (destResolution.code == SearchResultsModel.EditCode.UNRESOLVED) {
            return getString(R.string.search_results_edit_dest_unresolved);
        }
        if (sourceResolution.endpoint != null
                && sourceResolution.endpoint.samePlaceAs(destResolution.endpoint)) {
            return getString(R.string.search_results_edit_same_endpoint);
        }
        return null;
    }

    private void swapRoute() {
        if (currentSource == null || currentDestination == null) {
            return;
        }
        SearchEndpoint previousSource = currentSource;
        currentSource = currentDestination;
        currentDestination = previousSource;
        filters.clear();
        resetTrackStepSelection();
        binding.routeEditPanel.setVisibility(View.GONE);
        binding.tvRouteEditError.setVisibility(View.GONE);
        hideKeyboard();
        reevaluateAndRender();
    }

    private void resetTrackStepSelection() {
        trackStepOpen = false;
        trackSelectedClass = null;
        trackSelectedBusId = -1L;
        if (binding != null) {
            binding.trackLiveStep.setVisibility(View.GONE);
        }
    }

    private static boolean sameEndpoint(
            @Nullable SearchEndpoint first, @NonNull SearchEndpoint second) {
        return first != null
                && first.id.equalsIgnoreCase(second.id)
                && first.label.equalsIgnoreCase(second.label)
                && Math.abs(first.latitude - second.latitude) < 0.00001
                && Math.abs(first.longitude - second.longitude) < 0.00001;
    }

    @NonNull
    private static String textOf(@Nullable TextView view) {
        if (view == null || view.getText() == null) {
            return "";
        }
        return view.getText().toString().trim();
    }

    private void hideKeyboard() {
        View focused = getCurrentFocus();
        if (focused == null) {
            return;
        }
        InputMethodManager imm =
                (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null) {
            imm.hideSoftInputFromWindow(focused.getWindowToken(), 0);
        }
    }

    // ---------------------------------------------------------------------------------------
    // Connectivity
    // ---------------------------------------------------------------------------------------

    private void setupConnectivity() {
        connectivityManager = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
        networkAvailable = isNetworkCurrentlyOnline();
        updateConnectivityUi();
        if (connectivityManager == null) {
            return;
        }
        networkCallback = new ConnectivityManager.NetworkCallback() {
            @Override
            public void onAvailable(@NonNull Network network) {
                runOnUiThread(SearchResultsActivity.this::handleConnectivityChanged);
            }

            @Override
            public void onLost(@NonNull Network network) {
                runOnUiThread(SearchResultsActivity.this::handleConnectivityChanged);
            }

            @Override
            public void onCapabilitiesChanged(
                    @NonNull Network network,
                    @NonNull NetworkCapabilities networkCapabilities) {
                runOnUiThread(SearchResultsActivity.this::handleConnectivityChanged);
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

    private void handleConnectivityChanged() {
        if (binding == null || isFinishing() || isDestroyed()) {
            return;
        }
        boolean nowOnline = isNetworkCurrentlyOnline();
        if (nowOnline == networkAvailable) {
            return;
        }
        networkAvailable = nowOnline;
        updateConnectivityUi();
    }

    private void updateConnectivityUi() {
        if (binding == null) {
            return;
        }
        // Losing connectivity never erases local data; the banner only explains local mode.
        binding.offlineBanner.setVisibility(networkAvailable ? View.GONE : View.VISIBLE);
    }

    // ---------------------------------------------------------------------------------------
    // Helpers
    // ---------------------------------------------------------------------------------------

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    @Nullable
    private static SearchEndpoint readEndpoint(@Nullable Intent intent, @NonNull String extra) {
        if (intent == null) {
            return null;
        }
        Serializable raw = intent.getSerializableExtra(extra);
        if (raw instanceof SearchEndpoint) {
            SearchEndpoint endpoint = (SearchEndpoint) raw;
            return endpoint.isValid() ? endpoint : null;
        }
        return null;
    }

    @Nullable
    private static SearchEndpoint readEndpointFromBundle(
            @NonNull Bundle bundle, @NonNull String key) {
        Serializable raw = bundle.getSerializable(key);
        if (raw instanceof SearchEndpoint) {
            SearchEndpoint endpoint = (SearchEndpoint) raw;
            return endpoint.isValid() ? endpoint : null;
        }
        return null;
    }

    @NonNull
    static SearchLocalData loadLocalData(@NonNull AppDatabase database) {
        return new SearchLocalData(
                database.busDao().getAllBusesSync(),
                database.busDao().getAllBusRoutesSync(),
                database.routeDao().getAllRoutesSync(),
                database.stopDao().getAllStopsSync(),
                database.routeDao().getAllRouteStopsSync(),
                database.tripDao().getCompletedTripsForScheduleSync());
    }
}
