package com.titandev.runtime.ui.corridor;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialogFragment;
import com.titandev.runtime.R;
import com.titandev.runtime.data.local.entity.BusEntity;
import com.titandev.runtime.databinding.SheetAddBusBinding;
import com.titandev.runtime.domain.Operator;
import com.titandev.runtime.domain.ServiceClass;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Bottom sheet for entering a bus or transport service and attaching it to the corridor being saved.
 * Emits a {@link androidx.fragment.app.FragmentResultListener} result bundle with primitive fields
 * so the caller can construct the Room entity after route creation.
 */
public class AddBusBottomSheet extends BottomSheetDialogFragment {

    public static final String RESULT_KEY = "add_bus_result";
    public static final String KEY_DISPLAY_NAME = "display_name";
    public static final String KEY_FLEET = "fleet_or_reg";
    public static final String KEY_OPERATOR = "operator";
    public static final String KEY_SERVICE_CLASS = "service_class";
    public static final String KEY_DEPARTURE_MINUTE = "departure_minute";
    public static final String KEY_NOTES = "notes";

    private static final String ARG_DISPLAY_NAME = "arg_display_name";
    private static final String ARG_FLEET = "arg_fleet";
    private static final String ARG_OPERATOR = "arg_operator";
    private static final String ARG_SERVICE_CLASS = "arg_service_class";
    private static final String ARG_DEPARTURE = "arg_departure";
    private static final String ARG_NOTES = "arg_notes";
    private static final String ARG_CORRIDOR_LABEL = "arg_corridor_label";

    private static final Pattern TIME_PATTERN =
            Pattern.compile("^(\\d{1,2}):(\\d{2})\\s*([apAP][mM])?$");

    private SheetAddBusBinding binding;

    public static AddBusBottomSheet newInstance(@Nullable BusEntity existing,
                                                @Nullable String corridorLabel) {
        AddBusBottomSheet sheet = new AddBusBottomSheet();
        Bundle args = new Bundle();
        if (existing != null) {
            args.putString(ARG_DISPLAY_NAME, existing.displayName);
            args.putString(ARG_FLEET, existing.fleetOrRegNumber);
            args.putString(ARG_OPERATOR, existing.operator.name());
            args.putString(ARG_SERVICE_CLASS, existing.serviceClass.name());
            if (existing.usualDepartureMinuteOfDay != null) {
                args.putString(ARG_DEPARTURE, formatDeparture(existing.usualDepartureMinuteOfDay));
            }
            args.putString(ARG_NOTES, existing.notes);
        }
        args.putString(ARG_CORRIDOR_LABEL, corridorLabel);
        sheet.setArguments(args);
        return sheet;
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        binding = SheetAddBusBinding.inflate(inflater, container, false);
        return binding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        final int baseBottomPadding = binding.getRoot().getPaddingBottom();
        ViewCompat.setOnApplyWindowInsetsListener(binding.getRoot(), (v, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(
                    v.getPaddingLeft(),
                    v.getPaddingTop(),
                    v.getPaddingRight(),
                    baseBottomPadding + bars.bottom);
            return insets;
        });
        ViewCompat.requestApplyInsets(binding.getRoot());

        Bundle args = getArguments();
        String corridorLabel = args != null ? args.getString(ARG_CORRIDOR_LABEL) : null;
        if (corridorLabel != null && !corridorLabel.trim().isEmpty()) {
            binding.tvBusCorridor.setText(corridorLabel.trim());
        } else {
            binding.tvBusCorridor.setText(R.string.add_bus_primary_corridor_unspecified);
        }

        binding.chipGroupOperator.check(R.id.chip_operator_ksrtc);
        binding.chipGroupService.check(R.id.chip_service_ord);

        if (args != null) {
            setTextIfPresent(binding.etBusName, args.getString(ARG_DISPLAY_NAME));
            setTextIfPresent(binding.etBusReg, args.getString(ARG_FLEET));
            setTextIfPresent(binding.etBusDeparture, args.getString(ARG_DEPARTURE));
            setTextIfPresent(binding.etBusNotes, args.getString(ARG_NOTES));

            String operatorName = args.getString(ARG_OPERATOR);
            if (operatorName != null) {
                try {
                    checkOperator(Operator.valueOf(operatorName));
                } catch (IllegalArgumentException ignored) {
                    // Keep default selection when a persisted value is unknown.
                }
            }
            String serviceName = args.getString(ARG_SERVICE_CLASS);
            if (serviceName != null) {
                try {
                    checkServiceClass(ServiceClass.valueOf(serviceName));
                } catch (IllegalArgumentException ignored) {
                    // Keep default selection when a persisted value is unknown.
                }
            }
        }

        binding.btnSaveBus.setOnClickListener(v -> saveBus());
    }

    @Override
    public void onStart() {
        super.onStart();
        View sheet = getView();
        if (sheet != null && sheet.getParent() instanceof View) {
            BottomSheetBehavior<View> behavior = BottomSheetBehavior.from((View) sheet.getParent());
            behavior.setState(BottomSheetBehavior.STATE_EXPANDED);
            behavior.setSkipCollapsed(true);
        }
    }

    private void saveBus() {
        binding.tilBusName.setError(null);
        binding.tilBusDeparture.setError(null);

        String displayName = textOf(binding.etBusName);
        if (displayName.isEmpty()) {
            binding.tilBusName.setError(getString(R.string.add_bus_name_required));
            binding.etBusName.requestFocus();
            return;
        }

        String departureText = textOf(binding.etBusDeparture);
        Integer departureMinute = null;
        if (!departureText.isEmpty()) {
            departureMinute = parseDepartureMinuteOfDay(departureText);
            if (departureMinute == null) {
                binding.tilBusDeparture.setError(getString(R.string.add_bus_departure_invalid));
                binding.etBusDeparture.requestFocus();
                return;
            }
        }

        Bundle result = new Bundle();
        result.putString(KEY_DISPLAY_NAME, displayName);
        String fleet = textOf(binding.etBusReg);
        result.putString(KEY_FLEET, fleet.isEmpty() ? null : fleet);
        result.putString(KEY_OPERATOR, selectedOperator().name());
        result.putString(KEY_SERVICE_CLASS, selectedServiceClass().name());
        result.putInt(KEY_DEPARTURE_MINUTE, departureMinute != null ? departureMinute : -1);
        String notes = textOf(binding.etBusNotes);
        result.putString(KEY_NOTES, notes.isEmpty() ? null : notes);

        getParentFragmentManager().setFragmentResult(RESULT_KEY, result);
        dismiss();
    }

    private Operator selectedOperator() {
        int checkedId = binding.chipGroupOperator.getCheckedChipId();
        if (checkedId == R.id.chip_operator_private) {
            return Operator.PRIVATE;
        }
        if (checkedId == R.id.chip_operator_other) {
            return Operator.OTHER;
        }
        return Operator.KSRTC;
    }

    private ServiceClass selectedServiceClass() {
        int checkedId = binding.chipGroupService.getCheckedChipId();
        if (checkedId == R.id.chip_service_fsls) {
            return ServiceClass.FSLS;
        }
        if (checkedId == R.id.chip_service_ls) {
            return ServiceClass.LS;
        }
        if (checkedId == R.id.chip_service_fp) {
            return ServiceClass.FP;
        }
        if (checkedId == R.id.chip_service_tt) {
            return ServiceClass.TT;
        }
        if (checkedId == R.id.chip_service_sf) {
            return ServiceClass.SF;
        }
        return ServiceClass.ORD;
    }

    private void checkOperator(@NonNull Operator operator) {
        int id;
        if (operator == Operator.PRIVATE) {
            id = R.id.chip_operator_private;
        } else if (operator == Operator.OTHER) {
            id = R.id.chip_operator_other;
        } else {
            id = R.id.chip_operator_ksrtc;
        }
        binding.chipGroupOperator.check(id);
    }

    private void checkServiceClass(@NonNull ServiceClass serviceClass) {
        int id;
        switch (serviceClass) {
            case FSLS:
                id = R.id.chip_service_fsls;
                break;
            case LS:
                id = R.id.chip_service_ls;
                break;
            case FP:
                id = R.id.chip_service_fp;
                break;
            case TT:
                id = R.id.chip_service_tt;
                break;
            case SF:
                id = R.id.chip_service_sf;
                break;
            case ORD:
            default:
                id = R.id.chip_service_ord;
                break;
        }
        binding.chipGroupService.check(id);
    }

    private static void setTextIfPresent(@NonNull EditText editText, @Nullable String value) {
        if (value != null && !value.isEmpty()) {
            editText.setText(value);
            editText.setSelection(editText.getText() != null ? editText.getText().length() : 0);
        }
    }

    @NonNull
    private static String textOf(@NonNull EditText editText) {
        return editText.getText() != null ? editText.getText().toString().trim() : "";
    }

    @Nullable
    static Integer parseDepartureMinuteOfDay(@NonNull String raw) {
        Matcher matcher = TIME_PATTERN.matcher(raw.trim());
        if (!matcher.matches()) {
            return null;
        }
        try {
            int hour = Integer.parseInt(matcher.group(1));
            int minute = Integer.parseInt(matcher.group(2));
            if (minute < 0 || minute > 59) {
                return null;
            }
            String meridiem = matcher.group(3);
            if (meridiem != null) {
                if (hour < 1 || hour > 12) {
                    return null;
                }
                boolean isPm = meridiem.toLowerCase(Locale.ROOT).equals("pm");
                hour = hour % 12 + (isPm ? 12 : 0);
            } else if (hour < 0 || hour > 23) {
                return null;
            }
            return hour * 60 + minute;
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    @NonNull
    static String formatDeparture(int minuteOfDay) {
        int clamped = Math.max(0, Math.min(23 * 60 + 59, minuteOfDay));
        return String.format(Locale.US, "%02d:%02d", clamped / 60, clamped % 60);
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        binding = null;
    }
}
