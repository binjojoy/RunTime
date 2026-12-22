package com.titandev.runtime.ui.history;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.recyclerview.widget.LinearLayoutManager;

import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialogFragment;
import com.titandev.runtime.R;
import com.titandev.runtime.RunTimeApplication;
import com.titandev.runtime.data.local.AppDatabase;
import com.titandev.runtime.data.local.AppExecutors;
import com.titandev.runtime.data.local.entity.BusEntity;
import com.titandev.runtime.data.local.entity.RouteEntity;
import com.titandev.runtime.data.local.entity.StopEntity;
import com.titandev.runtime.data.local.entity.TripEntity;
import com.titandev.runtime.data.local.model.StopTimeLogRow;
import com.titandev.runtime.databinding.SheetTripDetailBinding;
import com.titandev.runtime.domain.StopType;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Bottom sheet showing trip analytics and per-stop time logs for a completed trip.
 */
public class TripDetailBottomSheet extends BottomSheetDialogFragment {

    private static final String ARG_TRIP_ID = "arg_trip_id";

    private SheetTripDetailBinding binding;
    private TripStopLogAdapter adapter;

    public static TripDetailBottomSheet newInstance(long tripId) {
        TripDetailBottomSheet sheet = new TripDetailBottomSheet();
        Bundle args = new Bundle();
        args.putLong(ARG_TRIP_ID, tripId);
        sheet.setArguments(args);
        return sheet;
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        binding = SheetTripDetailBinding.inflate(inflater, container, false);
        return binding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        adapter = new TripStopLogAdapter();
        binding.rvStopLogs.setLayoutManager(new LinearLayoutManager(requireContext()));
        binding.rvStopLogs.setAdapter(adapter);
        binding.btnDetailClose.setOnClickListener(v -> dismiss());

        final int baseBottomPadding = binding.sheetRoot.getPaddingBottom();
        ViewCompat.setOnApplyWindowInsetsListener(binding.sheetRoot, (v, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(
                    v.getPaddingLeft(),
                    v.getPaddingTop(),
                    v.getPaddingRight(),
                    baseBottomPadding + bars.bottom);
            return insets;
        });

        long tripId = getArguments() != null ? getArguments().getLong(ARG_TRIP_ID, -1L) : -1L;
        if (tripId <= 0L) {
            showMissingTrip();
            return;
        }

        RunTimeApplication app = (RunTimeApplication) requireActivity().getApplication();
        AppDatabase db = app.getDatabase();
        AppExecutors executors = app.getExecutors();

        executors.diskIO().execute(() -> {
            TripEntity trip = db.tripDao().getByIdSync(tripId);
            if (trip == null) {
                executors.mainThread().execute(this::showMissingTrip);
                return;
            }
            RouteEntity route = db.routeDao().getRouteByIdSync(trip.routeId);
            BusEntity bus = trip.busId != null ? db.busDao().getByIdSync(trip.busId) : null;
            StopEntity origin = db.stopDao().getByIdSync(trip.startStopId);
            StopEntity destination = db.stopDao().getByIdSync(trip.endStopId);
            List<StopTimeLogRow> logs = db.stopTimeLogDao().getLogRowsForTripSync(tripId);

            executors.mainThread().execute(() ->
                    renderTrip(trip, route, bus, origin, destination, logs));
        });
    }

    @Override
    public void onStart() {
        super.onStart();
        if (getDialog() != null) {
            View sheet = getDialog().findViewById(com.google.android.material.R.id.design_bottom_sheet);
            if (sheet != null) {
                BottomSheetBehavior<View> behavior = BottomSheetBehavior.from(sheet);
                behavior.setSkipCollapsed(true);
                behavior.setState(BottomSheetBehavior.STATE_EXPANDED);
            }
        }
    }

    private void showMissingTrip() {
        if (binding == null) {
            return;
        }
        binding.tvDetailMissing.setVisibility(View.VISIBLE);
        binding.detailContent.setVisibility(View.GONE);
    }

    private void renderTrip(@NonNull TripEntity trip,
                            @Nullable RouteEntity route,
                            @Nullable BusEntity bus,
                            @Nullable StopEntity origin,
                            @Nullable StopEntity destination,
                            @Nullable List<StopTimeLogRow> logs) {
        if (binding == null) {
            return;
        }
        binding.tvDetailMissing.setVisibility(View.GONE);
        binding.detailContent.setVisibility(View.VISIBLE);

        String originLabel = formatStopLabel(origin);
        String destLabel = formatStopLabel(destination);
        String routeName = route != null && route.routeName != null ? route.routeName.trim() : "";
        String corridorTitle;
        if (originLabel != null && destLabel != null) {
            corridorTitle = originLabel + " \u2192 " + destLabel;
        } else if (!routeName.isEmpty()) {
            corridorTitle = routeName;
        } else {
            corridorTitle = getString(R.string.history_unknown_route);
        }
        binding.tvDetailCorridor.setText(corridorTitle);

        boolean showRouteName = !routeName.isEmpty() && !routeName.equals(corridorTitle);
        if (showRouteName) {
            String busName = bus != null && bus.displayName != null ? bus.displayName.trim() : "";
            if (!busName.isEmpty()) {
                binding.tvDetailRouteName.setVisibility(View.VISIBLE);
                binding.tvDetailRouteName.setText(getString(
                        R.string.history_service_format,
                        routeName,
                        getString(R.string.history_bus_format, busName)));
            } else {
                binding.tvDetailRouteName.setVisibility(View.VISIBLE);
                binding.tvDetailRouteName.setText(routeName);
            }
        } else {
            binding.tvDetailRouteName.setVisibility(View.GONE);
        }

        binding.tvDetailTimeRange.setText(HistoryFormats.timeRange(
                trip.getDisplayStartMillis(), trip.getEffectiveEndMillis()));

        long movingSec = Math.max(0L, trip.totalMovingSec);
        long dwellSec = Math.max(0L, trip.totalStopDwellSec);
        long trafficSec = Math.max(0L, trip.totalTrafficDelaySec);
        long unexpectedHaltSec = Math.max(0L, trip.totalUnexpectedHaltSec);
        long slowCongestionSec = Math.max(0L, trip.totalSlowCongestionSec);

        binding.tvDetailMovingValue.setText(HistoryFormats.duration(movingSec));
        binding.tvDetailDwellValue.setText(HistoryFormats.duration(dwellSec));
        binding.tvDetailTrafficValue.setText(HistoryFormats.duration(trafficSec));

        if (slowCongestionSec > 0L) {
            binding.tvDetailSlowCongestion.setVisibility(View.VISIBLE);
            binding.tvDetailSlowCongestion.setText(getString(
                    R.string.history_detail_slow_congestion,
                    HistoryFormats.duration(slowCongestionSec)));
        } else {
            binding.tvDetailSlowCongestion.setVisibility(View.GONE);
        }

        long displayStart = trip.getDisplayStartMillis();
        long displayEnd = trip.getEffectiveEndMillis();
        long tripDurationSec = displayEnd > displayStart
                ? (displayEnd - displayStart) / 1000L
                : movingSec + dwellSec + trafficSec + unexpectedHaltSec;
        binding.tvDetailDurationHeadline.setText(HistoryFormats.duration(tripDurationSec));
        binding.tvDetailDurationValue.setText(HistoryFormats.duration(tripDurationSec));
        binding.tvDetailAvgSpeedValue.setText(getString(
                R.string.history_speed_value_format, Math.max(0.0, trip.avgSpeedKmh)));
        binding.tvDetailMaxSpeedValue.setText(getString(
                R.string.history_speed_value_format, Math.max(0.0, trip.topSpeedKmh)));

        long totalHaltSec = trafficSec + unexpectedHaltSec;
        if (totalHaltSec > 0L) {
            int haltMinutes = (int) Math.max(1L, Math.round(totalHaltSec / 60.0));
            binding.tvDetailDelayBadge.setVisibility(View.VISIBLE);
            binding.tvDetailDelayBadge.setText(
                    getString(R.string.history_detail_delay_format, haltMinutes));
        } else {
            binding.tvDetailDelayBadge.setVisibility(View.GONE);
        }

        long breakdownTotal = movingSec + dwellSec + trafficSec + unexpectedHaltSec;
        if (breakdownTotal <= 0L) {
            binding.detailBreakdownCard.setVisibility(View.GONE);
        } else {
            binding.detailBreakdownCard.setVisibility(View.VISIBLE);
            binding.tvDetailBreakdownTitle.setText(getString(
                    R.string.history_detail_breakdown_title,
                    HistoryFormats.duration(breakdownTotal)));
            bindSegment(binding.viewBreakdownMoving, movingSec, breakdownTotal);
            bindSegment(binding.viewBreakdownDwell, dwellSec, breakdownTotal);
            bindSegment(binding.viewBreakdownTraffic, trafficSec, breakdownTotal);
            bindSegment(binding.viewBreakdownUnexpected, unexpectedHaltSec, breakdownTotal);
            binding.tvBreakdownMoving.setText(getString(
                    R.string.history_breakdown_legend_format,
                    getString(R.string.history_detail_breakdown_moving),
                    HistoryFormats.duration(movingSec)));
            binding.tvBreakdownDwell.setText(getString(
                    R.string.history_breakdown_legend_format,
                    getString(R.string.history_detail_breakdown_dwell),
                    HistoryFormats.duration(dwellSec)));
            binding.tvBreakdownTraffic.setText(getString(
                    R.string.history_breakdown_legend_format,
                    getString(R.string.history_detail_breakdown_traffic),
                    HistoryFormats.duration(trafficSec)));
            binding.tvBreakdownUnexpected.setText(getString(
                    R.string.history_breakdown_legend_format,
                    getString(R.string.history_detail_breakdown_unexpected),
                    HistoryFormats.duration(unexpectedHaltSec)));
        }

        List<StopTimeLogRow> safeLogs = logs != null ? new ArrayList<>(logs) : Collections.emptyList();
        adapter.submitList(safeLogs);
        boolean emptyLogs = safeLogs.isEmpty();
        binding.rvStopLogs.setVisibility(emptyLogs ? View.GONE : View.VISIBLE);
        binding.tvDetailEmptyLogs.setVisibility(emptyLogs ? View.VISIBLE : View.GONE);
    }

    private void bindSegment(@NonNull View segment, long value, long total) {
        if (!(segment.getLayoutParams() instanceof LinearLayout.LayoutParams)) {
            return;
        }
        LinearLayout.LayoutParams params = (LinearLayout.LayoutParams) segment.getLayoutParams();
        if (value <= 0L || total <= 0L) {
            segment.setVisibility(View.GONE);
            params.weight = 0f;
        } else {
            segment.setVisibility(View.VISIBLE);
            params.width = 0;
            params.weight = (float) value / (float) total;
        }
        segment.setLayoutParams(params);
    }

    @Nullable
    private String formatStopLabel(@Nullable StopEntity stop) {
        if (stop == null) {
            return null;
        }
        if (stop.stopType != StopType.PASSING_STOP
                && stop.stopCode != null
                && !stop.stopCode.trim().isEmpty()) {
            return stop.stopCode.trim();
        }
        if (stop.stopName != null && !stop.stopName.trim().isEmpty()) {
            return stop.stopName.trim();
        }
        return null;
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        binding = null;
    }
}
