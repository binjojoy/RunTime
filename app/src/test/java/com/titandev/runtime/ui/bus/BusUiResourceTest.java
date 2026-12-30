package com.titandev.runtime.ui.bus;

import org.junit.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * Guards the UI-09 Add/Manage Bus resource and behaviour contract: layout landmarks, exact design
 * copy, shared-helper usage, no duplicated validation and no hardcoded design sample data.
 */
public class BusUiResourceTest {

    @Test
    public void addBusLayoutContainsRequiredUi09Landmarks() throws IOException {
        String layout = read("app/src/main/res/layout/activity_add_bus.xml");
        String[] requiredIds = {
                "addBusRoot", "scrollAddBus", "topBar",
                "formFeedbackBanner", "ivFeedbackIcon", "tvFeedbackTitle", "tvFeedbackDesc",
                "btnFeedbackViewBuses", "tvBusNameLabel", "tvBusNameAsterisk", "etBusName",
                "tvBusNameError", "etBusReg", "spOperator", "spServiceClass", "btnClearTime",
                "etBusTime", "btnAmPmAm", "btnAmPmPm", "tvBusTimeError", "etBusNotes",
                "routesServedSection", "tvRoutesEmpty", "llRoutesServed", "tvBusScopeStatus",
                "deleteBusSection", "rowDeleteBus", "bottomActionBar", "btnCancelBus",
                "btnSaveBus", "tvSaveBusLabel"
        };
        for (String id : requiredIds) {
            assertTrue("Missing add-bus landmark @" + id, layout.contains("@+id/" + id));
        }
        assertTrue(layout.contains("android:minHeight=\"48dp\"")
                || layout.contains("android:layout_height=\"48dp\""));
        // Required label asterisk uses the error-text token in the design markup.
        int asteriskIndex = layout.indexOf("@+id/tvBusNameAsterisk");
        assertTrue(asteriskIndex > 0);
        int asteriskStart = layout.lastIndexOf("<TextView", asteriskIndex);
        int asteriskEnd = layout.indexOf("/>", asteriskIndex);
        String asteriskTag = layout.substring(asteriskStart, asteriskEnd);
        assertTrue(asteriskTag.contains("@color/rt_error_text"));
        assertTrue(layout.contains("@string/bus_name_label"));
        assertTrue(layout.contains("@string/bus_name_asterisk"));
        assertTrue(layout.contains("@string/bus_time_honesty"));
    }

    @Test
    public void manageSheetItemsAndDialogContainRequiredLandmarks() throws IOException {
        String sheet = read("app/src/main/res/layout/sheet_route_buses.xml");
        String[] sheetIds = {
                "sheetRouteBusesRoot", "tvManageBusesTitle", "tvManageRouteContext",
                "btnCloseManageBuses", "spManageRoute", "rvAttachedBuses",
                "emptyNoBusesApp", "emptyNoBusesRoute", "attachExistingSection",
                "rvUnattachedBuses", "btnAddNewBus"
        };
        for (String id : sheetIds) {
            assertTrue("Missing manage-sheet landmark @" + id, sheet.contains("@+id/" + id));
        }
        assertTrue(sheet.contains("@string/bus_manage_route_label"));

        String attached = read("app/src/main/res/layout/item_route_bus_attached.xml");
        for (String id : new String[]{
                "tvAttachedBusTitle", "tvAttachedBusMeta", "btnAttachedEdit",
                "btnAttachedDetach"}) {
            assertTrue("Missing attached-bus landmark @" + id, attached.contains("@+id/" + id));
        }
        String unattached = read("app/src/main/res/layout/item_route_bus_unattached.xml");
        for (String id : new String[]{
                "tvUnattachedBusTitle", "tvUnattachedBusMeta", "btnUnattachedAttach"}) {
            assertTrue("Missing unattached-bus landmark @" + id,
                    unattached.contains("@+id/" + id));
        }

        String routeOption = read("app/src/main/res/layout/item_bus_route_option.xml");
        for (String id : new String[]{
                "rowRouteOption", "cbRoute", "tvBusRouteTitle", "tvBusRouteMeta",
                "tvBusRouteCurrent"}) {
            assertTrue("Missing route-option landmark @" + id,
                    routeOption.contains("@+id/" + id));
        }
        // Current-route marker inherits body-sm 13sp/18sp regular from the meta line.
        int currentIndex = routeOption.indexOf("@+id/tvBusRouteCurrent");
        int currentStart = routeOption.lastIndexOf("<TextView", currentIndex);
        int currentEnd = routeOption.indexOf("/>", currentIndex);
        String currentTag = routeOption.substring(currentStart, currentEnd);
        assertTrue(currentTag.contains("android:fontFamily=\"@font/dm_sans_regular\""));
        assertTrue(currentTag.contains("android:textSize=\"13sp\""));
        assertTrue(currentTag.contains("android:lineHeight=\"18sp\""));
        assertTrue(currentTag.contains("android:textColor=\"@color/rt_primary\""));

        String dialog = read("app/src/main/res/layout/dialog_bus_confirm.xml");
        for (String id : new String[]{
                "dialogBusConfirmRoot", "tvConfirmTitle", "tvConfirmDesc",
                "btnConfirmCancel", "btnConfirmProceed"}) {
            assertTrue("Missing confirm-dialog landmark @" + id, dialog.contains("@+id/" + id));
        }
        int proceedIndex = dialog.indexOf("@+id/btnConfirmProceed");
        int proceedStart = dialog.lastIndexOf("<TextView", proceedIndex);
        int proceedEnd = dialog.indexOf("/>", proceedIndex);
        assertTrue(proceedStart > 0 && proceedEnd > proceedIndex);
        String proceedTag = dialog.substring(proceedStart, proceedEnd);
        assertTrue(proceedTag.contains("android:fontFamily=\"@font/dm_sans_medium\""));
        assertTrue(proceedTag.contains("android:textSize=\"14sp\""));
        assertTrue(proceedTag.contains("android:lineHeight=\"20sp\""));
        assertTrue(proceedTag.contains("android:minHeight=\"44dp\""));
        assertTrue(proceedTag.contains("android:textStyle=\"normal\""));
        assertTrue(dialog.contains("android:paddingTop=\"@dimen/rt_space_xs\""));
    }

    @Test
    public void ui09StringsKeepExactDesignCopyAndHonestScheduleWording() throws IOException {
        String strings = read("app/src/main/res/values/strings.xml");
        String[] requiredCopy = {
                "<string name=\"bus_title_add\">Add bus</string>",
                "<string name=\"bus_title_edit\">Edit bus</string>",
                "<string name=\"bus_view_buses\">View buses</string>",
                "<string name=\"bus_name_label\">Bus or service name</string>",
                "<string name=\"bus_name_asterisk\">*</string>",
                "<string name=\"bus_name_required\">Enter a bus or service name.</string>",
                "<string name=\"bus_reg_label\">Fleet / registration number (optional)</string>",
                "<string name=\"bus_operator_label\">Operator</string>",
                "<string name=\"bus_service_class_label\">Service class</string>",
                "<string name=\"bus_time_label\">Usual departure time (optional)</string>",
                "<string name=\"bus_time_clear\">Clear</string>",
                "<string name=\"bus_time_hint\">hh:mm (e.g., 03:40)</string>",
                "<string name=\"bus_time_error\">Enter a 12-hour time as hh:mm (e.g., 03:40).</string>",
                "<string name=\"bus_time_honesty\">User-entered or locally learned reference; not verified public timetable data.</string>",
                "<string name=\"bus_ampm_am\">am</string>",
                "<string name=\"bus_ampm_pm\">pm</string>",
                "<string name=\"bus_notes_label\">Notes (optional)</string>",
                "<string name=\"bus_routes_served_title\">Routes served</string>",
                "<string name=\"bus_routes_served_desc\">A bus can serve more than one route. Unchecking a route detaches it without deleting the bus from your app.</string>",
                "<string name=\"bus_routes_empty\">No saved routes yet.</string>",
                "<string name=\"bus_delete_from_app\">Delete bus from app</string>",
                "<string name=\"bus_cancel\">Cancel</string>",
                "<string name=\"bus_save\">Save bus</string>",
                "<string name=\"bus_save_changes\">Save changes</string>",
                "<string name=\"bus_saving\">Saving.</string>",
                "<string name=\"bus_confirm_cancel\">Cancel</string>",
                "<string name=\"bus_confirm_delete\">Delete</string>",
                "<string name=\"bus_manage_title\">Buses</string>",
                "<string name=\"bus_manage_route_label\">Route</string>",
                "<string name=\"bus_manage_empty_app_title\">No buses saved in app</string>",
                "<string name=\"bus_manage_empty_route_title\">No buses attached to this route</string>",
                "<string name=\"bus_manage_empty_route_desc\">Attach an existing saved bus below or add a new bus.</string>",
                "<string name=\"bus_manage_attach_section\">Attach existing saved bus</string>",
                "<string name=\"bus_manage_add_cta\">Add new bus</string>",
                "<string name=\"bus_manage_edit\">Edit</string>",
                "<string name=\"bus_manage_detach\">Detach</string>",
                "<string name=\"bus_manage_attach\">Attach</string>"
        };
        for (String copy : requiredCopy) {
            assertTrue("Missing UI-09 copy: " + copy, strings.contains(copy));
        }
        assertFalse("Must not claim a verified timetable",
                strings.contains("Verified timetable available")
                        || strings.contains("Live vehicle"));
    }

    @Test
    public void ui09SourcesShareOneHelperAndDoNotDuplicateValidation() throws IOException {
        String activity = read(
                "app/src/main/java/com/titandev/runtime/ui/bus/AddBusActivity.java");
        String helper = read(
                "app/src/main/java/com/titandev/runtime/ui/bus/BusFormHelper.java");
        String contract = read(
                "app/src/main/java/com/titandev/runtime/ui/bus/BusFormContract.java");
        String sheet = read(
                "app/src/main/java/com/titandev/runtime/ui/routes/RouteBusesBottomSheet.java");
        String adapter = read(
                "app/src/main/java/com/titandev/runtime/ui/routes/RouteBusesAdapter.java");
        String corridor = read(
                "app/src/main/java/com/titandev/runtime/ui/corridor/AddCorridorActivity.java");
        String repository = read(
                "app/src/main/java/com/titandev/runtime/data/local/BusRouteRepository.java");

        // The activity/form delegate validation, time parsing, labels and copy to the helper.
        assertTrue(activity.contains("BusFormHelper.validate("));
        assertTrue(activity.contains("BusFormHelper.operatorAt("));
        assertTrue(activity.contains("BusFormHelper.serviceClassAt("));
        assertTrue(activity.contains("BusFormHelper.formatTimeInput("));
        assertTrue(activity.contains("BusFormHelper.routeMeta(")
                || activity.contains("BusFormHelper.routeStopsDistanceLabel("));
        assertTrue(activity.contains("BusFormHelper.scopeStatus("));
        assertTrue(activity.contains("BusFormHelper.feedbackSavedDesc("));
        assertTrue(activity.contains("BusFormHelper.deleteConfirmTitle("));
        assertTrue(activity.contains("BusFormHelper.DELETE_CONFIRM_DESC"));
        assertTrue(activity.contains("BusFormHelper.isPm("));
        assertFalse("Activity must not duplicate 12-hour regex validation",
                activity.contains("Pattern.compile"));
        assertFalse("Activity must not duplicate time regex validation",
                activity.contains("\\d{1,2}"));
        assertFalse("Activity must not write Room SQL directly",
                activity.contains("@Query") || activity.contains("SupportSQLiteDatabase"));
        assertTrue(activity.contains("BusRouteRepository.saveBusWithRoutes("));
        assertTrue(activity.contains("BusRouteRepository.deleteBus("));
        assertTrue(activity.contains("RouteBusesBottomSheet.newInstance("));
        assertTrue(activity.contains("BusFormHelper.EXTRA_") || activity.contains("BusFormContract."));

        // The helper is pure Java (no Android framework imports) and owns the time pattern.
        assertTrue(helper.contains("Pattern.compile(\"^(\\\\d{1,2}):(\\\\d{2})$\")"));
        assertTrue(helper.contains("public static ValidationResult validate("));
        assertTrue(helper.contains("public static TimeParseResult parseTime("));
        assertTrue(helper.contains("public static String formatClock12("));
        assertTrue(helper.contains("attachedBuses("));
        assertTrue(helper.contains("unattachedBuses("));
        assertTrue(helper.contains("detachConfirmDesc("));
        assertFalse("BusFormHelper must stay pure Java without Android framework imports",
                helper.contains("import android."));
        assertFalse("BusFormResult must stay pure Java without Android framework imports",
                read("app/src/main/java/com/titandev/runtime/ui/bus/BusFormResult.java")
                        .contains("import android."));
        assertTrue(contract.contains("AddBusActivity.class"));
        assertTrue(contract.contains("BusFormResult.fromExtrasMap("));
        assertTrue(contract.contains(".toExtrasMap()"));

        // The manage sheet uses the same filtering/copy/repository paths.
        assertTrue(sheet.contains("BusFormHelper.attachedBuses("));
        assertTrue(sheet.contains("BusFormHelper.unattachedBuses("));
        assertTrue(sheet.contains("BusFormHelper.manageAttachedTitle(")
                || adapter.contains("BusFormHelper.manageAttachedTitle("));
        assertTrue(sheet.contains("BusFormHelper.manageAttachedMeta(")
                || adapter.contains("BusFormHelper.manageAttachedMeta("));
        assertTrue(sheet.contains("BusFormHelper.detachConfirmTitle("));
        assertTrue(sheet.contains("BusFormHelper.detachConfirmDesc("));
        assertTrue(sheet.contains("BusRouteRepository.setBusRouteLinked("));
        assertTrue(sheet.contains("BusFormContract.newBusIntent(")
                || sheet.contains("BusFormContract.manageBusIntent("));

        // Add/Edit Route uses the shared result contract and no removed bottom sheet.
        assertTrue(corridor.contains("BusFormContract.pendingBusIntent("));
        assertTrue(corridor.contains("BusFormContract.readResult("));
        assertTrue(corridor.contains("BusFormResult"));
        assertFalse("Old add-bus bottom sheet must be gone",
                corridor.contains("AddBusBottomSheet"));

        // Repository keeps association sync/detach semantics and adds delete.
        assertTrue(repository.contains("saveBusWithRoutes("));
        assertTrue(repository.contains("setBusRouteLinked("));
        assertTrue(repository.contains("deleteBus("));
        assertTrue(repository.contains("syncBusRouteLinksInTransaction("));

        assertFalse("Removed old bottom sheet source must not remain",
                Files.exists(repoRoot().resolve(
                        "app/src/main/java/com/titandev/runtime/ui/corridor/AddBusBottomSheet.java")));
        assertFalse("Removed old sheet layout must not remain",
                Files.exists(repoRoot().resolve(
                        "app/src/main/res/layout/sheet_add_bus.xml")));
    }

    @Test
    public void ui09ProductSourcesDoNotHardcodeDesignSampleData() throws IOException {
        String activity = read(
                "app/src/main/java/com/titandev/runtime/ui/bus/AddBusActivity.java");
        String helper = read(
                "app/src/main/java/com/titandev/runtime/ui/bus/BusFormHelper.java");
        String adapter = read(
                "app/src/main/java/com/titandev/runtime/ui/routes/RouteBusesAdapter.java");
        String sheet = read(
                "app/src/main/java/com/titandev/runtime/ui/routes/RouteBusesBottomSheet.java");
        String corridor = read(
                "app/src/main/java/com/titandev/runtime/ui/corridor/AddCorridorActivity.java");
        String combined = activity + helper + adapter + sheet + corridor;
        String[] sampleData = {
                "St. George Motors", "KL-17-M-4821", "KSRTC FP",
                "Aluva", "Kothamangalam", "Muvattupuzha", "Angamaly",
                "03:28", "03:40", "03:45"
        };
        for (String sample : sampleData) {
            assertFalse("Design sample data must not be hardcoded: " + sample,
                    combined.contains(sample));
        }
        // The app must not ship or embed the design reference markup/JS.
        assertFalse(combined.contains("design_ref"));
        assertFalse(combined.contains("WebView"));
        assertFalse(combined.contains("androidx.compose"));
        assertFalse(combined.contains("kotlin."));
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
