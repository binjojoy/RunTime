package com.titandev.runtime.ui.history;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.ListAdapter;
import androidx.recyclerview.widget.RecyclerView;

import com.titandev.runtime.R;
import com.titandev.runtime.data.local.entity.TripEntity;
import com.titandev.runtime.data.local.model.TripHistoryRow;
import com.titandev.runtime.databinding.ItemTripHistoryBinding;

import java.util.Objects;

/**
 * RecyclerView adapter for completed trips in {@code HistoryFragment}.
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
                    return a.getEffectiveEndMillis() == b.getEffectiveEndMillis()
                            && a.totalMovingSec == b.totalMovingSec
                            && a.totalStopDwellSec == b.totalStopDwellSec
                            && a.totalTrafficDelaySec == b.totalTrafficDelaySec
                            && Double.compare(a.avgSpeedKmh, b.avgSpeedKmh) == 0
                            && Double.compare(a.topSpeedKmh, b.topSpeedKmh) == 0
                            && a.isManualEntry == b.isManualEntry
                            && Objects.equals(oldItem.routeName, newItem.routeName)
                            && Objects.equals(oldItem.busDisplayName, newItem.busDisplayName)
                            && Objects.equals(oldItem.originStopName, newItem.originStopName)
                            && Objects.equals(oldItem.originStopCode, newItem.originStopCode)
                            && Objects.equals(oldItem.destinationStopName, newItem.destinationStopName)
                            && Objects.equals(oldItem.destinationStopCode, newItem.destinationStopCode);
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
        }

        void bind(@NonNull TripHistoryRow row) {
            TripEntity trip = row.trip;
            String originLabel = formatStopLabel(row.originStopCode, row.originStopName);
            String destLabel = formatStopLabel(row.destinationStopCode, row.destinationStopName);
            String corridorTitle;
            if (originLabel != null && destLabel != null) {
                corridorTitle = originLabel + " \u2192 " + destLabel;
            } else if (row.routeName != null && !row.routeName.trim().isEmpty()) {
                corridorTitle = row.routeName.trim();
            } else {
                corridorTitle = binding.getRoot().getContext().getString(R.string.history_unknown_route);
            }
            binding.tvTripCorridor.setText(corridorTitle);

            boolean showRouteName = row.routeName != null
                    && !row.routeName.trim().isEmpty()
                    && !row.routeName.trim().equals(corridorTitle);
            if (showRouteName) {
                binding.tvTripRouteName.setVisibility(View.VISIBLE);
                binding.tvTripRouteName.setText(row.routeName.trim());
            } else {
                binding.tvTripRouteName.setVisibility(View.GONE);
            }

            binding.tvTripDate.setText(HistoryFormats.timeRange(
                    trip.getDisplayStartMillis(), trip.getEffectiveEndMillis()));

            binding.tvTripService.setText(binding.getRoot().getContext().getString(
                    R.string.history_service_format,
                    formatOperator(trip.operator),
                    trip.serviceClass.name()));

            boolean hasBus = row.busDisplayName != null && !row.busDisplayName.trim().isEmpty();
            if (hasBus) {
                binding.tvTripBus.setVisibility(View.VISIBLE);
                binding.tvTripBus.setText(binding.getRoot().getContext().getString(
                        R.string.history_bus_format, row.busDisplayName.trim()));
            } else {
                binding.tvTripBus.setVisibility(View.GONE);
            }

            binding.tvTripManual.setVisibility(trip.isManualEntry ? View.VISIBLE : View.GONE);

            binding.tvTripTotals.setText(binding.getRoot().getContext().getString(
                    R.string.timeline_timers_fmt,
                    HistoryFormats.duration(trip.totalMovingSec),
                    HistoryFormats.duration(trip.totalStopDwellSec),
                    HistoryFormats.duration(trip.totalTrafficDelaySec)));

            binding.tvTripSpeeds.setText(binding.getRoot().getContext().getString(
                    R.string.history_speed_pair_format,
                    Math.max(0.0, trip.avgSpeedKmh),
                    Math.max(0.0, trip.topSpeedKmh)));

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

        @NonNull
        private String formatOperator(@Nullable com.titandev.runtime.domain.Operator operator) {
            if (operator == com.titandev.runtime.domain.Operator.KSRTC) {
                return "KSRTC";
            }
            if (operator == com.titandev.runtime.domain.Operator.PRIVATE) {
                return "Private";
            }
            if (operator == com.titandev.runtime.domain.Operator.OTHER) {
                return "Other";
            }
            return "";
        }
    }
}
