package com.titandev.runtime.ui.home;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.recyclerview.widget.RecyclerView;

import com.titandev.runtime.R;
import com.titandev.runtime.data.local.entity.RouteEntity;
import com.titandev.runtime.data.local.entity.StopEntity;
import com.titandev.runtime.databinding.ItemRouteCardBinding;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * RecyclerView adapter for saved {@link RouteEntity} corridors in {@link HomeFragment}.
 */
public class RouteAdapter extends RecyclerView.Adapter<RouteAdapter.RouteViewHolder> {

    public interface OnRouteClickListener {
        void onRouteClick(@NonNull RouteEntity route);
    }

    public interface OnRouteEditClickListener {
        void onRouteEditClick(@NonNull RouteEntity route);
    }

    @Nullable
    private OnRouteEditClickListener editListener;

    public void setOnRouteEditClickListener(@Nullable OnRouteEditClickListener listener) {
        this.editListener = listener;
    }

    private final List<RouteEntity> routes = new ArrayList<>();
    private Map<String, StopEntity> stopMap = Collections.emptyMap();
    private Map<String, String> busLabelsByRoute = Collections.emptyMap();
    private final OnRouteClickListener listener;

    public RouteAdapter(@NonNull OnRouteClickListener listener) {
        this.listener = listener;
    }

    public void submitData(@NonNull List<RouteEntity> newRoutes, @NonNull Map<String, StopEntity> newStopMap) {
        submitData(newRoutes, newStopMap, Collections.emptyMap());
    }

    public void submitData(@NonNull List<RouteEntity> newRoutes,
                           @NonNull Map<String, StopEntity> newStopMap,
                           @NonNull Map<String, String> newBusLabelsByRoute) {
        routes.clear();
        routes.addAll(newRoutes);
        stopMap = newStopMap;
        busLabelsByRoute = newBusLabelsByRoute;
        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public RouteViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        ItemRouteCardBinding binding = ItemRouteCardBinding.inflate(
                LayoutInflater.from(parent.getContext()), parent, false);
        return new RouteViewHolder(binding);
    }

    @Override
    public void onBindViewHolder(@NonNull RouteViewHolder holder, int position) {
        holder.bind(routes.get(position));
    }

    @Override
    public int getItemCount() {
        return routes.size();
    }

    final class RouteViewHolder extends RecyclerView.ViewHolder {
        private final ItemRouteCardBinding binding;

        RouteViewHolder(ItemRouteCardBinding binding) {
            super(binding.getRoot());
            this.binding = binding;
        }

        void bind(@NonNull RouteEntity route) {
            StopEntity origin = stopMap.get(route.originStopId);
            StopEntity dest = stopMap.get(route.destinationStopId);

            String originLabel = formatStopLabel(origin);
            String destLabel = formatStopLabel(dest);

            if (originLabel != null && destLabel != null) {
                binding.tvCorridorTitle.setText(originLabel + " \u2192 " + destLabel);
                binding.tvRouteName.setVisibility(View.VISIBLE);
                binding.tvRouteName.setText(route.routeName);
            } else {
                binding.tvCorridorTitle.setText(route.routeName);
                binding.tvRouteName.setVisibility(View.GONE);
            }

            long baselineMinutes = Math.max(1L, Math.round(route.mapBaselineDurationSec / 60.0));
            binding.tvRouteMeta.setText(binding.getRoot().getContext().getString(
                    R.string.home_route_meta_format,
                    route.totalDistanceKm,
                    baselineMinutes));

            String busLabel = busLabelsByRoute.get(route.routeId);
            if (busLabel != null && !busLabel.trim().isEmpty()) {
                binding.tvRouteBus.setVisibility(View.VISIBLE);
                binding.tvRouteBus.setText(binding.getRoot().getContext().getString(
                        R.string.history_bus_format, busLabel.trim()));
            } else {
                binding.tvRouteBus.setVisibility(View.GONE);
            }

            binding.getRoot().setOnClickListener(v -> listener.onRouteClick(route));
            binding.btnEditRoute.setOnClickListener(v -> {
                if (editListener != null) {
                    editListener.onRouteEditClick(route);
                }
            });
        }

        private String formatStopLabel(StopEntity stop) {
            if (stop == null) {
                return null;
            }
            if (stop.stopCode != null && !stop.stopCode.trim().isEmpty()) {
                return stop.stopCode.trim();
            }
            return stop.stopName;
        }
    }
}
