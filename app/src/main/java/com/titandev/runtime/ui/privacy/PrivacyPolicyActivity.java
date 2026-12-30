package com.titandev.runtime.ui.privacy;

import android.content.Intent;
import android.os.Bundle;

import androidx.activity.EdgeToEdge;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.titandev.runtime.R;
import com.titandev.runtime.databinding.ActivityPrivacyPolicyBinding;
import com.titandev.runtime.ui.RunTimeTypography;

/**
 * Local privacy policy and OpenStreetMap attribution destination opened from Profile, Settings
 * and the Terms link. Copy reflects real local storage, permissions, optional network map lookups
 * and local SAF exports.
 */
public class PrivacyPolicyActivity extends AppCompatActivity {

    private ActivityPrivacyPolicyBinding binding;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        EdgeToEdge.enable(this);
        super.onCreate(savedInstanceState);
        binding = ActivityPrivacyPolicyBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        ViewCompat.setOnApplyWindowInsetsListener(binding.privacyRoot, (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom);
            return insets;
        });

        binding.topBar.tvHeaderTitle.setText(R.string.privacy_title);
        binding.topBar.btnBack.setOnClickListener(v -> finish());
        binding.btnPrivacyOpenTerms.setOnClickListener(v ->
                startActivity(new Intent(this, TermsActivity.class)));

        applyTypography();
    }

    private void applyTypography() {
        RunTimeTypography.apply(binding.topBar.tvHeaderTitle,
                R.font.dm_sans_medium, 20f, 26f, -0.015f, false);
        RunTimeTypography.apply(binding.tvPrivacyLabel,
                R.font.dm_sans_medium, 12f, 16f, 0f, false);
        RunTimeTypography.apply(binding.tvPrivacyDataTitle,
                R.font.dm_sans_medium, 16f, 22f, 0f, false);
        RunTimeTypography.apply(binding.tvPrivacyDataBody,
                R.font.dm_sans_regular, 14f, 20f, 0f, false);
        RunTimeTypography.apply(binding.tvPrivacyLocationTitle,
                R.font.dm_sans_medium, 16f, 22f, 0f, false);
        RunTimeTypography.apply(binding.tvPrivacyLocationBody,
                R.font.dm_sans_regular, 14f, 20f, 0f, false);
        RunTimeTypography.apply(binding.tvPrivacyOsmTitle,
                R.font.dm_sans_medium, 16f, 22f, 0f, false);
        RunTimeTypography.apply(binding.tvPrivacyOsmBody,
                R.font.dm_sans_regular, 14f, 20f, 0f, false);
        RunTimeTypography.apply(binding.btnPrivacyOpenTerms,
                R.font.dm_sans_medium, 12f, 16f, 0f, false);
    }
}
