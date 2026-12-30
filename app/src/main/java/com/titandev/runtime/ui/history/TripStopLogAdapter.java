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
import com.titandev.runtime.domain.TripArrivalStatus;
import com.titandev.runtime.ui.RunTimeTypography;

import java.util.Objects;

/**
 * RecyclerView adapter for per-stop {@link StopTimeLogEntity} rows inside the trip detail sheet.
 *
 * <p>Each row shows the stop name (with a stand/hub code tag where applicable), actual reach and
 * leave time, halt reason or alighting note, a manual-edited suffix and a secondary line with
 * timing provenance and recorded segment counters.</p>
 */
public class TripStopLogAdapter extends ListAdapter<StopTimeLogRow, TripStopLogAdapter.LogViewHolder> {

    public interface OnStopLogClickListener {
        void onStopLogClick(@NonNull StopTimeLogRow row);
    }

    @Nullable
    private final OnStopLogClickListener listener;

    @Nullable
    private String alightingStopId;

    @Nullable
    private String destinationStopId;

    @Nullable
    private TripArrivalStatus destinationArrival;

    public TripStopLogAdapter(@Nullable OnStopLogClickListener listener) {
        super(DIFF_CALLBACK);
        this.listener = listener;
    }

    public void setAlightingStopId(@Nullable String alightingStopId) {
        this.alightingStopId = alightingStopId != null ? alightingStopId.trim() : null;
    }

    public void setDestinationSummary(@Nullable String destinationStopId,
                                      @Nullable TripArrivalStatus arrival) {
        this.destinationStopId = destinationStopId != null ? destinationStopId.trim() : null;
        this.destinationArrival = arrival;
    }

    private static final DiffUtil.ItemCallback<StopTimeLogRow> DIFF_CALLBACK =
            new DiffUtil.ItemCallback<StopTimeLogRow>() {
                @Override
                public boolean areItemsTheSame(@NonNull StopTimeLogRow oldItem,
                                               @NonNull StopTimeLogRow newItem) {
                    return oldItem.log != null && newItem.log != null
                            && oldItem.log.logId == newItem.log.logId;
                }

                @Override
                public boolean areContentsTheSame(@NonNull StopTimeLogRow oldItem,
                                                  @NonNull StopTimeLogRow newItem) {
                    if (oldItem.log == null || newItem.log == null) {
                        return oldItem.log == newItem.log;
                    }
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
                            && a.isManuallyEdited == b.isManuallyEdited
                            && a.isPassageInferred == b.isPassageInferred
                            && Objects.equals(a.timingSource, b.timingSource)
                            && Objects.equals(a.observedCellId, b.observedCellId)
                            && Objects.equals(a.correctedLatitude, b.correctedLatitude)
                            && Objects.equals(a.correctedLongitude, b.correctedLongitude)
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
        holder.bind(getItem(position), position);
    }

    final class LogViewHolder extends RecyclerView.ViewHolder {
        private final ItemTripStopLogBinding binding;

        LogViewHolder(ItemTripStopLogBinding binding) {
            super(binding.getRoot());
            this.binding = binding;
            RunTimeTypography.apply(binding.tvLogStopName,
                    R.font.dm_sans_medium, 14f, 20f, 0f, false);
            RunTimeTypography.apply(binding.tvLogTimes,
                    R.font.ibm_plex_sans_regular, 13f, 18f, 0f, true);
        }

        void bind(@NonNull StopTimeLogRow row, int position) {
            Context ctx = binding.getRoot().getContext();
            StopTimeLogEntity log = row.log;
            if (log == null) {
                return;
            }

            String name = row.stopName != null && !row.stopName.trim().isEmpty()
                    ? row.stopName.trim()
                    : log.stopId;
            binding.tvLogStopName.setText(name);

            boolean manuallyEdited = log.isManuallyEdited
                    || StopTimeEditRulesSource.MANUAL.equalsIgnoreCase(log.timingSource);

            long reachMillis = log.actualReachMillis > 0L
                    ? log.actualReachMillis
                    : (log.livePredictedReachMillis != null
                            ? log.livePredictedReachMillis : log.predictedReachMillis);
            String reachLabel = HistoryFormats.time(reachMillis);
            long leaveMillis = log.actualLeaveMillis > 0L
                    ? log.actualLeaveMillis
                    : (log.livePredictedLeaveMillis != null
                            ? log.livePredictedLeaveMillis : log.predictedLeaveMillis);
            String timeText;
            if (leaveMillis <= 0L) {
                timeText = ctx.getString(R.string.history_log_reach_leave_format,
                        reachLabel, ctx.getString(R.string.history_log_leave_pending));
            } else {
                String leaveLabel = HistoryFormats.time(leaveMillis);
                if (reachLabel.equals(leaveLabel)) {
                    timeText = reachLabel;
                } else {
                    timeText = ctx.getString(
                            R.string.history_log_time_range_format,
                            reachLabel,
                            leaveLabel);
                }
            }

            long dwellSec = log.dwellSec > 0L
                    ? log.dwellSec
                    : (log.actualLeaveMillis > log.actualReachMillis
                            && log.actualReachMillis > 0L
                            ? (log.actualLeaveMillis - log.actualReachMillis) / 1000L
                            : 0L);

            int toneRes = R.color.rt_on_surface_variant;
            String note = null;
            String stopId = log.stopId != null ? log.stopId.trim() : "";
            boolean isAlightingStop = alightingStopId != null
                    && !alightingStopId.isEmpty()
                    && alightingStopId.equals(stopId);
            boolean isDestinationStop = destinationStopId != null
                    && !destinationStopId.isEmpty()
                    && destinationStopId.equals(stopId);
            if (isAlightingStop) {
                note = ctx.getString(R.string.history_log_note_alighted_here);
                toneRes = R.color.rt_on_surface_variant;
            } else if (isDestinationStop && destinationArrival != null
                    && !destinationArrival.isUnavailable()) {
                note = TripHistoryAdapter.statusLabel(ctx, destinationArrival);
                toneRes = destinationArrival.kind == TripArrivalStatus.Kind.LATE
                        ? R.color.rt_error_text : R.color.rt_primary;
            } else if (log.haltReason == HaltReason.BOARDING_DWELL) {
                note = ctx.getString(position == 0
                                ? R.string.history_log_note_halt_format
                                : R.string.history_log_note_waiting_at_stop_format,
                        HistoryFormats.metricDuration(dwellSec));
                toneRes = R.color.rt_on_surface_variant;
            } else if (log.haltReason == HaltReason.TRAFFIC_BLOCK) {
                note = ctx.getString(R.string.history_log_note_halt_traffic_format,
                        HistoryFormats.metricDuration(dwellSec));
                toneRes = R.color.rt_error_text;
            } else if (log.haltReason == HaltReason.UNEXPECTED_HALT) {
                note = ctx.getString(R.string.history_log_note_halt_unexpected_format,
                        HistoryFormats.metricDuration(dwellSec));
                toneRes = R.color.rt_error_text;
            } else if (dwellSec > 0L) {
                note = ctx.getString(R.string.history_log_note_halt_generic_format,
                        HistoryFormats.metricDuration(dwellSec));
            }

            StringBuilder subline = new StringBuilder(timeText);
            if (note != null && !note.isEmpty()) {
                subline.append(" \u00b7 ").append(note);
            }
            if (manuallyEdited) {
                subline.append(" \u00b7 ").append(ctx.getString(R.string.history_log_note_edited));
            }
            binding.tvLogTimes.setText(subline.toString());
            binding.tvLogTimes.setTextColor(ContextCompat.getColor(ctx, toneRes));

            binding.getRoot().setOnClickListener(v -> {
                if (listener != null) {
                    listener.onStopLogClick(row);
                }
            });
        }
    }

    /**
     * Timing provenance string constants kept local to avoid coupling the adapter to persistence.
     */
    private static final class StopTimeEditRulesSource {
        static final String MANUAL = "MANUAL";
        static final String INFERRED_PASSAGE = "INFERRED_PASSAGE";
    }
}
