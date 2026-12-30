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
import com.titandev.runtime.data.seed.SavedRouteSeed;
import com.titandev.runtime.databinding.ItemSavedRouteCatalogueBinding;
import com.titandev.runtime.ui.RunTimeTypography;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Catalogue list for the real packaged opt-in offline saved routes. Search matches route title
 * or route name; selecting a row loads the corridor into the editor.
 */
final class SavedRouteCatalogueAdapter
        extends RecyclerView.Adapter<SavedRouteCatalogueAdapter.ViewHolder> {

    interface Listener {
        void onLoadRoute(@NonNull SavedRouteSeed.Route route);

        void onEditRoute(@NonNull SavedRouteSeed.Route route);
    }

    private final List<SavedRouteSeed.Route> allRoutes = new ArrayList<>();
    private final List<SavedRouteSeed.Route> visibleRoutes = new ArrayList<>();
    private final Listener listener;
    private String query = "";
    @Nullable
    private String loadedRouteId;

    SavedRouteCatalogueAdapter(@NonNull Listener listener) {
        this.listener = listener;
    }

    void submitRoutes(@NonNull List<SavedRouteSeed.Route> routes) {
        allRoutes.clear();
        for (SavedRouteSeed.Route route : routes) {
            if (route != null) {
                allRoutes.add(route);
            }
        }
        applyFilter();
    }

    void setQuery(@Nullable String newQuery) {
        String normalized = newQuery == null ? "" : newQuery.trim().toLowerCase(Locale.ROOT);
        if (normalized.equals(query)) {
            return;
        }
        query = normalized;
        applyFilter();
    }

    void setLoadedRouteId(@Nullable String routeId) {
        if (routeId == null ? loadedRouteId == null : routeId.equals(loadedRouteId)) {
            return;
        }
        loadedRouteId = routeId;
        notifyDataSetChanged();
    }

    @Nullable
    String getLoadedRouteId() {
        return loadedRouteId;
    }

    boolean hasRoutes() {
        return !allRoutes.isEmpty();
    }

    boolean hasVisibleRoutes() {
        return !visibleRoutes.isEmpty();
    }

    private void applyFilter() {
        visibleRoutes.clear();
        for (SavedRouteSeed.Route route : allRoutes) {
            String title = routeTitle(route);
            String name = route.name == null ? "" : route.name;
            if (query.isEmpty()
                    || title.toLowerCase(Locale.ROOT).contains(query)
                    || name.toLowerCase(Locale.ROOT).contains(query)) {
                visibleRoutes.add(route);
            }
        }
        notifyDataSetChanged();
    }

    @NonNull
    static String routeTitle(@NonNull SavedRouteSeed.Route route) {
        if (route.stops != null && !route.stops.isEmpty()) {
            SavedRouteSeed.Stop first = route.stops.get(0);
            SavedRouteSeed.Stop last = route.stops.get(route.stops.size() - 1);
            if (first != null && last != null
                    && first.name != null && !first.name.trim().isEmpty()
                    && last.name != null && !last.name.trim().isEmpty()) {
                return first.name.trim() + " \u2192 " + last.name.trim();
            }
        }
        if (route.name != null && !route.name.trim().isEmpty()) {
            return route.name.trim();
        }
        return route.routeId == null ? "" : route.routeId;
    }

    @NonNull
    @Override
    public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        return new ViewHolder(ItemSavedRouteCatalogueBinding.inflate(
                LayoutInflater.from(parent.getContext()), parent, false));
    }

    @Override
    public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
        holder.bind(visibleRoutes.get(position));
    }

    @Override
    public int getItemCount() {
        return visibleRoutes.size();
    }

    final class ViewHolder extends RecyclerView.ViewHolder {
        private final ItemSavedRouteCatalogueBinding binding;

        ViewHolder(ItemSavedRouteCatalogueBinding binding) {
            super(binding.getRoot());
            this.binding = binding;
            RunTimeTypography.apply(binding.tvCatalogueTitle,
                    R.font.dm_sans_medium, 13f, 18f, 0f, false);
            RunTimeTypography.apply(binding.tvCatalogueMeta,
                    R.font.ibm_plex_sans_regular, 12f, 16f, 0f, true);
            RunTimeTypography.apply(binding.btnCatalogueLoad,
                    R.font.dm_sans_medium, 12f, 16f, 0f, false);
        }

        void bind(@NonNull SavedRouteSeed.Route route) {
            Context context = binding.getRoot().getContext();
            String title = routeTitle(route);
            binding.tvCatalogueTitle.setText(title);

            int stopCount = route.stops == null ? 0 : route.stops.size();
            if (route.totalDistanceKm != null
                    && Double.isFinite(route.totalDistanceKm)
                    && route.totalDistanceKm > 0.0) {
                binding.tvCatalogueMeta.setText(context.getString(
                        R.string.add_corridor_catalogue_row_meta,
                        stopCount,
                        context.getString(
                                R.string.routes_card_distance_format, route.totalDistanceKm)));
            } else {
                binding.tvCatalogueMeta.setText(context.getString(
                        R.string.add_corridor_catalogue_row_meta_no_distance, stopCount));
            }

            boolean loaded = route.routeId != null && route.routeId.equals(loadedRouteId);
            binding.btnCatalogueLoad.setText(loaded
                    ? R.string.add_corridor_catalogue_loaded
                    : R.string.add_corridor_catalogue_load);
            binding.btnCatalogueLoad.setBackgroundResource(loaded
                    ? R.drawable.bg_routes_primary_container_button
                    : R.drawable.bg_routes_control);
            binding.btnCatalogueLoad.setTextColor(ContextCompat.getColor(
                    context,
                    loaded ? R.color.rt_on_primary_container : R.color.rt_primary));
            binding.btnCatalogueLoad.setOnClickListener(v -> listener.onLoadRoute(route));

            binding.btnCatalogueEdit.setContentDescription(context.getString(
                    R.string.add_corridor_catalogue_edit_cd, title));
            binding.btnCatalogueEdit.setOnClickListener(v -> listener.onEditRoute(route));
        }
    }
}
