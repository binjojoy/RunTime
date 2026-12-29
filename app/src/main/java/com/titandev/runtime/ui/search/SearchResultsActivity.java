package com.titandev.runtime.ui.search;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;

import androidx.activity.EdgeToEdge;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.titandev.runtime.R;
import com.titandev.runtime.RunTimeApplication;
import com.titandev.runtime.data.local.AppDatabase;
import com.titandev.runtime.data.local.AppExecutors;
import com.titandev.runtime.databinding.ActivitySearchResultsBinding;

/**
 * Navigation host for the selected source/destination endpoints passed by Search.
 * Full "Available buses" UI-06 content is implemented in its own prompt; this host keeps the
 * real endpoint handoff and local saved-bus lookup honest without starting a live trip.
 */
public class SearchResultsActivity extends AppCompatActivity {

    public static final String EXTRA_SOURCE_ENDPOINT = "search_source_endpoint";
    public static final String EXTRA_DESTINATION_ENDPOINT = "search_destination_endpoint";
    public static final String EXTRA_SELECTED_TAB = "search_selected_tab";

    private ActivitySearchResultsBinding binding;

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

        ViewCompat.setOnApplyWindowInsetsListener(binding.searchResultsRoot, (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            binding.searchResultsContent.setPadding(
                    binding.searchResultsContent.getPaddingLeft() + systemBars.left,
                    binding.searchResultsContent.getPaddingTop() + systemBars.top,
                    binding.searchResultsContent.getPaddingRight() + systemBars.right,
                    binding.searchResultsContent.getPaddingBottom() + systemBars.bottom);
            return insets;
        });

        android.graphics.Typeface mediumTypeface =
                androidx.core.content.res.ResourcesCompat.getFont(
                        this, R.font.dm_sans_medium);
        if (mediumTypeface != null) {
            binding.tvResultsRoute.setTypeface(mediumTypeface);
            binding.topBar.tvHeaderTitle.setTypeface(mediumTypeface);
        }
        binding.topBar.tvHeaderTitle.setText(R.string.search_results_title);
        binding.topBar.btnBack.setOnClickListener(v -> finish());
        binding.topBar.btnHeaderAction.setVisibility(android.view.View.VISIBLE);
        binding.topBar.btnHeaderAction.setImageResource(R.drawable.ic_search);
        binding.topBar.btnHeaderAction.setContentDescription(
                getString(R.string.search_results_open_search));
        binding.topBar.btnHeaderAction.setOnClickListener(v -> {
            int selectedTab = getIntent().getIntExtra(EXTRA_SELECTED_TAB, R.id.nav_home);
            startActivity(SearchActivity.createIntent(this, selectedTab));
        });

        SearchEndpoint source = readEndpoint(getIntent(), EXTRA_SOURCE_ENDPOINT);
        SearchEndpoint destination = readEndpoint(getIntent(), EXTRA_DESTINATION_ENDPOINT);
        if (source == null || destination == null) {
            binding.tvResultsRoute.setText(R.string.search_results_missing_endpoints);
            binding.tvResultsSummary.setText("");
            return;
        }
        binding.tvResultsRoute.setText(source.label + " \u2192 " + destination.label);

        RunTimeApplication app = (RunTimeApplication) getApplication();
        AppDatabase database = app.getDatabase();
        AppExecutors executors = app.getExecutors();
        executors.diskIO().execute(() -> {
            SearchLocalData snapshot = loadLocalData(database);
            int count = SearchBusLookup.countBusesForEndpoints(snapshot, source, destination);
            executors.mainThread().execute(() -> {
                if (binding == null || isFinishing() || isDestroyed()) {
                    return;
                }
                if (count > 0) {
                    binding.tvResultsSummary.setText(
                            getString(R.string.search_results_count_format, count));
                } else {
                    binding.tvResultsSummary.setText(R.string.search_results_empty);
                }
            });
        });
    }

    @Nullable
    private static SearchEndpoint readEndpoint(@Nullable Intent intent, @NonNull String extra) {
        if (intent == null) {
            return null;
        }
        java.io.Serializable raw = intent.getSerializableExtra(extra);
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
                database.routeDao().getAllRouteStopsSync());
    }
}
