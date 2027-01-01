package com.titandev.runtime.ui.home;

import android.Manifest;
import android.app.Dialog;
import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.location.Address;
import android.location.Geocoder;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Build;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.os.Handler;
import android.os.Looper;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.PopupMenu;
import android.widget.TextView;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import androidx.core.content.res.ResourcesCompat;
import androidx.core.widget.TextViewCompat;
import androidx.fragment.app.Fragment;

import com.google.android.material.snackbar.Snackbar;
import com.titandev.runtime.MainActivity;
import com.titandev.runtime.R;
import com.titandev.runtime.RunTimeApplication;
import com.titandev.runtime.data.local.AppDatabase;
import com.titandev.runtime.data.local.AppPreferences;
import com.titandev.runtime.data.local.entity.BusEntity;
import com.titandev.runtime.data.local.entity.BusRouteEntity;
import com.titandev.runtime.data.local.entity.JourneySuggestionEntity;
import com.titandev.runtime.data.local.entity.RouteEntity;
import com.titandev.runtime.data.local.entity.RouteStopEntity;
import com.titandev.runtime.data.local.entity.StopEntity;
import com.titandev.runtime.data.local.entity.TripEntity;
import com.titandev.runtime.data.local.model.JourneySuggestionRow;
import com.titandev.runtime.data.local.model.TripHistoryRow;
import com.titandev.runtime.databinding.DialogConfirmJourneyBinding;
import com.titandev.runtime.databinding.FragmentHomeBinding;
import com.titandev.runtime.databinding.ItemHomeRecentJourneyBinding;
import com.titandev.runtime.domain.JourneyStatus;
import com.titandev.runtime.domain.ServiceClassProfile;
import com.titandev.runtime.domain.TrackingQuality;
import com.titandev.runtime.permission.PermissionHelper;
import com.titandev.runtime.permission.SettingsHandoffLauncher;
import com.titandev.runtime.permission.SettingsHandoffTarget;
import com.titandev.runtime.tracking.JourneyDetectionManager;
import com.titandev.runtime.tracking.JourneyDetectionRepository;
import com.titandev.runtime.tracking.TrackingRecoveryStore;
import com.titandev.runtime.tracking.TrackingSessionStore;
import com.titandev.runtime.ui.corridor.AddCorridorActivity;
import com.titandev.runtime.ui.history.TripDetailActivity;
import com.titandev.runtime.ui.profile.ProfileActivity;
import com.titandev.runtime.ui.routes.RouteScheduleFormatter;
import com.titandev.runtime.ui.search.SearchActivity;
import com.titandev.runtime.ui.timeline.TimelineActivity;

import java.io.IOException;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * UI-04 Home: brand bar, quiet location row, search trigger, conditional live-trip card,
 * honest local "Scheduled for now", recent journeys, opt-in journey suggestion and first-use
 * empty state. All data comes from existing Room repositories/preferences/session store.
 */
public class HomeFragment extends Fragment {

    private static final String STATE_LOCATION_REQUESTED = "home_location_requested";
    private static final long LOCATION_FIX_TIMEOUT_MS = 15_000L;

    private static final int SUGGESTION_ACTION_CONFIRM = 1;
    private static final int SUGGESTION_ACTION_REJECT = 2;
    private static final int SUGGESTION_ACTION_DISMISS = 3;
    private static final int SUGGESTION_ACTION_DISABLE = 4;

    private FragmentHomeBinding binding;
    private AppPreferences prefs;
    private ActivityResultLauncher<String[]> locationPermissionLauncher;
    private Typeface dmRegularFont;
    private Typeface dmMediumFont;
    private Typeface plexRegularFont;
    private Typeface plexMediumFont;

    private List<RouteEntity> routes = Collections.emptyList();
    private Map<String, StopEntity> stopMap = Collections.emptyMap();
    private Map<String, List<RouteStopEntity>> routeStopsByRoute = Collections.emptyMap();
    private List<BusEntity> buses = Collections.emptyList();
    private List<BusRouteEntity> busRoutes = Collections.emptyList();
    private List<TripHistoryRow> completedHistoryRows = Collections.emptyList();
    private List<TripEntity> completedScheduleTrips = Collections.emptyList();
    @Nullable
    private JourneySuggestionRow pendingSuggestion;
    @Nullable
    private TrackingSessionStore.LiveSnapshot liveSnapshot;
    @Nullable
    private HomePresentation.LiveCardContent liveContent;

    private boolean locationRequestedOnce;
    private boolean locationExplainVisible;
    private boolean locationExplainDenied;
    private int locationLookupGeneration;
    private int locationRequestGeneration;
    private boolean locationLookupInFlight;
    private boolean locationRequestFailed;
    private boolean locationHasFreshFix;
    private boolean locationFixApproximate;
    private long locationFixTimestampMillis;
    @Nullable
    private String locationFixLabel;
    @Nullable
    private CancellationSignal locationCancellationSignal;
    @Nullable
    private Runnable locationTimeoutRunnable;
    private final Handler locationTimeoutHandler = new Handler(Looper.getMainLooper());
    private final List<LocationListener> activeLocationListeners = new ArrayList<>();

    private boolean hasRecoverableTrips;
    private int recoverableCheckGeneration;

    @Override
    public void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (savedInstanceState != null) {
            locationRequestedOnce = savedInstanceState.getBoolean(STATE_LOCATION_REQUESTED, false);
        }
        locationPermissionLauncher = registerForActivityResult(
                new ActivityResultContracts.RequestMultiplePermissions(),
                this::onLocationPermissionResult);
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        binding = FragmentHomeBinding.inflate(inflater, container, false);
        return binding.getRoot();

    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        prefs = new AppPreferences(requireContext());
        applyHomeTypography();

        binding.topBar.btnProfileAction.setOnClickListener(v ->
                startActivity(new Intent(requireContext(), ProfileActivity.class)));
        binding.searchTrigger.setOnClickListener(v ->
                startActivity(SearchActivity.createIntent(requireContext(), R.id.nav_home)));
        binding.btnScheduleViewAll.setOnClickListener(v ->
                startActivity(SearchActivity.createIntent(requireContext(), R.id.nav_home)));
        binding.btnAllHistory.setOnClickListener(v -> {
            if (requireActivity() instanceof MainActivity) {
                ((MainActivity) requireActivity()).showHistoryTab();
            }
        });
        binding.btnFirstUseAdd.setOnClickListener(v ->
                startActivity(new Intent(requireContext(), AddCorridorActivity.class)));
        binding.btnFirstUseExplore.setOnClickListener(v ->
                startActivity(SearchActivity.createIntent(requireContext(), R.id.nav_home)));

        binding.locationRow.setOnClickListener(v -> handleLocationRowClick());
        binding.btnLocationAllow.setOnClickListener(v -> handleLocationAllowClick());
        binding.scheduleLocationCard.setVisibility(View.GONE);
        binding.btnSuggestionMore.setOnClickListener(v -> showSuggestionMenu());
        binding.btnSuggestionConfirm.setOnClickListener(v ->
                showConfirmSuggestionSheet());
        binding.btnSuggestionDismiss.setOnClickListener(v ->
                handleSuggestionAction(SUGGESTION_ACTION_DISMISS));

        AppDatabase db = ((RunTimeApplication) requireActivity().getApplication()).getDatabase();
        db.routeDao().observeAllRoutes().observe(getViewLifecycleOwner(), rows -> {
            routes = rows != null ? rows : Collections.emptyList();
            renderAll();
        });
        db.stopDao().observeAllStops().observe(getViewLifecycleOwner(), stops -> {
            Map<String, StopEntity> map = new HashMap<>();
            if (stops != null) {
                for (StopEntity stop : stops) {
                    if (stop != null && stop.stopId != null) {
                        map.put(stop.stopId, stop);
                    }
                }
            }
            stopMap = map;
            renderAll();
        });
        db.routeDao().observeAllRouteStops().observe(getViewLifecycleOwner(), routeStops -> {
            Map<String, List<RouteStopEntity>> grouped = new HashMap<>();
            if (routeStops != null) {
                for (RouteStopEntity routeStop : routeStops) {
                    if (routeStop == null || routeStop.routeId == null) {
                        continue;
                    }
                    List<RouteStopEntity> list = grouped.get(routeStop.routeId);
                    if (list == null) {
                        list = new ArrayList<>();
                        grouped.put(routeStop.routeId, list);
                    }
                    list.add(routeStop);
                }
            }
            routeStopsByRoute = grouped;
            renderAll();
        });
        db.busDao().observeAllBuses().observe(getViewLifecycleOwner(), rows -> {
            buses = rows != null ? rows : Collections.emptyList();
            renderAll();
        });
        db.busDao().observeAllBusRoutes().observe(getViewLifecycleOwner(), rows -> {
            busRoutes = rows != null ? rows : Collections.emptyList();
            renderAll();
        });
        db.tripDao().observeCompletedTripHistory().observe(getViewLifecycleOwner(), rows -> {
            completedHistoryRows = rows != null ? rows : Collections.emptyList();
            renderRecentJourneys();
        });
        db.tripDao().observeCompletedTripsForSchedule().observe(
                getViewLifecycleOwner(), rows -> {
                    completedScheduleTrips = rows != null ? rows : Collections.emptyList();
                    renderSchedule();
                });
        db.journeySuggestionDao().observePendingSuggestionRows()
                .observe(getViewLifecycleOwner(), rows -> {
                    pendingSuggestion = null;
                    if (rows != null) {
                        for (JourneySuggestionRow row : rows) {
                            if (row != null && row.suggestion != null) {
                                pendingSuggestion = row;
                                break;
                            }
                        }
                    }
                    if (pendingSuggestion != null) {
                        refreshRecoverableTrips();
                    }
                    renderSuggestion();
                });
        TrackingSessionStore.getLiveSnapshot().observe(getViewLifecycleOwner(), snapshot -> {
            liveSnapshot = snapshot;
            renderLiveCard();
            renderSuggestion();
        });

        renderAll();
        refreshLocationState();
    }

    @Override
    public void onResume() {
        super.onResume();
        prefs = new AppPreferences(requireContext());
        refreshRecoverableTrips();
        refreshLocationState();
        renderLiveCard();
        renderRecentJourneys();
        renderSchedule();
        renderSuggestion();
    }

    @Override
    public void onPause() {
        super.onPause();
        if (locationLookupInFlight) {
            cancelActiveLocationRequest();
            locationRequestFailed = false;
        }
    }

    @Override
    public void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putBoolean(STATE_LOCATION_REQUESTED, locationRequestedOnce);
    }

    // ---------------------------------------------------------------------------------------
    // Rendering
    // ---------------------------------------------------------------------------------------

    private void renderAll() {
        if (binding == null) {
            return;
        }
        applyFirstUseOrder();
        renderLiveCard();
        renderRecentJourneys();
        renderSchedule();
        renderSuggestion();
    }

    private void applyFirstUseOrder() {
        boolean firstUse = HomePresentation.shouldShowFirstUse(routes);
        binding.firstUseCard.setVisibility(firstUse ? View.VISIBLE : View.GONE);
        boolean recentBeforeSchedule =
                binding.homeContent.indexOfChild(binding.recentSection)
                        < binding.homeContent.indexOfChild(binding.scheduleSection);
        if (recentBeforeSchedule == firstUse) {
            return;
        }
        binding.homeContent.removeView(binding.recentSection);
        int scheduleIndex = binding.homeContent.indexOfChild(binding.scheduleSection);
        int targetIndex = firstUse ? scheduleIndex : scheduleIndex + 1;
        binding.homeContent.addView(binding.recentSection, targetIndex);
    }

    private void renderLiveCard() {
        if (binding == null) {
            return;
        }
        TrackingSessionStore.LiveSnapshot snap = liveSnapshot;
        if (snap == null) {
            liveContent = null;
            binding.liveCard.setVisibility(View.GONE);
            return;
        }
        HomePresentation.LiveInput in = new HomePresentation.LiveInput();
        in.hasSnapshot = true;
        in.isTracking = snap.isTracking;
        in.isPaused = snap.isPaused;
        in.journeyStatus = snap.journeyStatus != null
                ? snap.journeyStatus : JourneyStatus.CANCELLED;
        in.finalized = snap.finalized;
        in.trackingQuality = snap.trackingQuality != null
                ? snap.trackingQuality : TrackingQuality.GPS_UNAVAILABLE;
        in.gpsAvailable = snap.gpsAvailable;
        in.gpsAccuracyMeters = snap.gpsAccuracyMeters;
        in.simulated = snap.simulated || snap.simulationFeedActive;
        in.accumulatedDelaySec = snap.accumulatedDelaySec;
        in.timestampMillis = snap.timestampMillis;
        in.nowMillis = System.currentTimeMillis();
        in.currentLocationTimestampMillis = snap.currentLocationTimestampMillis;

        RouteEntity route = findRoute(snap.routeId);
        StopEntity originStop = route != null ? stopMap.get(route.originStopId) : null;
        StopEntity destinationStop = route != null ? stopMap.get(route.destinationStopId) : null;
        if (route != null) {
            in.routeTitle = HomePresentation.formatRouteTitle(route, originStop, destinationStop);
        } else {
            in.routeTitle = snap.routeId != null ? snap.routeId : "";
        }
        in.originStopName = stopNameOf(originStop);
        in.currentStopName = stopNameById(snap.currentStopId);
        in.nextStopName = stopNameById(snap.nextStopId);
        in.nextStopEtaMillis = resolveNextStopEtaMillis(snap);

        HomePresentation.LiveCardContent content =
                HomePresentation.evaluateLive(in, ZoneId.systemDefault());
        liveContent = content;
        if (content.kind == HomePresentation.LiveCardKind.NONE) {
            binding.liveCard.setVisibility(View.GONE);
            return;
        }

        Context context = requireContext();
        binding.liveCard.setVisibility(View.VISIBLE);
        binding.liveCard.setCardBackgroundColor(ContextCompat.getColor(
                context, liveSurfaceColorRes(content.surface)));

        int statusColor = ContextCompat.getColor(context, liveToneColorRes(content.statusTone));
        binding.tvLiveStatus.setText(content.statusLabel);
        binding.tvLiveStatus.setTextColor(statusColor);
        binding.ivLiveStatusIcon.setImageResource(liveIconRes(content.statusIcon));
        binding.ivLiveStatusIcon.setImageTintList(ColorStateList.valueOf(statusColor));

        binding.tvLiveMeta.setText(content.metaText);
        binding.tvLiveMeta.setTextColor(ContextCompat.getColor(
                context, liveToneColorRes(content.metaTone)));
        applyLiveMetaTypography(content.metaStyle);
        binding.tvLiveMeta.setVisibility(content.metaText.isEmpty() ? View.GONE : View.VISIBLE);

        binding.tvLiveRoute.setText(content.routeTitle);
        binding.tvLiveDetail.setText(content.detailText);

        binding.btnLiveCta.setText(content.ctaLabel);
        binding.btnLiveCta.setIconResource(liveIconRes(content.ctaIcon));
        binding.btnLiveCta.setIconTint(ColorStateList.valueOf(
                ContextCompat.getColor(context, R.color.rt_on_primary)));
        final String routeId = snap.routeId;
        binding.btnLiveCta.setOnClickListener(v -> openTimeline(routeId));
    }

    private void renderSchedule() {
        if (binding == null) {
            return;
        }
        HomePresentation.ScheduleInput input = new HomePresentation.ScheduleInput();
        input.routes = routes;
        input.stops = new ArrayList<>(stopMap.values());
        input.buses = buses;
        input.busRoutes = busRoutes;
        input.routeStopsByRoute = routeStopsByRoute;
        input.completedTrips = completedScheduleTrips;
        ZoneId zone = ZoneId.systemDefault();
        input.zoneId = zone;
        LocalTime now = LocalTime.now(zone);
        input.nowMinuteOfDay = now.getHour() * 60 + now.getMinute();

        HomePresentation.ScheduleContent content = HomePresentation.selectSchedule(input);
        HomePresentation.ScheduleSectionState state =
                HomePresentation.scheduleSectionState(content != null);
        binding.scheduleCard.setVisibility(
                state == HomePresentation.ScheduleSectionState.CARD ? View.VISIBLE : View.GONE);
        binding.scheduleEmptyCard.setVisibility(
                state == HomePresentation.ScheduleSectionState.EMPTY ? View.VISIBLE : View.GONE);
        binding.scheduleLocationCard.setVisibility(View.GONE);

        if (state != HomePresentation.ScheduleSectionState.CARD || content == null) {
            return;
        }

        if (content.evidenceKind == HomePresentation.ScheduleEvidenceKind.LEARNED) {
            binding.tvScheduleEvidence.setText(getString(
                    R.string.home_schedule_evidence_learned_format,
                    getString(R.string.home_schedule_evidence_learned),
                    content.evidenceTripCount));
        } else {
            binding.tvScheduleEvidence.setText(scheduleEvidenceLabel(content.evidenceKind));
        }
        binding.tvScheduleDepartsLabel.setText(R.string.home_schedule_depart_usual);
        binding.tvScheduleDeparts.setText(
                HomePresentation.formatMinuteOfDay(content.departureMinuteOfDay));
        binding.tvScheduleRoute.setText(content.routeTitle);

        String operatorLabel = RouteScheduleFormatter.operatorLabel(
                requireContext(), content.operator);
        String serviceClassCode =
                ServiceClassProfile.of(content.serviceClass).getServiceClass().name();
        String serviceLabel = operatorLabel + " " + serviceClassCode;
        String busNumber = content.busLabel != null ? content.busLabel.trim() : "";
        String servicePrefix = serviceLabel + " ";
        if (busNumber.equalsIgnoreCase(serviceLabel)) {
            busNumber = "";
        } else if (busNumber.regionMatches(true, 0, servicePrefix, 0, servicePrefix.length())) {
            busNumber = busNumber.substring(servicePrefix.length()).trim();
        }
        binding.tvScheduleBusMeta.setText(busNumber.isEmpty()
                ? serviceLabel
                : getString(R.string.home_schedule_bus_meta_format, serviceLabel, busNumber));

        binding.scheduleTrackLiveWrap.setVisibility(
                content.routeId != null && !content.routeId.trim().isEmpty()
                        ? View.VISIBLE : View.GONE);

        if (content.durationMinutes != null) {
            binding.scheduleMiddleGroup.setVisibility(View.VISIBLE);
            binding.tvScheduleDuration.setText(getString(
                    R.string.home_schedule_duration_avg_format,
                    HomePresentation.formatDurationMinutes(content.durationMinutes)));
        } else {
            binding.scheduleMiddleGroup.setVisibility(View.GONE);
        }
        if (content.arrivalMinuteOfDay != null) {
            binding.scheduleArrivalGroup.setVisibility(View.VISIBLE);
            binding.tvScheduleArrival.setText(
                    HomePresentation.formatMinuteOfDay(content.arrivalMinuteOfDay));
        } else {
            binding.scheduleArrivalGroup.setVisibility(View.GONE);
        }
        final String routeId = content.routeId;
        binding.scheduleCard.setOnClickListener(v -> openTimeline(routeId));
    }

    private void renderRecentJourneys() {
        if (binding == null) {
            return;
        }
        List<TripHistoryRow> rows = new ArrayList<>();
        for (TripHistoryRow row : completedHistoryRows) {
            if (row != null && row.trip != null
                    && rows.size() < HomePresentation.RECENT_JOURNEY_LIMIT) {
                rows.add(row);
            }
        }
        boolean hasRows = !rows.isEmpty();
        binding.recentCard.setVisibility(hasRows ? View.VISIBLE : View.GONE);
        binding.recentEmptyCard.setVisibility(hasRows ? View.GONE : View.VISIBLE);
        binding.btnAllHistory.setVisibility(hasRows ? View.VISIBLE : View.GONE);
        if (!hasRows) {
            return;
        }

        ZoneId zone = ZoneId.systemDefault();
        LocalDate today = LocalDate.now(zone);
        Locale locale = Locale.getDefault();
        HomePresentation.RecentJourneyContent first =
                HomePresentation.recentJourney(rows.get(0), zone, today, locale);
        if (first != null) {
            bindRecentRow(binding.recentRow1, first, 0);
        }
        boolean hasSecond = rows.size() > 1;
        HomePresentation.RecentJourneyContent second = hasSecond
                ? HomePresentation.recentJourney(rows.get(1), zone, today, locale) : null;
        binding.recentRow2.getRoot().setVisibility(second != null ? View.VISIBLE : View.GONE);
        binding.recentDivider.setVisibility(second != null ? View.VISIBLE : View.GONE);
        if (second != null) {
            bindRecentRow(binding.recentRow2, second, 1);
        }
    }

    private void bindRecentRow(@NonNull ItemHomeRecentJourneyBinding rowBinding,
                               @NonNull HomePresentation.RecentJourneyContent content,
                               int index) {
        rowBinding.tvRecentCorridor.setText(content.corridorLabel);
        rowBinding.tvRecentTime.setText(content.timeLabel);
        rowBinding.tvRecentStatus.setText(content.statusLabel);
        int colorRes;
        if (content.statusTone == HomePresentation.RecentStatusTone.NEGATIVE) {
            colorRes = R.color.rt_error_text;
        } else if (content.statusTone == HomePresentation.RecentStatusTone.POSITIVE) {
            colorRes = R.color.rt_primary;
        } else {
            colorRes = R.color.rt_on_surface_variant;
        }
        rowBinding.tvRecentStatus.setTextColor(
                ContextCompat.getColor(requireContext(), colorRes));
        rowBinding.getRoot().setOnClickListener(v ->
                startActivity(TripDetailActivity.createIntent(
                        requireContext(), content.tripId)));
    }

    private void renderSuggestion() {
        if (binding == null) {
            return;
        }
        boolean autoEnabled = prefs != null && prefs.isAutoDetectionEnabled();
        boolean hasPending = pendingSuggestion != null && pendingSuggestion.suggestion != null;
        boolean activeTrip = isLiveSessionVisible();
        boolean interruptedTrip = hasPendingRecovery() || hasRecoverableTrips;
        boolean show = HomePresentation.shouldShowSuggestion(
                autoEnabled, hasPending, activeTrip, interruptedTrip);
        binding.suggestedCard.setVisibility(show ? View.VISIBLE : View.GONE);
        if (!show || pendingSuggestion == null) {
            return;
        }
        JourneySuggestionEntity suggestion = pendingSuggestion.suggestion;
        String stops = HomePresentation.formatSuggestionStops(pendingSuggestion);
        if (stops.isEmpty()) {
            String routeName = pendingSuggestion.routeName != null
                    ? pendingSuggestion.routeName.trim() : "";
            stops = routeName.isEmpty()
                    ? getString(R.string.home_suggestion_route_fallback) : routeName;
        }
        binding.tvSuggestionStops.setText(stops);
        binding.tvSuggestionTime.setText(HomePresentation.formatSuggestionTimeRange(
                suggestion.detectedStartMillis,
                suggestion.detectedEndMillis,
                ZoneId.systemDefault()));
    }

    // ---------------------------------------------------------------------------------------
    // Suggestion actions
    // ---------------------------------------------------------------------------------------

    private void showConfirmSuggestionSheet() {
        if (!isAdded() || pendingSuggestion == null || pendingSuggestion.suggestion == null) {
            return;
        }
        JourneySuggestionRow row = pendingSuggestion;
        JourneySuggestionEntity suggestion = row.suggestion;
        if (suggestion.suggestionId <= 0L) {
            return;
        }
        Context context = requireContext();
        DialogConfirmJourneyBinding sheet = DialogConfirmJourneyBinding.inflate(
                LayoutInflater.from(context));
        String source = firstNonEmpty(row.originStopName, row.originStopCode);
        String destination = firstNonEmpty(row.destinationStopName, row.destinationStopCode);
        sheet.tvJourneySource.setText(source != null
                ? source : getString(R.string.home_suggestion_source_fallback));
        sheet.tvJourneyDestination.setText(destination != null
                ? destination : getString(R.string.home_suggestion_destination_fallback));
        String detected = HomePresentation.formatSuggestionTimeRange(
                suggestion.detectedStartMillis,
                suggestion.detectedEndMillis,
                ZoneId.systemDefault());
        sheet.tvJourneyMeta.setText(getString(
                R.string.home_suggestion_confirm_meta, detected, suggestion.avgSpeedKmh));

        Dialog dialog = new Dialog(context);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setContentView(sheet.getRoot());
        dialog.setCancelable(true);
        dialog.setCanceledOnTouchOutside(true);
        sheet.btnJourneyAdd.setOnClickListener(v -> {
            dialog.dismiss();
            handleSuggestionAction(SUGGESTION_ACTION_CONFIRM);
        });
        sheet.btnJourneyNotBus.setOnClickListener(v -> {
            dialog.dismiss();
            handleSuggestionAction(SUGGESTION_ACTION_REJECT);
        });
        dialog.show();
        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            DisplayMetrics metrics = context.getResources().getDisplayMetrics();
            int gutter = Math.round(16f * metrics.density) * 2;
            int maxWidth = Math.round(380f * metrics.density) + gutter;
            window.setLayout(Math.min(metrics.widthPixels, maxWidth),
                    WindowManager.LayoutParams.WRAP_CONTENT);
            window.setGravity(Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
            window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            WindowManager.LayoutParams params = window.getAttributes();
            params.dimAmount = 0.4f;
            window.setAttributes(params);
        }
    }

    @Nullable
    private static String firstNonEmpty(@Nullable String first, @Nullable String second) {
        if (first != null && !first.trim().isEmpty()) {
            return first.trim();
        }
        if (second != null && !second.trim().isEmpty()) {
            return second.trim();
        }
        return null;
    }

    private void showSuggestionMenu() {
        if (binding == null) {
            return;
        }
        PopupMenu menu = new PopupMenu(requireContext(), binding.btnSuggestionMore);
        menu.getMenu().add(0, SUGGESTION_ACTION_DISMISS, 0, R.string.home_suggestion_dismiss);
        menu.getMenu().add(0, SUGGESTION_ACTION_REJECT, 1, R.string.home_suggestion_reject);
        menu.getMenu().add(0, SUGGESTION_ACTION_DISABLE, 2, R.string.home_suggestion_disable);
        menu.setOnMenuItemClickListener(item -> {
            handleSuggestionAction(item.getItemId());
            return true;
        });
        menu.show();
    }

    private void handleSuggestionAction(int action) {
        if (binding == null || !isAdded()) {
            return;
        }
        if (action == SUGGESTION_ACTION_DISABLE) {
            JourneyDetectionManager.setFeatureEnabled(requireContext(), false);
            renderSuggestion();
            Snackbar.make(binding.getRoot(), R.string.home_suggestion_disabled,
                    Snackbar.LENGTH_SHORT).show();
            return;
        }
        if (pendingSuggestion == null || pendingSuggestion.suggestion == null) {
            return;
        }
        final long suggestionId = pendingSuggestion.suggestion.suggestionId;
        final RunTimeApplication app =
                (RunTimeApplication) requireActivity().getApplication();
        final Context appContext = requireContext().getApplicationContext();
        app.getExecutors().diskIO().execute(() -> {
            boolean ok;
            int messageRes;
            if (action == SUGGESTION_ACTION_CONFIRM) {
                ok = JourneyDetectionRepository.confirmSuggestion(appContext, suggestionId);
                messageRes = ok ? R.string.home_suggestion_confirmed
                        : R.string.home_suggestion_action_failed;
            } else if (action == SUGGESTION_ACTION_REJECT) {
                ok = JourneyDetectionRepository.rejectSuggestion(appContext, suggestionId);
                messageRes = ok ? R.string.home_suggestion_rejected
                        : R.string.home_suggestion_action_failed;
            } else {
                ok = JourneyDetectionRepository.dismissSuggestion(appContext, suggestionId);
                messageRes = ok ? R.string.home_suggestion_dismissed
                        : R.string.home_suggestion_action_failed;
            }
            if (!ok) {
                android.util.Log.d("HomeSuggestion", "Suggestion action failed");
            }
            final int messageToShow = messageRes;
            app.getExecutors().mainThread().execute(() -> {
                if (binding == null || !isAdded()) {
                    return;
                }
                Snackbar.make(binding.getRoot(), messageToShow, Snackbar.LENGTH_SHORT).show();
            });
        });
    }

    private boolean hasPendingRecovery() {
        if (!isAdded()) {
            return false;
        }
        try {
            return !TrackingRecoveryStore.loadPendingRecoveries(
                    requireContext().getApplicationContext()).pendingStates.isEmpty();
        } catch (RuntimeException ignored) {
            return false;
        }
    }

    private void refreshRecoverableTrips() {
        if (!isAdded()) {
            return;
        }
        final RunTimeApplication app =
                (RunTimeApplication) requireActivity().getApplication();
        final int generation = ++recoverableCheckGeneration;
        app.getExecutors().diskIO().execute(() -> {
            boolean has = false;
            try {
                List<TripEntity> recoverable = app.getDatabase().tripDao()
                        .getRecoverableTripsSync();
                has = recoverable != null && !recoverable.isEmpty();
            } catch (RuntimeException ignored) {
                // Best-effort guard; recovery store check still applies.
            }
            final boolean result = has;
            app.getExecutors().mainThread().execute(() -> {
                if (binding == null || generation != recoverableCheckGeneration) {
                    return;
                }
                if (hasRecoverableTrips != result) {
                    hasRecoverableTrips = result;
                    renderSuggestion();
                }
            });
        });
    }

    private boolean isLiveSessionVisible() {
        TrackingSessionStore.LiveSnapshot snap = liveSnapshot;
        return snap != null
                && !snap.finalized
                && snap.journeyStatus != null
                && snap.journeyStatus.isRecoverable();
    }

    // ---------------------------------------------------------------------------------------
    // Location row
    // ---------------------------------------------------------------------------------------

    private boolean hasAnyLocationPermission() {
        Context context = getContext();
        if (context == null) {
            return false;
        }
        return PermissionHelper.hasPreciseLocationPermission(context)
                || PermissionHelper.hasCoarseLocationPermission(context);
    }

    private boolean hasForegroundLocationAccess() {
        Context context = getContext();
        if (context == null) {
            return false;
        }
        return hasAnyLocationPermission() && PermissionHelper.isLocationEnabled(context);
    }

    private void handleLocationRowClick() {
        Context context = getContext();
        if (context != null && hasAnyLocationPermission()
                && PermissionHelper.isLocationEnabled(context)) {
            requestFreshLocation();
            return;
        }
        locationExplainVisible = !locationExplainVisible;
        updateLocationExplainVisibility();
    }

    private void handleLocationAllowClick() {
        if (binding == null || !isAdded()) {
            return;
        }
        Context context = requireContext();
        if (!PermissionHelper.isLocationEnabled(context)) {
            launchLocationSettings(SettingsHandoffTarget.LOCATION_SERVICES);
            return;
        }
        if (hasForegroundLocationAccess()) {
            requestFreshLocation();
            return;
        }
        boolean canAsk = ActivityCompat.shouldShowRequestPermissionRationale(
                requireActivity(), Manifest.permission.ACCESS_FINE_LOCATION);
        if (locationRequestedOnce && !canAsk) {
            launchLocationSettings(SettingsHandoffTarget.FOREGROUND_LOCATION);
            return;
        }
        locationRequestedOnce = true;
        locationPermissionLauncher.launch(new String[]{
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION});
    }

    private void onLocationPermissionResult(@Nullable Map<String, Boolean> result) {
        if (binding == null || !isAdded()) {
            return;
        }
        boolean granted = false;
        if (result != null) {
            for (Boolean value : result.values()) {
                if (Boolean.TRUE.equals(value)) {
                    granted = true;
                    break;
                }
            }
        }
        if (granted) {
            locationExplainDenied = false;
        }
        if (hasAnyLocationPermission() && !PermissionHelper.isLocationEnabled(requireContext())) {
            launchLocationSettings(SettingsHandoffTarget.LOCATION_SERVICES);
        } else if (!hasAnyLocationPermission()) {
            boolean canAsk = ActivityCompat.shouldShowRequestPermissionRationale(
                    requireActivity(), Manifest.permission.ACCESS_FINE_LOCATION);
            if (locationRequestedOnce && !canAsk) {
                launchLocationSettings(SettingsHandoffTarget.FOREGROUND_LOCATION);
            } else {
                locationExplainDenied = true;
                locationExplainVisible = true;
            }
        }
        refreshLocationState();
        if (hasForegroundLocationAccess()) {
            requestFreshLocation();
        } else {
            updateLocationExplainVisibility();
        }
    }

    private void launchLocationSettings(SettingsHandoffTarget target) {
        Context context = getContext();
        if (context == null) {
            return;
        }
        boolean launched = SettingsHandoffLauncher.launch(context, target);
        if (!launched && binding != null) {
            Snackbar.make(binding.getRoot(), R.string.home_location_settings_unavailable,
                    Snackbar.LENGTH_SHORT).show();
        }
    }

    private void refreshLocationState() {
        if (binding == null) {
            return;
        }
        Context context = getContext();
        if (context == null) {
            return;
        }
        boolean hasPermission = hasAnyLocationPermission();
        boolean servicesEnabled = PermissionHelper.isLocationEnabled(context);
        boolean coarseOnly = hasPermission
                && !PermissionHelper.hasPreciseLocationPermission(context);
        long now = System.currentTimeMillis();
        if (locationHasFreshFix
                && !HomeLocationPolicy.isStillFresh(locationFixTimestampMillis, now)) {
            clearLocationFix();
        }
        if (!hasPermission || !servicesEnabled) {
            if (locationLookupInFlight || locationCancellationSignal != null
                    || !activeLocationListeners.isEmpty()) {
                cancelActiveLocationRequest();
            }
            clearLocationFix();
            locationRequestFailed = false;
        }
        HomeLocationPolicy.RowState state = HomeLocationPolicy.resolveRowState(
                hasPermission,
                servicesEnabled,
                locationLookupInFlight,
                locationHasFreshFix,
                coarseOnly,
                locationRequestFailed);
        applyLocationRowState(state);
        updateLocationExplainVisibility();
        renderSchedule();
    }

    private void applyLocationRowState(@NonNull HomeLocationPolicy.RowState state) {
        if (binding == null) {
            return;
        }
        Context context = requireContext();
        int iconRes;
        int tintRes;
        switch (state) {
            case LOCATION_NEEDED:
                iconRes = R.drawable.ic_location_off;
                tintRes = R.color.rt_warning;
                binding.tvLocationLabel.setText(R.string.home_location_needed);
                break;
            case LOCATION_OFF:
                iconRes = R.drawable.ic_location_off;
                tintRes = R.color.rt_warning;
                binding.tvLocationLabel.setText(R.string.home_location_off);
                break;
            case LOCATING:
                iconRes = R.drawable.ic_location_on;
                tintRes = R.color.rt_primary;
                binding.tvLocationLabel.setText(R.string.home_location_locating);
                break;
            case LOCATED_PRECISE:
                iconRes = R.drawable.ic_location_on;
                tintRes = R.color.rt_primary;
                binding.tvLocationLabel.setText(locationFixLabel != null
                        ? locationFixLabel : getString(R.string.home_location_ready));
                break;
            case LOCATED_APPROXIMATE:
                iconRes = R.drawable.ic_location_on;
                tintRes = R.color.rt_primary;
                binding.tvLocationLabel.setText(locationFixLabel != null
                        ? locationFixLabel : getString(R.string.home_location_approximate));
                break;
            case UNAVAILABLE:
                iconRes = R.drawable.ic_location_off;
                tintRes = R.color.rt_warning;
                binding.tvLocationLabel.setText(R.string.home_location_unavailable);
                break;
            case SHOW_MY_AREA:
            default:
                iconRes = R.drawable.ic_location_on;
                tintRes = R.color.rt_primary;
                binding.tvLocationLabel.setText(R.string.home_location_show);
                break;
        }
        binding.ivLocationIcon.setImageResource(iconRes);
        binding.ivLocationIcon.setImageTintList(ColorStateList.valueOf(
                ContextCompat.getColor(context, tintRes)));
    }

    private void updateLocationExplainVisibility() {
        if (binding == null) {
            return;
        }
        boolean hasPermission = hasAnyLocationPermission();
        boolean servicesEnabled = PermissionHelper.isLocationEnabled(requireContext());
        boolean showExplain = locationExplainVisible && !locationLookupInFlight;
        binding.locationExplainCard.setVisibility(showExplain ? View.VISIBLE : View.GONE);
        if (!hasPermission && locationExplainDenied) {
            binding.tvLocationExplain.setText(R.string.home_location_permission_denied);
        } else if (hasPermission && !servicesEnabled) {
            binding.tvLocationExplain.setText(R.string.home_location_off_explain);
        } else {
            binding.tvLocationExplain.setText(R.string.home_location_explain);
        }
        boolean permanentlyDenied = locationRequestedOnce
                && !hasPermission
                && !ActivityCompat.shouldShowRequestPermissionRationale(
                        requireActivity(), Manifest.permission.ACCESS_FINE_LOCATION);
        binding.btnLocationAllow.setText(
                permanentlyDenied || (hasPermission && !servicesEnabled)
                        ? R.string.home_location_settings_action
                        : R.string.home_location_allow);
    }

    private void clearLocationFix() {
        locationHasFreshFix = false;
        locationFixApproximate = false;
        locationFixTimestampMillis = 0L;
        locationFixLabel = null;
        locationLookupGeneration++;
    }

    private void cancelActiveLocationRequest() {
        locationRequestGeneration++;
        if (locationTimeoutRunnable != null) {
            locationTimeoutHandler.removeCallbacks(locationTimeoutRunnable);
            locationTimeoutRunnable = null;
        }
        if (locationCancellationSignal != null) {
            try {
                locationCancellationSignal.cancel();
            } catch (RuntimeException ignored) {
                // Signal already cancelled or unavailable.
            }
            locationCancellationSignal = null;
        }
        if (!activeLocationListeners.isEmpty()) {
            Context context = getContext();
            LocationManager manager = context == null ? null
                    : (LocationManager) context.getApplicationContext()
                    .getSystemService(Context.LOCATION_SERVICE);
            if (manager != null) {
                for (LocationListener listener : activeLocationListeners) {
                    try {
                        manager.removeUpdates(listener);
                    } catch (RuntimeException ignored) {
                        // Listener already removed.
                    }
                }
            }
            activeLocationListeners.clear();
        }
        locationLookupInFlight = false;
    }

    private void requestFreshLocation() {
        if (binding == null || !isAdded()) {
            return;
        }
        Context context = getContext();
        if (context == null) {
            return;
        }
        if (!hasForegroundLocationAccess()) {
            refreshLocationState();
            return;
        }
        cancelActiveLocationRequest();
        clearLocationFix();
        locationRequestFailed = false;
        locationExplainVisible = false;
        locationExplainDenied = false;
        locationLookupInFlight = true;
        refreshLocationState();

        LocationManager manager = (LocationManager) context.getApplicationContext()
                .getSystemService(Context.LOCATION_SERVICE);
        if (manager == null) {
            finishLocationRequestFailure();
            return;
        }
        boolean precise = PermissionHelper.hasPreciseLocationPermission(context);
        List<String> providers = new ArrayList<>();
        try {
            if (manager.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
                providers.add(LocationManager.GPS_PROVIDER);
            }
        } catch (RuntimeException ignored) {
            // Provider lookup unavailable.
        }
        try {
            if (manager.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) {
                providers.add(LocationManager.NETWORK_PROVIDER);
            }
        } catch (RuntimeException ignored) {
            // Provider lookup unavailable.
        }
        if (providers.isEmpty()) {
            finishLocationRequestFailure();
            return;
        }

        final int requestGeneration = ++locationRequestGeneration;
        locationTimeoutRunnable = () -> {
            if (requestGeneration == locationRequestGeneration && locationLookupInFlight) {
                finishLocationRequestFailure();
            }
        };
        locationTimeoutHandler.postDelayed(locationTimeoutRunnable, LOCATION_FIX_TIMEOUT_MS);
        RunTimeApplication app =
                (RunTimeApplication) context.getApplicationContext();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            CancellationSignal signal = new CancellationSignal();
            locationCancellationSignal = signal;
            for (String provider : providers) {
                try {
                    manager.getCurrentLocation(provider, signal,
                            app.getExecutors().mainThread(), location -> {
                                if (requestGeneration != locationRequestGeneration) {
                                    return;
                                }
                                handleFreshLocationCandidate(location);
                            });
                } catch (SecurityException | IllegalArgumentException ignored) {
                    // Try the remaining provider or let the timeout report unavailable.
                }
            }
        } else {
            for (String provider : providers) {
                LocationListener listener = new LocationListener() {
                    @Override
                    public void onLocationChanged(@NonNull Location location) {
                        if (requestGeneration != locationRequestGeneration) {
                            return;
                        }
                        handleFreshLocationCandidate(location);
                    }

                    @Override
                    public void onProviderEnabled(@NonNull String provider) {
                    }

                    @Override
                    public void onProviderDisabled(@NonNull String provider) {
                    }

                    @Override
                    @SuppressWarnings("deprecation")
                    public void onStatusChanged(String provider, int status, Bundle extras) {
                    }
                };
                activeLocationListeners.add(listener);
                try {
                    manager.requestSingleUpdate(provider, listener, Looper.getMainLooper());
                } catch (SecurityException | IllegalArgumentException ignored) {
                    activeLocationListeners.remove(listener);
                }
            }
            if (activeLocationListeners.isEmpty()) {
                finishLocationRequestFailure();
            }
        }
    }

    private void handleFreshLocationCandidate(@Nullable Location location) {
        if (binding == null || !isAdded() || location == null) {
            return;
        }
        Context context = getContext();
        if (context == null) {
            return;
        }
        boolean precise = PermissionHelper.hasPreciseLocationPermission(context);
        boolean coarseOnly = !precise;
        double accuracy = location.hasAccuracy() ? (double) location.getAccuracy() : Double.NaN;
        HomeLocationPolicy.FixValidation validation = HomeLocationPolicy.validateFix(
                location.getLatitude(),
                location.getLongitude(),
                accuracy,
                location.getTime(),
                System.currentTimeMillis(),
                coarseOnly);
        if (!validation.accepted) {
            return;
        }
        cancelActiveLocationRequest();
        locationRequestFailed = false;
        locationHasFreshFix = true;
        locationFixTimestampMillis = location.getTime();
        locationFixApproximate = coarseOnly;
        locationFixLabel = null;
        final boolean approximate = locationFixApproximate;
        final String placeholder = getString(approximate
                ? R.string.home_location_approximate : R.string.home_location_ready);
        binding.tvLocationLabel.setText(placeholder);
        updateLocationExplainVisibility();
        applyLocationRowState(approximate
                ? HomeLocationPolicy.RowState.LOCATED_APPROXIMATE
                : HomeLocationPolicy.RowState.LOCATED_PRECISE);

        final int lookupGeneration = ++locationLookupGeneration;
        final double lat = location.getLatitude();
        final double lon = location.getLongitude();
        final Context appContext = context.getApplicationContext();
        final RunTimeApplication app = (RunTimeApplication) appContext;
        app.getExecutors().diskIO().execute(() -> {
            String resolved = reverseGeocode(appContext, lat, lon);
            final String finalLabel;
            if (resolved == null || resolved.trim().isEmpty()) {
                finalLabel = placeholder;
            } else if (approximate) {
                finalLabel = appContext.getString(
                        R.string.home_location_approximate_format, resolved);
            } else {
                finalLabel = resolved;
            }
            app.getExecutors().mainThread().execute(() -> {
                if (binding == null || lookupGeneration != locationLookupGeneration
                        || !isAdded() || !locationHasFreshFix) {
                    return;
                }
                if (!HomeLocationPolicy.isStillFresh(
                        locationFixTimestampMillis, System.currentTimeMillis())) {
                    clearLocationFix();
                    locationRequestFailed = true;
                    refreshLocationState();
                    return;
                }
                locationFixLabel = finalLabel;
                applyLocationRowState(HomeLocationPolicy.resolveRowState(
                        hasAnyLocationPermission(),
                        PermissionHelper.isLocationEnabled(requireContext()),
                        false,
                        true,
                        locationFixApproximate,
                        false));
            });
        });
    }

    private void finishLocationRequestFailure() {
        cancelActiveLocationRequest();
        clearLocationFix();
        locationRequestFailed = true;
        refreshLocationState();
    }

    @Nullable
    private String reverseGeocode(@NonNull Context appContext, double lat, double lon) {
        try {
            if (!Geocoder.isPresent()) {
                return null;
            }
            Geocoder geocoder = new Geocoder(appContext, Locale.getDefault());
            List<Address> addresses = geocoder.getFromLocation(lat, lon, 1);
            if (addresses == null || addresses.isEmpty()) {
                return null;
            }
            Address address = addresses.get(0);
            if (address == null) {
                return null;
            }
            String locality = firstNonBlank(
                    address.getLocality(),
                    address.getSubLocality(),
                    address.getSubAdminArea());
            String region = firstNonBlank(address.getSubAdminArea(), address.getAdminArea());
            if (locality != null && region != null && !locality.equalsIgnoreCase(region)) {
                return locality + ", " + region;
            }
            if (locality != null) {
                return locality;
            }
            return region;
        } catch (IOException | RuntimeException ignored) {
            return null;
        }
    }

    @Nullable
    private static String firstNonBlank(@Nullable String... values) {
        if (values == null) {
            return null;
        }
        for (String value : values) {
            if (value != null && !value.trim().isEmpty()) {
                return value.trim();
            }
        }
        return null;
    }

    // ---------------------------------------------------------------------------------------
    // Helpers
    // ---------------------------------------------------------------------------------------

    private void openTimeline(@Nullable String routeId) {
        if (binding == null || !isAdded()) {
            return;
        }
        Intent intent = new Intent(requireContext(), TimelineActivity.class);
        if (routeId != null && !routeId.trim().isEmpty()) {
            intent.putExtra(TimelineActivity.EXTRA_ROUTE_ID, routeId.trim());
        }
        startActivity(intent);
    }

    @Nullable
    private RouteEntity findRoute(@Nullable String routeId) {
        if (routeId == null) {
            return null;
        }
        for (RouteEntity route : routes) {
            if (route != null && routeId.equals(route.routeId)) {
                return route;
            }
        }
        return null;
    }

    @NonNull
    private String stopNameById(@Nullable String stopId) {
        if (stopId == null || stopId.trim().isEmpty()) {
            return "";
        }
        return stopNameOf(stopMap.get(stopId));
    }

    @NonNull
    private static String stopNameOf(@Nullable StopEntity stop) {
        if (stop == null) {
            return "";
        }
        if (stop.stopName != null && !stop.stopName.trim().isEmpty()) {
            return stop.stopName.trim();
        }
        return stop.stopCode != null ? stop.stopCode.trim() : "";
    }

    private long resolveNextStopEtaMillis(@NonNull TrackingSessionStore.LiveSnapshot snap) {
        if (snap.nextStopId == null || snap.stops == null) {
            return 0L;
        }
        for (TrackingSessionStore.LiveStopSnapshot stop : snap.stops) {
            if (stop != null && snap.nextStopId.equals(stop.stopId)) {
                if (stop.liveReachMillis > 0L) {
                    return stop.liveReachMillis;
                }
                if (stop.baselineReachMillis > 0L) {
                    return stop.baselineReachMillis;
                }
            }
        }
        return 0L;
    }

    private int scheduleEvidenceLabel(HomePresentation.ScheduleEvidenceKind kind) {
        switch (kind) {
            case LEARNED:
                return R.string.home_schedule_evidence_learned;
            case USUAL:
            default:
                return R.string.home_schedule_evidence_usual;
        }
    }

    private static int liveSurfaceColorRes(HomePresentation.LiveCardSurface surface) {
        switch (surface) {
            case PRIMARY_CONTAINER_25:
                return R.color.rt_live_card_surface;
            case ALERT_SURFACE:
                return R.color.rt_alert_surface;
            case SECONDARY_CONTAINER_70:
                return R.color.rt_simulated_card_surface;
            case SURFACE_CONTAINER:
            default:
                return R.color.rt_surface_container;
        }
    }

    private static int liveToneColorRes(HomePresentation.LiveTone tone) {
        switch (tone) {
            case PRIMARY:
                return R.color.rt_primary;
            case ON_SURFACE:
                return R.color.rt_on_surface;
            case ERROR_TEXT:
                return R.color.rt_error_text;
            case ON_SECONDARY_CONTAINER:
                return R.color.rt_on_secondary_container;
            case ON_SURFACE_VARIANT:
            default:
                return R.color.rt_on_surface_variant;
        }
    }

    private static int liveIconRes(HomePresentation.LiveIcon icon) {
        switch (icon) {
            case PAUSE_CIRCLE:
                return R.drawable.ic_pause_circle;
            case MY_LOCATION:
                return R.drawable.ic_my_location;
            case GPS_OFF:
                return R.drawable.ic_gps_off;
            case SCIENCE:
                return R.drawable.ic_science;
            case ARROW_FORWARD:
                return R.drawable.ic_arrow_forward;
            case SENSORS:
            default:
                return R.drawable.ic_sensors;
        }
    }

    // ---------------------------------------------------------------------------------------
    // Exact Home typography (matches design_ref/final/final_ui/home_* tokens)
    // ---------------------------------------------------------------------------------------

    private void applyHomeTypography() {
        dmRegularFont = ResourcesCompat.getFont(requireContext(), R.font.dm_sans_regular);
        dmMediumFont = ResourcesCompat.getFont(requireContext(), R.font.dm_sans_medium);
        plexRegularFont = ResourcesCompat.getFont(requireContext(), R.font.ibm_plex_sans_regular);
        plexMediumFont = ResourcesCompat.getFont(requireContext(), R.font.ibm_plex_sans_medium);

        applyTypography(binding.topBar.tvBrandTitle, dmMediumFont, 22f, 28f, -0.018f, false);
        applyTypography(binding.tvLocationLabel, dmRegularFont, 13f, 18f, 0f, false);
        applyTypography(binding.tvLocationExplain, dmRegularFont, 13f, 18f, 0f, false);
        applyTypography(binding.btnLocationAllow, dmRegularFont, 12f, 14f, 0f, false);
        applyTypography(binding.tvSearchTrigger, dmRegularFont, 14f, 20f, 0f, false);

        applyTypography(binding.tvLiveStatus, dmMediumFont, 12f, 16f, 0f, false);
        applyTypography(binding.tvLiveMeta, dmMediumFont, 12f, 16f, 0f, true);
        applyTypography(binding.tvLiveRoute, dmMediumFont, 16f, 22f, 0f, false);
        applyTypography(binding.tvLiveDetail, dmRegularFont, 13f, 18f, 0f, true);
        applyTypography(binding.btnLiveCta, dmMediumFont, 12f, 16f, 0f, false);

        applyTypography(binding.tvFirstUseTitle, dmMediumFont, 18f, 24f, -0.011f, false);
        applyTypography(binding.tvFirstUseBody, dmRegularFont, 14f, 20f, 0f, false);
        applyTypography(binding.btnFirstUseAdd, dmMediumFont, 14f, 20f, 0f, false);
        applyTypography(binding.btnFirstUseExplore, dmMediumFont, 14f, 20f, 0f, false);

        applyTypography(binding.tvScheduleSectionTitle, dmMediumFont, 20f, 26f, -0.015f, false);
        applyTypography(binding.btnScheduleViewAll, dmMediumFont, 12f, 16f, 0f, false);
        applyTypography(binding.tvScheduleEvidence, dmMediumFont, 12f, 16f, 0f, false);
        applyTypography(binding.tvScheduleTrackLive, dmMediumFont, 12f, 16f, 0f, false);
        applyTypography(binding.tvScheduleRoute, dmMediumFont, 16f, 22f, 0f, false);
        applyTypography(binding.tvScheduleBusMeta, dmRegularFont, 13f, 18f, 0f, false);
        applyTypography(binding.tvScheduleDepartsLabel, dmRegularFont, 12f, 14f, 0f, false);
        applyTypography(binding.tvScheduleDeparts, plexMediumFont, 14f, 20f, 0f, true);
        applyTypography(binding.tvScheduleDuration, plexRegularFont, 12f, 16f, 0f, true);
        applyTypography(binding.tvScheduleArrivalLabel, dmRegularFont, 12f, 14f, 0f, false);
        applyTypography(binding.tvScheduleArrival, plexMediumFont, 14f, 20f, 0f, true);
        applyTypography(binding.tvScheduleEmptyTitle, dmMediumFont, 15f, 20f, 0f, false);
        applyTypography(binding.tvScheduleEmptyBody, dmRegularFont, 13f, 18f, 0f, false);
        applyTypography(binding.tvScheduleLocationTitle, dmMediumFont, 15f, 20f, 0f, false);
        applyTypography(binding.tvScheduleLocationBody, dmRegularFont, 13f, 18f, 0f, false);

        applyTypography(binding.tvRecentSectionTitle, dmMediumFont, 20f, 26f, -0.015f, false);
        applyTypography(binding.btnAllHistory, dmMediumFont, 12f, 16f, 0f, false);
        applyTypography(binding.tvRecentEmptyBody, dmRegularFont, 13f, 18f, 0f, false);
        applyRecentRowTypography(binding.recentRow1);
        applyRecentRowTypography(binding.recentRow2);

        applyTypography(binding.tvSuggestionLabel, dmRegularFont, 12f, 14f, 0f, false);
        applyTypography(binding.tvSuggestionTitle, dmMediumFont, 16f, 22f, 0f, false);
        applyTypography(binding.tvSuggestionTime, plexRegularFont, 12f, 16f, 0f, true);
        applyTypography(binding.tvSuggestionStops, dmRegularFont, 13f, 18f, 0f, false);
        applyTypography(binding.btnSuggestionDismiss, dmMediumFont, 12f, 16f, 0f, false);
        applyTypography(binding.btnSuggestionConfirm, dmMediumFont, 12f, 16f, 0f, false);
    }

    private void applyRecentRowTypography(@NonNull ItemHomeRecentJourneyBinding row) {
        applyTypography(row.tvRecentCorridor, dmMediumFont, 15f, 20f, 0f, false);
        applyTypography(row.tvRecentTime, plexRegularFont, 12f, 16f, 0f, true);
        applyTypography(row.tvRecentStatus, dmMediumFont, 12f, 16f, 0f, false);
    }

    private void applyLiveMetaTypography(HomePresentation.MetaTextStyle style) {
        switch (style) {
            case NUM_SM:
                applyTypography(binding.tvLiveMeta, plexRegularFont, 12f, 16f, 0f, true);
                break;
            case LABEL_SM:
                applyTypography(binding.tvLiveMeta, dmRegularFont, 12f, 14f, 0f, false);
                break;
            case LABEL_MD:
            default:
                applyTypography(binding.tvLiveMeta, dmMediumFont, 12f, 16f, 0f, true);
                break;
        }
    }

    private void applyTypography(@NonNull TextView view, @Nullable Typeface typeface,
                                 float sizeSp, float lineHeightSp, float letterSpacingEm,
                                 boolean tabularNums) {
        if (typeface != null) {
            view.setTypeface(typeface);
        }
        view.setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp);
        view.setLetterSpacing(letterSpacingEm);
        float density = getResources().getDisplayMetrics().scaledDensity;
        TextViewCompat.setLineHeight(view, Math.round(lineHeightSp * density));
        view.setAllCaps(false);
        view.setFontFeatureSettings(tabularNums ? "tnum" : null);
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        cancelActiveLocationRequest();
        locationLookupGeneration++;
        recoverableCheckGeneration++;
        binding = null;
    }
}
