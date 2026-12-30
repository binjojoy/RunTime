package com.titandev.runtime.data.local;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.room.Room;
import androidx.room.RoomDatabase;
import androidx.sqlite.db.SupportSQLiteDatabase;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.titandev.runtime.data.local.entity.BusEntity;
import com.titandev.runtime.data.local.entity.BusRouteEntity;
import com.titandev.runtime.data.local.entity.RouteEntity;
import com.titandev.runtime.data.local.entity.StopEntity;
import com.titandev.runtime.domain.Operator;
import com.titandev.runtime.domain.ServiceClass;
import com.titandev.runtime.domain.StopType;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

@RunWith(AndroidJUnit4.class)
public class BusRouteRepositoryTest {

    private AppDatabase database;

    @Before
    public void setUp() {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        database = Room.inMemoryDatabaseBuilder(context, AppDatabase.class)
                .allowMainThreadQueries()
                .addCallback(new RoomDatabase.Callback() {
                    @Override
                    public void onCreate(@NonNull SupportSQLiteDatabase db) {
                        super.onCreate(db);
                        DatabaseMigrations.installStopCodeTriggers(db);
                    }
                })
                .build();
        seedRoutes();
    }

    @After
    public void tearDown() {
        database.close();
    }

    private void seedRoutes() {
        database.stopDao().upsertAll(Arrays.asList(
                stop("sA0", "Origin A", "OA", StopType.STAND),
                stop("sA1", "Destination A", "DA", StopType.MAJOR_HUB),
                stop("sB0", "Origin B", "OB", StopType.STAND),
                stop("sB1", "Destination B", "DB", StopType.MAJOR_HUB),
                stop("sC0", "Origin C", "OC", StopType.STAND),
                stop("sC1", "Destination C", "DC", StopType.MAJOR_HUB)));
        database.routeDao().upsertRoute(new RouteEntity(
                "routeA", "Route A", "sA0", "sA1", 2.0, 300L, "polyA", "OSM", 1000L));
        database.routeDao().upsertRoute(new RouteEntity(
                "routeB", "Route B", "sB0", "sB1", 3.0, 420L, "polyB", "OSM", 1000L));
        database.routeDao().upsertRoute(new RouteEntity(
                "routeC", "Route C", "sC0", "sC1", 4.0, 540L, "polyC", "OSM", 1000L));
    }

    private static StopEntity stop(String id, String name, String code, StopType type) {
        return new StopEntity(id, name, code, type, type != StopType.PASSING_STOP,
                10.0, 76.3, 30, null, "test", true, "mapped_bus_stop");
    }

    @Test
    public void attachExistingBusToMultipleRoutesKeepsBusIdAndOtherLinks() {
        long busId = database.busDao().insert(new BusEntity(
                "Bus One", "KL01AB1234", Operator.KSRTC, ServiceClass.ORD, 420, "Morning"));

        assertTrue(BusRouteRepository.setBusRouteLinked(database, busId, "routeA", true));
        assertTrue(BusRouteRepository.setBusRouteLinked(database, busId, "routeB", true));
        // Re-attaching must be idempotent and must not duplicate the composite key.
        assertTrue(BusRouteRepository.setBusRouteLinked(database, busId, "routeA", true));

        BusEntity busAfterAttach = database.busDao().getByIdSync(busId);
        assertNotNull(busAfterAttach);
        assertEquals("Bus One", busAfterAttach.displayName);
        assertEquals("KL01AB1234", busAfterAttach.fleetOrRegNumber);
        assertEquals(Integer.valueOf(420), busAfterAttach.usualDepartureMinuteOfDay);
        assertEquals(2, database.busDao().getRouteLinksForBusSync(busId).size());
        assertEquals(1, database.busDao().getBusesByRouteSync("routeA").size());
        assertEquals(1, database.busDao().getBusesByRouteSync("routeB").size());

        // Detaching from one route must leave the bus and its other route link intact.
        assertFalse(BusRouteRepository.setBusRouteLinked(database, busId, "routeA", false));
        assertTrue(database.busDao().getBusesByRouteSync("routeA").isEmpty());
        assertEquals(1, database.busDao().getBusesByRouteSync("routeB").size());
        List<BusRouteEntity> remainingLinks = database.busDao().getRouteLinksForBusSync(busId);
        assertEquals(1, remainingLinks.size());
        assertEquals("routeB", remainingLinks.get(0).routeId);
        assertEquals(1, database.busDao().countSync());
    }

    @Test
    public void saveNewBusWithRoutesCreatesOneBusAndMultipleLinks() {
        BusEntity draft = new BusEntity(
                "New Bus", "KL02CD5678", Operator.PRIVATE, ServiceClass.LS, null, null);

        BusRouteRepository.SaveResult result = BusRouteRepository.saveBusWithRoutes(
                database, 0L, draft, Arrays.asList("routeA", "routeB", "routeA"));

        assertTrue(result.busId > 0L);
        assertEquals(2, result.linkedRouteCount);
        assertEquals(1, database.busDao().countSync());
        assertEquals(2, database.busDao().getRouteLinksForBusSync(result.busId).size());
        assertEquals(1, database.busDao().getBusesByRouteSync("routeA").size());
        assertEquals(1, database.busDao().getBusesByRouteSync("routeB").size());
        assertTrue(database.busDao().getBusesByRouteSync("routeC").isEmpty());
    }

    @Test
    public void editExistingBusKeepsIdAndSyncsRouteLinks() {
        long busId = database.busDao().insert(new BusEntity(
                "Old Bus", "KL03", Operator.KSRTC, ServiceClass.ORD, 420, "Old notes"));
        BusRouteRepository.setBusRouteLinked(database, busId, "routeA", true);

        BusEntity updated = new BusEntity(
                "Renamed Bus", "KL09XY0001", Operator.OTHER, ServiceClass.SF, 600, "Updated");
        BusRouteRepository.SaveResult result = BusRouteRepository.saveBusWithRoutes(
                database, busId, updated, Arrays.asList("routeB", "routeC"));

        assertEquals(busId, result.busId);
        assertEquals(2, result.linkedRouteCount);
        assertEquals(1, database.busDao().countSync());
        BusEntity stored = database.busDao().getByIdSync(busId);
        assertNotNull(stored);
        assertEquals("Renamed Bus", stored.displayName);
        assertEquals("KL09XY0001", stored.fleetOrRegNumber);
        assertEquals(Operator.OTHER, stored.operator);
        assertEquals(ServiceClass.SF, stored.serviceClass);
        assertEquals(Integer.valueOf(600), stored.usualDepartureMinuteOfDay);
        assertEquals("Updated", stored.notes);
        assertTrue(database.busDao().getBusesByRouteSync("routeA").isEmpty());
        assertEquals(1, database.busDao().getBusesByRouteSync("routeB").size());
        assertEquals(1, database.busDao().getBusesByRouteSync("routeC").size());
    }

    @Test
    public void rejectsMissingRouteWithoutChangingExistingBusOrLinks() {
        long busId = database.busDao().insert(new BusEntity(
                "Original Bus", "KL04", Operator.KSRTC, ServiceClass.ORD, 420, null));
        BusRouteRepository.setBusRouteLinked(database, busId, "routeA", true);

        BusEntity draft = new BusEntity(
                "Should Not Persist", "KL04", Operator.KSRTC, ServiceClass.ORD, 420, null);
        try {
            BusRouteRepository.saveBusWithRoutes(
                    database, busId, draft, Arrays.asList("routeB", "missing_route"));
            fail("Saving a bus with an unknown route must fail.");
        } catch (IllegalArgumentException expected) {
            assertNotNull(expected.getMessage());
        }

        BusEntity stored = database.busDao().getByIdSync(busId);
        assertNotNull(stored);
        assertEquals("Original Bus", stored.displayName);
        List<BusRouteEntity> links = database.busDao().getRouteLinksForBusSync(busId);
        assertEquals(1, links.size());
        assertEquals("routeA", links.get(0).routeId);
        assertTrue(database.busDao().getBusesByRouteSync("routeB").isEmpty());
    }

    @Test
    public void deleteBusCascadesItsLinksAndLeavesOtherBusesAndRoutesUntouched() {
        long busOneId = database.busDao().insert(new BusEntity(
                "Bus One", "KL10AA1111", Operator.KSRTC, ServiceClass.ORD, 420, null));
        long busTwoId = database.busDao().insert(new BusEntity(
                "Bus Two", "KL10BB2222", Operator.PRIVATE, ServiceClass.FP, 600, "Keep"));
        assertTrue(BusRouteRepository.setBusRouteLinked(database, busOneId, "routeA", true));
        assertTrue(BusRouteRepository.setBusRouteLinked(database, busOneId, "routeB", true));
        assertTrue(BusRouteRepository.setBusRouteLinked(database, busTwoId, "routeA", true));

        assertTrue(BusRouteRepository.deleteBus(database, busOneId));

        assertNull(database.busDao().getByIdSync(busOneId));
        assertTrue(database.busDao().getRouteLinksForBusSync(busOneId).isEmpty());
        assertEquals(1, database.busDao().countSync());

        BusEntity remainingBus = database.busDao().getByIdSync(busTwoId);
        assertNotNull(remainingBus);
        assertEquals("Bus Two", remainingBus.displayName);
        assertEquals("KL10BB2222", remainingBus.fleetOrRegNumber);
        assertEquals(Operator.PRIVATE, remainingBus.operator);
        assertEquals(ServiceClass.FP, remainingBus.serviceClass);
        assertEquals(Integer.valueOf(600), remainingBus.usualDepartureMinuteOfDay);
        assertEquals("Keep", remainingBus.notes);

        List<BusEntity> routeABuses = database.busDao().getBusesByRouteSync("routeA");
        assertEquals(1, routeABuses.size());
        assertEquals(busTwoId, routeABuses.get(0).busId);
        assertTrue(database.busDao().getBusesByRouteSync("routeB").isEmpty());
        assertNotNull(database.routeDao().getRouteByIdSync("routeA"));
        assertNotNull(database.routeDao().getRouteByIdSync("routeB"));
        assertNotNull(database.routeDao().getRouteByIdSync("routeC"));
    }

    @Test
    public void deleteBusHandlesUnlinkedAlreadyMissingAndInvalidIdsSafely() {
        long unlinkedBusId = database.busDao().insert(new BusEntity(
                "Unlinked Bus", null, Operator.OTHER, ServiceClass.TT, null, null));
        assertTrue(BusRouteRepository.deleteBus(database, unlinkedBusId));
        assertNull(database.busDao().getByIdSync(unlinkedBusId));
        assertEquals(0, database.busDao().countSync());

        long keptBusId = database.busDao().insert(new BusEntity(
                "Kept Bus", "KL11CC3333", Operator.KSRTC, ServiceClass.LS, 60, null));
        assertTrue(BusRouteRepository.setBusRouteLinked(database, keptBusId, "routeC", true));

        assertFalse(BusRouteRepository.deleteBus(database, keptBusId + 1000L));
        assertFalse(BusRouteRepository.deleteBus(database, 0L));
        assertFalse(BusRouteRepository.deleteBus(database, -7L));

        assertNotNull(database.busDao().getByIdSync(keptBusId));
        assertEquals(1, database.busDao().getRouteLinksForBusSync(keptBusId).size());
        assertEquals(1, database.busDao().getBusesByRouteSync("routeC").size());
    }
}
