package com.titandev.runtime.ui.timeline;

import android.os.Bundle;

import androidx.activity.EdgeToEdge;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.titandev.runtime.R;
import com.titandev.runtime.databinding.ActivityTimelineBinding;

/**
 * Minimal stub for TimelineActivity (full implementation in Phase 2C).
 * Accepts {@link #EXTRA_ROUTE_ID} String extra.
 */
public class TimelineActivity extends AppCompatActivity {

    public static final String EXTRA_ROUTE_ID = "routeId";

    private ActivityTimelineBinding binding;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        EdgeToEdge.enable(this);
        super.onCreate(savedInstanceState);
        binding = ActivityTimelineBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        ViewCompat.setOnApplyWindowInsetsListener(binding.timelineRoot, (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom);
            return insets;
        });

        binding.toolbar.setNavigationOnClickListener(v -> finish());

        String routeId = getIntent().getStringExtra(EXTRA_ROUTE_ID);
        binding.tvRouteId.setText(getString(R.string.timeline_stub_body, routeId != null ? routeId : ""));
    }
}
