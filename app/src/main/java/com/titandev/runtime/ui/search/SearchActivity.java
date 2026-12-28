package com.titandev.runtime.ui.search;

import android.os.Bundle;

import androidx.activity.EdgeToEdge;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.titandev.runtime.R;
import com.titandev.runtime.databinding.ActivitySearchBinding;

/**
 * Dedicated Search entry point launched from the Home search trigger and "View all".
 * Full UI-05 Search states are implemented in their own prompt; this host keeps the
 * navigation target real instead of routing Home to Settings or a dummy dialog.
 */
public class SearchActivity extends AppCompatActivity {

    private ActivitySearchBinding binding;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        EdgeToEdge.enable(this);
        super.onCreate(savedInstanceState);
        binding = ActivitySearchBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        ViewCompat.setOnApplyWindowInsetsListener(binding.searchRoot, (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom);
            return insets;
        });

        binding.topBar.tvHeaderTitle.setText(R.string.search_title);
        binding.topBar.btnBack.setOnClickListener(v -> finish());
    }
}
