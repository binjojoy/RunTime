package com.titandev.runtime.ui.corridor;

import android.view.LayoutInflater;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.titandev.runtime.data.map.PlaceCandidate;
import com.titandev.runtime.databinding.ItemPlaceCandidateBinding;

import java.util.ArrayList;
import java.util.List;

/**
 * Inline picker adapter for {@link PlaceCandidate} results from {@code MapProvider.searchPlaces}.
 */
public class PlaceCandidateAdapter extends RecyclerView.Adapter<PlaceCandidateAdapter.CandidateViewHolder> {

    public interface OnCandidateClickListener {
        void onCandidateClick(@NonNull PlaceCandidate candidate);
    }

    private final List<PlaceCandidate> items = new ArrayList<>();
    private final OnCandidateClickListener listener;

    public PlaceCandidateAdapter(@NonNull OnCandidateClickListener listener) {
        this.listener = listener;
    }

    public void submitList(@NonNull List<PlaceCandidate> candidates) {
        items.clear();
        items.addAll(candidates);
        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public CandidateViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        ItemPlaceCandidateBinding binding = ItemPlaceCandidateBinding.inflate(
                LayoutInflater.from(parent.getContext()), parent, false);
        return new CandidateViewHolder(binding);
    }

    @Override
    public void onBindViewHolder(@NonNull CandidateViewHolder holder, int position) {
        holder.bind(items.get(position));
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    final class CandidateViewHolder extends RecyclerView.ViewHolder {
        private final ItemPlaceCandidateBinding binding;

        CandidateViewHolder(ItemPlaceCandidateBinding binding) {
            super(binding.getRoot());
            this.binding = binding;
        }

        void bind(@NonNull PlaceCandidate candidate) {
            binding.tvPlaceShort.setText(candidate.shortName);
            binding.tvPlaceDisplay.setText(candidate.displayName);
            binding.getRoot().setOnClickListener(v -> listener.onCandidateClick(candidate));
        }
    }
}
