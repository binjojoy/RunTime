package com.titandev.runtime.ui.widget;

import android.app.Dialog;
import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.widget.TextView;

import androidx.annotation.ColorRes;
import androidx.annotation.DrawableRes;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;

import com.titandev.runtime.R;
import com.titandev.runtime.databinding.DialogRuntimeSheetBinding;

/**
 * Shared RunTime contextual sheet dialog matching the final design prompt card:
 * bottom-anchored 380dp max width floating sheet with 28dp top / 22dp bottom corners,
 * surfaceContainer background, 32x4 handle, optional label/icon/meta, body copy, optional
 * surfaceContainerLow note and 48dp primary/secondary actions.
 *
 * <p>All copy and state triggers are supplied by real screen state; prototype state pickers
 * are never rendered.</p>
 */
public final class RunTimeSheetDialog {

    private RunTimeSheetDialog() {
    }

    @NonNull
    public static Builder builder(@NonNull Context context) {
        return new Builder(context);
    }

    public static final class Builder {
        private final Context context;
        @Nullable
        private String label;
        @ColorRes
        private int labelColorRes = R.color.rt_primary;
        @DrawableRes
        private int iconRes = 0;
        @ColorRes
        private int iconTintRes = R.color.rt_primary;
        @Nullable
        private String title;
        @Nullable
        private String meta;
        @Nullable
        private String body;
        @ColorRes
        private int bodyColorRes = R.color.rt_on_surface_variant;
        @Nullable
        private String note;
        @Nullable
        private String primaryLabel;
        @Nullable
        private Runnable primaryAction;
        private boolean primaryDestructive;
        @Nullable
        private String neutralLabel;
        @Nullable
        private Runnable neutralAction;
        @Nullable
        private String dangerLabel;
        @Nullable
        private Runnable dangerAction;
        @Nullable
        private String secondaryLabel;
        @Nullable
        private Runnable secondaryAction;
        @Nullable
        private String footerPrimaryLabel;
        @Nullable
        private Runnable footerPrimaryAction;
        private boolean footerPrimaryDestructive;
        @Nullable
        private String stackSecondaryLabel;
        @Nullable
        private Runnable stackSecondaryAction;
        @Nullable
        private String stackDangerLabel;
        @Nullable
        private Runnable stackDangerAction;
        @Nullable
        private Runnable onDismissAction;
        private boolean cancelable = true;
        private boolean cardStyle;

        private Builder(@NonNull Context context) {
            this.context = context;
        }

        @NonNull
        public Builder label(@Nullable String label) {
            this.label = label;
            return this;
        }

        @NonNull
        public Builder labelColorRes(@ColorRes int colorRes) {
            this.labelColorRes = colorRes;
            return this;
        }

        @NonNull
        public Builder icon(@DrawableRes int iconRes, @ColorRes int tintRes) {
            this.iconRes = iconRes;
            this.iconTintRes = tintRes;
            return this;
        }

        @NonNull
        public Builder title(@Nullable String title) {
            this.title = title;
            return this;
        }

        @NonNull
        public Builder meta(@Nullable String meta) {
            this.meta = meta;
            return this;
        }

        @NonNull
        public Builder body(@Nullable String body) {
            this.body = body;
            return this;
        }

        @NonNull
        public Builder bodyColorRes(@ColorRes int colorRes) {
            this.bodyColorRes = colorRes;
            return this;
        }

        @NonNull
        public Builder note(@Nullable String note) {
            this.note = note;
            return this;
        }

        @NonNull
        public Builder primary(@NonNull String label, @NonNull Runnable action) {
            this.primaryLabel = label;
            this.primaryAction = action;
            this.primaryDestructive = false;
            return this;
        }

        @NonNull
        public Builder destructivePrimary(@NonNull String label, @NonNull Runnable action) {
            this.primaryLabel = label;
            this.primaryAction = action;
            this.primaryDestructive = true;
            return this;
        }

        @NonNull
        public Builder neutral(@NonNull String label, @NonNull Runnable action) {
            this.neutralLabel = label;
            this.neutralAction = action;
            return this;
        }

        @NonNull
        public Builder danger(@NonNull String label, @NonNull Runnable action) {
            this.dangerLabel = label;
            this.dangerAction = action;
            return this;
        }

        @NonNull
        public Builder secondary(@NonNull String label, @NonNull Runnable action) {
            this.secondaryLabel = label;
            this.secondaryAction = action;
            return this;
        }

        @NonNull
        public Builder stackedSecondary(@NonNull String label, @NonNull Runnable action) {
            this.stackSecondaryLabel = label;
            this.stackSecondaryAction = action;
            return this;
        }

        @NonNull
        public Builder stackedDanger(@NonNull String label, @NonNull Runnable action) {
            this.stackDangerLabel = label;
            this.stackDangerAction = action;
            return this;
        }

        @NonNull
        public Builder cardStyle(boolean cardStyle) {
            this.cardStyle = cardStyle;
            return this;
        }

        @NonNull
        public Builder footerPrimary(@NonNull String label, @NonNull Runnable action) {
            this.footerPrimaryLabel = label;
            this.footerPrimaryAction = action;
            this.footerPrimaryDestructive = false;
            return this;
        }

        @NonNull
        public Builder footerDestructivePrimary(@NonNull String label, @NonNull Runnable action) {
            this.footerPrimaryLabel = label;
            this.footerPrimaryAction = action;
            this.footerPrimaryDestructive = true;
            return this;
        }

        @NonNull
        public Builder onDismiss(@Nullable Runnable action) {
            this.onDismissAction = action;
            return this;
        }

        @NonNull
        public Builder cancelable(boolean cancelable) {
            this.cancelable = cancelable;
            return this;
        }

        @NonNull
        public Dialog show() {
            DialogRuntimeSheetBinding binding = DialogRuntimeSheetBinding.inflate(
                    LayoutInflater.from(context));
            Dialog dialog = new Dialog(context);
            dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
            dialog.setContentView(binding.getRoot());
            dialog.setCancelable(cancelable);
            dialog.setCanceledOnTouchOutside(cancelable);

            final boolean[] actionHandled = {false};

            if (cardStyle) {
                binding.sheetContainer.setBackgroundResource(R.drawable.bg_profile_edit_dialog);
                binding.sheetHandle.setVisibility(View.GONE);
            }

            setOptionalText(binding.tvSheetLabel, label);
            if (label != null) {
                binding.tvSheetLabel.setTextColor(color(labelColorRes));
            }
            setOptionalText(binding.tvSheetTitle, title);
            setOptionalText(binding.tvSheetMeta, meta);
            if (title == null && meta == null) {
                binding.sheetHeaderRow.setVisibility(View.GONE);
            }
            if (iconRes != 0) {
                binding.ivSheetIcon.setImageResource(iconRes);
                binding.ivSheetIcon.setImageTintList(
                        android.content.res.ColorStateList.valueOf(color(iconTintRes)));
                binding.ivSheetIcon.setVisibility(View.VISIBLE);
            }
            setOptionalText(binding.tvSheetBody, body);
            binding.tvSheetBody.setTextColor(color(bodyColorRes));
            setOptionalText(binding.tvSheetNote, note);
            binding.tvSheetNote.setVisibility(note == null ? View.GONE : View.VISIBLE);

            if (primaryLabel != null) {
                binding.btnSheetPrimary.setVisibility(View.VISIBLE);
                binding.btnSheetPrimary.setText(primaryLabel);
                binding.btnSheetPrimary.setBackgroundResource(primaryDestructive
                        ? R.drawable.bg_action_error : R.drawable.bg_action_primary);
                binding.btnSheetPrimary.setTextColor(color(primaryDestructive
                        ? R.color.rt_on_error : R.color.rt_on_primary));
                binding.btnSheetPrimary.setOnClickListener(v -> {
                    actionHandled[0] = true;
                    dialog.dismiss();
                    if (primaryAction != null) {
                        primaryAction.run();
                    }
                });
            }

            if (stackSecondaryLabel != null) {
                binding.btnSheetStackSecondary.setVisibility(View.VISIBLE);
                binding.btnSheetStackSecondary.setText(stackSecondaryLabel);
                binding.btnSheetStackSecondary.setOnClickListener(v -> {
                    actionHandled[0] = true;
                    dialog.dismiss();
                    if (stackSecondaryAction != null) {
                        stackSecondaryAction.run();
                    }
                });
            }
            if (stackDangerLabel != null) {
                binding.btnSheetStackDanger.setVisibility(View.VISIBLE);
                binding.btnSheetStackDanger.setText(stackDangerLabel);
                binding.btnSheetStackDanger.setOnClickListener(v -> {
                    actionHandled[0] = true;
                    dialog.dismiss();
                    if (stackDangerAction != null) {
                        stackDangerAction.run();
                    }
                });
            }

            if (neutralLabel != null || dangerLabel != null) {
                binding.sheetStackedRow.setVisibility(View.VISIBLE);
                if (neutralLabel != null) {
                    binding.btnSheetNeutral.setVisibility(View.VISIBLE);
                    binding.btnSheetNeutral.setText(neutralLabel);
                    binding.btnSheetNeutral.setOnClickListener(v -> {
                        actionHandled[0] = true;
                        dialog.dismiss();
                        if (neutralAction != null) {
                            neutralAction.run();
                        }
                    });
                }
                if (dangerLabel != null) {
                    binding.btnSheetDanger.setVisibility(View.VISIBLE);
                    binding.btnSheetDanger.setText(dangerLabel);
                    binding.btnSheetDanger.setOnClickListener(v -> {
                        actionHandled[0] = true;
                        dialog.dismiss();
                        if (dangerAction != null) {
                            dangerAction.run();
                        }
                    });
                }
            }

            if (secondaryLabel != null || footerPrimaryLabel != null) {
                binding.sheetFooterRow.setVisibility(View.VISIBLE);
                if (secondaryLabel != null) {
                    binding.btnSheetSecondary.setVisibility(View.VISIBLE);
                    binding.btnSheetSecondary.setText(secondaryLabel);
                    binding.btnSheetSecondary.setOnClickListener(v -> {
                        actionHandled[0] = true;
                        dialog.dismiss();
                        if (secondaryAction != null) {
                            secondaryAction.run();
                        }
                    });
                }
                if (footerPrimaryLabel != null) {
                    binding.btnSheetFooterPrimary.setVisibility(View.VISIBLE);
                    binding.btnSheetFooterPrimary.setText(footerPrimaryLabel);
                    binding.btnSheetFooterPrimary.setBackgroundResource(
                            footerPrimaryDestructive
                                    ? R.drawable.bg_action_error : R.drawable.bg_action_primary);
                    binding.btnSheetFooterPrimary.setTextColor(color(footerPrimaryDestructive
                            ? R.color.rt_on_error : R.color.rt_on_primary));
                    binding.btnSheetFooterPrimary.setOnClickListener(v -> {
                        actionHandled[0] = true;
                        dialog.dismiss();
                        if (footerPrimaryAction != null) {
                            footerPrimaryAction.run();
                        }
                    });
                }
            }

            if (onDismissAction != null) {
                dialog.setOnDismissListener(d -> {
                    if (!actionHandled[0]) {
                        onDismissAction.run();
                    }
                });
            }

            dialog.show();
            Window window = dialog.getWindow();
            if (window != null) {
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
            return dialog;
        }

        private int color(@ColorRes int res) {
            return ContextCompat.getColor(context, res);
        }

        private static void setOptionalText(@NonNull TextView view, @Nullable String text) {
            if (text == null || text.isEmpty()) {
                view.setVisibility(View.GONE);
                return;
            }
            view.setText(text);
            view.setVisibility(View.VISIBLE);
        }
    }
}
