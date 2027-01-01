package com.titandev.runtime.ui.corridor;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.gson.Gson;
import com.titandev.runtime.data.local.entity.BusEntity;
import com.titandev.runtime.data.local.entity.RouteEntity;
import com.titandev.runtime.data.map.CorridorStop;
import com.titandev.runtime.data.map.FetchedCorridor;
import com.titandev.runtime.data.map.PlaceCandidate;
import com.titandev.runtime.data.seed.SavedRouteSeed;
import com.titandev.runtime.domain.Operator;
import com.titandev.runtime.domain.ServiceClass;
import com.titandev.runtime.domain.StopCoordinatePolicy;
import com.titandev.runtime.domain.StopType;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

/**
 * Retained editor state shared between {@link AddCorridorActivity} instances and the
 * configuration-change ViewModel.
 *
 * <p>Add mode holds an unsaved draft that is never written to Room until the user explicitly
 * saves. Configuration changes retain the full in-memory state (including corridor geometry)
 * through the ViewModel; process recreation serializes only compact draft fields (endpoint
 * candidates, edited stops, pending bus draft and retry/validation flags) without route geometry.
 * Saved-route edit mode stays separate: it reloads the durable route from Room after process
 * recreation.</p>
 */
public final class CorridorEditorState {

    public enum RetryAction {
        NONE,
        FETCH,
        SAVE,
        CHECK_SAVE,
        AUTOCOMPLETE_ORIGIN,
        AUTOCOMPLETE_DEST
    }

    public enum CorridorSource {
        NONE,
        ONLINE_FETCH,
        CATALOGUE
    }

    private static final int SAVED_DRAFT_VERSION = 1;
    private static final Gson GSON = new Gson();

    // Session / mode
    public boolean initialized = false;
    public boolean isEditMode = false;
    /**
     * True only for an unsaved catalogue route opened with edit semantics. Durable saved-route
     * edit mode keeps this false and is always reloaded from Room instead of the draft Bundle.
     */
    public boolean isUnsavedEditDraft = false;
    @Nullable
    public String editRouteId;
    @Nullable
    public RouteEntity editingRoute;
    public boolean isLoadingRoute = false;
    public boolean editLoadFailed = false;
    public boolean routeInUse = false;
    public boolean historyLocked = false;

    // Add-mode draft (persisted compactly for process recreation)
    @Nullable
    public PlaceCandidate selectedOrigin;
    @Nullable
    public PlaceCandidate selectedDestination;
    /**
     * Endpoints that produced the retained corridor geometry. Used after process recreation to
     * decide whether a refreshed online route should preserve user-edited stops (same endpoint
     * pair) or replace them (the user picked a different route).
     */
    @Nullable
    public PlaceCandidate corridorOrigin;
    @Nullable
    public PlaceCandidate corridorDestination;
    @NonNull
    public String originQuery = "";
    @NonNull
    public String destinationQuery = "";
    @NonNull
    public List<CorridorStop> stops = new ArrayList<>();
    @Nullable
    public BusEntity pendingBus;
    @NonNull
    public List<String> pendingBusRouteIds = new ArrayList<>();
    @Nullable
    public String draftRouteId;
    @Nullable
    public String selectedCatalogueRouteId;
    @Nullable
    public String catalogueSearchQuery = "";
    public boolean catalogueOpen = false;
    @NonNull
    public CorridorSource corridorSource = CorridorSource.NONE;
    public boolean hasFetchedCorridor = false;
    public boolean geometryNeedsRefresh = false;
    public boolean pendingCatalogueGeometryRestore = false;
    public boolean fetchInterrupted = false;
    public boolean lastFetchNoRoute = false;
    public boolean lastFetchNoStops = false;
    public boolean pendingDegradedSave = false;
    public boolean savedWithDegradedGeometry = false;
    public boolean lastFailureWasOffline = false;
    @NonNull
    public RetryAction retryAction = RetryAction.NONE;
    @Nullable
    public String lastMapFailureStatus;
    public boolean saveFailed = false;
    public boolean saveFailedConflict = false;
    public boolean saveFailedInUse = false;
    @Nullable
    public String saveErrorMessage;
    /** A save was in flight when the process stopped; its outcome must be checked in Room. */
    public boolean saveRecoveryPending = false;

    // In-memory state retained across configuration changes (not persisted in the Bundle)
    @Nullable
    public FetchedCorridor fetchedCorridor;
    @Nullable
    public SavedRouteSeed.Document savedRouteDocument;
    public boolean catalogueLoading = false;
    public boolean catalogueLoadFailed = false;
    public boolean isFetching = false;
    public int fetchGeneration = 0;
    public boolean isSaving = false;
    public boolean saveSucceeded = false;
    public boolean saveResultDegraded = false;
    @Nullable
    public String saveSuccessLabel;
    public int saveSuccessStopCount = 0;
    public boolean checkingCommittedSave = false;
    public boolean committedSaveCheckRunning = false;
    public boolean committedSaveUnverified = false;
    /** One-shot user notice raised by a background operation, shown by the attached Activity. */
    @Nullable
    public String pendingNoticeMessage;
    public boolean pendingNoticeLong = false;
    public int routeLoadGeneration = 0;
    public int activeRequests = 0;
    public boolean requestInFlight = false;

    public int autocompleteGeneration = 0;
    public boolean autocompleteForOrigin = true;
    public boolean autocompleteInFlight = false;
    public boolean autocompleteVisible = false;
    public boolean autocompleteIsError = false;
    @Nullable
    public String autocompleteStatus;
    @NonNull
    public List<PlaceCandidate> autocompleteResults = new ArrayList<>();
    public boolean autocompleteResultsForOrigin = true;

    public CorridorEditorState() {
    }

    /**
     * Starts a fresh unsaved add-mode draft with a stable client-side route id. The id is only
     * used when the user explicitly saves, so it can be retained across recreation without
     * writing unsaved data into Room.
     */
    public void initAddDraft(boolean openCatalogue) {
        initialized = true;
        isEditMode = false;
        isUnsavedEditDraft = false;
        editRouteId = null;
        corridorOrigin = null;
        corridorDestination = null;
        catalogueOpen = openCatalogue;
        draftRouteId = UUID.randomUUID().toString();
    }

    /**
     * Starts a durable saved-route edit session. The route itself is reloaded from Room by the
     * Activity; this only records the edit target.
     */
    public void initEditRoute(@NonNull String routeId) {
        initialized = true;
        isEditMode = true;
        isUnsavedEditDraft = false;
        editRouteId = routeId;
        draftRouteId = null;
        selectedCatalogueRouteId = null;
        isLoadingRoute = true;
        editLoadFailed = false;
        fetchedCorridor = null;
        editingRoute = null;
        selectedOrigin = null;
        selectedDestination = null;
        corridorOrigin = null;
        corridorDestination = null;
        originQuery = "";
        destinationQuery = "";
        catalogueSearchQuery = "";
        catalogueOpen = false;
        pendingBus = null;
        pendingBusRouteIds = new ArrayList<>();
        stops = new ArrayList<>();
        pendingDegradedSave = false;
        savedWithDegradedGeometry = false;
        isFetching = false;
        lastFetchNoRoute = false;
        lastFetchNoStops = false;
        routeInUse = false;
        historyLocked = false;
        geometryNeedsRefresh = false;
        pendingCatalogueGeometryRestore = false;
        fetchInterrupted = false;
        retryAction = RetryAction.NONE;
        lastMapFailureStatus = null;
        lastFailureWasOffline = false;
        saveFailed = false;
        saveFailedConflict = false;
        saveFailedInUse = false;
        saveErrorMessage = null;
        isSaving = false;
        saveSucceeded = false;
        checkingCommittedSave = false;
        committedSaveUnverified = false;
        saveRecoveryPending = false;
        hasFetchedCorridor = false;
        corridorSource = CorridorSource.NONE;
    }

    public void setStops(@Nullable List<CorridorStop> updated) {
        List<CorridorStop> copy = new ArrayList<>();
        if (updated != null) {
            for (CorridorStop stop : updated) {
                if (stop != null) {
                    copy.add(stop);
                }
            }
        }
        stops = copy;
    }

    /**
     * Marks that an online fetch produced corridor geometry. Stops already edited by the user
     * remain in {@link #stops}; callers reconcile them with the new geometry when needed.
     */
    public void applyFetchedCorridor(@NonNull FetchedCorridor corridor,
                                     @NonNull CorridorSource source) {
        fetchedCorridor = corridor;
        setCorridorEndpoints(corridor.origin, corridor.destination);
        hasFetchedCorridor = true;
        geometryNeedsRefresh = false;
        pendingCatalogueGeometryRestore = false;
        fetchInterrupted = false;
        corridorSource = source;
        lastFetchNoRoute = false;
        lastFetchNoStops = corridor.orderedStops.isEmpty();
    }

    /**
     * Applies a refetched geometry after process recreation without replacing user-authored stop
     * edits. The stored stop order/edits are kept and only progress metadata is refreshed.
     */
    public void applyRecoveredGeometry(@NonNull FetchedCorridor corridor) {
        fetchedCorridor = corridor;
        setCorridorEndpoints(corridor.origin, corridor.destination);
        hasFetchedCorridor = true;
        geometryNeedsRefresh = false;
        pendingCatalogueGeometryRestore = false;
        fetchInterrupted = false;
        corridorSource = CorridorSource.ONLINE_FETCH;
        lastFetchNoRoute = false;
        lastFetchNoStops = stops.isEmpty();
        if (selectedOrigin == null) {
            selectedOrigin = corridor.origin;
        }
        if (selectedDestination == null) {
            selectedDestination = corridor.destination;
        }
    }

    public void setCorridorEndpoints(@Nullable PlaceCandidate origin,
                                     @Nullable PlaceCandidate destination) {
        corridorOrigin = origin;
        corridorDestination = destination;
    }

    /**
     * True when the current endpoint choices still describe the corridor geometry retained in
     * this draft. A changed endpoint means a fresh fetch must replace stops instead of treating
     * the response as recovery for the previous corridor.
     */
    public boolean matchesCorridorEndpoints(@Nullable PlaceCandidate origin,
                                            @Nullable PlaceCandidate destination) {
        return origin != null && destination != null
                && corridorOrigin != null && corridorDestination != null
                && sameEndpoint(origin, corridorOrigin)
                && sameEndpoint(destination, corridorDestination);
    }

    private static boolean sameEndpoint(@NonNull PlaceCandidate first,
                                        @NonNull PlaceCandidate second) {
        if (!first.placeId.trim().isEmpty() && !second.placeId.trim().isEmpty()) {
            return first.placeId.equals(second.placeId);
        }
        return first.shortName.equals(second.shortName);
    }

    public boolean needsRecoveryNotice() {
        return fetchInterrupted || geometryNeedsRefresh;
    }

    @NonNull
    public String toSavedDraftJson() {
        SavedDraftDto dto = new SavedDraftDto();
        dto.version = SAVED_DRAFT_VERSION;
        dto.origin = EndpointDto.from(selectedOrigin);
        dto.destination = EndpointDto.from(selectedDestination);
        dto.corridorOrigin = EndpointDto.from(corridorOrigin);
        dto.corridorDestination = EndpointDto.from(corridorDestination);
        dto.originQuery = originQuery;
        dto.destinationQuery = destinationQuery;
        for (CorridorStop stop : stops) {
            dto.stops.add(StopDto.from(stop));
        }
        dto.isEditMode = isEditMode;
        dto.isUnsavedEditDraft = isUnsavedEditDraft;
        // Durable saved-route edit sessions are reloaded from Room and never persisted as a
        // draft, so only an unsaved catalogue edit draft carries an edit target id here.
        dto.editRouteId = isUnsavedEditDraft ? editRouteId : null;
        dto.pendingBus = BusDto.from(pendingBus);
        dto.pendingBusRouteIds = new ArrayList<>(pendingBusRouteIds);
        dto.draftRouteId = draftRouteId;
        dto.selectedCatalogueRouteId = selectedCatalogueRouteId;
        dto.catalogueOpen = catalogueOpen;
        dto.catalogueSearchQuery = catalogueSearchQuery;
        dto.corridorSource = corridorSource.name();
        dto.hasFetchedCorridor = hasFetchedCorridor || fetchedCorridor != null;
        dto.geometryNeedsRefresh = geometryNeedsRefresh;
        dto.fetchInterrupted = fetchInterrupted;
        dto.fetchInFlight = isFetching;
        dto.lastFetchNoRoute = lastFetchNoRoute;
        dto.lastFetchNoStops = lastFetchNoStops;
        dto.pendingDegradedSave = pendingDegradedSave;
        dto.savedWithDegradedGeometry = savedWithDegradedGeometry;
        dto.lastFailureWasOffline = lastFailureWasOffline;
        dto.retryAction = retryAction.name();
        dto.lastMapFailureStatus = lastMapFailureStatus;
        dto.saveFailed = saveFailed;
        dto.saveFailedConflict = saveFailedConflict;
        dto.saveFailedInUse = saveFailedInUse;
        dto.saveErrorMessage = saveErrorMessage;
        dto.saveWasInFlight = isSaving;
        dto.saveRecoveryPending = saveRecoveryPending || isSaving;
        return GSON.toJson(dto);
    }

    @Nullable
    public static CorridorEditorState fromSavedDraftJson(@Nullable String json) {
        if (json == null || json.trim().isEmpty()) {
            return null;
        }
        final SavedDraftDto dto;
        try {
            dto = GSON.fromJson(json, SavedDraftDto.class);
        } catch (RuntimeException exception) {
            return null;
        }
        if (dto == null || dto.version != SAVED_DRAFT_VERSION) {
            return null;
        }
        CorridorEditorState state = new CorridorEditorState();
        state.initialized = true;
        state.isEditMode = dto.isUnsavedEditDraft && dto.isEditMode;
        state.isUnsavedEditDraft = state.isEditMode;
        state.editRouteId = state.isUnsavedEditDraft ? dto.editRouteId : null;
        state.selectedOrigin = dto.origin != null ? dto.origin.toPlaceCandidate() : null;
        state.selectedDestination = dto.destination != null
                ? dto.destination.toPlaceCandidate() : null;
        state.corridorOrigin = dto.corridorOrigin != null
                ? dto.corridorOrigin.toPlaceCandidate() : null;
        state.corridorDestination = dto.corridorDestination != null
                ? dto.corridorDestination.toPlaceCandidate() : null;
        state.originQuery = dto.originQuery != null ? dto.originQuery : "";
        state.destinationQuery = dto.destinationQuery != null ? dto.destinationQuery : "";
        if (dto.stops != null) {
            for (StopDto stop : dto.stops) {
                CorridorStop converted = stop != null ? stop.toCorridorStop() : null;
                if (converted != null) {
                    state.stops.add(converted);
                }
            }
        }
        state.pendingBus = dto.pendingBus != null ? dto.pendingBus.toBusEntity() : null;
        state.pendingBusRouteIds = new ArrayList<>();
        if (dto.pendingBusRouteIds != null) {
            for (String routeId : dto.pendingBusRouteIds) {
                if (routeId != null && !routeId.trim().isEmpty()) {
                    String trimmed = routeId.trim();
                    if (!state.pendingBusRouteIds.contains(trimmed)) {
                        state.pendingBusRouteIds.add(trimmed);
                    }
                }
            }
        }
        state.draftRouteId = dto.draftRouteId;
        state.selectedCatalogueRouteId = dto.selectedCatalogueRouteId;
        state.catalogueOpen = dto.catalogueOpen;
        state.catalogueSearchQuery = dto.catalogueSearchQuery != null
                ? dto.catalogueSearchQuery : "";
        state.corridorSource = parseSource(dto.corridorSource);
        state.hasFetchedCorridor = dto.hasFetchedCorridor;
        state.geometryNeedsRefresh = dto.geometryNeedsRefresh;
        state.fetchInterrupted = dto.fetchInterrupted || dto.fetchInFlight;
        state.lastFetchNoRoute = dto.lastFetchNoRoute;
        state.lastFetchNoStops = dto.lastFetchNoStops;
        state.pendingDegradedSave = dto.pendingDegradedSave;
        state.savedWithDegradedGeometry = dto.savedWithDegradedGeometry;
        state.lastFailureWasOffline = dto.lastFailureWasOffline;
        state.retryAction = parseRetryAction(dto.retryAction);
        state.lastMapFailureStatus = dto.lastMapFailureStatus;
        state.saveFailed = dto.saveFailed;
        state.saveFailedConflict = dto.saveFailedConflict;
        state.saveFailedInUse = dto.saveFailedInUse;
        state.saveErrorMessage = dto.saveErrorMessage;
        state.saveRecoveryPending = dto.saveWasInFlight || dto.saveRecoveryPending;

        // Corridor geometry is never stored in the Bundle. A catalogue route can be rebuilt
        // offline from the bundled asset; online geometry needs a fresh fetch.
        state.fetchedCorridor = null;
        state.pendingCatalogueGeometryRestore = state.hasFetchedCorridor
                && state.corridorSource == CorridorSource.CATALOGUE
                && state.selectedCatalogueRouteId != null;
        if (state.hasFetchedCorridor && !state.pendingCatalogueGeometryRestore) {
            state.geometryNeedsRefresh = true;
        }
        if (state.pendingCatalogueGeometryRestore) {
            state.geometryNeedsRefresh = false;
        }
        if (state.fetchInterrupted && state.retryAction == RetryAction.NONE) {
            state.retryAction = RetryAction.FETCH;
        }
        if (state.saveRecoveryPending) {
            state.isSaving = false;
            if (state.retryAction == RetryAction.NONE) {
                state.retryAction = RetryAction.FETCH;
            }
        }
        // A restored draft must wait for the Activity's duplicate-save check before allowing
        // another save attempt.
        String draftIdentity = state.editRouteId != null ? state.editRouteId : state.draftRouteId;
        state.checkingCommittedSave = draftIdentity != null && !state.saveSucceeded;
        return state;
    }

    @NonNull
    private static CorridorSource parseSource(@Nullable String raw) {
        if (raw == null) {
            return CorridorSource.NONE;
        }
        try {
            return CorridorSource.valueOf(raw);
        } catch (IllegalArgumentException exception) {
            return CorridorSource.NONE;
        }
    }

    @NonNull
    private static RetryAction parseRetryAction(@Nullable String raw) {
        if (raw == null) {
            return RetryAction.NONE;
        }
        try {
            return RetryAction.valueOf(raw);
        } catch (IllegalArgumentException exception) {
            return RetryAction.NONE;
        }
    }

    private static final class SavedDraftDto {
        int version;
        boolean isEditMode;
        boolean isUnsavedEditDraft;
        String editRouteId;
        EndpointDto origin;
        EndpointDto destination;
        EndpointDto corridorOrigin;
        EndpointDto corridorDestination;
        String originQuery;
        String destinationQuery;
        List<StopDto> stops = new ArrayList<>();
        BusDto pendingBus;
        List<String> pendingBusRouteIds = new ArrayList<>();
        String draftRouteId;
        String selectedCatalogueRouteId;
        boolean catalogueOpen;
        String catalogueSearchQuery;
        String corridorSource;
        boolean hasFetchedCorridor;
        boolean geometryNeedsRefresh;
        boolean fetchInterrupted;
        boolean fetchInFlight;
        boolean lastFetchNoRoute;
        boolean lastFetchNoStops;
        boolean pendingDegradedSave;
        boolean savedWithDegradedGeometry;
        boolean lastFailureWasOffline;
        String retryAction;
        String lastMapFailureStatus;
        boolean saveFailed;
        boolean saveFailedConflict;
        boolean saveFailedInUse;
        String saveErrorMessage;
        boolean saveWasInFlight;
        boolean saveRecoveryPending;
    }

    private static final class EndpointDto {
        String placeId;
        String displayName;
        String shortName;
        double latitude;
        double longitude;
        String stopType;
        String suggestedStopCode;

        @Nullable
        static EndpointDto from(@Nullable PlaceCandidate candidate) {
            if (candidate == null) {
                return null;
            }
            EndpointDto dto = new EndpointDto();
            dto.placeId = candidate.placeId;
            dto.displayName = candidate.displayName;
            dto.shortName = candidate.shortName;
            dto.latitude = candidate.latitude;
            dto.longitude = candidate.longitude;
            dto.stopType = candidate.stopType != null
                    ? candidate.stopType.name() : StopType.PASSING_STOP.name();
            dto.suggestedStopCode = candidate.suggestedStopCode;
            return dto;
        }

        @NonNull
        PlaceCandidate toPlaceCandidate() {
            StopType type = StopType.PASSING_STOP;
            if (stopType != null) {
                try {
                    type = StopType.valueOf(stopType);
                } catch (IllegalArgumentException ignored) {
                    type = StopType.PASSING_STOP;
                }
            }
            return new PlaceCandidate(
                    placeId != null ? placeId : "",
                    displayName != null ? displayName : "",
                    shortName != null ? shortName : "",
                    latitude,
                    longitude,
                    type,
                    suggestedStopCode);
        }
    }

    private static final class StopDto {
        String stopId;
        String stopName;
        String stopCode;
        String stopType;
        boolean isFareStage;
        double latitude;
        double longitude;
        boolean hasCoordinates;
        String coordinateStatus;
        int sequenceOrder;
        double distanceFromOriginKm;
        long mapBaselineOffsetSec;
        String source;

        @NonNull
        static StopDto from(@NonNull CorridorStop stop) {
            StopDto dto = new StopDto();
            dto.stopId = stop.stopId;
            dto.stopName = stop.stopName;
            dto.stopCode = stop.stopCode;
            dto.stopType = stop.stopType != null
                    ? stop.stopType.name() : StopType.PASSING_STOP.name();
            dto.isFareStage = stop.isFareStage;
            dto.latitude = stop.latitude;
            dto.longitude = stop.longitude;
            dto.hasCoordinates = stop.hasCoordinates;
            dto.coordinateStatus = stop.coordinateStatus;
            dto.sequenceOrder = stop.sequenceOrder;
            dto.distanceFromOriginKm = stop.distanceFromOriginKm;
            dto.mapBaselineOffsetSec = stop.mapBaselineOffsetSec;
            dto.source = stop.source;
            return dto;
        }

        @Nullable
        CorridorStop toCorridorStop() {
            StopType type = StopType.PASSING_STOP;
            if (stopType != null) {
                try {
                    type = StopType.valueOf(stopType);
                } catch (IllegalArgumentException exception) {
                    type = StopType.PASSING_STOP;
                }
            }
            return new CorridorStop(
                    stopId != null ? stopId : "",
                    stopName != null ? stopName : "",
                    stopCode,
                    type,
                    isFareStage,
                    latitude,
                    longitude,
                    sequenceOrder,
                    distanceFromOriginKm,
                    mapBaselineOffsetSec,
                    source != null ? source : "manual",
                    StopCoordinatePolicy.hasPin(
                            hasCoordinates, latitude, longitude, coordinateStatus),
                    StopCoordinatePolicy.normalizeStatus(
                            hasCoordinates, latitude, longitude, coordinateStatus));
        }
    }

    private static final class BusDto {
        long busId;
        String displayName;
        String fleetOrRegNumber;
        String operator;
        String serviceClass;
        Integer usualDepartureMinuteOfDay;
        String notes;

        @Nullable
        static BusDto from(@Nullable BusEntity bus) {
            if (bus == null) {
                return null;
            }
            BusDto dto = new BusDto();
            dto.busId = bus.busId;
            dto.displayName = bus.displayName;
            dto.fleetOrRegNumber = bus.fleetOrRegNumber;
            dto.operator = bus.operator != null ? bus.operator.name() : Operator.KSRTC.name();
            dto.serviceClass = bus.serviceClass != null
                    ? bus.serviceClass.name() : ServiceClass.ORD.name();
            dto.usualDepartureMinuteOfDay = bus.usualDepartureMinuteOfDay;
            dto.notes = bus.notes;
            return dto;
        }

        @Nullable
        BusEntity toBusEntity() {
            if (displayName == null || displayName.trim().isEmpty()) {
                return null;
            }
            Operator parsedOperator = Operator.KSRTC;
            if (operator != null) {
                try {
                    parsedOperator = Operator.valueOf(operator);
                } catch (IllegalArgumentException ignored) {
                    parsedOperator = Operator.KSRTC;
                }
            }
            ServiceClass parsedService = ServiceClass.ORD;
            if (serviceClass != null) {
                try {
                    parsedService = ServiceClass.valueOf(serviceClass);
                } catch (IllegalArgumentException ignored) {
                    parsedService = ServiceClass.ORD;
                }
            }
            BusEntity bus = new BusEntity(
                    displayName,
                    fleetOrRegNumber,
                    parsedOperator,
                    parsedService,
                    usualDepartureMinuteOfDay,
                    notes);
            bus.busId = busId;
            return bus;
        }
    }
}
