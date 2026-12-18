package com.titandev.runtime.ui.timeline;

import android.os.Bundle;
import android.view.View;

import androidx.activity.EdgeToEdge;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.lifecycle.ViewModelProvider;
import androidx.recyclerview.widget.LinearLayoutManager;

import com.titandev.runtime.R;
import com.titandev.runtime.databinding.ActivityTimelineBinding;

import java.util.Locale;

/**
 * Corridor timeline screen displaying ordered stops, baseline vs predicted ETAs,
 * and live trip telemetry controls.
 */
public class TimelineActivity extends AppCompatActivity {

    public static final String EXTRA_ROUTE_ID = "routeId";

    private ActivityTimelineBinding binding;
    private TimelineViewModel viewModel;
    private TimelineStopAdapter adapter;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        EdgeToEdge.enable(this);
        super.onCreate(savedInstanceState);
        binding = ActivityTimelineBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        applyWindowInsets();

        binding.toolbar.setNavigationOnClickListener(v -> finish());

        adapter = new TimelineStopAdapter();
        binding.rvTimeline.setLayoutManager(new LinearLayoutManager(this));
        binding.rvTimeline.setAdapter(adapter);

        viewModel = new ViewModelProvider(this).get(TimelineViewModel.class);
        viewModel.getUiState().observe(this, this::renderState);

        binding.chipServiceClass.setOnClickListener(v -> viewModel.cycleServiceClass());
        binding.chipOperator.setOnClickListener(v -> viewModel.cycleOperator());

        binding.btnPrimaryTripAction.setOnClickListener(v -> {
            TimelineViewModel.TimelineUiState state = viewModel.getUiState().getValue();
            if (state != null && state.isTracking) {
                viewModel.stopLiveTrip();
            } else {
                viewModel.startLiveTrip();
            }
        });

        binding.btnPauseResume.setOnClickListener(v -> viewModel.pauseOrResumeTrip());

        String routeId = getIntent().getStringExtra(EXTRA_ROUTE_ID);
        viewModel.loadRoute(routeId);
    }

    private void applyWindowInsets() {
        final int topBasePadding = binding.topAppBar.getPaddingTop();
        final int bottomBasePadding = binding.bottomTelemetryBar.getPaddingBottom();

        ViewCompat.setOnApplyWindowInsetsListener(binding.timelineRoot, (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            binding.topAppBar.setPadding(
                    binding.topAppBar.getPaddingLeft(),
                    topBasePadding + systemBars.top,
                    binding.topAppBar.getPaddingRight(),
                    binding.topAppBar.getPaddingBottom()
            );
            binding.bottomTelemetryBar.setPadding(
                    binding.bottomTelemetryBar.getPaddingLeft(),
                    binding.bottomTelemetryBar.getPaddingTop(),
                    binding.bottomTelemetryBar.getPaddingRight(),
                    bottomBasePadding + systemBars.bottom
            );
            return insets;
        });
    }

    private void renderState(TimelineViewModel.TimelineUiState state) {
        if (state == null) {
            return;
        }
        binding.toolbar.setTitle(
                state.headerTitle.isEmpty() ? getString(R.string.timeline_title) : state.headerTitle);
        binding.chipServiceClass.setText(state.serviceClass.name());
        binding.chipOperator.setText(state.operator.name());
        binding.chipBusSelector.setText(
                state.busLabel.isEmpty() ? getString(R.string.timeline_default_bus) : state.busLabel);

        boolean empty = state.stops.isEmpty();
        binding.tvEmptyTimeline.setVisibility(empty ? View.VISIBLE : View.GONE);
        binding.rvTimeline.setVisibility(empty ? View.GONE : View.VISIBLE);
        adapter.submitList(state.stops);

        binding.tvLiveState.setText(state.liveState.name());
        binding.tvSpeedKmh.setText(getString(R.string.timeline_speed_fmt, state.speedKmh));
        binding.tvTimers.setText(getString(
                R.string.timeline_timers_fmt,
                formatDuration(state.movingSec),
                formatDuration(state.dwellSec),
                formatDuration(state.trafficSec)
        ));

        if (state.isTracking) {
            binding.btnPrimaryTripAction.setText(R.string.timeline_stop_trip);
            binding.btnPauseResume.setVisibility(View.VISIBLE);
            binding.btnPauseResume.setText(
                    state.isPaused ? R.string.timeline_resume : R.string.timeline_pause);
        } else {
            binding.btnPrimaryTripAction.setText(R.string.timeline_start_trip);
            binding.btnPauseResume.setVisibility(View.GONE);
        }
    }

    private static String formatDuration(long totalSec) {
        long mins = totalSec / 60L;
        long secs = totalSec % 60L;
        return String.format(Locale.getDefault(), "%02d:%02d", mins, secs);
    }
}
