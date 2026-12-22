package com.titandev.runtime.ui.history;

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
import com.titandev.runtime.data.local.entity.StopTimeLogEntity;
import com.titandev.runtime.data.local.model.StopTimeLogRow;
import com.titandev.runtime.databinding.ItemTripStopLogBinding;
import com.titandev.runtime.domain.HaltReason;
import com.titandev.runtime.domain.StopType;

import java.util.Objects;

/**
 * RecyclerView adapter for per-stop {@link StopTimeLogEntity} rows inside the trip detail sheet.
 */
public class TripStopLogAdapter extends ListAdapter<StopTimeLogRow, TripStopLogAdapter.LogViewHolder> {

    public TripStopLogAdapter() {
        super(DIFF_CALLBACK);
    }

    private static final DiffUtil.ItemCallback<StopTimeLogRow> DIFF_CALLBACK =
            new DiffUtil.ItemCallback<>() {
                @Override
                public boolean areItemsTheSame(@NonNull StopTimeLogRow oldItem,
                                               @NonNull StopTimeLogRow newItem) {
                    return oldItem.log.logId == newItem.log.logId;
                }

                @Override
                public boolean areContentsTheSame(@NonNull StopTimeLogRow oldItem,
                                                  @NonNull StopTimeLogRow newItem) {
                    StopTimeLogEntity a = oldItem.log;
                    StopTimeLogEntity b = newItem.log;
                    return a.tripId == b.tripId
                            && a.predictedReachMillis == b.predictedReachMillis
                            && a.predictedLeaveMillis == b.predictedLeaveMillis
                            && Objects.equals(a.initialBaselineReachMillis,
                                    b.initialBaselineReachMillis)
                            && Objects.equals(a.livePredictedReachMillis,
                                    b.livePredictedReachMillis)
                            && Objects.equals(a.livePredictedLeaveMillis,
                                    b.livePredictedLeaveMillis)
                            && a.actualReachMillis == b.actualReachMillis
                            && a.actualLeaveMillis == b.actualLeaveMillis
                            && a.segmentMovingSec == b.segmentMovingSec
                            && a.segmentTrafficDelaySec == b.segmentTrafficDelaySec
                            && a.segmentDelayEstimateSec == b.segmentDelayEstimateSec
                            && a.segmentUnexpectedHaltSec == b.segmentUnexpectedHaltSec
                            && a.dwellSec == b.dwellSec
                            && a.haltReason == b.haltReason
                            && a.isPassageInferred == b.isPassageInferred
                            && Objects.equals(a.timingSource, b.timingSource)
                            && Objects.equals(a.observedCellId, b.observedCellId)
                            && Objects.equals(oldItem.stopName, newItem.stopName)
                            && Objects.equals(oldItem.stopCode, newItem.stopCode)
                            && oldItem.stopType == newItem.stopType;
                }
            };

    @NonNull
    @Override
    public LogViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        ItemTripStopLogBinding binding = ItemTripStopLogBinding.inflate(
                LayoutInflater.from(parent.getContext()), parent, false);
        return new LogViewHolder(binding);
    }

    @Override
    public void onBindViewHolder(@NonNull LogViewHolder holder, int position) {
        holder.bind(getItem(position));
    }

    static final class LogViewHolder extends RecyclerView.ViewHolder {
        private final ItemTripStopLogBinding binding;

        LogViewHolder(ItemTripStopLogBinding binding) {
            super(binding.getRoot());
            this.binding = binding;
        }

        void bind(@NonNull StopTimeLogRow row) {
            Context ctx = binding.getRoot().getContext();
            StopTimeLogEntity log = row.log;

            String name = row.stopName != null && !row.stopName.trim().isEmpty()
                    ? row.stopName.trim()
                    : log.stopId;
            binding.tvLogStopName.setText(name);

            boolean showCode = row.stopType != StopType.PASSING_STOP
                    && row.stopCode != null
                    && !row.stopCode.trim().isEmpty();
            if (showCode) {
                binding.tvLogStopCode.setVisibility(View.VISIBLE);
                binding.tvLogStopCode.setText(row.stopCode.trim());
            } else {
                binding.tvLogStopCode.setVisibility(View.GONE);
            }

            boolean inferredPassage = log.isPassageInferred
                    || "INFERRED_PASSAGE".equalsIgnoreCase(log.timingSource);
            if (inferredPassage) {
                binding.tvLogHaltTag.setVisibility(View.VISIBLE);
                binding.tvLogHaltTag.setText(R.string.history_log_inferred);
                binding.tvLogHaltTag.setBackgroundResource(R.drawable.bg_tag_neutral);
                binding.tvLogHaltTag.setTextColor(
                        ContextCompat.getColor(ctx, R.color.rt_on_surface_variant));
            } else if (log.haltReason == HaltReason.BOARDING_DWELL) {
                binding.tvLogHaltTag.setVisibility(View.VISIBLE);
                binding.tvLogHaltTag.setText(R.string.timeline_halt_boarding);
                binding.tvLogHaltTag.setBackgroundResource(R.drawable.bg_tag_warning);
                binding.tvLogHaltTag.setTextColor(
                        ContextCompat.getColor(ctx, R.color.rt_on_warning));
            } else if (log.haltReason == HaltReason.TRAFFIC_BLOCK) {
                binding.tvLogHaltTag.setVisibility(View.VISIBLE);
                binding.tvLogHaltTag.setText(R.string.timeline_halt_traffic);
                binding.tvLogHaltTag.setBackgroundResource(R.drawable.bg_tag_alert);
                binding.tvLogHaltTag.setTextColor(
                        ContextCompat.getColor(ctx, R.color.rt_on_error));
            } else if (log.haltReason == HaltReason.UNEXPECTED_HALT) {
                binding.tvLogHaltTag.setVisibility(View.VISIBLE);
                binding.tvLogHaltTag.setText(R.string.timeline_halt_unexpected);
                binding.tvLogHaltTag.setBackgroundResource(R.drawable.bg_tag_alert);
                binding.tvLogHaltTag.setTextColor(
                        ContextCompat.getColor(ctx, R.color.rt_on_error));
            } else {
                binding.tvLogHaltTag.setVisibility(View.GONE);
            }

            long reachMillis = log.actualReachMillis > 0L
                    ? log.actualReachMillis
                    : (log.livePredictedReachMillis != null
                            ? log.livePredictedReachMillis : log.predictedReachMillis);
            String reachLabel = HistoryFormats.time(reachMillis);
            long leaveMillis = log.actualLeaveMillis > 0L
                    ? log.actualLeaveMillis
                    : (log.livePredictedLeaveMillis != null
                            ? log.livePredictedLeaveMillis : log.predictedLeaveMillis);
            String leaveLabel = leaveMillis > 0L
                    ? HistoryFormats.time(leaveMillis)
                    : ctx.getString(R.string.history_log_leave_pending);
            binding.tvLogTimes.setText(ctx.getString(
                    R.string.history_log_reach_leave_format,
                    reachLabel,
                    leaveLabel));

            long dwellSec = log.dwellSec > 0L
                    ? log.dwellSec
                    : (log.actualLeaveMillis > log.actualReachMillis
                            && log.actualReachMillis > 0L
                            ? (log.actualLeaveMillis - log.actualReachMillis) / 1000L
                            : 0L);
            String segmentText = ctx.getString(
                    R.string.history_log_segment_v2_format,
                    HistoryFormats.duration(Math.max(0L, log.segmentMovingSec)),
                    HistoryFormats.duration(dwellSec),
                    HistoryFormats.duration(Math.max(0L, log.segmentUnexpectedHaltSec)),
                    HistoryFormats.duration(Math.max(0L, log.segmentTrafficDelaySec)));
            if (log.segmentDelayEstimateSec > 0L) {
                segmentText += ctx.getString(
                        R.string.history_log_segment_estimate_suffix,
                        HistoryFormats.duration(log.segmentDelayEstimateSec));
            }
            binding.tvLogSegment.setText(segmentText);
        }
    }
}
