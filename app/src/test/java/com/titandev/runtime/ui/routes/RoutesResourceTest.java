package com.titandev.runtime.ui.routes;

import org.junit.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * Guards the UI-07 Routes-tab resource and copy contract: required landmarks, honest schedule
 * wording and no hardcoded design sample data.
 */
public class RoutesResourceTest {

    @Test
    public void routesLayoutContainsRequiredUi07Landmarks() throws IOException {
        String layout = read("app/src/main/res/layout/fragment_routes.xml");
        String card = read("app/src/main/res/layout/item_routes_tab_card.xml");
        String chip = read("app/src/main/res/layout/item_routes_active_chip.xml");

        assertTrue(layout.contains("@+id/tvRoutesTitle"));
        assertTrue(layout.contains("@+id/tvRoutesSubtitle"));
        assertTrue(layout.contains("@style/TextAppearance.RunTime.HeadlineLg"));
        assertTrue(layout.contains("@style/TextAppearance.RunTime.BodyMd"));
        assertTrue(layout.contains("@+id/etRoutesSearch"));
        assertTrue(layout.contains("@+id/btnRoutesClearSearch"));
        assertTrue(layout.contains("@+id/btnRoutesFilterToggle"));
        assertTrue(layout.contains("@+id/tvRoutesFilterCount"));
        assertTrue(layout.contains("@+id/activeFiltersRow"));
        assertTrue(layout.contains("@+id/chipGroupActiveFilters"));
        assertTrue(layout.contains("@+id/btnClearAllFilters"));
        assertTrue(layout.contains("@+id/filterSheet"));
        assertTrue(layout.contains("@+id/etFilterSource"));
        assertTrue(layout.contains("@+id/etFilterDest"));
        assertTrue(layout.contains("@+id/rowFilterTime"));
        assertTrue(layout.contains("@+id/tvFilterTimeValue"));
        assertTrue(layout.contains("@+id/chipGroupFilterOperator"));
        assertTrue(layout.contains("@+id/chipOpAll"));
        assertTrue(layout.contains("@+id/chipOpKsrtc"));
        assertTrue(layout.contains("@+id/chipOpPrivate"));
        assertTrue(layout.contains("@+id/chipOpOther"));
        assertTrue(layout.contains("@+id/chipGroupFilterService"));
        assertTrue(layout.contains("@+id/chipScOrd"));
        assertTrue(layout.contains("@+id/chipScFsls"));
        assertTrue(layout.contains("@+id/chipScLs"));
        assertTrue(layout.contains("@+id/chipScFp"));
        assertTrue(layout.contains("@+id/chipScTt"));
        assertTrue(layout.contains("@+id/chipScSf"));
        assertTrue(layout.contains("@+id/rvRoutes"));
        assertTrue(layout.contains("@+id/noMatchingState"));
        assertTrue(layout.contains("@+id/btnEmptyClearFilters"));
        assertTrue(layout.contains("@+id/noSavedState"));
        assertTrue(layout.contains("@+id/btnEmptyAddRoute"));
        assertTrue(layout.contains("@+id/btnExploreOffline"));
        assertTrue(layout.contains("@+id/fabAddRoute"));
        assertTrue("Filter inputs keep the 44dp design height", layout.contains("44dp"));

        assertTrue(card.contains("@+id/routeMainArea"));
        assertTrue(card.contains("@+id/tvRouteCardTitle"));
        assertTrue(card.contains("@+id/tvRouteCardMeta"));
        assertTrue(card.contains("@+id/tvRouteCardEvidence"));
        assertTrue(card.contains("@+id/btnViewBuses"));
        assertTrue(card.contains("@+id/btnRouteMenu"));
        assertTrue(card.contains("@+id/routeMenuCard"));
        assertTrue(card.contains("@+id/btnMenuTimeline"));
        assertTrue(card.contains("@+id/btnMenuManageBuses"));
        assertTrue(card.contains("@+id/btnMenuEdit"));
        assertTrue(card.contains("@+id/btnMenuDelete"));
        assertTrue(card.contains("@+id/menuDeleteDisabled"));
        assertTrue(card.contains("@+id/tvMenuDeleteReason"));

        assertTrue(chip.contains("@+id/tvRoutesActiveChipLabel"));
        assertTrue(chip.contains("@+id/ivRoutesActiveChipClose"));
    }

    @Test
    public void routesStringsKeepHonestScheduleWordingAndNoSampleData() throws IOException {
        String strings = read("app/src/main/res/values/strings.xml");
        String fragment = read("app/src/main/java/com/titandev/runtime/ui/routes/RoutesFragment.java");
        String adapter = read("app/src/main/java/com/titandev/runtime/ui/routes/RoutesCardAdapter.java");

        String[] requiredCopy = {
                "<string name=\"routes_title\">Routes</string>",
                "<string name=\"routes_subtitle\">Saved routes and buses</string>",
                "<string name=\"routes_filters_button\">Filters</string>",
                "<string name=\"routes_filter_time_any\">Any time</string>",
                "<string name=\"routes_filter_time_morning\">Morning (5 am &#8211; 12 pm)</string>",
                "<string name=\"routes_filter_time_afternoon\">Afternoon (12 pm &#8211; 5 pm)</string>",
                "<string name=\"routes_filter_time_evening\">Evening (5 pm &#8211; 9 pm)</string>",
                "<string name=\"routes_filter_time_night\">Night (9 pm &#8211; 5 am)</string>",
                "<string name=\"routes_service_chip_ord\">Ordinary</string>",
                "<string name=\"routes_service_chip_fsls\">Fare stage</string>",
                "<string name=\"routes_service_chip_ls\">Limited stop</string>",
                "<string name=\"routes_service_chip_fp\">Fast passenger</string>",
                "<string name=\"routes_service_chip_tt\">Town to town</string>",
                "<string name=\"routes_service_chip_sf\">Super fast</string>",
                "<string name=\"routes_view_buses\">View Buses</string>",
                "<string name=\"routes_menu_timeline\">Open route timeline</string>",
                "<string name=\"routes_menu_manage_buses\">Manage buses</string>",
                "<string name=\"routes_menu_edit\">Edit route</string>",
                "<string name=\"routes_menu_delete\">Delete route</string>",
                "<string name=\"routes_delete_reason_in_use\">In use</string>",
                "<string name=\"routes_delete_reason_history\">Has journey history</string>",
                "<string name=\"routes_card_buses_none\">No buses</string>",
                "<string name=\"routes_card_buses_one\">1 bus</string>",
                "<string name=\"routes_card_buses_many\">%1$d buses</string>",
                "<string name=\"routes_evidence_usual_departure\">Usual departure &#183; %1$s</string>",
                "<string name=\"routes_evidence_insufficient\">Not enough journeys to estimate a usual departure</string>",
                "<string name=\"routes_empty_title\">No routes saved yet</string>",
                "<string name=\"routes_explore_offline\">Explore offline routes</string>"
        };
        for (String copy : requiredCopy) {
            assertTrue("Missing UI-07 copy: " + copy, strings.contains(copy));
        }
        assertTrue(strings.contains("not a verified timetable"));
        assertTrue(strings.contains("<string name=\"routes_no_matches_title\">"));
        assertTrue(strings.contains("overall pattern"));
        assertFalse("Routes must not claim a verified public timetable",
                strings.contains("Verified timetable available"));
        assertFalse("No copy may claim a live feed or prediction",
                strings.contains("Predicted departure") || strings.contains("Predicted ~"));

        String combined = fragment + adapter;
        String[] sampleData = {
                "Aluva", "Kothamangalam", "Perumbavoor", "Muvattupuzha",
                "03:28", "05:15", "KSRTC FP", "3 buses", "v2.4.0"
        };
        for (String sample : sampleData) {
            assertFalse("Design sample data must not be hardcoded: " + sample,
                    combined.contains(sample));
        }
    }

    @Test
    public void routesSearchIconAndCardTypographyMatchVisualFeedback() throws IOException {
        String layout = read("app/src/main/res/layout/fragment_routes.xml");
        String card = read("app/src/main/res/layout/item_routes_tab_card.xml");

        int editText = layout.indexOf("@+id/etRoutesSearch");
        int searchIcon = layout.indexOf("@drawable/ic_search");
        assertTrue("Routes search icon must be declared after the EditText so its opaque "
                + "background cannot paint over the icon", editText > 0 && searchIcon > editText);
        assertTrue(layout.contains("android:paddingStart=\"44dp\""));

        assertTrue(card.contains("android:fontFamily=\"@font/dm_sans_medium\""));
        assertTrue(card.contains("android:letterSpacing=\"0\""));
        assertTrue(card.contains("android:lineHeight=\"20sp\""));
        assertTrue(card.contains("android:lineHeight=\"18sp\""));
        assertTrue(card.contains("android:fontFamily=\"@font/ibm_plex_sans_regular\""));
        assertTrue(card.contains("android:textStyle=\"normal\""));
        String strings = read("app/src/main/res/values/strings.xml");
        assertFalse("Card bus status should not use the word attached",
                strings.contains("<string name=\"routes_card_buses_many\">%1$d buses attached</string>"));
    }

    @Test
    public void routesFragmentUsesGuardAndDedicatedCardAdapter() throws IOException {
        String fragment = read("app/src/main/java/com/titandev/runtime/ui/routes/RoutesFragment.java");
        String adapter = read("app/src/main/java/com/titandev/runtime/ui/routes/RoutesCardAdapter.java");

        assertTrue(fragment.contains("RoutesCardAdapter"));
        assertTrue(fragment.contains("RouteUsageGuard.isRouteInUse"));
        assertTrue(fragment.contains("RouteDiscovery.discoverTab"));
        assertTrue(fragment.contains("TrackingRecoveryStore.loadPendingRecoveries"));
        assertTrue(fragment.contains("TrackingSessionStore.getCurrentSnapshot"));
        assertTrue(fragment.contains("CorridorSaveRepository.deleteRoute"));
        assertTrue(fragment.contains("AddCorridorActivity.EXTRA_OPEN_CATALOGUE"));
        assertTrue(adapter.contains("item.inUse || item.hasHistory"));
        assertTrue(adapter.contains("R.string.routes_delete_reason_in_use"));
        assertTrue(adapter.contains("R.string.routes_delete_reason_history"));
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
