package com.titandev.runtime.ui.search;

import android.content.Context;
import android.content.Intent;
import android.net.ConnectivityManager;
import android.graphics.Typeface;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.activity.EdgeToEdge;
import androidx.annotation.DrawableRes;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.content.res.ResourcesCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.snackbar.Snackbar;
import com.titandev.runtime.MainActivity;
import com.titandev.runtime.R;
import com.titandev.runtime.RunTimeApplication;
import com.titandev.runtime.data.local.AppDatabase;
import com.titandev.runtime.data.local.AppExecutors;
import com.titandev.runtime.data.local.AppPreferences;
import com.titandev.runtime.data.map.MapProvider;
import com.titandev.runtime.data.map.MapResult;
import com.titandev.runtime.data.map.OsmMapProvider;
import com.titandev.runtime.data.map.PlaceCandidate;
import com.titandev.runtime.data.seed.SavedRouteSeed;
import com.titandev.runtime.domain.NetworkReachability;
import com.titandev.runtime.databinding.ActivitySearchBinding;
import com.titandev.runtime.databinding.ItemSearchBusMessageBinding;
import com.titandev.runtime.databinding.ItemSearchBusResultBinding;
import com.titandev.runtime.databinding.ItemSearchRecentBinding;
import com.titandev.runtime.databinding.ItemSearchSuggestionBinding;
import com.titandev.runtime.databinding.ItemSearchSuggestionMessageBinding;
import com.titandev.runtime.databinding.ViewBottomNavBinding;
import com.titandev.runtime.ui.timeline.TimelineActivity;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * UI-05 Search: native translation of the approved final Search design with real local/online
 * endpoint selection, swap, validation, local saved-bus lookup, bounded persistent recent
 * searches and honest connectivity/provider states.
 *
 * <p>The public Nominatim provider contract is respected: local saved/catalogue stops filter
 * while typing, and {@link MapProvider#searchPlaces} is called only on explicit user submit
 * (IME search action or the explicit "Search online for ..." row). Text alone is never turned
 * into a coordinate.</p>
 */
public class SearchActivity extends AppCompatActivity {

    public static final String EXTRA_SELECTED_TAB = "search_selected_tab";

    private static final String STATE_SOURCE_TEXT = "search_source_text";
    private static final String STATE_DEST_TEXT = "search_dest_text";
    private static final String STATE_SOURCE_ENDPOINT = "search_source_endpoint";
    private static final String STATE_DEST_ENDPOINT = "search_dest_endpoint";
    private static final String STATE_SELECTED_TAB = "search_saved_selected_tab";
    private static final String STATE_BUS_QUERY = "search_bus_query";

    private ActivitySearchBinding binding;
    private AppPreferences prefs;
    private AppDatabase database;
    private AppExecutors executors;
    private MapProvider mapProvider;

    private final SearchFormState formState = new SearchFormState();
    private final List<RecentSearch> recentSearches = new ArrayList<>();

    @Nullable
    private SearchLocalIndex localIndex;
    @NonNull
    private SearchLocalData localData = SearchLocalData.empty();
    private boolean localDataLoaded;
    private int localDataGeneration;

    private EndpointFieldUi sourceField;
    private EndpointFieldUi destinationField;
    @Nullable
    private EndpointFieldUi activeField;
    private boolean suppressTextWatcher;

    @Nullable
    private ConnectivityManager connectivityManager;
    @Nullable
    private ConnectivityManager.NetworkCallback networkCallback;
    private boolean networkAvailable = true;

    private int selectedTabId = R.id.nav_home;
    private String initialBusQuery = "";
    @Nullable
    private Typeface mediumTypeface;
    @Nullable
    private Typeface regularTypeface;

    private final class EndpointFieldUi {
        final EditText input;
        final ImageButton clearButton;
        final LinearLayout suggestions;
        int generation;
        boolean onlineLoading;
        boolean onlineSearched;
        @Nullable
        String onlineError;
        String onlineQuery = "";
        List<SearchEndpoint> onlineResults = Collections.emptyList();

        EndpointFieldUi(EditText input, ImageButton clearButton, LinearLayout suggestions) {
            this.input = input;
            this.clearButton = clearButton;
            this.suggestions = suggestions;
        }

        void cancelOnlineState() {
            generation++;
            onlineLoading = false;
            onlineSearched = false;
            onlineError = null;
            onlineQuery = "";
            onlineResults = Collections.emptyList();
        }
    }

    @NonNull
    public static Intent createIntent(@NonNull Context context) {
        return createIntent(context, R.id.nav_home);
    }

    @NonNull
    public static Intent createIntent(@NonNull Context context, int selectedTabId) {
        Intent intent = new Intent(context, SearchActivity.class);
        intent.putExtra(EXTRA_SELECTED_TAB, selectedTabId);
        return intent;
    }

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        EdgeToEdge.enable(this);
        super.onCreate(savedInstanceState);
        binding = ActivitySearchBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        RunTimeApplication app = (RunTimeApplication) getApplication();
        prefs = app.getPreferences();
        database = app.getDatabase();
        executors = app.getExecutors();
        mapProvider = app.getMapProvider();

        sourceField = new EndpointFieldUi(
                binding.etSource, binding.btnClearSource, binding.sourceSuggestions);
        destinationField = new EndpointFieldUi(
                binding.etDestination, binding.btnClearDestination,
                binding.destinationSuggestions);
        applyDesignTypography();

        int launchTab = validTabId(
                getIntent().getIntExtra(EXTRA_SELECTED_TAB, R.id.nav_home));
        if (savedInstanceState != null) {
            selectedTabId = validTabId(savedInstanceState.getInt(
                    STATE_SELECTED_TAB, launchTab));
            formState.restoreSavedState(
                    savedInstanceState.getString(STATE_SOURCE_TEXT, ""),
                    savedInstanceState.getString(STATE_DEST_TEXT, ""),
                    readEndpoint(savedInstanceState, STATE_SOURCE_ENDPOINT),
                    readEndpoint(savedInstanceState, STATE_DEST_ENDPOINT));
            initialBusQuery = savedInstanceState.getString(STATE_BUS_QUERY, "");
        } else {
            selectedTabId = launchTab;
        }
        recentSearches.addAll(RecentSearchCodec.decode(prefs.getRecentSearchJson()));

        applyWindowInsets();
        setupTopBar();
        setupBottomNav();
        setupConnectivity();

        binding.etSource.setText(formState.getSourceText());
        binding.etDestination.setText(formState.getDestinationText());
        binding.etBusLookup.setText(initialBusQuery);
        updateClearButtons();

        attachField(sourceField, true);
        attachField(destinationField, false);
        attachBusLookup();
        attachRecentAndSubmitActions();

        renderFieldVisibilityForSelected(sourceField);
        renderFieldVisibilityForSelected(destinationField);
        renderRecentSearches();
        renderBusResults(textOf(binding.etBusLookup));
        if (!textOf(binding.etSource).trim().isEmpty()) {
            showFieldSuggestions(sourceField);
        } else if (!textOf(binding.etDestination).trim().isEmpty()) {
            showFieldSuggestions(destinationField);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (binding == null) {
            return;
        }
        boolean currentlyOnline = isNetworkCurrentlyOnline();
        if (currentlyOnline != networkAvailable) {
            networkAvailable = currentlyOnline;
            updateConnectivityUi();
        }
        refreshLocalData();
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putString(STATE_SOURCE_TEXT, formState.getSourceText());
        outState.putString(STATE_DEST_TEXT, formState.getDestinationText());
        if (formState.getSourceEndpoint() != null) {
            outState.putSerializable(STATE_SOURCE_ENDPOINT, formState.getSourceEndpoint());
        }
        if (formState.getDestinationEndpoint() != null) {
            outState.putSerializable(
                    STATE_DEST_ENDPOINT, formState.getDestinationEndpoint());
        }
        outState.putInt(STATE_SELECTED_TAB, selectedTabId);
        if (binding != null) {
            outState.putString(STATE_BUS_QUERY, textOf(binding.etBusLookup));
        }
    }

    @Override
    protected void onDestroy() {
        if (sourceField != null) {
            sourceField.cancelOnlineState();
        }
        if (destinationField != null) {
            destinationField.cancelOnlineState();
        }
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

    private void applyDesignTypography() {
        // Apply the bundled DM Sans faces programmatically so OEM/platform XML font
        // resolution cannot fall back to a lighter system face; weights stay at the
        // design's 500 (medium) / 400 (regular) with the design tokens' dimensions.
        mediumTypeface = ResourcesCompat.getFont(this, R.font.dm_sans_medium);
        regularTypeface = ResourcesCompat.getFont(this, R.font.dm_sans_regular);
        if (mediumTypeface == null) {
            return;
        }
        binding.tvSearchTitle.setTypeface(mediumTypeface);
        binding.tvSourceLabel.setTypeface(mediumTypeface);
        binding.tvDestinationLabel.setTypeface(mediumTypeface);
        binding.tvBusSectionTitle.setTypeface(mediumTypeface);
        binding.tvRecentTitle.setTypeface(mediumTypeface);
        binding.btnFindBuses.setTypeface(mediumTypeface);
    }

    private void applyWindowInsets() {
        final int contentLeft = binding.searchContent.getPaddingLeft();
        final int contentTop = binding.searchContent.getPaddingTop();
        final int contentRight = binding.searchContent.getPaddingRight();
        final int contentBottom = binding.searchContent.getPaddingBottom();
        final ViewBottomNavBinding nav = binding.bottomNav;
        final int navLeft = nav.bottomNavItems.getPaddingLeft();
        final int navTop = nav.bottomNavItems.getPaddingTop();
        final int navRight = nav.bottomNavItems.getPaddingRight();
        final int navBottom = nav.bottomNavItems.getPaddingBottom();

        ViewCompat.setOnApplyWindowInsetsListener(binding.searchRoot, (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            binding.searchContent.setPadding(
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

    private void setupTopBar() {
        binding.btnSearchBack.setOnClickListener(v -> finish());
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
            @NonNull ImageView icon,
            @NonNull TextView label,
            boolean selected,
            @DrawableRes int outlinedIcon,
            @DrawableRes int filledIcon) {
        item.setSelected(selected);
        pill.setSelected(selected);
        label.setSelected(selected);
        icon.setSelected(selected);
        icon.setImageResource(selected ? filledIcon : outlinedIcon);
    }

    private void navigateToMainTab(int tabId) {
        startActivity(MainActivity.createTabIntent(this, tabId));
        finish();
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
                runOnUiThread(SearchActivity.this::handleConnectivityChanged);
            }

            @Override
            public void onLost(@NonNull Network network) {
                runOnUiThread(SearchActivity.this::handleConnectivityChanged);
            }

            @Override
            public void onCapabilitiesChanged(
                    @NonNull Network network,
                    @NonNull NetworkCapabilities networkCapabilities) {
                // Validation can arrive after onAvailable (e.g. moving off a captive portal).
                runOnUiThread(SearchActivity.this::handleConnectivityChanged);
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
        if (!nowOnline) {
            cancelOnlineLoading(sourceField);
            cancelOnlineLoading(destinationField);
        } else {
            Snackbar.make(binding.getRoot(), R.string.search_network_restored,
                    Snackbar.LENGTH_LONG).show();
        }
        updateConnectivityUi();
        refreshVisibleSuggestions();
    }

    private static void cancelOnlineLoading(@NonNull EndpointFieldUi field) {
        if (field.onlineLoading) {
            field.generation++;
            field.onlineLoading = false;
            field.onlineSearched = false;
            field.onlineError = null;
            field.onlineResults = Collections.emptyList();
        }
    }

    private void updateConnectivityUi() {
        // The top app bar stays clean (no online status pill); the offline lookup notice is
        // still driven by the real network state.
        binding.offlineNotice.setVisibility(networkAvailable ? View.GONE : View.VISIBLE);
    }

    // ---------------------------------------------------------------------------------------
    // Local data
    // ---------------------------------------------------------------------------------------

    private void refreshLocalData() {
        final int generation = ++localDataGeneration;
        executors.diskIO().execute(() -> {
            SearchLocalData loadedData = SearchLocalData.empty();
            try {
                loadedData = SearchResultsActivity.loadLocalData(database);
            } catch (RuntimeException ignored) {
                // Keep an honest empty snapshot if local DB reads fail.
            }
            SavedRouteSeed.Document catalogue = null;
            try {
                catalogue = SavedRouteSeed.load(getApplicationContext().getAssets());
            } catch (IOException | RuntimeException ignored) {
                catalogue = null;
            }
            final SearchLocalData snapshot = loadedData;
            final SearchLocalIndex index = new SearchLocalIndex(snapshot.stops, catalogue);
            executors.mainThread().execute(() -> {
                if (binding == null || isFinishing() || isDestroyed()
                        || generation != localDataGeneration) {
                    return;
                }
                localData = snapshot;
                localIndex = index;
                localDataLoaded = true;
                onLocalDataLoaded();
            });
        });
    }

    private void onLocalDataLoaded() {
        if (sourceField != null && sourceField.suggestions.getVisibility() == View.VISIBLE) {
            renderFieldSuggestions(sourceField);
        }
        if (destinationField != null
                && destinationField.suggestions.getVisibility() == View.VISIBLE) {
            renderFieldSuggestions(destinationField);
        }
        String busQuery = textOf(binding.etBusLookup);
        if (!busQuery.trim().isEmpty()) {
            renderBusResults(busQuery);
        }
        renderRecentSearches();
    }

    // ---------------------------------------------------------------------------------------
    // Endpoint autocomplete
    // ---------------------------------------------------------------------------------------

    private void attachField(@NonNull EndpointFieldUi field, boolean isSource) {
        field.input.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                if (suppressTextWatcher) {
                    return;
                }
                String text = s != null ? s.toString() : "";
                if (isSource) {
                    formState.editSourceText(text);
                } else {
                    formState.editDestinationText(text);
                }
                hideValidation();
                updateClearButtons();
                field.cancelOnlineState();
                activeField = field;
                hideOtherSuggestions(field);
                if (text.trim().isEmpty()) {
                    hideFieldSuggestions(field);
                } else {
                    renderFieldSuggestions(field);
                }
            }
        });

        field.input.setOnFocusChangeListener((v, hasFocus) -> {
            if (suppressTextWatcher) {
                return;
            }
            if (hasFocus) {
                activeField = field;
                hideOtherSuggestions(field);
                if (!textOf(field.input).trim().isEmpty()) {
                    showFieldSuggestions(field);
                } else {
                    hideFieldSuggestions(field);
                }
            }
        });

        field.input.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                String query = textOf(field.input).trim();
                if (!query.isEmpty()) {
                    activeField = field;
                    hideOtherSuggestions(field);
                    if (!networkAvailable) {
                        renderFieldSuggestions(field);
                    } else {
                        triggerOnlineSearch(field, query, true);
                    }
                }
                return true;
            }
            return false;
        });

        field.clearButton.setOnClickListener(v -> clearField(field, isSource));
    }

    private void clearField(@NonNull EndpointFieldUi field, boolean isSource) {
        if (isSource) {
            formState.clearSource();
        } else {
            formState.clearDestination();
        }
        setInputText(field.input, "");
        field.cancelOnlineState();
        hideFieldSuggestions(field);
        hideValidation();
        updateClearButtons();
        field.input.requestFocus();
    }

    private void selectEndpoint(@NonNull EndpointFieldUi field,
                                @NonNull SearchEndpoint endpoint) {
        if (field == sourceField) {
            formState.selectSource(endpoint);
        } else {
            formState.selectDestination(endpoint);
        }
        // A late online response must not reopen suggestions after the user selected a place.
        field.cancelOnlineState();
        setInputText(field.input, endpoint.label);
        hideFieldSuggestions(field);
        hideOtherSuggestions(field);
        hideValidation();
        updateClearButtons();
    }

    private void renderFieldVisibilityForSelected(@NonNull EndpointFieldUi field) {
        SearchEndpoint selected = field == sourceField
                ? formState.getSourceEndpoint() : formState.getDestinationEndpoint();
        if (selected != null) {
            setInputText(field.input, selected.label);
        }
    }

    private void showFieldSuggestions(@NonNull EndpointFieldUi field) {
        if (textOf(field.input).trim().isEmpty()) {
            hideFieldSuggestions(field);
            return;
        }
        renderFieldSuggestions(field);
    }

    private void renderFieldSuggestions(@NonNull EndpointFieldUi field) {
        if (binding == null) {
            return;
        }
        String query = textOf(field.input).trim();
        if (query.isEmpty()) {
            hideFieldSuggestions(field);
            return;
        }
        LinearLayout panel = field.suggestions;
        panel.removeAllViews();
        panel.setVisibility(View.VISIBLE);

        SearchLocalIndex index = localIndex;
        List<SearchEndpoint> localMatches = index != null
                ? index.search(query) : Collections.emptyList();
        List<SearchEndpoint> onlineMatches =
                field.onlineSearched && query.equalsIgnoreCase(field.onlineQuery)
                        ? field.onlineResults : Collections.emptyList();
        List<SearchEndpoint> merged =
                SearchAutocompleteEngine.merge(localMatches, onlineMatches);

        if (field.onlineLoading) {
            addMessageRow(panel, getString(R.string.search_suggestion_loading),
                    true, false);
        } else if (index == null) {
            addMessageRow(panel, getString(R.string.search_suggestion_loading_local),
                    true, false);
        }

        SearchEndpoint selected = field == sourceField
                ? formState.getSourceEndpoint() : formState.getDestinationEndpoint();
        for (SearchEndpoint candidate : merged) {
            addSuggestionRow(panel, field, candidate, selected);
        }

        if (!networkAvailable) {
            if (index != null && merged.isEmpty() && !field.onlineLoading) {
                addMessageRow(panel, getString(R.string.search_suggestion_no_offline, query),
                        false, false);
            } else {
                addMessageRow(panel, getString(R.string.search_suggestion_offline_footer),
                        false, false);
            }
            return;
        }

        if (field.onlineError != null) {
            addMessageRow(panel, field.onlineError, false, true);
        }
        if (field.onlineSearched && !field.onlineLoading && field.onlineError == null) {
            if (field.onlineResults.isEmpty()) {
                if (merged.isEmpty()) {
                    addMessageRow(panel,
                            getString(R.string.search_suggestion_no_matches, query),
                            false, false);
                } else {
                    addMessageRow(panel,
                            getString(R.string.search_suggestion_no_online_matches, query),
                            false, false);
                }
            } else if (!merged.isEmpty()) {
                addMessageRow(panel,
                        getString(R.string.search_suggestion_online_footer),
                        false, false);
            }
        } else if (!field.onlineSearched && !field.onlineLoading
                && index != null && merged.isEmpty()) {
            addMessageRow(panel, getString(R.string.search_suggestion_no_local),
                    false, false);
        }

        if (!field.onlineLoading) {
            int actionRes = field.onlineSearched
                    ? R.string.search_suggestion_online_retry
                    : R.string.search_suggestion_search_online;
            addOnlineActionRow(panel, getString(actionRes, query), field, query);
        }
    }

    private void addSuggestionRow(@NonNull LinearLayout panel,
                                  @NonNull EndpointFieldUi field,
                                  @NonNull SearchEndpoint endpoint,
                                  @Nullable SearchEndpoint selected) {
        ItemSearchSuggestionBinding row = ItemSearchSuggestionBinding.inflate(
                LayoutInflater.from(this), panel, false);
        row.tvSuggestionLabel.setText(endpoint.label);
        String meta = endpoint.secondaryLabel;
        row.tvSuggestionMeta.setText(meta);
        row.tvSuggestionMeta.setVisibility(meta.trim().isEmpty() ? View.GONE : View.VISIBLE);
        boolean isSelected = selected != null && selected.samePlaceAs(endpoint);
        // Design: unselected stop name is body-md regular; the selected row uses medium.
        Typeface labelTypeface = isSelected ? mediumTypeface : regularTypeface;
        if (labelTypeface != null) {
            row.tvSuggestionLabel.setTypeface(labelTypeface);
        }
        row.ivSuggestionCheck.setVisibility(isSelected ? View.VISIBLE : View.GONE);
        if (isSelected) {
            row.suggestionRoot.setBackgroundResource(R.drawable.bg_search_selected_row);
        } else {
            row.suggestionRoot.setBackgroundResource(R.drawable.bg_search_option_row);
        }
        row.suggestionRoot.setContentDescription(isSelected
                ? endpoint.label + ", " + getString(R.string.search_suggestion_selected)
                : endpoint.label);
        row.suggestionRoot.setOnClickListener(v -> selectEndpoint(field, endpoint));
        addWithDivider(panel, row.getRoot());
    }

    private void addOnlineActionRow(@NonNull LinearLayout panel,
                                    @NonNull String label,
                                    @NonNull EndpointFieldUi field,
                                    @NonNull String query) {
        ItemSearchSuggestionBinding row = ItemSearchSuggestionBinding.inflate(
                LayoutInflater.from(this), panel, false);
        row.tvSuggestionLabel.setText(label);
        if (mediumTypeface != null) {
            row.tvSuggestionLabel.setTypeface(mediumTypeface);
        }
        row.tvSuggestionLabel.setTextColor(ContextCompat.getColor(this, R.color.rt_primary));
        row.tvSuggestionMeta.setVisibility(View.GONE);
        row.ivSuggestionCheck.setVisibility(View.GONE);
        row.suggestionRoot.setBackgroundResource(R.drawable.bg_search_option_row);
        row.suggestionRoot.setOnClickListener(v -> triggerOnlineSearch(field, query, true));
        addWithDivider(panel, row.getRoot());
    }

    private void addMessageRow(@NonNull LinearLayout panel,
                               @NonNull String message,
                               boolean showProgress,
                               boolean errorTone) {
        ItemSearchSuggestionMessageBinding row = ItemSearchSuggestionMessageBinding.inflate(
                LayoutInflater.from(this), panel, false);
        ProgressBar progress = row.progressSuggestion;
        progress.setVisibility(showProgress ? View.VISIBLE : View.GONE);
        row.tvSuggestionMessage.setText(message);
        if (errorTone) {
            row.tvSuggestionMessage.setTextColor(
                    ContextCompat.getColor(this, R.color.rt_error_text));
        }
        addWithDivider(panel, row.getRoot());
    }

    private void addWithDivider(@NonNull LinearLayout parent, @NonNull View child) {
        if (parent.getChildCount() > 0) {
            View divider = new View(this);
            divider.setLayoutParams(new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, dp(1)));
            divider.setBackgroundColor(
                    ContextCompat.getColor(this, R.color.rt_outline_variant));
            parent.addView(divider);
        }
        parent.addView(child);
    }

    private void hideFieldSuggestions(@NonNull EndpointFieldUi field) {
        if (field.suggestions != null) {
            field.suggestions.setVisibility(View.GONE);
        }
    }

    private void hideOtherSuggestions(@NonNull EndpointFieldUi field) {
        if (field != sourceField) {
            hideFieldSuggestions(sourceField);
        }
        if (field != destinationField) {
            hideFieldSuggestions(destinationField);
        }
    }

    private void hideAllSuggestions() {
        hideFieldSuggestions(sourceField);
        hideFieldSuggestions(destinationField);
    }

    private void refreshVisibleSuggestions() {
        if (binding == null) {
            return;
        }
        if (sourceField.suggestions.getVisibility() == View.VISIBLE) {
            renderFieldSuggestions(sourceField);
        }
        if (destinationField.suggestions.getVisibility() == View.VISIBLE) {
            renderFieldSuggestions(destinationField);
        }
    }

    // ---------------------------------------------------------------------------------------
    // Online place lookup (explicit user submit only)
    // ---------------------------------------------------------------------------------------

    private void triggerOnlineSearch(@NonNull EndpointFieldUi field,
                                     @NonNull String query,
                                     boolean announceLoading) {
        if (query.trim().isEmpty()) {
            return;
        }
        if (!isNetworkCurrentlyOnline()) {
            networkAvailable = false;
            updateConnectivityUi();
            renderFieldSuggestions(field);
            return;
        }
        networkAvailable = true;
        updateConnectivityUi();
        field.cancelOnlineState();
        final int requestGeneration = ++field.generation;
        field.onlineLoading = true;
        field.onlineSearched = false;
        field.onlineError = null;
        field.onlineQuery = query;
        field.onlineResults = Collections.emptyList();
        renderFieldSuggestions(field);

        executors.networkIO().execute(() -> {
            MapResult<List<PlaceCandidate>> result =
                    mapProvider.searchPlaces(query, null, null);
            executors.mainThread().execute(() -> {
                if (binding == null || isFinishing() || isDestroyed()
                        || requestGeneration != field.generation) {
                    return;
                }
                field.onlineLoading = false;
                if (result.isSuccess() && result.data != null) {
                    List<SearchEndpoint> converted = new ArrayList<>();
                    for (PlaceCandidate candidate : result.data) {
                        if (candidate == null) {
                            continue;
                        }
                        SearchEndpoint endpoint = SearchEndpoint.fromPlaceCandidate(candidate);
                        if (endpoint.isValid()) {
                            converted.add(endpoint);
                        }
                    }
                    field.onlineSearched = true;
                    if (!result.data.isEmpty() && converted.isEmpty()) {
                        // Non-empty payload with no usable/mapped candidate is invalid data,
                        // not an honest "no results" response.
                        field.onlineError = getString(R.string.search_error_invalid_response);
                        field.onlineResults = Collections.emptyList();
                    } else {
                        field.onlineError = null;
                        field.onlineResults = Collections.unmodifiableList(converted);
                    }
                } else {
                    if (result.status == MapResult.Status.NETWORK_OFFLINE
                            || !isNetworkCurrentlyOnline()) {
                        networkAvailable = isNetworkCurrentlyOnline();
                    }
                    field.onlineSearched = true;
                    field.onlineResults = Collections.emptyList();
                    MapResult.Status failureStatus = result.status == MapResult.Status.SUCCESS
                            ? MapResult.Status.INVALID_RESPONSE : result.status;
                    field.onlineError = describeMapFailure(failureStatus);
                }
                updateConnectivityUi();
                renderFieldSuggestions(field);
            });
        });
    }

    @NonNull
    private String describeMapFailure(@NonNull MapResult.Status status) {
        int resId;
        switch (status) {
            case NETWORK_OFFLINE:
                resId = R.string.search_error_offline;
                break;
            case RATE_LIMITED:
                resId = R.string.search_error_rate_limited;
                break;
            case SERVER_ERROR:
                resId = R.string.search_error_server;
                break;
            case TIMEOUT:
                resId = R.string.search_error_timeout;
                break;
            case INVALID_RESPONSE:
                resId = R.string.search_error_invalid_response;
                break;
            case HTTP_NOT_ACCEPTABLE:
                resId = R.string.search_error_not_acceptable;
                break;
            case NO_ROUTE:
            case INVALID_INPUT:
            default:
                resId = R.string.search_error_generic;
                break;
        }
        return getString(resId);
    }

    // ---------------------------------------------------------------------------------------
    // Bus lookup, recent searches, validation and submit
    // ---------------------------------------------------------------------------------------

    private void attachBusLookup() {
        binding.etBusLookup.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                updateClearButtons();
                renderBusResults(s != null ? s.toString() : "");
            }
        });
        binding.btnClearBus.setOnClickListener(v -> {
            binding.etBusLookup.setText("");
            binding.etBusLookup.requestFocus();
        });
        binding.etBusLookup.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                hideKeyboard();
                return true;
            }
            return false;
        });
    }

    private void renderBusResults(@NonNull String rawQuery) {
        if (binding == null) {
            return;
        }
        String query = rawQuery.trim();
        LinearLayout panel = binding.busLookupResults;
        panel.removeAllViews();
        if (query.isEmpty()) {
            panel.setVisibility(View.GONE);
            return;
        }
        panel.setVisibility(View.VISIBLE);
        if (!localDataLoaded) {
            addMessageRow(panel, getString(R.string.search_bus_loading), true, false);
            return;
        }
        List<SearchBusLookup.BusMatch> matches = SearchBusLookup.match(localData, query);
        if (matches.isEmpty()) {
            TextView message = ItemSearchBusMessageBinding.inflate(
                    LayoutInflater.from(this), panel, false).getRoot();
            message.setText(getString(R.string.search_bus_no_match, query));
            panel.addView(message);
            return;
        }
        for (SearchBusLookup.BusMatch match : matches) {
            ItemSearchBusResultBinding row = ItemSearchBusResultBinding.inflate(
                    LayoutInflater.from(this), panel, false);
            row.tvBusResultName.setText(match.label);
            if (mediumTypeface != null) {
                row.tvBusResultName.setTypeface(mediumTypeface);
            }
            row.tvBusResultRoutes.setText(match.routes.isEmpty()
                    ? getString(R.string.search_bus_no_linked_route_short)
                    : match.routesSummary());
            row.busResultRoot.setOnClickListener(v -> openBusRouteContext(match));
            addWithDivider(panel, row.getRoot());
        }
    }

    private void openBusRouteContext(@NonNull SearchBusLookup.BusMatch match) {
        if (match.routes.isEmpty()) {
            Snackbar.make(binding.getRoot(),
                    R.string.search_bus_no_linked_route_message, Snackbar.LENGTH_SHORT).show();
            return;
        }
        if (match.routes.size() == 1) {
            openRouteContext(match.routes.get(0).routeId);
            return;
        }
        String[] labels = new String[match.routes.size()];
        for (int i = 0; i < match.routes.size(); i++) {
            labels[i] = match.routes.get(i).label;
        }
        new MaterialAlertDialogBuilder(this)
                .setTitle(getString(R.string.search_bus_route_picker_title, match.label))
                .setItems(labels, (dialog, which) -> {
                    if (which >= 0 && which < match.routes.size()) {
                        openRouteContext(match.routes.get(which).routeId);
                    }
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void openRouteContext(@NonNull String routeId) {
        // Opens the saved route context only; live tracking still requires explicit Start.
        Intent intent = new Intent(this, TimelineActivity.class);
        intent.putExtra(TimelineActivity.EXTRA_ROUTE_ID, routeId);
        startActivity(intent);
    }

    private void attachRecentAndSubmitActions() {
        binding.btnFindBuses.setOnClickListener(v -> attemptSubmit());
        binding.btnClearRecent.setOnClickListener(v -> {
            recentSearches.clear();
            prefs.clearRecentSearchJson();
            renderRecentSearches();
        });
        binding.btnSwap.setOnClickListener(v -> swapEndpoints());
        binding.btnSavedRoutes.setOnClickListener(v ->
                navigateToMainTab(R.id.nav_routes));
    }

    private void swapEndpoints() {
        formState.swap();
        setInputText(binding.etSource, formState.getSourceText());
        setInputText(binding.etDestination, formState.getDestinationText());
        sourceField.cancelOnlineState();
        destinationField.cancelOnlineState();
        hideAllSuggestions();
        hideValidation();
        updateClearButtons();
    }

    private void renderRecentSearches() {
        if (binding == null) {
            return;
        }
        LinearLayout list = binding.recentSearchesList;
        list.removeAllViews();
        if (recentSearches.isEmpty()) {
            list.setVisibility(View.GONE);
            binding.btnClearRecent.setVisibility(View.GONE);
            binding.tvRecentEmpty.setVisibility(View.VISIBLE);
            return;
        }
        list.setVisibility(View.VISIBLE);
        binding.btnClearRecent.setVisibility(View.VISIBLE);
        binding.tvRecentEmpty.setVisibility(View.GONE);

        for (RecentSearch recent : recentSearches) {
            ItemSearchRecentBinding row = ItemSearchRecentBinding.inflate(
                    LayoutInflater.from(this), list, false);
            row.tvRecentLabel.setText(recent.label());
            if (mediumTypeface != null) {
                row.tvRecentLabel.setTypeface(mediumTypeface);
            }
            int count = SearchBusLookup.countBusesForEndpoints(
                    localData, recent.source, recent.destination);
            if (count > 0) {
                row.tvRecentMeta.setText(getResources().getQuantityString(
                        R.plurals.search_recent_saved_bus_count, count, count));
            } else {
                row.tvRecentMeta.setText(R.string.search_recent_saved_lookup);
            }
            row.recentRoot.setOnClickListener(v -> restoreRecentAndSubmit(recent));
            addWithDivider(list, row.getRoot());
        }
    }

    private void restoreRecentAndSubmit(@NonNull RecentSearch recent) {
        formState.restore(recent.source, recent.destination);
        setInputText(binding.etSource, formState.getSourceText());
        setInputText(binding.etDestination, formState.getDestinationText());
        sourceField.cancelOnlineState();
        destinationField.cancelOnlineState();
        hideAllSuggestions();
        hideValidation();
        updateClearButtons();
        attemptSubmit();
    }

    private void attemptSubmit() {
        int sourceMatches = countCandidates(sourceField);
        int destMatches = countCandidates(destinationField);
        SearchFormState.ValidationResult result =
                formState.validate(sourceMatches, destMatches);
        if (!result.isValid()) {
            showValidation(result);
            return;
        }
        SearchEndpoint source = formState.getSourceEndpoint();
        SearchEndpoint destination = formState.getDestinationEndpoint();
        if (source == null || destination == null) {
            showValidation(formState.validate());
            return;
        }
        hideValidation();
        hideAllSuggestions();
        hideKeyboard();
        recordRecentSearch(source, destination);
        startActivity(SearchResultsActivity.createIntent(
                this, source, destination, selectedTabId));
    }

    private int countCandidates(@NonNull EndpointFieldUi field) {
        String query = textOf(field.input).trim();
        if (query.isEmpty()) {
            return 0;
        }
        List<SearchEndpoint> localMatches = localIndex != null
                ? localIndex.search(query, Integer.MAX_VALUE)
                : Collections.emptyList();
        List<SearchEndpoint> onlineMatches =
                field.onlineSearched && query.equalsIgnoreCase(field.onlineQuery)
                        ? field.onlineResults : Collections.emptyList();
        return SearchAutocompleteEngine.merge(localMatches, onlineMatches).size();
    }

    private void recordRecentSearch(@NonNull SearchEndpoint source,
                                    @NonNull SearchEndpoint destination) {
        RecentSearch recent = new RecentSearch(source, destination);
        List<RecentSearch> updated = SearchRecentHistory.add(recentSearches, recent);
        recentSearches.clear();
        recentSearches.addAll(updated);
        prefs.setRecentSearchJson(RecentSearchCodec.encode(recentSearches));
        renderRecentSearches();
    }

    private void showValidation(@NonNull SearchFormState.ValidationResult result) {
        int resId;
        switch (result.code) {
            case BOTH_BLANK:
                resId = R.string.search_validation_both_blank;
                break;
            case SOURCE_BLANK:
                resId = R.string.search_validation_source_blank;
                break;
            case DEST_BLANK:
                resId = R.string.search_validation_dest_blank;
                break;
            case SOURCE_AMBIGUOUS:
                resId = R.string.search_validation_source_ambiguous;
                break;
            case DEST_AMBIGUOUS:
                resId = R.string.search_validation_dest_ambiguous;
                break;
            case SOURCE_UNRESOLVED:
                resId = R.string.search_validation_source_unresolved;
                break;
            case DEST_UNRESOLVED:
                resId = R.string.search_validation_dest_unresolved;
                break;
            case SAME_ENDPOINT:
                resId = R.string.search_validation_same_endpoint;
                break;
            case OK:
            default:
                hideValidation();
                return;
        }
        binding.tvValidationMessage.setText(resId);
        binding.tvValidationMessage.setVisibility(View.VISIBLE);
        if (result.field == SearchFormState.Field.SOURCE) {
            binding.etSource.requestFocus();
        } else if (result.field == SearchFormState.Field.DEST) {
            binding.etDestination.requestFocus();
        } else if (result.code == SearchFormState.ValidationCode.SAME_ENDPOINT) {
            binding.etDestination.requestFocus();
        }
    }

    private void hideValidation() {
        if (binding != null) {
            binding.tvValidationMessage.setVisibility(View.GONE);
        }
    }

    private void updateClearButtons() {
        if (binding == null) {
            return;
        }
        binding.btnClearSource.setVisibility(
                textOf(binding.etSource).trim().isEmpty() ? View.GONE : View.VISIBLE);
        binding.btnClearDestination.setVisibility(
                textOf(binding.etDestination).trim().isEmpty() ? View.GONE : View.VISIBLE);
        binding.btnClearBus.setVisibility(
                textOf(binding.etBusLookup).trim().isEmpty() ? View.GONE : View.VISIBLE);
    }

    private void setInputText(@NonNull EditText input, @NonNull String text) {
        suppressTextWatcher = true;
        try {
            input.setText(text);
            input.setSelection(input.getText() != null ? input.getText().length() : 0);
        } finally {
            suppressTextWatcher = false;
        }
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

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    @NonNull
    private static String textOf(@Nullable EditText input) {
        if (input == null || input.getText() == null) {
            return "";
        }
        return input.getText().toString();
    }

    private static int validTabId(int tabId) {
        if (tabId == R.id.nav_home || tabId == R.id.nav_history
                || tabId == R.id.nav_routes) {
            return tabId;
        }
        return R.id.nav_home;
    }

    @Nullable
    private static SearchEndpoint readEndpoint(@NonNull Bundle bundle, @NonNull String key) {
        Object raw = bundle.getSerializable(key);
        if (raw instanceof SearchEndpoint) {
            SearchEndpoint endpoint = (SearchEndpoint) raw;
            return endpoint.isValid() ? endpoint : null;
        }
        return null;
    }
}
