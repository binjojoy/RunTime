package com.titandev.runtime.ui.privacy;

import android.os.Bundle;

import androidx.activity.EdgeToEdge;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.titandev.runtime.R;
import com.titandev.runtime.databinding.ActivityTermsBinding;
import com.titandev.runtime.ui.RunTimeTypography;

/**
 * Terms and conditions screen matching the final legal screen structure and truthful local
 * commute-utility, timing-estimate and OpenStreetMap map-data wording.
 */
public class TermsActivity extends AppCompatActivity {

    private ActivityTermsBinding binding;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        EdgeToEdge.enable(this);
        super.onCreate(savedInstanceState);
        binding = ActivityTermsBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        ViewCompat.setOnApplyWindowInsetsListener(binding.termsRoot, (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom);
            return insets;
        });

        binding.topBar.tvHeaderTitle.setText(R.string.terms_title);
        binding.topBar.btnBack.setOnClickListener(v -> finish());
        applyTypography();
    }

    private void applyTypography() {
        RunTimeTypography.apply(binding.topBar.tvHeaderTitle,
                R.font.dm_sans_medium, 20f, 26f, -0.015f, false);
        RunTimeTypography.apply(binding.tvTermsLabel,
                R.font.dm_sans_medium, 12f, 16f, 0f, false);
        RunTimeTypography.apply(binding.tvTermsUseTitle,
                R.font.dm_sans_medium, 16f, 22f, 0f, false);
        RunTimeTypography.apply(binding.tvTermsUseBody,
                R.font.dm_sans_regular, 14f, 20f, 0f, false);
        RunTimeTypography.apply(binding.tvTermsTimingTitle,
                R.font.dm_sans_medium, 16f, 22f, 0f, false);
        RunTimeTypography.apply(binding.tvTermsTimingBody,
                R.font.dm_sans_regular, 14f, 20f, 0f, false);
        RunTimeTypography.apply(binding.tvTermsMapTitle,
                R.font.dm_sans_medium, 16f, 22f, 0f, false);
        RunTimeTypography.apply(binding.tvTermsMapBody,
                R.font.dm_sans_regular, 14f, 20f, 0f, false);
    }
}
