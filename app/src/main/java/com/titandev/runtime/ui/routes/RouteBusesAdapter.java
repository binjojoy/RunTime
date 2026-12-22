package com.titandev.runtime.ui.routes;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.recyclerview.widget.RecyclerView;

import com.titandev.runtime.R;
import com.titandev.runtime.data.local.entity.BusEntity;
import com.titandev.runtime.databinding.ItemRouteBusRowBinding;

import java.util.ArrayList;
import java.util.List;

/**
 * Adapter for the saved buses managed from a route. Each row can attach or detach the bus from
 * the current route without touching its other route links.
 */
public class RouteBusesAdapter extends RecyclerView.Adapter<RouteBusesAdapter.BusViewHolder> {

    public interface Listener {
        void onToggleLink(@NonNull BusEntity bus, boolean linked);

        void onEditBus(@NonNull BusEntity bus);
    }

    public static final class Item {
        public final BusEntity bus;
        public final boolean linkedToCurrentRoute;
        public final String routesLabel;
        @Nullable
        public final String scheduleSummary;

        public Item(@NonNull BusEntity bus,
                    boolean linkedToCurrentRoute,
                    @NonNull String routesLabel,
                    @Nullable String scheduleSummary) {
            this.bus = bus;
            this.linkedToCurrentRoute = linkedToCurrentRoute;
            this.routesLabel = routesLabel;
            this.scheduleSummary = scheduleSummary;
        }
    }

    private final List<Item> items = new ArrayList<>();
    private final Listener listener;

    public RouteBusesAdapter(@NonNull Listener listener) {
        this.listener = listener;
    }

    public void submitItems(@Nullable List<Item> newItems) {
        items.clear();
        if (newItems != null) {
            items.addAll(newItems);
        }
        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public BusViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        ItemRouteBusRowBinding binding = ItemRouteBusRowBinding.inflate(
                LayoutInflater.from(parent.getContext()), parent, false);
        return new BusViewHolder(binding);
    }

    @Override
    public void onBindViewHolder(@NonNull BusViewHolder holder, int position) {
        holder.bind(items.get(position));
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    final class BusViewHolder extends RecyclerView.ViewHolder {
        private final ItemRouteBusRowBinding binding;

        BusViewHolder(ItemRouteBusRowBinding binding) {
            super(binding.getRoot());
            this.binding = binding;
        }

        void bind(@NonNull Item item) {
            BusEntity bus = item.bus;
            binding.tvBusRowName.setText(RouteScheduleFormatter.busLabel(bus));
            binding.tvBusRowMeta.setText(RouteScheduleFormatter.busMeta(
                    binding.getRoot().getContext(), bus.operator, bus.serviceClass));
            binding.tvBusRowRoutes.setText(item.routesLabel);
            if (item.scheduleSummary != null && !item.scheduleSummary.trim().isEmpty()) {
                binding.tvBusRowSchedule.setVisibility(View.VISIBLE);
                binding.tvBusRowSchedule.setText(item.scheduleSummary.trim());
            } else {
                binding.tvBusRowSchedule.setVisibility(View.GONE);
                binding.tvBusRowSchedule.setText(null);
            }

            binding.btnBusRowLink.setText(item.linkedToCurrentRoute
                    ? R.string.routes_bus_detach_action
                    : R.string.routes_bus_attach_action);
            binding.btnBusRowLink.setOnClickListener(v ->
                    listener.onToggleLink(bus, !item.linkedToCurrentRoute));
            binding.btnBusRowEdit.setOnClickListener(v -> listener.onEditBus(bus));
        }
    }
}
