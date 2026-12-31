package com.titandev.runtime.ui.corridor;

import org.junit.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/**
 * Source/resource contracts for draft survival across rotation and process recreation in
 * Add/Edit Route and the pending Add Bus flow. These complement the pure-Java
 * {@link CorridorEditorStateTest} where Android Activity lifecycle code cannot run in local JUnit.
 */
public class CorridorDraftRecoveryResourceTest {

    @Test
    public void addCorridorRetainsViewModelStateAndMinimalBundleDraft() throws IOException {
        String activity = read(
                "app/src/main/java/com/titandev/runtime/ui/corridor/AddCorridorActivity.java");
        String viewModel = read(
                "app/src/main/java/com/titandev/runtime/ui/corridor/AddCorridorViewModel.java");
        String state = read(
                "app/src/main/java/com/titandev/runtime/ui/corridor/CorridorEditorState.java");

        assertTrue(activity.contains(
                "new ViewModelProvider(this).get(AddCorridorViewModel.class)"));
        assertTrue(activity.contains("CorridorEditorState.fromSavedDraftJson("));
        assertTrue(activity.contains("outState.putString(STATE_DRAFT_JSON, state.toSavedDraftJson())"));
        assertTrue(activity.contains("STATE_EDIT_ROUTE_ID"));
        assertTrue(viewModel.contains("extends ViewModel"));
        assertTrue(viewModel.contains("clearListener(@Nullable Listener expected)"));
        assertTrue(viewModel.contains("if (listener == expected)"));

        String onSave = section(activity,
                "protected void onSaveInstanceState(@NonNull Bundle outState)",
                "private void applyStaticTypography()");
        assertTrue("Durable saved-route edits must reload from Room, not serialize a draft",
                onSave.contains("state.isEditMode && !state.isUnsavedEditDraft"));
        assertTrue(onSave.contains("outState.putString(STATE_EDIT_ROUTE_ID"));
        int durableReturn = onSave.indexOf("return;");
        assertTrue(durableReturn > 0);
        assertFalse("Durable edit path must not write the draft JSON",
                onSave.substring(0, durableReturn).contains("toSavedDraftJson"));
        assertFalse("Geometry must never be bundled as a Parcelable",
                onSave.contains("putParcelable"));
        assertFalse("Polyline geometry must never be written to saved state",
                onSave.contains("putString(STATE_POLYLINE")
                        || onSave.contains("putParcelable")
                        || onSave.contains("putSerializable"));
        assertTrue("Only compact draft JSON is written for unsaved drafts",
                activity.contains("STATE_DRAFT_JSON"));

        String onCreate = section(activity,
                "protected void onCreate(@Nullable Bundle savedInstanceState)",
                "protected void onSaveInstanceState");
        assertTrue("Restored drafts must verify whether a save already committed",
                onCreate.contains("checkCommittedDraftSave()"));
        assertTrue("Restored catalogue drafts rebuild offline geometry",
                onCreate.contains("restoreCatalogueGeometryFromState()"));
        assertTrue(activity.contains("loadRouteForEdit(state.editRouteId)"));

        assertFalse("Editor model must not persist polyline points in saved DTO",
                state.contains("String polylineEncoded;")
                        || state.contains("List<LatLngPoint> polyline"));
        assertTrue(state.contains("public static CorridorEditorState fromSavedDraftJson("));
    }

    @Test
    public void fetchAndSaveCallbacksUseSharedStateAndGuardDuplicates() throws IOException {
        String activity = read(
                "app/src/main/java/com/titandev/runtime/ui/corridor/AddCorridorActivity.java");

        String fetch = section(activity,
                "private void fetchCorridor()",
                "private void recalculatePreviewStops()");
        assertTrue("Recovery recomputes stop metadata in shared state",
                fetch.contains("RouteStopOrder.recalculate("));
        assertTrue(fetch.contains("viewModel.notifyStateChanged()"));
        assertFalse("Fetch callback must not mutate a captured old adapter after rotation",
                fetch.contains("stopPreviewAdapter"));
        assertFalse("Fetch callback must not show snackbars through a captured old binding",
                fetch.contains("Snackbar.make(binding.getRoot()"));
        assertTrue("Stale fetch results are ignored by generation",
                fetch.contains("if (generation != state.fetchGeneration)"));

        String check = section(activity,
                "private void checkCommittedDraftSave()",
                "private void handleCatalogueEdit(");
        assertTrue("Room is checked before another save is allowed",
                check.contains("getRouteByIdSync(routeId)"));
        assertTrue(check.contains("state.committedSaveCheckRunning"));
        assertTrue(check.contains("state.saveRecoveryPending"));
        assertTrue(check.contains("state.saveSucceeded = true"));
        assertTrue(check.contains("R.string.add_corridor_save_recovery_not_saved"));

        String save = section(activity,
                "private void saveCorridor()",
                "private void showDegradedSaveDialog()");
        assertTrue(save.contains("state.checkingCommittedSave"));
        assertTrue(save.contains("state.isSaving || state.saveSucceeded"));
        assertTrue("Saving stays blocked until restored save status is verified",
                save.contains("state.committedSaveUnverified")
                        && save.contains("state.saveRecoveryPending"));
        assertTrue(save.contains("CorridorSaveRepository.save("));

        String watcher = section(activity,
                "private void attachEndpointWatcher(",
                "private void setEndpointQuery(");
        assertTrue("Changing a chosen endpoint discards a stale in-flight fetch",
                watcher.contains("invalidateInFlightFetch()"));
        String invalidate = section(activity,
                "private void invalidateInFlightFetch()",
                "private void handleAutocompleteSelected(");
        assertTrue(invalidate.contains("state.fetchGeneration++"));
        assertFalse("Invalidation must not leave the editor stuck fetching",
                invalidate.contains("state.isFetching = true"));

        String restore = section(activity,
                "private void handleEditorStateChanged()",
                "private void showPendingNoticeFromState()");
        assertTrue(restore.contains("restoreUiFromState()"));
        assertTrue(restore.contains("renderBannersFromState()"));
        assertTrue(restore.contains("renderSaveFeedbackFromState()"));
    }

    @Test
    public void stopAdapterRetainsEveryUserEditInSharedState() throws IOException {
        String adapter = read(
                "app/src/main/java/com/titandev/runtime/ui/corridor/CorridorStopPreviewAdapter.java");
        String activity = read(
                "app/src/main/java/com/titandev/runtime/ui/corridor/AddCorridorActivity.java");

        assertTrue(adapter.contains("setOnStopsChangedListener"));
        assertTrue(adapter.contains("notifyStopsChanged()"));
        assertTrue(adapter.contains("public void insertStop("));
        assertTrue(adapter.contains("public void updateStop("));
        assertTrue(adapter.contains("public void removeStop("));
        assertTrue(adapter.contains("public void moveStop("));
        assertTrue(adapter.contains("public void recalculateStops("));
        assertTrue("Activity listens for every stop mutation",
                activity.contains("stopPreviewAdapter.setOnStopsChangedListener("));
        assertTrue(activity.contains("state.setStops(stopPreviewAdapter.getEffectiveStops())"));
    }

    @Test
    public void pendingBusDraftPreservesTextFieldsAndSelectedRoutesAcrossRecreation()
            throws IOException {
        String activity = read(
                "app/src/main/java/com/titandev/runtime/ui/bus/AddBusActivity.java");
        String contract = read(
                "app/src/main/java/com/titandev/runtime/ui/bus/BusFormContract.java");
        String corridor = read(
                "app/src/main/java/com/titandev/runtime/ui/corridor/AddCorridorActivity.java");
        String state = read(
                "app/src/main/java/com/titandev/runtime/ui/corridor/CorridorEditorState.java");

        for (String field : new String[]{
                "STATE_BUS_NAME", "STATE_BUS_REG", "STATE_BUS_TIME", "STATE_BUS_NOTES",
                "STATE_OPERATOR_POSITION", "STATE_SERVICE_POSITION", "STATE_IS_PM",
                "STATE_SELECTED_ROUTE_IDS"}) {
            assertTrue("Missing saved-state field " + field, activity.contains(field));
        }
        assertTrue(activity.contains("restoreFormState(savedInstanceState)"));
        assertTrue(activity.contains("setSpinnerSelection(binding.spOperator"));
        assertTrue(activity.contains("setSpinnerSelection(binding.spServiceClass"));
        assertTrue(activity.contains("ArrayList<String> restoredRoutes"));
        assertTrue(activity.contains("selectedRouteIds.add(trimmed)"));

        assertTrue(contract.contains("draftRouteIds"));
        assertTrue(contract.contains("BusFormResult.forBus("));
        assertTrue(corridor.contains("state.pendingBusRouteIds"));
        assertTrue(corridor.contains("new ArrayList<>(result.routeIds)"));
        assertTrue(state.contains("pendingBusRouteIds"));
        assertTrue(state.contains("dto.pendingBusRouteIds"));
    }

    @Test
    public void recoveryStateCopyIsPresentAndHonest() throws IOException {
        String strings = read("app/src/main/res/values/strings.xml");
        assertTrue(strings.contains("add_corridor_recovery_checking_title"));
        assertTrue(strings.contains("add_corridor_recovery_checking_desc"));
        assertTrue(strings.contains("add_corridor_recovery_check_failed_title"));
        assertTrue(strings.contains("add_corridor_recovery_check_failed_desc"));
        assertTrue(strings.contains("add_corridor_recovery_geometry_title"));
        assertTrue(strings.contains("add_corridor_recovery_geometry_desc"));
        assertTrue(strings.contains("add_corridor_save_recovery_not_saved"));
        assertFalse(strings.contains("Verified timetable available"));
    }

    private static String section(String source, String start, String end) {
        int startIndex = source.indexOf(start);
        assertTrue("Missing section start: " + start, startIndex >= 0);
        int endIndex = source.indexOf(end, startIndex + start.length());
        assertNotNull("Section end lookup", end);
        assertTrue("Missing section end: " + end, endIndex > startIndex);
        return source.substring(startIndex, endIndex);
    }

    private static String read(String relativePath) throws IOException {
        Path path = repoRoot().resolve(relativePath);
        assertTrue("Missing file: " + path, Files.isRegularFile(path));
        return new String(Files.readAllBytes(path), StandardCharsets.UTF_8);
    }

    private static Path repoRoot() {
        Path cwd = Paths.get(System.getProperty("user.dir"));
        Path[] candidates = {
                cwd,
                cwd.getParent(),
                cwd.getParent() == null ? null : cwd.getParent().getParent()
        };
        for (Path candidate : candidates) {
            if (candidate != null
                    && Files.isRegularFile(candidate.resolve(
                    "app/src/main/res/values/strings.xml"))) {
                return candidate;
            }
        }
        return cwd;
    }
}
