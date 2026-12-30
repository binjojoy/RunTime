package com.titandev.runtime.ui.profile;

import android.app.Dialog;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.drawable.ColorDrawable;
import android.os.Bundle;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.TouchDelegate;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.widget.TextView;

import androidx.activity.EdgeToEdge;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.titandev.runtime.MainActivity;
import com.titandev.runtime.R;
import com.titandev.runtime.RunTimeApplication;
import com.titandev.runtime.data.local.AppDatabase;
import com.titandev.runtime.data.local.AppPreferences;
import com.titandev.runtime.databinding.ActivityProfileBinding;
import com.titandev.runtime.databinding.DialogEditDisplayNameBinding;
import com.titandev.runtime.domain.ProfileIdentity;
import com.titandev.runtime.ui.RunTimeTypography;
import com.titandev.runtime.ui.privacy.PrivacyPolicyActivity;
import com.titandev.runtime.ui.settings.AppearanceActivity;
import com.titandev.runtime.ui.settings.SettingsActivity;

/**
 * Local-only profile: device-local display name with locally derived initials, live saved
 * routes/completed journey counts and shortcuts to existing local screens. No account, cloud,
 * sync or external avatar is used.
 */
public class ProfileActivity extends AppCompatActivity {

    private ActivityProfileBinding binding;
    private AppPreferences prefs;
    @Nullable
    private Dialog editNameDialog;
    private int savedRouteCount = 0;
    private int recordedJourneyCount = 0;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        EdgeToEdge.enable(this);
        super.onCreate(savedInstanceState);
        binding = ActivityProfileBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        ViewCompat.setOnApplyWindowInsetsListener(binding.profileRoot, (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom);
            return insets;
        });

        RunTimeApplication app = (RunTimeApplication) getApplication();
        prefs = app.getPreferences();
        AppDatabase db = app.getDatabase();

        binding.topBar.tvHeaderTitle.setText(R.string.profile_title);
        binding.topBar.btnBack.setContentDescription(getString(R.string.profile_back_to_home));
        binding.topBar.btnBack.setOnClickListener(v -> finish());

        applyTypography();
        renderProfileIdentity();
        renderRouteCount();
        renderJourneyCount();

        binding.btnEditName.setOnClickListener(v -> showEditNameDialog());
        binding.rowSavedRoutes.setOnClickListener(v ->
                startActivity(MainActivity.createTabIntent(this, R.id.nav_routes)));
        binding.rowJourneyHistory.setOnClickListener(v ->
                startActivity(MainActivity.createTabIntent(this, R.id.nav_history)));
        binding.rowAppearance.setOnClickListener(v ->
                startActivity(AppearanceActivity.createIntent(this)));
        binding.rowSettings.setOnClickListener(v ->
                startActivity(new Intent(this, SettingsActivity.class)));
        binding.rowPrivacy.setOnClickListener(v ->
                startActivity(new Intent(this, PrivacyPolicyActivity.class)));

        db.routeDao().observeRouteCount().observe(this, count -> {
            savedRouteCount = count != null ? Math.max(0, count) : 0;
            renderRouteCount();
        });
        db.tripDao().observeCompletedJourneyCount().observe(this, count -> {
            recordedJourneyCount = count != null ? Math.max(0, count) : 0;
            renderJourneyCount();
        });

        installEditTouchDelegate();
    }

    private void applyTypography() {
        RunTimeTypography.apply(binding.topBar.tvHeaderTitle,
                R.font.dm_sans_medium, 20f, 26f, -0.015f, false);
        RunTimeTypography.apply(binding.tvProfileAvatar,
                R.font.dm_sans_medium, 16f, 22f, 0f, false);
        RunTimeTypography.apply(binding.tvProfileName,
                R.font.dm_sans_medium, 18f, 24f, -0.011f, false);
        RunTimeTypography.apply(binding.tvProfileSubtitle,
                R.font.dm_sans_regular, 12f, 14f, 0f, false);
        RunTimeTypography.apply(binding.tvRoutesStat,
                R.font.ibm_plex_sans_medium, 18f, 24f, 0f, true);
        RunTimeTypography.apply(binding.tvJourneysStat,
                R.font.ibm_plex_sans_medium, 18f, 24f, 0f, true);
        RunTimeTypography.apply(binding.tvRoutesStatLabel,
                R.font.dm_sans_regular, 12f, 14f, 0f, false);
        RunTimeTypography.apply(binding.tvJourneysStatLabel,
                R.font.dm_sans_regular, 12f, 14f, 0f, false);
        RunTimeTypography.apply(binding.tvProfileLocalNote,
                R.font.dm_sans_regular, 13f, 18f, 0f, false);
        RunTimeTypography.apply(binding.tvProfileActionsLabel,
                R.font.dm_sans_medium, 12f, 16f, 0f, false);
        applyRowTypography(binding.rowSavedRoutes);
        applyRowTypography(binding.rowJourneyHistory);
        applyRowTypography(binding.rowAppearance);
        applyRowTypography(binding.rowSettings);
        applyRowTypography(binding.rowPrivacy);
    }

    private static void applyRowTypography(View row) {
        if (!(row instanceof android.view.ViewGroup)) {
            return;
        }
        android.view.ViewGroup group = (android.view.ViewGroup) row;
        TextView title = null;
        TextView subtitle = null;
        for (int i = 0; i < group.getChildCount(); i++) {
            View child = group.getChildAt(i);
            if (child instanceof android.view.ViewGroup) {
                android.view.ViewGroup column = (android.view.ViewGroup) child;
                for (int j = 0; j < column.getChildCount(); j++) {
                    View textChild = column.getChildAt(j);
                    if (textChild instanceof TextView) {
                        if (title == null) {
                            title = (TextView) textChild;
                        } else if (subtitle == null) {
                            subtitle = (TextView) textChild;
                        }
                    }
                }
            }
        }
        if (title != null) {
            RunTimeTypography.apply(title, R.font.dm_sans_medium, 15f, 20f, 0f, false);
        }
        if (subtitle != null) {
            RunTimeTypography.apply(subtitle, R.font.dm_sans_regular, 13f, 18f, 0f, false);
        }
    }

    private void renderProfileIdentity() {
        String displayName = prefs.getProfileDisplayName();
        binding.tvProfileName.setText(displayName);
        binding.tvProfileAvatar.setText(ProfileIdentity.getInitials(displayName));
    }

    private void renderRouteCount() {
        if (binding == null) {
            return;
        }
        binding.tvRoutesStat.setText(String.valueOf(savedRouteCount));
        String subtitle = savedRouteCount == 0
                ? getString(R.string.profile_no_saved_routes)
                : getResources().getQuantityString(
                        R.plurals.profile_routes_count, savedRouteCount, savedRouteCount);
        binding.tvRoutesRowSubtitle.setText(subtitle);
        binding.rowSavedRoutes.setContentDescription(
                getString(R.string.profile_row_saved_routes_cd_fmt, subtitle));
    }

    private void renderJourneyCount() {
        if (binding == null) {
            return;
        }
        binding.tvJourneysStat.setText(String.valueOf(recordedJourneyCount));
        String subtitle = recordedJourneyCount == 0
                ? getString(R.string.profile_no_recorded_journeys)
                : getResources().getQuantityString(
                        R.plurals.profile_journeys_count,
                        recordedJourneyCount,
                        recordedJourneyCount);
        binding.tvJourneysRowSubtitle.setText(subtitle);
        binding.rowJourneyHistory.setContentDescription(
                getString(R.string.profile_row_journey_history_cd_fmt, subtitle));
    }

    private void installEditTouchDelegate() {
        binding.cardIdentity.post(() -> {
            if (binding == null) {
                return;
            }
            int[] cardLocation = new int[2];
            int[] buttonLocation = new int[2];
            binding.cardIdentity.getLocationOnScreen(cardLocation);
            binding.btnEditName.getLocationOnScreen(buttonLocation);
            int left = buttonLocation[0] - cardLocation[0];
            int top = buttonLocation[1] - cardLocation[1];
            Rect touchRect = new Rect(
                    left,
                    top,
                    left + binding.btnEditName.getWidth(),
                    top + binding.btnEditName.getHeight());
            binding.cardIdentity.setTouchDelegate(
                    new TouchDelegate(touchRect, binding.btnEditName));
        });
    }

    @Override
    protected void onDestroy() {
        if (editNameDialog != null) {
            editNameDialog.dismiss();
            editNameDialog = null;
        }
        super.onDestroy();
    }

    private void showEditNameDialog() {
        if (binding == null || isFinishing() || isDestroyed()
                || (editNameDialog != null && editNameDialog.isShowing())) {
            return;
        }
        DialogEditDisplayNameBinding dialogBinding =
                DialogEditDisplayNameBinding.inflate(getLayoutInflater());
        applyDialogTypography(dialogBinding);

        String currentName = prefs.getProfileDisplayName();
        String editable = ProfileIdentity.isDefaultDisplayName(currentName) ? "" : currentName;
        dialogBinding.etEditName.setText(editable);
        dialogBinding.etEditName.setSelection(editable.length());

        Dialog dialog = new Dialog(this);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setContentView(dialogBinding.getRoot());
        dialog.setCanceledOnTouchOutside(true);

        Runnable saveName = () -> {
            String entered = dialogBinding.etEditName.getText() != null
                    ? dialogBinding.etEditName.getText().toString() : "";
            prefs.setProfileDisplayName(entered);
            renderProfileIdentity();
            dialog.dismiss();
        };
        dialogBinding.btnEditNameCancel.setOnClickListener(v -> dialog.dismiss());
        dialogBinding.btnEditNameSave.setOnClickListener(v -> saveName.run());
        dialogBinding.etEditName.setOnEditorActionListener((v, actionId, event) -> {
            boolean imeDone = actionId == EditorInfo.IME_ACTION_DONE;
            boolean enterUp = event != null
                    && event.getKeyCode() == KeyEvent.KEYCODE_ENTER
                    && event.getAction() == KeyEvent.ACTION_UP;
            if (imeDone || enterUp) {
                saveName.run();
                return true;
            }
            return false;
        });

        editNameDialog = dialog;
        dialog.setOnDismissListener(d -> {
            if (editNameDialog == dialog) {
                editNameDialog = null;
            }
        });
        dialog.show();
        configureDialogWindow(dialog);
        dialogBinding.etEditName.requestFocus();
        Window window = dialog.getWindow();
        if (window != null) {
            window.setSoftInputMode(
                    WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                            | WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);
        }
    }

    private void configureDialogWindow(Dialog dialog) {
        Window window = dialog.getWindow();
        if (window == null) {
            return;
        }
        window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        DisplayMetrics metrics = getResources().getDisplayMetrics();
        // The layout's 16dp outer padding gives the 380dp max-width card the design's
        // 16dp screen gutter and room for its sheet elevation shadow.
        int outerPadding = dp(16) * 2;
        int maxWindowWidth = dp(380) + outerPadding;
        int width = Math.min(metrics.widthPixels, maxWindowWidth);
        window.setLayout(Math.max(0, width), WindowManager.LayoutParams.WRAP_CONTENT);
        window.setGravity(Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        WindowManager.LayoutParams params = window.getAttributes();
        params.y = 0;
        params.dimAmount = 0.4f;
        window.setAttributes(params);
    }

    private void applyDialogTypography(DialogEditDisplayNameBinding dialogBinding) {
        RunTimeTypography.apply(dialogBinding.tvEditNameTitle,
                R.font.dm_sans_medium, 18f, 24f, -0.011f, false);
        RunTimeTypography.apply(dialogBinding.tvEditNameBody,
                R.font.dm_sans_regular, 13f, 18f, 0f, false);
        RunTimeTypography.apply(dialogBinding.etEditName,
                R.font.dm_sans_regular, 14f, 20f, 0f, false);
        RunTimeTypography.apply(dialogBinding.btnEditNameCancel,
                R.font.dm_sans_medium, 14f, 20f, 0f, false);
        RunTimeTypography.apply(dialogBinding.btnEditNameSave,
                R.font.dm_sans_medium, 14f, 20f, 0f, false);
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
