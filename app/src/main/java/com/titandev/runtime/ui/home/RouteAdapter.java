package com.titandev.runtime.ui.home;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.recyclerview.widget.RecyclerView;

import com.titandev.runtime.R;
import com.titandev.runtime.data.local.entity.RouteEntity;
import com.titandev.runtime.data.local.entity.RouteStopEntity;
import com.titandev.runtime.data.local.entity.StopEntity;
import com.titandev.runtime.databinding.ItemRouteCardBinding;
import com.titandev.runtime.domain.EtaPredictionEngine;
import com.titandev.runtime.domain.ServiceClass;
import com.titandev.runtime.domain.ServiceClassProfile;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;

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

    public interface OnRouteBusesClickListener {
        void onRouteBusesClick(@NonNull RouteEntity route);
    }

    @Nullable
    private OnRouteEditClickListener editListener;
    @Nullable
    private OnRouteBusesClickListener busesListener;

    public void setOnRouteEditClickListener(@Nullable OnRouteEditClickListener listener) {
        this.editListener = listener;
    }

    public void setOnRouteBusesClickListener(@Nullable OnRouteBusesClickListener listener) {
        this.busesListener = listener;
    }

    private final List<RouteEntity> routes = new ArrayList<>();
    private Map<String, StopEntity> stopMap = Collections.emptyMap();
    private Map<String, String> busLabelsByRoute = Collections.emptyMap();
    private Map<String, ServiceClass> serviceClassByRoute = Collections.emptyMap();
    private Set<String> mixedServiceClassRoutes = Collections.emptySet();
    private Map<String, List<RouteStopEntity>> routeStopsByRoute = Collections.emptyMap();
    private Map<String, String> scheduleSummaryByRoute = Collections.emptyMap();
    private final OnRouteClickListener listener;

    public RouteAdapter(@NonNull OnRouteClickListener listener) {
        this.listener = listener;
    }

    public void submitData(@NonNull List<RouteEntity> newRoutes, @NonNull Map<String, StopEntity> newStopMap) {
        submitData(newRoutes, newStopMap, Collections.emptyMap(), Collections.emptyMap(),
                Collections.emptySet(), Collections.emptyMap());
    }

    public void submitData(@NonNull List<RouteEntity> newRoutes,
                           @NonNull Map<String, StopEntity> newStopMap,
                           @NonNull Map<String, String> newBusLabelsByRoute) {
        submitData(newRoutes, newStopMap, newBusLabelsByRoute, Collections.emptyMap(),
                Collections.emptySet(), Collections.emptyMap());
    }

    public void submitData(@NonNull List<RouteEntity> newRoutes,
                           @NonNull Map<String, StopEntity> newStopMap,
                           @NonNull Map<String, String> newBusLabelsByRoute,
                           @NonNull Map<String, ServiceClass> newServiceClassByRoute,
                           @NonNull Set<String> newMixedServiceClassRoutes,
                           @NonNull Map<String, List<RouteStopEntity>> newRouteStopsByRoute) {
        submitData(newRoutes, newStopMap, newBusLabelsByRoute, newServiceClassByRoute,
                newMixedServiceClassRoutes, newRouteStopsByRoute, Collections.emptyMap());
    }

    public void submitData(@NonNull List<RouteEntity> newRoutes,
                           @NonNull Map<String, StopEntity> newStopMap,
                           @NonNull Map<String, String> newBusLabelsByRoute,
                           @NonNull Map<String, ServiceClass> newServiceClassByRoute,
                           @NonNull Set<String> newMixedServiceClassRoutes,
                           @NonNull Map<String, List<RouteStopEntity>> newRouteStopsByRoute,
                           @NonNull Map<String, String> newScheduleSummaryByRoute) {
        routes.clear();
        routes.addAll(newRoutes);
        stopMap = newStopMap;
        busLabelsByRoute = newBusLabelsByRoute;
        serviceClassByRoute = newServiceClassByRoute;
        mixedServiceClassRoutes = newMixedServiceClassRoutes;
        routeStopsByRoute = newRouteStopsByRoute;
        scheduleSummaryByRoute = newScheduleSummaryByRoute;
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

            binding.tvRouteMeta.setText(buildRouteMeta(route));

            String busLabel = busLabelsByRoute.get(route.routeId);
            if (busLabel != null && !busLabel.trim().isEmpty()) {
                binding.tvRouteBus.setVisibility(View.VISIBLE);
                binding.tvRouteBus.setText(binding.getRoot().getContext().getString(
                        R.string.history_bus_format, busLabel.trim()));
            } else {
                binding.tvRouteBus.setVisibility(View.GONE);
            }

            String scheduleSummary = scheduleSummaryByRoute.get(route.routeId);
            if (scheduleSummary != null && !scheduleSummary.trim().isEmpty()) {
                binding.tvRouteSchedule.setVisibility(View.VISIBLE);
                binding.tvRouteSchedule.setText(scheduleSummary.trim());
            } else {
                binding.tvRouteSchedule.setVisibility(View.GONE);
            }

            if (busesListener != null) {
                binding.btnManageBuses.setVisibility(View.VISIBLE);
                binding.btnManageBuses.setOnClickListener(v -> busesListener.onRouteBusesClick(route));
            } else {
                binding.btnManageBuses.setVisibility(View.GONE);
                binding.btnManageBuses.setOnClickListener(null);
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

        /**
         * Shows a service-class estimate only when exactly one attached bus class is known and
         * the ordered stop baseline offsets are usable. The raw OSRM driving duration is never
         * displayed as a bus journey time.
         */
        private String buildRouteMeta(@NonNull RouteEntity route) {
            android.content.Context ctx = binding.getRoot().getContext();
            if (mixedServiceClassRoutes.contains(route.routeId)) {
                return ctx.getString(
                        R.string.home_route_meta_multiple_service_classes,
                        route.totalDistanceKm);
            }
            ServiceClass serviceClass = serviceClassByRoute.get(route.routeId);
            if (serviceClass == null) {
                return ctx.getString(
                        R.string.home_route_meta_no_service_class,
                        route.totalDistanceKm);
            }
            List<RouteStopEntity> routeStops = routeStopsByRoute.get(route.routeId);
            List<EtaPredictionEngine.RouteStopInput> inputs =
                    buildBaselineInputs(routeStops, serviceClass);
            long durationSec = inputs != null
                    ? EtaPredictionEngine.estimateTotalBaselineDurationSec(serviceClass, inputs)
                    : 0L;
            if (durationSec <= 0L) {
                return ctx.getString(R.string.home_route_meta_distance_only, route.totalDistanceKm);
            }
            long minutes = Math.max(1L, Math.round(durationSec / 60.0));
            return ctx.getString(
                    R.string.home_route_meta_format,
                    route.totalDistanceKm,
                    minutes,
                    ServiceClassProfile.of(serviceClass).getDisplayLabel());
        }

        private List<EtaPredictionEngine.RouteStopInput> buildBaselineInputs(
                List<RouteStopEntity> routeStops,
                ServiceClass serviceClass) {
            if (routeStops == null || routeStops.size() < 2) {
                return null;
            }
            ServiceClassProfile profile = ServiceClassProfile.of(serviceClass);
            List<EtaPredictionEngine.RouteStopInput> inputs =
                    new ArrayList<>(routeStops.size());
            long previousOffsetSec = -1L;
            double previousDistanceKm = -1.0;
            for (RouteStopEntity routeStop : routeStops) {
                if (routeStop == null) {
                    return null;
                }
                StopEntity stop = stopMap.get(routeStop.stopId);
                if (stop == null) {
                    return null;
                }
                long offsetSec = routeStop.mapBaselineOffsetSec;
                double distanceKm = routeStop.distanceFromOriginKm;
                if (offsetSec < 0L || offsetSec < previousOffsetSec
                        || !Double.isFinite(distanceKm) || distanceKm < 0.0
                        || distanceKm < previousDistanceKm) {
                    return null;
                }
                previousOffsetSec = offsetSec;
                previousDistanceKm = distanceKm;
                int dwellSec = profile.expectedDwellSec(
                        stop.stopType, stop.isFareStage, stop.defaultDwellSec);
                inputs.add(new EtaPredictionEngine.RouteStopInput(
                        stop.stopId,
                        stop.stopType,
                        stop.isFareStage,
                        dwellSec,
                        offsetSec));
            }
            if (previousOffsetSec <= 0L) {
                return null;
            }
            return inputs;
        }
    }
}
