package com.titandev.runtime.ui.routes;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.recyclerview.widget.RecyclerView;

import com.titandev.runtime.R;
import com.titandev.runtime.data.local.entity.RouteEntity;
import com.titandev.runtime.databinding.ItemRoutesTabCardBinding;
import com.titandev.runtime.ui.RunTimeTypography;

import java.util.ArrayList;
import java.util.List;

/**
 * Routes-tab card adapter for UI-07. Read-only projection of saved routes plus the inline
 * actions menu; Home keeps using the separate {@code ui.home.RouteAdapter}.
 */
public class RoutesCardAdapter extends RecyclerView.Adapter<RoutesCardAdapter.ViewHolder> {

    public interface Listener {
        void onOpenRoute(@NonNull RouteEntity route);

        void onViewBuses(@NonNull RouteEntity route);

        void onManageBuses(@NonNull RouteEntity route);

        void onEditRoute(@NonNull RouteEntity route);

        void onDeleteRoute(@NonNull RouteEntity route);
    }

    public static final class Item {
        @NonNull public final RouteEntity route;
        @NonNull public final String title;
        @NonNull public final String meta;
        @NonNull public final String evidence;
        public final int linkedBusCount;
        public final boolean inUse;
        public final boolean hasHistory;

        public Item(@NonNull RouteEntity route,
                    @NonNull String title,
                    @NonNull String meta,
                    @NonNull String evidence,
                    int linkedBusCount,
                    boolean inUse,
                    boolean hasHistory) {
            this.route = route;
            this.title = title;
            this.meta = meta;
            this.evidence = evidence;
            this.linkedBusCount = linkedBusCount;
            this.inUse = inUse;
            this.hasHistory = hasHistory;
        }
    }

    private final List<Item> items = new ArrayList<>();
    private final Listener listener;
    @Nullable
    private String openMenuRouteId;

    public RoutesCardAdapter(@NonNull Listener listener) {
        this.listener = listener;
    }

    public void submitItems(@NonNull List<Item> newItems) {
        items.clear();
        items.addAll(newItems);
        if (openMenuRouteId != null) {
            boolean stillPresent = false;
            for (Item item : items) {
                if (openMenuRouteId.equals(item.route.routeId)) {
                    stillPresent = true;
                    break;
                }
            }
            if (!stillPresent) {
                openMenuRouteId = null;
            }
        }
        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        return new ViewHolder(ItemRoutesTabCardBinding.inflate(
                LayoutInflater.from(parent.getContext()), parent, false));
    }

    @Override
    public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
        holder.bind(items.get(position));
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    final class ViewHolder extends RecyclerView.ViewHolder {
        private final ItemRoutesTabCardBinding binding;

        ViewHolder(ItemRoutesTabCardBinding binding) {
            super(binding.getRoot());
            this.binding = binding;
            RunTimeTypography.apply(binding.tvRouteCardTitle,
                    R.font.dm_sans_medium, 15f, 20f, 0f, false);
            RunTimeTypography.apply(binding.tvRouteCardMeta,
                    R.font.ibm_plex_sans_regular, 13f, 18f, 0f, true);
            RunTimeTypography.apply(binding.tvRouteCardEvidence,
                    R.font.dm_sans_regular, 13f, 18f, 0f, false);
            RunTimeTypography.apply(binding.btnViewBuses,
                    R.font.dm_sans_medium, 12f, 16f, 0f, false);
            RunTimeTypography.apply(binding.btnMenuTimeline,
                    R.font.dm_sans_medium, 12f, 16f, 0f, false);
            RunTimeTypography.apply(binding.btnMenuManageBuses,
                    R.font.dm_sans_medium, 12f, 16f, 0f, false);
            RunTimeTypography.apply(binding.btnMenuEdit,
                    R.font.dm_sans_medium, 12f, 16f, 0f, false);
            RunTimeTypography.apply(binding.btnMenuDelete,
                    R.font.dm_sans_medium, 12f, 16f, 0f, false);
            RunTimeTypography.apply(binding.tvMenuDeleteReason,
                    R.font.dm_sans_regular, 13f, 18f, 0f, false);
        }

        void bind(@NonNull Item item) {
            Context context = binding.getRoot().getContext();
            binding.tvRouteCardTitle.setText(item.title);
            binding.tvRouteCardMeta.setText(item.meta);
            binding.tvRouteCardEvidence.setText(item.evidence);

            binding.routeMainArea.setOnClickListener(v -> listener.onOpenRoute(item.route));

            if (item.linkedBusCount > 0) {
                binding.btnViewBuses.setVisibility(View.VISIBLE);
                binding.btnViewBuses.setOnClickListener(v -> listener.onViewBuses(item.route));
            } else {
                binding.btnViewBuses.setVisibility(View.GONE);
                binding.btnViewBuses.setOnClickListener(null);
            }

            boolean menuOpen = item.route.routeId != null
                    && item.route.routeId.equals(openMenuRouteId);
            binding.routeMenuCard.setVisibility(menuOpen ? View.VISIBLE : View.GONE);
            binding.btnRouteMenu.setOnClickListener(v -> {
                String routeId = item.route.routeId;
                if (routeId == null) {
                    return;
                }
                openMenuRouteId = routeId.equals(openMenuRouteId) ? null : routeId;
                notifyDataSetChanged();
            });

            binding.btnMenuTimeline.setOnClickListener(v -> {
                closeMenu();
                listener.onOpenRoute(item.route);
            });
            binding.btnMenuManageBuses.setOnClickListener(v -> {
                closeMenu();
                listener.onManageBuses(item.route);
            });
            binding.btnMenuEdit.setOnClickListener(v -> {
                closeMenu();
                listener.onEditRoute(item.route);
            });

            boolean deleteDisabled = item.inUse || item.hasHistory;
            binding.btnMenuDelete.setVisibility(deleteDisabled ? View.GONE : View.VISIBLE);
            binding.menuDeleteDisabled.setVisibility(deleteDisabled ? View.VISIBLE : View.GONE);
            if (deleteDisabled) {
                binding.tvMenuDeleteReason.setText(item.inUse
                        ? R.string.routes_delete_reason_in_use
                        : R.string.routes_delete_reason_history);
                binding.btnMenuDelete.setOnClickListener(null);
            } else {
                binding.btnMenuDelete.setOnClickListener(v -> {
                    closeMenu();
                    listener.onDeleteRoute(item.route);
                });
            }
        }

        private void closeMenu() {
            if (openMenuRouteId != null) {
                openMenuRouteId = null;
                notifyDataSetChanged();
            }
        }
    }
}
