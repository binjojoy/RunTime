package com.titandev.runtime.ui.timeline;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class TimelineRowsTest {

    @Test
    public void closedGroupsRenderMainStopThenSingleToggleRow() {
        List<TimelineViewModel.TimelineStopItem> stops = Arrays.asList(
                TimelineTestData.item(0, "Origin", "ORG", 0.0, true, null, 0L, 0L),
                TimelineTestData.item(1, "Passing A", null, 0.4, false, null, 0L, 0L),
                TimelineTestData.item(2, "Passing B", null, 0.8, false, null, 0L, 0L),
                TimelineTestData.item(3, "Hub", "HUB", 1.2, true, null, 0L, 0L));

        List<TimelineRows.Row> rows = TimelineRows.build(stops, Collections.emptySet());

        assertEquals(3, rows.size());
        assertEquals(TimelineRows.TYPE_STOP, rows.get(0).viewType);
        assertEquals("stop-0", rows.get(0).stop.stop.stopId);
        assertTrue(rows.get(0).isFirstOverall);
        assertTrue(rows.get(0).togglesGroupAfter);
        assertEquals(0, rows.get(0).groupMainSequence);

        TimelineRows.Row toggle = rows.get(1);
        assertEquals(TimelineRows.TYPE_GROUP_TOGGLE, toggle.viewType);
        assertEquals(2, toggle.passingStopCount);
        assertEquals(1.2, toggle.groupSpanKm, 1e-9);
        assertFalse(toggle.groupOpen);
        assertEquals("2 passing stops \u00b7 1.2 km", toggle.groupLabel());

        assertEquals(TimelineRows.TYPE_STOP, rows.get(2).viewType);
        assertEquals("stop-3", rows.get(2).stop.stop.stopId);
        assertTrue(rows.get(2).isLastOverall);
    }

    @Test
    public void expandedGroupInsertsPassingRowsAfterToggleWithoutAffectingMainOrder() {
        List<TimelineViewModel.TimelineStopItem> stops = Arrays.asList(
                TimelineTestData.item(0, "Origin", "ORG", 0.0, true, null, 0L, 0L),
                TimelineTestData.item(1, "Passing A", null, 0.4, false, null, 0L, 0L),
                TimelineTestData.item(2, "Passing B", null, 0.8, false, null, 0L, 0L),
                TimelineTestData.item(3, "Hub", "HUB", 1.2, true, null, 0L, 0L));

        List<TimelineRows.Row> rows = TimelineRows.build(
                stops, new HashSet<>(Collections.singletonList(0)));

        assertEquals(5, rows.size());
        assertEquals(TimelineRows.TYPE_STOP, rows.get(0).viewType);
        assertTrue(rows.get(0).togglesGroupAfter);
        TimelineRows.Row toggle = rows.get(1);
        assertEquals(TimelineRows.TYPE_GROUP_TOGGLE, toggle.viewType);
        assertTrue(toggle.groupOpen);
        assertEquals(TimelineRows.TYPE_STOP, rows.get(2).viewType);
        assertEquals("stop-1", rows.get(2).stop.stop.stopId);
        assertEquals(TimelineRows.TYPE_STOP, rows.get(3).viewType);
        assertEquals("stop-2", rows.get(3).stop.stop.stopId);
        assertEquals(TimelineRows.TYPE_STOP, rows.get(4).viewType);
        assertEquals("stop-3", rows.get(4).stop.stop.stopId);
        assertTrue(rows.get(4).isLastOverall);
    }

    @Test
    public void passingStopsBeforeFirstMainStopStayHiddenButTrailingGroupIsKept() {
        List<TimelineViewModel.TimelineStopItem> stops = Arrays.asList(
                TimelineTestData.item(0, "Lead Passing", null, 0.2, false, null, 0L, 0L),
                TimelineTestData.item(1, "Main", "MAIN", 1.0, true, null, 0L, 0L),
                TimelineTestData.item(2, "Tail Passing", null, 1.3, false, null, 0L, 0L));

        List<TimelineRows.Row> rows = TimelineRows.build(stops, Collections.emptySet());

        assertEquals(2, rows.size());
        assertEquals("stop-1", rows.get(0).stop.stop.stopId);
        assertFalse(rows.get(0).isLastOverall);
        assertEquals(TimelineRows.TYPE_GROUP_TOGGLE, rows.get(1).viewType);
        assertEquals(1, rows.get(1).passingStopCount);
        assertEquals("1 passing stop \u00b7 0.3 km", rows.get(1).groupLabel());
    }

    @Test
    public void expandedPassingRowsCarryOwningGroupSequence() {
        List<TimelineViewModel.TimelineStopItem> stops = Arrays.asList(
                TimelineTestData.item(0, "Origin", "ORG", 0.0, true, null, 0L, 0L),
                TimelineTestData.item(1, "Passing A", null, 0.4, false, null, 0L, 0L),
                TimelineTestData.item(2, "Hub", "HUB", 1.2, true, null, 0L, 0L));

        List<TimelineRows.Row> rows = TimelineRows.build(
                stops, new HashSet<>(Collections.singletonList(0)));

        assertEquals(-1, rows.get(0).parentGroupSequence);
        assertEquals(0, rows.get(2).parentGroupSequence);
        assertEquals(TimelineRows.TYPE_STOP, rows.get(2).viewType);
    }

    @Test
    public void expandedGroupRowsShareOneCollapseTargetAcrossEntireTintedArea() {
        List<TimelineViewModel.TimelineStopItem> stops = Arrays.asList(
                TimelineTestData.item(0, "Origin", "ORG", 0.0, true, null, 0L, 0L),
                TimelineTestData.item(1, "Passing A", null, 0.4, false, null, 0L, 0L),
                TimelineTestData.item(2, "Passing B", null, 0.8, false, null, 0L, 0L),
                TimelineTestData.item(3, "Hub", "HUB", 1.2, true, null, 0L, 0L));

        List<TimelineRows.Row> rows = TimelineRows.build(
                stops, new HashSet<>(Collections.singletonList(0)));

        // Owning main row (toggles group), and every expanded passing row in the tinted area.
        assertEquals(0, TimelineRows.Row.groupCollapseSequence(rows.get(0)));
        assertEquals(0, TimelineRows.Row.groupCollapseSequence(rows.get(2)));
        assertEquals(0, TimelineRows.Row.groupCollapseSequence(rows.get(3)));
        // Toggle row itself is wired by GroupToggleViewHolder; plain next main has no group.
        assertEquals(-1, TimelineRows.Row.groupCollapseSequence(rows.get(1)));
        assertEquals(-1, TimelineRows.Row.groupCollapseSequence(rows.get(4)));
        assertEquals(-1, TimelineRows.Row.groupCollapseSequence(null));
    }

    @Test
    public void routesWithoutMainStopsFallBackToFullPlainList() {
        List<TimelineViewModel.TimelineStopItem> stops = Arrays.asList(
                TimelineTestData.item(0, "A", null, 1.0, false, null, 0L, 0L),
                TimelineTestData.item(1, "B", null, 2.0, false, null, 0L, 0L));

        List<TimelineRows.Row> rows = TimelineRows.build(stops, Collections.emptySet());

        assertEquals(2, rows.size());
        assertEquals(TimelineRows.TYPE_STOP, rows.get(0).viewType);
        assertTrue(rows.get(0).isFirstOverall);
        assertFalse(rows.get(0).isLastOverall);
        assertEquals(TimelineRows.TYPE_STOP, rows.get(1).viewType);
        assertTrue(rows.get(1).isLastOverall);
    }

    @Test
    public void closedGroupWithActivePassingStopShowsBusMarkerOnlyWhenClosed() {
        TimelineViewModel.TimelineStopItem origin = TimelineTestData.item(
                0, "Origin", "ORG", 0.0, true, null, 0L, 0L);
        TimelineViewModel.TimelineStopItem passingActive =
                TimelineTestData.item(1, "Passing A", null, 0.4, false, null, 0L, 0L);
        TimelineViewModel.TimelineStopItem hub = TimelineTestData.item(
                2, "Hub", "HUB", 1.2, true, null, 0L, 0L);
        TimelineViewModel.TimelineStopItem activePassing = new TimelineViewModel.TimelineStopItem(
                passingActive.stop,
                passingActive.routeStop,
                passingActive.prediction,
                TimelineViewModel.NodeStatus.CURRENT,
                passingActive.haltReason,
                passingActive.liveStop);
        List<TimelineViewModel.TimelineStopItem> stops =
                Arrays.asList(origin, activePassing, hub);

        TimelineRows.Row closedToggle = TimelineRows.build(stops, Collections.emptySet()).get(1);
        assertFalse(closedToggle.groupOpen);
        assertTrue(closedToggle.showBusOnClosedGroup);

        TimelineRows.Row openToggle = TimelineRows.build(
                stops, new HashSet<>(Collections.singletonList(0))).get(1);
        assertTrue(openToggle.groupOpen);
        assertFalse(openToggle.showBusOnClosedGroup);
    }

    @Test
    public void defaultExpandedGroupsFollowActiveStopAndArrivalPendingState() {
        List<TimelineViewModel.TimelineStopItem> stops = Arrays.asList(
                TimelineTestData.item(0, "Origin", "ORG", 0.0, true, null, 0L, 0L),
                TimelineTestData.item(1, "Passing A", null, 0.4, false, null, 0L, 0L),
                TimelineTestData.item(2, "Passing B", null, 0.8, false, null, 0L, 0L),
                TimelineTestData.item(3, "Hub", "HUB", 1.2, true, null, 0L, 0L),
                TimelineTestData.item(4, "Passing C", null, 1.6, false, null, 0L, 0L),
                TimelineTestData.item(5, "Final", "FIN", 2.0, true, null, 0L, 0L));

        // Idle preview keeps every passing group closed.
        assertTrue(TimelineRows.defaultExpandedMainSequences(
                stops, 2, false, false).isEmpty());

        // Active passing stop opens only the group owned by its preceding main stop.
        assertEquals(Collections.singleton(0), TimelineRows.defaultExpandedMainSequences(
                stops, 2, true, false));
        assertEquals(Collections.singleton(3), TimelineRows.defaultExpandedMainSequences(
                stops, 4, true, false));

        // Main-stop states keep groups closed unless arrival is pending before the final stop.
        assertTrue(TimelineRows.defaultExpandedMainSequences(
                stops, 3, true, false).isEmpty());
        Set<Integer> stopsAtFinalWithPendingArrival =
                TimelineRows.defaultExpandedMainSequences(stops, 5, true, true);
        assertEquals(Collections.singleton(3), stopsAtFinalWithPendingArrival);
        assertTrue(TimelineRows.defaultExpandedMainSequences(
                stops, 5, true, false).isEmpty());
    }

    @Test
    public void emptyStopListProducesNoRowsAndSingleStopRowHasNoToggle() {
        assertTrue(TimelineRows.build(Collections.emptyList(), Collections.emptySet()).isEmpty());

        List<TimelineRows.Row> rows = TimelineRows.build(
                Collections.singletonList(TimelineTestData.item(
                        0, "Only", "ONLY", 0.0, true, null, 0L, 0L)),
                Collections.emptySet());
        assertEquals(1, rows.size());
        TimelineRows.Row only = rows.get(0);
        assertNotNull(only.stop);
        assertTrue(only.isFirstOverall);
        assertTrue(only.isLastOverall);
        assertFalse(only.togglesGroupAfter);
        assertNull(only.stop.liveStop);
    }

    @Test
    public void onlyFirstNonPassedGroupShowsPassingStopCountText() {
        TimelineViewModel.TimelineStopItem passedOrigin = withStatus(
                TimelineTestData.item(0, "Origin", "ORG", 0.0, true, null, 0L, 0L),
                TimelineViewModel.NodeStatus.PASSED);
        TimelineViewModel.TimelineStopItem passingA =
                TimelineTestData.item(1, "Passing A", null, 0.4, false, null, 0L, 0L);
        TimelineViewModel.TimelineStopItem currentHub = withStatus(
                TimelineTestData.item(2, "Hub", "HUB", 1.2, true, null, 0L, 0L),
                TimelineViewModel.NodeStatus.CURRENT);
        TimelineViewModel.TimelineStopItem passingB =
                TimelineTestData.item(3, "Passing B", null, 1.6, false, null, 0L, 0L);
        TimelineViewModel.TimelineStopItem finalStop =
                TimelineTestData.item(4, "Final", "FIN", 2.0, true, null, 0L, 0L);
        List<TimelineViewModel.TimelineStopItem> stops = Arrays.asList(
                passedOrigin, passingA, currentHub, passingB, finalStop);

        List<TimelineRows.Row> rows = TimelineRows.build(stops, Collections.emptySet());
        TimelineRows.Row passedGroupToggle = findToggle(rows, 0);
        TimelineRows.Row nextGroupToggle = findToggle(rows, 2);

        assertFalse(passedGroupToggle.showGroupLabel);
        assertEquals("", passedGroupToggle.displayedGroupLabel());
        assertEquals("1 passing stop \u00b7 1.2 km", passedGroupToggle.groupLabel());

        assertTrue(nextGroupToggle.showGroupLabel);
        assertEquals("1 passing stop \u00b7 0.8 km", nextGroupToggle.displayedGroupLabel());
    }

    @Test
    public void upcomingFirstGroupShowsLabelAndLaterGroupsStayTappableWithoutText() {
        TimelineViewModel.TimelineStopItem origin =
                TimelineTestData.item(0, "Origin", "ORG", 0.0, true, null, 0L, 0L);
        TimelineViewModel.TimelineStopItem passingA =
                TimelineTestData.item(1, "Passing A", null, 0.4, false, null, 0L, 0L);
        TimelineViewModel.TimelineStopItem hub =
                TimelineTestData.item(2, "Hub", "HUB", 1.2, true, null, 0L, 0L);
        TimelineViewModel.TimelineStopItem passingB =
                TimelineTestData.item(3, "Passing B", null, 1.6, false, null, 0L, 0L);
        TimelineViewModel.TimelineStopItem finalStop =
                TimelineTestData.item(4, "Final", "FIN", 2.0, true, null, 0L, 0L);
        List<TimelineViewModel.TimelineStopItem> stops =
                Arrays.asList(origin, passingA, hub, passingB, finalStop);

        List<TimelineRows.Row> rows = TimelineRows.build(stops, Collections.emptySet());
        TimelineRows.Row firstToggle = findToggle(rows, 0);
        TimelineRows.Row secondToggle = findToggle(rows, 2);

        assertTrue(firstToggle.showGroupLabel);
        assertEquals(firstToggle.groupLabel(), firstToggle.displayedGroupLabel());
        assertFalse(secondToggle.showGroupLabel);
        assertEquals("", secondToggle.displayedGroupLabel());
        assertNotNull(secondToggle);
    }

    @Test
    public void passedOriginKeepsLabelBeforeNextMainStopInsteadOfMovingDownRoute() {
        TimelineViewModel.TimelineStopItem passedOrigin = withStatus(
                TimelineTestData.item(0, "Origin", "ORG", 0.0, true, null, 0L, 0L),
                TimelineViewModel.NodeStatus.PASSED);
        TimelineViewModel.TimelineStopItem passingA =
                TimelineTestData.item(1, "Passing A", null, 0.4, false, null, 0L, 0L);
        TimelineViewModel.TimelineStopItem passingB =
                TimelineTestData.item(2, "Passing B", null, 0.8, false, null, 0L, 0L);
        TimelineViewModel.TimelineStopItem nextHub =
                TimelineTestData.item(3, "Next Hub", "HUB", 1.2, true, null, 0L, 0L);
        TimelineViewModel.TimelineStopItem laterPassing =
                TimelineTestData.item(4, "Later Passing", null, 1.6, false, null, 0L, 0L);
        TimelineViewModel.TimelineStopItem finalStop =
                TimelineTestData.item(5, "Final", "FIN", 2.0, true, null, 0L, 0L);
        List<TimelineViewModel.TimelineStopItem> stops = Arrays.asList(
                passedOrigin, passingA, passingB, nextHub, laterPassing, finalStop);

        List<TimelineRows.Row> rows = TimelineRows.build(stops, Collections.emptySet());
        TimelineRows.Row originGroup = findToggle(rows, 0);
        TimelineRows.Row nextStopGroup = findToggle(rows, 3);

        // While approaching the next main stop, the count stays on the leg being travelled.
        assertTrue(originGroup.showGroupLabel);
        assertEquals("2 passing stops \u00b7 1.2 km", originGroup.displayedGroupLabel());
        assertFalse(nextStopGroup.showGroupLabel);
        assertEquals("", nextStopGroup.displayedGroupLabel());

        // Once that main stop becomes current, the label moves to the new leg after it.
        TimelineViewModel.TimelineStopItem currentHub = withStatus(
                nextHub, TimelineViewModel.NodeStatus.CURRENT);
        List<TimelineRows.Row> afterReach = TimelineRows.build(
                Arrays.asList(passedOrigin, withStatus(passingA, TimelineViewModel.NodeStatus.PASSED),
                        withStatus(passingB, TimelineViewModel.NodeStatus.PASSED),
                        currentHub, laterPassing, finalStop),
                Collections.emptySet());
        assertFalse(findToggle(afterReach, 0).showGroupLabel);
        assertTrue(findToggle(afterReach, 3).showGroupLabel);
    }

    @Test
    public void labelDoesNotLeakPastNextMainStopWhenCurrentLegHasNoPassingStops() {
        TimelineViewModel.TimelineStopItem passedOrigin = withStatus(
                TimelineTestData.item(0, "Origin", "ORG", 0.0, true, null, 0L, 0L),
                TimelineViewModel.NodeStatus.PASSED);
        TimelineViewModel.TimelineStopItem nextHub =
                TimelineTestData.item(1, "Next Hub", "HUB", 1.2, true, null, 0L, 0L);
        TimelineViewModel.TimelineStopItem laterPassing =
                TimelineTestData.item(2, "Later Passing", null, 1.6, false, null, 0L, 0L);
        TimelineViewModel.TimelineStopItem finalStop =
                TimelineTestData.item(3, "Final", "FIN", 2.0, true, null, 0L, 0L);

        List<TimelineRows.Row> rows = TimelineRows.build(
                Arrays.asList(passedOrigin, nextHub, laterPassing, finalStop),
                Collections.emptySet());

        // Origin -> nextHub has no passing stops; the laterHub -> final group must stay quiet.
        TimelineRows.Row laterToggle = findToggle(rows, 1);
        assertFalse(laterToggle.showGroupLabel);
        assertEquals("", laterToggle.displayedGroupLabel());
    }

    @Test
    public void passedGroupsHideCountTextOnceEveryMainStopHasPassed() {
        List<TimelineViewModel.TimelineStopItem> stops = Arrays.asList(
                withStatus(TimelineTestData.item(
                        0, "Origin", "ORG", 0.0, true, null, 0L, 0L),
                        TimelineViewModel.NodeStatus.PASSED),
                TimelineTestData.item(1, "Passing A", null, 0.4, false, null, 0L, 0L),
                withStatus(TimelineTestData.item(
                        2, "Final", "FIN", 1.0, true, null, 0L, 0L),
                        TimelineViewModel.NodeStatus.PASSED));
        List<TimelineRows.Row> rows = TimelineRows.build(stops, Collections.emptySet());
        TimelineRows.Row toggle = findToggle(rows, 0);
        assertFalse(toggle.showGroupLabel);
        assertEquals("", toggle.displayedGroupLabel());
    }

    private static TimelineRows.Row findToggle(List<TimelineRows.Row> rows, int mainSequence) {
        for (TimelineRows.Row row : rows) {
            if (row.viewType == TimelineRows.TYPE_GROUP_TOGGLE
                    && row.groupMainSequence == mainSequence) {
                return row;
            }
        }
        throw new AssertionError("Missing group toggle for sequence " + mainSequence);
    }

    private static TimelineViewModel.TimelineStopItem withStatus(
            TimelineViewModel.TimelineStopItem item,
            TimelineViewModel.NodeStatus status) {
        return new TimelineViewModel.TimelineStopItem(
                item.stop, item.routeStop, item.prediction, status,
                item.haltReason, item.liveStop);
    }
}
