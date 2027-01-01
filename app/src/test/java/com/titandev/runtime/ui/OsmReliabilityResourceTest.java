package com.titandev.runtime.ui;

import org.junit.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * Focused source-level guardrails for the online OSM reliability audit (Prompt 6, P2).
 */
public class OsmReliabilityResourceTest {

    @Test
    public void onlineSearchRunsOnlyAfterExplicitSubmitAndIgnoresStaleResults() throws IOException {
        String search = read("app/src/main/java/com/titandev/runtime/ui/search/SearchActivity.java");
        String attach = section(search, "private void attachField(", "private void clearField(");
        String trigger = section(search, "private void triggerOnlineSearch(",
                "private String describeMapFailure(");

        assertFalse("Typing/filtering must not trigger Nominatim requests",
                attach.contains("mapProvider.searchPlaces"));
        assertTrue("Online search is submitted explicitly",
                trigger.contains("mapProvider.searchPlaces"));
        assertTrue("Stale callbacks must be ignored by request generation",
                trigger.contains("requestGeneration != field.generation"));
        assertTrue("Destroyed activities must ignore late responses",
                trigger.contains("binding == null || isFinishing() || isDestroyed()"));
        assertTrue("Non-empty payload with no usable candidates is an error",
                trigger.contains("R.string.search_error_invalid_response"));
        assertTrue("Destroyed search screen cancels pending field state",
                section(search, "protected void onDestroy()", "private void setupConnectivity()")
                        .contains("cancelOnlineState()"));
        assertTrue("Selecting a suggestion cancels any in-flight online response",
                section(search, "private void selectEndpoint(", "private void renderFieldVisibilityForSelected(")
                        .contains("field.cancelOnlineState()"));
    }

    @Test
    public void connectivityRequiresValidatedInternetExceptLocalMockDebugOverride() throws IOException {
        String search = read("app/src/main/java/com/titandev/runtime/ui/search/SearchActivity.java");
        String results = read("app/src/main/java/com/titandev/runtime/ui/search/SearchResultsActivity.java");
        String corridor = read("app/src/main/java/com/titandev/runtime/ui/corridor/AddCorridorActivity.java");

        for (String source : new String[]{search, results, corridor}) {
            assertTrue(source.contains("NetworkReachability.isOnline("));
            assertTrue(source.contains("NET_CAPABILITY_VALIDATED"));
            assertTrue(source.contains("OsmMapProvider.isLocalOsmOverrideConfigured()"));
            assertTrue(source.contains("onCapabilitiesChanged("));
        }
    }

    @Test
    public void staleAndDestroyedAsyncOsmCallbacksAreGuarded() throws IOException {
        String corridor = read("app/src/main/java/com/titandev/runtime/ui/corridor/AddCorridorActivity.java");
        String sheet = read("app/src/main/java/com/titandev/runtime/ui/history/StopTimeEditBottomSheet.java");

        assertTrue("Autocomplete responses ignore older generations",
                section(corridor, "private void performEndpointSearch(", "private String currentEndpointQuery(")
                        .contains("generation != state.autocompleteGeneration"));
        assertTrue("Route fetch responses ignore older generations",
                section(corridor, "private void fetchCorridor()", "private void recalculatePreviewStops()")
                        .contains("generation != state.fetchGeneration"));
        assertTrue("Manual stop search ignores previous requests and closed dialogs",
                corridor.contains("requestGeneration != searchGeneration[0]")
                        && corridor.contains("dialog.setOnDismissListener"));
        assertTrue("Stop edit location search ignores previous generations",
                sheet.contains("requestGeneration != locationSearchGeneration"));
        assertTrue("Closed bottom sheet invalidates in-flight search callbacks",
                section(sheet, "public void onDestroyView()", "}")
                        .contains("locationSearchGeneration++"));
    }

    @Test
    public void connectivityRecoveryDoesNotOverlapRequestsOrDuplicateSaves() throws IOException {
        String corridor = read("app/src/main/java/com/titandev/runtime/ui/corridor/AddCorridorActivity.java");
        String available = section(corridor, "private void handleNetworkAvailable()",
                "private boolean hasPendingRetryAction()");
        String fetch = section(corridor, "private void fetchCorridor()", "private void recalculatePreviewStops()");
        String save = section(corridor, "private void saveCorridor()", "private void showDegradedSaveDialog()");

        assertTrue(available.contains(
                "OfflineRetryPolicy.shouldAutoRetry(\n                state.lastFailureWasOffline, true, state.requestInFlight, hasPendingAction)"));
        assertTrue("Retry flag is cleared before dispatching to prevent repeated callbacks",
                available.indexOf("state.lastFailureWasOffline = false;")
                        < available.indexOf("runPendingRetry();"));
        assertTrue("Fetch cannot overlap an in-flight fetch or route load",
                fetch.contains("state.isFetching || state.isLoadingRoute"));
        assertTrue("Save cannot overlap an in-flight save or committed draft check",
                save.contains("state.isSaving || state.saveSucceeded || state.isFetching"));
        assertTrue("Unverified committed save blocks duplicate save",
                save.contains("state.committedSaveUnverified")
                        && save.contains("state.saveRecoveryPending"));
    }

    @Test
    public void releaseBuildNeverEmbedsLocalOsmOverrideAndAttributionStaysVisible() throws IOException {
        String gradle = read("app/build.gradle.kts");
        String releaseSection = gradle.substring(gradle.indexOf("release {"));
        String corridorLayout = read("app/src/main/res/layout/activity_add_corridor.xml");
        String strings = read("app/src/main/res/values/strings.xml");

        assertTrue("Debug local override uses Gradle property literal",
                gradle.contains("buildConfigField(\"String\", \"LOCAL_OSM_BASE_URL\", localOsmBaseUrlLiteral)"));
        assertTrue("Release local override is always empty",
                releaseSection.contains("buildConfigField(\"String\", \"LOCAL_OSM_BASE_URL\", \"\\\"\\\"\")"));
        assertTrue(corridorLayout.contains("@string/osm_attribution"));
        assertTrue(strings.contains("name=\"osm_attribution\""));
        assertTrue(strings.contains("OpenStreetMap"));
        assertTrue(strings.contains("name=\"privacy_section_osm_title\""));
    }

    private static String section(String source, String startMarker, String endMarker) {
        int start = source.indexOf(startMarker);
        assertTrue("Missing section start: " + startMarker, start >= 0);
        int end = source.indexOf(endMarker, start + startMarker.length());
        assertTrue("Missing section end: " + endMarker, end >= 0);
        return source.substring(start, end);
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
            if (candidate != null && Files.isRegularFile(
                    candidate.resolve("app/src/main/AndroidManifest.xml"))) {
                return candidate;
            }
        }
        return cwd;
    }
}
