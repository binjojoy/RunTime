package com.titandev.runtime.ui.history;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.recyclerview.widget.LinearLayoutManager;

import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialogFragment;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.titandev.runtime.R;
import com.titandev.runtime.RunTimeApplication;
import com.titandev.runtime.data.export.TripExportFormat;
import com.titandev.runtime.data.export.TripExportRepository;
import com.titandev.runtime.data.local.AppDatabase;
import com.titandev.runtime.data.local.AppExecutors;
import com.titandev.runtime.data.local.TripHistoryRepository;
import com.titandev.runtime.data.local.entity.BusEntity;
import com.titandev.runtime.data.local.entity.RouteEntity;
import com.titandev.runtime.data.local.entity.StopEntity;
import com.titandev.runtime.data.local.entity.StopTimeLogEntity;
import com.titandev.runtime.data.local.entity.TripEntity;
import com.titandev.runtime.data.local.entity.TripTelemetrySampleEntity;
import com.titandev.runtime.data.local.model.StopTimeLogRow;
import com.titandev.runtime.databinding.SheetTripDetailBinding;
import com.titandev.runtime.domain.SpeedProfileBuilder;
import com.titandev.runtime.domain.StopType;
import com.titandev.runtime.domain.TripAnalytics;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Bottom sheet showing journey analytics, arrival result, telemetry-backed speed profile and
 * per-stop time logs for a completed trip, with manual stop editing, local SAF export and
 * confirmed journey deletion.
 */
public class TripDetailBottomSheet extends BottomSheetDialogFragment {

    private static final String ARG_TRIP_ID = "arg_trip_id";

    private SheetTripDetailBinding binding;
    private TripStopLogAdapter adapter;
    private long currentTripId = -1L;

    @Nullable
    private TripEntity latestTrip;

    @Nullable
    private Context appContext;

    @Nullable
    private TripExportFormat pendingExportFormat;

    private long pendingExportTripId = -1L;

    private final ActivityResultLauncher<Intent> exportLocationLauncher =
            registerForActivityResult(
                    new ActivityResultContracts.StartActivityForResult(),
                    result -> {
                        if (result.getResultCode() != Activity.RESULT_OK || result.getData() == null) {
                            pendingExportFormat = null;
                            pendingExportTripId = -1L;
                            return;
                        }
                        Uri destination = result.getData().getData();
                        completeExport(destination);
                    });

    public static TripDetailBottomSheet newInstance(long tripId) {
        TripDetailBottomSheet sheet = new TripDetailBottomSheet();
        Bundle args = new Bundle();
        args.putLong(ARG_TRIP_ID, tripId);
        sheet.setArguments(args);
        return sheet;
    }

    @Override
    public void onAttach(@NonNull Context context) {
        super.onAttach(context);
        appContext = context.getApplicationContext();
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

        adapter = new TripStopLogAdapter(row -> {
            if (row == null || row.log == null || currentTripId <= 0L) {
                return;
            }
            StopTimeEditBottomSheet.newInstance(currentTripId, row.log.logId)
                    .show(getParentFragmentManager(), "stop_time_edit");
        });
        binding.rvStopLogs.setLayoutManager(new LinearLayoutManager(requireContext()));
        binding.rvStopLogs.setAdapter(adapter);
        binding.btnDetailClose.setOnClickListener(v -> dismiss());
        binding.btnDetailExport.setOnClickListener(v -> showExportFormatDialog());
        binding.btnDetailDelete.setOnClickListener(v -> showDeleteConfirmation());

        getParentFragmentManager().setFragmentResultListener(
                StopTimeEditBottomSheet.RESULT_KEY,
                getViewLifecycleOwner(),
                (requestKey, result) -> {
                    if (result.getBoolean(StopTimeEditBottomSheet.RESULT_APPLIED, false)
                            && currentTripId > 0L) {
                        loadTrip(currentTripId);
                    }
                });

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
        currentTripId = tripId;
        if (tripId <= 0L) {
            showMissingTrip();
            return;
        }
        loadTrip(tripId);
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

    private void loadTrip(long tripId) {
        Context appContext = requireContext().getApplicationContext();
        RunTimeApplication app = (RunTimeApplication) requireContext().getApplicationContext();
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
            StopEntity alighting = trip.alightingStopId != null
                    ? db.stopDao().getByIdSync(trip.alightingStopId) : null;
            List<StopTimeLogRow> logs = db.stopTimeLogDao().getLogRowsForTripSync(tripId);
            List<TripTelemetrySampleEntity> samples =
                    db.tripTelemetryDao().getSamplesForTripSync(tripId);

            executors.mainThread().execute(() -> {
                if (binding == null || !isAdded()) {
                    return;
                }
                latestTrip = trip;
                renderTrip(trip, route, bus, origin, destination, alighting, logs, samples);
            });
        });
    }

    private void showMissingTrip() {
        latestTrip = null;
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
                            @Nullable StopEntity alighting,
                            @Nullable List<StopTimeLogRow> logs,
                            @Nullable List<TripTelemetrySampleEntity> samples) {
        if (binding == null) {
            return;
        }
        binding.tvDetailMissing.setVisibility(View.GONE);
        binding.detailContent.setVisibility(View.VISIBLE);

        boolean partial = trip.isPartialJourney();
        String originLabel = formatStopLabel(origin);
        String plannedDestLabel = formatStopLabel(destination);
        String alightLabel = formatStopLabel(alighting);
        if (alightLabel == null && partial && trip.alightingStopId != null
                && !trip.alightingStopId.trim().isEmpty()) {
            alightLabel = trip.alightingStopId.trim();
        }
        String actualEndpointLabel = partial ? alightLabel : plannedDestLabel;
        String routeName = route != null && route.routeName != null ? route.routeName.trim() : "";
        String corridorTitle;
        if (originLabel != null && actualEndpointLabel != null) {
            corridorTitle = originLabel + " \u2192 " + actualEndpointLabel;
        } else if (partial && actualEndpointLabel != null) {
            corridorTitle = getString(
                    R.string.history_partial_ended_at_format, actualEndpointLabel);
        } else if (!routeName.isEmpty()) {
            corridorTitle = routeName;
        } else {
            corridorTitle = getString(R.string.history_unknown_route);
        }
        binding.tvDetailCorridor.setText(corridorTitle);

        if (partial) {
            String endedAt = actualEndpointLabel != null ? actualEndpointLabel : trip.endStopId;
            String planned = plannedDestLabel != null ? plannedDestLabel : trip.endStopId;
            binding.tvDetailPartialNotice.setVisibility(View.VISIBLE);
            binding.tvDetailPartialNotice.setText(getString(
                    R.string.history_detail_partial_notice_format, endedAt, planned));
        } else {
            binding.tvDetailPartialNotice.setVisibility(View.GONE);
        }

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

        List<StopTimeLogRow> safeLogs = logs != null
                ? new ArrayList<>(logs) : Collections.<StopTimeLogRow>emptyList();
        List<StopTimeLogEntity> logEntities = new ArrayList<>(safeLogs.size());
        for (StopTimeLogRow row : safeLogs) {
            if (row != null && row.log != null) {
                logEntities.add(row.log);
            }
        }

        TripAnalytics analytics = TripAnalytics.from(trip, logEntities);
        Context ctx = requireContext();

        // Actual duration and arrival status come from the shared chronological rules.
        binding.tvDetailDurationHeadline.setText(
                HistoryFormats.durationOrUnavailable(analytics.actualDurationSec));
        binding.tvDetailActualDurationValue.setText(
                HistoryFormats.durationOrUnavailable(analytics.actualDurationSec));
        binding.tvDetailExpectedDurationValue.setText(
                HistoryFormats.durationOrUnavailable(analytics.expectedDurationSec));
        if (partial) {
            binding.tvDetailArrivalStatus.setText(R.string.history_partial_journey);
            binding.tvDetailArrivalStatus.setBackgroundResource(R.drawable.bg_tag_neutral);
            binding.tvDetailArrivalStatus.setTextColor(
                    ContextCompat.getColor(ctx, R.color.rt_on_surface_variant));
        } else {
            binding.tvDetailArrivalStatus.setText(
                    TripHistoryAdapter.statusLabel(ctx, analytics.arrival));
            TripHistoryAdapter.applyStatusStyle(
                    ctx, binding.tvDetailArrivalStatus, analytics.arrival);
        }

        binding.tvDetailMovingValue.setText(HistoryFormats.duration(analytics.movingSec));
        binding.tvDetailDwellValue.setText(HistoryFormats.duration(analytics.dwellSec));
        binding.tvDetailTrafficValue.setText(
                HistoryFormats.duration(analytics.confirmedTrafficDelaySec));
        binding.tvDetailUnexpectedHaltValue.setText(
                HistoryFormats.duration(analytics.unexpectedHaltSec));
        binding.tvDetailEstimatedDelayValue.setText(
                analytics.estimatedDelaySec == null
                        ? getString(R.string.history_detail_unavailable)
                        : HistoryFormats.duration(analytics.estimatedDelaySec));

        if (analytics.slowCongestionSec > 0L) {
            binding.tvDetailSlowCongestion.setVisibility(View.VISIBLE);
            binding.tvDetailSlowCongestion.setText(getString(
                    R.string.history_detail_slow_congestion,
                    HistoryFormats.duration(analytics.slowCongestionSec)));
        } else {
            binding.tvDetailSlowCongestion.setVisibility(View.GONE);
        }

        binding.tvDetailAvgSpeedValue.setText(speedValue(trip.avgSpeedKmh));
        binding.tvDetailMaxSpeedValue.setText(speedValue(trip.topSpeedKmh));

        bindBreakdown(analytics);
        bindSpeedProfile(trip, samples);

        adapter.submitList(safeLogs);
        boolean emptyLogs = safeLogs.isEmpty();
        binding.rvStopLogs.setVisibility(emptyLogs ? View.GONE : View.VISIBLE);
        binding.tvDetailEmptyLogs.setVisibility(emptyLogs ? View.VISIBLE : View.GONE);
    }

    @NonNull
    private String speedValue(double speedKmh) {
        if (!Double.isFinite(speedKmh) || speedKmh <= 0.0) {
            return getString(R.string.history_detail_speed_value_unavailable);
        }
        return getString(R.string.history_speed_value_format, speedKmh);
    }

    private void bindBreakdown(@NonNull TripAnalytics analytics) {
        if (!analytics.hasBreakdownCounters()) {
            binding.detailBreakdownCard.setVisibility(View.GONE);
            return;
        }
        binding.detailBreakdownCard.setVisibility(View.VISIBLE);
        long movingSec = analytics.movingSec;
        long dwellSec = analytics.dwellSec;
        long trafficSec = analytics.confirmedTrafficDelaySec;
        long unexpectedHaltSec = analytics.unexpectedHaltSec;
        long breakdownTotal = analytics.breakdownBarTotalSec();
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

    private void bindSpeedProfile(
            @NonNull TripEntity trip,
            @Nullable List<TripTelemetrySampleEntity> samples) {
        SpeedProfileBuilder.Profile profile = SpeedProfileBuilder.build(trip, samples);
        if (profile.isAvailable()) {
            binding.speedProfileChart.setVisibility(View.VISIBLE);
            binding.speedProfileChart.setProfile(profile);
            binding.tvSpeedProfileUnavailable.setVisibility(View.GONE);
            binding.tvSpeedProfileNote.setVisibility(View.VISIBLE);
            binding.tvSpeedProfileNote.setText(getString(
                    R.string.history_detail_speed_profile_note,
                    profile.points.size(),
                    profile.rejectedSampleCount));
            return;
        }
        binding.speedProfileChart.setVisibility(View.GONE);
        binding.speedProfileChart.setProfile(null);
        binding.tvSpeedProfileNote.setVisibility(View.GONE);
        binding.tvSpeedProfileUnavailable.setVisibility(View.VISIBLE);
        switch (profile.unavailableReason) {
            case SYNTHETIC_DEBUG_DATA:
                binding.tvSpeedProfileUnavailable.setText(
                        R.string.history_detail_speed_profile_synthetic);
                break;
            case NO_SAMPLES:
                binding.tvSpeedProfileUnavailable.setText(
                        R.string.history_detail_speed_profile_no_samples);
                break;
            case TIME_WINDOW_UNAVAILABLE:
                binding.tvSpeedProfileUnavailable.setText(
                        R.string.history_detail_speed_profile_time_unavailable);
                break;
            case NOT_ENOUGH_VALID_SAMPLES:
                binding.tvSpeedProfileUnavailable.setText(getString(
                        R.string.history_detail_speed_profile_not_enough,
                        profile.points.size(),
                        SpeedProfileBuilder.MIN_VALID_POINTS));
                break;
            case NONE:
            case NO_TRIP:
            default:
                binding.tvSpeedProfileUnavailable.setText(
                        R.string.history_detail_speed_profile_empty);
                break;
        }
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

    private void showExportFormatDialog() {
        if (binding == null) {
            return;
        }
        if (latestTrip == null) {
            showToast(R.string.history_export_trip_missing);
            return;
        }
        final TripExportFormat[] formats = TripExportFormat.values();
        String[] labels = new String[formats.length];
        for (int i = 0; i < formats.length; i++) {
            switch (formats[i]) {
                case CSV:
                    labels[i] = getString(R.string.history_export_format_csv);
                    break;
                case JSON:
                    labels[i] = getString(R.string.history_export_format_json);
                    break;
                case TEXT:
                    labels[i] = getString(R.string.history_export_format_text);
                    break;
                case ZIP:
                default:
                    labels[i] = getString(R.string.history_export_format_zip);
                    break;
            }
        }
        new MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.history_export_dialog_title)
                .setMessage(R.string.history_export_dialog_body)
                .setItems(labels, (dialog, which) -> launchExport(formats[which]))
                .setNegativeButton(R.string.history_export_cancel, null)
                .show();
    }

    private void launchExport(@NonNull TripExportFormat format) {
        TripEntity trip = latestTrip;
        if (trip == null || trip.tripId <= 0L) {
            showToast(R.string.history_export_trip_missing);
            return;
        }
        pendingExportFormat = format;
        pendingExportTripId = trip.tripId;
        String fileName = TripExportRepository.buildSuggestedFileName(trip, format);
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType(format.mimeType);
        intent.putExtra(Intent.EXTRA_TITLE, fileName);
        try {
            exportLocationLauncher.launch(intent);
        } catch (ActivityNotFoundException e) {
            pendingExportFormat = null;
            pendingExportTripId = -1L;
            showToast(R.string.history_export_chooser_unavailable);
        } catch (RuntimeException e) {
            pendingExportFormat = null;
            pendingExportTripId = -1L;
            showToast(R.string.history_export_failed);
        }
    }

    private void completeExport(@Nullable Uri destinationUri) {
        final TripExportFormat format = pendingExportFormat;
        final long tripId = pendingExportTripId;
        pendingExportFormat = null;
        pendingExportTripId = -1L;
        if (format == null || tripId <= 0L || destinationUri == null) {
            return;
        }
        Context context = appContext;
        if (!(context instanceof RunTimeApplication)) {
            return;
        }
        RunTimeApplication app = (RunTimeApplication) context;
        AppDatabase db = app.getDatabase();
        AppExecutors executors = app.getExecutors();
        executors.diskIO().execute(() -> {
            TripExportRepository.ExportResult result = TripExportRepository.exportTrip(
                    context, db, tripId, format, destinationUri);
            final int messageRes;
            switch (result) {
                case SUCCESS:
                    messageRes = R.string.history_export_saved;
                    break;
                case TRIP_MISSING:
                    messageRes = R.string.history_export_trip_missing;
                    break;
                case WRITE_FAILED:
                default:
                    messageRes = R.string.history_export_failed;
                    break;
            }
            executors.mainThread().execute(() -> {
                if (isAdded()) {
                    showToast(messageRes);
                } else {
                    Toast.makeText(context, messageRes, Toast.LENGTH_SHORT).show();
                }
            });
        });
    }

    private void showDeleteConfirmation() {
        if (binding == null || latestTrip == null || currentTripId <= 0L) {
            showToast(R.string.history_delete_already_missing);
            return;
        }
        new MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.history_delete_dialog_title)
                .setMessage(R.string.history_delete_dialog_body)
                .setNegativeButton(R.string.history_delete_keep, null)
                .setPositiveButton(R.string.history_delete_confirm,
                        (dialog, which) -> performDelete(currentTripId))
                .show();
    }

    private void performDelete(long tripId) {
        if (!isAdded()) {
            return;
        }
        final Context appContext = requireContext().getApplicationContext();
        RunTimeApplication app = (RunTimeApplication) appContext;
        AppDatabase db = app.getDatabase();
        AppExecutors executors = app.getExecutors();
        executors.diskIO().execute(() -> {
            TripHistoryRepository.DeleteResult result =
                    TripHistoryRepository.deleteTrip(db, tripId);
            final int messageRes;
            final boolean removed;
            switch (result) {
                case DELETED:
                    messageRes = R.string.history_delete_done;
                    removed = true;
                    break;
                case ALREADY_MISSING:
                    messageRes = R.string.history_delete_already_missing;
                    removed = true;
                    break;
                case FAILED:
                default:
                    messageRes = R.string.history_delete_failed;
                    removed = false;
                    break;
            }
            executors.mainThread().execute(() -> {
                Toast.makeText(appContext, messageRes, Toast.LENGTH_SHORT).show();
                if (removed && isAdded() && binding != null) {
                    dismissAllowingStateLoss();
                }
            });
        });
    }

    private void showToast(int messageRes) {
        if (!isAdded()) {
            return;
        }
        Toast.makeText(requireContext(), messageRes, Toast.LENGTH_SHORT).show();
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
