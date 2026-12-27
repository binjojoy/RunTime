package com.titandev.runtime.ui.timeline;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class LiveAlertQueueTest {

    private static LiveAlert alert(String key, String message) {
        return LiveAlert.candidate(key, LiveAlert.Category.OTHER,
                LiveAlert.Severity.WARNING, message);
    }

    @Test
    public void reApplyingSameSnapshotDoesNotDuplicate() {
        LiveAlertQueue queue = new LiveAlertQueue();
        List<LiveAlert> candidates = Arrays.asList(
                alert("gps-unavailable", "GPS weak"),
                alert("paused", "Tracking paused"));

        List<LiveAlert> first = queue.apply("trip:7", candidates, 1_000L);
        List<LiveAlert> second = queue.apply("trip:7", candidates, 2_000L);

        assertEquals(2, first.size());
        assertEquals(2, second.size());
        assertEquals(first.get(0).key, second.get(0).key);
        assertEquals(first.get(1).key, second.get(1).key);
        assertEquals(1_000L, second.get(0).createdAtMillis);
        assertEquals(1_000L, second.get(0).updatedAtMillis);
    }

    @Test
    public void changedValueInSameEpisodeUpdatesExistingAlertInPlace() {
        LiveAlertQueue queue = new LiveAlertQueue();
        queue.apply("trip:7", Arrays.asList(
                alert("traffic:2", "Delayed by 2 min · Traffic near Hub")), 1_000L);

        List<LiveAlert> updated = queue.apply("trip:7", Arrays.asList(
                alert("traffic:2", "Delayed by 3 min · Traffic near Hub")), 5_000L);

        assertEquals(1, updated.size());
        assertEquals("traffic:2", updated.get(0).key);
        assertEquals("Delayed by 3 min · Traffic near Hub", updated.get(0).message);
        assertEquals(1_000L, updated.get(0).createdAtMillis);
        assertEquals(5_000L, updated.get(0).updatedAtMillis);
        assertEquals(1, queue.activeEpisodeCount());
    }

    @Test
    public void newEpisodeGoesAboveOlderAlerts() {
        LiveAlertQueue queue = new LiveAlertQueue();
        queue.apply("trip:7", Arrays.asList(alert("a", "Older A")), 1_000L);
        queue.apply("trip:7", Arrays.asList(
                alert("a", "Older A"),
                alert("b", "Newer B")), 2_000L);

        List<LiveAlert> visible = queue.apply("trip:7", Arrays.asList(
                alert("a", "Older A"),
                alert("b", "Newer B"),
                alert("c", "Newest C")), 3_000L);

        assertEquals(3, visible.size());
        assertEquals("c", visible.get(0).key);
        assertEquals("b", visible.get(1).key);
        assertEquals("a", visible.get(2).key);
    }

    @Test
    public void multipleSimultaneousNewAlertsPreserveCandidateOrderAtTop() {
        LiveAlertQueue queue = new LiveAlertQueue();
        queue.apply("trip:7", Arrays.asList(alert("old", "Old")), 1_000L);

        List<LiveAlert> visible = queue.apply("trip:7", Arrays.asList(
                alert("first", "First"),
                alert("second", "Second"),
                alert("old", "Old")), 2_000L);

        assertEquals(3, visible.size());
        assertEquals("first", visible.get(0).key);
        assertEquals("second", visible.get(1).key);
        assertEquals("old", visible.get(2).key);
    }

    @Test
    public void duplicateCandidateKeysAreDeduplicatedKeepingLastValue() {
        LiveAlertQueue queue = new LiveAlertQueue();
        List<LiveAlert> visible = queue.apply("trip:7", Arrays.asList(
                alert("traffic:1", "Delayed by 2 min"),
                alert("traffic:1", "Delayed by 4 min")), 1_000L);

        assertEquals(1, visible.size());
        assertEquals("traffic:1", visible.get(0).key);
        assertEquals("Delayed by 4 min", visible.get(0).message);
    }

    @Test
    public void dismissRemovesOnlyThatAlertAndDoesNotReappearOnSameEpisode() {
        LiveAlertQueue queue = new LiveAlertQueue();
        List<LiveAlert> candidates = Arrays.asList(
                alert("a", "Alert A"),
                alert("b", "Alert B"),
                alert("c", "Alert C"));
        queue.apply("trip:7", candidates, 1_000L);

        assertTrue(queue.dismiss("b", 1_500L));
        List<LiveAlert> afterDismiss = queue.getVisible();
        assertEquals(2, afterDismiss.size());
        assertEquals("a", afterDismiss.get(0).key);
        assertEquals("c", afterDismiss.get(1).key);
        assertTrue(queue.isDismissed("b"));
        assertTrue(queue.hasActiveEpisode("b"));

        // Re-rendering the same snapshot must not bring the dismissed alert back.
        List<LiveAlert> afterRender = queue.apply("trip:7", candidates, 2_000L);
        assertEquals(2, afterRender.size());
        assertEquals("a", afterRender.get(0).key);
        assertEquals("c", afterRender.get(1).key);

        // A value change in the same dismissed episode stays hidden.
        List<LiveAlert> changed = Arrays.asList(
                alert("a", "Alert A"),
                alert("b", "Alert B updated"),
                alert("c", "Alert C"));
        List<LiveAlert> afterUpdate = queue.apply("trip:7", changed, 3_000L);
        assertEquals(2, afterUpdate.size());
        assertEquals("a", afterUpdate.get(0).key);
        assertEquals("c", afterUpdate.get(1).key);
    }

    @Test
    public void dismissalIsForgottenWhenEpisodeEndsAndReturns() {
        LiveAlertQueue queue = new LiveAlertQueue();
        queue.apply("trip:7", Arrays.asList(
                alert("a", "Alert A"),
                alert("b", "Alert B")), 1_000L);
        assertTrue(queue.dismiss("a", 1_500L));
        assertEquals(1, queue.getVisible().size());

        // Episode A ends.
        queue.apply("trip:7", Collections.singletonList(alert("b", "Alert B")), 2_000L);
        assertFalse(queue.isDismissed("a"));
        assertFalse(queue.hasActiveEpisode("a"));

        // A later episode with the same identity can be shown again.
        List<LiveAlert> returned = queue.apply("trip:7", Arrays.asList(
                alert("a", "Alert A again"),
                alert("b", "Alert B")), 3_000L);
        assertEquals(2, returned.size());
        assertEquals("a", returned.get(0).key);
        assertEquals("Alert A again", returned.get(0).message);
    }

    @Test
    public void dismissingOneAlertPreservesRelativeOrderOfOthers() {
        LiveAlertQueue queue = new LiveAlertQueue();
        queue.apply("trip:7", Arrays.asList(
                alert("first", "First"),
                alert("second", "Second"),
                alert("third", "Third")), 1_000L);
        queue.dismiss("first", 1_200L);
        List<LiveAlert> visible = queue.getVisible();
        assertEquals(2, visible.size());
        assertEquals("second", visible.get(0).key);
        assertEquals("third", visible.get(1).key);

        queue.dismiss("third", 1_300L);
        visible = queue.getVisible();
        assertEquals(1, visible.size());
        assertEquals("second", visible.get(0).key);
    }

    @Test
    public void sessionChangeResetsQueueAndDismissals() {
        LiveAlertQueue queue = new LiveAlertQueue();
        queue.apply("trip:7", Arrays.asList(
                alert("a", "Alert A"),
                alert("b", "Alert B")), 1_000L);
        assertTrue(queue.dismiss("a", 1_500L));

        List<LiveAlert> newSession = queue.apply("trip:8", Arrays.asList(
                alert("a", "Alert A"),
                alert("b", "Alert B")), 2_000L);

        assertEquals("trip:8", queue.getSessionKey());
        assertFalse(queue.isDismissed("a"));
        assertEquals(2, newSession.size());
        assertEquals("a", newSession.get(0).key);
        assertEquals("b", newSession.get(1).key);
        assertEquals(2_000L, newSession.get(0).createdAtMillis);
    }

    @Test
    public void emptyCandidatesClearQueueButKeepSession() {
        LiveAlertQueue queue = new LiveAlertQueue();
        queue.apply("trip:7", Collections.singletonList(alert("a", "Alert A")), 1_000L);
        List<LiveAlert> cleared = queue.apply("trip:7", Collections.emptyList(), 2_000L);

        assertTrue(cleared.isEmpty());
        assertEquals(0, queue.activeEpisodeCount());
        assertEquals("trip:7", queue.getSessionKey());
        assertFalse(queue.hasActiveEpisode("a"));
    }
}
