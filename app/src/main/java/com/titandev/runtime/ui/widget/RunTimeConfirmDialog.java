package com.titandev.runtime.ui.widget;

import android.app.Dialog;
import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.Window;
import android.view.WindowManager;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.titandev.runtime.R;
import com.titandev.runtime.databinding.DialogConfirmBinding;
import com.titandev.runtime.databinding.DialogDiscardConfirmBinding;

/**
 * Shared local confirmation dialog matching the RunTime Sage modal contract: 24dp rounded
 * surface_container card, bottom-aligned, 380dp max width, dimmed scrim and clear cancel/confirm
 * actions. Used by Settings and Developer diagnostics destructive confirmations.
 */
public final class RunTimeConfirmDialog {

    private RunTimeConfirmDialog() {
    }

    @NonNull
    public static Dialog show(
            @NonNull Context context,
            @NonNull String title,
            @NonNull String body,
            @NonNull String cancelLabel,
            @NonNull String positiveLabel,
            @NonNull Runnable onConfirm) {
        return show(context, title, body, cancelLabel, positiveLabel, onConfirm, null);
    }

    /**
     * Same confirmation dialog with an optional cancel callback invoked when dismissed without
     * confirming (cancel button, back press or outside tap).
     */
    @NonNull
    public static Dialog show(
            @NonNull Context context,
            @NonNull String title,
            @NonNull String body,
            @NonNull String cancelLabel,
            @NonNull String positiveLabel,
            @NonNull Runnable onConfirm,
            @Nullable Runnable onCancel) {
        DialogConfirmBinding binding = DialogConfirmBinding.inflate(
                android.view.LayoutInflater.from(context));
        binding.tvConfirmTitle.setText(title);
        binding.tvConfirmBody.setText(body);
        binding.btnConfirmCancel.setText(cancelLabel);
        binding.btnConfirmPositive.setText(positiveLabel);

        final boolean[] confirmed = {false};
        Dialog dialog = new Dialog(context);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setContentView(binding.getRoot());
        binding.btnConfirmCancel.setOnClickListener(v -> dialog.dismiss());
        binding.btnConfirmPositive.setOnClickListener(v -> {
            confirmed[0] = true;
            dialog.dismiss();
            onConfirm.run();
        });
        dialog.setOnDismissListener(d -> {
            if (!confirmed[0] && onCancel != null) {
                onCancel.run();
            }
        });
        dialog.show();

        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            DisplayMetrics metrics = context.getResources().getDisplayMetrics();
            int outerPadding = Math.round(16f * metrics.density) * 2;
            int maxWidth = Math.round(380f * metrics.density) + outerPadding;
            int width = Math.min(metrics.widthPixels, maxWidth);
            window.setLayout(Math.max(0, width), WindowManager.LayoutParams.WRAP_CONTENT);
            window.setGravity(Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
            window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            WindowManager.LayoutParams params = window.getAttributes();
            params.dimAmount = 0.4f;
            window.setAttributes(params);
        }
        return dialog;
    }

    /**
     * Centered destructive confirmation card matching the final recovery discard modal:
     * 22dp rounded surface card, 360dp max width, title-md/body-sm copy, text "Keep" action
     * and red filled destructive confirmation. Used before discarding an interrupted trip.
     */
    @NonNull
    public static Dialog showDiscardCard(
            @NonNull Context context,
            @NonNull String title,
            @NonNull String body,
            @NonNull String keepLabel,
            @NonNull String confirmLabel,
            @NonNull Runnable onConfirm,
            @Nullable Runnable onDismissWithoutConfirm) {
        DialogDiscardConfirmBinding binding = DialogDiscardConfirmBinding.inflate(
                android.view.LayoutInflater.from(context));
        binding.tvDiscardTitle.setText(title);
        binding.tvDiscardBody.setText(body);
        binding.btnDiscardKeep.setText(keepLabel);
        binding.btnDiscardConfirm.setText(confirmLabel);

        final boolean[] confirmed = {false};
        Dialog dialog = new Dialog(context);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setContentView(binding.getRoot());
        dialog.setCancelable(true);
        dialog.setCanceledOnTouchOutside(true);
        binding.btnDiscardKeep.setOnClickListener(v -> dialog.dismiss());
        binding.btnDiscardConfirm.setOnClickListener(v -> {
            confirmed[0] = true;
            dialog.dismiss();
            onConfirm.run();
        });
        dialog.setOnDismissListener(d -> {
            if (!confirmed[0] && onDismissWithoutConfirm != null) {
                onDismissWithoutConfirm.run();
            }
        });
        dialog.show();

        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            DisplayMetrics metrics = context.getResources().getDisplayMetrics();
            int outerPadding = Math.round(16f * metrics.density) * 2;
            int maxWidth = Math.round(360f * metrics.density) + outerPadding;
            int width = Math.min(metrics.widthPixels, maxWidth);
            window.setLayout(Math.max(0, width), WindowManager.LayoutParams.WRAP_CONTENT);
            window.setGravity(Gravity.CENTER);
            window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            WindowManager.LayoutParams params = window.getAttributes();
            params.dimAmount = 0.4f;
            window.setAttributes(params);
        }
        return dialog;
    }
}
