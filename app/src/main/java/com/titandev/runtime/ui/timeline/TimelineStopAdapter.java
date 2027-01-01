package com.titandev.runtime.ui.timeline;

import android.content.Context;
import android.content.res.Resources;
import android.graphics.Typeface;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.text.style.TypefaceSpan;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.PathInterpolator;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.core.content.res.ResourcesCompat;
import androidx.core.graphics.ColorUtils;
import androidx.core.widget.TextViewCompat;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.ListAdapter;
import androidx.recyclerview.widget.RecyclerView;

import com.titandev.runtime.R;
import com.titandev.runtime.databinding.ItemTimelineGroupToggleBinding;
import com.titandev.runtime.databinding.ItemTimelineStopBinding;
import com.titandev.runtime.domain.EtaPredictionEngine;
import com.titandev.runtime.domain.HaltReason;
import com.titandev.runtime.domain.StopCoordinatePolicy;
import com.titandev.runtime.domain.StopType;
import com.titandev.runtime.tracking.TrackingSessionStore;
import com.titandev.runtime.ui.history.HistoryFormats;

import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/**
 * RecyclerView adapter for the UI-02 Live Timeline rows:
 * main/passing stop rows plus the compact passing-stops group toggle row.
 */
public class TimelineStopAdapter extends ListAdapter<TimelineRows.Row, RecyclerView.ViewHolder> {

    public interface OnGroupToggleListener {
        void onGroupToggle(int mainStopSequenceOrder);
    }

    static final int VIEW_TYPE_STOP = TimelineRows.TYPE_STOP;
    static final int VIEW_TYPE_GROUP_TOGGLE = TimelineRows.TYPE_GROUP_TOGGLE;

    @Nullable
    private OnGroupToggleListener onGroupToggleListener;

    private boolean liveSessionActive = false;
    @Nullable
    private String activePassingHaltContext;
    private boolean activePassingHaltAlert = false;
    private boolean liveClipActive = false;
    private final Set<String> pendingGroupRevealKeys = new HashSet<>();
    private int revealBatch = 0;

    public TimelineStopAdapter() {
        super(DIFF_CALLBACK);
        setHasStableIds(false);
    }

    public void setOnGroupToggleListener(@Nullable OnGroupToggleListener listener) {
        onGroupToggleListener = listener;
    }

    /** Keeps bound rails from flashing back to static fill while a live marker clip is active. */
    public void setLiveClipActive(boolean active) {
        liveClipActive = active;
    }

    /**
     * Marks the passing-stop rows of the just-expanded group so each one performs a short,
     * clean reveal fade when it is first bound. This replaces the broken default item animator
     * without shifting row geometry or rail/marker alignment.
     */
    public int prepareGroupReveal(
            @NonNull java.util.List<TimelineRows.Row> rows, int mainSequence) {
        pendingGroupRevealKeys.clear();
        revealBatch++;
        for (TimelineRows.Row row : rows) {
            if (row.viewType == VIEW_TYPE_STOP && row.stop != null
                    && row.parentGroupSequence == mainSequence) {
                pendingGroupRevealKeys.add(stopKey(row.stop));
            }
        }
        return revealBatch;
    }

    /** Drops unrevealed keys for rows that stayed off-screen during the reveal window. */
    public void clearPendingGroupReveal(int batch) {
        if (batch == revealBatch) {
            pendingGroupRevealKeys.clear();
        }
    }

    private static String stopKey(@NonNull TimelineViewModel.TimelineStopItem item) {
        return item.stop.stopId + "#" + item.routeStop.sequenceOrder;
    }

    /**
     * Applies row-shared state derived from the current live snapshot. Triggers a rebind only
     * for affected rows (or all rows when the live-session flag flips), avoiding a full-list
     * refresh every snapshot.
     */
    public void setRenderContext(
            boolean liveSessionActive,
            @Nullable String activePassingHaltContext,
            boolean activePassingHaltAlert) {
        boolean sessionChanged = this.liveSessionActive != liveSessionActive;
        boolean contextChanged = this.activePassingHaltAlert != activePassingHaltAlert
                || !equal(this.activePassingHaltContext, activePassingHaltContext);
        this.liveSessionActive = liveSessionActive;
        this.activePassingHaltContext = activePassingHaltContext;
        this.activePassingHaltAlert = activePassingHaltAlert;
        if (!contextChanged && !sessionChanged) {
            return;
        }
        int count = getItemCount();
        if (count == 0) {
            return;
        }
        if (sessionChanged) {
            notifyItemRangeChanged(0, count);
            return;
        }
        for (int i = 0; i < count; i++) {
            TimelineRows.Row row = getItem(i);
            if (row.viewType == TimelineRows.TYPE_STOP && row.stop != null
                    && row.stop.nodeStatus == TimelineViewModel.NodeStatus.CURRENT) {
                notifyItemChanged(i);
            }
        }
    }

    private static boolean equal(@Nullable String a, @Nullable String b) {
        return a == null ? b == null : a.equals(b);
    }

    private static final DiffUtil.ItemCallback<TimelineRows.Row> DIFF_CALLBACK =
            new DiffUtil.ItemCallback<>() {
                @Override
                public boolean areItemsTheSame(
                        @NonNull TimelineRows.Row oldRow,
                        @NonNull TimelineRows.Row newRow) {
                    if (oldRow.viewType != newRow.viewType) {
                        return false;
                    }
                    if (oldRow.viewType == TimelineRows.TYPE_GROUP_TOGGLE) {
                        return oldRow.groupMainSequence == newRow.groupMainSequence;
                    }
                    return oldRow.stop != null && newRow.stop != null
                            && oldRow.stop.stop.stopId.equals(newRow.stop.stop.stopId)
                            && oldRow.stop.routeStop.sequenceOrder
                            == newRow.stop.routeStop.sequenceOrder;
                }

                @Override
                public boolean areContentsTheSame(
                        @NonNull TimelineRows.Row oldRow,
                        @NonNull TimelineRows.Row newRow) {
                    if (oldRow.isFirstOverall != newRow.isFirstOverall
                            || oldRow.isLastOverall != newRow.isLastOverall
                            || oldRow.togglesGroupAfter != newRow.togglesGroupAfter
                            || oldRow.groupMainSequence != newRow.groupMainSequence) {
                        return false;
                    }
                    if (oldRow.viewType == TimelineRows.TYPE_GROUP_TOGGLE) {
                        return oldRow.passingStopCount == newRow.passingStopCount
                                && sameDouble(oldRow.groupSpanKm, newRow.groupSpanKm)
                                && oldRow.groupOpen == newRow.groupOpen
                                && oldRow.mainStopPassed == newRow.mainStopPassed
                                && oldRow.showBusOnClosedGroup == newRow.showBusOnClosedGroup
                                && oldRow.showGroupLabel == newRow.showGroupLabel;
                    }
                    TimelineViewModel.TimelineStopItem a = oldRow.stop;
                    TimelineViewModel.TimelineStopItem b = newRow.stop;
                    if (a == null || b == null) {
                        return a == b;
                    }
                    return a.nodeStatus == b.nodeStatus
                            && a.haltReason == b.haltReason
                            && samePrediction(a.prediction, b.prediction)
                            && sameLiveStop(a.liveStop, b.liveStop)
                            && a.stop.hasCoordinates == b.stop.hasCoordinates
                            && equal(a.stop.coordinateStatus, b.stop.coordinateStatus)
                            && equal(a.stop.stopName, b.stop.stopName)
                            && equal(a.stop.stopCode, b.stop.stopCode)
                            && a.stop.stopType == b.stop.stopType
                            && sameDouble(a.routeStop.distanceFromOriginKm,
                            b.routeStop.distanceFromOriginKm);
                }
            };

    private static boolean sameDouble(double a, double b) {
        return Double.compare(a, b) == 0
                || (Double.isNaN(a) && Double.isNaN(b));
    }

    private static boolean samePrediction(
            @Nullable EtaPredictionEngine.StopEtaPrediction a,
            @Nullable EtaPredictionEngine.StopEtaPrediction b) {
        if (a == b) {
            return true;
        }
        if (a == null || b == null) {
            return false;
        }
        return a.baselineReachMillis == b.baselineReachMillis
                && a.baselineLeaveMillis == b.baselineLeaveMillis
                && a.avgReachMillis == b.avgReachMillis
                && a.avgLeaveMillis == b.avgLeaveMillis;
    }

    private static boolean sameLiveStop(
            @Nullable TrackingSessionStore.LiveStopSnapshot a,
            @Nullable TrackingSessionStore.LiveStopSnapshot b) {
        if (a == b) {
            return true;
        }
        if (a == null || b == null) {
            return false;
        }
        return a.stopIndex == b.stopIndex
                && a.stopId.equals(b.stopId)
                && a.status == b.status
                && a.baselineReachMillis == b.baselineReachMillis
                && a.baselineLeaveMillis == b.baselineLeaveMillis
                && a.liveReachMillis == b.liveReachMillis
                && a.liveLeaveMillis == b.liveLeaveMillis
                && a.hasObservedReach == b.hasObservedReach
                && a.hasObservedLeave == b.hasObservedLeave
                && a.passageInferred == b.passageInferred
                && a.source == b.source
                && Math.abs(a.confidence - b.confidence) < 1e-9;
    }

    @Override
    public int getItemViewType(int position) {
        return getItem(position).viewType;
    }

    @NonNull
    @Override
    public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        LayoutInflater inflater = LayoutInflater.from(parent.getContext());
        if (viewType == VIEW_TYPE_GROUP_TOGGLE) {
            ItemTimelineGroupToggleBinding binding = ItemTimelineGroupToggleBinding.inflate(
                    inflater, parent, false);
            return new GroupToggleViewHolder(binding);
        }
        ItemTimelineStopBinding binding = ItemTimelineStopBinding.inflate(
                inflater, parent, false);
        return new StopViewHolder(binding);
    }

    @Override
    public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) {
        TimelineRows.Row row = getItem(position);
        if (holder instanceof GroupToggleViewHolder) {
            ((GroupToggleViewHolder) holder).bind(
                    row, onGroupToggleListener, liveClipActive);
        } else if (holder instanceof StopViewHolder) {
            boolean animateReveal = row.stop != null
                    && pendingGroupRevealKeys.remove(stopKey(row.stop));
            ((StopViewHolder) holder).bind(
                    row,
                    liveSessionActive,
                    liveClipActive,
                    activePassingHaltContext,
                    activePassingHaltAlert,
                    onGroupToggleListener,
                    animateReveal);
        }
    }

    static final class GroupToggleViewHolder extends RecyclerView.ViewHolder {

        private final ItemTimelineGroupToggleBinding binding;
        @Nullable
        private String boundKey;

        GroupToggleViewHolder(ItemTimelineGroupToggleBinding binding) {
            super(binding.getRoot());
            this.binding = binding;
        }

        void bind(
                @NonNull TimelineRows.Row row,
                @Nullable OnGroupToggleListener listener,
                boolean liveClipActive) {
            Context ctx = binding.getRoot().getContext();
            Resources res = ctx.getResources();
            String key = "group#" + row.groupMainSequence;
            boolean sameRowRebind = key.equals(boundKey);
            boundKey = key;
            boolean preserveClip = liveClipActive && sameRowRebind;
            if (row.groupOpen) {
                if (!Boolean.TRUE.equals(binding.groupToggleRoot.getTag())) {
                    binding.groupToggleRoot.setBackgroundResource(R.drawable.bg_passing_group_open);
                    binding.groupToggleRoot.setTag(Boolean.TRUE);
                }
            } else if (!Boolean.FALSE.equals(binding.groupToggleRoot.getTag())) {
                binding.groupToggleRoot.setBackground(null);
                binding.groupToggleRoot.setTag(Boolean.FALSE);
            }
            String label = row.displayedGroupLabel();
            CharSequence currentLabel = binding.tvGroupLabel.getText();
            if (currentLabel == null || !label.contentEquals(currentLabel)) {
                binding.tvGroupLabel.setText(label);
            }
            boolean showLabel = row.showGroupLabel && !label.isEmpty();
            int contentVisibility = showLabel ? View.VISIBLE : View.GONE;
            if (binding.tvGroupLabel.getVisibility() != contentVisibility) {
                binding.tvGroupLabel.setVisibility(contentVisibility);
            }
            Object labelStyle = binding.tvGroupLabel.getTag();
            if (!"group-label".equals(labelStyle)) {
                binding.tvGroupLabel.setTag("group-label");
                binding.tvGroupLabel.setTypeface(loadFont(ctx, R.font.dm_sans_medium,
                        Typeface.DEFAULT));
                applyLineHeight(binding.tvGroupLabel, 16f);
                binding.tvGroupLabel.setLetterSpacing(0f);
            }
            setTextIfChanged(binding.tvGroupLabel, label);
            // Non-next (and passed) groups stay fully tappable but show no arrow/text.
            if (binding.ivGroupArrow.getVisibility() != contentVisibility) {
                binding.ivGroupArrow.setVisibility(contentVisibility);
            }
            // While the group is expanded its tinted surface itself is the collapse target;
            // hide the passing-stops pill so it does not sit on top of the open rows.
            int pillVisibility = showLabel && !row.groupOpen ? View.VISIBLE : View.GONE;
            if (binding.btnGroupToggle.getVisibility() != pillVisibility) {
                binding.btnGroupToggle.setVisibility(pillVisibility);
            }
            int arrowRes = row.groupOpen
                    ? R.drawable.ic_expand_circle_up : R.drawable.ic_expand_circle_down;
            if (!Integer.valueOf(arrowRes).equals(binding.ivGroupArrow.getTag())) {
                binding.ivGroupArrow.setTag(arrowRes);
                binding.ivGroupArrow.setImageResource(arrowRes);
            }
            String toggleDesc = res.getString(row.groupOpen
                    ? R.string.timeline_collapse_passing_stops
                    : R.string.timeline_expand_passing_stops);
            CharSequence currentToggleDesc = binding.btnGroupToggle.getContentDescription();
            if (currentToggleDesc == null || !toggleDesc.contentEquals(currentToggleDesc)) {
                binding.btnGroupToggle.setContentDescription(toggleDesc);
            }
            CharSequence currentRootDesc = binding.groupToggleRoot.getContentDescription();
            if (currentRootDesc == null || !toggleDesc.contentEquals(currentRootDesc)) {
                binding.groupToggleRoot.setContentDescription(toggleDesc);
            }
            binding.btnGroupToggle.setSelected(row.groupOpen);

            // Single 4dp rail whose green segment is clipped at the live bus marker by the
            // activity on every frame. Without a marker it falls back to passed/upcoming state.
            binding.viewToggleRail.setTrackTransparent(false);
            binding.viewToggleRail.setStaticFill(
                    row.mainStopPassed ? 1f : 0f, preserveClip);
            View.OnClickListener click = listener == null ? null : v -> {
                if (row.groupMainSequence >= 0) {
                    listener.onGroupToggle(row.groupMainSequence);
                }
            };
            binding.groupToggleRoot.setOnClickListener(click);
            binding.groupToggleRoot.setClickable(click != null);
            binding.groupToggleRoot.setFocusable(click != null);
            binding.toggleActionContainer.setOnClickListener(click);
            binding.toggleActionContainer.setClickable(click != null);
            binding.btnGroupToggle.setOnClickListener(click);
            binding.btnGroupToggle.setClickable(click != null);
            binding.btnGroupToggle.setFocusable(click != null);
        }

        private void setTextIfChanged(@NonNull TextView view, @Nullable CharSequence text) {
            CharSequence safe = text != null ? text : "";
            CharSequence current = view.getText();
            if (current != null && current.toString().contentEquals(safe)) {
                return;
            }
            view.setText(safe);
        }
    }

    static final class StopViewHolder extends RecyclerView.ViewHolder {

        private final ItemTimelineStopBinding binding;
        @Nullable
        private String boundKey;

        StopViewHolder(ItemTimelineStopBinding binding) {
            super(binding.getRoot());
            this.binding = binding;
        }

        void bind(
                @NonNull TimelineRows.Row row,
                boolean liveSessionActive,
                boolean liveClipActive,
                @Nullable String activePassingHaltContext,
                boolean activePassingHaltAlert,
                @Nullable OnGroupToggleListener listener,
                boolean animateReveal) {
            TimelineViewModel.TimelineStopItem item = row.stop;
            if (item == null) {
                return;
            }
            Context ctx = binding.getRoot().getContext();
            String key = item.stop.stopId + "#" + item.routeStop.sequenceOrder
                    + "#" + row.isFirstOverall + "#" + row.isLastOverall;
            boolean sameRowRebind = key.equals(boundKey);
            boundKey = key;
            boolean preserveClip = liveClipActive && sameRowRebind;
            binding.timelineRowRoot.animate().cancel();
            if (animateReveal) {
                binding.timelineRowRoot.setAlpha(0f);
                binding.timelineRowRoot.animate()
                        .alpha(1f)
                        .setDuration(280L)
                        .setInterpolator(new PathInterpolator(0.22f, 1f, 0.36f, 1f))
                        .start();
            } else if (binding.timelineRowRoot.getAlpha() != 1f) {
                binding.timelineRowRoot.setAlpha(1f);
            }
            float density = ctx.getResources().getDisplayMetrics().density;
            boolean isMain = TimelineStopVisibility.isMainStop(item);
            boolean passing = !isMain;
            boolean isFinal = row.isLastOverall;
            boolean rawCurrent = item.nodeStatus == TimelineViewModel.NodeStatus.CURRENT;
            boolean active = liveSessionActive && rawCurrent;
            boolean passed = item.nodeStatus == TimelineViewModel.NodeStatus.PASSED;

            int rowMinHeight = Math.round((passing ? 68f : 84f) * density);
            if (binding.timelineRowRoot.getMinimumHeight() != rowMinHeight) {
                binding.timelineRowRoot.setMinimumHeight(rowMinHeight);
            }
            String rowBgKey = passing ? "open" : "none";
            if (!rowBgKey.equals(binding.timelineRowRoot.getTag())) {
                binding.timelineRowRoot.setTag(rowBgKey);
                if (passing) {
                    binding.timelineRowRoot.setBackgroundResource(
                            R.drawable.bg_passing_group_open);
                } else {
                    binding.timelineRowRoot.setBackground(null);
                }
            }

            // ---- Node marker (overlay bus handles live position; row node is the stop mark) ----
            int nodeSizeDp;
            int nodeBackground;
            boolean showFinalDot = false;
            if (isFinal) {
                nodeSizeDp = 16;
                nodeBackground = R.drawable.bg_timeline_final_node;
                showFinalDot = true;
            } else if (isMain) {
                nodeSizeDp = 12;
                nodeBackground = passed
                        ? R.drawable.bg_timeline_node_passed
                        : R.drawable.bg_timeline_node_upcoming;
            } else {
                nodeSizeDp = 8;
                nodeBackground = passed
                        ? R.drawable.bg_timeline_node_passed
                        : R.drawable.bg_timeline_node_muted;
            }
            ViewGroup.LayoutParams nodeLp = binding.nodeContainer.getLayoutParams();
            int nodePx = Math.round(nodeSizeDp * density);
            if (nodeLp.width != nodePx || nodeLp.height != nodePx) {
                nodeLp.width = nodePx;
                nodeLp.height = nodePx;
                binding.nodeContainer.setLayoutParams(nodeLp);
            }
            if (!Integer.valueOf(nodeBackground).equals(binding.viewNode.getTag())) {
                binding.viewNode.setTag(nodeBackground);
                binding.viewNode.setBackgroundResource(nodeBackground);
            }
            int dotVisibility = showFinalDot ? View.VISIBLE : View.GONE;
            if (binding.viewFinalInnerDot.getVisibility() != dotVisibility) {
                binding.viewFinalInnerDot.setVisibility(dotVisibility);
            }

            // ---- Spine rails (static fill; clipped at the live marker when active) ----
            if (row.isFirstOverall) {
                binding.viewTrackTop.setTrackTransparent(true);
            } else {
                binding.viewTrackTop.setTrackTransparent(false);
                binding.viewTrackTop.setStaticFill(
                        passed || active ? 1f : 0f, preserveClip);
            }
            if (isFinal) {
                binding.viewTrackBottom.setTrackTransparent(true);
            } else {
                binding.viewTrackBottom.setTrackTransparent(false);
                binding.viewTrackBottom.setStaticFill(
                        passed ? 1f : 0f, preserveClip);
            }

            // ---- Stop title typography ----
            boolean passingActive = passing && active;
            String nameStyleKey = (isMain || passingActive) ? "name-main" : "name-passing";
            if (!nameStyleKey.equals(binding.tvStopName.getTag())) {
                binding.tvStopName.setTag(nameStyleKey);
                binding.tvStopName.setLetterSpacing(0f);
                if (isMain || passingActive) {
                    binding.tvStopName.setTextSize(15f);
                    binding.tvStopName.setTypeface(loadFont(ctx, R.font.dm_sans_medium,
                            Typeface.DEFAULT));
                    binding.tvStopName.setTextColor(
                            ContextCompat.getColor(ctx, R.color.rt_on_surface));
                    applyLineHeight(binding.tvStopName, 20f);
                } else {
                    binding.tvStopName.setTextSize(13f);
                    binding.tvStopName.setTypeface(loadFont(ctx, R.font.dm_sans_regular,
                            Typeface.DEFAULT));
                    binding.tvStopName.setTextColor(withAlpha(
                            ContextCompat.getColor(ctx, R.color.rt_on_surface_variant), 0.85f));
                    applyLineHeight(binding.tvStopName, 18f);
                }
            }
            setTextIfChanged(binding.tvStopName, item.stop.stopName);

            // ---- Meta line: stand code (main stops only) + real km + active halt context ----
            boolean showCode = isMain
                    && item.stop.stopType != StopType.PASSING_STOP
                    && item.stop.stopCode != null
                    && !item.stop.stopCode.trim().isEmpty();
            String kmText = null;
            double km = item.routeStop.distanceFromOriginKm;
            if (Double.isFinite(km) && (km > 0.0 || row.isFirstOverall)) {
                kmText = String.format(Locale.US, "%.1f km", km);
            }
            String haltContext = (passing && active) ? activePassingHaltContext : null;
            int baseMetaColor = withAlpha(
                    ContextCompat.getColor(ctx, R.color.rt_on_surface_variant),
                    (passing && !active) ? 0.85f : 1.0f);
            SpannableStringBuilder meta = new SpannableStringBuilder();
            if (showCode) {
                meta.append(item.stop.stopCode.trim());
            }
            if (kmText != null) {
                if (meta.length() > 0) {
                    meta.append(" \u00b7 ");
                }
                meta.append(kmText);
            }
            if (haltContext != null && !haltContext.isEmpty()) {
                if (meta.length() > 0) {
                    meta.append(" \u00b7 ");
                }
                int start = meta.length();
                meta.append(haltContext);
                int end = meta.length();
                meta.setSpan(new ForegroundColorSpan(activePassingHaltAlert
                                ? ContextCompat.getColor(ctx, R.color.rt_error_text)
                                : baseMetaColor),
                        start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                if (activePassingHaltAlert) {
                    Typeface medium = loadFont(ctx, R.font.ibm_plex_sans_medium,
                            Typeface.DEFAULT);
                    meta.setSpan(new TypefaceSpan(medium), start, end,
                            Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                }
            }
            String coordinateNote = null;
            if (item.stop != null) {
                StopCoordinatePolicy.Quality quality = StopCoordinatePolicy.classify(
                        item.stop.hasCoordinates,
                        item.stop.latitude,
                        item.stop.longitude,
                        item.stop.coordinateStatus);
                if (quality == StopCoordinatePolicy.Quality.UNRESOLVED) {
                    coordinateNote = ctx.getString(R.string.timeline_stop_meta_unmapped);
                } else if (quality == StopCoordinatePolicy.Quality.CONFLICT) {
                    coordinateNote = ctx.getString(
                            R.string.timeline_stop_meta_needs_confirmation);
                } else if (quality == StopCoordinatePolicy.Quality.APPROXIMATE) {
                    coordinateNote = ctx.getString(R.string.timeline_stop_meta_approximate);
                }
            }
            if (coordinateNote != null) {
                if (meta.length() > 0) {
                    meta.append(" \u00b7 ");
                }
                int start = meta.length();
                meta.append(coordinateNote);
                int end = meta.length();
                meta.setSpan(new ForegroundColorSpan(
                                ContextCompat.getColor(ctx, R.color.rt_warning)),
                        start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
            String metaKey = baseMetaColor + "|" + activePassingHaltAlert + "|" + meta;
            if (!metaKey.equals(binding.tvStopMeta.getTag())) {
                binding.tvStopMeta.setTag(metaKey);
                binding.tvStopMeta.setText(meta);
                binding.tvStopMeta.setTextColor(baseMetaColor);
                binding.tvStopMeta.setLetterSpacing(0f);
                applyLineHeight(binding.tvStopMeta, 18f);
            }
            int metaVisibility = meta.length() == 0 ? View.GONE : View.VISIBLE;
            if (binding.tvStopMeta.getVisibility() != metaVisibility) {
                binding.tvStopMeta.setVisibility(metaVisibility);
            }

            // ---- Times: baseline first line + live second line when a live snapshot exists ----
            boolean hasLiveLine = item.liveStop != null;
            float baselineSizeSp = passing ? 11f : 12f;
            Typeface numRegular = loadFont(ctx, R.font.ibm_plex_sans_regular, Typeface.DEFAULT);
            Typeface numMedium = loadFont(ctx, R.font.ibm_plex_sans_medium,
                    Typeface.DEFAULT);
            int baselineColor = (passing && !active)
                    ? withAlpha(ContextCompat.getColor(ctx, R.color.rt_on_surface_variant),
                            0.85f)
                    : ContextCompat.getColor(ctx, R.color.rt_on_surface_variant);

            long baselineReach = item.prediction != null
                    ? item.prediction.baselineReachMillis : 0L;
            long baselineLeave = item.prediction != null
                    ? item.prediction.baselineLeaveMillis : 0L;
            String baselineStyleKey = "base|" + passing + "|" + active + "|" + baselineColor;
            if (!baselineStyleKey.equals(binding.tvBaselineReach.getTag())) {
                binding.tvBaselineReach.setTag(baselineStyleKey);
                binding.tvBaselineReach.setTextSize(baselineSizeSp);
                binding.tvBaselineReach.setTypeface(numRegular);
                binding.tvBaselineReach.setTextColor(baselineColor);
                binding.tvBaselineReach.setLetterSpacing(0f);
                applyLineHeight(binding.tvBaselineReach, passing ? 15f : 16f);
            }
            setTextIfChanged(binding.tvBaselineReach, HistoryFormats.time(baselineReach));
            if (!baselineStyleKey.equals(binding.tvBaselineLeave.getTag())) {
                binding.tvBaselineLeave.setTag(baselineStyleKey);
                binding.tvBaselineLeave.setTextSize(baselineSizeSp);
                binding.tvBaselineLeave.setTypeface(numRegular);
                binding.tvBaselineLeave.setTextColor(baselineColor);
                binding.tvBaselineLeave.setLetterSpacing(0f);
                applyLineHeight(binding.tvBaselineLeave, passing ? 15f : 16f);
            }
            setTextIfChanged(binding.tvBaselineLeave, HistoryFormats.time(baselineLeave));

            if (hasLiveLine) {
                long liveReach = item.liveStop.liveReachMillis;
                long liveLeave = item.liveStop.liveLeaveMillis;
                float liveSizeSp = passing ? 12f : 14f;
                int liveVisibility = View.VISIBLE;
                if (binding.tvLiveReach.getVisibility() != liveVisibility) {
                    binding.tvLiveReach.setVisibility(liveVisibility);
                }
                if (binding.tvLiveLeave.getVisibility() != liveVisibility) {
                    binding.tvLiveLeave.setVisibility(liveVisibility);
                }
                boolean reachLate = TimelinePresentation.isReachLate(item);
                boolean leaveLate = TimelinePresentation.isLeaveLate(item);
                int reachColor = liveReach <= 0L
                        ? ContextCompat.getColor(ctx, R.color.rt_on_surface_variant)
                        : (reachLate ? ContextCompat.getColor(ctx, R.color.rt_error_text)
                        : ContextCompat.getColor(ctx, R.color.rt_primary));
                int leaveColor = liveLeave <= 0L
                        ? ContextCompat.getColor(ctx, R.color.rt_on_surface_variant)
                        : (leaveLate ? ContextCompat.getColor(ctx, R.color.rt_error_text)
                        : ContextCompat.getColor(ctx, R.color.rt_primary));
                String reachStyleKey = "live-reach|" + passing + "|" + reachColor;
                if (!reachStyleKey.equals(binding.tvLiveReach.getTag())) {
                    binding.tvLiveReach.setTag(reachStyleKey);
                    binding.tvLiveReach.setTextSize(liveSizeSp);
                    binding.tvLiveReach.setTypeface(numMedium);
                    binding.tvLiveReach.setTextColor(reachColor);
                    binding.tvLiveReach.setLetterSpacing(0f);
                    applyLineHeight(binding.tvLiveReach, passing ? 16f : 20f);
                }
                setTextIfChanged(binding.tvLiveReach, HistoryFormats.time(liveReach));
                String leaveStyleKey = "live-leave|" + passing + "|" + leaveColor;
                if (!leaveStyleKey.equals(binding.tvLiveLeave.getTag())) {
                    binding.tvLiveLeave.setTag(leaveStyleKey);
                    binding.tvLiveLeave.setTextSize(liveSizeSp);
                    binding.tvLiveLeave.setTypeface(numMedium);
                    binding.tvLiveLeave.setTextColor(leaveColor);
                    binding.tvLiveLeave.setLetterSpacing(0f);
                    applyLineHeight(binding.tvLiveLeave, passing ? 16f : 20f);
                }
                setTextIfChanged(binding.tvLiveLeave, HistoryFormats.time(liveLeave));
            } else {
                if (binding.tvLiveReach.getVisibility() != View.GONE) {
                    binding.tvLiveReach.setVisibility(View.GONE);
                }
                if (binding.tvLiveLeave.getVisibility() != View.GONE) {
                    binding.tvLiveLeave.setVisibility(View.GONE);
                }
            }

            // Owning main rows, the group toggle row and every expanded passing-stop row in the
            // tinted group area collapse the same passing group when tapped.
            int toggleSequence = TimelineRows.Row.groupCollapseSequence(row);
            View.OnClickListener click = listener != null && toggleSequence >= 0
                    ? v -> listener.onGroupToggle(toggleSequence) : null;
            binding.timelineRowRoot.setOnClickListener(click);
            binding.timelineRowRoot.setClickable(click != null);
            binding.timelineRowRoot.setFocusable(click != null);
            String rowDesc;
            if (row.togglesGroupAfter && isMain) {
                rowDesc = ctx.getString(R.string.timeline_toggle_passing_stops_fmt,
                        item.stop.stopName);
            } else if (row.parentGroupSequence >= 0) {
                rowDesc = ctx.getString(R.string.timeline_collapse_passing_stops);
            } else {
                rowDesc = null;
            }
            CharSequence currentDesc = binding.timelineRowRoot.getContentDescription();
            boolean descMatches = rowDesc == null
                    ? currentDesc == null
                    : currentDesc != null && rowDesc.contentEquals(currentDesc);
            if (!descMatches) {
                binding.timelineRowRoot.setContentDescription(rowDesc);
            }
        }

        private static void setTextIfChanged(@NonNull TextView view, @Nullable CharSequence text) {
            CharSequence safe = text != null ? text : "";
            CharSequence current = view.getText();
            if (current != null && current.toString().contentEquals(safe)) {
                return;
            }
            view.setText(safe);
        }

        private static int withAlpha(int color, float alpha) {
            return ColorUtils.setAlphaComponent(color, Math.round(255f * alpha));
        }

    }

    private static Typeface loadFont(Context ctx, int fontRes, Typeface fallback) {
        try {
            Typeface typeface = ResourcesCompat.getFont(ctx, fontRes);
            return typeface != null ? typeface : fallback;
        } catch (RuntimeException e) {
            return fallback;
        }
    }

    private static void applyLineHeight(@NonNull TextView view, float dp) {
        float px = dp * view.getResources().getDisplayMetrics().density;
        TextViewCompat.setLineHeight(view, Math.round(px));
    }


}
