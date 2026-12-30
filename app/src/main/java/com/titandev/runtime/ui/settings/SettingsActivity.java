package com.titandev.runtime.ui.settings;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;

import androidx.activity.EdgeToEdge;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.titandev.runtime.R;
import com.titandev.runtime.databinding.ActivitySettingsBinding;

/**
 * Host activity for {@link SettingsFragment} so settings can be opened from the Home app bar
 * while the bottom navigation stays aligned with the three-tab design reference.
 */
public class SettingsActivity extends AppCompatActivity {

    private static final String ARG_FOCUS_APPEARANCE = "focus_appearance";

    private ActivitySettingsBinding binding;

    @NonNull
    public static Intent createAppearanceIntent(@NonNull Context context) {
        Intent intent = new Intent(context, SettingsActivity.class);
        intent.putExtra(ARG_FOCUS_APPEARANCE, true);
        return intent;
    }

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        EdgeToEdge.enable(this);
        super.onCreate(savedInstanceState);
        binding = ActivitySettingsBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        ViewCompat.setOnApplyWindowInsetsListener(binding.settingsFragmentContainer, (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom);
            return insets;
        });

        if (savedInstanceState == null) {
            SettingsFragment fragment = new SettingsFragment();
            if (getIntent() != null
                    && getIntent().getBooleanExtra(ARG_FOCUS_APPEARANCE, false)) {
                Bundle args = new Bundle();
                args.putBoolean(ARG_FOCUS_APPEARANCE, true);
                fragment.setArguments(args);
            }
            getSupportFragmentManager()
                    .beginTransaction()
                    .replace(R.id.settingsFragmentContainer, fragment)
                    .commit();
        }
    }
}
