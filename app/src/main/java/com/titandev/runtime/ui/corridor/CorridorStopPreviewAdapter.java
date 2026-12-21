package com.titandev.runtime.ui.corridor;

import android.content.Context;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.recyclerview.widget.RecyclerView;

import com.titandev.runtime.R;
import com.titandev.runtime.data.map.CorridorStop;
import com.titandev.runtime.databinding.ItemCorridorStopPreviewBinding;
import com.titandev.runtime.domain.StopType;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Preview adapter for ordered {@link CorridorStop} items.
 * Allows editing {@code stopCode} ONLY for {@link StopType#STAND} and {@link StopType#MAJOR_HUB}.
 * {@link StopType#PASSING_STOP} strictly keeps {@code stopCode = null} and hides the code input.
 */
public class CorridorStopPreviewAdapter extends RecyclerView.Adapter<CorridorStopPreviewAdapter.StopViewHolder> {

    public interface OnManualStopEditListener {
        void onEditManualStop(int position);
    }

    public static final class EditableStop {
        @NonNull
        public final CorridorStop stop;
        @Nullable
        public String editedStopCode;

        public EditableStop(@NonNull CorridorStop stop) {
            this.stop = stop;
            this.editedStopCode = (stop.stopType == StopType.PASSING_STOP) ? null : stop.stopCode;
        }
    }

    private final List<EditableStop> items = new ArrayList<>();
    @Nullable
    private OnManualStopEditListener editListener;

    public void setOnManualStopEditListener(@Nullable OnManualStopEditListener listener) {
        this.editListener = listener;
        notifyDataSetChanged();
    }

    public void submitStops(@NonNull List<CorridorStop> stops) {
        items.clear();
        for (CorridorStop stop : stops) {
            items.add(new EditableStop(stop));
        }
        notifyDataSetChanged();
    }

    public void addManualStop(@NonNull CorridorStop stop) {
        insertManualStop(items.size(), stop);
    }

    public void insertManualStop(int position, @NonNull CorridorStop stop) {
        int safePosition = Math.max(0, Math.min(position, items.size()));
        items.add(safePosition, new EditableStop(stop));
        notifyItemInserted(safePosition);
    }

    public void updateManualStop(int position, @NonNull CorridorStop stop) {
        if (position < 0 || position >= items.size()) {
            return;
        }
        items.set(position, new EditableStop(stop));
        notifyItemChanged(position);
    }

    @NonNull
    public List<EditableStop> getItems() {
        return items;
    }

    @NonNull
    @Override
    public StopViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        ItemCorridorStopPreviewBinding binding = ItemCorridorStopPreviewBinding.inflate(
                LayoutInflater.from(parent.getContext()), parent, false);
        return new StopViewHolder(binding);
    }

    @Override
    public void onBindViewHolder(@NonNull StopViewHolder holder, int position) {
        holder.bind(items.get(position), position, editListener);
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    static final class StopViewHolder extends RecyclerView.ViewHolder {
        private final ItemCorridorStopPreviewBinding binding;
        private TextWatcher activeWatcher;

        StopViewHolder(ItemCorridorStopPreviewBinding binding) {
            super(binding.getRoot());
            this.binding = binding;
        }

        void bind(@NonNull EditableStop item, int position,
                  @Nullable OnManualStopEditListener editListener) {
            if (activeWatcher != null) {
                binding.etStopCode.removeTextChangedListener(activeWatcher);
                activeWatcher = null;
            }

            CorridorStop stop = item.stop;
            binding.tvStopName.setText((position + 1) + ". " + stop.stopName);

            String typeLabel = formatStopType(binding.getRoot().getContext(), stop.stopType);
            String qualityLabel = coordinateQualityLabel(binding.getRoot().getContext(), stop);
            if (!stop.hasCoordinates) {
                binding.tvStopMeta.setText(binding.getRoot().getContext().getString(
                        R.string.corridor_stop_meta_unmapped, typeLabel));
            } else if (qualityLabel != null) {
                binding.tvStopMeta.setText(String.format(
                        Locale.US, "%s • %s • %.1f km",
                        typeLabel, qualityLabel, stop.distanceFromOriginKm));
            } else {
                binding.tvStopMeta.setText(String.format(
                        Locale.US, "%s • %.1f km", typeLabel, stop.distanceFromOriginKm));
            }

            boolean isManual = "manual".equals(stop.source);
            if (isManual && editListener != null) {
                binding.btnEditStop.setVisibility(View.VISIBLE);
                binding.btnEditStop.setOnClickListener(v -> {
                    int adapterPosition = getBindingAdapterPosition();
                    if (adapterPosition != RecyclerView.NO_POSITION) {
                        editListener.onEditManualStop(adapterPosition);
                    }
                });
            } else {
                binding.btnEditStop.setVisibility(View.GONE);
                binding.btnEditStop.setOnClickListener(null);
            }

            boolean canHaveCode = stop.stopType == StopType.STAND || stop.stopType == StopType.MAJOR_HUB;
            if (canHaveCode) {
                binding.tilStopCode.setVisibility(View.VISIBLE);
                binding.etStopCode.setEnabled(true);
                binding.etStopCode.setText(item.editedStopCode != null ? item.editedStopCode : "");
                activeWatcher = new TextWatcher() {
                    @Override
                    public void beforeTextChanged(CharSequence s, int start, int count, int after) {}

                    @Override
                    public void onTextChanged(CharSequence s, int start, int before, int count) {}

                    @Override
                    public void afterTextChanged(Editable s) {
                        String trimmed = s != null ? s.toString().trim() : "";
                        item.editedStopCode = trimmed.isEmpty() ? null : trimmed;
                    }
                };
                binding.etStopCode.addTextChangedListener(activeWatcher);
            } else {
                item.editedStopCode = null;
                binding.etStopCode.setText("");
                binding.etStopCode.setEnabled(false);
                binding.tilStopCode.setVisibility(View.GONE);
            }
        }

        private String formatStopType(@NonNull Context context, @NonNull StopType type) {
            switch (type) {
                case STAND:
                    return context.getString(R.string.stop_type_stand);
                case MAJOR_HUB:
                    return context.getString(R.string.stop_type_major_hub);
                case PASSING_STOP:
                default:
                    return context.getString(R.string.stop_type_passing_stop);
            }
        }

        @Nullable
        private String coordinateQualityLabel(
                @NonNull Context context,
                @NonNull CorridorStop stop) {
            if ("location_conflict".equals(stop.coordinateStatus)
                    || "route_geometry_conflict".equals(stop.coordinateStatus)) {
                return context.getString(R.string.saved_route_stop_confirmation_needed);
            }
            if ("candidate_match".equals(stop.coordinateStatus)
                    || "multiple_platform_candidate".equals(stop.coordinateStatus)) {
                return context.getString(R.string.corridor_stop_location_candidate);
            }
            if ("gtfs_map_anchor".equals(stop.coordinateStatus)
                    || stop.coordinateStatus.startsWith("approximate_")) {
                return context.getString(R.string.corridor_stop_location_approximate);
            }
            return null;
        }
    }
}
