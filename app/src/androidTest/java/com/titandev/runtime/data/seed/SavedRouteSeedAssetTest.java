package com.titandev.runtime.data.seed;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.IOException;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

@RunWith(AndroidJUnit4.class)
public class SavedRouteSeedAssetTest {

    @Test
    public void packagedRoutesLoadAndAreSaveable() throws IOException {
        SavedRouteSeed.Document document = SavedRouteSeed.load(
                InstrumentationRegistry.getInstrumentation()
                        .getTargetContext()
                        .getAssets());

        assertEquals(11, document.routes.size());
        for (SavedRouteSeed.Route route : document.routes) {
            assertTrue(route.routeId, route.isSaveable());
        }
    }
}
