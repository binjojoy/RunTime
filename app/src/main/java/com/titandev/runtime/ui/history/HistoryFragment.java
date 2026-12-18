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

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * History tab showing completed local trips and a compact aggregate summary.
 */
public class HistoryFragment extends Fragment {

    private FragmentHistoryBinding binding;
    private TripHistoryAdapter adapter;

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

        adapter = new TripHistoryAdapter(row -> {
            if (row.trip == null) {
                return;
            }
            TripDetailBottomSheet.newInstance(row.trip.tripId)
                    .show(getParentFragmentManager(), "trip_detail");
        });
        binding.rvTrips.setLayoutManager(new LinearLayoutManager(requireContext()));
        binding.rvTrips.setAdapter(adapter);

        AppDatabase db = ((RunTimeApplication) requireActivity().getApplication()).getDatabase();
        db.tripDao().observeCompletedTripHistory().observe(getViewLifecycleOwner(), this::renderHistory);
    }

    private void renderHistory(@Nullable List<TripHistoryRow> rows) {
        if (binding == null) {
            return;
        }
        List<TripHistoryRow> safeRows = rows != null ? rows : Collections.emptyList();
        adapter.submitList(new ArrayList<>(safeRows));

        boolean empty = safeRows.isEmpty();
        binding.emptyStateCard.setVisibility(empty ? View.VISIBLE : View.GONE);
        binding.rvTrips.setVisibility(empty ? View.GONE : View.VISIBLE);
        binding.historySummaryCard.setVisibility(empty ? View.GONE : View.VISIBLE);
        if (empty) {
            return;
        }

        long totalMovingSec = 0L;
        double speedSum = 0.0;
        int speedCount = 0;
        for (TripHistoryRow row : safeRows) {
            if (row == null || row.trip == null) {
                continue;
            }
            totalMovingSec += Math.max(0L, row.trip.totalMovingSec);
            if (row.trip.avgSpeedKmh > 0.0) {
                speedSum += row.trip.avgSpeedKmh;
                speedCount++;
            }
        }
        double averageSpeed = speedCount > 0 ? speedSum / speedCount : 0.0;

        binding.tvSummaryTripCount.setText(String.valueOf(safeRows.size()));
        binding.tvSummaryMoving.setText(HistoryFormats.duration(totalMovingSec));
        binding.tvSummaryAvgSpeed.setText(getString(R.string.history_speed_value_format, averageSpeed));
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        binding = null;
    }
}
