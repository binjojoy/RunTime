package com.titandev.runtime.ui.history;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.DividerItemDecoration;
import androidx.recyclerview.widget.LinearLayoutManager;

import com.titandev.runtime.MainActivity;
import com.titandev.runtime.R;
import com.titandev.runtime.RunTimeApplication;
import com.titandev.runtime.data.local.AppDatabase;
import com.titandev.runtime.data.local.model.TripHistoryRow;
import com.titandev.runtime.databinding.FragmentHistoryBinding;
import com.titandev.runtime.ui.RunTimeTypography;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * History tab showing completed local trips and local filter pills.
 */
public class HistoryFragment extends Fragment {

    private FragmentHistoryBinding binding;
    private TripHistoryAdapter adapter;

    private List<TripHistoryRow> allRows = Collections.emptyList();
    private HistoryFilter.Mode filterMode = HistoryFilter.Mode.ALL;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        binding = FragmentHistoryBinding.inflate(inflater, container, false);
        return binding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        binding.topBar.tvHeaderTitle.setText(R.string.history_title);
        RunTimeTypography.apply(binding.topBar.tvHeaderTitle,
                R.font.dm_sans_medium, 22f, 28f, -0.018f, false);
        binding.topBar.tvHeaderSubtitle.setTextAppearance(R.style.TextAppearance_RunTime_NumSm);
        RunTimeTypography.apply(binding.topBar.tvHeaderSubtitle,
                R.font.ibm_plex_sans_regular, 12f, 16f, 0f, true);
        binding.topBar.tvHeaderSubtitle.setText(R.string.history_header_summary_empty);
        binding.topBar.tvHeaderSubtitle.setVisibility(View.VISIBLE);

        adapter = new TripHistoryAdapter(row -> {
            if (row.trip == null) {
                return;
            }
            startActivity(TripDetailActivity.createIntent(
                    requireContext(), row.trip.tripId));
        });
        binding.rvTrips.setLayoutManager(new LinearLayoutManager(requireContext()));
        DividerItemDecoration divider = new DividerItemDecoration(
                requireContext(), DividerItemDecoration.VERTICAL);
        divider.setDrawable(ContextCompat.getDrawable(
                requireContext(), R.drawable.bg_history_list_divider));
        binding.rvTrips.addItemDecoration(divider);
        binding.rvTrips.setAdapter(adapter);

        filterMode = HistoryFilter.Mode.ALL;
        binding.chipGroupHistoryFilter.check(R.id.chip_filter_all);
        binding.chipGroupHistoryFilter.setOnCheckedStateChangeListener((group, checkedIds) -> {
            int checkedId = checkedIds.isEmpty()
                    ? R.id.chip_filter_all : checkedIds.get(0);
            HistoryFilter.Mode newMode;
            if (checkedId == R.id.chip_filter_on_time) {
                newMode = HistoryFilter.Mode.ON_TIME;
            } else if (checkedId == R.id.chip_filter_delayed) {
                newMode = HistoryFilter.Mode.DELAYED;
            } else {
                newMode = HistoryFilter.Mode.ALL;
            }
            if (newMode != filterMode) {
                filterMode = newMode;
                renderHistory(allRows);
            }
        });

        binding.btnResetFilter.setOnClickListener(v ->
                binding.chipGroupHistoryFilter.check(R.id.chip_filter_all));
        binding.btnChooseRoute.setOnClickListener(v ->
                startActivity(MainActivity.createTabIntent(requireContext(), R.id.nav_routes)));

        AppDatabase db = ((RunTimeApplication) requireActivity().getApplication()).getDatabase();
        db.tripDao().observeCompletedTripHistory().observe(getViewLifecycleOwner(), this::renderHistory);
    }

    private void renderHistory(@Nullable List<TripHistoryRow> rows) {
        if (binding == null) {
            return;
        }
        allRows = rows != null ? rows : Collections.emptyList();

        int tripCount = 0;
        int onTimeCount = 0;
        int delayedCount = 0;
        for (TripHistoryRow row : allRows) {
            if (row == null || row.trip == null) {
                continue;
            }
            tripCount++;
            if (HistoryFilter.countsAsOnTime(row.trip)) {
                onTimeCount++;
            } else if (HistoryFilter.countsAsDelayed(row.trip)) {
                delayedCount++;
            }
        }
        binding.topBar.tvHeaderSubtitle.setText(tripCount == 0
                ? getString(R.string.history_header_summary_empty)
                : getString(R.string.history_header_summary_format,
                        tripCount, onTimeCount, delayedCount));

        boolean empty = tripCount == 0;
        binding.historyFilterScroll.setVisibility(empty ? View.GONE : View.VISIBLE);
        if (empty) {
            adapter.submitList(new ArrayList<>());
            binding.historyListScroll.setVisibility(View.GONE);
            binding.filterEmptyCard.setVisibility(View.GONE);
            binding.emptyStateCard.setVisibility(View.VISIBLE);
            return;
        }

        binding.emptyStateCard.setVisibility(View.GONE);
        binding.chipFilterAll.setText(
                getString(R.string.history_filter_all_count, allRows.size()));

        List<TripHistoryRow> filtered = new ArrayList<>();
        for (TripHistoryRow row : allRows) {
            if (HistoryFilter.matches(row, filterMode)) {
                filtered.add(row);
            }
        }

        if (filtered.isEmpty()) {
            adapter.submitList(new ArrayList<>());
            binding.historyListScroll.setVisibility(View.GONE);
            binding.filterEmptyCard.setVisibility(View.VISIBLE);
        } else {
            binding.filterEmptyCard.setVisibility(View.GONE);
            binding.historyListScroll.setVisibility(View.VISIBLE);
            adapter.submitList(new ArrayList<>(filtered));
        }
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        binding = null;
    }
}
