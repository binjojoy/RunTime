package com.titandev.runtime.ui.settings;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;

import com.google.android.material.snackbar.Snackbar;
import com.titandev.runtime.BuildConfig;
import com.titandev.runtime.R;
import com.titandev.runtime.data.local.AppPreferences;
import com.titandev.runtime.databinding.FragmentSettingsBinding;

public class SettingsFragment extends Fragment {

    private FragmentSettingsBinding binding;
    private AppPreferences prefs;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        binding = FragmentSettingsBinding.inflate(inflater, container, false);
        return binding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        prefs = new AppPreferences(requireContext());

        if (requireActivity() instanceof SettingsActivity) {
            binding.btnSettingsBack.setVisibility(View.VISIBLE);
            binding.btnSettingsBack.setOnClickListener(v -> requireActivity().finish());
        } else {
            binding.btnSettingsBack.setVisibility(View.GONE);
        }

        binding.txtVersion.setText(getString(R.string.settings_version_format, BuildConfig.VERSION_NAME));

        int currentTheme = prefs.getThemeMode();
        if (currentTheme == AppPreferences.THEME_LIGHT) {
            binding.toggleTheme.check(R.id.btn_theme_light);
        } else if (currentTheme == AppPreferences.THEME_DARK) {
            binding.toggleTheme.check(R.id.btn_theme_dark);
        } else {
            binding.toggleTheme.check(R.id.btn_theme_system);
        }
        updateThemeSummary(currentTheme);

        binding.toggleTheme.addOnButtonCheckedListener((group, checkedId, isChecked) -> {
            if (!isChecked) {
                return;
            }
            int selectedTheme;
            if (checkedId == R.id.btn_theme_light) {
                selectedTheme = AppPreferences.THEME_LIGHT;
            } else if (checkedId == R.id.btn_theme_dark) {
                selectedTheme = AppPreferences.THEME_DARK;
            } else {
                selectedTheme = AppPreferences.THEME_SYSTEM;
            }
            prefs.setThemeMode(selectedTheme);
            updateThemeSummary(selectedTheme);
        });

        binding.inputStopRadius.setText(String.valueOf(prefs.getStopRadiusMeters()));
        binding.inputStationaryWarning.setText(String.valueOf(prefs.getStationaryWarningSec()));
        binding.inputOverpassUrl.setText(prefs.getOverpassMirrorUrl());

        binding.btnSaveThresholds.setOnClickListener(v -> {
            String radiusStr = binding.inputStopRadius.getText() != null
                    ? binding.inputStopRadius.getText().toString().trim() : "";
            String warningStr = binding.inputStationaryWarning.getText() != null
                    ? binding.inputStationaryWarning.getText().toString().trim() : "";
            String overpassUrl = binding.inputOverpassUrl.getText() != null
                    ? binding.inputOverpassUrl.getText().toString().trim() : "";

            try {
                if (!radiusStr.isEmpty()) {
                    prefs.setStopRadiusMeters(Integer.parseInt(radiusStr));
                }
                if (!warningStr.isEmpty()) {
                    prefs.setStationaryWarningSec(Integer.parseInt(warningStr));
                }
            } catch (NumberFormatException ignored) {
                // Keep existing values if input is malformed
            }

            prefs.setOverpassMirrorUrl(overpassUrl);
            binding.inputStopRadius.setText(String.valueOf(prefs.getStopRadiusMeters()));
            binding.inputStationaryWarning.setText(String.valueOf(prefs.getStationaryWarningSec()));
            binding.inputOverpassUrl.setText(prefs.getOverpassMirrorUrl());

            Snackbar.make(binding.getRoot(), R.string.settings_thresholds_saved, Snackbar.LENGTH_SHORT).show();
        });

        boolean devMode = prefs.isDevModeEnabled();
        binding.switchDevMode.setChecked(devMode);
        binding.switchDevVerboseLogging.setChecked(prefs.isDevVerboseLogging());
        binding.devOptionsContainer.setVisibility(devMode ? View.VISIBLE : View.GONE);

        binding.switchDevMode.setOnCheckedChangeListener((buttonView, isChecked) -> {
            prefs.setDevModeEnabled(isChecked);
            binding.devOptionsContainer.setVisibility(isChecked ? View.VISIBLE : View.GONE);
        });
        binding.switchDevVerboseLogging.setOnCheckedChangeListener((buttonView, isChecked) ->
                prefs.setDevVerboseLogging(isChecked));
    }

    private void updateThemeSummary(int themeMode) {
        int labelRes;
        if (themeMode == AppPreferences.THEME_LIGHT) {
            labelRes = R.string.settings_theme_light;
        } else if (themeMode == AppPreferences.THEME_DARK) {
            labelRes = R.string.settings_theme_dark;
        } else {
            labelRes = R.string.settings_theme_system;
        }
        binding.tvThemeSummary.setText(getString(
                R.string.settings_theme_summary_format,
                getString(labelRes)));
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        binding = null;
    }
}
