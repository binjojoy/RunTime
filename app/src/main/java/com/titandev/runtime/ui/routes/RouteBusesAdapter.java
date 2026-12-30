package com.titandev.runtime.ui.routes;

import android.view.LayoutInflater;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.recyclerview.widget.RecyclerView;

import com.titandev.runtime.data.local.entity.BusEntity;
import com.titandev.runtime.databinding.ItemRouteBusAttachedBinding;
import com.titandev.runtime.databinding.ItemRouteBusUnattachedBinding;
import com.titandev.runtime.ui.bus.BusFormHelper;

import java.util.ArrayList;
import java.util.List;

/**
 * Adapter for the UI-09 Buses manage sheet. One instance renders attached bus cards (Edit and
 * Detach) and another renders unattached saved buses (Attach); copy comes from the shared
 * {@link BusFormHelper}.
 */
public class RouteBusesAdapter extends RecyclerView.Adapter<RecyclerView.ViewHolder> {

    public interface Listener {
        void onEditBus(@NonNull BusEntity bus);

        void onDetachBus(@NonNull BusEntity bus);

        void onAttachBus(@NonNull BusEntity bus);
    }

    private final boolean attached;
    private final Listener listener;
    private final List<BusEntity> items = new ArrayList<>();

    public RouteBusesAdapter(boolean attached, @NonNull Listener listener) {
        this.attached = attached;
        this.listener = listener;
    }

    public void submitItems(@Nullable List<BusEntity> newItems) {
        items.clear();
        if (newItems != null) {
            items.addAll(newItems);
        }
        notifyDataSetChanged();
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    @NonNull
    @Override
    public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        LayoutInflater inflater = LayoutInflater.from(parent.getContext());
        if (attached) {
            return new AttachedViewHolder(ItemRouteBusAttachedBinding.inflate(
                    inflater, parent, false));
        }
        return new UnattachedViewHolder(ItemRouteBusUnattachedBinding.inflate(
                inflater, parent, false));
    }

    @Override
    public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) {
        BusEntity bus = items.get(position);
        if (holder instanceof AttachedViewHolder) {
            ((AttachedViewHolder) holder).bind(bus);
        } else if (holder instanceof UnattachedViewHolder) {
            ((UnattachedViewHolder) holder).bind(bus);
        }
    }

    final class AttachedViewHolder extends RecyclerView.ViewHolder {
        private final ItemRouteBusAttachedBinding binding;

        AttachedViewHolder(ItemRouteBusAttachedBinding binding) {
            super(binding.getRoot());
            this.binding = binding;
        }

        void bind(@NonNull BusEntity bus) {
            binding.tvAttachedBusTitle.setText(BusFormHelper.manageAttachedTitle(bus));
            binding.tvAttachedBusMeta.setText(BusFormHelper.manageAttachedMeta(bus));
            binding.btnAttachedEdit.setOnClickListener(v -> listener.onEditBus(bus));
            binding.btnAttachedDetach.setOnClickListener(v -> listener.onDetachBus(bus));
        }
    }

    final class UnattachedViewHolder extends RecyclerView.ViewHolder {
        private final ItemRouteBusUnattachedBinding binding;

        UnattachedViewHolder(ItemRouteBusUnattachedBinding binding) {
            super(binding.getRoot());
            this.binding = binding;
        }

        void bind(@NonNull BusEntity bus) {
            binding.tvUnattachedBusTitle.setText(BusFormHelper.manageUnattachedTitle(bus));
            binding.tvUnattachedBusMeta.setText(BusFormHelper.manageUnattachedMeta(bus));
            binding.btnUnattachedAttach.setOnClickListener(v -> listener.onAttachBus(bus));
        }
    }
}
