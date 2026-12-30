package com.titandev.runtime.ui.corridor;

import com.titandev.runtime.data.map.CorridorStop;
import com.titandev.runtime.data.map.FetchedCorridor;
import com.titandev.runtime.data.seed.SavedRouteSeed;

import org.junit.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/**
 * Guards the UI-08 Add/Edit Route resource and behaviour contract: layout landmarks, custom
 * stop editor controls, real catalogue data, validation wiring and no hardcoded design samples.
 */
public class AddCorridorResourceTest {

    @Test
    public void addCorridorLayoutContainsRequiredUi08Landmarks() throws IOException {
        String layout = read("app/src/main/res/layout/activity_add_corridor.xml");

        assertTrue(layout.contains("@layout/view_top_bar_back"));
        String[] requiredIds = {
                "addCorridorRoot", "scrollAddCorridor", "topBar",
                "inUseBanner", "historyBanner", "networkBanner",
                "ivNetworkBannerIcon", "tvNetworkBannerTitle", "tvNetworkBannerDesc",
                "btnNetworkRetry", "editRouteHeaderCard", "tvEditRouteTitle",
                "tvEditRouteDesc", "catalogueSection", "btnCatalogueViewAll",
                "etCatalogueSearch", "rvCatalogue", "tvCatalogueEmpty",
                "setupEndpointsSection", "etOriginQuery", "btnClearOrigin",
                "etDestQuery", "btnClearDest", "btnSwapEndpoints",
                "autocompleteCard", "tvAutocompleteStatus", "rvAutocompleteResults",
                "tvEndpointError", "btnFetchCorridor", "ivFetchIcon", "tvFetchLabel",
                "stopsSection", "tvGeometrySummary", "btnAddManualStop",
                "stopsErrorBanner", "ivStopsError", "tvStopsErrorTitle", "tvStopsErrorDesc",
                "rvStopsPreview", "emptyStopsState", "tvEmptyStopsDesc",
                "tvAttachedBusHeading", "tvAttachedBusDesc", "btnAddBus", "tvAttachBusCta",
                "saveFeedbackBanner", "ivSaveFeedbackIcon", "tvSaveFeedbackTitle",
                "tvSaveFeedbackDesc", "btnSaveRetry", "btnSaveCorridor"
        };
        for (String id : requiredIds) {
            assertTrue("Missing add-route landmark @" + id, layout.contains("@+id/" + id));
        }
        assertTrue(layout.contains("android:layout_height=\"48dp\""));
    }

    @Test
    public void stopEditorDialogAndRowsContainRequiredLandmarks() throws IOException {
        String dialog = read("app/src/main/res/layout/dialog_manual_stop.xml");
        String[] dialogIds = {
                "tvManualStopDialogTitle", "btnCloseManualStop", "etManualStopName",
                "manualStopCodeGroup", "etManualStopCode", "spManualStopType",
                "etManualStopSearch", "tvManualStopLocation", "tvManualStopSearchStatus",
                "rvManualStopSearchResults", "spManualStopPosition", "tvManualStopValidation",
                "btnRemoveManualStop", "btnCancelManualStop", "btnSaveManualStop"
        };
        for (String id : dialogIds) {
            assertTrue("Missing stop editor landmark @" + id, dialog.contains("@+id/" + id));
        }
        assertTrue(dialog.contains("@string/manual_stop_position_label_new"));
        assertTrue(dialog.contains("android:minHeight=\"48dp\"") || dialog.contains(
                "android:layout_height=\"48dp\""));

        String stopRow = read("app/src/main/res/layout/item_corridor_stop_preview.xml");
        String[] stopIds = {
                "tvStopNumber", "tvStopName", "tvStopMeta", "statusChip", "ivStopStatus",
                "tvStopStatus", "btnMoveUpStop", "btnMoveDownStop", "btnEditStop"
        };
        for (String id : stopIds) {
            assertTrue("Missing stop row landmark @" + id, stopRow.contains("@+id/" + id));
        }
        assertFalse("Stop rows must not use drag handles", stopRow.contains("drag_handle"));

        String catalogueRow = read("app/src/main/res/layout/item_saved_route_catalogue.xml");
        assertTrue(catalogueRow.contains("@+id/tvCatalogueTitle"));
        assertTrue(catalogueRow.contains("@+id/tvCatalogueMeta"));
        assertTrue(catalogueRow.contains("@+id/btnCatalogueEdit"));
        assertTrue(catalogueRow.contains("@+id/btnCatalogueLoad"));
    }

    @Test
    public void addCorridorInputIconsAndHeadingsMatchVisualFeedback() throws IOException {
        String layout = read("app/src/main/res/layout/activity_add_corridor.xml");
        String stopDialog = read("app/src/main/res/layout/dialog_manual_stop.xml");

        int catalogueSearch = layout.indexOf("@+id/etCatalogueSearch");
        int catalogueSearchIcon = layout.indexOf("@drawable/ic_search");
        int originField = layout.indexOf("@+id/etOriginQuery");
        int originIcon = layout.indexOf("@drawable/ic_my_location");
        int destField = layout.indexOf("@+id/etDestQuery");
        int destIcon = layout.indexOf("@drawable/ic_location_on");
        assertTrue("Catalogue search icon must paint above the EditText background",
                catalogueSearch > 0 && catalogueSearchIcon > catalogueSearch);
        assertTrue("From icon must paint above the EditText background",
                originField > 0 && originIcon > originField);
        assertTrue("To icon must paint above the EditText background",
                destField > 0 && destIcon > destField);
        int manualSearch = stopDialog.indexOf("@+id/etManualStopSearch");
        int manualSearchIcon = stopDialog.indexOf("@drawable/ic_search");
        assertTrue("Stop editor location search icon must paint above the EditText background",
                manualSearch > 0 && manualSearchIcon > manualSearch);

        for (String heading : new String[]{
                "@+id/tvCatalogueHeading", "@+id/tvAddRouteHeading",
                "@+id/tvRouteStopsHeading", "@+id/tvEmptyStopsHeading",
                "@+id/tvAttachedBusHeading"}) {
            int idIndex = layout.indexOf(heading);
            assertTrue("Missing heading " + heading, idIndex >= 0);
            int tagStart = layout.lastIndexOf("<TextView", idIndex);
            int tagEnd = layout.indexOf("/>", idIndex);
            assertTrue("Heading is missing explicit normal text style: " + heading,
                    tagStart >= 0 && tagEnd > idIndex
                            && layout.substring(tagStart, tagEnd).contains("android:textStyle=\"normal\""));
            assertTrue("Heading is missing explicit line height: " + heading,
                    layout.substring(tagStart, tagEnd).contains("android:lineHeight="));
            assertTrue("Heading is missing explicit letter spacing: " + heading,
                    layout.substring(tagStart, tagEnd).contains("android:letterSpacing="));
        }
        String topBar = read("app/src/main/res/layout/view_top_bar_back.xml");
        assertTrue(topBar.contains("android:fontFamily=\"@font/dm_sans_medium\""));
        assertTrue(topBar.contains("android:lineHeight=\"26sp\""));
        assertTrue(topBar.contains("android:textStyle=\"normal\""));
    }

    @Test
    public void addCorridorStringsKeepDesignCopyAndStopEditorWording() throws IOException {
        String strings = read("app/src/main/res/values/strings.xml");
        String[] requiredCopy = {
                "<string name=\"add_corridor_title\">Add route</string>",
                "<string name=\"edit_corridor_title\">Edit route</string>",
                "<string name=\"add_corridor_in_use_title\">Route in use by an active trip</string>",
                "<string name=\"add_corridor_history_title\">Route protected by journey history</string>",
                "<string name=\"add_corridor_network_offline_title\">No internet connection</string>",
                "<string name=\"add_corridor_network_offline_desc\">Online stop search and route fetching are paused while offline. Saved corridors, the offline catalogue, and live GPS tracking still work.</string>",
                "<string name=\"add_corridor_network_retrying_title\">Network restored &#8212; retrying</string>",
                "<string name=\"add_corridor_network_rate_title\">Map service busy</string>",
                "<string name=\"add_corridor_network_error_title\">Map service unavailable</string>",
                "<string name=\"add_corridor_catalogue_title\">Saved routes catalogue</string>",
                "<string name=\"add_corridor_add_route_section\">Add a new route</string>",
                "<string name=\"add_corridor_from_label\">From</string>",
                "<string name=\"add_corridor_to_label\">To</string>",
                "<string name=\"add_corridor_fetch_button\">Fetch route</string>",
                "<string name=\"add_corridor_fetching_label\">Fetching stops &amp; geometry...</string>",
                "<string name=\"add_corridor_stops_title\">Route stops</string>",
                "<string name=\"add_corridor_add_stop\">Add stop</string>",
                "<string name=\"add_corridor_empty_stops_title\">No stops loaded</string>",
                "<string name=\"add_corridor_attach_title\">Attach a bus (optional)</string>",
                "<string name=\"add_corridor_attach_desc\">You can save this route now and add buses later.</string>",
                "<string name=\"add_corridor_save_button\">Save route</string>",
                "<string name=\"add_corridor_saving_route\">Saving route...</string>",
                "<string name=\"add_corridor_saving_changes\">Saving changes...</string>",
                "<string name=\"manual_stop_dialog_title\">Add manual stop</string>",
                "<string name=\"manual_stop_edit_title\">Edit stop</string>",
                "<string name=\"manual_stop_position_label_new\">Insertion position</string>",
                "<string name=\"manual_stop_position_start\">At start (position 01)</string>",
                "<string name=\"manual_stop_position_fmt\">Position %1$s</string>",
                "<string name=\"manual_stop_position_end_fmt\">At end (position %1$s)</string>",
                "<string name=\"manual_stop_save_stop\">Save stop</string>",
                "<string name=\"manual_stop_remove\">Remove</string>",
                "<string name=\"manual_stop_code_duplicate\">This stand/hub code is already used by another stop.</string>",
                "<string name=\"add_corridor_validation_fewer_stops_title\">At least 2 mapped stops required</string>",
                "<string name=\"add_corridor_validation_duplicate_title\">Wrong stop order or duplicate ID</string>",
                "<string name=\"add_corridor_validation_unmapped_endpoints_title\">First or last stop unmapped</string>"
        };
        for (String copy : requiredCopy) {
            assertTrue("Missing UI-08 copy: " + copy, strings.contains(copy));
        }
        assertFalse("Strings must not hardcode a version",
                strings.contains("v2.4.0"));
        assertFalse("Strings must not hardcode sample locations",
                strings.contains("Aluva") || strings.contains("Kothamangalam"));
    }

    @Test
    public void addCorridorSourceUsesRealCatalogueSearchPlacementAndGuards() throws IOException {
        String activity = read(
                "app/src/main/java/com/titandev/runtime/ui/corridor/AddCorridorActivity.java");
        String stopAdapter = read(
                "app/src/main/java/com/titandev/runtime/ui/corridor/CorridorStopPreviewAdapter.java");
        String catalogueAdapter = read(
                "app/src/main/java/com/titandev/runtime/ui/corridor/SavedRouteCatalogueAdapter.java");

        assertTrue(activity.contains("SavedRouteSeed.load(getAssets())"));
        assertTrue(activity.contains("route.toEditableCorridor(attribution)"));
        assertTrue(catalogueAdapter.contains("SavedRouteSeed.Route"));
        assertTrue(activity.contains("mapProvider.searchPlaces(query"));
        assertTrue(activity.contains("mapProvider.fetchCorridorRoute"));
        assertTrue(activity.contains("ManualStopPlacement.evaluate("));
        assertTrue(activity.contains("StopCodeRules.normalizeCode"));
        assertTrue(activity.contains("CorridorSaveRepository.save("));
        assertTrue(activity.contains("RouteUsageGuard.isRouteInUse("));
        assertTrue(activity.contains("setEndpointQuery(binding.etOriginQuery, newOrigin.shortName)"));
        assertTrue(activity.contains("reverseCorridorAndStops"));
        assertTrue(activity.contains("new Dialog(this)"));
        assertTrue(activity.contains("DialogManualStopBinding.inflate"));
        assertTrue(activity.contains("selected == StopType.PASSING_STOP"));
        assertTrue(activity.contains("manual_stop_position_start"));
        assertTrue(activity.contains("manual_stop_position_end_fmt"));
        assertTrue(activity.contains("\"%02d\""));
        assertTrue(activity.contains("stop_delete_min_two"));
        assertTrue(activity.contains("SAVE_SUCCESS_FINISH_DELAY_MS"));
        assertTrue(activity.contains("saveSucceeded"));
        assertTrue(stopAdapter.contains("RouteStopOrder.recalculate"));
        assertTrue(stopAdapter.contains("StopCodeRules.normalizeCode"));
        assertTrue(stopAdapter.contains("setActionsEnabled"));

        String combined = activity + stopAdapter + catalogueAdapter;
        String[] sampleData = {
                "Aluva", "Kothamangalam", "Perumbavoor", "Muvattupuzha", "Ernakulam",
                "Thrissur", "North Paravur", "03:28", "03:45", "v2.4.0", "Muvattupuzha"
        };
        for (String sample : sampleData) {
            assertFalse("Design sample data must not be hardcoded: " + sample,
                    combined.contains(sample));
        }
    }

    @Test
    public void bundledCatalogueLoadsRealGeometryAndEditableStops() throws IOException {
        String json = read("app/src/main/assets/saved_routes.json");
        SavedRouteSeed.Document document = SavedRouteSeed.parse(json);
        assertNotNull(document);
        assertNotNull(document.routes);
        assertTrue("Expected packaged opt-in routes", document.routes.size() >= 1);

        for (SavedRouteSeed.Route route : document.routes) {
            assertNotNull(route);
            assertNotNull(route.routeId);
            assertTrue("Each catalogue route must simplify into editable geometry: " + route.routeId,
                    route.isSaveable());
            FetchedCorridor corridor = route.toEditableCorridor(document.attribution);
            assertNotNull(corridor);
            assertEquals(route.stops.get(0).stopId, corridor.origin.placeId);
            assertEquals(route.stops.get(route.stops.size() - 1).stopId,
                    corridor.destination.placeId);
            assertTrue(corridor.polylinePoints.size() >= 2);
            assertEquals(route.stops.size(), corridor.orderedStops.size());
            boolean hasPassingStop = false;
            for (int i = 0; i < corridor.orderedStops.size(); i++) {
                CorridorStop stop = corridor.orderedStops.get(i);
                assertEquals(i, stop.sequenceOrder);
                if (stop.stopType == com.titandev.runtime.domain.StopType.PASSING_STOP) {
                    hasPassingStop = true;
                }
            }
            if (hasPassingStop) {
                assertTrue(corridor.orderedStops.size() >= 2);
            }
            List<String> unresolved = route.getUnresolvedStopNames();
            assertNotNull(unresolved);
        }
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
