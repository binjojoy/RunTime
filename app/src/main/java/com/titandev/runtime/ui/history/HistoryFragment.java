package com.titandev.runtime.ui.history;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.LinearLayoutManager;

import com.titandev.runtime.R;
import com.titandev.runtime.RunTimeApplication;
import com.titandev.runtime.data.local.AppDatabase;
import com.titandev.runtime.data.local.model.TripHistoryRow;
import com.titandev.runtime.databinding.FragmentHistoryBinding;
import com.titandev.runtime.domain.TripAnalytics;
import com.titandev.runtime.domain.TripArrivalStatus;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * History tab showing completed local trips, local filter chips, and a compact aggregate summary.
 */
public class HistoryFragment extends Fragment {

    private static final int FILTER_ALL = 0;
    private static final int FILTER_ON_TIME = 1;
    private static final int FILTER_DELAYED = 2;

    private FragmentHistoryBinding binding;
    private TripHistoryAdapter adapter;

    private List<TripHistoryRow> allRows = Collections.emptyList();
    private int filterMode = FILTER_ALL;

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
        binding.topBar.tvHeaderSubtitle.setTextAppearance(R.style.TextAppearance_RunTime_NumSm);
        binding.topBar.tvHeaderSubtitle.setText(R.string.history_header_summary_empty);
        binding.topBar.tvHeaderSubtitle.setVisibility(View.VISIBLE);

        adapter = new TripHistoryAdapter(row -> {
            if (row.trip == null) {
                return;
            }
            TripDetailBottomSheet.newInstance(row.trip.tripId)
                    .show(getParentFragmentManager(), "trip_detail");
        });
        binding.rvTrips.setLayoutManager(new LinearLayoutManager(requireContext()));
        binding.rvTrips.setAdapter(adapter);

        filterMode = FILTER_ALL;
        binding.chipGroupHistoryFilter.check(R.id.chip_filter_all);
        binding.chipGroupHistoryFilter.setOnCheckedStateChangeListener((group, checkedIds) -> {
            int checkedId = checkedIds.isEmpty()
                    ? R.id.chip_filter_all : checkedIds.get(0);
            int newMode;
            if (checkedId == R.id.chip_filter_on_time) {
                newMode = FILTER_ON_TIME;
            } else if (checkedId == R.id.chip_filter_delayed) {
                newMode = FILTER_DELAYED;
            } else {
                newMode = FILTER_ALL;
            }
            if (newMode != filterMode) {
                filterMode = newMode;
                renderHistory(allRows);
            }
        });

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
            TripArrivalStatus arrival = TripArrivalStatus.evaluate(row.trip);
            if (arrival.isOnTime()) {
                onTimeCount++;
            } else if (arrival.isLate()) {
                delayedCount++;
            }
        }
        binding.topBar.tvHeaderSubtitle.setText(tripCount == 0
                ? getString(R.string.history_header_summary_empty)
                : getString(R.string.history_header_summary_format,
                        tripCount, onTimeCount, delayedCount));

        boolean empty = tripCount == 0;
        binding.historyFilterScroll.setVisibility(empty ? View.GONE : View.VISIBLE);
        binding.historySummaryCard.setVisibility(empty ? View.GONE : View.VISIBLE);
        if (empty) {
            adapter.submitList(new ArrayList<>());
            binding.rvTrips.setVisibility(View.GONE);
            showEmptyState(R.string.history_empty_title, R.string.history_empty_body);
            return;
        }

        binding.chipFilterAll.setText(
                getString(R.string.history_filter_all_count, allRows.size()));
        binding.chipFilterOnTime.setText(
                getString(R.string.history_filter_on_time_count, onTimeCount));
        binding.chipFilterDelayed.setText(
                getString(R.string.history_filter_delayed_count, delayedCount));

        List<TripHistoryRow> filtered = new ArrayList<>();
        for (TripHistoryRow row : allRows) {
            if (row == null || row.trip == null) {
                continue;
            }
            TripArrivalStatus arrival = TripArrivalStatus.evaluate(row.trip);
            boolean onTime = arrival.isOnTime();
            boolean delayed = arrival.isLate();
            if (filterMode == FILTER_ALL
                    || (filterMode == FILTER_ON_TIME && onTime)
                    || (filterMode == FILTER_DELAYED && delayed)) {
                filtered.add(row);
            }
        }

        renderSummary(allRows);

        if (filtered.isEmpty()) {
            adapter.submitList(new ArrayList<>());
            binding.rvTrips.setVisibility(View.GONE);
            showEmptyState(R.string.history_filter_empty_title, R.string.history_filter_empty_body);
        } else {
            binding.emptyStateCard.setVisibility(View.GONE);
            binding.rvTrips.setVisibility(View.VISIBLE);
            adapter.submitList(new ArrayList<>(filtered));
        }
    }

    private void renderSummary(@NonNull List<TripHistoryRow> rows) {
        long totalJourneySec = 0L;
        boolean hasJourneyDuration = false;
        double speedSum = 0.0;
        int speedCount = 0;
        int validTrips = 0;
        for (TripHistoryRow row : rows) {
            if (row == null || row.trip == null) {
                continue;
            }
            validTrips++;
            TripAnalytics analytics = TripAnalytics.from(row.trip, null);
            if (analytics.actualDurationSec != null) {
                totalJourneySec += analytics.actualDurationSec;
                hasJourneyDuration = true;
            }
            if (Double.isFinite(row.trip.avgSpeedKmh) && row.trip.avgSpeedKmh > 0.0) {
                speedSum += row.trip.avgSpeedKmh;
                speedCount++;
            }
        }
        double averageSpeed = speedCount > 0 ? speedSum / speedCount : 0.0;

        binding.tvSummaryTripCount.setText(String.valueOf(validTrips));
        binding.tvSummaryMoving.setText(hasJourneyDuration
                ? HistoryFormats.duration(totalJourneySec)
                : getString(R.string.history_detail_unavailable));
        binding.tvSummaryAvgSpeed.setText(speedCount > 0
                ? getString(R.string.history_speed_value_format, averageSpeed)
                : getString(R.string.history_detail_unavailable));
    }

    private void showEmptyState(int titleRes, int bodyRes) {
        binding.emptyStateCard.setVisibility(View.VISIBLE);
        binding.tvHistoryEmptyTitle.setText(titleRes);
        binding.tvHistoryEmptyBody.setText(bodyRes);
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        binding = null;
    }
}
