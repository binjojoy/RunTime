package com.titandev.runtime.ui.corridor;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.RecyclerView;

import com.titandev.runtime.R;
import com.titandev.runtime.data.map.CorridorStop;
import com.titandev.runtime.databinding.ItemCorridorStopPreviewBinding;
import com.titandev.runtime.domain.LatLngPoint;
import com.titandev.runtime.domain.RouteStopOrder;
import com.titandev.runtime.domain.StopCodeRules;
import com.titandev.runtime.domain.StopCoordinatePolicy;
import com.titandev.runtime.domain.StopType;
import com.titandev.runtime.ui.RunTimeTypography;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * Preview adapter for ordered {@link CorridorStop} items.
 *
 * <p>All stops can be edited, removed and reordered through the non-drag Up/Down controls and
 * the stop editor modal. After structural changes, {@link #recalculateStops(List, double, long)}
 * rebuilds sequence order, projected distance, baseline offsets, coordinate flags and stop-code
 * rules using the existing domain model. {@link StopType#PASSING_STOP} strictly keeps
 * {@code stopCode = null}.</p>
 */
public class CorridorStopPreviewAdapter extends RecyclerView.Adapter<CorridorStopPreviewAdapter.StopViewHolder> {

    public interface OnStopActionListener {
        void onEditStop(int position);

        void onMoveStop(int fromPosition, int toPosition);
    }

    public static final class EditableStop {
        @NonNull
        public final CorridorStop stop;

        public EditableStop(@NonNull CorridorStop stop) {
            this.stop = stop;
        }
    }

    private final List<EditableStop> items = new ArrayList<>();
    @Nullable
    private OnStopActionListener actionListener;
    @Nullable
    private Runnable stopsChangedListener;
    private boolean actionsEnabled = true;

    public void setOnStopActionListener(@Nullable OnStopActionListener listener) {
        this.actionListener = listener;
        notifyDataSetChanged();
    }

    /**
     * Called after every stop list mutation (load, insert, edit, remove, reorder, recalculate)
     * so the activity can retain the edited preview in its draft state.
     */
    public void setOnStopsChangedListener(@Nullable Runnable listener) {
        this.stopsChangedListener = listener;
    }

    private void notifyStopsChanged() {
        if (stopsChangedListener != null) {
            stopsChangedListener.run();
        }
    }

    public void setActionsEnabled(boolean enabled) {
        if (actionsEnabled == enabled) {
            return;
        }
        actionsEnabled = enabled;
        notifyDataSetChanged();
    }

    public void submitStops(@NonNull List<CorridorStop> stops) {
        items.clear();
        for (CorridorStop stop : stops) {
            items.add(new EditableStop(stop));
        }
        notifyDataSetChanged();
        notifyStopsChanged();
    }

    public void insertStop(int position, @NonNull CorridorStop stop) {
        int safePosition = Math.max(0, Math.min(position, items.size()));
        items.add(safePosition, new EditableStop(stop));
        notifyItemInserted(safePosition);
        notifyStopsChanged();
    }

    public void updateStop(int position, @NonNull CorridorStop stop) {
        if (position < 0 || position >= items.size()) {
            return;
        }
        items.set(position, new EditableStop(stop));
        notifyItemChanged(position);
        notifyStopsChanged();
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
        notifyStopsChanged();
    }

    public void moveStop(int fromPosition, int toPosition) {
        if (fromPosition < 0 || toPosition < 0
                || fromPosition >= items.size() || toPosition >= items.size()
                || fromPosition == toPosition) {
            return;
        }
        Collections.swap(items, fromPosition, toPosition);
        notifyItemMoved(fromPosition, toPosition);
        notifyItemChanged(fromPosition);
        notifyItemChanged(toPosition);
        notifyStopsChanged();
    }

    /**
     * Recomputes sequence, projection/distance and baseline offsets for every listed stop after
     * add, edit, delete or reorder while preserving unresolved coordinate flags and stop codes.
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
        notifyStopsChanged();
    }

    @NonNull
    public List<EditableStop> getItems() {
        return items;
    }

    /**
     * Returns stops with normalized stop codes for persistence.
     */
    @NonNull
    public List<CorridorStop> getEffectiveStops() {
        List<CorridorStop> effective = new ArrayList<>(items.size());
        for (EditableStop item : items) {
            effective.add(toEffectiveStop(item.stop));
        }
        return effective;
    }

    @NonNull
    private static CorridorStop toEffectiveStop(@NonNull CorridorStop stop) {
        String normalizedCode = StopCodeRules.normalizeCode(stop.stopCode, stop.stopType);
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
        holder.bind(items.get(position), position, items, actionsEnabled, actionListener);
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    private static final class StopStatus {
        final int textRes;
        final int iconRes;
        final boolean error;

        StopStatus(int textRes, int iconRes, boolean error) {
            this.textRes = textRes;
            this.iconRes = iconRes;
            this.error = error;
        }
    }

    static final class StopViewHolder extends RecyclerView.ViewHolder {
        private final ItemCorridorStopPreviewBinding binding;

        StopViewHolder(ItemCorridorStopPreviewBinding binding) {
            super(binding.getRoot());
            this.binding = binding;
            RunTimeTypography.apply(binding.tvStopNumber,
                    R.font.ibm_plex_sans_medium, 12f, 16f, 0f, true);
            RunTimeTypography.apply(binding.tvStopName,
                    R.font.dm_sans_medium, 15f, 20f, 0f, false);
            RunTimeTypography.apply(binding.tvStopMeta,
                    R.font.dm_sans_regular, 13f, 18f, 0f, false);
            RunTimeTypography.apply(binding.tvStopStatus,
                    R.font.dm_sans_regular, 12f, 16f, 0f, false);
        }

        void bind(@NonNull EditableStop item,
                  int position,
                  @NonNull List<EditableStop> allItems,
                  boolean actionsEnabled,
                  @Nullable OnStopActionListener listener) {
            Context context = binding.getRoot().getContext();
            CorridorStop stop = item.stop;
            binding.tvStopNumber.setText(String.format(Locale.US, "%02d", position + 1));
            binding.tvStopName.setText(stop.stopName);

            String typeLabel = formatStopType(context, stop.stopType);
            String code = StopCodeRules.normalizeCode(stop.stopCode, stop.stopType);
            if (code != null) {
                binding.tvStopMeta.setText(typeLabel + " \u00b7 " + code);
            } else {
                binding.tvStopMeta.setText(typeLabel);
            }

            StopStatus status = resolveStatus(context, stop, position, allItems);
            if (status == null) {
                binding.statusChip.setVisibility(View.GONE);
            } else {
                binding.statusChip.setVisibility(View.VISIBLE);
                binding.tvStopStatus.setText(status.textRes);
                binding.ivStopStatus.setImageResource(status.iconRes);
                int color = ContextCompat.getColor(
                        context, status.error ? R.color.rt_error_text : R.color.rt_warning);
                binding.tvStopStatus.setTextColor(color);
                binding.ivStopStatus.setImageTintList(
                        android.content.res.ColorStateList.valueOf(color));
            }

            boolean editable = actionsEnabled && listener != null;
            binding.btnEditStop.setEnabled(editable);
            binding.btnEditStop.setAlpha(editable ? 1f : 0.3f);
            binding.btnEditStop.setContentDescription(context.getString(
                    R.string.stop_edit_format, stop.stopName));
            if (editable) {
                binding.btnEditStop.setOnClickListener(v -> {
                    int adapterPosition = getBindingAdapterPosition();
                    if (adapterPosition != RecyclerView.NO_POSITION && listener != null) {
                        listener.onEditStop(adapterPosition);
                    }
                });
            } else {
                binding.btnEditStop.setOnClickListener(null);
            }

            boolean canMoveUp = editable && position > 0;
            boolean canMoveDown = editable && position < allItems.size() - 1;
            binding.btnMoveUpStop.setEnabled(canMoveUp);
            binding.btnMoveUpStop.setAlpha(canMoveUp ? 1f : 0.3f);
            binding.btnMoveUpStop.setContentDescription(context.getString(
                    R.string.stop_move_up_format, stop.stopName));
            if (canMoveUp) {
                binding.btnMoveUpStop.setOnClickListener(v -> {
                    int adapterPosition = getBindingAdapterPosition();
                    if (adapterPosition != RecyclerView.NO_POSITION
                            && adapterPosition > 0 && listener != null) {
                        listener.onMoveStop(adapterPosition, adapterPosition - 1);
                    }
                });
            } else {
                binding.btnMoveUpStop.setOnClickListener(null);
            }

            binding.btnMoveDownStop.setEnabled(canMoveDown);
            binding.btnMoveDownStop.setAlpha(canMoveDown ? 1f : 0.3f);
            binding.btnMoveDownStop.setContentDescription(context.getString(
                    R.string.stop_move_down_format, stop.stopName));
            if (canMoveDown) {
                binding.btnMoveDownStop.setOnClickListener(v -> {
                    int adapterPosition = getBindingAdapterPosition();
                    if (adapterPosition != RecyclerView.NO_POSITION
                            && adapterPosition < allItems.size() - 1 && listener != null) {
                        listener.onMoveStop(adapterPosition, adapterPosition + 1);
                    }
                });
            } else {
                binding.btnMoveDownStop.setOnClickListener(null);
            }
        }

        @Nullable
        private StopStatus resolveStatus(@NonNull Context context,
                                         @NonNull CorridorStop stop,
                                         int position,
                                         @NonNull List<EditableStop> allItems) {
            String coordinateStatus = StopCoordinatePolicy.normalizeStatus(
                    stop.hasCoordinates,
                    stop.latitude,
                    stop.longitude,
                    stop.coordinateStatus);
            StopCoordinatePolicy.Quality quality = StopCoordinatePolicy.classify(
                    stop.hasCoordinates,
                    stop.latitude,
                    stop.longitude,
                    stop.coordinateStatus);
            if (quality == StopCoordinatePolicy.Quality.UNRESOLVED) {
                if (StopCoordinatePolicy.STATUS_INVALID.equals(coordinateStatus)) {
                    return new StopStatus(
                            R.string.corridor_stop_status_invalid_coordinates,
                            R.drawable.ic_error_filled,
                            true);
                }
                return new StopStatus(
                        R.string.corridor_stop_status_not_mapped,
                        R.drawable.ic_error_filled,
                        true);
            }
            if (isDuplicateStopId(stop.stopId, allItems)) {
                return new StopStatus(
                        R.string.corridor_stop_status_duplicate,
                        R.drawable.ic_error_filled,
                        true);
            }
            if (quality == StopCoordinatePolicy.Quality.CONFLICT) {
                return new StopStatus(
                        R.string.corridor_stop_status_needs_confirmation,
                        R.drawable.ic_warning_filled,
                        false);
            }
            if (isOutOfOrder(position, allItems)) {
                return new StopStatus(
                        R.string.corridor_stop_status_out_of_order,
                        R.drawable.ic_error_filled,
                        true);
            }
            if (quality == StopCoordinatePolicy.Quality.APPROXIMATE) {
                if ("multiple_platform_candidate".equals(coordinateStatus)) {
                    return new StopStatus(
                            R.string.corridor_stop_status_ambiguous,
                            R.drawable.ic_warning_filled,
                            false);
                }
                if ("candidate_match".equals(coordinateStatus)) {
                    return new StopStatus(
                            R.string.corridor_stop_status_needs_confirmation,
                            R.drawable.ic_warning_filled,
                            false);
                }
                return new StopStatus(
                        R.string.corridor_stop_status_approximate,
                        R.drawable.ic_warning_filled,
                        false);
            }
            return null;
        }

        private static boolean isDuplicateStopId(
                @Nullable String stopId, @NonNull List<EditableStop> allItems) {
            if (stopId == null || stopId.trim().isEmpty()) {
                return false;
            }
            String trimmed = stopId.trim();
            int matches = 0;
            for (EditableStop item : allItems) {
                if (item.stop.stopId != null && trimmed.equals(item.stop.stopId.trim())) {
                    matches++;
                    if (matches > 1) {
                        return true;
                    }
                }
            }
            return false;
        }

        private static boolean isOutOfOrder(int position, @NonNull List<EditableStop> allItems) {
            CorridorStop current = allItems.get(position).stop;
            if (!hasUsablePin(current) || !Double.isFinite(current.distanceFromOriginKm)) {
                return false;
            }
            if (position > 0) {
                CorridorStop previous = allItems.get(position - 1).stop;
                if (hasUsablePin(previous)
                        && current.distanceFromOriginKm + 0.01 < previous.distanceFromOriginKm) {
                    return true;
                }
            }
            if (position + 1 < allItems.size()) {
                CorridorStop next = allItems.get(position + 1).stop;
                if (hasUsablePin(next)
                        && next.distanceFromOriginKm + 0.01 < current.distanceFromOriginKm) {
                    return true;
                }
            }
            return false;
        }

        private static boolean hasUsablePin(@NonNull CorridorStop stop) {
            return StopCoordinatePolicy.isUsableAnchor(
                    stop.hasCoordinates,
                    stop.latitude,
                    stop.longitude,
                    stop.coordinateStatus);
        }

        private static String formatStopType(@NonNull Context context, @NonNull StopType type) {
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
    }
}
