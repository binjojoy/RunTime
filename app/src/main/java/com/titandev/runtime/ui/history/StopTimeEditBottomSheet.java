package com.titandev.runtime.ui.history;

import android.app.TimePickerDialog;
import android.content.Context;
import android.os.Bundle;
import android.text.format.DateFormat;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.recyclerview.widget.LinearLayoutManager;

import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialogFragment;
import com.titandev.runtime.R;
import com.titandev.runtime.RunTimeApplication;
import com.titandev.runtime.data.local.AppDatabase;
import com.titandev.runtime.data.local.AppExecutors;
import com.titandev.runtime.data.local.StopTimeEditRepository;
import com.titandev.runtime.data.local.entity.StopEntity;
import com.titandev.runtime.data.local.entity.StopTimeLogEntity;
import com.titandev.runtime.data.local.entity.TripEntity;
import com.titandev.runtime.data.map.MapProvider;
import com.titandev.runtime.data.map.MapResult;
import com.titandev.runtime.data.map.PlaceCandidate;
import com.titandev.runtime.databinding.SheetEditStopTimeBinding;
import com.titandev.runtime.domain.HaltReason;
import com.titandev.runtime.domain.ManualStopPlacement;
import com.titandev.runtime.domain.StopCoordinatePolicy;
import com.titandev.runtime.domain.StopTimeEditRules;
import com.titandev.runtime.ui.corridor.PlaceCandidateAdapter;

import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;

/**
 * Bottom sheet for manually correcting a recorded stop's actual reach/leave times, halt reason
 * and stop location.
 *
 * <p>Times are edited through local time-of-day pickers while keeping the stop's local calendar
 * date. Saving persists the trip and stop log in one Room transaction, marks the log as manually
 * edited and recalculates affected dwell, duration and destination arrival status. A selected
 * location correction is stored on that log only and never mutates the shared stop row.</p>
 */
public class StopTimeEditBottomSheet extends BottomSheetDialogFragment {

    public static final String RESULT_KEY = "stop_time_edit_result";
    public static final String RESULT_APPLIED = "applied";

    private static final String ARG_TRIP_ID = "arg_trip_id";
    private static final String ARG_LOG_ID = "arg_log_id";

    private SheetEditStopTimeBinding binding;
    private PlaceCandidateAdapter locationAdapter;

    private long tripId = -1L;
    private long logId = -1L;
    private long reachMillis;
    private long leaveMillis;
    @NonNull
    private HaltReason selectedHaltReason = HaltReason.NONE;
    @Nullable
    private PlaceCandidate selectedLocation;
    private boolean loaded;
    private boolean saving;
    private int locationSearchGeneration;

    public static StopTimeEditBottomSheet newInstance(long tripId, long logId) {
        StopTimeEditBottomSheet sheet = new StopTimeEditBottomSheet();
        Bundle args = new Bundle();
        args.putLong(ARG_TRIP_ID, tripId);
        args.putLong(ARG_LOG_ID, logId);
        sheet.setArguments(args);
        return sheet;
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        binding = SheetEditStopTimeBinding.inflate(inflater, container, false);
        return binding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        binding.btnEditStopCancel.setOnClickListener(v -> dismiss());
        binding.btnEditReach.setOnClickListener(v -> showTimePicker(false));
        binding.btnEditLeave.setOnClickListener(v -> showTimePicker(true));
        binding.btnEditStopSave.setOnClickListener(v -> saveEdit());
        binding.btnEditStopLocationToggle.setOnClickListener(v -> toggleLocationSearch());
        binding.btnEditStopLocationSearch.setOnClickListener(v -> searchLocation());
        binding.etEditStopLocationQuery.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                searchLocation();
                return true;
            }
            return false;
        });
        binding.chipGroupEditHalt.setOnCheckedStateChangeListener((group, checkedIds) -> {
            int checkedId = checkedIds.isEmpty() ? R.id.chipHaltNone : checkedIds.get(0);
            selectedHaltReason = haltReasonForChip(checkedId);
        });

        locationAdapter = new PlaceCandidateAdapter(candidate -> {
            selectedLocation = candidate;
            renderSelectedLocation();
            binding.tvEditStopLocationStatus.setVisibility(View.GONE);
            binding.rvEditStopLocationResults.setVisibility(View.GONE);
            clearMessage();
        });
        binding.rvEditStopLocationResults.setLayoutManager(
                new LinearLayoutManager(requireContext()));
        binding.rvEditStopLocationResults.setAdapter(locationAdapter);

        final int baseBottomPadding = binding.editStopRoot.getPaddingBottom();
        ViewCompat.setOnApplyWindowInsetsListener(binding.editStopRoot, (v, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(
                    v.getPaddingLeft(),
                    v.getPaddingTop(),
                    v.getPaddingRight(),
                    baseBottomPadding + bars.bottom);
            return insets;
        });

        tripId = getArguments() != null ? getArguments().getLong(ARG_TRIP_ID, -1L) : -1L;
        logId = getArguments() != null ? getArguments().getLong(ARG_LOG_ID, -1L) : -1L;
        if (tripId <= 0L || logId <= 0L) {
            showMissing();
            return;
        }
        loadStop();
    }

    @Override
    public void onStart() {
        super.onStart();
        if (getDialog() != null) {
            View sheet = getDialog().findViewById(com.google.android.material.R.id.design_bottom_sheet);
            if (sheet != null) {
                BottomSheetBehavior<View> behavior = BottomSheetBehavior.from(sheet);
                behavior.setSkipCollapsed(true);
                behavior.setState(BottomSheetBehavior.STATE_EXPANDED);
            }
        }
    }

    private void loadStop() {
        RunTimeApplication app =
                (RunTimeApplication) requireContext().getApplicationContext();
        AppDatabase db = app.getDatabase();
        AppExecutors executors = app.getExecutors();
        final long tripIdSnapshot = tripId;
        final long logIdSnapshot = logId;
        executors.diskIO().execute(() -> {
            TripEntity trip = db.tripDao().getByIdSync(tripIdSnapshot);
            StopTimeLogEntity log = db.stopTimeLogDao().getByIdSync(logIdSnapshot);
            if (trip == null || log == null || log.tripId != tripIdSnapshot) {
                executors.mainThread().execute(this::showMissing);
                return;
            }
            StopEntity stop = db.stopDao().getByIdSync(log.stopId);
            String stopName = StopTimeEditRepository.loadStopDisplayName(db, log);
            final long tripStart = trip.getDisplayStartMillis();
            final long initialReach = firstPositive(
                    log.actualReachMillis,
                    log.livePredictedReachMillis != null ? log.livePredictedReachMillis : 0L,
                    log.predictedReachMillis,
                    tripStart,
                    System.currentTimeMillis());
            final long initialLeave = firstPositive(
                    log.actualLeaveMillis,
                    log.livePredictedLeaveMillis != null ? log.livePredictedLeaveMillis : 0L,
                    log.predictedLeaveMillis,
                    initialReach);
            final HaltReason initialHalt = log.haltReason != null
                    ? log.haltReason : HaltReason.NONE;

            executors.mainThread().execute(() -> {
                if (binding == null || !isAdded()) {
                    return;
                }
                loaded = true;
                reachMillis = initialReach;
                leaveMillis = initialLeave;
                selectedHaltReason = initialHalt;
                binding.tvEditStopTitle.setText(getString(
                        R.string.history_stop_edit_title_format, stopName));
                binding.chipGroupEditHalt.check(chipIdForHalt(initialHalt));
                updateTimeButtons();
                renderCurrentLocation(log, stop, stopName);
            });
        });
    }

    private static long firstPositive(long... values) {
        for (long value : values) {
            if (value > 0L) {
                return value;
            }
        }
        return System.currentTimeMillis();
    }

    private void renderCurrentLocation(
            @Nullable StopTimeLogEntity log,
            @Nullable StopEntity stop,
            @NonNull String stopName) {
        if (binding == null) {
            return;
        }
        if (StopTimeEditRules.hasLogLocationCorrection(log)) {
            double latitude = log.correctedLatitude;
            double longitude = log.correctedLongitude;
            binding.tvEditStopLocation.setText(getString(
                    R.string.history_stop_location_corrected_format,
                    ManualStopPlacement.formatSelectedLocation(
                            stopName, latitude, longitude)));
        } else if (stop != null) {
            StopCoordinatePolicy.Quality quality = StopCoordinatePolicy.classify(
                    stop.hasCoordinates,
                    stop.latitude,
                    stop.longitude,
                    stop.coordinateStatus);
            if (quality == StopCoordinatePolicy.Quality.MAPPED
                    || quality == StopCoordinatePolicy.Quality.APPROXIMATE
                    || quality == StopCoordinatePolicy.Quality.CONFLICT) {
                String formatted = ManualStopPlacement.formatSelectedLocation(
                        stopName, stop.latitude, stop.longitude);
                int formatRes;
                if (quality == StopCoordinatePolicy.Quality.APPROXIMATE) {
                    formatRes = R.string.history_stop_location_current_approximate_format;
                } else if (quality == StopCoordinatePolicy.Quality.CONFLICT) {
                    formatRes = R.string.history_stop_location_current_confirmation_format;
                } else {
                    formatRes = R.string.history_stop_location_current_format;
                }
                binding.tvEditStopLocation.setText(getString(formatRes, formatted));
            } else {
                binding.tvEditStopLocation.setText(R.string.history_stop_location_missing);
            }
        } else {
            binding.tvEditStopLocation.setText(R.string.history_stop_location_missing);
        }
    }

    private void renderSelectedLocation() {
        if (binding == null || selectedLocation == null) {
            return;
        }
        String label = selectedLocation.shortName != null
                && !selectedLocation.shortName.trim().isEmpty()
                ? selectedLocation.shortName.trim() : selectedLocation.displayName;
        binding.tvEditStopLocation.setText(getString(
                R.string.history_stop_location_selected_format,
                label,
                selectedLocation.latitude,
                selectedLocation.longitude));
    }

    private void updateTimeButtons() {
        if (binding == null) {
            return;
        }
        binding.btnEditReach.setText(HistoryFormats.time(reachMillis));
        binding.btnEditLeave.setText(HistoryFormats.time(leaveMillis));
    }

    private void showTimePicker(boolean leave) {
        if (binding == null) {
            return;
        }
        final boolean editingLeave = leave;
        long base = editingLeave ? leaveMillis : reachMillis;
        if (base <= 0L) {
            base = System.currentTimeMillis();
        }
        final long baseSnapshot = base;
        ZonedDateTime zoned =
                Instant.ofEpochMilli(baseSnapshot).atZone(ZoneId.systemDefault());
        TimePickerDialog dialog = new TimePickerDialog(
                requireContext(),
                (view, hourOfDay, minute) -> {
                    long updated = StopTimeEditRules.withLocalTimeOfDay(
                            baseSnapshot, hourOfDay, minute, ZoneId.systemDefault());
                    if (editingLeave) {
                        leaveMillis = updated;
                    } else {
                        reachMillis = updated;
                    }
                    clearMessage();
                    updateTimeButtons();
                },
                zoned.getHour(),
                zoned.getMinute(),
                DateFormat.is24HourFormat(requireContext()));
        dialog.show();
    }

    private void toggleLocationSearch() {
        if (binding == null) {
            return;
        }
        boolean show = binding.editStopLocationSearchContainer.getVisibility() != View.VISIBLE;
        binding.editStopLocationSearchContainer.setVisibility(show ? View.VISIBLE : View.GONE);
    }

    private void searchLocation() {
        if (binding == null || !loaded) {
            return;
        }
        String query = binding.etEditStopLocationQuery.getText() != null
                ? binding.etEditStopLocationQuery.getText().toString().trim() : "";
        final int requestGeneration = ++locationSearchGeneration;
        if (query.isEmpty()) {
            showLocationStatus(getString(R.string.manual_stop_search_query_required));
            binding.rvEditStopLocationResults.setVisibility(View.GONE);
            binding.btnEditStopLocationSearch.setEnabled(true);
            return;
        }
        clearMessage();
        binding.btnEditStopLocationSearch.setEnabled(false);
        showLocationStatus(getString(R.string.history_stop_location_searching));
        binding.rvEditStopLocationResults.setVisibility(View.GONE);

        RunTimeApplication app =
                (RunTimeApplication) requireContext().getApplicationContext();
        final MapProvider mapProvider = app.getMapProvider();
        final AppExecutors executors = app.getExecutors();
        final Double biasLat = null;
        final Double biasLon = null;
        executors.networkIO().execute(() -> {
            MapResult<List<PlaceCandidate>> result =
                    mapProvider.searchPlaces(query, biasLat, biasLon);
            executors.mainThread().execute(() -> {
                if (binding == null || !isAdded()
                        || requestGeneration != locationSearchGeneration) {
                    return;
                }
                binding.btnEditStopLocationSearch.setEnabled(true);
                if (result.isSuccess() && result.data != null) {
                    if (result.data.isEmpty()) {
                        showLocationStatus(getString(
                                R.string.history_stop_location_no_results));
                        binding.rvEditStopLocationResults.setVisibility(View.GONE);
                    } else {
                        binding.tvEditStopLocationStatus.setVisibility(View.GONE);
                        locationAdapter.submitList(new java.util.ArrayList<>(result.data));
                        binding.rvEditStopLocationResults.setVisibility(View.VISIBLE);
                    }
                } else {
                    showLocationStatus(getString(R.string.history_stop_location_search_failed));
                    binding.rvEditStopLocationResults.setVisibility(View.GONE);
                }
            });
        });
    }

    private void showLocationStatus(@NonNull String message) {
        if (binding == null) {
            return;
        }
        binding.tvEditStopLocationStatus.setVisibility(View.VISIBLE);
        binding.tvEditStopLocationStatus.setText(message);
    }

    private void saveEdit() {
        if (binding == null || !loaded || saving) {
            return;
        }
        clearMessage();
        if (reachMillis <= 0L) {
            showError(R.string.history_stop_edit_invalid_reach);
            return;
        }
        if (leaveMillis <= 0L) {
            showError(R.string.history_stop_edit_invalid_leave);
            return;
        }
        if (leaveMillis < reachMillis) {
            showError(R.string.history_stop_edit_leave_before_reach);
            return;
        }
        final Double selectedLat = selectedLocation != null
                ? selectedLocation.latitude : null;
        final Double selectedLon = selectedLocation != null
                ? selectedLocation.longitude : null;
        if (selectedLocation != null && !ManualStopPlacement.isValidCoordinate(
                selectedLocation.latitude, selectedLocation.longitude)) {
            showError(R.string.history_stop_location_invalid);
            return;
        }
        saving = true;
        binding.btnEditStopSave.setEnabled(false);

        RunTimeApplication app =
                (RunTimeApplication) requireContext().getApplicationContext();
        AppDatabase db = app.getDatabase();
        AppExecutors executors = app.getExecutors();
        final long tripIdSnapshot = tripId;
        final long logIdSnapshot = logId;
        final long reachSnapshot = reachMillis;
        final long leaveSnapshot = leaveMillis;
        final HaltReason haltSnapshot = selectedHaltReason;

        executors.diskIO().execute(() -> {
            StopTimeEditRepository.EditResult result = StopTimeEditRepository.applyEdit(
                    db,
                    tripIdSnapshot,
                    logIdSnapshot,
                    reachSnapshot,
                    leaveSnapshot,
                    haltSnapshot,
                    selectedLat,
                    selectedLon);
            executors.mainThread().execute(() -> {
                if (binding == null || !isAdded()) {
                    return;
                }
                saving = false;
                binding.btnEditStopSave.setEnabled(true);
                if (result == StopTimeEditRepository.EditResult.APPLIED) {
                    Bundle resultBundle = new Bundle();
                    resultBundle.putBoolean(RESULT_APPLIED, true);
                    getParentFragmentManager().setFragmentResult(RESULT_KEY, resultBundle);
                    Context context = requireContext().getApplicationContext();
                    Toast.makeText(context, R.string.history_stop_edit_saved,
                            Toast.LENGTH_SHORT).show();
                    dismissAllowingStateLoss();
                    return;
                }
                showError(messageForResult(result));
            });
        });
    }

    private void showError(@NonNull String message) {
        if (binding == null) {
            return;
        }
        binding.tvEditStopMessage.setVisibility(View.VISIBLE);
        binding.tvEditStopMessage.setText(message);
    }

    private void showError(int messageRes) {
        if (!isAdded()) {
            return;
        }
        showError(getString(messageRes));
    }

    private void clearMessage() {
        if (binding == null) {
            return;
        }
        binding.tvEditStopMessage.setVisibility(View.GONE);
        binding.tvEditStopMessage.setText("");
    }

    @NonNull
    private String messageForResult(@NonNull StopTimeEditRepository.EditResult result) {
        switch (result) {
            case INVALID_REACH:
                return getString(R.string.history_stop_edit_invalid_reach);
            case INVALID_LEAVE:
                return getString(R.string.history_stop_edit_invalid_leave);
            case LEAVE_BEFORE_REACH:
                return getString(R.string.history_stop_edit_leave_before_reach);
            case INVALID_LOCATION:
                return getString(R.string.history_stop_location_invalid);
            case MISSING_TRIP_OR_LOG:
                return getString(R.string.history_stop_edit_missing);
            case FAILED:
            default:
                return getString(R.string.history_stop_edit_failed);
        }
    }

    private void showMissing() {
        loaded = false;
        if (binding == null) {
            return;
        }
        binding.tvEditStopTitle.setText(R.string.history_stop_edit_missing);
        binding.btnEditStopSave.setEnabled(false);
        showError(R.string.history_stop_edit_missing);
    }

    private static int chipIdForHalt(@NonNull HaltReason reason) {
        switch (reason) {
            case BOARDING_DWELL:
                return R.id.chipHaltBoarding;
            case TRAFFIC_BLOCK:
                return R.id.chipHaltTraffic;
            case UNEXPECTED_HALT:
                return R.id.chipHaltUnexpected;
            case NONE:
            default:
                return R.id.chipHaltNone;
        }
    }

    @NonNull
    private static HaltReason haltReasonForChip(int checkedId) {
        if (checkedId == R.id.chipHaltBoarding) {
            return HaltReason.BOARDING_DWELL;
        }
        if (checkedId == R.id.chipHaltTraffic) {
            return HaltReason.TRAFFIC_BLOCK;
        }
        if (checkedId == R.id.chipHaltUnexpected) {
            return HaltReason.UNEXPECTED_HALT;
        }
        return HaltReason.NONE;
    }

    @Override
    public void onDestroyView() {
        locationSearchGeneration++;
        super.onDestroyView();
        binding = null;
        locationAdapter = null;
    }
}
