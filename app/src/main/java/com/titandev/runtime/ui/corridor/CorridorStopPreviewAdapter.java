package com.titandev.runtime.ui.corridor;

import android.content.Context;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.recyclerview.widget.RecyclerView;

import com.titandev.runtime.R;
import com.titandev.runtime.data.map.CorridorStop;
import com.titandev.runtime.databinding.ItemCorridorStopPreviewBinding;
import com.titandev.runtime.domain.LatLngPoint;
import com.titandev.runtime.domain.RouteStopOrder;
import com.titandev.runtime.domain.StopCodeRules;
import com.titandev.runtime.domain.StopType;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * Preview adapter for ordered {@link CorridorStop} items.
 *
 * <p>All stops can be edited (name, type, code and real selected location), removed, and
 * reordered through a drag handle or the non-drag Up/Down controls. After structural changes,
 * {@link #recalculateStops(List, double, long)} rebuilds sequence order, projected distance,
 * baseline offsets, coordinate flags and stop-code rules using the existing domain model.
 * {@link StopType#PASSING_STOP} strictly keeps {@code stopCode = null} and hides the code input.</p>
 */
public class CorridorStopPreviewAdapter extends RecyclerView.Adapter<CorridorStopPreviewAdapter.StopViewHolder> {

    public interface OnStopActionListener {
        void onEditStop(int position);

        void onDeleteStop(int position);

        void onMoveStop(int fromPosition, int toPosition);

        void onStartDrag(@NonNull RecyclerView.ViewHolder holder);
    }

    public static final class EditableStop {
        @NonNull
        public final CorridorStop stop;
        @Nullable
        public String editedStopCode;

        public EditableStop(@NonNull CorridorStop stop) {
            this.stop = stop;
            this.editedStopCode = StopCodeRules.normalizeCode(stop.stopCode, stop.stopType);
        }
    }

    private final List<EditableStop> items = new ArrayList<>();
    @Nullable
    private OnStopActionListener actionListener;

    public void setOnStopActionListener(@Nullable OnStopActionListener listener) {
        this.actionListener = listener;
        notifyDataSetChanged();
    }

    public void submitStops(@NonNull List<CorridorStop> stops) {
        items.clear();
        for (CorridorStop stop : stops) {
            items.add(new EditableStop(stop));
        }
        notifyDataSetChanged();
    }

    public void insertStop(int position, @NonNull CorridorStop stop) {
        int safePosition = Math.max(0, Math.min(position, items.size()));
        items.add(safePosition, new EditableStop(stop));
        notifyItemInserted(safePosition);
    }

    public void updateStop(int position, @NonNull CorridorStop stop) {
        if (position < 0 || position >= items.size()) {
            return;
        }
        items.set(position, new EditableStop(stop));
        notifyItemChanged(position);
    }

    public void removeStop(int position) {
        if (position < 0 || position >= items.size()) {
            return;
        }
        items.remove(position);
        notifyItemRemoved(position);
        if (position < items.size()) {
            notifyItemRangeChanged(position, items.size() - position);
        }
    }

    public void moveStop(int fromPosition, int toPosition) {
        if (fromPosition < 0 || fromPosition >= items.size()
                || toPosition < 0 || toPosition >= items.size()
                || fromPosition == toPosition) {
            return;
        }
        Collections.swap(items, fromPosition, toPosition);
        notifyItemMoved(fromPosition, toPosition);
        notifyItemChanged(fromPosition);
        notifyItemChanged(toPosition);
    }

    /**
     * Recomputes sequence, projection/distance and baseline offsets for every listed stop after
     * add, edit, delete or reorder while preserving inline-edited stop codes and unresolved
     * coordinate flags.
     */
    public void recalculateStops(
            @Nullable List<LatLngPoint> polyline,
            double totalDistanceKm,
            long baselineDurationSec) {
        List<CorridorStop> effective = getEffectiveStops();
        List<CorridorStop> recalculated = RouteStopOrder.recalculate(
                effective, polyline, totalDistanceKm, baselineDurationSec);
        items.clear();
        for (CorridorStop stop : recalculated) {
            items.add(new EditableStop(stop));
        }
        notifyDataSetChanged();
    }

    @NonNull
    public List<EditableStop> getItems() {
        return items;
    }

    /**
     * Returns stops with inline-edited codes applied and normalized for persistence.
     */
    @NonNull
    public List<CorridorStop> getEffectiveStops() {
        List<CorridorStop> effective = new ArrayList<>(items.size());
        for (EditableStop item : items) {
            effective.add(toEffectiveStop(item));
        }
        return effective;
    }

    @NonNull
    private static CorridorStop toEffectiveStop(@NonNull EditableStop item) {
        CorridorStop stop = item.stop;
        String normalizedCode = StopCodeRules.normalizeCode(item.editedStopCode, stop.stopType);
        if (equalsNullable(normalizedCode, stop.stopCode)) {
            return stop;
        }
        return new CorridorStop(
                stop.stopId,
                stop.stopName,
                normalizedCode,
                stop.stopType,
                stop.isFareStage,
                stop.latitude,
                stop.longitude,
                stop.sequenceOrder,
                stop.distanceFromOriginKm,
                stop.mapBaselineOffsetSec,
                stop.source,
                stop.hasCoordinates,
                stop.coordinateStatus);
    }

    private static boolean equalsNullable(@Nullable String first, @Nullable String second) {
        return first == null ? second == null : first.equals(second);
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
        holder.bind(items.get(position), position, items.size(), actionListener);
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

        void bind(@NonNull EditableStop item, int position, int itemCount,
                  @Nullable OnStopActionListener listener) {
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

            if (listener != null) {
                binding.btnEditStop.setVisibility(View.VISIBLE);
                binding.btnEditStop.setOnClickListener(v -> {
                    int adapterPosition = getBindingAdapterPosition();
                    if (adapterPosition != RecyclerView.NO_POSITION) {
                        listener.onEditStop(adapterPosition);
                    }
                });
                binding.btnDeleteStop.setVisibility(View.VISIBLE);
                binding.btnDeleteStop.setOnClickListener(v -> {
                    int adapterPosition = getBindingAdapterPosition();
                    if (adapterPosition != RecyclerView.NO_POSITION) {
                        listener.onDeleteStop(adapterPosition);
                    }
                });
                binding.btnMoveUpStop.setVisibility(position > 0 ? View.VISIBLE : View.INVISIBLE);
                binding.btnMoveUpStop.setOnClickListener(v -> {
                    int adapterPosition = getBindingAdapterPosition();
                    if (adapterPosition != RecyclerView.NO_POSITION && adapterPosition > 0) {
                        listener.onMoveStop(adapterPosition, adapterPosition - 1);
                    }
                });
                boolean canMoveDown = position < itemCount - 1;
                binding.btnMoveDownStop.setVisibility(canMoveDown ? View.VISIBLE : View.INVISIBLE);
                binding.btnMoveDownStop.setOnClickListener(v -> {
                    int adapterPosition = getBindingAdapterPosition();
                    if (adapterPosition != RecyclerView.NO_POSITION
                            && adapterPosition < itemCount - 1) {
                        listener.onMoveStop(adapterPosition, adapterPosition + 1);
                    }
                });
                binding.ivDragHandle.setOnTouchListener((view, event) -> {
                    if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
                        listener.onStartDrag(StopViewHolder.this);
                        return true;
                    }
                    return false;
                });
            } else {
                binding.btnEditStop.setVisibility(View.GONE);
                binding.btnEditStop.setOnClickListener(null);
                binding.btnDeleteStop.setVisibility(View.GONE);
                binding.btnDeleteStop.setOnClickListener(null);
                binding.btnMoveUpStop.setVisibility(View.GONE);
                binding.btnMoveUpStop.setOnClickListener(null);
                binding.btnMoveDownStop.setVisibility(View.GONE);
                binding.btnMoveDownStop.setOnClickListener(null);
                binding.ivDragHandle.setOnTouchListener(null);
            }

            if (StopCodeRules.canHaveCode(stop.stopType)) {
                binding.tilStopCode.setVisibility(View.VISIBLE);
                binding.etStopCode.setEnabled(true);
                binding.etStopCode.setText(item.editedStopCode != null ? item.editedStopCode : "");
                activeWatcher = new TextWatcher() {
                    @Override
                    public void beforeTextChanged(CharSequence s, int start, int count, int after) {
                    }

                    @Override
                    public void onTextChanged(CharSequence s, int start, int before, int count) {
                    }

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
            if ("manual_place_projected".equals(stop.coordinateStatus)) {
                return context.getString(R.string.corridor_stop_location_selected);
            }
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
