package com.titandev.runtime.ui.corridor;

import android.view.LayoutInflater;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.titandev.runtime.R;
import com.titandev.runtime.data.seed.SavedRouteSeed;
import com.titandev.runtime.databinding.ItemSavedRouteStopBinding;
import com.titandev.runtime.domain.GeoMath;
import com.titandev.runtime.domain.StopCoordinatePolicy;

import java.util.ArrayList;
import java.util.List;

final class SavedRouteSeedPreviewAdapter
        extends RecyclerView.Adapter<SavedRouteSeedPreviewAdapter.ViewHolder> {

    private final List<SavedRouteSeed.Stop> stops = new ArrayList<>();

    void submitStops(@NonNull List<SavedRouteSeed.Stop> newStops) {
        stops.clear();
        stops.addAll(newStops);
        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        return new ViewHolder(ItemSavedRouteStopBinding.inflate(
                LayoutInflater.from(parent.getContext()), parent, false));
    }

    @Override
    public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
        SavedRouteSeed.Stop stop = stops.get(position);
        holder.binding.tvStopName.setText(stop.name);
        holder.binding.tvStopNumber.setText(String.valueOf(position + 1));
        boolean valid = stop.latitude != null && stop.longitude != null
                && GeoMath.isValidCoordinate(stop.latitude, stop.longitude);
        double latitude = stop.latitude != null ? stop.latitude : 0.0;
        double longitude = stop.longitude != null ? stop.longitude : 0.0;
        String coordinateStatus = stop.coordinateStatus != null
                && !stop.coordinateStatus.trim().isEmpty()
                ? stop.coordinateStatus.trim()
                : ("resolved".equals(stop.resolution)
                ? StopCoordinatePolicy.STATUS_MAPPED_BUS_STOP
                : StopCoordinatePolicy.STATUS_UNRESOLVED);
        StopCoordinatePolicy.Quality quality = StopCoordinatePolicy.classify(
                valid, latitude, longitude, coordinateStatus);
        if (quality == StopCoordinatePolicy.Quality.CONFLICT) {
            holder.binding.tvStopResolution.setText(R.string.saved_route_stop_confirmation_needed);
        } else if (quality == StopCoordinatePolicy.Quality.UNRESOLVED) {
            if ("ambiguous".equals(stop.resolution)) {
                holder.binding.tvStopResolution.setText(R.string.saved_route_stop_ambiguous);
            } else {
                holder.binding.tvStopResolution
                        .setText(R.string.saved_route_stop_coordinates_missing);
            }
        } else if ("multiple_platform_candidate".equals(coordinateStatus)) {
            holder.binding.tvStopResolution.setText(R.string.saved_route_stop_ambiguous);
        } else if ("candidate_match".equals(coordinateStatus)) {
            holder.binding.tvStopResolution.setText(R.string.corridor_stop_location_candidate);
        } else if (quality == StopCoordinatePolicy.Quality.APPROXIMATE) {
            holder.binding.tvStopResolution.setText(R.string.corridor_stop_location_approximate);
        } else if ("ambiguous".equals(stop.resolution)) {
            holder.binding.tvStopResolution.setText(R.string.saved_route_stop_ambiguous);
        } else {
            holder.binding.tvStopResolution.setText(R.string.saved_route_stop_verified);
        }
    }

    @Override
    public int getItemCount() {
        return stops.size();
    }

    static final class ViewHolder extends RecyclerView.ViewHolder {
        private final ItemSavedRouteStopBinding binding;

        ViewHolder(ItemSavedRouteStopBinding binding) {
            super(binding.getRoot());
            this.binding = binding;
        }
    }
}
