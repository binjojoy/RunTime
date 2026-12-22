package com.titandev.runtime;

import com.titandev.runtime.domain.BusRouteLinkRules;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class BusRouteLinkRulesTest {

    @Test
    public void normalizeTrimsDropsBlankValuesAndDeduplicatesInOrder() {
        assertEquals(
                Arrays.asList("routeA", "routeB", "routeC"),
                BusRouteLinkRules.normalizeRouteIds(
                        Arrays.asList(" routeA ", null, "", "routeB", "routeA", "  ", "routeC")));
        assertTrue(BusRouteLinkRules.normalizeRouteIds(null).isEmpty());
    }

    @Test
    public void diffAddsAndRemovesOnlyChangedLinks() {
        BusRouteLinkRules.LinkDiff diff = BusRouteLinkRules.diff(
                Arrays.asList("routeA", "routeB"),
                Arrays.asList("routeB", "routeC", "routeC", " "));

        assertEquals(Collections.singletonList("routeC"), diff.toAdd);
        assertEquals(Collections.singletonList("routeA"), diff.toRemove);
    }

    @Test
    public void diffTreatsDuplicateLinksAsIdempotent() {
        BusRouteLinkRules.LinkDiff duplicateAttach = BusRouteLinkRules.diff(
                Arrays.asList("routeA", "routeA", "routeB"),
                Arrays.asList("routeA", "routeB"));
        assertTrue(duplicateAttach.toAdd.isEmpty());
        assertTrue(duplicateAttach.toRemove.isEmpty());

        BusRouteLinkRules.LinkDiff detachOneRoute = BusRouteLinkRules.diff(
                Arrays.asList("routeA", "routeB"),
                Collections.singletonList("routeB"));
        assertTrue(detachOneRoute.toAdd.isEmpty());
        assertEquals(Collections.singletonList("routeA"), detachOneRoute.toRemove);
    }
}
