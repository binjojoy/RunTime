package com.titandev.runtime.ui.compass;

import android.animation.TimeInterpolator;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.os.Bundle;
import android.view.View;
import android.view.animation.PathInterpolator;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.content.res.ResourcesCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.widget.TextViewCompat;
import androidx.lifecycle.ViewModelProvider;

import com.titandev.runtime.R;
import com.titandev.runtime.databinding.ActivityCompassBinding;
import com.titandev.runtime.domain.GeoMath;
import com.titandev.runtime.domain.JourneyStatus;
import com.titandev.runtime.domain.StopCoordinatePolicy;
import com.titandev.runtime.domain.Operator;
import com.titandev.runtime.domain.TrackingQuality;
import com.titandev.runtime.domain.TripState;
import com.titandev.runtime.ui.timeline.TimelineViewModel;

/**
 * Direction &amp; compass (UI-03). Displays marp-north dial with the geometric bearing to the
 * next mapped stop using live session data only. No orientation sensor or extra permission is
 * requested; the pointer is never presented as device orientation or GPS course.
 */
public class CompassActivity extends AppCompatActivity {

    public static final String EXTRA_ROUTE_ID = "routeId";
    private static final long STATE_CHANGE_MS = 140L;

    private ActivityCompassBinding binding;
    private TimelineViewModel viewModel;
    private final TimeInterpolator stateEasing = new PathInterpolator(0.22f, 1f, 0.36f, 1f);
    private boolean needleInitialized;
    private float lastNeedleRotation = Float.NaN;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        super.onCreate(savedInstanceState);
        binding = ActivityCompassBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        applyWindowInsets();
        binding.topBar.tvHeaderTitle.setText(R.string.compass_title);
        applyCompassHeaderTypography();
        binding.topBar.btnBack.setOnClickListener(v -> finish());
        binding.topBar.btnHeaderAction.setVisibility(View.GONE);
        binding.btnBackTimeline.setOnClickListener(v -> finish());
        binding.ivCompassDial.setImageResource(R.drawable.ic_compass_dial);
        binding.ivCompassNeedle.setImageResource(R.drawable.ic_compass_needle);
        binding.ivCompassStaticCenter.setImageResource(R.drawable.ic_compass_center_dot);
        binding.ivCompassNeedle.setVisibility(View.GONE);
        binding.ivCompassStaticCenter.setVisibility(View.VISIBLE);

        viewModel = new ViewModelProvider(this).get(TimelineViewModel.class);
        viewModel.getUiState().observe(this, this::render);
        String routeId = getIntent().getStringExtra(EXTRA_ROUTE_ID);
        viewModel.loadRoute(routeId);
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    /**
     * Matches the Live Timeline route-title weight: load DM Sans Medium (500) programmatically so
     * OEM/platform XML font resolution cannot fall back to a lighter system face. No synthetic
     * bold is applied.
     */
    private void applyCompassHeaderTypography() {
        Typeface medium = ResourcesCompat.getFont(this, R.font.dm_sans_medium);
        if (medium != null) {
            binding.topBar.tvHeaderTitle.setTypeface(medium);
            binding.tvCompassBackTimeline.setTypeface(medium);
        }
        binding.topBar.tvHeaderTitle.setLetterSpacing(-0.011f);
        TextViewCompat.setLineHeight(binding.topBar.tvHeaderTitle, dp(24));
        binding.tvCompassBackTimeline.setLetterSpacing(0f);
        TextViewCompat.setLineHeight(binding.tvCompassBackTimeline, dp(20));
    }

    private void applyWindowInsets() {
        final int contentTop = binding.compassContent.getPaddingTop();
        final int contentBottom = binding.compassContent.getPaddingBottom();
        final int bottomBarBottom = binding.compassBottomBar.getPaddingBottom();
        ViewCompat.setOnApplyWindowInsetsListener(binding.compassRoot, (v, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(bars.left, 0, bars.right, 0);
            binding.compassContent.setPadding(
                    binding.compassContent.getPaddingLeft(),
                    contentTop + bars.top,
                    binding.compassContent.getPaddingRight(),
                    contentBottom + bars.bottom);
            binding.compassBottomBar.setPadding(
                    binding.compassBottomBar.getPaddingLeft(),
                    binding.compassBottomBar.getPaddingTop(),
                    binding.compassBottomBar.getPaddingRight(),
                    bottomBarBottom + bars.bottom);
            return insets;
        });
    }

    private void render(@Nullable TimelineViewModel.TimelineUiState state) {
        if (state == null || binding == null) {
            return;
        }
        CompassPresentation.Input input = buildInput(state);
        CompassPresentation result = CompassPresentation.evaluate(input);

        binding.topBar.tvHeaderSubtitle.setText(result.subtitle);
        binding.tvCompassRoleLabel.setText(result.roleLabel);
        binding.tvCompassHeading.setText(result.headingText);
        applyHeadingStyle(result.headingMuted);
        binding.tvCompassTarget.setText(result.targetText);

        renderNotice(result);
        renderNeedle(result);

        binding.compassMetrics.setVisibility(result.showMetrics ? View.VISIBLE : View.GONE);
        if (result.showMetrics) {
            binding.tvMetricDistance.setText(result.distanceText);
            binding.tvMetricDistance.setTextColor(ContextCompat.getColor(this,
                    result.distancePrimary ? R.color.rt_primary : R.color.rt_on_surface_variant));
            binding.tvMetricSpeed.setText(result.speedText);
            binding.tvMetricAccuracy.setText(result.accuracyText);
        }
        String dialDesc = getString(R.string.compass_dial_desc)
                + " " + result.headingText + ", " + result.targetText;
        binding.compassDialContainer.setContentDescription(dialDesc);
    }

    @NonNull
    private CompassPresentation.Input buildInput(@NonNull TimelineViewModel.TimelineUiState state) {
        CompassPresentation.Input in = new CompassPresentation.Input();
        boolean completed = state.journeyStatus == JourneyStatus.COMPLETED;
        boolean cancelled = state.journeyStatus == JourneyStatus.CANCELLED;
        boolean hasSession = state.isTracking || state.isVerifying || state.isPaused
                || state.journeyStatus == JourneyStatus.ACTIVE
                || state.journeyStatus == JourneyStatus.PAUSED
                || state.journeyStatus == JourneyStatus.COMPLETED
                || state.journeyStatus == JourneyStatus.INTERRUPTED
                || state.journeyStatus == JourneyStatus.PENDING_LOCATION_VERIFICATION
                || state.journeyStatus == JourneyStatus.WAITING_AT_ORIGIN
                || state.journeyStatus == JourneyStatus.WAITING_FOR_DEPARTURE;
        if (cancelled && !state.isTracking && !state.isVerifying) {
            hasSession = false;
        }
        in.hasSession = hasSession;
        in.isTracking = state.isTracking;
        in.isPaused = state.isPaused || state.journeyStatus == JourneyStatus.PAUSED;
        in.completed = completed;
        in.isVerifying = state.isVerifying;
        in.gpsAvailable = state.gpsAvailable;
        in.trackingQualityOk = state.trackingQuality == TrackingQuality.OK
                || state.trackingQuality == TrackingQuality.OFF_ROUTE;
        in.simulated = state.simulated || state.simulationFeedActive;
        in.speedKmh = state.speedKmh;
        in.gpsAccuracyMeters = state.gpsAccuracyMeters;
        in.distanceToNextStopMeters = state.distanceToNextStopMeters;
        in.gpsCourseDegrees = state.bearingDegrees;
        in.currentLatitude = state.currentLatitude;
        in.currentLongitude = state.currentLongitude;
        in.currentLocationTimestampMillis = state.currentLocationTimestampMillis;
        in.snapshotTimestampMillis = state.snapshotTimestampMillis;
        in.sessionLabel = buildSessionLabel(state);

        int count = state.stops.size();
        int active = state.currentStopIndex;
        boolean atFinalStop = count > 0 && active >= count - 1
                && (state.isTracking || state.liveState == TripState.ARRIVED
                || state.arrivalConfirmationPending || completed);
        if (completed || state.liveState == TripState.ARRIVED) {
            atFinalStop = true;
        }
        in.atFinalStop = atFinalStop;
        if (count > 0) {
            int finalIndex = count - 1;
            in.finalStopName = safeStopName(state, finalIndex);
            int nextIndex = active < 0 ? 0 : active + 1;
            if (nextIndex >= 0 && nextIndex < count) {
                TimelineViewModel.TimelineStopItem next = state.stops.get(nextIndex);
                in.nextStopName = next.stop != null && next.stop.stopName != null
                        ? next.stop.stopName.trim() : "";
                boolean hasCoords = next.stop != null
                        && StopCoordinatePolicy.isGpsMatchTarget(
                        next.stop.hasCoordinates,
                        next.stop.latitude,
                        next.stop.longitude,
                        next.stop.coordinateStatus);
                in.nextStopHasCoordinates = hasCoords;
                in.nextStopCoordinateStatus = next.stop != null
                        ? next.stop.coordinateStatus : null;
                if (hasCoords) {
                    in.nextStopLatitude = next.stop.latitude;
                    in.nextStopLongitude = next.stop.longitude;
                }
            }
        }
        return in;
    }

    private String safeStopName(@NonNull TimelineViewModel.TimelineUiState state, int index) {
        if (index < 0 || index >= state.stops.size()) {
            return "";
        }
        TimelineViewModel.TimelineStopItem item = state.stops.get(index);
        return item.stop != null && item.stop.stopName != null
                ? item.stop.stopName.trim() : "";
    }

    private String buildSessionLabel(@NonNull TimelineViewModel.TimelineUiState state) {
        String operator;
        if (state.operator == Operator.KSRTC) {
            operator = "KSRTC";
        } else if (state.operator == Operator.PRIVATE) {
            operator = "Private";
        } else {
            operator = "Other";
        }
        String service = state.serviceClass != null ? state.serviceClass.name() : "";
        String base = operator + " " + service;
        String bus = state.busLabel != null ? state.busLabel.trim() : "";
        return bus.isEmpty() ? base : base + " \u00b7 " + bus;
    }

    private void renderNotice(@NonNull CompassPresentation result) {
        if (result.noticeKind == CompassPresentation.NoticeKind.NONE
                || result.noticeText.isEmpty()) {
            binding.compassNotice.setVisibility(View.GONE);
            return;
        }
        binding.compassNotice.setVisibility(View.VISIBLE);
        binding.tvCompassNoticeText.setText(result.noticeText);
        boolean warning = result.noticeKind == CompassPresentation.NoticeKind.SIMULATED
                || result.noticeKind == CompassPresentation.NoticeKind.WEAK_GPS
                || result.noticeKind == CompassPresentation.NoticeKind.PAUSED
                || result.noticeKind == CompassPresentation.NoticeKind.APPROXIMATE_STOP
                || result.noticeKind == CompassPresentation.NoticeKind.CONFLICT_STOP;
        if (warning) {
            binding.compassNotice.setBackgroundResource(R.drawable.bg_alert_card_warning);
            int tint = ContextCompat.getColor(this, R.color.rt_on_secondary_container);
            binding.tvCompassNoticeText.setTextColor(tint);
            binding.ivCompassNoticeIcon.setImageTintList(ColorStateList.valueOf(tint));
            binding.ivCompassNoticeIcon.setImageResource(noticeIcon(result.noticeKind));
        } else {
            binding.compassNotice.setBackgroundResource(R.drawable.bg_alert_card_neutral);
            binding.tvCompassNoticeText.setTextColor(
                    ContextCompat.getColor(this, R.color.rt_on_surface));
            binding.ivCompassNoticeIcon.setImageTintList(ColorStateList.valueOf(
                    ContextCompat.getColor(this, R.color.rt_on_surface_variant)));
            binding.ivCompassNoticeIcon.setImageResource(noticeIcon(result.noticeKind));
        }
    }

    private int noticeIcon(@NonNull CompassPresentation.NoticeKind kind) {
        switch (kind) {
            case SIMULATED:
                return R.drawable.ic_science_filled;
            case WEAK_GPS:
                return R.drawable.ic_gps_off_filled;
            case PAUSED:
                return R.drawable.ic_pause_circle_filled;
            case APPROXIMATE_STOP:
            case CONFLICT_STOP:
                return R.drawable.ic_wrong_location_filled;
            case NO_SESSION:
            default:
                return R.drawable.ic_explore_off_filled;
        }
    }

    private void renderNeedle(@NonNull CompassPresentation result) {
        if (!result.showNeedle || !Double.isFinite(result.needleBearingDegrees)) {
            binding.ivCompassNeedle.animate().cancel();
            binding.ivCompassNeedle.setVisibility(View.GONE);
            binding.ivCompassStaticCenter.setVisibility(View.VISIBLE);
            needleInitialized = false;
            lastNeedleRotation = Float.NaN;
            return;
        }
        binding.ivCompassNeedle.setVisibility(View.VISIBLE);
        binding.ivCompassStaticCenter.setVisibility(View.GONE);
        float target = (float) result.needleBearingDegrees;
        if (!needleInitialized || !Float.isFinite(lastNeedleRotation)) {
            binding.ivCompassNeedle.animate().cancel();
            binding.ivCompassNeedle.setRotation(target);
            lastNeedleRotation = target;
            needleInitialized = true;
            return;
        }
        // Rotate along the shortest path so 350° -> 10° does not sweep backwards. Track the
        // absolute target rotation (not the normalized 0..360 value) so a previous wrap is kept.
        float current = lastNeedleRotation;
        float delta = ((target - current) % 360f + 540f) % 360f - 180f;
        float next = current + delta;
        binding.ivCompassNeedle.animate().cancel();
        binding.ivCompassNeedle.animate()
                .rotation(next)
                .setDuration(STATE_CHANGE_MS)
                .setInterpolator(stateEasing)
                .start();
        lastNeedleRotation = next;
    }

    private void applyHeadingStyle(boolean muted) {
        TextView heading = binding.tvCompassHeading;
        if (muted) {
            TextViewCompat.setTextAppearance(heading, R.style.TextAppearance_RunTime_TitleLg);
            heading.setTextColor(ContextCompat.getColor(this, R.color.rt_on_surface_variant));
            heading.setFontFeatureSettings(null);
            heading.setLetterSpacing(-0.011f);
            TextViewCompat.setLineHeight(heading, dp(24));
        } else {
            TextViewCompat.setTextAppearance(heading, R.style.TextAppearance_RunTime_DisplayMd);
            heading.setTextColor(ContextCompat.getColor(this, R.color.rt_on_surface));
            heading.setFontFeatureSettings("tnum");
            heading.setLetterSpacing(-0.015f);
            TextViewCompat.setLineHeight(heading, dp(38));
        }
        // Load the exact bundled typeface so older/OEM devices do not fall back to system fonts.
        Typeface typeface = ResourcesCompat.getFont(this,
                muted ? R.font.dm_sans_medium : R.font.ibm_plex_sans_medium);
        if (typeface != null) {
            heading.setTypeface(typeface);
        }
    }
}
