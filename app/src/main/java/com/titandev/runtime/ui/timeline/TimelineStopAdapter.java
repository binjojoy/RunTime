package com.titandev.runtime.ui.timeline;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.ListAdapter;
import androidx.recyclerview.widget.RecyclerView;

import com.titandev.runtime.R;
import com.titandev.runtime.databinding.ItemTimelineStopBinding;
import com.titandev.runtime.domain.EtaPredictionEngine;
import com.titandev.runtime.domain.HaltReason;
import com.titandev.runtime.domain.StopType;
import com.titandev.runtime.tracking.TrackingSessionStore;
import com.titandev.runtime.ui.history.HistoryFormats;

/**
 * RecyclerView adapter for the vertical linear stop timeline in {@link TimelineActivity}.
 */
public class TimelineStopAdapter extends ListAdapter<TimelineViewModel.TimelineStopItem, TimelineStopAdapter.ViewHolder> {

    public interface OnMainStopClickListener {
        void onMainStopClicked(int sequenceOrder);
    }

    @Nullable
    private OnMainStopClickListener onMainStopClickListener;

    public TimelineStopAdapter() {
        super(DIFF_CALLBACK);
    }

    public void setOnMainStopClickListener(@Nullable OnMainStopClickListener listener) {
        onMainStopClickListener = listener;
    }

    private static final DiffUtil.ItemCallback<TimelineViewModel.TimelineStopItem> DIFF_CALLBACK =
            new DiffUtil.ItemCallback<>() {
                @Override
                public boolean areItemsTheSame(
                        @NonNull TimelineViewModel.TimelineStopItem oldItem,
                        @NonNull TimelineViewModel.TimelineStopItem newItem) {
                    return oldItem.stop.stopId.equals(newItem.stop.stopId);
                }

                @Override
                public boolean areContentsTheSame(
                        @NonNull TimelineViewModel.TimelineStopItem oldItem,
                        @NonNull TimelineViewModel.TimelineStopItem newItem) {
                    return oldItem.nodeStatus == newItem.nodeStatus
                            && oldItem.haltReason == newItem.haltReason
                            && samePrediction(oldItem.prediction, newItem.prediction)
                            && sameLiveStop(oldItem.liveStop, newItem.liveStop)
                            && oldItem.stop.hasCoordinates == newItem.stop.hasCoordinates
                            && oldItem.stop.coordinateStatus.equals(newItem.stop.coordinateStatus);
                }
            };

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

    @NonNull
    @Override
    public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        ItemTimelineStopBinding binding = ItemTimelineStopBinding.inflate(
                LayoutInflater.from(parent.getContext()), parent, false);
        return new ViewHolder(binding);
    }

    @Override
    public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
        holder.bind(getItem(position), position == 0, position == getItemCount() - 1,
                onMainStopClickListener);
    }

    static final class ViewHolder extends RecyclerView.ViewHolder {

        private final ItemTimelineStopBinding binding;

        ViewHolder(ItemTimelineStopBinding binding) {
            super(binding.getRoot());
            this.binding = binding;
        }

        void bind(
                TimelineViewModel.TimelineStopItem item,
                boolean isFirst,
                boolean isLast,
                @Nullable OnMainStopClickListener clickListener) {
            Context ctx = binding.getRoot().getContext();

            binding.viewTrackTop.setVisibility(isFirst ? View.INVISIBLE : View.VISIBLE);
            binding.viewTrackBottom.setVisibility(isLast ? View.INVISIBLE : View.VISIBLE);

            int dotRes;
            if (item.nodeStatus == TimelineViewModel.NodeStatus.PASSED) {
                dotRes = R.drawable.bg_timeline_node_passed;
            } else if (item.nodeStatus == TimelineViewModel.NodeStatus.CURRENT) {
                dotRes = R.drawable.bg_timeline_node_current;
            } else {
                dotRes = R.drawable.bg_timeline_node_upcoming;
            }
            binding.viewNodeDot.setBackgroundResource(dotRes);

            binding.tvStopName.setText(item.stop.stopName);
            bindCoordinateStatus(item.stop.hasCoordinates, item.stop.coordinateStatus);
            boolean isMainStop = TimelineStopVisibility.isMainStop(item);
            binding.getRoot().setClickable(isMainStop && clickListener != null);
            binding.getRoot().setOnClickListener(isMainStop && clickListener != null
                    ? view -> clickListener.onMainStopClicked(item.routeStop.sequenceOrder)
                    : null);

            boolean showCode = item.stop.stopType != StopType.PASSING_STOP
                    && item.stop.stopCode != null
                    && !item.stop.stopCode.isEmpty();
            if (showCode) {
                binding.tvStopCode.setVisibility(View.VISIBLE);
                binding.tvStopCode.setText(item.stop.stopCode);
            } else {
                binding.tvStopCode.setVisibility(View.GONE);
            }

            // Left column: live per-stop snapshot (observed or projected) when tracking,
            // or the idle preview prediction when no live session is attached.
            binding.tvPredictedTimes.setText(
                    HistoryFormats.time(item.displayReachMillis()));
            binding.tvPredictedTimes.setTextColor(ContextCompat.getColor(
                    ctx,
                    item.nodeStatus == TimelineViewModel.NodeStatus.CURRENT
                            ? R.color.rt_primary : R.color.rt_on_surface));

            binding.tvEtaLeave.setText(
                    HistoryFormats.time(item.displayLeaveMillis()));

            // Right column: baseline schedule (kept separate and immutable)
            long baselineReachMillis = item.prediction != null
                    ? item.prediction.baselineReachMillis : 0L;
            long baselineLeaveMillis = item.prediction != null
                    ? item.prediction.baselineLeaveMillis : 0L;
            String baseReach = HistoryFormats.time(baselineReachMillis);
            String baseLeave = HistoryFormats.time(baselineLeaveMillis);
            binding.tvBaselineTimes.setText(
                    ctx.getString(R.string.timeline_reach_leave_fmt, baseReach, baseLeave));

            if (item.haltReason == HaltReason.BOARDING_DWELL) {
                binding.tvHaltTag.setVisibility(View.VISIBLE);
                binding.tvHaltTag.setText(R.string.timeline_halt_boarding);
                binding.tvHaltTag.setBackgroundResource(R.drawable.bg_tag_warning);
                binding.tvHaltTag.setTextColor(
                        ContextCompat.getColor(ctx, R.color.rt_on_warning));
            } else if (item.haltReason == HaltReason.TRAFFIC_BLOCK) {
                binding.tvHaltTag.setVisibility(View.VISIBLE);
                binding.tvHaltTag.setText(R.string.timeline_halt_traffic);
                binding.tvHaltTag.setBackgroundResource(R.drawable.bg_tag_alert);
                binding.tvHaltTag.setTextColor(
                        ContextCompat.getColor(ctx, R.color.rt_on_error));
            } else if (item.haltReason == HaltReason.UNEXPECTED_HALT) {
                binding.tvHaltTag.setVisibility(View.VISIBLE);
                binding.tvHaltTag.setText(R.string.timeline_halt_unexpected);
                binding.tvHaltTag.setBackgroundResource(R.drawable.bg_tag_alert);
                binding.tvHaltTag.setTextColor(
                        ContextCompat.getColor(ctx, R.color.rt_on_error));
            } else {
                binding.tvHaltTag.setVisibility(View.GONE);
            }
        }

        private void bindCoordinateStatus(boolean hasCoordinates, String coordinateStatus) {
            int labelRes = 0;
            if (!hasCoordinates) {
                labelRes = R.string.corridor_stop_location_unmapped;
            } else if ("location_conflict".equals(coordinateStatus)
                    || "route_geometry_conflict".equals(coordinateStatus)) {
                labelRes = R.string.saved_route_stop_confirmation_needed;
            } else if ("candidate_match".equals(coordinateStatus)
                    || "multiple_platform_candidate".equals(coordinateStatus)) {
                labelRes = R.string.corridor_stop_location_candidate;
            } else if ("gtfs_map_anchor".equals(coordinateStatus)
                    || coordinateStatus.startsWith("approximate_")) {
                labelRes = R.string.corridor_stop_location_approximate;
            }
            if (labelRes == 0) {
                binding.tvLocationStatus.setVisibility(View.GONE);
            } else {
                binding.tvLocationStatus.setVisibility(View.VISIBLE);
                binding.tvLocationStatus.setText(labelRes);
            }
        }
    }
}
