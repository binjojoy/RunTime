package com.titandev.runtime.permission;

import android.app.Dialog;
import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.Window;
import android.view.WindowManager;

import androidx.annotation.DrawableRes;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;

import com.titandev.runtime.R;
import com.titandev.runtime.databinding.DialogPermissionEducationBinding;

/**
 * RunTime permission education sheet shown before launching a native Android permission prompt,
 * App Info/location/notification settings, or the opt-in background suggestion flow.
 *
 * <p>Each state maps to the final approved copy and geometry: 28dp top / 22dp bottom sheet,
 * 32x4 handle, 24dp primary icon beside a title-lg + body-sm column,
 * surfaceContainerLow fallback note and 48dp secondary/primary actions. Declining or dismissing
 * never traps the user in a modal loop and never pretends the OS granted a permission.</p>
 */
public final class PermissionEducationSheet {

    public enum State {
        PRECISE,
        APPROXIMATE,
        DENIED,
        PERMANENTLY_DENIED,
        LOCATION_SERVICES_OFF,
        NOTIFICATION,
        BACKGROUND_OPT_IN
    }

    private PermissionEducationSheet() {
    }

    @DrawableRes
    public static int iconRes(@NonNull State state) {
        switch (state) {
            case PRECISE:
                return R.drawable.ic_my_location;
            case APPROXIMATE:
                return R.drawable.ic_location_searching;
            case DENIED:
            case PERMANENTLY_DENIED:
                return R.drawable.ic_location_disabled;
            case LOCATION_SERVICES_OFF:
                return R.drawable.ic_gps_off;
            case NOTIFICATION:
                return R.drawable.ic_notifications;
            case BACKGROUND_OPT_IN:
            default:
                return R.drawable.ic_autorenew;
        }
    }

    @StringRes
    public static int titleRes(@NonNull State state) {
        switch (state) {
            case PRECISE:
                return R.string.permission_precise_title;
            case APPROXIMATE:
                return R.string.permission_approximate_title;
            case DENIED:
                return R.string.permission_location_denied_title;
            case PERMANENTLY_DENIED:
                return R.string.permission_denied_title;
            case LOCATION_SERVICES_OFF:
                return R.string.permission_gps_off_title;
            case NOTIFICATION:
                return R.string.permission_notification_title;
            case BACKGROUND_OPT_IN:
            default:
                return R.string.permission_background_title;
        }
    }

    @StringRes
    public static int bodyRes(@NonNull State state) {
        switch (state) {
            case PRECISE:
                return R.string.permission_precise_body;
            case APPROXIMATE:
                return R.string.permission_approximate_body;
            case DENIED:
                return R.string.permission_location_denied_body;
            case PERMANENTLY_DENIED:
                return R.string.permission_denied_body;
            case LOCATION_SERVICES_OFF:
                return R.string.permission_gps_off_body;
            case NOTIFICATION:
                return R.string.permission_notification_body;
            case BACKGROUND_OPT_IN:
            default:
                return R.string.permission_background_body;
        }
    }

    @StringRes
    public static int fallbackRes(@NonNull State state) {
        switch (state) {
            case PRECISE:
                return R.string.permission_precise_fallback;
            case APPROXIMATE:
                return R.string.permission_approximate_fallback;
            case DENIED:
            case PERMANENTLY_DENIED:
                return R.string.permission_denied_fallback;
            case LOCATION_SERVICES_OFF:
                return R.string.permission_gps_off_fallback;
            case NOTIFICATION:
                return R.string.permission_notification_fallback;
            case BACKGROUND_OPT_IN:
            default:
                return R.string.permission_background_fallback;
        }
    }

    @StringRes
    public static int secondaryRes(@NonNull State state) {
        switch (state) {
            case PRECISE:
                return R.string.permission_precise_secondary;
            case APPROXIMATE:
                return R.string.permission_approximate_secondary;
            case DENIED:
            case PERMANENTLY_DENIED:
                return R.string.permission_denied_secondary;
            case LOCATION_SERVICES_OFF:
                return R.string.permission_gps_off_secondary;
            case NOTIFICATION:
                return R.string.permission_notification_secondary;
            case BACKGROUND_OPT_IN:
            default:
                return R.string.permission_background_secondary;
        }
    }

    @StringRes
    public static int primaryRes(@NonNull State state) {
        switch (state) {
            case PRECISE:
                return R.string.permission_precise_primary;
            case APPROXIMATE:
                return R.string.permission_approximate_primary;
            case DENIED:
                return R.string.permission_try_again;
            case PERMANENTLY_DENIED:
                return R.string.permission_denied_primary;
            case LOCATION_SERVICES_OFF:
                return R.string.permission_gps_off_primary;
            case NOTIFICATION:
                return R.string.permission_notification_primary;
            case BACKGROUND_OPT_IN:
            default:
                return R.string.permission_background_primary;
        }
    }

    @NonNull
    public static Dialog show(
            @NonNull Context context,
            @NonNull State state,
            @Nullable Runnable onPrimary,
            @Nullable Runnable onSecondary,
            @Nullable Runnable onDismiss) {
        DialogPermissionEducationBinding binding = DialogPermissionEducationBinding.inflate(
                LayoutInflater.from(context));
        binding.ivPermissionIcon.setImageResource(iconRes(state));
        binding.tvPermissionTitle.setText(titleRes(state));
        binding.tvPermissionBody.setText(bodyRes(state));
        binding.tvPermissionFallback.setText(fallbackRes(state));
        binding.btnPermissionSecondary.setText(secondaryRes(state));
        binding.btnPermissionPrimary.setText(primaryRes(state));

        Dialog dialog = new Dialog(context);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setContentView(binding.getRoot());
        dialog.setCancelable(true);
        dialog.setCanceledOnTouchOutside(true);

        final boolean[] handled = {false};
        binding.btnPermissionSecondary.setOnClickListener(v -> {
            handled[0] = true;
            dialog.dismiss();
            if (onSecondary != null) {
                onSecondary.run();
            }
        });
        binding.btnPermissionPrimary.setOnClickListener(v -> {
            handled[0] = true;
            dialog.dismiss();
            if (onPrimary != null) {
                onPrimary.run();
            }
        });
        if (onDismiss != null) {
            dialog.setOnDismissListener(d -> {
                if (!handled[0]) {
                    onDismiss.run();
                }
            });
        }
        dialog.show();
        applySheetWindow(context, dialog);
        return dialog;
    }

    private static void applySheetWindow(@NonNull Context context, @NonNull Dialog dialog) {
        Window window = dialog.getWindow();
        if (window == null) {
            return;
        }
        window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        DisplayMetrics metrics = context.getResources().getDisplayMetrics();
        int gutter = Math.round(16f * metrics.density) * 2;
        int maxWidth = Math.round(380f * metrics.density) + gutter;
        window.setLayout(Math.min(metrics.widthPixels, maxWidth),
                WindowManager.LayoutParams.WRAP_CONTENT);
        window.setGravity(Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        WindowManager.LayoutParams params = window.getAttributes();
        params.dimAmount = 0.4f;
        window.setAttributes(params);
    }
}
