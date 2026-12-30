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
        DialogConfirmBinding binding = DialogConfirmBinding.inflate(
                android.view.LayoutInflater.from(context));
        binding.tvConfirmTitle.setText(title);
        binding.tvConfirmBody.setText(body);
        binding.btnConfirmCancel.setText(cancelLabel);
        binding.btnConfirmPositive.setText(positiveLabel);

        Dialog dialog = new Dialog(context);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setContentView(binding.getRoot());
        binding.btnConfirmCancel.setOnClickListener(v -> dialog.dismiss());
        binding.btnConfirmPositive.setOnClickListener(v -> {
            dialog.dismiss();
            onConfirm.run();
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
}
