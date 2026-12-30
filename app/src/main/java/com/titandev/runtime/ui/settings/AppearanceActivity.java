package com.titandev.runtime.ui.settings;

import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.os.Bundle;
import android.view.View;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.activity.EdgeToEdge;
import androidx.annotation.ColorRes;
import androidx.annotation.DrawableRes;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.titandev.runtime.R;
import com.titandev.runtime.RunTimeApplication;
import com.titandev.runtime.data.local.AppDatabase;
import com.titandev.runtime.data.local.AppPreferences;
import com.titandev.runtime.data.local.entity.RouteEntity;
import com.titandev.runtime.databinding.ActivityAppearanceBinding;
import com.titandev.runtime.ui.RunTimeTypography;

import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;

/**
 * Dedicated Appearance screen implementing the final appearance_theme design: a live mini UI
 * preview plus Light/Dark/System theme mode radio rows. Persists the existing theme preference
 * and never offers extra palettes.
 */
public class AppearanceActivity extends AppCompatActivity {

    private ActivityAppearanceBinding binding;
    private AppPreferences prefs;

    @NonNull
    public static Intent createIntent(@NonNull Context context) {
        return new Intent(context, AppearanceActivity.class);
    }

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        EdgeToEdge.enable(this);
        super.onCreate(savedInstanceState);
        binding = ActivityAppearanceBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        ViewCompat.setOnApplyWindowInsetsListener(binding.appearanceRoot, (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom);
            return insets;
        });

        RunTimeApplication app = (RunTimeApplication) getApplication();
        prefs = app.getPreferences();
        final AppDatabase db = app.getDatabase();

        binding.topBar.tvHeaderTitle.setText(R.string.appearance_title);
        binding.topBar.btnBack.setContentDescription(getString(R.string.nav_back));
        binding.topBar.btnBack.setOnClickListener(v -> finish());

        applyTypography();
        binding.rowModeLight.setOnClickListener(v -> selectTheme(AppPreferences.THEME_LIGHT));
        binding.rowModeDark.setOnClickListener(v -> selectTheme(AppPreferences.THEME_DARK));
        binding.rowModeSystem.setOnClickListener(v -> selectTheme(AppPreferences.THEME_SYSTEM));

        binding.tvPreviewTimes.setText(getString(
                R.string.appearance_preview_now_fmt,
                DateTimeFormatter.ofPattern("hh:mm a", Locale.getDefault()).format(LocalTime.now())));
        loadPreviewRoute(app, db);
        renderTheme();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (binding != null && prefs != null) {
            renderTheme();
        }
    }

    private void loadPreviewRoute(@NonNull RunTimeApplication app, @NonNull AppDatabase db) {
        app.getExecutors().diskIO().execute(() -> {
            String routeName = null;
            try {
                List<RouteEntity> routes = db.routeDao().getAllRoutesSync();
                if (routes != null) {
                    for (RouteEntity route : routes) {
                        if (route == null) {
                            continue;
                        }
                        if (route.routeName != null && !route.routeName.trim().isEmpty()) {
                            routeName = route.routeName.trim();
                            break;
                        }
                        if (route.routeId != null && !route.routeId.trim().isEmpty()) {
                            routeName = route.routeId.trim();
                            break;
                        }
                    }
                }
            } catch (RuntimeException ignored) {
                routeName = null;
            }
            final String resolvedName = routeName;
            app.getExecutors().mainThread().execute(() -> {
                if (binding == null || isFinishing() || isDestroyed()) {
                    return;
                }
                binding.tvPreviewRoute.setText(resolvedName != null
                        ? resolvedName
                        : getString(R.string.appearance_preview_title_empty));
            });
        });
    }

    private void selectTheme(int mode) {
        if (prefs.getThemeMode() != mode) {
            prefs.setThemeMode(mode);
        }
        renderTheme();
    }

    private void renderTheme() {
        if (binding == null) {
            return;
        }
        int mode = prefs.getThemeMode();
        boolean light = mode == AppPreferences.THEME_LIGHT;
        boolean dark = mode == AppPreferences.THEME_DARK;
        boolean system = !light && !dark;

        renderRow(binding.rowModeLight, binding.ivModeLight, light);
        renderRow(binding.rowModeDark, binding.ivModeDark, dark);
        renderRow(binding.rowModeSystem, binding.ivModeSystem, system);

        boolean darkPreview = dark;
        binding.cardPreview.setCardBackgroundColor(color(darkPreview
                ? R.color.rt_preview_dark_surface : R.color.rt_preview_light_surface));
        int previewText = color(darkPreview
                ? R.color.rt_preview_dark_text : R.color.rt_preview_light_text);
        int accent = color(darkPreview
                ? R.color.rt_preview_dark_accent : R.color.rt_preview_light_accent);
        int onAccent = color(darkPreview
                ? R.color.rt_preview_dark_on_accent : R.color.rt_preview_light_on_accent);
        int track = color(darkPreview
                ? R.color.rt_preview_dark_track : R.color.rt_preview_light_track);

        binding.tvPreviewRoute.setTextColor(previewText);
        binding.tvPreviewTimes.setTextColor(previewText);
        binding.tvPreviewBadge.setTextColor(onAccent);
        binding.tvPreviewBadge.setBackgroundTintList(ColorStateList.valueOf(accent));
        binding.viewPreviewBar.setBackgroundTintList(ColorStateList.valueOf(accent));
        binding.viewPreviewTrack.setBackgroundTintList(ColorStateList.valueOf(track));

        int modeLabelRes;
        if (light) {
            modeLabelRes = R.string.appearance_preview_mode_light;
        } else if (dark) {
            modeLabelRes = R.string.appearance_preview_mode_dark;
        } else {
            modeLabelRes = R.string.appearance_preview_mode_system;
        }
        binding.tvPreviewModeLabel.setText(modeLabelRes);
        binding.tvPreviewModeLabel.setTextColor(previewText);
        binding.tvPreviewModeLabel.setAlpha(0.75f);
    }

    private void renderRow(@NonNull View row, @NonNull ImageView icon, boolean selected) {
        row.setSelected(selected);
        ViewCompat.setStateDescription(row, getString(selected
                ? R.string.appearance_selected_state
                : R.string.appearance_not_selected_state));
        icon.setSelected(selected);
        icon.setImageResource(selected
                ? R.drawable.ic_radio_button_checked_filled
                : R.drawable.ic_radio_button_unchecked);
    }

    private int color(@ColorRes int colorRes) {
        return ContextCompat.getColor(this, colorRes);
    }

    private void applyTypography() {
        RunTimeTypography.apply(binding.topBar.tvHeaderTitle,
                R.font.dm_sans_medium, 20f, 26f, -0.015f, false);
        applyText(binding.tvPreviewLabel, R.font.dm_sans_medium, 12f, 16f);
        applyText(binding.tvPreviewRoute, R.font.dm_sans_medium, 16f, 22f);
        applyText(binding.tvPreviewBadge, R.font.dm_sans_regular, 12f, 14f);
        applyText(binding.tvPreviewTimes, R.font.ibm_plex_sans_medium, 18f, 24f);
        applyText(binding.tvPreviewModeLabel, R.font.ibm_plex_sans_regular, 12f, 16f);
        applyText(binding.tvModeLightTitle, R.font.dm_sans_medium, 15f, 20f);
        applyText(binding.tvModeLightSubtitle, R.font.dm_sans_regular, 13f, 18f);
        applyText(binding.tvModeDarkTitle, R.font.dm_sans_medium, 15f, 20f);
        applyText(binding.tvModeDarkSubtitle, R.font.dm_sans_regular, 13f, 18f);
        applyText(binding.tvModeSystemTitle, R.font.dm_sans_medium, 15f, 20f);
        applyText(binding.tvModeSystemSubtitle, R.font.dm_sans_regular, 13f, 18f);
    }

    private void applyText(@NonNull TextView view, int fontRes, float textSp, float lineHeightSp) {
        RunTimeTypography.apply(view, fontRes, textSp, lineHeightSp, 0f,
                fontRes == R.font.ibm_plex_sans_medium
                        || fontRes == R.font.ibm_plex_sans_regular);
    }
}
