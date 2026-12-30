package com.titandev.runtime.ui.history;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.ListAdapter;
import androidx.recyclerview.widget.RecyclerView;

import com.titandev.runtime.R;
import com.titandev.runtime.data.local.entity.TripEntity;
import com.titandev.runtime.data.local.model.TripHistoryRow;
import com.titandev.runtime.databinding.ItemTripHistoryBinding;
import com.titandev.runtime.domain.TripAnalytics;
import com.titandev.runtime.domain.TripArrivalStatus;
import com.titandev.runtime.ui.RunTimeTypography;

import java.util.Objects;

/**
 * RecyclerView adapter for completed trips in {@code HistoryFragment}.
 *
 * <p>Rows show the start-to-actual-endpoint corridor, local date/start-end times, actual duration
 * and the shared arrival status. Partial journeys are clearly labelled as "Partial journey";
 * completed journeys with unavailable arrival timing say "Destination reached" instead of
 * claiming a timing status.</p>
 */
public class TripHistoryAdapter extends ListAdapter<TripHistoryRow, TripHistoryAdapter.TripViewHolder> {

    public interface OnTripClickListener {
        void onTripClick(@NonNull TripHistoryRow row);
    }

    private final OnTripClickListener listener;

    public TripHistoryAdapter(@NonNull OnTripClickListener listener) {
        super(DIFF_CALLBACK);
        this.listener = listener;
    }

    private static final DiffUtil.ItemCallback<TripHistoryRow> DIFF_CALLBACK =
            new DiffUtil.ItemCallback<>() {
                @Override
                public boolean areItemsTheSame(@NonNull TripHistoryRow oldItem,
                                               @NonNull TripHistoryRow newItem) {
                    return oldItem.trip.tripId == newItem.trip.tripId;
                }

                @Override
                public boolean areContentsTheSame(@NonNull TripHistoryRow oldItem,
                                                  @NonNull TripHistoryRow newItem) {
                    TripEntity a = oldItem.trip;
                    TripEntity b = newItem.trip;
                    return a.requestedAtMillis == b.requestedAtMillis
                            && Objects.equals(a.observedOriginDepartureMillis,
                                    b.observedOriginDepartureMillis)
                            && Objects.equals(a.inferredOriginDepartureMillis,
                                    b.inferredOriginDepartureMillis)
                            && Objects.equals(a.actualBoardingMillis, b.actualBoardingMillis)
                            && Objects.equals(a.boardingStandReachedMillis,
                                    b.boardingStandReachedMillis)
                            && Objects.equals(a.actualCompletionMillis, b.actualCompletionMillis)
                            && Objects.equals(a.actualArrivalMillis, b.actualArrivalMillis)
                            && a.getEffectiveOutcome() == b.getEffectiveOutcome()
                            && Objects.equals(a.alightingStopId, b.alightingStopId)
                            && Objects.equals(a.actualAlightingMillis, b.actualAlightingMillis)
                            && Objects.equals(a.initialExpectedArrivalMillis,
                                    b.initialExpectedArrivalMillis)
                            && Objects.equals(oldItem.routeName, newItem.routeName)
                            && Objects.equals(oldItem.originStopName, newItem.originStopName)
                            && Objects.equals(oldItem.originStopCode, newItem.originStopCode)
                            && Objects.equals(oldItem.destinationStopName,
                                    newItem.destinationStopName)
                            && Objects.equals(oldItem.destinationStopCode,
                                    newItem.destinationStopCode)
                            && Objects.equals(oldItem.alightingStopName,
                                    newItem.alightingStopName)
                            && Objects.equals(oldItem.alightingStopCode,
                                    newItem.alightingStopCode);
                }
            };

    @NonNull
    @Override
    public TripViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        ItemTripHistoryBinding binding = ItemTripHistoryBinding.inflate(
                LayoutInflater.from(parent.getContext()), parent, false);
        return new TripViewHolder(binding);
    }

    @Override
    public void onBindViewHolder(@NonNull TripViewHolder holder, int position) {
        holder.bind(getItem(position));
    }

    final class TripViewHolder extends RecyclerView.ViewHolder {
        private final ItemTripHistoryBinding binding;

        TripViewHolder(ItemTripHistoryBinding binding) {
            super(binding.getRoot());
            this.binding = binding;
            RunTimeTypography.apply(binding.tvTripCorridor,
                    R.font.dm_sans_medium, 15f, 20f, 0f, false);
            RunTimeTypography.apply(binding.tvTripMeta,
                    R.font.ibm_plex_sans_regular, 12f, 16f, 0f, true);
            RunTimeTypography.apply(binding.tvTripStatus,
                    R.font.dm_sans_medium, 12f, 16f, 0f, false);
        }

        void bind(@NonNull TripHistoryRow row) {
            Context ctx = binding.getRoot().getContext();
            TripEntity trip = row.trip;
            boolean partial = trip.isPartialJourney();
            String originLabel = formatStopLabel(row.originStopCode, row.originStopName);
            String destLabel = partial
                    ? formatStopLabel(row.alightingStopCode, row.alightingStopName)
                    : formatStopLabel(row.destinationStopCode, row.destinationStopName);
            if (destLabel == null && partial && trip.alightingStopId != null
                    && !trip.alightingStopId.trim().isEmpty()) {
                destLabel = trip.alightingStopId.trim();
            }
            String corridorTitle;
            if (originLabel != null && destLabel != null) {
                corridorTitle = originLabel + " \u2192 " + destLabel;
            } else if (partial && destLabel != null) {
                corridorTitle = ctx.getString(R.string.history_partial_ended_at_format, destLabel);
            } else if (row.routeName != null && !row.routeName.trim().isEmpty()) {
                corridorTitle = row.routeName.trim();
            } else {
                corridorTitle = ctx.getString(R.string.history_unknown_route);
            }
            binding.tvTripCorridor.setText(corridorTitle);

            long startMillis = trip.getDisplayStartMillis();
            long endMillis = trip.getEffectiveEndMillis();
            TripAnalytics analytics = TripAnalytics.from(trip, null);
            String timeRange = HistoryFormats.timeRange(startMillis, endMillis);
            String duration = HistoryFormats.durationOrUnavailable(analytics.actualDurationSec);
            binding.tvTripMeta.setText(ctx.getString(
                    R.string.history_trip_meta_format, timeRange, duration));

            if (partial) {
                binding.tvTripStatus.setText(R.string.history_partial_journey);
                binding.tvTripStatus.setTextColor(
                        ContextCompat.getColor(ctx, R.color.rt_on_surface_variant));
            } else {
                TripArrivalStatus arrival = analytics.arrival;
                if (arrival.isUnavailable()) {
                    binding.tvTripStatus.setText(R.string.history_status_destination_reached);
                    binding.tvTripStatus.setTextColor(
                            ContextCompat.getColor(ctx, R.color.rt_on_surface_variant));
                } else {
                    binding.tvTripStatus.setText(statusLabel(ctx, arrival));
                    applyStatusStyle(ctx, binding.tvTripStatus, arrival);
                }
            }
            binding.getRoot().setOnClickListener(v -> listener.onTripClick(row));
        }

        @Nullable
        private String formatStopLabel(@Nullable String code, @Nullable String name) {
            if (code != null && !code.trim().isEmpty()) {
                return code.trim();
            }
            if (name != null && !name.trim().isEmpty()) {
                return name.trim();
            }
            return null;
        }
    }

    @NonNull
    public static String statusLabel(@NonNull Context ctx, @NonNull TripArrivalStatus status) {
        switch (status.kind) {
            case ON_TIME:
                return ctx.getString(R.string.history_status_on_time);
            case LATE:
                return ctx.getString(R.string.history_status_late_format,
                        (int) status.deviationMinutes);
            case EARLY:
                return ctx.getString(R.string.history_status_early_format,
                        (int) status.deviationMinutes);
            case UNAVAILABLE:
            default:
                return ctx.getString(R.string.history_status_unavailable);
        }
    }

    /**
     * Applies the plain coloured label hierarchy from the final design (no tag background):
     * errorText for delayed, primary for on-time/early, onSurfaceVariant for unavailable.
     */
    public static void applyStatusStyle(
            @NonNull Context ctx,
            @NonNull TextView view,
            @NonNull TripArrivalStatus status) {
        view.setBackground(null);
        switch (status.kind) {
            case ON_TIME:
            case EARLY:
                view.setTextColor(ContextCompat.getColor(ctx, R.color.rt_primary));
                break;
            case LATE:
                view.setTextColor(ContextCompat.getColor(ctx, R.color.rt_error_text));
                break;
            case UNAVAILABLE:
            default:
                view.setTextColor(ContextCompat.getColor(ctx, R.color.rt_on_surface_variant));
                break;
        }
    }
}
