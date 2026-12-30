package com.titandev.runtime.ui.bus;

import com.titandev.runtime.data.local.entity.BusEntity;
import com.titandev.runtime.data.local.entity.BusRouteEntity;
import com.titandev.runtime.domain.Operator;
import com.titandev.runtime.domain.ServiceClass;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * Pure-Java contract tests for UI-09 shared validation, 12-hour time handling, enum labels,
 * route meta/scope copy, feedback copy and manage-sheet filtering/confirmation copy.
 */
public class BusFormHelperTest {

    @Test
    public void newBusDefaultsMatchDesignScript() {
        assertEquals(Operator.PRIVATE, BusFormHelper.DEFAULT_NEW_OPERATOR);
        assertEquals(ServiceClass.ORD, BusFormHelper.DEFAULT_NEW_SERVICE_CLASS);
        assertFalse(BusFormHelper.DEFAULT_NEW_IS_PM);
        assertEquals(1, BusFormHelper.operatorIndex(BusFormHelper.DEFAULT_NEW_OPERATOR));
        assertEquals(0, BusFormHelper.serviceClassIndex(BusFormHelper.DEFAULT_NEW_SERVICE_CLASS));
    }

    @Test
    public void operatorLabelsAndOrderMatchDesign() {
        assertEquals(
                Arrays.asList("KSRTC", "Private", "Other"),
                Arrays.asList(BusFormHelper.operatorLabels()));
        assertArrayEqualsOperators(
                new Operator[]{Operator.KSRTC, Operator.PRIVATE, Operator.OTHER},
                BusFormHelper.operators());
        assertEquals(Operator.KSRTC, BusFormHelper.operatorAt(0));
        assertEquals(Operator.PRIVATE, BusFormHelper.operatorAt(1));
        assertEquals(Operator.OTHER, BusFormHelper.operatorAt(2));
        assertEquals(Operator.KSRTC, BusFormHelper.operatorAt(-1));
        assertEquals(Operator.KSRTC, BusFormHelper.operatorAt(99));
        assertEquals(2, BusFormHelper.operatorIndex(Operator.OTHER));
        assertEquals(0, BusFormHelper.operatorIndex(null));
        assertEquals(Operator.PRIVATE,
                BusFormHelper.operatorFromName(" private ", Operator.KSRTC));
        assertEquals(Operator.KSRTC,
                BusFormHelper.operatorFromName("unknown", Operator.KSRTC));
        assertEquals(Operator.OTHER,
                BusFormHelper.operatorFromName(null, Operator.OTHER));
    }

    @Test
    public void serviceClassLabelsAndOrderMatchDesign() {
        assertEquals(
                Arrays.asList(
                        "Ordinary", "Fare stage", "Limited stop",
                        "Fast passenger", "Town to town", "Super fast"),
                Arrays.asList(BusFormHelper.serviceClassLabels()));
        assertArrayEqualsServiceClasses(
                new ServiceClass[]{
                        ServiceClass.ORD, ServiceClass.FSLS, ServiceClass.LS,
                        ServiceClass.FP, ServiceClass.TT, ServiceClass.SF
                },
                BusFormHelper.serviceClasses());
        assertEquals(ServiceClass.ORD, BusFormHelper.serviceClassAt(-1));
        assertEquals(ServiceClass.SF, BusFormHelper.serviceClassAt(5));
        assertEquals(ServiceClass.ORD, BusFormHelper.serviceClassAt(6));
        assertEquals(4, BusFormHelper.serviceClassIndex(ServiceClass.TT));
        assertEquals(0, BusFormHelper.serviceClassIndex(null));
        assertEquals("Ordinary", BusFormHelper.serviceClassLabel(null));
        assertEquals(ServiceClass.FP,
                BusFormHelper.serviceClassFromName(" fp ", ServiceClass.ORD));
        assertEquals(ServiceClass.ORD,
                BusFormHelper.serviceClassFromName("bogus", ServiceClass.ORD));
        assertEquals(ServiceClass.LS,
                BusFormHelper.serviceClassFromName(null, ServiceClass.LS));
    }

    @Test
    public void validateRequiresNonBlankNameAndParsesOptionalTwelveHourTime() {
        BusFormHelper.ValidationResult blank = BusFormHelper.validate("   ", "", false);
        assertFalse(blank.valid);
        assertTrue(blank.nameError);
        assertFalse(blank.timeError);
        assertEquals("", blank.trimmedName);
        assertNull(blank.departureMinuteOfDay);

        BusFormHelper.ValidationResult ok = BusFormHelper.validate("  Night Express  ", " 3:40 ", true);
        assertTrue(ok.valid);
        assertFalse(ok.nameError);
        assertFalse(ok.timeError);
        assertEquals("Night Express", ok.trimmedName);
        assertEquals(Integer.valueOf(15 * 60 + 40), ok.departureMinuteOfDay);

        BusFormHelper.ValidationResult badTime = BusFormHelper.validate("Bus", "13:00", false);
        assertFalse(badTime.valid);
        assertFalse(badTime.nameError);
        assertTrue(badTime.timeError);
        assertEquals("Bus", badTime.trimmedName);
        assertNull(badTime.departureMinuteOfDay);

        BusFormHelper.ValidationResult noTime = BusFormHelper.validate("Bus", null, true);
        assertTrue(noTime.valid);
        assertNull(noTime.departureMinuteOfDay);
        assertTrue(BusFormHelper.validate(null, "12:00", false).nameError);
    }

    @Test
    public void parseTimeAcceptsDesignFormatOnlyAndPreservesMeridiem() {
        assertEquals(Integer.valueOf(0), BusFormHelper.parseTime("12:00", false).minuteOfDay);
        assertEquals(Integer.valueOf(720), BusFormHelper.parseTime("12:00", true).minuteOfDay);
        assertEquals(Integer.valueOf(60), BusFormHelper.parseTime("1:00", false).minuteOfDay);
        assertEquals(Integer.valueOf(63), BusFormHelper.parseTime("01:03", false).minuteOfDay);
        assertEquals(Integer.valueOf(785), BusFormHelper.parseTime("1:05", true).minuteOfDay);
        assertEquals(Integer.valueOf(1439), BusFormHelper.parseTime("11:59", true).minuteOfDay);
        assertTrue(BusFormHelper.parseTime("   ", true).valid);
        assertNull(BusFormHelper.parseTime("", false).minuteOfDay);

        String[] invalid = {
                "0:30", "13:00", "12:60", "12:5", "1200", "noon", "12:00 pm",
                "-1:00", "1:2", "01:000", "24:00", "1.30"
        };
        for (String value : invalid) {
            assertFalse("Expected invalid time: " + value,
                    BusFormHelper.parseTime(value, false).valid);
            assertFalse("Expected invalid time: " + value,
                    BusFormHelper.isValid12HourTime(value));
        }
        assertTrue(BusFormHelper.isValid12HourTime("03:40"));
        assertTrue(BusFormHelper.isValid12HourTime(null));
    }

    @Test
    public void formatsTimeAndMeridiemFromMinuteOfDay() {
        assertEquals("", BusFormHelper.formatTimeInput(null));
        assertEquals("", BusFormHelper.formatClock12(null));
        assertEquals("am", BusFormHelper.formatAmPm(null));
        assertFalse(BusFormHelper.isPm(null));

        assertEquals("12:00", BusFormHelper.formatTimeInput(0));
        assertEquals("12:00 am", BusFormHelper.formatClock12(0));
        assertEquals("12:59", BusFormHelper.formatTimeInput(59));
        assertEquals("01:00", BusFormHelper.formatTimeInput(60));
        assertEquals("12:00 pm", BusFormHelper.formatClock12(720));
        assertEquals("pm", BusFormHelper.formatAmPm(720));
        assertTrue(BusFormHelper.isPm(720));
        assertEquals("03:40 pm", BusFormHelper.formatClock12(15 * 60 + 40));
        assertEquals("11:59 pm", BusFormHelper.formatClock12(1439));
        // Negative/overflow values normalize honestly into the 24-hour clock.
        assertEquals("12:00 am", BusFormHelper.formatClock12(1440));
        assertEquals("11:59 pm", BusFormHelper.formatClock12(-1));
    }

    @Test
    public void trimsOptionalValuesToNull() {
        assertNull(BusFormHelper.trimToNull(null));
        assertNull(BusFormHelper.trimToNull("   "));
        assertEquals("KL00TEST", BusFormHelper.trimToNull("  KL00TEST  "));
    }

    @Test
    public void routeMetaFormatsRealStopCountsAndDistance() {
        assertEquals("0", BusFormHelper.formatDistanceKm(-2.0));
        assertEquals("0", BusFormHelper.formatDistanceKm(Double.NaN));
        assertEquals("0", BusFormHelper.formatDistanceKm(Double.POSITIVE_INFINITY));
        assertEquals("0", BusFormHelper.formatDistanceKm(0.0));
        assertEquals("12", BusFormHelper.formatDistanceKm(12.0));
        assertEquals("12", BusFormHelper.formatDistanceKm(12.04));
        assertEquals("12.5", BusFormHelper.formatDistanceKm(12.46));
        assertEquals("9.1", BusFormHelper.formatDistanceKm(9.06));

        assertEquals("14 stops \u00b7 28 km",
                BusFormHelper.routeStopsDistanceLabel(14, 28.0));
        assertEquals("0 stops \u00b7 0 km",
                BusFormHelper.routeStopsDistanceLabel(-3, -1.0));
        assertEquals("14 stops \u00b7 28 km",
                BusFormHelper.routeMeta(14, 28.0, false));
        assertEquals("14 stops \u00b7 28 km \u00b7 Current route",
                BusFormHelper.routeMeta(14, 28.0, true));
        assertEquals("\u00b7 Current route", BusFormHelper.currentRouteSuffix());
        assertEquals("\u00b7 Current route", BusFormHelper.currentRouteSuffix().trim());
    }

    @Test
    public void scopeStatusDistinguishesLocalOnlyCurrentAndOtherRoutes() {
        assertEquals("Saved to your local app only \u00b7 Not attached to any route yet.",
                BusFormHelper.scopeStatus(0, false));
        assertEquals("Saved to your local app only \u00b7 Not attached to any route yet.",
                BusFormHelper.scopeStatus(-3, true));
        assertEquals("Saved to your local app and attached to the current route.",
                BusFormHelper.scopeStatus(1, true));
        assertEquals("Saved to your local app and attached to the current route plus 1 other.",
                BusFormHelper.scopeStatus(2, true));
        assertEquals("Saved to your local app and attached to the current route plus 2 other.",
                BusFormHelper.scopeStatus(3, true));
        assertEquals("Saved to your local app \u00b7 Attached to 1 route (not current route).",
                BusFormHelper.scopeStatus(1, false));
        assertEquals("Saved to your local app \u00b7 Attached to 3 routes (not current route).",
                BusFormHelper.scopeStatus(3, false));
    }

    @Test
    public void feedbackCopyMatchesDesign() {
        assertEquals("Saved to your local app (not attached to any route yet).",
                BusFormHelper.feedbackSavedDesc(0));
        assertEquals("Saved to your local app (not attached to any route yet).",
                BusFormHelper.feedbackSavedDesc(-1));
        assertEquals("Saved to your local app and attached to 1 route.",
                BusFormHelper.feedbackSavedDesc(1));
        assertEquals("Saved to your local app and attached to 2 routes.",
                BusFormHelper.feedbackSavedDesc(2));

        assertEquals("Add bus", BusFormHelper.TITLE_ADD);
        assertEquals("Edit bus", BusFormHelper.TITLE_EDIT);
        assertEquals("Save bus", BusFormHelper.SAVE_LABEL_NEW);
        assertEquals("Save changes", BusFormHelper.SAVE_LABEL_EDIT);
        assertEquals("Saving.", BusFormHelper.SAVE_LABEL_SAVING);
        assertEquals("Check required details", BusFormHelper.VALIDATION_TITLE);
        assertEquals("Fix the highlighted fields before saving.", BusFormHelper.VALIDATION_DESC);
        assertEquals("Bus saved", BusFormHelper.SAVED_TITLE);
        assertEquals("Bus deleted", BusFormHelper.DELETED_TITLE);
        assertEquals("Removed from your local app.", BusFormHelper.DELETED_DESC);
        assertEquals("View buses", BusFormHelper.VIEW_BUSES);
        assertEquals("Detach", BusFormHelper.DETACH_ACTION);
        assertEquals("Delete", BusFormHelper.DELETE_ACTION);
        assertEquals("This removes the bus from your local app and detaches it from all routes.",
                BusFormHelper.DELETE_CONFIRM_DESC);
    }

    @Test
    public void associatesBusesOnlyWithTheManagedRouteLink() {
        BusEntity busA = bus(1L, "Bus A", "REG-1", Operator.KSRTC,
                ServiceClass.ORD, 0);
        BusEntity busB = bus(2L, "Bus B", null, Operator.PRIVATE,
                ServiceClass.SF, 900);
        BusEntity busC = bus(3L, "Bus C", "", Operator.OTHER,
                ServiceClass.LS, null);
        List<BusEntity> all = Arrays.asList(busA, busB, busC);
        List<BusRouteEntity> links = Arrays.asList(
                new BusRouteEntity(1L, "routeA"),
                new BusRouteEntity(1L, " routeB "),
                new BusRouteEntity(2L, "routeB"));

        assertTrue(BusFormHelper.isBusLinkedToRoute(1L, "routeA", links));
        assertTrue(BusFormHelper.isBusLinkedToRoute(1L, " routeB ", links));
        assertFalse(BusFormHelper.isBusLinkedToRoute(2L, "routeA", links));
        assertFalse(BusFormHelper.isBusLinkedToRoute(1L, " ", links));
        assertFalse(BusFormHelper.isBusLinkedToRoute(1L, null, links));
        assertFalse(BusFormHelper.isBusLinkedToRoute(1L, "routeA", null));

        assertEquals(Collections.singletonList(busA),
                BusFormHelper.attachedBuses(all, links, "routeA"));
        assertEquals(Arrays.asList(busB, busC),
                BusFormHelper.unattachedBuses(all, links, "routeA"));
        assertEquals(Arrays.asList(busA, busB),
                BusFormHelper.attachedBuses(all, links, "routeB"));
        assertEquals(Collections.singletonList(busC),
                BusFormHelper.unattachedBuses(all, links, "routeB"));
        assertEquals(Collections.emptyList(),
                BusFormHelper.attachedBuses(null, links, "routeA"));
        assertEquals(Collections.emptyList(),
                BusFormHelper.unattachedBuses(null, links, "routeA"));
    }

    @Test
    public void manageSheetTitlesAndMetaMatchDesignCopy() {
        BusEntity withReg = bus(1L, "Bus A", "REG-1", Operator.KSRTC,
                ServiceClass.ORD, 0);
        BusEntity noReg = bus(2L, "Bus B", "   ", Operator.PRIVATE,
                ServiceClass.FP, 15 * 60 + 5);
        BusEntity noTime = bus(3L, "Bus C", null, Operator.OTHER,
                ServiceClass.TT, null);

        assertEquals("Bus A \u00b7 REG-1", BusFormHelper.manageAttachedTitle(withReg));
        assertEquals("Bus B", BusFormHelper.manageAttachedTitle(noReg));
        assertEquals("Bus C", BusFormHelper.manageAttachedTitle(noTime));
        assertEquals("Bus A", BusFormHelper.manageUnattachedTitle(withReg));
        assertEquals("", BusFormHelper.manageUnattachedTitle(
                bus(4L, null, null, Operator.KSRTC, ServiceClass.ORD, null)));

        assertEquals("KSRTC \u00b7 Ordinary \u00b7 Usual 12:00 am",
                BusFormHelper.manageAttachedMeta(withReg));
        assertEquals("Private \u00b7 Fast passenger \u00b7 Usual 03:05 pm",
                BusFormHelper.manageAttachedMeta(noReg));
        assertEquals("Other \u00b7 Town to town", BusFormHelper.manageAttachedMeta(noTime));
        assertEquals("", BusFormHelper.manageAttachedMeta(null));

        assertEquals("Private \u00b7 Fast passenger \u00b7 03:05 pm",
                BusFormHelper.manageUnattachedMeta(noReg));
        assertEquals("Other \u00b7 Town to town", BusFormHelper.manageUnattachedMeta(noTime));
        assertEquals("", BusFormHelper.manageUnattachedMeta(null));
    }

    @Test
    public void confirmationCopyMatchesDesign() {
        assertEquals("Detach Night Express?",
                BusFormHelper.detachConfirmTitle("  Night Express "));
        assertEquals("Detach this bus?", BusFormHelper.detachConfirmTitle(null));
        assertEquals("Detach this bus?", BusFormHelper.detachConfirmTitle("  "));
        assertEquals(
                "Removing this link only detaches the bus from Origin \u2192 Destination. "
                        + "The bus itself stays saved in your local app.",
                BusFormHelper.detachConfirmDesc("Origin \u2192 Destination"));
        assertEquals(
                "Removing this link only detaches the bus from this route. "
                        + "The bus itself stays saved in your local app.",
                BusFormHelper.detachConfirmDesc(" "));
        assertEquals("Delete Night Express?", BusFormHelper.deleteConfirmTitle("Night Express"));
        assertEquals("Delete this bus?", BusFormHelper.deleteConfirmTitle(null));

        assertEquals("No buses saved in app", BusFormHelper.MANAGE_EMPTY_APP_TITLE);
        assertEquals(
                "You haven't saved any buses yet. Add a bus to your local app to attach it to routes.",
                BusFormHelper.MANAGE_EMPTY_APP_DESC);
        assertEquals("No buses attached to this route", BusFormHelper.MANAGE_EMPTY_ROUTE_TITLE);
        assertEquals("Attach an existing saved bus below or add a new bus.",
                BusFormHelper.MANAGE_EMPTY_ROUTE_DESC);
        assertEquals("Attach existing saved bus", BusFormHelper.MANAGE_ATTACH_SECTION_LABEL);
        assertEquals("Add new bus", BusFormHelper.MANAGE_ADD_CTA);
    }

    private static BusEntity bus(long id, String name, String reg, Operator operator,
                                 ServiceClass serviceClass, Integer minuteOfDay) {
        BusEntity entity = new BusEntity(name, reg, operator, serviceClass, minuteOfDay, null);
        entity.busId = id;
        return entity;
    }

    private static void assertArrayEqualsOperators(Operator[] expected, Operator[] actual) {
        assertNotNull(actual);
        assertEquals(expected.length, actual.length);
        for (int i = 0; i < expected.length; i++) {
            assertEquals(expected[i], actual[i]);
        }
    }

    private static void assertArrayEqualsServiceClasses(ServiceClass[] expected,
                                                         ServiceClass[] actual) {
        assertNotNull(actual);
        assertEquals(expected.length, actual.length);
        for (int i = 0; i < expected.length; i++) {
            assertEquals(expected[i], actual[i]);
        }
    }
}
