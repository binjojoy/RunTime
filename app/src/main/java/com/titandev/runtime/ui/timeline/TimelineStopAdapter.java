package com.titandev.runtime.ui.timeline;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.ListAdapter;
import androidx.recyclerview.widget.RecyclerView;

import com.titandev.runtime.R;
import com.titandev.runtime.databinding.ItemTimelineStopBinding;
import com.titandev.runtime.domain.HaltReason;
import com.titandev.runtime.domain.StopType;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/**
 * RecyclerView adapter for the vertical linear stop timeline in {@link TimelineActivity}.
 */
public class TimelineStopAdapter extends ListAdapter<TimelineViewModel.TimelineStopItem, TimelineStopAdapter.ViewHolder> {

    private static final DateTimeFormatter TIME_FMT =
            DateTimeFormatter.ofPattern("HH:mm", Locale.getDefault());

    public TimelineStopAdapter() {
        super(DIFF_CALLBACK);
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
                            && oldItem.prediction.avgReachMillis == newItem.prediction.avgReachMillis
                            && oldItem.prediction.avgLeaveMillis == newItem.prediction.avgLeaveMillis;
                }
            };

    @NonNull
    @Override
    public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        ItemTimelineStopBinding binding = ItemTimelineStopBinding.inflate(
                LayoutInflater.from(parent.getContext()), parent, false);
        return new ViewHolder(binding);
    }

    @Override
    public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
        holder.bind(getItem(position), position == 0, position == getItemCount() - 1);
    }

    static final class ViewHolder extends RecyclerView.ViewHolder {

        private final ItemTimelineStopBinding binding;

        ViewHolder(ItemTimelineStopBinding binding) {
            super(binding.getRoot());
            this.binding = binding;
        }

        void bind(TimelineViewModel.TimelineStopItem item, boolean isFirst, boolean isLast) {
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

            boolean showCode = item.stop.stopType != StopType.PASSING_STOP
                    && item.stop.stopCode != null
                    && !item.stop.stopCode.isEmpty();
            if (showCode) {
                binding.tvStopCode.setVisibility(View.VISIBLE);
                binding.tvStopCode.setText(item.stop.stopCode);
            } else {
                binding.tvStopCode.setVisibility(View.GONE);
            }

            String baseReach = formatTime(item.prediction.baselineReachMillis);
            String baseLeave = formatTime(item.prediction.baselineLeaveMillis);
            binding.tvBaselineTimes.setText(
                    ctx.getString(R.string.timeline_reach_leave_fmt, baseReach, baseLeave));

            String predReach = formatTime(item.prediction.avgReachMillis);
            String predLeave = formatTime(item.prediction.avgLeaveMillis);
            binding.tvPredictedTimes.setText(
                    ctx.getString(R.string.timeline_pred_fmt, predReach, predLeave));

            if (item.haltReason == HaltReason.BOARDING_DWELL) {
                binding.tvHaltTag.setVisibility(View.VISIBLE);
                binding.tvHaltTag.setText(R.string.timeline_halt_boarding);
                binding.tvHaltTag.setBackgroundColor(ContextCompat.getColor(ctx, R.color.rt_warning));
                binding.tvHaltTag.setTextColor(ContextCompat.getColor(ctx, R.color.rt_on_warning));
            } else if (item.haltReason == HaltReason.TRAFFIC_BLOCK) {
                binding.tvHaltTag.setVisibility(View.VISIBLE);
                binding.tvHaltTag.setText(R.string.timeline_halt_traffic);
                binding.tvHaltTag.setBackgroundColor(ContextCompat.getColor(ctx, R.color.rt_alert_surface));
                binding.tvHaltTag.setTextColor(ContextCompat.getColor(ctx, R.color.rt_error));
            } else {
                binding.tvHaltTag.setVisibility(View.GONE);
            }
        }

        private static String formatTime(long millis) {
            return Instant.ofEpochMilli(millis)
                    .atZone(ZoneId.systemDefault())
                    .toLocalTime()
                    .format(TIME_FMT);
        }
    }
}
