package com.titandev.runtime.ui.history;

import android.app.Activity;
import android.app.Dialog;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.EdgeToEdge;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.DrawableRes;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.recyclerview.widget.DividerItemDecoration;
import androidx.recyclerview.widget.LinearLayoutManager;

import com.titandev.runtime.MainActivity;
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
import com.titandev.runtime.databinding.ActivityTripDetailBinding;
import com.titandev.runtime.databinding.DialogHistoryDeleteBinding;
import com.titandev.runtime.databinding.DialogHistoryExportBinding;
import com.titandev.runtime.databinding.ViewBottomNavBinding;
import com.titandev.runtime.domain.HaltReason;
import com.titandev.runtime.domain.SpeedProfileBuilder;
import com.titandev.runtime.domain.StopType;
import com.titandev.runtime.domain.TripAnalytics;
import com.titandev.runtime.domain.TripArrivalStatus;
import com.titandev.runtime.ui.RunTimeTypography;
import com.titandev.runtime.ui.bus.BusFormHelper;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Full-page Journey Summary showing route/bus metadata, actual duration and arrival status,
 * trip time breakdown, detailed metrics, telemetry-backed speed profile, per-stop log with manual
 * editing, local SAF export and confirmed journey deletion.
 */
public class TripDetailActivity extends AppCompatActivity {

    private static final String EXTRA_TRIP_ID = "extra_trip_id";
    private static final String SEPARATOR = " \u00b7 ";

    private ActivityTripDetailBinding binding;
    private TripStopLogAdapter adapter;
    private long currentTripId = -1L;

    @Nullable
    private TripEntity latestTrip;

    @Nullable
    private Context appContext;

    @Nullable
    private TripExportFormat pendingExportFormat;

    private long pendingExportTripId = -1L;

    public static Intent createIntent(@NonNull Context context, long tripId) {
        Intent intent = new Intent(context, TripDetailActivity.class);
        intent.putExtra(EXTRA_TRIP_ID, tripId);
        return intent;
    }

    private final ActivityResultLauncher<Intent> exportLocationLauncher =
            registerForActivityResult(
                    new ActivityResultContracts.StartActivityForResult(),
                    result -> {
                        TripExportFormat format = pendingExportFormat;
                        long tripId = pendingExportTripId;
                        pendingExportFormat = null;
                        pendingExportTripId = -1L;
                        if (result.getResultCode() != Activity.RESULT_OK
                                || result.getData() == null) {
                            if (format != null) {
                                showBannerOrToast(
                                        getString(R.string.history_export_banner_cancelled),
                                        false);
                            }
                            return;
                        }
                        Uri destination = result.getData().getData();
                        if (format == null || destination == null || tripId <= 0L) {
                            return;
                        }
                        completeExport(format, tripId, destination);
                    });

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        EdgeToEdge.enable(this);
        super.onCreate(savedInstanceState);
        binding = ActivityTripDetailBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());
        appContext = getApplicationContext();

        applyStaticTypography();
        setupBottomNav();
        setupInsets();

        adapter = new TripStopLogAdapter(row -> {
            if (row == null || row.log == null || currentTripId <= 0L) {
                return;
            }
            StopTimeEditBottomSheet.newInstance(currentTripId, row.log.logId)
                    .show(getSupportFragmentManager(), "stop_time_edit");
        });
        binding.rvStopLogs.setLayoutManager(new LinearLayoutManager(this));
        DividerItemDecoration divider = new DividerItemDecoration(
                this, DividerItemDecoration.VERTICAL);
        divider.setDrawable(ContextCompat.getDrawable(
                this, R.drawable.bg_history_list_divider));
        binding.rvStopLogs.addItemDecoration(divider);
        binding.rvStopLogs.setAdapter(adapter);

        binding.topBar.btnBack.setOnClickListener(v -> finish());
        binding.topBar.btnBack.setContentDescription(getString(R.string.history_detail_back));
        binding.btnFeedbackClose.setOnClickListener(v ->
                binding.feedbackBanner.setVisibility(View.GONE));
        binding.btnDetailExport.setOnClickListener(v -> showExportFormatDialog());
        binding.btnDetailDelete.setOnClickListener(v -> showDeleteConfirmation());

        getSupportFragmentManager().setFragmentResultListener(
                StopTimeEditBottomSheet.RESULT_KEY,
                this,
                (requestKey, result) -> {
                    if (result.getBoolean(StopTimeEditBottomSheet.RESULT_APPLIED, false)
                            && currentTripId > 0L) {
                        loadTrip(currentTripId);
                    }
                });

        long tripId = getIntent() != null
                ? getIntent().getLongExtra(EXTRA_TRIP_ID, -1L) : -1L;
        currentTripId = tripId;
        if (tripId <= 0L) {
            showMissingTrip();
            return;
        }
        loadTrip(tripId);
    }

    private void applyStaticTypography() {
        View title = binding.topBar.tvHeaderTitle;
        if (title instanceof TextView) {
            TextView tvTitle = (TextView) title;
            tvTitle.setText(R.string.history_detail_title);
            RunTimeTypography.apply(tvTitle,
                    R.font.dm_sans_medium, 20f, 26f, -0.015f, false);
        }
        RunTimeTypography.apply(binding.tvDetailMissing,
                R.font.dm_sans_regular, 14f, 20f, 0f, false);
        RunTimeTypography.apply(binding.tvFeedbackText,
                R.font.dm_sans_regular, 13f, 18f, 0f, false);
        RunTimeTypography.apply(binding.tvDetailCorridor,
                R.font.dm_sans_medium, 22f, 28f, -0.018f, false);
        RunTimeTypography.apply(binding.tvDetailMeta,
                R.font.ibm_plex_sans_regular, 12f, 16f, 0f, true);
        RunTimeTypography.apply(binding.tvDetailPartialNotice,
                R.font.dm_sans_regular, 13f, 18f, 0f, false);
        RunTimeTypography.apply(binding.tvDetailRouteFallbackText,
                R.font.dm_sans_regular, 13f, 18f, 0f, false);
        RunTimeTypography.apply(binding.tvDetailDurationHeadline,
                R.font.ibm_plex_sans_medium, 32f, 38f, -0.015f, true);
        RunTimeTypography.apply(binding.tvDetailArrivalStatus,
                R.font.dm_sans_medium, 14f, 20f, 0f, false);

        RunTimeTypography.apply(binding.tvBreakdownHeading,
                R.font.dm_sans_medium, 14f, 20f, 0f, false);
        RunTimeTypography.apply(binding.tvBreakdownUnavailableLabel,
                R.font.dm_sans_regular, 13f, 18f, 0f, false);
        RunTimeTypography.apply(binding.tvBreakdownMovingLabel,
                R.font.dm_sans_regular, 13f, 18f, 0f, false);
        RunTimeTypography.apply(binding.tvBreakdownHaltLabel,
                R.font.dm_sans_regular, 13f, 18f, 0f, false);
        RunTimeTypography.apply(binding.tvBreakdownTrafficLabel,
                R.font.dm_sans_regular, 13f, 18f, 0f, false);
        RunTimeTypography.apply(binding.tvDetailMovingValue,
                R.font.ibm_plex_sans_medium, 14f, 20f, 0f, true);
        RunTimeTypography.apply(binding.tvDetailHaltValue,
                R.font.ibm_plex_sans_medium, 14f, 20f, 0f, true);
        RunTimeTypography.apply(binding.tvDetailTrafficValue,
                R.font.ibm_plex_sans_medium, 14f, 20f, 0f, true);
        RunTimeTypography.apply(binding.tvDetailBreakdownUnavailableMsg,
                R.font.dm_sans_regular, 13f, 18f, 0f, false);

        RunTimeTypography.apply(binding.tvDetailMetricsHeading,
                R.font.dm_sans_medium, 16f, 22f, 0f, false);
        TextView[] metricLabels = {
                binding.tvDetailAvgSpeedLabel,
                binding.tvDetailMaxSpeedLabel,
                binding.tvDetailTrafficDelayLabel,
                binding.tvDetailUnexpectedHaltLabel,
                binding.tvDetailStopWaitLabel,
                binding.tvDetailDestinationArrivalLabel
        };
        for (TextView label : metricLabels) {
            RunTimeTypography.apply(label,
                    R.font.dm_sans_regular, 13f, 18f, 0f, false);
        }
        TextView[] metricValues = {
                binding.tvDetailAvgSpeedValue,
                binding.tvDetailMaxSpeedValue,
                binding.tvDetailTrafficDelayValue,
                binding.tvDetailUnexpectedHaltValue,
                binding.tvDetailStopWaitValue,
                binding.tvDetailDestinationArrivalValue
        };
        for (TextView value : metricValues) {
            RunTimeTypography.apply(value,
                    R.font.ibm_plex_sans_medium, 18f, 24f, 0f, true);
        }

        RunTimeTypography.apply(binding.tvSpeedProfileTitle,
                R.font.dm_sans_medium, 14f, 20f, 0f, false);
        RunTimeTypography.apply(binding.tvSpeedProfileUnavailableLabel,
                R.font.dm_sans_regular, 13f, 18f, 0f, false);
        RunTimeTypography.apply(binding.tvSpeedProfileUnavailable,
                R.font.dm_sans_regular, 13f, 18f, 0f, false);

        RunTimeTypography.apply(binding.tvStopLogTitle,
                R.font.dm_sans_medium, 16f, 22f, 0f, false);
        RunTimeTypography.apply(binding.tvStopLogHint,
                R.font.dm_sans_regular, 13f, 18f, 0f, false);
        RunTimeTypography.apply(binding.tvDetailEmptyLogs,
                R.font.dm_sans_regular, 13f, 18f, 0f, false);

        RunTimeTypography.apply(binding.btnDetailExport,
                R.font.dm_sans_medium, 14f, 20f, 0f, false);
        RunTimeTypography.apply(binding.btnDetailDelete,
                R.font.dm_sans_medium, 14f, 20f, 0f, false);
    }

    private void setupBottomNav() {
        final ViewBottomNavBinding nav = binding.bottomNav;
        bindBottomNavItem(nav.navHome, nav.navHomePill, nav.navHomeIcon, nav.navHomeLabel,
                false, R.drawable.ic_home, R.drawable.ic_home_filled);
        bindBottomNavItem(nav.navHistory, nav.navHistoryPill, nav.navHistoryIcon,
                nav.navHistoryLabel, true, R.drawable.ic_history, R.drawable.ic_history_filled);
        bindBottomNavItem(nav.navRoutes, nav.navRoutesPill, nav.navRoutesIcon, nav.navRoutesLabel,
                false, R.drawable.ic_alt_route, R.drawable.ic_alt_route_filled);
        nav.navHome.setOnClickListener(v -> openTab(R.id.nav_home));
        nav.navHistory.setOnClickListener(v -> openTab(R.id.nav_history));
        nav.navRoutes.setOnClickListener(v -> openTab(R.id.nav_routes));
    }

    private void openTab(int tabId) {
        startActivity(MainActivity.createTabIntent(this, tabId));
        finish();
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

    private void setupInsets() {
        ViewCompat.setOnApplyWindowInsetsListener(binding.tripDetailScroll, (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, 0);
            return insets;
        });
        final ViewBottomNavBinding nav = binding.bottomNav;
        final int navBaseLeft = nav.bottomNavItems.getPaddingLeft();
        final int navBaseTop = nav.bottomNavItems.getPaddingTop();
        final int navBaseRight = nav.bottomNavItems.getPaddingRight();
        final int navBaseBottom = nav.bottomNavItems.getPaddingBottom();
        ViewCompat.setOnApplyWindowInsetsListener(nav.getRoot(), (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            nav.bottomNavItems.setPadding(
                    navBaseLeft + systemBars.left,
                    navBaseTop,
                    navBaseRight + systemBars.right,
                    navBaseBottom + systemBars.bottom);
            return insets;
        });
    }

    private void loadTrip(long tripId) {
        RunTimeApplication app = (RunTimeApplication) getApplicationContext();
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
                if (binding == null || isFinishing() || isDestroyed()) {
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

        boolean routeMissing = route == null;
        String corridorTitle;
        if (routeMissing) {
            corridorTitle = getString(R.string.history_detail_route_fallback_title);
        } else if (originLabel != null && actualEndpointLabel != null) {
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
        binding.routeFallbackNotice.setVisibility(routeMissing ? View.VISIBLE : View.GONE);

        String timeRange = HistoryFormats.timeRange(
                trip.getDisplayStartMillis(), trip.getEffectiveEndMillis());
        binding.tvDetailMeta.setText(getString(
                R.string.history_trip_meta_format,
                buildBusIdentity(bus),
                timeRange));

        if (partial) {
            String alighted = alightLabel != null ? alightLabel : trip.alightingStopId;
            String planned = plannedDestLabel != null ? plannedDestLabel : trip.endStopId;
            binding.partialNoticeContainer.setVisibility(View.VISIBLE);
            binding.tvDetailPartialNotice.setText(getString(
                    R.string.history_detail_partial_notice_format, alighted, planned));
        } else {
            binding.partialNoticeContainer.setVisibility(View.GONE);
        }

        List<StopTimeLogRow> safeLogs = logs != null
                ? new ArrayList<>(logs) : Collections.<StopTimeLogRow>emptyList();
        List<StopTimeLogEntity> logEntities = new ArrayList<>(safeLogs.size());
        for (StopTimeLogRow row : safeLogs) {
            if (row != null && row.log != null) {
                logEntities.add(row.log);
            }
        }

        TripAnalytics analytics = TripAnalytics.from(trip, logEntities);
        Context ctx = this;

        binding.tvDetailDurationHeadline.setText(
                HistoryFormats.durationOrUnavailable(analytics.actualDurationSec));
        if (partial) {
            binding.tvDetailArrivalStatus.setText(R.string.history_partial_journey);
            binding.tvDetailArrivalStatus.setBackground(null);
            binding.tvDetailArrivalStatus.setTextColor(
                    ContextCompat.getColor(ctx, R.color.rt_on_surface_variant));
        } else if (analytics.arrival.isUnavailable()) {
            binding.tvDetailArrivalStatus.setText(R.string.history_detail_insufficient_data);
            binding.tvDetailArrivalStatus.setBackground(null);
            binding.tvDetailArrivalStatus.setTextColor(
                    ContextCompat.getColor(ctx, R.color.rt_on_surface_variant));
        } else {
            binding.tvDetailArrivalStatus.setText(
                    TripHistoryAdapter.statusLabel(ctx, analytics.arrival));
            if (analytics.arrival.kind == TripArrivalStatus.Kind.LATE) {
                binding.tvDetailArrivalStatus.setTextColor(
                        ContextCompat.getColor(ctx, R.color.rt_error_text));
            } else if (analytics.arrival.kind == TripArrivalStatus.Kind.EARLY
                    || analytics.arrival.kind == TripArrivalStatus.Kind.ON_TIME) {
                binding.tvDetailArrivalStatus.setTextColor(
                        ContextCompat.getColor(ctx, R.color.rt_primary));
            } else {
                binding.tvDetailArrivalStatus.setTextColor(
                        ContextCompat.getColor(ctx, R.color.rt_on_surface_variant));
            }
            binding.tvDetailArrivalStatus.setBackground(null);
        }

        bindBreakdown(analytics);
        bindMetrics(ctx, trip, analytics, partial);
        bindSpeedProfile(trip, samples, safeLogs);

        adapter.setAlightingStopId(partial ? trip.alightingStopId : null);
        adapter.setDestinationSummary(partial ? null : trip.endStopId,
                partial || analytics.arrival.isUnavailable() ? null : analytics.arrival);
        adapter.submitList(safeLogs);
        boolean emptyLogs = safeLogs.isEmpty();
        binding.rvStopLogs.setVisibility(emptyLogs ? View.GONE : View.VISIBLE);
        binding.tvDetailEmptyLogs.setVisibility(emptyLogs ? View.VISIBLE : View.GONE);
        binding.tvStopLogHint.setVisibility(emptyLogs ? View.GONE : View.VISIBLE);
    }

    @NonNull
    private String buildBusIdentity(@Nullable BusEntity bus) {
        if (bus == null) {
            return getString(R.string.history_detail_bus_missing);
        }
        List<String> parts = new ArrayList<>();
        String operator = BusFormHelper.operatorLabel(bus.operator);
        String serviceClass = BusFormHelper.serviceClassLabel(bus.serviceClass);
        String typeLabel = (operator + " " + serviceClass).trim();
        if (!typeLabel.isEmpty()) {
            parts.add(typeLabel);
        }
        String displayName = bus.displayName != null ? bus.displayName.trim() : "";
        if (!displayName.isEmpty()) {
            parts.add(displayName);
        }
        String fleet = bus.fleetOrRegNumber != null ? bus.fleetOrRegNumber.trim() : "";
        if (!fleet.isEmpty() && !fleet.equalsIgnoreCase(displayName)) {
            parts.add(fleet);
        }
        if (parts.isEmpty()) {
            return getString(R.string.history_detail_bus_missing);
        }
        return TextUtils.join(SEPARATOR, parts);
    }

    private void bindBreakdown(@NonNull TripAnalytics analytics) {
        binding.detailBreakdownCard.setVisibility(View.VISIBLE);
        boolean available = analytics.hasBreakdownCounters();
        if (!available) {
            binding.tvBreakdownUnavailableLabel.setVisibility(View.VISIBLE);
            binding.detailBreakdownBar.setVisibility(View.GONE);
            binding.detailBreakdownValues.setVisibility(View.GONE);
            binding.tvDetailBreakdownUnavailableMsg.setVisibility(View.VISIBLE);
            return;
        }
        binding.tvBreakdownUnavailableLabel.setVisibility(View.GONE);
        binding.detailBreakdownBar.setVisibility(View.VISIBLE);
        binding.detailBreakdownValues.setVisibility(View.VISIBLE);
        binding.tvDetailBreakdownUnavailableMsg.setVisibility(View.GONE);

        long movingSec = analytics.movingSec;
        long haltSec = analytics.dwellSec + analytics.unexpectedHaltSec;
        long trafficSec = analytics.confirmedTrafficDelaySec;
        long breakdownTotal = analytics.breakdownBarTotalSec();

        bindSegment(binding.viewBreakdownMoving, movingSec, breakdownTotal);
        bindSegment(binding.viewBreakdownHalt, haltSec, breakdownTotal);
        bindSegment(binding.viewBreakdownTraffic, trafficSec, breakdownTotal);

        binding.tvDetailMovingValue.setText(HistoryFormats.metricDuration(movingSec));
        binding.tvDetailHaltValue.setText(HistoryFormats.metricDuration(haltSec));
        binding.tvDetailTrafficValue.setText(HistoryFormats.metricDuration(trafficSec));
        binding.tvDetailTrafficValue.setTextColor(ContextCompat.getColor(
                this,
                trafficSec > 0L ? R.color.rt_error_text : R.color.rt_on_surface_variant));
    }

    private void bindMetrics(@NonNull Context ctx,
                             @NonNull TripEntity trip,
                             @NonNull TripAnalytics analytics,
                             boolean partial) {
        int onSurface = ContextCompat.getColor(ctx, R.color.rt_on_surface);
        int variant = ContextCompat.getColor(ctx, R.color.rt_on_surface_variant);
        int errorText = ContextCompat.getColor(ctx, R.color.rt_error_text);

        boolean avgAvailable = Double.isFinite(trip.avgSpeedKmh) && trip.avgSpeedKmh > 0.0;
        binding.tvDetailAvgSpeedValue.setText(avgAvailable
                ? getString(R.string.history_speed_value_format, trip.avgSpeedKmh)
                : getString(R.string.history_detail_not_available));
        binding.tvDetailAvgSpeedValue.setTextColor(avgAvailable ? onSurface : variant);

        boolean maxAvailable = Double.isFinite(trip.topSpeedKmh) && trip.topSpeedKmh > 0.0;
        binding.tvDetailMaxSpeedValue.setText(maxAvailable
                ? getString(R.string.history_speed_value_format, trip.topSpeedKmh)
                : getString(R.string.history_detail_not_available));
        binding.tvDetailMaxSpeedValue.setTextColor(maxAvailable ? onSurface : variant);

        boolean breakdownAvailable = analytics.hasBreakdownCounters();
        if (breakdownAvailable) {
            binding.tvDetailTrafficDelayValue.setText(
                    HistoryFormats.metricDuration(analytics.confirmedTrafficDelaySec));
            binding.tvDetailTrafficDelayValue.setTextColor(
                    analytics.confirmedTrafficDelaySec > 0L ? errorText : variant);
            binding.tvDetailUnexpectedHaltValue.setText(
                    HistoryFormats.metricDuration(analytics.unexpectedHaltSec));
            binding.tvDetailUnexpectedHaltValue.setTextColor(onSurface);
            binding.tvDetailStopWaitValue.setText(
                    HistoryFormats.metricDuration(analytics.dwellSec));
            binding.tvDetailStopWaitValue.setTextColor(onSurface);
        } else {
            String unavailable = getString(R.string.history_detail_not_available);
            binding.tvDetailTrafficDelayValue.setText(unavailable);
            binding.tvDetailTrafficDelayValue.setTextColor(variant);
            binding.tvDetailUnexpectedHaltValue.setText(unavailable);
            binding.tvDetailUnexpectedHaltValue.setTextColor(variant);
            binding.tvDetailStopWaitValue.setText(unavailable);
            binding.tvDetailStopWaitValue.setTextColor(variant);
        }

        if (partial) {
            binding.tvDetailDestinationArrivalValue.setText(
                    R.string.history_detail_destination_not_applicable);
            binding.tvDetailDestinationArrivalValue.setTextColor(variant);
        } else {
            Long arrivalMillis = resolveDestinationArrivalMillis(trip);
            if (arrivalMillis != null) {
                binding.tvDetailDestinationArrivalValue.setText(
                        HistoryFormats.time(arrivalMillis));
                binding.tvDetailDestinationArrivalValue.setTextColor(onSurface);
            } else {
                binding.tvDetailDestinationArrivalValue.setText(
                        R.string.history_detail_not_available);
                binding.tvDetailDestinationArrivalValue.setTextColor(variant);
            }
        }
    }

    @Nullable
    private Long resolveDestinationArrivalMillis(@NonNull TripEntity trip) {
        if (trip.actualArrivalMillis != null && trip.actualArrivalMillis > 0L) {
            return trip.actualArrivalMillis;
        }
        if (trip.actualCompletionMillis != null && trip.actualCompletionMillis > 0L) {
            return trip.actualCompletionMillis;
        }
        long effectiveEnd = trip.getEffectiveEndMillis();
        return effectiveEnd > 0L ? effectiveEnd : null;
    }

    private void bindSpeedProfile(
            @NonNull TripEntity trip,
            @Nullable List<TripTelemetrySampleEntity> samples,
            @NonNull List<StopTimeLogRow> logs) {
        SpeedProfileBuilder.Profile profile = SpeedProfileBuilder.build(trip, samples);
        List<SpeedProfileView.StopMarker> markers = buildStopMarkers(logs);
        if (profile.isAvailable()) {
            binding.tvSpeedProfileUnavailableLabel.setVisibility(View.GONE);
            binding.speedProfileChart.setVisibility(View.VISIBLE);
            binding.speedProfileChart.setProfile(profile, markers);
            binding.tvSpeedProfileUnavailable.setVisibility(View.GONE);
            return;
        }
        binding.tvSpeedProfileUnavailableLabel.setVisibility(View.VISIBLE);
        binding.speedProfileChart.setVisibility(View.GONE);
        binding.speedProfileChart.setProfile(null, null);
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

    @NonNull
    private List<SpeedProfileView.StopMarker> buildStopMarkers(
            @NonNull List<StopTimeLogRow> logs) {
        List<StopTimeLogRow> codeStops = new ArrayList<>();
        for (StopTimeLogRow row : logs) {
            if (row == null || row.log == null) {
                continue;
            }
            boolean hasCode = row.stopType != StopType.PASSING_STOP
                    && row.stopCode != null
                    && !row.stopCode.trim().isEmpty();
            if (hasCode) {
                codeStops.add(row);
            }
        }
        List<SpeedProfileView.StopMarker> markers = new ArrayList<>();
        if (codeStops.isEmpty()) {
            return markers;
        }
        final int maxMarkers = 5;
        if (codeStops.size() <= maxMarkers) {
            for (StopTimeLogRow row : codeStops) {
                markers.add(toMarker(row));
            }
            return markers;
        }
        for (int i = 0; i < maxMarkers; i++) {
            int index = Math.round(i * (codeStops.size() - 1) / (float) (maxMarkers - 1));
            markers.add(toMarker(codeStops.get(index)));
        }
        return markers;
    }

    @NonNull
    private static SpeedProfileView.StopMarker toMarker(@NonNull StopTimeLogRow row) {
        boolean highlighted = row.log != null
                && (row.log.haltReason == HaltReason.UNEXPECTED_HALT
                || row.log.haltReason == HaltReason.TRAFFIC_BLOCK);
        String code = row.stopCode != null ? row.stopCode.trim() : "";
        return new SpeedProfileView.StopMarker(code, highlighted);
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
        if (binding == null || isFinishing()) {
            return;
        }
        if (latestTrip == null) {
            showBannerOrToast(getString(R.string.history_export_banner_missing), true);
            return;
        }
        DialogHistoryExportBinding dialogBinding =
                DialogHistoryExportBinding.inflate(getLayoutInflater());
        applyExportDialogTypography(dialogBinding);
        final TripExportFormat[] selected = {TripExportFormat.CSV};

        TextView[] tabs = {
                dialogBinding.tvExportFormatCsv,
                dialogBinding.tvExportFormatJson,
                dialogBinding.tvExportFormatTxt,
                dialogBinding.tvExportFormatZip
        };
        TripExportFormat[] formats = {
                TripExportFormat.CSV,
                TripExportFormat.JSON,
                TripExportFormat.TEXT,
                TripExportFormat.ZIP
        };

        Runnable applySelection = () -> {
            for (int i = 0; i < tabs.length; i++) {
                boolean active = formats[i] == selected[0];
                tabs[i].setBackgroundResource(active
                        ? R.drawable.bg_history_format_selected
                        : R.drawable.bg_history_format_unselected);
                tabs[i].setTextColor(ContextCompat.getColor(
                        this,
                        active ? R.color.rt_on_primary_container : R.color.rt_on_surface));
            }
        };
        for (int i = 0; i < tabs.length; i++) {
            final TripExportFormat format = formats[i];
            tabs[i].setOnClickListener(v -> {
                selected[0] = format;
                applySelection.run();
            });
        }
        applySelection.run();

        Dialog dialog = new Dialog(this);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setContentView(dialogBinding.getRoot());
        dialogBinding.btnExportCancel.setOnClickListener(v -> dialog.dismiss());
        dialogBinding.btnExportConfirm.setOnClickListener(v -> {
            dialog.dismiss();
            launchExport(selected[0]);
        });
        dialog.show();
        applyBottomDialogWindow(dialog);
    }

    private void applyExportDialogTypography(@NonNull DialogHistoryExportBinding dialogBinding) {
        RunTimeTypography.apply(dialogBinding.tvExportTitle,
                R.font.dm_sans_medium, 18f, 24f, -0.011f, false);
        TextView[] tabs = {
                dialogBinding.tvExportFormatCsv,
                dialogBinding.tvExportFormatJson,
                dialogBinding.tvExportFormatTxt,
                dialogBinding.tvExportFormatZip
        };
        for (TextView tab : tabs) {
            RunTimeTypography.apply(tab,
                    R.font.dm_sans_regular, 12f, 14f, 0f, false);
        }
        RunTimeTypography.apply(dialogBinding.btnExportCancel,
                R.font.dm_sans_medium, 14f, 20f, 0f, false);
        RunTimeTypography.apply(dialogBinding.btnExportConfirm,
                R.font.dm_sans_medium, 14f, 20f, 0f, false);
    }

    private void showDeleteConfirmation() {
        if (binding == null || isFinishing()) {
            return;
        }
        if (latestTrip == null || currentTripId <= 0L) {
            showToast(R.string.history_delete_already_missing);
            return;
        }
        DialogHistoryDeleteBinding dialogBinding =
                DialogHistoryDeleteBinding.inflate(getLayoutInflater());
        RunTimeTypography.apply(dialogBinding.tvDeleteTitle,
                R.font.dm_sans_medium, 18f, 24f, -0.011f, false);
        RunTimeTypography.apply(dialogBinding.btnDeleteKeep,
                R.font.dm_sans_medium, 14f, 20f, 0f, false);
        RunTimeTypography.apply(dialogBinding.btnDeleteConfirm,
                R.font.dm_sans_medium, 14f, 20f, 0f, false);
        Dialog dialog = new Dialog(this);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setContentView(dialogBinding.getRoot());
        dialogBinding.btnDeleteKeep.setOnClickListener(v -> dialog.dismiss());
        dialogBinding.btnDeleteConfirm.setOnClickListener(v -> {
            dialog.dismiss();
            performDelete(currentTripId);
        });
        dialog.show();
        applyBottomDialogWindow(dialog);
    }

    private void applyBottomDialogWindow(@NonNull Dialog dialog) {
        Window window = dialog.getWindow();
        if (window == null) {
            return;
        }
        window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        window.setLayout(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.WRAP_CONTENT);
        window.setGravity(Gravity.BOTTOM);
        window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        WindowManager.LayoutParams params = window.getAttributes();
        params.dimAmount = 0.4f;
        window.setAttributes(params);
    }

    private void launchExport(@NonNull TripExportFormat format) {
        TripEntity trip = latestTrip;
        if (trip == null || trip.tripId <= 0L) {
            showBannerOrToast(getString(R.string.history_export_banner_missing), true);
            return;
        }
        pendingExportFormat = format;
        pendingExportTripId = trip.tripId;
        String label = formatLabel(format);
        showBannerOrToast(getString(R.string.history_export_banner_progress_format, label), false);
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
            showBannerOrToast(getString(R.string.history_export_banner_chooser), true);
        } catch (RuntimeException e) {
            pendingExportFormat = null;
            pendingExportTripId = -1L;
            showBannerOrToast(
                    getString(R.string.history_export_banner_failed_format, label), true);
        }
    }

    private void completeExport(
            @NonNull TripExportFormat format, long tripId, @NonNull Uri destinationUri) {
        Context context = appContext;
        if (tripId <= 0L || !(context instanceof RunTimeApplication)) {
            return;
        }
        RunTimeApplication app = (RunTimeApplication) context;
        AppDatabase db = app.getDatabase();
        AppExecutors executors = app.getExecutors();
        final String label = formatLabel(format);
        executors.diskIO().execute(() -> {
            TripExportRepository.ExportResult result = TripExportRepository.exportTrip(
                    context, db, tripId, format, destinationUri);
            executors.mainThread().execute(() -> {
                switch (result) {
                    case SUCCESS:
                        showBannerOrToast(getString(
                                R.string.history_export_banner_saved_format, label), false);
                        break;
                    case TRIP_MISSING:
                        showBannerOrToast(
                                getString(R.string.history_export_banner_missing), true);
                        break;
                    case WRITE_FAILED:
                    default:
                        showBannerOrToast(getString(
                                R.string.history_export_banner_failed_format, label), true);
                        break;
                }
            });
        });
    }

    @NonNull
    private String formatLabel(@NonNull TripExportFormat format) {
        switch (format) {
            case JSON:
                return getString(R.string.history_export_format_json);
            case TEXT:
                return getString(R.string.history_export_format_text);
            case ZIP:
                return getString(R.string.history_export_format_zip);
            case CSV:
            default:
                return getString(R.string.history_export_format_csv);
        }
    }

    private void performDelete(long tripId) {
        if (isFinishing()) {
            return;
        }
        final Context context = getApplicationContext();
        RunTimeApplication app = (RunTimeApplication) context;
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
                Toast.makeText(context, messageRes, Toast.LENGTH_SHORT).show();
                if (removed && !isFinishing() && !isDestroyed()) {
                    finish();
                }
            });
        });
    }

    private void showBannerOrToast(@NonNull String text, boolean error) {
        if (binding != null && !isFinishing()) {
            binding.feedbackBanner.setVisibility(View.VISIBLE);
            binding.tvFeedbackText.setText(text);
            binding.feedbackBanner.setBackgroundResource(error
                    ? R.drawable.bg_history_feedback_error
                    : R.drawable.bg_history_feedback_success);
            binding.ivFeedbackIcon.setImageResource(error
                    ? R.drawable.ic_warning
                    : R.drawable.ic_check_circle);
            int tint = ContextCompat.getColor(
                    this,
                    error ? R.color.rt_error_text : R.color.rt_primary);
            binding.ivFeedbackIcon.setImageTintList(ColorStateList.valueOf(tint));
            return;
        }
        if (appContext != null) {
            Toast.makeText(appContext, text, Toast.LENGTH_SHORT).show();
        }
    }

    private void showToast(int messageRes) {
        Toast.makeText(this, messageRes, Toast.LENGTH_SHORT).show();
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
}
