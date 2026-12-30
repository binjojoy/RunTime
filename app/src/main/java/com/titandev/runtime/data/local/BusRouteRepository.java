package com.titandev.runtime.data.local;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.titandev.runtime.data.local.entity.BusEntity;
import com.titandev.runtime.data.local.entity.BusRouteEntity;
import com.titandev.runtime.data.local.entity.RouteEntity;
import com.titandev.runtime.domain.BusRouteLinkRules;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Transactional bus management over the existing {@code buses} and {@code bus_routes} tables.
 * It never creates a parallel association table, preserves bus IDs while editing, and only adds
 * or removes the requested route links.
 */
public final class BusRouteRepository {

    private BusRouteRepository() {
    }

    public static final class SaveResult {
        public final long busId;
        public final int linkedRouteCount;

        public SaveResult(long busId, int linkedRouteCount) {
            this.busId = busId;
            this.linkedRouteCount = linkedRouteCount;
        }
    }

    /**
     * Inserts a new bus when {@code existingBusId <= 0}, otherwise updates that existing bus
     * in place, then syncs its {@code bus_routes} links to exactly {@code desiredRouteIds}.
     */
    @NonNull
    public static SaveResult saveBusWithRoutes(@NonNull AppDatabase database,
                                               long existingBusId,
                                               @NonNull BusEntity draft,
                                               @Nullable List<String> desiredRouteIds) {
        validateBus(draft);
        List<String> normalizedRouteIds = BusRouteLinkRules.normalizeRouteIds(desiredRouteIds);
        final SaveResult[] resultHolder = new SaveResult[1];
        database.runInTransaction(() -> {
            validateRoutesExist(database, normalizedRouteIds);
            long busId;
            if (existingBusId > 0L) {
                BusEntity existing = database.busDao().getByIdSync(existingBusId);
                if (existing == null) {
                    throw new IllegalArgumentException("Saved bus no longer exists.");
                }
                draft.busId = existingBusId;
                database.busDao().update(draft);
                busId = existingBusId;
            } else {
                draft.busId = 0L;
                busId = database.busDao().insert(draft);
            }
            syncBusRouteLinksInTransaction(database, busId, normalizedRouteIds);
            resultHolder[0] = new SaveResult(busId, normalizedRouteIds.size());
        });
        if (resultHolder[0] == null) {
            throw new IllegalStateException("Bus save did not complete.");
        }
        return resultHolder[0];
    }

    /**
     * Attaches or detaches one existing bus and one existing route without touching the bus's
     * other route links. Re-attaching an already linked pair is idempotent.
     */
    public static boolean setBusRouteLinked(@NonNull AppDatabase database,
                                            long busId,
                                            @NonNull String routeId,
                                            boolean linked) {
        String normalizedRouteId = routeId.trim();
        if (normalizedRouteId.isEmpty()) {
            throw new IllegalArgumentException("Route id is missing.");
        }
        final boolean[] result = new boolean[1];
        database.runInTransaction(() -> {
            if (database.busDao().getByIdSync(busId) == null) {
                throw new IllegalArgumentException("Saved bus no longer exists.");
            }
            if (database.routeDao().getRouteByIdSync(normalizedRouteId) == null) {
                throw new IllegalArgumentException("Saved route no longer exists.");
            }
            if (linked) {
                database.busDao().insertBusRoute(new BusRouteEntity(busId, normalizedRouteId));
                result[0] = true;
            } else {
                database.busDao().deleteBusRoute(new BusRouteEntity(busId, normalizedRouteId));
                result[0] = false;
            }
        });
        return result[0];
    }

    /**
     * Deletes one saved bus from the local app. The {@code bus_routes} foreign key cascades, so
     * every route association for this bus is detached without touching any route or other bus.
     *
     * @return {@code true} when a bus row was deleted, {@code false} when it no longer exists
     */
    public static boolean deleteBus(@NonNull AppDatabase database, long busId) {
        if (busId <= 0L) {
            return false;
        }
        final boolean[] deleted = new boolean[1];
        database.runInTransaction(() -> {
            BusEntity existing = database.busDao().getByIdSync(busId);
            if (existing == null) {
                deleted[0] = false;
                return;
            }
            database.busDao().delete(existing);
            deleted[0] = true;
        });
        return deleted[0];
    }

    /**
     * Replaces the bus's links with exactly the normalized desired route IDs.
     */
    public static void syncBusRouteLinks(@NonNull AppDatabase database,
                                         long busId,
                                         @Nullable List<String> desiredRouteIds) {
        List<String> normalizedRouteIds = BusRouteLinkRules.normalizeRouteIds(desiredRouteIds);
        database.runInTransaction(() -> {
            if (database.busDao().getByIdSync(busId) == null) {
                throw new IllegalArgumentException("Saved bus no longer exists.");
            }
            validateRoutesExist(database, normalizedRouteIds);
            syncBusRouteLinksInTransaction(database, busId, normalizedRouteIds);
        });
    }

    private static void syncBusRouteLinksInTransaction(@NonNull AppDatabase database,
                                                       long busId,
                                                       @NonNull List<String> desiredRouteIds) {
        List<BusRouteEntity> currentLinks = database.busDao().getRouteLinksForBusSync(busId);
        List<String> currentRouteIds = new ArrayList<>();
        if (currentLinks != null) {
            for (BusRouteEntity link : currentLinks) {
                if (link != null && link.routeId != null) {
                    currentRouteIds.add(link.routeId);
                }
            }
        }
        BusRouteLinkRules.LinkDiff diff = BusRouteLinkRules.diff(currentRouteIds, desiredRouteIds);
        for (String routeId : diff.toAdd) {
            database.busDao().insertBusRoute(new BusRouteEntity(busId, routeId));
        }
        for (String routeId : diff.toRemove) {
            database.busDao().deleteBusRoute(new BusRouteEntity(busId, routeId));
        }
    }

    private static void validateRoutesExist(@NonNull AppDatabase database,
                                            @NonNull List<String> routeIds) {
        for (String routeId : routeIds) {
            RouteEntity route = database.routeDao().getRouteByIdSync(routeId);
            if (route == null) {
                throw new IllegalArgumentException("Selected route no longer exists.");
            }
        }
    }

    private static void validateBus(@NonNull BusEntity bus) {
        if (bus.displayName == null || bus.displayName.trim().isEmpty()) {
            throw new IllegalArgumentException("Bus name is required.");
        }
        if (bus.operator == null || bus.serviceClass == null) {
            throw new IllegalArgumentException("Bus operator and service class are required.");
        }
        if (bus.usualDepartureMinuteOfDay != null
                && (bus.usualDepartureMinuteOfDay < 0
                || bus.usualDepartureMinuteOfDay >= 24 * 60)) {
            throw new IllegalArgumentException("Usual departure time is invalid.");
        }
    }
}
