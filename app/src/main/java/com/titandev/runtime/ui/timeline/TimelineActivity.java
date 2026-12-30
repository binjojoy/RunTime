package com.titandev.runtime.ui.timeline;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.app.Dialog;
import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.os.SystemClock;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.MenuItem;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.animation.LinearInterpolator;
import android.view.animation.PathInterpolator;
import android.widget.PopupMenu;
import android.widget.TextView;

import androidx.activity.EdgeToEdge;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.content.res.AppCompatResources;
import androidx.core.content.ContextCompat;
import androidx.core.content.res.ResourcesCompat;
import androidx.core.graphics.Insets;
import androidx.core.graphics.drawable.DrawableCompat;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.lifecycle.ViewModelProvider;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.snackbar.Snackbar;
import com.titandev.runtime.R;
import com.titandev.runtime.RunTimeApplication;
import com.titandev.runtime.data.local.AppPreferences;
import com.titandev.runtime.databinding.ActivityTimelineBinding;
import com.titandev.runtime.databinding.ItemLiveAlertBinding;
import com.titandev.runtime.domain.HaltReason;
import com.titandev.runtime.domain.JourneyStatus;
import com.titandev.runtime.domain.Operator;
import com.titandev.runtime.domain.ServiceClass;
import com.titandev.runtime.domain.StopType;
import com.titandev.runtime.domain.TrackingQuality;
import com.titandev.runtime.domain.TripState;
import com.titandev.runtime.permission.OemGuidanceProfile;
import com.titandev.runtime.permission.PermissionEducationSheet;
import com.titandev.runtime.permission.PermissionHelper;
import com.titandev.runtime.permission.SettingsGuidance;
import com.titandev.runtime.permission.SettingsHandoffTarget;
import com.titandev.runtime.tracking.LiveTrackingService;
import com.titandev.runtime.ui.compass.CompassActivity;
import com.titandev.runtime.ui.history.HistoryFormats;
import com.titandev.runtime.ui.history.TripDetailActivity;
import com.titandev.runtime.ui.widget.RunTimeSheetDialog;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Route timeline screen (UI-02): live route timeline, speedometer, docked details panel,
 * passing-stop groups, alert stack scaffold and live trip controls.
 */
public class TimelineActivity extends AppCompatActivity {

    public static final String EXTRA_ROUTE_ID = "routeId";
    public static final String EXTRA_BUS_ID = "timelineSelectedBusId";
    public static final String EXTRA_SERVICE_CLASS = "timelineSelectedServiceClass";
    public static final String EXTRA_OPERATOR = "timelineSelectedOperator";

    @NonNull
    public static Intent createSelectionIntent(
            @NonNull Context context,
            @NonNull String routeId,
            long busId,
            @NonNull ServiceClass serviceClass,
            @NonNull Operator operator) {
        Intent intent = new Intent(context, TimelineActivity.class);
        intent.putExtra(EXTRA_ROUTE_ID, routeId);
        if (busId > 0L) {
            intent.putExtra(EXTRA_BUS_ID, busId);
        }
        if (serviceClass != null) {
            intent.putExtra(EXTRA_SERVICE_CLASS, serviceClass.name());
        }
        if (operator != null) {
            intent.putExtra(EXTRA_OPERATOR, operator.name());
        }
        return intent;
    }

    private static final long PANEL_ENTER_MS = 320L;
    private static final long PANEL_EXIT_MS = 220L;
    private static final long ALERT_STATE_CHANGE_MS = 140L;
    private static final int ALERT_STACK_MAX_HEIGHT_DP = 180;
    private static final long GPS_RESTORED_NOTICE_MS = 6_000L;
    private static final double MAX_TRUSTED_ACCURACY_METERS = 100.0;
    private static final float BUS_SMOOTHING_TAU_SEC = 0.40f;
    private static final float BUS_SETTLE_EPSILON_PX = 0.4f;

    private enum Tone { ERROR, WARNING, PRIMARY, NEUTRAL }

    private static final class AlertCardHolder {
        final ItemLiveAlertBinding binding;
        String key = "";
        String message = "";
        String actionId;
        String actionLabel;
        LiveAlert.Severity severity;
        LiveAlert.Category category;

        AlertCardHolder(@NonNull ItemLiveAlertBinding binding) {
            this.binding = binding;
        }
    }

    private ActivityTimelineBinding binding;
    private TimelineViewModel viewModel;
    private TimelineStopAdapter adapter;
    private PermissionHelper permissionHelper;
    private final Map<Integer, Boolean> groupExpansionOverrides = new HashMap<>();
    private final Set<Integer> autoExpandedGroups = new HashSet<>();
    private final Set<Integer> currentExpandedGroups = new HashSet<>();
    private final LiveAlertQueue alertQueue = new LiveAlertQueue();
    private final Map<String, AlertCardHolder> alertCards = new LinkedHashMap<>();
    private final PathInterpolator alertStateEasing =
            new PathInterpolator(0.22f, 1f, 0.36f, 1f);
    private String lastAlertSessionKey = "";
    private boolean hasObservedGpsState = false;
    private boolean previousGpsUnavailable = false;
    private int gpsRestoreEpisode = 0;
    private long gpsRestoredUntilElapsed = 0L;
    @Nullable
    private String loadedRouteId;
    @Nullable
    private Long loadedBusId;
    @Nullable
    private ServiceClass loadedServiceClass;
    @Nullable
    private Operator loadedOperator;
    private boolean panelExpanded = false;
    private int pendingGroupRevealSequence = -1;
    @Nullable
    private ValueAnimator panelAnimator;
    @Nullable
    private ValueAnimator busFrameTicker;
    private long lastBusFrameMillis = 0L;
    private long lastSummaryTripId = -1L;
    /** TimelineContainer-space Y of the marker centre currently drawn on screen. */
    private float busDisplayedCenterY = Float.NaN;
    /** TimelineContainer-space Y the marker is easing toward. */
    private float busTargetCenterY = Float.NaN;
    private boolean busMarkerPositioned = false;
    @Nullable
    private TimelineViewModel.TimelineUiState lastRenderedState;
    private AppPreferences prefs;
    @Nullable
    private Dialog stopConfirmationDialog;
    @Nullable
    private String stopConfirmationDialogKey;
    private boolean awaitingPermissionSettings;
    private boolean pendingNotificationDenied;

    private final TimelinePresentation.PanelStateNarrator panelStateNarrator =
            new TimelinePresentation.PanelStateNarrator();

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        EdgeToEdge.enable(this);
        super.onCreate(savedInstanceState);
        binding = ActivityTimelineBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());
        if (getApplication() instanceof RunTimeApplication) {
            prefs = ((RunTimeApplication) getApplication()).getPreferences();
        } else {
            prefs = new AppPreferences(this);
        }

        applyWindowInsets();
        applyLiveTypography();

        binding.topBar.tvTimelineTitle.setText(R.string.timeline_title);
        binding.topBar.btnBack.setOnClickListener(v -> finish());
        binding.topBar.btnOverflow.setOnClickListener(this::showOverflowMenu);
        binding.topBar.btnBusPicker.setOnClickListener(v -> viewModel.cycleBus());
        binding.alertStackScroll.setMaxHeight(dp(ALERT_STACK_MAX_HEIGHT_DP));

        adapter = new TimelineStopAdapter();
        adapter.setOnGroupToggleListener(this::togglePassingGroup);
        binding.rvTimeline.setLayoutManager(new LinearLayoutManager(this));
        // Row geometry, rails and the live bus marker are updated on every live frame; the
        // default item animator cross-fades/reflows multiple rows at once and breaks that
        // alignment. Expanded passing rows get a controlled one-shot fade-in instead.
        binding.rvTimeline.setItemAnimator(null);
        binding.rvTimeline.setAdapter(adapter);
        updateTimelineBottomPadding(false);
        binding.rvTimeline.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override
            public void onScrolled(
                    @NonNull RecyclerView recyclerView, int dx, int dy) {
                updateLiveBusMarker(true);
            }
        });
        binding.rvTimeline.addOnLayoutChangeListener(
                (v, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) ->
                        v.post(() -> updateLiveBusMarker(true)));
        binding.rvTimeline.addOnChildAttachStateChangeListener(
                new RecyclerView.OnChildAttachStateChangeListener() {
                    @Override
                    public void onChildViewAttachedToWindow(@NonNull View view) {
                        view.post(() -> {
                            if (binding != null && !isFinishing() && !isDestroyed()) {
                                updateRowRailClips(view, isMarkerClipping());
                            }
                        });
                    }

                    @Override
                    public void onChildViewDetachedFromWindow(@NonNull View view) {
                    }
                });

        viewModel = new ViewModelProvider(this).get(TimelineViewModel.class);
        viewModel.getUiState().observe(this, this::renderState);

        permissionHelper = new PermissionHelper(this, new PermissionHelper.Callback() {
            @Override
            public void onPermissionsReady() {
                beginLiveTrip();
                if (pendingNotificationDenied) {
                    pendingNotificationDenied = false;
                    showNotificationDeniedDialog();
                } else {
                    permissionHelper.showBatteryHintIfNeeded();
                }
            }

            @Override
            public void onForegroundLocationDenied(boolean permanentlyDenied) {
                showLocationDeniedDialog(permanentlyDenied);
            }

            @Override
            public void onPreciseLocationRequired(boolean canAskAgain) {
                showPreciseLocationDialog(canAskAgain);
            }

            @Override
            public void onLocationServicesDisabled() {
                showLocationServicesDialog();
            }

            @Override
            public void onNotificationDenied() {
                pendingNotificationDenied = true;
            }

            @Override
            public void onNotificationPermissionRequired() {
                showNotificationEducationForRequest();
            }
        });

        binding.btnPanelHandle.setOnClickListener(v -> togglePanel());
        binding.btnPanelExpandText.setOnClickListener(v -> togglePanel());
        binding.panelSummaryRow.setOnClickListener(v -> togglePanel());
        attachPanelSwipe(binding.btnPanelHandle);
        attachPanelSwipe(binding.panelSummaryRow);
        attachPanelSwipe(binding.btnPanelExpandText);
        binding.btnActionStart.setOnClickListener(v -> requestTrackingWithEducation());
        binding.btnStopTrip.setOnClickListener(v -> viewModel.stopLiveTrip());
        binding.btnPauseResume.setOnClickListener(v -> viewModel.pauseOrResumeTrip());
        binding.btnConfirmDeparture.setOnClickListener(v -> showDepartureConfirmSheet());
        binding.btnConfirmArrival.setOnClickListener(v -> showArrivalConfirmSheet());
        binding.btnViewSummary.setOnClickListener(v -> {
            if (lastSummaryTripId <= 0L) {
                Snackbar.make(binding.getRoot(),
                        R.string.timeline_summary_unavailable, Snackbar.LENGTH_SHORT).show();
                return;
            }
            startActivity(TripDetailActivity.createIntent(this, lastSummaryTripId));
        });
        binding.speedometerDock.setClickable(false);
        binding.speedometerDock.setFocusable(false);
        binding.speedometerDock.setSpeed(false, 0.0);

        loadRouteFromIntent(getIntent(), true);
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        if (intent == null) {
            return;
        }
        setIntent(intent);
        loadRouteFromIntent(intent, false);
    }

    private void loadRouteFromIntent(@Nullable Intent intent, boolean force) {
        if (intent == null) {
            return;
        }
        String routeId = intent.getStringExtra(EXTRA_ROUTE_ID);
        long rawBusId = intent.getLongExtra(EXTRA_BUS_ID, -1L);
        Long busId = rawBusId > 0L ? rawBusId : null;
        ServiceClass preferredClass = parseServiceClass(
                intent.getStringExtra(EXTRA_SERVICE_CLASS));
        Operator preferredOperator = parseOperator(intent.getStringExtra(EXTRA_OPERATOR));
        boolean changed = force
                || !Objects.equals(routeId, loadedRouteId)
                || !Objects.equals(busId, loadedBusId)
                || preferredClass != loadedServiceClass
                || preferredOperator != loadedOperator;
        if (!changed) {
            return;
        }
        loadedRouteId = routeId;
        loadedBusId = busId;
        loadedServiceClass = preferredClass;
        loadedOperator = preferredOperator;
        if (viewModel != null) {
            viewModel.loadRoute(routeId, busId, preferredClass, preferredOperator);
        }
    }

    @Nullable
    private static ServiceClass parseServiceClass(@Nullable String raw) {
        if (raw == null || raw.trim().isEmpty()) {
            return null;
        }
        try {
            return ServiceClass.valueOf(raw.trim());
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }

    @Nullable
    private static Operator parseOperator(@Nullable String raw) {
        if (raw == null || raw.trim().isEmpty()) {
            return null;
        }
        try {
            return Operator.valueOf(raw.trim());
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (!awaitingPermissionSettings) {
            return;
        }
        awaitingPermissionSettings = false;
        if (isFinishing() || isDestroyed()) {
            return;
        }
        if (!permissionHelper.hasForegroundLocationPermission()
                || !PermissionHelper.isLocationEnabled(this)) {
            Snackbar.make(binding.getRoot(),
                    R.string.permission_still_missing_after_settings,
                    Snackbar.LENGTH_LONG).show();
            return;
        }
        permissionHelper.requestTrackingPermissions();
    }

    @Override
    protected void onDestroy() {
        cancelPanelAnimation();
        cancelBusMarkerFrameTicker();
        super.onDestroy();
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private void applyWindowInsets() {
        final int topBasePadding = binding.topAppBar.getPaddingTop();
        final int sheetBottomBasePadding = binding.bottomSheet.getPaddingBottom();

        ViewCompat.setOnApplyWindowInsetsListener(binding.timelineRoot, (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(systemBars.left, 0, systemBars.right, 0);
            binding.topAppBar.setPadding(
                    binding.topAppBar.getPaddingLeft(),
                    topBasePadding + systemBars.top,
                    binding.topAppBar.getPaddingRight(),
                    binding.topAppBar.getPaddingBottom());
            binding.bottomSheet.setPadding(
                    binding.bottomSheet.getPaddingLeft(),
                    binding.bottomSheet.getPaddingTop(),
                    binding.bottomSheet.getPaddingRight(),
                    sheetBottomBasePadding + systemBars.bottom);
            return insets;
        });
    }

    /**
     * Raw TTF resources referenced only from XML resolve through the platform font loader,
     * which is unavailable on older API levels and can fall back to the system font on some
     * OEM builds (wider glyph spacing and a lighter title/state label). Load the exact
     * bundled typefaces programmatically so the live header and panel state label always
     * render DM Sans Medium (500) / IBM Plex Sans with the design's metrics.
     */
    private void applyLiveTypography() {
        applyExactTypography(binding.topBar.tvTimelineTitle, R.font.dm_sans_medium,
                -0.011f, 24);
        applyExactTypography(binding.topBar.tvTimelineSubtitle, R.font.ibm_plex_sans_regular,
                0f, 16);
        applyExactTypography(binding.tvPanelStateLabel, R.font.dm_sans_medium, 0f, 22);
    }

    private void applyExactTypography(
            @NonNull TextView view, int fontRes, float letterSpacingEm, int lineHeightDp) {
        Typeface typeface = ResourcesCompat.getFont(this, fontRes);
        if (typeface != null) {
            view.setTypeface(typeface);
        }
        view.setLetterSpacing(letterSpacingEm);
        androidx.core.widget.TextViewCompat.setLineHeight(view, dp(lineHeightDp));
    }

    private void showOverflowMenu(View anchor) {
        PopupMenu popup = new PopupMenu(this, anchor);
        popup.getMenuInflater().inflate(R.menu.timeline_overflow_menu, popup.getMenu());
        MenuItem compassItem = popup.getMenu().findItem(R.id.action_direction_compass);
        if (compassItem != null) {
            Drawable compassIcon = ContextCompat.getDrawable(this, R.drawable.ic_explore);
            if (compassIcon != null) {
                Drawable tinted = DrawableCompat.wrap(compassIcon.mutate());
                DrawableCompat.setTint(tinted, ContextCompat.getColor(this, R.color.rt_primary));
                compassItem.setIcon(tinted);
            }
        }
        popup.setOnMenuItemClickListener(item -> {
            if (item.getItemId() == R.id.action_direction_compass) {
                Intent compassIntent = new Intent(this, CompassActivity.class);
                if (loadedRouteId != null) {
                    compassIntent.putExtra(CompassActivity.EXTRA_ROUTE_ID, loadedRouteId);
                }
                startActivity(compassIntent);
                return true;
            }
            return false;
        });
        popup.show();
    }

    private void togglePassingGroup(int mainSequenceOrder) {
        boolean currentlyOpen = currentExpandedGroups.contains(mainSequenceOrder);
        boolean willOpen = !currentlyOpen;
        groupExpansionOverrides.put(mainSequenceOrder, willOpen);
        pendingGroupRevealSequence = willOpen ? mainSequenceOrder : -1;
        TimelineViewModel.TimelineUiState state = lastRenderedState;
        if (state != null) {
            renderTimelineStops(state);
        }
    }

    /**
     * Whole top-panel area accepts vertical drags (pull up to expand, pull down to collapse)
     * while preserving normal taps. Works on clickable views because the OnTouchListener only
     * consumes once the vertical movement crosses the touch threshold.
     */
    private void attachPanelSwipe(@NonNull View target) {
        final int threshold = Math.max(
                ViewConfiguration.get(this).getScaledTouchSlop(), dp(16));
        final float[] downX = new float[1];
        final float[] downY = new float[1];
        final boolean[] swiped = new boolean[1];
        target.setOnTouchListener((v, event) -> {
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downX[0] = event.getRawX();
                    downY[0] = event.getRawY();
                    swiped[0] = false;
                    return false;
                case MotionEvent.ACTION_MOVE: {
                    if (swiped[0]) {
                        return true;
                    }
                    float dx = event.getRawX() - downX[0];
                    float dy = event.getRawY() - downY[0];
                    if (Math.abs(dy) >= threshold
                            && Math.abs(dy) > Math.abs(dx) * 1.25f) {
                        swiped[0] = true;
                        v.setPressed(false);
                        v.cancelLongPress();
                        boolean expand = dy < 0f;
                        if (expand != panelExpanded) {
                            setPanelExpanded(expand);
                        }
                        return true;
                    }
                    return false;
                }
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL: {
                    boolean handled = swiped[0];
                    swiped[0] = false;
                    return handled;
                }
                default:
                    return false;
            }
        });
    }

    private void dismissAlert(@NonNull String key) {
        if (!alertQueue.dismiss(key, SystemClock.elapsedRealtime())) {
            return;
        }
        TimelineViewModel.TimelineUiState state = lastRenderedState;
        if (state != null) {
            renderAlertStack(state);
        }
    }

    private void performAlertAction(@Nullable String actionId) {
        if (actionId == null) {
            return;
        }
        if (LiveAlert.ACTION_RESUME.equals(actionId)) {
            viewModel.pauseOrResumeTrip();
        }
    }

    private void togglePanel() {
        setPanelExpanded(!panelExpanded);
    }

    private void setPanelExpanded(boolean expanded) {
        if (panelExpanded == expanded) {
            return;
        }
        panelExpanded = expanded;
        binding.btnPanelHandle.setSelected(expanded);
        binding.btnPanelHandle.setContentDescription(getString(expanded
                ? R.string.timeline_less_details : R.string.timeline_panel_toggle_desc));
        binding.btnPanelExpandText.setVisibility(expanded ? View.GONE : View.VISIBLE);
        binding.panelSummaryRow.setGravity(expanded ? Gravity.CENTER_VERTICAL : Gravity.TOP);
        binding.tvPanelNextStop.setVisibility(expanded ? View.GONE : View.VISIBLE);
        animatePanelDetails(expanded);
        TimelineViewModel.TimelineUiState state = lastRenderedState;
        if (state != null) {
            renderPanel(state);
        }
    }

    private void animatePanelDetails(boolean expanded) {
        cancelPanelAnimation();
        final View details = binding.panelExpandedDetails;
        final ViewGroup.LayoutParams lp = details.getLayoutParams();
        PathInterpolator easing = new PathInterpolator(0.22f, 1f, 0.36f, 1f);
        if (!expanded) {
            int startHeight = details.getVisibility() == View.VISIBLE
                    ? details.getHeight() : 0;
            if (startHeight <= 0) {
                lp.height = ViewGroup.LayoutParams.WRAP_CONTENT;
                details.setAlpha(1f);
                details.setVisibility(View.GONE);
                return;
            }
            ValueAnimator animator = ValueAnimator.ofInt(startHeight, 0);
            animator.setDuration(PANEL_EXIT_MS);
            animator.setInterpolator(easing);
            animator.addUpdateListener(a -> {
                lp.height = (Integer) a.getAnimatedValue();
                details.setAlpha(1f - a.getAnimatedFraction());
                details.requestLayout();
            });
            animator.addListener(new AnimatorListenerAdapter() {
                @Override
                public void onAnimationEnd(Animator animation) {
                    lp.height = ViewGroup.LayoutParams.WRAP_CONTENT;
                    details.setAlpha(1f);
                    details.setVisibility(View.GONE);
                    details.requestLayout();
                    panelAnimator = null;
                }
            });
            panelAnimator = animator;
            animator.start();
            return;
        }

        details.setVisibility(View.VISIBLE);
        int width = binding.bottomSheet.getWidth()
                - binding.bottomSheet.getPaddingLeft() - binding.bottomSheet.getPaddingRight();
        details.measure(
                View.MeasureSpec.makeMeasureSpec(Math.max(0, width), View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        int targetHeight = details.getMeasuredHeight();
        lp.height = 0;
        details.setAlpha(0f);
        details.requestLayout();
        ValueAnimator animator = ValueAnimator.ofInt(0, targetHeight);
        animator.setDuration(PANEL_ENTER_MS);
        animator.setInterpolator(easing);
        animator.addUpdateListener(a -> {
            lp.height = (Integer) a.getAnimatedValue();
            details.setAlpha(a.getAnimatedFraction());
            details.requestLayout();
        });
        animator.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                lp.height = ViewGroup.LayoutParams.WRAP_CONTENT;
                details.setAlpha(1f);
                details.requestLayout();
                panelAnimator = null;
            }
        });
        panelAnimator = animator;
        animator.start();
    }

    private void cancelPanelAnimation() {
        if (panelAnimator != null) {
            panelAnimator.cancel();
            panelAnimator = null;
        }
    }

    private void beginLiveTrip() {
        if (isFinishing() || isDestroyed()) {
            return;
        }
        TimelineViewModel.TimelineUiState state = viewModel.getUiState().getValue();
        if (state != null && (state.isTracking || state.isVerifying)) {
            return;
        }
        if (!viewModel.canStartLiveTrip()) {
            String issue = viewModel.getRouteIssueMessage();
            if (!issue.isEmpty()) {
                Snackbar.make(binding.getRoot(), issue, Snackbar.LENGTH_LONG).show();
            } else {
                Snackbar.make(binding.getRoot(), R.string.timeline_no_route_ready,
                        Snackbar.LENGTH_SHORT).show();
            }
            return;
        }
        if (!permissionHelper.hasForegroundLocationPermission()) {
            return;
        }
        if (!PermissionHelper.isLocationEnabled(this)) {
            showLocationServicesDialog();
            return;
        }
        if (!viewModel.startLiveTrip()) {
            return;
        }
        String routeId = viewModel.getRouteId();
        if (routeId == null) {
            return;
        }
        Intent startIntent = LiveTrackingService.buildStartIntent(
                this,
                routeId,
                viewModel.getServiceClass(),
                viewModel.getOperator(),
                viewModel.getBusId());
        ContextCompat.startForegroundService(this, startIntent);
    }

    private void requestTrackingWithEducation() {
        if (isFinishing() || isDestroyed()) {
            return;
        }
        if (!PermissionHelper.isLocationEnabled(this)) {
            showLocationServicesDialog();
            return;
        }
        if (!permissionHelper.hasForegroundLocationPermission()) {
            if (permissionHelper.hasApproximateLocationPermission()) {
                showPreciseLocationDialog(true);
            } else {
                showPreciseEducationDialog();
            }
            return;
        }
        permissionHelper.requestTrackingPermissions();
    }

    private void showPreciseEducationDialog() {
        PermissionEducationSheet.show(
                this,
                PermissionEducationSheet.State.PRECISE,
                () -> permissionHelper.requestTrackingPermissions(),
                null,
                null);
    }

    private void showLocationDeniedDialog(boolean permanentlyDenied) {
        if (isFinishing() || isDestroyed()) {
            return;
        }
        if (permanentlyDenied) {
            showPermanentlyDeniedDialog();
            return;
        }
        PermissionEducationSheet.show(
                this,
                PermissionEducationSheet.State.DENIED,
                () -> permissionHelper.requestTrackingPermissions(),
                null,
                null);
    }

    private void showPermanentlyDeniedDialog() {
        PermissionEducationSheet.show(
                this,
                PermissionEducationSheet.State.PERMANENTLY_DENIED,
                () -> showPermissionGuidanceDialog(SettingsHandoffTarget.FOREGROUND_LOCATION),
                null,
                null);
    }

    private void showPreciseLocationDialog(boolean canAskAgain) {
        if (isFinishing() || isDestroyed()) {
            return;
        }
        PermissionEducationSheet.show(
                this,
                PermissionEducationSheet.State.APPROXIMATE,
                () -> {
                    if (canAskAgain) {
                        permissionHelper.requestTrackingPermissions();
                    } else {
                        showPermissionGuidanceDialog(SettingsHandoffTarget.FOREGROUND_LOCATION);
                    }
                },
                null,
                null);
    }

    private void showPermissionGuidanceDialog(SettingsHandoffTarget target) {
        if (isFinishing() || isDestroyed()) {
            return;
        }
        OemGuidanceProfile profile = SettingsGuidance.profile();
        RunTimeSheetDialog.builder(this)
                .label(getString(R.string.permission_settings_handoff_label))
                .labelColorRes(R.color.rt_on_surface_variant)
                .title(getString(SettingsGuidance.titleRes(profile, target)))
                .body(getString(SettingsGuidance.bodyRes(profile, target)))
                .note(getString(R.string.settings_guidance_alt_note))
                .secondary(getString(R.string.permission_not_now), null)
                .footerPrimary(getString(SettingsGuidance.positiveButtonRes(profile)), () -> {
                    if (permissionHelper.openPermissionSettings(target)) {
                        awaitingPermissionSettings = true;
                    }
                })
                .cardStyle(true)
                .show();
    }

    private void showLocationServicesDialog() {
        if (isFinishing() || isDestroyed()) {
            return;
        }
        PermissionEducationSheet.show(
                this,
                PermissionEducationSheet.State.LOCATION_SERVICES_OFF,
                () -> {
                    if (permissionHelper.openLocationSettings()) {
                        awaitingPermissionSettings = true;
                    }
                },
                null,
                null);
    }

    private void showDepartureConfirmSheet() {
        if (isFinishing() || isDestroyed()) {
            return;
        }
        TimelineViewModel.TimelineUiState state = lastRenderedState;
        if (state == null || !state.canConfirmDeparture || state.stops.isEmpty()) {
            return;
        }
        String origin = stopName(state, 0);
        if (origin.isEmpty()) {
            return;
        }
        RunTimeSheetDialog.builder(this)
                .cardStyle(true)
                .label(getString(R.string.timeline_departure_dialog_label))
                .labelColorRes(R.color.rt_on_surface_variant)
                .title(getString(R.string.timeline_departure_dialog_title, origin))
                .body(getString(R.string.timeline_departure_dialog_body_fmt, origin))
                .secondary(getString(R.string.timeline_departure_dialog_dismiss), null)
                .footerPrimary(getString(R.string.timeline_confirm_departure),
                        () -> {
                            if (viewModel != null) {
                                viewModel.confirmDeparture();
                            }
                        })
                .show();
    }

    private void showArrivalConfirmSheet() {
        if (isFinishing() || isDestroyed()) {
            return;
        }
        TimelineViewModel.TimelineUiState state = lastRenderedState;
        if (state == null || !state.arrivalConfirmationPending || state.stops.isEmpty()) {
            return;
        }
        String destination = stopName(state, state.stops.size() - 1);
        if (destination.isEmpty()) {
            destination = getString(R.string.timeline_title);
        }
        String label = state.distanceKm > 0.0
                ? getString(R.string.timeline_arrival_dialog_label_fmt,
                String.format(Locale.US, "%.1f km", state.distanceKm))
                : getString(R.string.timeline_arrival_dialog_generic_label);
        String liveBody;
        if (Double.isFinite(state.distanceToNextStopMeters)
                && state.distanceToNextStopMeters >= 0.0) {
            String distance = state.distanceToNextStopMeters < 1000.0
                    ? Math.round(state.distanceToNextStopMeters) + " m"
                    : String.format(Locale.US, "%.1f km",
                    state.distanceToNextStopMeters / 1000.0);
            liveBody = getString(R.string.timeline_arrival_dialog_body_fmt,
                    distance, destination);
            long lateMin = Math.round(Math.max(0L, state.accumulatedDelaySec) / 60.0);
            if (lateMin > 0L) {
                liveBody = liveBody + " " + getString(
                        R.string.timeline_arrival_dialog_delay_fmt, lateMin);
            }
        } else if (!state.noticeMessage.trim().isEmpty()) {
            liveBody = getString(R.string.timeline_live_state_prefix)
                    + state.noticeMessage.trim();
        } else {
            liveBody = getString(R.string.timeline_arrival_dialog_body_fallback_fmt,
                    destination);
        }
        final String destinationLabel = destination;
        RunTimeSheetDialog.builder(this)
                .label(label)
                .title(getString(R.string.timeline_arrival_dialog_title, destinationLabel))
                .body(liveBody)
                .secondary(getString(R.string.timeline_arrival_dialog_dismiss), null)
                .footerPrimary(getString(R.string.timeline_confirm_arrival),
                        () -> {
                            if (viewModel != null) {
                                viewModel.confirmArrival();
                            }
                        })
                .show();
    }

    private void showNotificationEducationForRequest() {
        PermissionEducationSheet.show(
                this,
                PermissionEducationSheet.State.NOTIFICATION,
                () -> permissionHelper.continueNotificationPermission(),
                () -> permissionHelper.skipNotificationPermission(),
                () -> permissionHelper.skipNotificationPermission());
    }

    private void showNotificationDeniedDialog() {
        if (isFinishing() || isDestroyed()) {
            return;
        }
        RunTimeSheetDialog.builder(this)
                .label(getString(R.string.permission_notification_off_title))
                .labelColorRes(R.color.rt_on_surface_variant)
                .title(getString(R.string.permission_notification_off_title))
                .body(getString(R.string.permission_notification_off_body))
                .note(getString(R.string.permission_notification_fallback))
                .secondary(getString(R.string.permission_notification_secondary), null)
                .footerPrimary(getString(R.string.permission_open_notification_settings), () -> {
                    permissionHelper.openNotificationSettings();
                    permissionHelper.showBatteryHintIfNeeded();
                })
                .onDismiss(() -> permissionHelper.showBatteryHintIfNeeded())
                .cardStyle(true)
                .show();
    }

    // ---------------------------------------------------------------------
    // State rendering
    // ---------------------------------------------------------------------

    private void renderState(@Nullable TimelineViewModel.TimelineUiState state) {
        if (state == null) {
            return;
        }
        lastRenderedState = state;
        String header = state.headerTitle.isEmpty()
                ? getString(R.string.timeline_title) : state.headerTitle;
        setTextIfChanged(binding.topBar.tvTimelineTitle, state.simulated
                ? getString(R.string.timeline_title_simulated_fmt, header) : header);
        String busText = state.busLabel.isEmpty()
                ? getString(R.string.timeline_default_bus) : state.busLabel;
        setTextIfChanged(binding.topBar.tvTimelineSubtitle,
                getString(R.string.timeline_bus_summary_fmt,
                        getString(operatorLabelRes(state.operator)),
                        getString(serviceClassLabelRes(state.serviceClass)),
                        busText));

        Tone delayTone = resolveDelayTone(state);
        String activeHaltContext = buildActivePassingHaltContext(state);
        boolean activeHaltAlert = isHaltAlertContext(activeHaltContext, delayTone);
        adapter.setRenderContext(
                isLiveSession(state),
                activeHaltContext,
                activeHaltAlert);

        renderTimelineStops(state);
        renderAlertStack(state);
        renderPanel(state);
        renderStopConfirmationDialog(state);
    }

    private void renderTimelineStops(@NonNull TimelineViewModel.TimelineUiState state) {
        boolean autoOpenAllowed = isLiveSession(state)
                && !isPaused(state)
                && state.journeyStatus != JourneyStatus.COMPLETED
                && !state.isVerifying;
        Set<Integer> autoExpanded = TimelineRows.defaultExpandedMainSequences(
                state.stops,
                activeIndex(state),
                autoOpenAllowed,
                state.arrivalConfirmationPending
                        || state.liveState == TripState.ARRIVAL_PENDING);
        if (!autoExpanded.equals(autoExpandedGroups)) {
            // Defaults follow the active state, but a group the user explicitly expanded or
            // collapsed stays under that manual override across all live updates.
            autoExpandedGroups.clear();
            autoExpandedGroups.addAll(autoExpanded);
        }
        Set<Integer> expanded = new HashSet<>(autoExpandedGroups);
        for (Map.Entry<Integer, Boolean> override : groupExpansionOverrides.entrySet()) {
            if (Boolean.TRUE.equals(override.getValue())) {
                expanded.add(override.getKey());
            } else {
                expanded.remove(override.getKey());
            }
        }
        currentExpandedGroups.clear();
        currentExpandedGroups.addAll(expanded);

        List<TimelineRows.Row> rows = TimelineRows.build(state.stops, expanded);
        int revealSequence = pendingGroupRevealSequence;
        pendingGroupRevealSequence = -1;
        int revealBatch = revealSequence >= 0
                ? adapter.prepareGroupReveal(rows, revealSequence) : -1;
        boolean empty = rows.isEmpty();
        if (empty) {
            binding.tvEmptyTimeline.setText(state.routeIssueMessage.isEmpty()
                    ? getString(R.string.timeline_empty_route) : state.routeIssueMessage);
        }
        binding.tvEmptyTimeline.setVisibility(empty ? View.VISIBLE : View.GONE);
        binding.rvTimeline.setVisibility(empty ? View.GONE : View.VISIBLE);
        if (empty) {
            hideLiveBusMarker();
        }
        adapter.setLiveClipActive(isLiveSession(state));
        adapter.submitList(rows, () -> {
            if (!isFinishing() && !isDestroyed()) {
                binding.rvTimeline.post(() -> updateLiveBusMarker(false));
            }
        });
        if (revealBatch >= 0) {
            binding.rvTimeline.postDelayed(
                    () -> adapter.clearPendingGroupReveal(revealBatch), 500L);
        }
    }

    private boolean isLiveSession(@NonNull TimelineViewModel.TimelineUiState state) {
        if (state.isTracking || state.isVerifying) {
            return true;
        }
        if (state.journeyStatus == JourneyStatus.COMPLETED
                || state.journeyStatus == JourneyStatus.INTERRUPTED
                || state.journeyStatus == JourneyStatus.PAUSED) {
            for (TimelineViewModel.TimelineStopItem item : state.stops) {
                if (item.liveStop != null) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean isRowMainStop(@NonNull TimelineViewModel.TimelineStopItem item) {
        return (item.routeStop != null && item.routeStop.isMainStop)
                || item.stop.stopType == StopType.STAND;
    }

    private int findNextMainIndex(
            @NonNull TimelineViewModel.TimelineUiState state,
            int fromExclusive) {
        int count = state.stops.size();
        if (count == 0) {
            return -1;
        }
        for (int i = fromExclusive + 1; i < count; i++) {
            if (isRowMainStop(state.stops.get(i))) {
                return i;
            }
        }
        if (fromExclusive + 1 < count) {
            return fromExclusive + 1;
        }
        return count - 1;
    }

    private int activeIndex(@NonNull TimelineViewModel.TimelineUiState state) {
        int count = state.stops.size();
        if (count == 0) {
            return -1;
        }
        if (state.currentStopIndex >= 0 && state.currentStopIndex < count) {
            return state.currentStopIndex;
        }
        return -1;
    }

    private double routeTotalKm(@NonNull TimelineViewModel.TimelineUiState state) {
        int count = state.stops.size();
        if (count == 0) {
            return Double.NaN;
        }
        double lastKm = state.stops.get(count - 1).routeStop.distanceFromOriginKm;
        if (Double.isFinite(lastKm) && lastKm > 0.0) {
            return lastKm;
        }
        if (Double.isFinite(state.distanceKm) && state.distanceKm > 0.0) {
            return state.distanceKm;
        }
        return Double.NaN;
    }

    private static double stopKm(@NonNull TimelineViewModel.TimelineStopItem item) {
        double km = item.routeStop.distanceFromOriginKm;
        return Double.isFinite(km) && km >= 0.0 ? km : 0.0;
    }

    private static String stopName(@NonNull TimelineViewModel.TimelineUiState state, int index) {
        if (index < 0 || index >= state.stops.size()) {
            return "";
        }
        String name = state.stops.get(index).stop.stopName;
        return name != null ? name.trim() : "";
    }

    private Tone resolveDelayTone(@NonNull TimelineViewModel.TimelineUiState state) {
        boolean idle = isIdlePreview(state);
        boolean completed = state.journeyStatus == JourneyStatus.COMPLETED;
        boolean paused = state.isPaused || state.journeyStatus == JourneyStatus.PAUSED;
        if (idle) {
            return Tone.NEUTRAL;
        }
        if (completed && isPartialCompleted(state)) {
            return Tone.NEUTRAL;
        }
        if (state.offRoute) {
            return Tone.ERROR;
        }
        if (state.isVerifying) {
            return Tone.NEUTRAL;
        }
        if (paused) {
            return Tone.NEUTRAL;
        }
        if (state.journeyStatus == JourneyStatus.INTERRUPTED) {
            return Tone.ERROR;
        }
        Integer delayMinutes = panelDelayMinutes(state);
        if (delayMinutes != null) {
            if (delayMinutes > 0) {
                return Tone.ERROR;
            }
            if (delayMinutes < 0) {
                return Tone.PRIMARY;
            }
        }
        return state.isTracking ? Tone.PRIMARY : Tone.NEUTRAL;
    }

    @Nullable
    private TimelineViewModel.TimelineStopItem delayComparisonItem(
            @NonNull TimelineViewModel.TimelineUiState state) {
        int count = state.stops.size();
        if (count == 0) {
            return null;
        }
        int index = count - 1;
        if (isPartialCompleted(state)) {
            int active = activeIndex(state);
            if (active >= 0 && active < count) {
                index = active;
            }
        }
        return state.stops.get(index);
    }

    @Nullable
    private Integer panelDelayMinutes(
            @NonNull TimelineViewModel.TimelineUiState state) {
        return TimelinePresentation.baselineVsLiveDelayMinutes(delayComparisonItem(state));
    }

    @Nullable
    private Long panelBaselineVsLiveDelaySec(
            @NonNull TimelineViewModel.TimelineUiState state) {
        return TimelinePresentation.baselineVsLiveDelaySec(delayComparisonItem(state));
    }

    private boolean isIdlePreview(@NonNull TimelineViewModel.TimelineUiState state) {
        return !state.isTracking && !state.isVerifying
                && state.journeyStatus != JourneyStatus.COMPLETED
                && state.journeyStatus != JourneyStatus.INTERRUPTED;
    }

    private boolean isPartialCompleted(@NonNull TimelineViewModel.TimelineUiState state) {
        int count = state.stops.size();
        int active = activeIndex(state);
        return state.journeyStatus == JourneyStatus.COMPLETED
                && count > 1 && active >= 0 && active < count - 1;
    }

    private int detailTargetIndex(@NonNull TimelineViewModel.TimelineUiState state) {
        int count = state.stops.size();
        if (count == 0) {
            return -1;
        }
        boolean idle = isIdlePreview(state);
        boolean completed = state.journeyStatus == JourneyStatus.COMPLETED;
        int active = activeIndex(state);
        if (idle) {
            return 0;
        }
        if (completed) {
            return isPartialCompleted(state) ? active : count - 1;
        }
        if (state.isVerifying && active < 0
                && state.journeyStatus == JourneyStatus.PENDING_LOCATION_VERIFICATION) {
            return 0;
        }
        if (active < 0) {
            return findNextMainIndex(state, 0);
        }
        if (active >= count - 1) {
            return count - 1;
        }
        return findNextMainIndex(state, active);
    }

    /**
     * Bottom-panel state text restricted to the five approved product labels:
     * Near X, Arrived X, At X, Departed X and Passing by X. The pure derivation lives in
     * {@link TimelinePresentation#formatPanelStateLabel} with a monotonic visit guard for
     * the Arrived -> At transition.
     */
    private String buildPanelStateLabel(@NonNull TimelineViewModel.TimelineUiState state) {
        return panelStateNarrator.resolve(state);
    }

    private String buildPanelNextStopLabel(@NonNull TimelineViewModel.TimelineUiState state) {
        int count = state.stops.size();
        if (count == 0) {
            return "";
        }
        int active = activeIndex(state);
        boolean completed = state.journeyStatus == JourneyStatus.COMPLETED;
        boolean partial = isPartialCompleted(state);
        boolean idle = isIdlePreview(state);

        if (completed) {
            if (partial) {
                return getString(R.string.timeline_ended_at_stop_fmt, stopName(state, active));
            }
            double total = routeTotalKm(state);
            if (Double.isFinite(total) && total > 0.0) {
                return getString(R.string.timeline_journey_completed_fmt,
                        TimelinePresentation.formatKmNumber(total));
            }
            return getString(R.string.timeline_journey_completed);
        }
        if (idle) {
            if (count == 1) {
                return getString(R.string.timeline_origin_fmt, stopName(state, 0));
            }
            return getString(R.string.timeline_next_stop_fmt,
                    stopName(state, findNextMainIndex(state, 0)));
        }
        if (state.isVerifying && active < 0
                && state.journeyStatus == JourneyStatus.PENDING_LOCATION_VERIFICATION) {
            return getString(R.string.timeline_origin_fmt, stopName(state, 0));
        }
        if (state.journeyStatus == JourneyStatus.INTERRUPTED && active < 0) {
            return getString(R.string.timeline_origin_fmt, stopName(state, 0));
        }
        int target = detailTargetIndex(state);
        if (active >= count - 1 || (target == count - 1 && active == count - 1)) {
            return getString(R.string.timeline_final_stop_fmt, stopName(state, count - 1));
        }
        if (state.arrivalConfirmationPending) {
            return getString(R.string.timeline_final_stop_fmt, stopName(state, count - 1));
        }
        return getString(R.string.timeline_next_stop_fmt, stopName(state, target));
    }

    private long targetReachMillis(
            @NonNull TimelineViewModel.TimelineUiState state,
            int index) {
        if (index < 0 || index >= state.stops.size()) {
            return 0L;
        }
        TimelineViewModel.TimelineStopItem item = state.stops.get(index);
        if (item.liveStop != null) {
            return item.liveStop.liveReachMillis;
        }
        return item.prediction != null ? item.prediction.avgReachMillis : 0L;
    }

    private long targetLeaveMillis(
            @NonNull TimelineViewModel.TimelineUiState state,
            int index) {
        if (index < 0 || index >= state.stops.size()) {
            return 0L;
        }
        TimelineViewModel.TimelineStopItem item = state.stops.get(index);
        if (item.liveStop != null) {
            return item.liveStop.liveLeaveMillis;
        }
        return item.prediction != null ? item.prediction.avgLeaveMillis : 0L;
    }

    private long baselineDepartureMillis(
            @NonNull TimelineViewModel.TimelineUiState state,
            int index) {
        if (index < 0 || index >= state.stops.size()) {
            return 0L;
        }
        TimelineViewModel.TimelineStopItem item = state.stops.get(index);
        if (item.prediction != null && item.prediction.avgLeaveMillis > 0L) {
            return item.prediction.avgLeaveMillis;
        }
        return item.prediction != null ? item.prediction.baselineLeaveMillis : 0L;
    }

    private String buildPanelArrivalBy(
            @NonNull TimelineViewModel.TimelineUiState state,
            boolean partial) {
        int count = state.stops.size();
        if (count == 0) {
            return getString(R.string.timeline_arrival_unavailable);
        }
        int finalIndex = count - 1;
        boolean idle = isIdlePreview(state);
        boolean completed = state.journeyStatus == JourneyStatus.COMPLETED;

        if (idle) {
            long eta = targetReachMillis(state, finalIndex);
            return eta > 0L ? getString(R.string.timeline_est_arrival_fmt,
                    HistoryFormats.time(eta)) : getString(R.string.timeline_arrival_unavailable);
        }
        if (completed) {
            int endIndex = partial ? activeIndex(state) : finalIndex;
            TimelineViewModel.TimelineStopItem endItem =
                    endIndex >= 0 && endIndex < count ? state.stops.get(endIndex) : null;
            long endTime = 0L;
            if (endItem != null) {
                if (endItem.liveStop != null) {
                    endTime = endItem.liveStop.liveReachMillis;
                    if (endTime <= 0L) {
                        endTime = endItem.liveStop.liveLeaveMillis;
                    }
                } else if (endItem.prediction != null) {
                    endTime = endItem.prediction.avgReachMillis;
                }
            }
            if (endTime <= 0L) {
                return getString(R.string.timeline_arrival_unavailable);
            }
            return partial
                    ? getString(R.string.timeline_ended_time_fmt, HistoryFormats.time(endTime))
                    : getString(R.string.timeline_arrived_time_fmt, HistoryFormats.time(endTime));
        }
        if (state.offRoute) {
            return getString(R.string.timeline_prediction_paused);
        }
        long eta = targetReachMillis(state, finalIndex);
        return eta > 0L
                ? getString(R.string.timeline_arrival_by_fmt, HistoryFormats.time(eta))
                : getString(R.string.timeline_arrival_unavailable);
    }

    private Tone resolveArrivalTone(
            @NonNull TimelineViewModel.TimelineUiState state,
            Tone delayTone) {
        boolean idle = isIdlePreview(state);
        boolean completed = state.journeyStatus == JourneyStatus.COMPLETED;
        if (idle) {
            return Tone.NEUTRAL;
        }
        if (state.offRoute) {
            return Tone.ERROR;
        }
        if (completed) {
            return delayTone;
        }
        boolean paused = state.isPaused || state.journeyStatus == JourneyStatus.PAUSED;
        if (delayTone == Tone.ERROR || delayTone == Tone.PRIMARY) {
            return delayTone;
        }
        if (state.isTracking && !paused) {
            return Tone.PRIMARY;
        }
        return Tone.NEUTRAL;
    }

    private String buildDelayDetail(@NonNull TimelineViewModel.TimelineUiState state) {
        boolean idle = isIdlePreview(state);
        boolean completed = state.journeyStatus == JourneyStatus.COMPLETED;
        boolean paused = state.isPaused || state.journeyStatus == JourneyStatus.PAUSED;
        Integer delayMinutes = panelDelayMinutes(state);
        String signedDetail = delayMinutes != null
                ? TimelinePresentation.formatDelayOrEarlyMinutes(delayMinutes)
                : getString(R.string.timeline_delay_unknown);

        if (idle) {
            return getString(R.string.timeline_on_baseline_schedule);
        }
        if (completed) {
            if (isPartialCompleted(state)) {
                double partialKm = partialDistanceKm(state);
                return Double.isFinite(partialKm)
                        ? getString(R.string.timeline_partial_journey_fmt,
                        TimelinePresentation.formatKmNumber(partialKm))
                        : getString(R.string.timeline_partial_journey_fmt, "--");
            }
            return signedDetail;
        }
        if (state.isVerifying) {
            return getString(R.string.timeline_checking_position);
        }
        if (paused) {
            return getString(R.string.timeline_tracking_paused_detail);
        }
        if (state.offRoute) {
            return getString(R.string.timeline_outside_route);
        }
        if (state.journeyStatus == JourneyStatus.INTERRUPTED) {
            return getString(R.string.timeline_tracking_interrupted_detail);
        }
        if (!state.gpsAvailable && state.isTracking) {
            return getString(R.string.timeline_last_known_delay_fmt, signedDetail);
        }
        return signedDetail;
    }

    private double partialDistanceKm(@NonNull TimelineViewModel.TimelineUiState state) {
        int active = activeIndex(state);
        if (active < 0 || active >= state.stops.size()) {
            return Double.NaN;
        }
        double km = state.stops.get(active).routeStop.distanceFromOriginKm;
        return Double.isFinite(km) && km >= 0.0 ? km : Double.NaN;
    }

    private String buildProgressText(@NonNull TimelineViewModel.TimelineUiState state) {
        int count = state.stops.size();
        if (count == 0) {
            return getString(R.string.timeline_distance_unavailable);
        }
        boolean idle = isIdlePreview(state);
        boolean completed = state.journeyStatus == JourneyStatus.COMPLETED;
        boolean partial = isPartialCompleted(state);
        int active = activeIndex(state);
        double total = routeTotalKm(state);
        double remainingMeters = Double.NaN;

        if (completed) {
            if (!partial) {
                remainingMeters = 0.0;
            } else if (Double.isFinite(total) && active >= 0) {
                double alightKm = stopKm(state.stops.get(active));
                double remainingKm = Math.max(0.0, total - alightKm);
                if (remainingKm > 0.0) {
                    remainingMeters = remainingKm * 1000.0;
                }
            }
            if (!Double.isFinite(remainingMeters)
                    && Double.isFinite(state.remainingDistanceMeters)
                    && state.remainingDistanceMeters > 0.0) {
                remainingMeters = state.remainingDistanceMeters;
            }
        } else if (idle) {
            if (Double.isFinite(total)) {
                remainingMeters = total * 1000.0;
            }
        } else if (state.isTracking && Double.isFinite(state.remainingDistanceMeters)
                && (state.remainingDistanceMeters > 0.0 || active >= count - 1)) {
            remainingMeters = state.remainingDistanceMeters;
        } else if (Double.isFinite(total)) {
            double currentKm = active >= 0 ? stopKm(state.stops.get(active)) : 0.0;
            remainingMeters = Math.max(0.0, total - currentKm) * 1000.0;
        }
        if (!Double.isFinite(remainingMeters)) {
            if (Double.isFinite(state.remainingDistanceMeters)
                    && state.remainingDistanceMeters > 0.0) {
                remainingMeters = state.remainingDistanceMeters;
            } else {
                return getString(R.string.timeline_distance_unavailable);
            }
        }
        return TimelinePresentation.formatRemainingToDestination(remainingMeters);
    }

    private double distanceToTargetMeters(
            @NonNull TimelineViewModel.TimelineUiState state,
            int targetIndex,
            int active) {
        int count = state.stops.size();
        if (targetIndex < 0 || targetIndex >= count) {
            return Double.NaN;
        }
        double targetKm = stopKm(state.stops.get(targetIndex));
        double currentKm;
        if (state.isTracking && Double.isFinite(state.distanceAlongRouteKm)
                && state.distanceAlongRouteKm >= 0.0) {
            currentKm = state.distanceAlongRouteKm;
        } else {
            currentKm = active >= 0 && active < count ? stopKm(state.stops.get(active)) : 0.0;
        }
        if (Double.isFinite(targetKm) && targetKm > 0.0 && targetKm >= currentKm) {
            double distance = (targetKm - currentKm) * 1000.0;
            if (distance > 0.0 || targetIndex == active) {
                return distance;
            }
        }
        if (targetIndex == active + 1
                && Double.isFinite(state.distanceToNextStopMeters)
                && state.distanceToNextStopMeters >= 0.0) {
            return state.distanceToNextStopMeters;
        }
        return Double.NaN;
    }

    private String buildDetailNextDist(
            @NonNull TimelineViewModel.TimelineUiState state,
            int targetIndex) {
        int count = state.stops.size();
        int active = activeIndex(state);
        boolean idle = isIdlePreview(state);
        boolean completed = state.journeyStatus == JourneyStatus.COMPLETED;
        boolean partial = isPartialCompleted(state);

        if (idle || (state.isVerifying && active < 0
                && state.journeyStatus == JourneyStatus.PENDING_LOCATION_VERIFICATION
                && targetIndex == 0)) {
            return getString(R.string.timeline_origin_stand);
        }
        if (completed) {
            return partial ? getString(R.string.timeline_alighting_stop_dist)
                    : getString(R.string.timeline_final_stop_dist);
        }
        if (targetIndex == count - 1 && active >= count - 1) {
            if (state.arrivalConfirmationPending
                    && Double.isFinite(state.distanceToNextStopMeters)
                    && state.distanceToNextStopMeters >= 0.0) {
                return TimelinePresentation.formatDistanceAway(state.distanceToNextStopMeters);
            }
            return getString(R.string.timeline_final_stop_dist);
        }
        double distance = distanceToTargetMeters(state, targetIndex, active);
        if (state.isTracking && !state.gpsAvailable) {
            return TimelinePresentation.formatDistanceAwayEstimated(distance);
        }
        return TimelinePresentation.formatDistanceAway(distance);
    }

    private String buildDetailNextTimes(
            @NonNull TimelineViewModel.TimelineUiState state,
            int targetIndex,
            boolean partial) {
        int count = state.stops.size();
        if (targetIndex < 0 || targetIndex >= count) {
            return getString(R.string.timeline_eta_unavailable);
        }
        boolean idle = isIdlePreview(state);
        int active = activeIndex(state);
        boolean completed = state.journeyStatus == JourneyStatus.COMPLETED;
        TimelineViewModel.TimelineStopItem target = state.stops.get(targetIndex);

        if (idle || (state.isVerifying && active < 0
                && state.journeyStatus == JourneyStatus.PENDING_LOCATION_VERIFICATION
                && targetIndex == 0)) {
            long departure = baselineDepartureMillis(state, 0);
            return departure > 0L
                    ? getString(R.string.timeline_departs_only_fmt, HistoryFormats.time(departure))
                    : getString(R.string.timeline_departure_unavailable);
        }
        if (completed && partial) {
            long reached = 0L;
            long alighted = 0L;
            if (target.liveStop != null) {
                reached = target.liveStop.liveReachMillis;
                alighted = target.liveStop.liveLeaveMillis;
            } else if (target.prediction != null) {
                reached = target.prediction.avgReachMillis;
                alighted = target.prediction.avgLeaveMillis;
            }
            if (reached > 0L && alighted > 0L) {
                return getString(R.string.timeline_reached_alighted_fmt,
                        HistoryFormats.time(reached), HistoryFormats.time(alighted));
            }
            if (reached > 0L) {
                return getString(R.string.timeline_reached_only_fmt, HistoryFormats.time(reached));
            }
            return getString(R.string.timeline_times_unavailable);
        }
        if (completed) {
            long arrival = targetReachMillis(state, targetIndex);
            if (arrival <= 0L) {
                arrival = targetLeaveMillis(state, targetIndex);
            }
            return arrival > 0L
                    ? getString(R.string.timeline_arrival_time_fmt, HistoryFormats.time(arrival))
                    : getString(R.string.timeline_eta_unavailable);
        }
        long reach = targetReachMillis(state, targetIndex);
        long leave = targetLeaveMillis(state, targetIndex);
        if (reach > 0L && leave > 0L) {
            return getString(R.string.timeline_arrival_times_fmt,
                    HistoryFormats.time(reach), HistoryFormats.time(leave));
        }
        if (reach > 0L) {
            return getString(R.string.timeline_arrival_time_fmt, HistoryFormats.time(reach));
        }
        if (leave > 0L) {
            return getString(R.string.timeline_departs_only_fmt, HistoryFormats.time(leave));
        }
        return getString(R.string.timeline_eta_unavailable);
    }

    /**
     * Only real halt/traffic-block conditions are surfaced under the active stop row and in
     * the expanded detail card. Ordinary movement / approaching / boarding text is omitted
     * because the product state label above already communicates it.
     */
    @Nullable
    private String buildActiveHaltContext(@NonNull TimelineViewModel.TimelineUiState state) {
        if (state.journeyStatus == JourneyStatus.COMPLETED) {
            return null;
        }
        if (!state.isTracking || state.isVerifying || state.offRoute) {
            return null;
        }
        if (state.isPaused || state.journeyStatus == JourneyStatus.PAUSED) {
            return null;
        }
        if (state.activeHaltReason == HaltReason.UNEXPECTED_HALT
                || state.liveState == TripState.UNEXPECTED_HALT) {
            return TimelinePresentation.formatHaltedDuration(state.currentHaltDurationSec);
        }
        if (state.activeHaltReason == HaltReason.TRAFFIC_BLOCK
                || state.liveState == TripState.TRAFFIC_BLOCK) {
            return getString(R.string.timeline_ctx_traffic);
        }
        return null;
    }

    @Nullable
    private String buildActivePassingHaltContext(
            @NonNull TimelineViewModel.TimelineUiState state) {
        return buildActiveHaltContext(state);
    }

    @Nullable
    private String buildDetailHaltContext(@NonNull TimelineViewModel.TimelineUiState state) {
        return buildActiveHaltContext(state);
    }

    private boolean isHaltAlertContext(@Nullable String context, Tone delayTone) {
        if (context == null || context.isEmpty()) {
            return false;
        }
        return TimelinePresentation.isHaltAlertTone(context) || delayTone == Tone.ERROR;
    }

    private boolean isPaused(@NonNull TimelineViewModel.TimelineUiState state) {
        return state.isPaused || state.journeyStatus == JourneyStatus.PAUSED;
    }

    private boolean isSpeedAvailable(@NonNull TimelineViewModel.TimelineUiState state) {
        if (!state.isTracking || isPaused(state)) {
            return false;
        }
        if (!state.gpsAvailable) {
            return false;
        }
        if (!Double.isFinite(state.speedKmh) || state.speedKmh < 0.0) {
            return false;
        }
        // A missing or poor-accuracy fix cannot justify presenting a current speed.
        if (!Double.isFinite(state.gpsAccuracyMeters)
                || state.gpsAccuracyMeters > MAX_TRUSTED_ACCURACY_METERS) {
            return false;
        }
        return true;
    }

    private void renderPanel(@NonNull TimelineViewModel.TimelineUiState state) {
        boolean idle = isIdlePreview(state);
        boolean completed = state.journeyStatus == JourneyStatus.COMPLETED;
        boolean partial = isPartialCompleted(state);
        Tone delayTone = resolveDelayTone(state);
        int targetIndex = detailTargetIndex(state);
        int count = state.stops.size();

        setTextIfChanged(binding.tvPanelStateLabel, buildPanelStateLabel(state));
        setTextIfChanged(binding.tvPanelNextStop, buildPanelNextStopLabel(state));
        Integer collapsedDelayMinutes = panelDelayMinutes(state);
        setTextIfChanged(binding.tvPanelExpandLabel,
                collapsedDelayMinutes != null
                        ? TimelinePresentation.formatDelayOrEarlyMinutes(collapsedDelayMinutes)
                        : buildDelayDetail(state));
        int expandLabelColor = delayTone == Tone.ERROR ? R.color.rt_error_text
                : (delayTone == Tone.PRIMARY ? R.color.rt_primary
                : R.color.rt_on_surface_variant);
        setTextColorIfChanged(binding.tvPanelExpandLabel, expandLabelColor);
        setTypefaceIfChanged(binding.tvPanelExpandLabel,
                delayTone == Tone.ERROR || delayTone == Tone.PRIMARY
                        ? R.font.dm_sans_medium : R.font.dm_sans_regular);
        binding.btnPanelExpandText.setVisibility(panelExpanded ? View.GONE : View.VISIBLE);

        Tone arrivalTone = resolveArrivalTone(state, delayTone);
        setTextIfChanged(binding.tvPanelArrivalBy, buildPanelArrivalBy(state, partial));
        applyTone(binding.tvPanelArrivalBy, arrivalTone, R.color.rt_on_surface, true);

        setTextIfChanged(binding.tvDetailDelayText, buildDelayDetail(state));
        int delayColor = delayTone == Tone.ERROR ? R.color.rt_error_text
                : (delayTone == Tone.PRIMARY ? R.color.rt_primary : R.color.rt_on_surface_variant);
        setTextColorIfChanged(binding.tvDetailDelayText, delayColor);
        setTypefaceIfChanged(binding.tvDetailDelayText, R.font.dm_sans_medium);

        setTextIfChanged(binding.tvDetailProgressText, buildProgressText(state));

        if (targetIndex >= 0 && targetIndex < count) {
            String targetName = stopName(state, targetIndex);
            if (completed && partial) {
                setTextIfChanged(binding.tvDetailNextName, getString(
                        R.string.timeline_alight_stop_detail_fmt, targetName));
            } else {
                setTextIfChanged(binding.tvDetailNextName, getString(
                        R.string.timeline_next_stop_detail_fmt, targetName));
            }
            setTypefaceIfChanged(binding.tvDetailNextName, R.font.dm_sans_medium);
            setTextIfChanged(binding.tvDetailNextDist,
                    buildDetailNextDist(state, targetIndex));
            setTextIfChanged(binding.tvDetailNextTimes,
                    buildDetailNextTimes(state, targetIndex, partial));
        } else {
            setTextIfChanged(binding.tvDetailNextName, "");
            setTextIfChanged(binding.tvDetailNextDist, "");
            setTextIfChanged(binding.tvDetailNextTimes,
                    getString(R.string.timeline_eta_unavailable));
        }

        String haltContext = buildDetailHaltContext(state);
        boolean hasHaltContext = haltContext != null && !haltContext.isEmpty();
        setVisibleIfChanged(binding.tvDetailHaltContext, hasHaltContext);
        if (hasHaltContext) {
            setTextIfChanged(binding.tvDetailHaltContext, haltContext);
            boolean haltError = TimelinePresentation.isHaltAlertTone(haltContext);
            setTextColorIfChanged(binding.tvDetailHaltContext,
                    haltError ? R.color.rt_error_text : R.color.rt_on_surface_variant);
            setTypefaceIfChanged(binding.tvDetailHaltContext,
                    haltError ? R.font.dm_sans_medium : R.font.dm_sans_regular);
        }

        renderActions(state, completed);
        updateSpeedometer(state);
        binding.tvPanelNextStop.setVisibility(panelExpanded ? View.GONE : View.VISIBLE);
    }

    private void applyTone(
            @NonNull TextView view,
            @NonNull Tone tone,
            int neutralColorRes,
            boolean mediumWhenAccent) {
        int colorRes;
        boolean medium;
        if (tone == Tone.ERROR) {
            colorRes = R.color.rt_error_text;
            medium = true;
        } else if (tone == Tone.PRIMARY) {
            colorRes = R.color.rt_primary;
            medium = true;
        } else {
            colorRes = neutralColorRes;
            medium = !mediumWhenAccent;
        }
        setTextColorIfChanged(view, colorRes);
        setTypefaceIfChanged(view,
                medium ? R.font.ibm_plex_sans_medium : R.font.ibm_plex_sans_regular);
    }

    private void setTextIfChanged(@NonNull TextView view, @Nullable CharSequence text) {
        CharSequence safe = text != null ? text : "";
        CharSequence current = view.getText();
        if (current != null && current.toString().contentEquals(safe)) {
            return;
        }
        view.setText(safe);
    }

    private void setTextColorIfChanged(@NonNull TextView view, int colorRes) {
        int color = ContextCompat.getColor(this, colorRes);
        if (view.getCurrentTextColor() == color) {
            return;
        }
        view.setTextColor(color);
    }

    private void setTypefaceIfChanged(@NonNull TextView view, int fontRes) {
        Object tag = view.getTag(R.id.tvPanelArrivalBy);
        if (tag instanceof Integer && ((Integer) tag) == fontRes) {
            return;
        }
        Typeface typeface = ResourcesCompat.getFont(this, fontRes);
        if (typeface != null) {
            view.setTypeface(typeface);
        }
        view.setTag(R.id.tvPanelArrivalBy, fontRes);
    }

    private void setVisibleIfChanged(@NonNull View view, boolean visible) {
        int target = visible ? View.VISIBLE : View.GONE;
        if (view.getVisibility() == target) {
            return;
        }
        view.setVisibility(target);
    }

    private void updateSpeedometer(@NonNull TimelineViewModel.TimelineUiState state) {
        boolean hasLiveSession = state.isTracking || state.isVerifying;
        boolean showGauge = !panelExpanded && hasLiveSession
                && state.journeyStatus != JourneyStatus.CANCELLED
                && state.journeyStatus != JourneyStatus.COMPLETED
                && state.journeyStatus != JourneyStatus.INTERRUPTED;
        updateTimelineBottomPadding(showGauge);
        if (!showGauge) {
            binding.speedometerDock.setVisibility(View.GONE);
            binding.speedometerDock.setSpeed(false, 0.0);
            return;
        }
        binding.speedometerDock.setVisibility(View.VISIBLE);
        boolean available = isSpeedAvailable(state);
        binding.speedometerDock.setSpeed(available, available ? state.speedKmh : 0.0);
    }

    private void updateTimelineBottomPadding(boolean gaugeVisible) {
        if (binding == null) {
            return;
        }
        int bottom = gaugeVisible
                ? getResources().getDimensionPixelSize(
                        R.dimen.rt_timeline_speedometer_clearance)
                : getResources().getDimensionPixelSize(R.dimen.rt_space_sm);
        RecyclerView rv = binding.rvTimeline;
        if (rv.getPaddingBottom() != bottom) {
            rv.setPadding(rv.getPaddingLeft(), rv.getPaddingTop(),
                    rv.getPaddingRight(), bottom);
        }
    }

    private void renderActions(
            @NonNull TimelineViewModel.TimelineUiState state,
            boolean completed) {
        boolean tracking = state.isTracking;
        boolean verifying = state.isVerifying;
        boolean paused = isPaused(state);
        boolean showStart = !tracking && !verifying && !completed
                && state.journeyStatus != JourneyStatus.INTERRUPTED;
        boolean showConfirmDeparture = state.canConfirmDeparture;
        boolean showConfirmArrival = state.arrivalConfirmationPending;
        boolean showPauseResume = tracking && !showConfirmArrival;
        boolean showSummary = completed;
        lastSummaryTripId = showSummary ? state.tripId : -1L;
        boolean showStop = tracking || verifying || state.journeyStatus == JourneyStatus.INTERRUPTED;
        if (showConfirmDeparture) {
            showStop = true;
        }
        if (paused && tracking) {
            showPauseResume = true;
        }

        setActionVisible(binding.btnActionStart, showStart);
        setActionVisible(binding.btnConfirmDeparture, showConfirmDeparture);
        setActionVisible(binding.btnConfirmArrival, showConfirmArrival);
        setActionVisible(binding.btnPauseResume, showPauseResume);
        setActionVisible(binding.btnViewSummary, showSummary);
        setActionVisible(binding.btnStopTrip, showStop);

        if (showStart) {
            styleAction(binding.btnActionStart,
                    R.string.timeline_start_trip,
                    R.drawable.bg_action_primary,
                    R.drawable.ic_play_arrow_filled,
                    R.color.rt_on_primary,
                    R.color.rt_on_primary);
        }
        if (showConfirmDeparture) {
            styleAction(binding.btnConfirmDeparture,
                    R.string.timeline_confirm_departure,
                    R.drawable.bg_action_primary,
                    R.drawable.ic_departure_board,
                    R.color.rt_on_primary,
                    R.color.rt_on_primary);
        }
        if (showConfirmArrival) {
            styleAction(binding.btnConfirmArrival,
                    R.string.timeline_confirm_arrival,
                    R.drawable.bg_action_primary,
                    R.drawable.ic_check_circle,
                    R.color.rt_on_primary,
                    R.color.rt_on_primary);
        }
        if (showPauseResume) {
            if (paused) {
                styleAction(binding.btnPauseResume,
                        R.string.timeline_resume,
                        R.drawable.bg_action_primary,
                        R.drawable.ic_play_arrow_filled,
                        R.color.rt_on_primary,
                        R.color.rt_on_primary);
            } else {
                styleAction(binding.btnPauseResume,
                        R.string.timeline_pause,
                        R.drawable.bg_action_neutral,
                        R.drawable.ic_pause,
                        R.color.rt_on_surface,
                        R.color.rt_on_surface);
            }
        }
        if (showSummary) {
            styleAction(binding.btnViewSummary,
                    R.string.timeline_action_view_summary,
                    R.drawable.bg_action_primary,
                    R.drawable.ic_summarize,
                    R.color.rt_on_primary,
                    R.color.rt_on_primary);
        }
        if (showStop) {
            styleAction(binding.btnStopTrip,
                    R.string.timeline_stop_trip,
                    R.drawable.bg_action_danger,
                    R.drawable.ic_stop_circle_filled,
                    R.color.rt_error_text,
                    R.color.rt_error_text);
        }
        applyActionSpacing(showStart, showConfirmDeparture, showConfirmArrival,
                showPauseResume, showSummary, showStop);
    }

    private void styleAction(
            @NonNull TimelineActionButton button,
            int labelRes,
            int backgroundRes,
            int iconRes,
            int iconTintRes,
            int textColorRes) {
        button.setText(labelRes);
        button.setActionBackground(backgroundRes);
        button.setActionIcon(iconRes, ContextCompat.getColor(this, iconTintRes));
        button.setTextColor(ContextCompat.getColor(this, textColorRes));
    }

    private void setActionVisible(@NonNull View view, boolean visible) {
        setVisibleIfChanged(view, visible);
    }

    private void applyActionSpacing(
            boolean start,
            boolean confirmDep,
            boolean confirmArr,
            boolean pauseResume,
            boolean summary,
            boolean stop) {
        boolean first = true;
        first = applyActionMargin(binding.btnActionStart, start, first);
        first = applyActionMargin(binding.btnConfirmDeparture, confirmDep, first);
        first = applyActionMargin(binding.btnConfirmArrival, confirmArr, first);
        first = applyActionMargin(binding.btnPauseResume, pauseResume, first);
        first = applyActionMargin(binding.btnViewSummary, summary, first);
        applyActionMargin(binding.btnStopTrip, stop, first);
    }

    private boolean applyActionMargin(@NonNull View view, boolean visible, boolean first) {
        if (!visible) {
            return first;
        }
        ViewGroup.MarginLayoutParams lp = (ViewGroup.MarginLayoutParams) view.getLayoutParams();
        int margin = first ? 0 : dp(8);
        if (lp.getMarginStart() != margin) {
            lp.setMarginStart(margin);
            view.setLayoutParams(lp);
        }
        return false;
    }

    // ---------------------------------------------------------------------
    // In-app live alert queue (newest first, independently dismissible)
    // ---------------------------------------------------------------------

    private boolean isGpsUnavailable(@NonNull TimelineViewModel.TimelineUiState state) {
        return !state.gpsAvailable || state.trackingQuality == TrackingQuality.GPS_UNAVAILABLE;
    }

    @NonNull
    private String alertSessionKey(@NonNull TimelineViewModel.TimelineUiState state) {
        if (state.tripId > 0L) {
            return "trip:" + state.tripId;
        }
        boolean hasSession = state.isTracking || state.isVerifying || isPaused(state)
                || state.journeyStatus == JourneyStatus.COMPLETED
                || state.journeyStatus == JourneyStatus.INTERRUPTED;
        return hasSession ? "route:" + state.headerTitle : "idle";
    }

    @NonNull
    private List<LiveAlert> buildAlerts(
            @NonNull TimelineViewModel.TimelineUiState state, long nowElapsed) {
        List<LiveAlert> alerts = new ArrayList<>();
        boolean completed = state.journeyStatus == JourneyStatus.COMPLETED;
        boolean cancelled = state.journeyStatus == JourneyStatus.CANCELLED;
        boolean paused = isPaused(state);
        boolean activeTrip = (state.isTracking || paused) && !completed && !cancelled;
        int count = state.stops.size();
        int active = activeIndex(state);
        int stopIndex = active >= 0 ? active
                : (count > 0 ? Math.max(0, Math.min(count - 1, state.currentStopIndex)) : -1);
        String nearStop = stopIndex >= 0 ? stopName(state, stopIndex) : "";
        boolean gpsUnavailableNow = isGpsUnavailable(state);

        if (activeTrip) {
            if (state.offRoute) {
                alerts.add(LiveAlert.candidate("off-route",
                        LiveAlert.Category.OFF_ROUTE,
                        LiveAlert.Severity.ERROR,
                        getString(R.string.timeline_alert_off_route)));
            }
            if (state.trackingQuality == TrackingQuality.RECOVERY_PENDING) {
                alerts.add(LiveAlert.candidate("rejoin-verification",
                        LiveAlert.Category.REJOIN_VERIFICATION,
                        LiveAlert.Severity.WARNING,
                        getString(R.string.timeline_alert_rejoin_verifying)));
            }
            if (gpsUnavailableNow) {
                String text = state.gpsAvailable
                        ? getString(R.string.timeline_alert_gps_weak)
                        : getString(R.string.timeline_alert_gps_unavailable);
                alerts.add(LiveAlert.candidate("gps-unavailable",
                        LiveAlert.Category.GPS_UNAVAILABLE,
                        LiveAlert.Severity.WARNING,
                        text));
            } else if (gpsRestoreEpisode > 0
                    && nowElapsed < gpsRestoredUntilElapsed
                    && state.isTracking && !paused) {
                alerts.add(LiveAlert.candidate("gps-restored:" + gpsRestoreEpisode,
                        LiveAlert.Category.GPS_RESTORED,
                        LiveAlert.Severity.SUCCESS,
                        getString(R.string.timeline_alert_gps_restored)));
            }
            if (state.liveState == TripState.TRAFFIC_BLOCK
                    && (prefs == null || prefs.areTrafficAlertsEnabled())) {
                long delaySec = state.accumulatedDelaySec > 0L
                        ? state.accumulatedDelaySec : Math.max(0L, state.trafficSec);
                long delayMinutes = Math.max(1L, Math.round(delaySec / 60.0));
                String text = nearStop.isEmpty()
                        ? getString(R.string.timeline_traffic_alert_generic, delayMinutes)
                        : getString(R.string.timeline_traffic_alert_fmt, nearStop, delayMinutes);
                // Episode key stays stable while the same traffic state persists at this stop;
                // a delay value change updates the existing alert in place.
                alerts.add(LiveAlert.candidate("traffic:" + stopIndex,
                        LiveAlert.Category.TRAFFIC,
                        LiveAlert.Severity.ERROR,
                        text));
            }
            boolean unexpectedHalt = state.activeHaltReason == HaltReason.UNEXPECTED_HALT
                    || state.liveState == TripState.UNEXPECTED_HALT;
            if (unexpectedHalt && !paused
                    && (prefs == null || prefs.areHaltAlertsEnabled())) {
                String text = nearStop.isEmpty()
                        ? getString(R.string.timeline_alert_unexpected_halt_generic)
                        : getString(R.string.timeline_alert_unexpected_halt_fmt, nearStop);
                alerts.add(LiveAlert.candidate("halt:" + stopIndex,
                        LiveAlert.Category.UNEXPECTED_HALT,
                        LiveAlert.Severity.ERROR,
                        text));
            }
            if (state.liveState == TripState.CREEPING_CONGESTION) {
                String text = nearStop.isEmpty()
                        ? getString(R.string.timeline_ctx_slow)
                        : getString(R.string.timeline_slow_movement_near_fmt, nearStop);
                alerts.add(LiveAlert.candidate("slow:" + stopIndex,
                        LiveAlert.Category.SLOW,
                        LiveAlert.Severity.WARNING,
                        text));
            }
            if (paused) {
                alerts.add(LiveAlert.candidate("paused",
                        LiveAlert.Category.PAUSED,
                        LiveAlert.Severity.NEUTRAL,
                        getString(R.string.timeline_alert_paused),
                        true,
                        LiveAlert.ACTION_RESUME,
                        getString(R.string.notification_tracking_action_resume)));
            }
            if (state.simulationFeedActive || state.simulated) {
                alerts.add(LiveAlert.candidate("simulated",
                        LiveAlert.Category.SIMULATED,
                        LiveAlert.Severity.NEUTRAL,
                        getString(R.string.timeline_alert_simulated)));
            }
        }

        // Snapshot notices become queue alerts instead of overlapping bottom Snackbars. The
        // critical arrival / stop confirmation remains in its modal dialog and is never turned
        // into a dismissible banner.
        String notice = state.noticeMessage != null ? state.noticeMessage.trim() : "";
        if (!notice.isEmpty() && !isConfirmationNotice(state, notice)) {
            boolean duplicate = (gpsUnavailableNow && activeTrip
                    && notice.equals(getString(R.string.timeline_notice_gps_unavailable)))
                    || ((state.offRoute && activeTrip)
                    && notice.equals(getString(R.string.timeline_notice_off_route)));
            if (!duplicate) {
                String noticeKey = "notice:" + Integer.toHexString(notice.hashCode());
                LiveAlert.Severity severity = cancelled || state.journeyStatus == JourneyStatus.INTERRUPTED
                        ? LiveAlert.Severity.ERROR
                        : LiveAlert.Severity.NEUTRAL;
                alerts.add(LiveAlert.candidate(noticeKey,
                        LiveAlert.Category.NOTICE,
                        severity,
                        notice));
            }
        }
        return alerts;
    }

    private boolean isConfirmationNotice(
            @NonNull TimelineViewModel.TimelineUiState state, @NonNull String notice) {
        if (state.arrivalConfirmationPending || state.stopConfirmationPending) {
            return true;
        }
        return notice.equals(getString(R.string.timeline_notice_confirm_arrival));
    }

    private void renderAlertStack(@NonNull TimelineViewModel.TimelineUiState state) {
        long nowElapsed = SystemClock.elapsedRealtime();
        String sessionKey = alertSessionKey(state);
        if (!sessionKey.equals(lastAlertSessionKey)) {
            lastAlertSessionKey = sessionKey;
            hasObservedGpsState = false;
            previousGpsUnavailable = false;
            gpsRestoreEpisode = 0;
            gpsRestoredUntilElapsed = 0L;
        }
        boolean completed = state.journeyStatus == JourneyStatus.COMPLETED;
        boolean cancelled = state.journeyStatus == JourneyStatus.CANCELLED;
        boolean paused = isPaused(state);
        boolean activeTrip = (state.isTracking || paused) && !completed && !cancelled;
        boolean gpsUnavailableNow = isGpsUnavailable(state);
        if (!activeTrip) {
            hasObservedGpsState = false;
            previousGpsUnavailable = false;
        } else {
            if (hasObservedGpsState && previousGpsUnavailable && !gpsUnavailableNow
                    && state.isTracking && !paused) {
                gpsRestoreEpisode++;
                gpsRestoredUntilElapsed = nowElapsed + GPS_RESTORED_NOTICE_MS;
            }
            previousGpsUnavailable = gpsUnavailableNow;
            hasObservedGpsState = true;
        }

        List<LiveAlert> candidates = buildAlerts(state, nowElapsed);
        List<LiveAlert> visible = alertQueue.apply(sessionKey, candidates, nowElapsed);
        reconcileAlertCards(visible);
    }

    private void reconcileAlertCards(@NonNull List<LiveAlert> visible) {
        Set<String> visibleKeys = new HashSet<>();
        for (LiveAlert alert : visible) {
            visibleKeys.add(alert.key);
        }
        List<String> removedKeys = new ArrayList<>();
        for (String key : alertCards.keySet()) {
            if (!visibleKeys.contains(key)) {
                removedKeys.add(key);
            }
        }
        for (String key : removedKeys) {
            AlertCardHolder holder = alertCards.remove(key);
            if (holder != null) {
                animateAlertOut(holder.binding.getRoot());
            }
        }

        List<String> announcements = new ArrayList<>();
        for (int i = 0; i < visible.size(); i++) {
            LiveAlert alert = visible.get(i);
            AlertCardHolder holder = alertCards.get(alert.key);
            if (holder == null) {
                ItemLiveAlertBinding itemBinding = ItemLiveAlertBinding.inflate(
                        getLayoutInflater(), binding.alertStackContainer, false);
                holder = new AlertCardHolder(itemBinding);
                bindAlertCard(holder, alert);
                alertCards.put(alert.key, holder);
                int insertIndex = Math.min(i, binding.alertStackContainer.getChildCount());
                binding.alertStackContainer.addView(itemBinding.getRoot(), insertIndex);
                animateAlertIn(itemBinding.getRoot());
                announcements.add(alert.accessibilityDescription());
            } else if (!holder.message.equals(alert.message)
                    || holder.severity != alert.severity
                    || holder.category != alert.category
                    || !Objects.equals(holder.actionId, alert.actionId)
                    || !Objects.equals(holder.actionLabel, alert.actionLabel)) {
                bindAlertCard(holder, alert);
                announcements.add(alert.accessibilityDescription());
            }
        }

        boolean hasChildren = binding.alertStackContainer.getChildCount() > 0;
        setVisibleIfChanged(binding.alertStackScroll, hasChildren);
        if (!announcements.isEmpty()) {
            String announcement = TextUtils.join(". ", announcements);
            binding.alertStackContainer.post(() -> {
                if (binding != null && binding.alertStackContainer.getChildCount() > 0) {
                    binding.alertStackContainer.announceForAccessibility(announcement);
                }
            });
        }
    }

    private void bindAlertCard(@NonNull AlertCardHolder holder, @NonNull LiveAlert alert) {
        ItemLiveAlertBinding item = holder.binding;
        holder.key = alert.key;
        holder.message = alert.message;
        holder.actionId = alert.actionId;
        holder.actionLabel = alert.actionLabel;
        holder.severity = alert.severity;
        holder.category = alert.category;

        int backgroundRes = R.drawable.bg_alert_card_neutral;
        int iconTintRes = R.color.rt_on_surface_variant;
        int textColorRes = R.color.rt_on_surface;
        int actionColorRes = R.color.rt_primary;
        if (alert.severity == LiveAlert.Severity.ERROR) {
            backgroundRes = R.drawable.bg_alert_card_error;
            iconTintRes = R.color.rt_error;
            textColorRes = R.color.rt_on_alert_surface;
        } else if (alert.severity == LiveAlert.Severity.WARNING) {
            backgroundRes = R.drawable.bg_alert_card_warning;
            iconTintRes = R.color.rt_on_secondary_container;
            textColorRes = R.color.rt_on_secondary_container;
            actionColorRes = R.color.rt_on_secondary_container;
        } else if (alert.severity == LiveAlert.Severity.SUCCESS) {
            iconTintRes = R.color.rt_primary;
        }

        item.alertCard.setBackgroundResource(backgroundRes);
        item.ivAlertIcon.setImageResource(alertIconRes(alert));
        item.ivAlertIcon.setImageTintList(ColorStateList.valueOf(
                ContextCompat.getColor(this, iconTintRes)));
        item.tvAlertText.setText(alert.message);
        item.tvAlertText.setTextColor(ContextCompat.getColor(this, textColorRes));

        if (alert.actionLabel != null && !alert.actionLabel.trim().isEmpty()) {
            setVisibleIfChanged(item.btnAlertAction, true);
            item.btnAlertAction.setText(alert.actionLabel);
            item.btnAlertAction.setTextColor(ContextCompat.getColor(this, actionColorRes));
            item.btnAlertAction.setOnClickListener(v -> performAlertAction(alert.actionId));
        } else {
            setVisibleIfChanged(item.btnAlertAction, false);
            item.btnAlertAction.setOnClickListener(null);
        }

        if (alert.dismissible) {
            setVisibleIfChanged(item.btnAlertDismiss, true);
            item.btnAlertDismiss.setContentDescription(getString(
                    R.string.timeline_dismiss_alert_fmt, alert.message));
            item.btnAlertDismiss.setOnClickListener(v -> dismissAlert(alert.key));
        } else {
            setVisibleIfChanged(item.btnAlertDismiss, false);
            item.btnAlertDismiss.setOnClickListener(null);
        }
    }

    private int alertIconRes(@NonNull LiveAlert alert) {
        switch (alert.category) {
            case OFF_ROUTE:
                return R.drawable.ic_wrong_location_filled;
            case REJOIN_VERIFICATION:
                return R.drawable.ic_alt_route_filled;
            case GPS_UNAVAILABLE:
                return R.drawable.ic_gps_off_filled;
            case GPS_RESTORED:
                return R.drawable.ic_check_circle_filled;
            case TRAFFIC:
            case UNEXPECTED_HALT:
                return R.drawable.ic_warning_filled;
            case SLOW:
                return R.drawable.ic_speed_filled;
            case PAUSED:
                return R.drawable.ic_pause_circle_filled;
            case SIMULATED:
                return R.drawable.ic_science_filled;
            case VERIFYING:
                return R.drawable.ic_location_searching_filled;
            case NOTICE:
            default:
                return alert.severity == LiveAlert.Severity.SUCCESS
                        ? R.drawable.ic_check_circle_filled
                        : R.drawable.ic_info_filled;
        }
    }

    private void animateAlertIn(@NonNull View view) {
        view.setAlpha(0f);
        view.setTranslationY(-dp(8));
        view.animate()
                .alpha(1f)
                .translationY(0f)
                .setDuration(ALERT_STATE_CHANGE_MS)
                .setInterpolator(alertStateEasing)
                .start();
    }

    private void animateAlertOut(@NonNull View view) {
        view.animate().cancel();
        view.setEnabled(false);
        view.animate()
                .alpha(0f)
                .translationX(dp(12))
                .setDuration(ALERT_STATE_CHANGE_MS)
                .setInterpolator(alertStateEasing)
                .withEndAction(() -> {
                    if (binding == null) {
                        return;
                    }
                    ViewGroup parent = (ViewGroup) view.getParent();
                    if (parent != null) {
                        parent.removeView(view);
                    }
                    if (binding.alertStackContainer.getChildCount() == 0
                            && alertCards.isEmpty()) {
                        setVisibleIfChanged(binding.alertStackScroll, false);
                    }
                })
                .start();
    }

    // ---------------------------------------------------------------------
    // Continuous live bus marker on the vertical timeline
    // ---------------------------------------------------------------------

    private void cancelBusMarkerFrameTicker() {
        ValueAnimator ticker = busFrameTicker;
        busFrameTicker = null;
        lastBusFrameMillis = 0L;
        if (ticker != null) {
            ticker.cancel();
        }
    }

    private void ensureBusMarkerFrameTicker() {
        if (busFrameTicker != null) {
            return;
        }
        lastBusFrameMillis = 0L;
        ValueAnimator ticker = ValueAnimator.ofFloat(0f, 1f);
        ticker.setDuration(1000L);
        ticker.setRepeatCount(ValueAnimator.INFINITE);
        ticker.setInterpolator(new LinearInterpolator());
        ticker.addUpdateListener(a -> onBusMarkerFrame());
        ticker.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                if (busFrameTicker == animation) {
                    busFrameTicker = null;
                    lastBusFrameMillis = 0L;
                }
            }

            @Override
            public void onAnimationCancel(Animator animation) {
                if (busFrameTicker == animation) {
                    busFrameTicker = null;
                    lastBusFrameMillis = 0L;
                }
            }
        });
        busFrameTicker = ticker;
        ticker.start();
    }

    private void onBusMarkerFrame() {
        if (binding == null) {
            cancelBusMarkerFrameTicker();
            return;
        }
        if (!Float.isFinite(busTargetCenterY) || !Float.isFinite(busDisplayedCenterY)) {
            cancelBusMarkerFrameTicker();
            return;
        }
        long now = SystemClock.uptimeMillis();
        if (lastBusFrameMillis == 0L) {
            lastBusFrameMillis = now;
            return;
        }
        float dt = Math.max(0f, (now - lastBusFrameMillis) / 1000f);
        lastBusFrameMillis = now;
        float next = TimelineBusPosition.smoothApproach(
                busDisplayedCenterY, busTargetCenterY, dt, BUS_SMOOTHING_TAU_SEC);
        if (Math.abs(busTargetCenterY - next) <= BUS_SETTLE_EPSILON_PX) {
            busDisplayedCenterY = busTargetCenterY;
            applyBusMarkerVisual();
            updateRailClips();
            cancelBusMarkerFrameTicker();
            return;
        }
        busDisplayedCenterY = next;
        applyBusMarkerVisual();
        updateRailClips();
    }

    private void applyBusMarkerVisual() {
        if (binding == null || !Float.isFinite(busDisplayedCenterY)) {
            return;
        }
        View marker = binding.ivLiveBusMarker;
        int markerHeight = marker.getHeight() > 0 ? marker.getHeight() : dp(28);
        marker.setTranslationY(busDisplayedCenterY - markerHeight / 2f);
    }

    private boolean isMarkerClipping() {
        return binding != null
                && binding.ivLiveBusMarker.getVisibility() == View.VISIBLE
                && Float.isFinite(busDisplayedCenterY);
    }

    private void hideLiveBusMarker() {
        cancelBusMarkerFrameTicker();
        busMarkerPositioned = false;
        busTargetCenterY = Float.NaN;
        busDisplayedCenterY = Float.NaN;
        if (binding != null) {
            binding.ivLiveBusMarker.setVisibility(View.GONE);
            resetRailClipsToStatic();
        }
    }

    private void resetRailClipsToStatic() {
        if (binding == null) {
            return;
        }
        RecyclerView rv = binding.rvTimeline;
        for (int i = 0; i < rv.getChildCount(); i++) {
            resetRowRailsToStatic(rv.getChildAt(i));
        }
    }

    private void resetRowRailsToStatic(@Nullable View row) {
        if (row == null) {
            return;
        }
        resetRailToStatic(row, R.id.viewTrackTop);
        resetRailToStatic(row, R.id.viewTrackBottom);
        resetRailToStatic(row, R.id.viewToggleRail);
    }

    private void resetRailToStatic(@NonNull View row, int railId) {
        View railView = row.findViewById(railId);
        if (railView instanceof TimelineRailView) {
            ((TimelineRailView) railView).resetToStatic();
        }
    }

    private void updateRailClips() {
        if (binding == null || adapter == null) {
            return;
        }
        RecyclerView rv = binding.rvTimeline;
        boolean markerVisible = isMarkerClipping();
        for (int i = 0; i < rv.getChildCount(); i++) {
            updateRowRailClips(rv.getChildAt(i), markerVisible);
        }
    }

    private void updateRowRailClips(@Nullable View row, boolean markerVisible) {
        if (row == null) {
            return;
        }
        updateRailClip(row, R.id.trackColumn, R.id.viewTrackTop, markerVisible);
        updateRailClip(row, R.id.trackColumn, R.id.viewTrackBottom, markerVisible);
        updateRailClip(row, R.id.toggleTrackColumn, R.id.viewToggleRail, markerVisible);
    }

    private void updateRailClip(
            @NonNull View row,
            int trackId,
            int railId,
            boolean markerVisible) {
        View railView = row.findViewById(railId);
        if (!(railView instanceof TimelineRailView)) {
            return;
        }
        TimelineRailView rail = (TimelineRailView) railView;
        if (!markerVisible || rail.isTrackTransparent() || rail.getHeight() <= 0) {
            rail.resetToStatic();
            return;
        }
        View track = row.findViewById(trackId);
        if (track == null) {
            return;
        }
        float railTop = row.getTop() + track.getTop() + rail.getTop();
        float railBottom = railTop + rail.getHeight();
        rail.setClipFraction(TimelineBusPosition.railFillFraction(
                railTop, railBottom, busDisplayedCenterY));
    }

    /**
     * Positions the single floating bus marker along the timeline flow using the real live
     * corridor distance between the previous stop and the current/upcoming stop. Data updates
     * ease continuously frame-by-frame while the live green rail is clipped at the marker; scroll
     * and layout changes snap so the marker stays glued to its row anchors.
     */
    private void updateLiveBusMarker(boolean snap) {
        if (binding == null || adapter == null) {
            return;
        }
        TimelineViewModel.TimelineUiState state = lastRenderedState;
        if (state == null || !isLiveSession(state)) {
            hideLiveBusMarker();
            return;
        }
        int count = state.stops.size();
        int active = activeIndex(state);
        if (active < 0 || active >= count) {
            hideLiveBusMarker();
            return;
        }
        List<TimelineRows.Row> rows = adapter.getCurrentList();
        if (rows.isEmpty()) {
            hideLiveBusMarker();
            return;
        }

        Map<String, Integer> visiblePositions = new HashMap<>();
        Map<Integer, Integer> togglePositions = new HashMap<>();
        for (int pos = 0; pos < rows.size(); pos++) {
            TimelineRows.Row row = rows.get(pos);
            if (row.viewType == TimelineRows.TYPE_STOP && row.stop != null) {
                visiblePositions.put(stopRowKey(row.stop), pos);
            } else if (row.viewType == TimelineRows.TYPE_GROUP_TOGGLE) {
                togglePositions.put(row.groupMainSequence, pos);
            }
        }

        double[] stopDistancesKm = new double[count];
        for (int i = 0; i < count; i++) {
            stopDistancesKm[i] = stopKm(state.stops.get(i));
        }
        TimelineBusPosition.Position position = TimelineBusPosition.compute(
                active, stopDistancesKm, state.distanceAlongRouteKm);

        int fromPos = resolveBusRowPosition(
                position.fromIndex, state, visiblePositions, togglePositions);
        int toPos = resolveBusRowPosition(
                position.toIndex, state, visiblePositions, togglePositions);
        View fromRow = findTimelineRowView(fromPos);
        View toRow = findTimelineRowView(toPos);
        float fromY = rowCenterY(fromRow);
        float toY = rowCenterY(toRow);

        float targetCenterY;
        if (position.fromIndex == position.toIndex || fromPos == toPos) {
            targetCenterY = Float.isFinite(toY) ? toY : fromY;
        } else if (Float.isFinite(fromY) && Float.isFinite(toY)) {
            targetCenterY = TimelineBusPosition.interpolate(
                    fromY, toY, position.fraction);
        } else if (Float.isFinite(toY) && position.fraction >= 0.999f) {
            targetCenterY = toY;
        } else if (Float.isFinite(fromY) && position.fraction <= 0.001f) {
            targetCenterY = fromY;
        } else {
            targetCenterY = Float.NaN;
        }
        if (!Float.isFinite(targetCenterY)) {
            hideLiveBusMarker();
            return;
        }

        View trackRow = toRow != null ? toRow : fromRow;
        float centerX = trackCenterX(trackRow);
        View marker = binding.ivLiveBusMarker;
        int markerWidth = marker.getWidth() > 0 ? marker.getWidth() : dp(28);
        boolean wasPositioned = marker.getVisibility() == View.VISIBLE
                && busMarkerPositioned
                && Float.isFinite(busDisplayedCenterY);
        marker.setTranslationX(centerX - markerWidth / 2f);
        busMarkerPositioned = true;
        if (marker.getVisibility() != View.VISIBLE) {
            marker.setVisibility(View.VISIBLE);
        }
        busTargetCenterY = targetCenterY;
        if (snap || !wasPositioned) {
            cancelBusMarkerFrameTicker();
            busDisplayedCenterY = targetCenterY;
            applyBusMarkerVisual();
            updateRailClips();
            return;
        }
        if (Math.abs(targetCenterY - busDisplayedCenterY) <= BUS_SETTLE_EPSILON_PX) {
            cancelBusMarkerFrameTicker();
            busDisplayedCenterY = targetCenterY;
            applyBusMarkerVisual();
            updateRailClips();
            return;
        }
        ensureBusMarkerFrameTicker();
        updateRailClips();
    }

    @NonNull
    private static String stopRowKey(@NonNull TimelineViewModel.TimelineStopItem item) {
        return item.stop.stopId + "#" + item.routeStop.sequenceOrder;
    }

    /**
     * Hidden passing stops (inside a collapsed group) anchor to their group's toggle row so
     * the bus marker still tracks continuous progress while the group is closed.
     */
    private int resolveBusRowPosition(
            int stopIndex,
            @NonNull TimelineViewModel.TimelineUiState state,
            @NonNull Map<String, Integer> visiblePositions,
            @NonNull Map<Integer, Integer> togglePositions) {
        if (stopIndex < 0 || stopIndex >= state.stops.size()) {
            return -1;
        }
        TimelineViewModel.TimelineStopItem item = state.stops.get(stopIndex);
        Integer direct = visiblePositions.get(stopRowKey(item));
        if (direct != null) {
            return direct;
        }
        for (int i = stopIndex - 1; i >= 0; i--) {
            TimelineViewModel.TimelineStopItem candidate = state.stops.get(i);
            if (TimelineStopVisibility.isMainStop(candidate)) {
                Integer toggle = togglePositions.get(candidate.routeStop.sequenceOrder);
                return toggle != null ? toggle : -1;
            }
        }
        return -1;
    }

    @Nullable
    private View findTimelineRowView(int adapterPosition) {
        if (adapterPosition < 0) {
            return null;
        }
        RecyclerView.ViewHolder holder =
                binding.rvTimeline.findViewHolderForAdapterPosition(adapterPosition);
        return holder != null ? holder.itemView : null;
    }

    private static float rowCenterY(@Nullable View row) {
        if (row == null || row.getHeight() <= 0) {
            return Float.NaN;
        }
        return row.getTop() + row.getHeight() / 2f;
    }

    private float trackCenterX(@Nullable View row) {
        if (row != null) {
            View track = row.findViewById(R.id.trackColumn);
            if (track == null) {
                track = row.findViewById(R.id.toggleTrackColumn);
            }
            if (track != null && track.getWidth() > 0) {
                return row.getLeft() + track.getLeft() + track.getWidth() / 2f;
            }
        }
        return dp(16 + 68 + 14);
    }

    // ---------------------------------------------------------------------
    // Pending stop/alighting confirmation dialog (preserved Fix #19 behavior)
    // ---------------------------------------------------------------------

    private void renderStopConfirmationDialog(@NonNull TimelineViewModel.TimelineUiState state) {
        if (isFinishing() || isDestroyed()) {
            return;
        }
        if (!state.stopConfirmationPending) {
            if (stopConfirmationDialog != null) {
                Dialog existing = stopConfirmationDialog;
                stopConfirmationDialog = null;
                stopConfirmationDialogKey = null;
                existing.dismiss();
            }
            return;
        }
        String stopId = state.stopConfirmationAlightingCandidate
                ? state.pendingAlightStopId : null;
        String key = stopId != null ? "alight:" + stopId : "stop-without-alighting";
        if (stopConfirmationDialog != null
                && stopConfirmationDialog.isShowing()
                && key.equals(stopConfirmationDialogKey)) {
            return;
        }
        if (stopConfirmationDialog != null) {
            stopConfirmationDialog.dismiss();
        }
        stopConfirmationDialogKey = key;
        Dialog dialog;
        if (stopId != null) {
            String stopDisplayName = state.pendingAlightStopName != null
                    && !state.pendingAlightStopName.trim().isEmpty()
                    ? state.pendingAlightStopName.trim() : stopId;
            dialog = RunTimeSheetDialog.builder(this)
                    .label(getString(R.string.timeline_alight_dialog_label))
                    .labelColorRes(R.color.rt_on_surface_variant)
                    .title(getString(R.string.timeline_alight_dialog_title, stopDisplayName))
                    .body(getString(R.string.timeline_alight_dialog_body_fmt, stopDisplayName))
                    .primary(getString(R.string.timeline_alight_dialog_confirm),
                            () -> viewModel.confirmAlight(stopId))
                    .stackedSecondary(getString(R.string.timeline_alight_dialog_keep),
                            () -> viewModel.keepTracking())
                    .onDismiss(() -> {
                        stopConfirmationDialog = null;
                        stopConfirmationDialogKey = null;
                        if (!isFinishing() && !isDestroyed()) {
                            viewModel.keepTracking();
                        }
                    })
                    .show();
        } else {
            dialog = RunTimeSheetDialog.builder(this)
                    .cardStyle(true)
                    .label(getString(R.string.timeline_stop_without_alight_dialog_label))
                    .labelColorRes(R.color.rt_error_text)
                    .title(getString(R.string.timeline_stop_without_alight_dialog_title))
                    .body(getString(R.string.timeline_stop_without_alight_dialog_body))
                    .secondary(getString(R.string.timeline_stop_dialog_keep),
                            () -> viewModel.keepTracking())
                    .footerDestructivePrimary(
                            getString(R.string.timeline_stop_without_alight_dialog_confirm),
                            () -> viewModel.stopWithoutAlighting())
                    .onDismiss(() -> {
                        stopConfirmationDialog = null;
                        stopConfirmationDialogKey = null;
                        if (!isFinishing() && !isDestroyed()) {
                            viewModel.keepTracking();
                        }
                    })
                    .show();
        }
        stopConfirmationDialog = dialog;
    }

    private int operatorLabelRes(@NonNull Operator operator) {
        if (operator == Operator.KSRTC) {
            return R.string.add_bus_operator_ksrtc;
        }
        if (operator == Operator.PRIVATE) {
            return R.string.add_bus_operator_private;
        }
        return R.string.add_bus_operator_other;
    }

    private int serviceClassLabelRes(@NonNull ServiceClass serviceClass) {
        switch (serviceClass) {
            case ORD:
                return R.string.add_bus_service_ord;
            case FSLS:
                return R.string.add_bus_service_fsls;
            case LS:
                return R.string.add_bus_service_ls;
            case FP:
                return R.string.add_bus_service_fp;
            case TT:
                return R.string.add_bus_service_tt;
            case SF:
            default:
                return R.string.add_bus_service_sf;
        }
    }
}
