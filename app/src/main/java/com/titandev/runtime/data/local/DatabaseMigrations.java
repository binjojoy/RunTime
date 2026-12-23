package com.titandev.runtime.data.local;

import androidx.annotation.NonNull;
import androidx.room.migration.Migration;
import androidx.sqlite.db.SupportSQLiteDatabase;

/**
 * Non-destructive Room migrations preserving existing local routes, buses, stops and trips.
 */
public final class DatabaseMigrations {

    private static final String TMP_BUSES = "_mig_v2_buses";
    private static final String TMP_BUS_ROUTES = "_mig_v2_bus_routes";
    private static final String TMP_TRIPS = "_mig_v2_trips";
    private static final String TMP_STOP_LOGS = "_mig_v2_stop_time_logs";

    private DatabaseMigrations() {
    }

    /**
     * Version 1 -> 2:
     * - Adds explicit journey lifecycle status and separated actual/inferred timestamps to trips.
     * - Adds preserved baseline/expected/live prediction fields to trips and stop logs.
     * - Decouples buses from a single primary route via the bus_routes join table, migrating
     *   existing primaryRouteId associations.
     * - Adds sampled trip telemetry storage.
     *
     * <p>All rows from the affected legacy tables are first copied into unconstrained
     * staging tables. The legacy tables are then rebuilt so no ON DELETE CASCADE or SET NULL
     * action triggered by dropping a parent table can erase legacy rows or bus links.</p>
     */
    public static final Migration MIGRATION_1_2 = new Migration(1, 2) {
        @Override
        public void migrate(@NonNull SupportSQLiteDatabase db) {
            stageLegacyData(db);
            dropLegacyTables(db);
            createCurrentTables(db);
            restoreStagedData(db);
            dropStagingTables(db);
        }
    };

    /**
     * Version 2 -> 3 adds explicit coordinate availability and source quality to stops.
     * Existing stop coordinates remain intact and are treated as mapped.
     */
    public static final Migration MIGRATION_2_3 = new Migration(2, 3) {
        @Override
        public void migrate(@NonNull SupportSQLiteDatabase db) {
            db.execSQL("ALTER TABLE `stops` ADD COLUMN `hasCoordinates` "
                    + "INTEGER NOT NULL DEFAULT 1");
            db.execSQL("ALTER TABLE `stops` ADD COLUMN `coordinateStatus` "
                    + "TEXT NOT NULL DEFAULT 'mapped_bus_stop'");
        }
    };

    /**
     * Version 3 -> 4:
     * - Normalizes legacy PASSING_STOP rows to {@code stopCode = null} and installs SQLite
     *   triggers that reject future inserts/updates carrying a PASSING_STOP code.
     * - Adds nullable stop-name/code/type snapshot columns to {@code stop_time_logs} so new trip
     *   logs keep the label they were recorded with. Existing log rows are left untouched (no
     *   timing or identity fields are rewritten); new readers fall back to the live stop row for
     *   legacy logs whose snapshot columns are null.
     */
    public static final Migration MIGRATION_3_4 = new Migration(3, 4) {
        @Override
        public void migrate(@NonNull SupportSQLiteDatabase db) {
            db.execSQL("UPDATE `stops` SET `stopCode` = NULL "
                    + "WHERE `stopType` = 'PASSING_STOP' AND `stopCode` IS NOT NULL");

            db.execSQL("ALTER TABLE `stop_time_logs` ADD COLUMN `stopNameSnapshot` TEXT");
            db.execSQL("ALTER TABLE `stop_time_logs` ADD COLUMN `stopCodeSnapshot` TEXT");
            db.execSQL("ALTER TABLE `stop_time_logs` ADD COLUMN `stopTypeSnapshot` TEXT");

            installStopCodeTriggers(db);
        }
    };

    /**
     * Version 4 -> 5:
     * - Adds honest halt/congestion totals to trips (unexpected halt and GPS slow-congestion
     *   estimate) without touching existing timing values.
     * - Adds stop-log dwell, observed delay estimate, segment unexpected halt, passage-inference
     *   provenance and timing source so observed vs inferred vs manual values stay distinct.
     * Existing rows are preserved and legacy dwell is derived only when both timestamps exist.
     */
    public static final Migration MIGRATION_4_5 = new Migration(4, 5) {
        @Override
        public void migrate(@NonNull SupportSQLiteDatabase db) {
            db.execSQL("ALTER TABLE `trips` ADD COLUMN `totalUnexpectedHaltSec` "
                    + "INTEGER NOT NULL DEFAULT 0");
            db.execSQL("ALTER TABLE `trips` ADD COLUMN `totalSlowCongestionSec` "
                    + "INTEGER NOT NULL DEFAULT 0");

            db.execSQL("ALTER TABLE `stop_time_logs` ADD COLUMN `segmentDelayEstimateSec` "
                    + "INTEGER NOT NULL DEFAULT 0");
            db.execSQL("ALTER TABLE `stop_time_logs` ADD COLUMN `segmentUnexpectedHaltSec` "
                    + "INTEGER NOT NULL DEFAULT 0");
            db.execSQL("ALTER TABLE `stop_time_logs` ADD COLUMN `dwellSec` "
                    + "INTEGER NOT NULL DEFAULT 0");
            db.execSQL("ALTER TABLE `stop_time_logs` ADD COLUMN `isPassageInferred` "
                    + "INTEGER NOT NULL DEFAULT 0");
            db.execSQL("ALTER TABLE `stop_time_logs` ADD COLUMN `timingSource` TEXT");

            db.execSQL("UPDATE `stop_time_logs` SET `dwellSec` = "
                    + "CAST((`actualLeaveMillis` - `actualReachMillis`) / 1000 AS INTEGER) "
                    + "WHERE `actualReachMillis` > 0 AND `actualLeaveMillis` > `actualReachMillis`");
            db.execSQL("UPDATE `stop_time_logs` SET `timingSource` = "
                    + "CASE WHEN `isManuallyEdited` = 1 THEN 'MANUAL' ELSE 'OBSERVED' END "
                    + "WHERE `timingSource` IS NULL");
        }
    };

    /**
     * Version 5 -> 6:
     * - Adds local-only pending bus-journey suggestions produced by opt-in automatic detection.
     * Existing routes, stops, buses, trips, stop logs and telemetry rows are untouched.
     */
    public static final Migration MIGRATION_5_6 = new Migration(5, 6) {
        @Override
        public void migrate(@NonNull SupportSQLiteDatabase db) {
            db.execSQL("CREATE TABLE IF NOT EXISTS `journey_suggestions` ("
                    + "`suggestionId` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, "
                    + "`routeId` TEXT NOT NULL, "
                    + "`originStopId` TEXT NOT NULL, "
                    + "`destinationStopId` TEXT NOT NULL, "
                    + "`detectedStartMillis` INTEGER NOT NULL, "
                    + "`detectedEndMillis` INTEGER NOT NULL, "
                    + "`movingSec` INTEGER NOT NULL, "
                    + "`avgSpeedKmh` REAL NOT NULL, "
                    + "`maxSpeedKmh` REAL NOT NULL, "
                    + "`confidence` REAL NOT NULL, "
                    + "`onRouteFraction` REAL NOT NULL, "
                    + "`sampleCount` INTEGER NOT NULL, "
                    + "`status` TEXT NOT NULL, "
                    + "`createdAtMillis` INTEGER NOT NULL, "
                    + "`confirmedTripId` INTEGER, "
                    + "FOREIGN KEY(`routeId`) REFERENCES `routes`(`routeId`) "
                    + "ON UPDATE NO ACTION ON DELETE CASCADE , "
                    + "FOREIGN KEY(`originStopId`) REFERENCES `stops`(`stopId`) "
                    + "ON UPDATE NO ACTION ON DELETE CASCADE , "
                    + "FOREIGN KEY(`destinationStopId`) REFERENCES `stops`(`stopId`) "
                    + "ON UPDATE NO ACTION ON DELETE CASCADE )");
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_journey_suggestions_routeId` "
                    + "ON `journey_suggestions` (`routeId`)");
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_journey_suggestions_originStopId` "
                    + "ON `journey_suggestions` (`originStopId`)");
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_journey_suggestions_destinationStopId` "
                    + "ON `journey_suggestions` (`destinationStopId`)");
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_journey_suggestions_status` "
                    + "ON `journey_suggestions` (`status`)");
        }
    };

    /**
     * Version 6 -> 7:
     * - Adds journey outcome and intermediate alighting stop/time fields to trips.
     * - Preserves legacy rows: completed trips remain destination-reached, cancelled trips become
     *   cancelled, and all other legacy statuses become interrupted. No timing or stop data is
     *   rewritten.
     */
    public static final Migration MIGRATION_6_7 = new Migration(6, 7) {
        @Override
        public void migrate(@NonNull SupportSQLiteDatabase db) {
            db.execSQL("ALTER TABLE `trips` ADD COLUMN `journeyOutcome` "
                    + "TEXT NOT NULL DEFAULT 'DESTINATION_REACHED'");
            db.execSQL("ALTER TABLE `trips` ADD COLUMN `alightingStopId` TEXT");
            db.execSQL("ALTER TABLE `trips` ADD COLUMN `actualAlightingMillis` INTEGER");
            db.execSQL("UPDATE `trips` SET `journeyOutcome` = CASE "
                    + "WHEN `journeyStatus` = 'COMPLETED' THEN 'DESTINATION_REACHED' "
                    + "WHEN `journeyStatus` = 'CANCELLED' THEN 'CANCELLED' "
                    + "ELSE 'INTERRUPTED' END");
        }
    };

    /**
     * Version 7 -> 8:
     * - Adds nullable trip-scoped corrected coordinate snapshot columns to {@code stop_time_logs}.
     * - Existing stop logs, shared stops, routes, trips and telemetry are left untouched; legacy
     *   rows keep null corrected coordinates and continue to fall back to their stop row.
     */
    public static final Migration MIGRATION_7_8 = new Migration(7, 8) {
        @Override
        public void migrate(@NonNull SupportSQLiteDatabase db) {
            db.execSQL("ALTER TABLE `stop_time_logs` ADD COLUMN `correctedLatitude` REAL");
            db.execSQL("ALTER TABLE `stop_time_logs` ADD COLUMN `correctedLongitude` REAL");
        }
    };

    /**
     * Installs the SQLite triggers that enforce the stop-code invariant for every database,
     * whether it was freshly created at v4 or upgraded through {@link #MIGRATION_3_4}.
     */
    public static void installStopCodeTriggers(@NonNull SupportSQLiteDatabase db) {
        db.execSQL("CREATE TRIGGER IF NOT EXISTS `trg_stops_passing_stop_code_insert` "
                + "BEFORE INSERT ON `stops` "
                + "WHEN NEW.`stopType` = 'PASSING_STOP' AND NEW.`stopCode` IS NOT NULL "
                + "BEGIN "
                + "SELECT RAISE(ABORT, 'PASSING_STOP must have null stopCode'); "
                + "END");
        db.execSQL("CREATE TRIGGER IF NOT EXISTS `trg_stops_passing_stop_code_update` "
                + "BEFORE UPDATE OF `stopCode`, `stopType` ON `stops` "
                + "WHEN NEW.`stopType` = 'PASSING_STOP' AND NEW.`stopCode` IS NOT NULL "
                + "BEGIN "
                + "SELECT RAISE(ABORT, 'PASSING_STOP must have null stopCode'); "
                + "END");
    }

    private static void stageLegacyData(@NonNull SupportSQLiteDatabase db) {
        db.execSQL("DROP TABLE IF EXISTS `" + TMP_BUSES + "`");
        db.execSQL("DROP TABLE IF EXISTS `" + TMP_BUS_ROUTES + "`");
        db.execSQL("DROP TABLE IF EXISTS `" + TMP_TRIPS + "`");
        db.execSQL("DROP TABLE IF EXISTS `" + TMP_STOP_LOGS + "`");

        db.execSQL("CREATE TABLE `" + TMP_BUSES + "` ("
                + "`busId` INTEGER NOT NULL, "
                + "`displayName` TEXT NOT NULL, "
                + "`fleetOrRegNumber` TEXT, "
                + "`operator` TEXT NOT NULL, "
                + "`serviceClass` TEXT NOT NULL, "
                + "`usualDepartureMinuteOfDay` INTEGER, "
                + "`notes` TEXT)");
        db.execSQL("INSERT INTO `" + TMP_BUSES + "` ("
                + "`busId`, `displayName`, `fleetOrRegNumber`, `operator`, `serviceClass`, "
                + "`usualDepartureMinuteOfDay`, `notes`) "
                + "SELECT `busId`, `displayName`, `fleetOrRegNumber`, `operator`, `serviceClass`, "
                + "`usualDepartureMinuteOfDay`, `notes` FROM `buses`");

        db.execSQL("CREATE TABLE `" + TMP_BUS_ROUTES + "` ("
                + "`busId` INTEGER NOT NULL, "
                + "`routeId` TEXT NOT NULL)");
        db.execSQL("INSERT INTO `" + TMP_BUS_ROUTES + "` (`busId`, `routeId`) "
                + "SELECT DISTINCT `busId`, `primaryRouteId` FROM `buses` "
                + "WHERE `primaryRouteId` IS NOT NULL");

        db.execSQL("CREATE TABLE `" + TMP_TRIPS + "` ("
                + "`tripId` INTEGER NOT NULL, "
                + "`routeId` TEXT NOT NULL, "
                + "`busId` INTEGER, "
                + "`operator` TEXT NOT NULL, "
                + "`serviceClass` TEXT NOT NULL, "
                + "`startStopId` TEXT NOT NULL, "
                + "`endStopId` TEXT NOT NULL, "
                + "`routeOriginStopId` TEXT, "
                + "`boardingStopId` TEXT, "
                + "`journeyStatus` TEXT NOT NULL, "
                + "`requestedAtMillis` INTEGER NOT NULL, "
                + "`boardingStandReachedMillis` INTEGER, "
                + "`actualBoardingMillis` INTEGER, "
                + "`observedOriginDepartureMillis` INTEGER, "
                + "`inferredOriginDepartureMillis` INTEGER, "
                + "`actualCompletionMillis` INTEGER, "
                + "`initialBaselineArrivalMillis` INTEGER, "
                + "`initialExpectedArrivalMillis` INTEGER, "
                + "`livePredictedArrivalMillis` INTEGER, "
                + "`actualArrivalMillis` INTEGER, "
                + "`arrivalDeviationMinutes` INTEGER, "
                + "`predictionSource` TEXT NOT NULL, "
                + "`predictionConfidence` REAL NOT NULL, "
                + "`dayOfWeek` INTEGER NOT NULL, "
                + "`totalMovingSec` INTEGER NOT NULL, "
                + "`totalStopDwellSec` INTEGER NOT NULL, "
                + "`totalTrafficDelaySec` INTEGER NOT NULL, "
                + "`avgSpeedKmh` REAL NOT NULL, "
                + "`topSpeedKmh` REAL NOT NULL, "
                + "`mapBaselineDurationSec` INTEGER NOT NULL, "
                + "`isManualEntry` INTEGER NOT NULL, "
                + "`isSyntheticDebugData` INTEGER NOT NULL)");
        db.execSQL("INSERT INTO `" + TMP_TRIPS + "` ("
                + "`tripId`, `routeId`, `busId`, `operator`, `serviceClass`, "
                + "`startStopId`, `endStopId`, `routeOriginStopId`, `boardingStopId`, "
                + "`journeyStatus`, `requestedAtMillis`, `boardingStandReachedMillis`, "
                + "`actualBoardingMillis`, `observedOriginDepartureMillis`, "
                + "`inferredOriginDepartureMillis`, `actualCompletionMillis`, "
                + "`initialBaselineArrivalMillis`, `initialExpectedArrivalMillis`, "
                + "`livePredictedArrivalMillis`, `actualArrivalMillis`, "
                + "`arrivalDeviationMinutes`, `predictionSource`, `predictionConfidence`, "
                + "`dayOfWeek`, `totalMovingSec`, `totalStopDwellSec`, `totalTrafficDelaySec`, "
                + "`avgSpeedKmh`, `topSpeedKmh`, `mapBaselineDurationSec`, "
                + "`isManualEntry`, `isSyntheticDebugData`) "
                + "SELECT `tripId`, `routeId`, `busId`, `operator`, `serviceClass`, "
                + "`startStopId`, `endStopId`, `startStopId`, NULL, "
                + "CASE WHEN `endTimeMillis` > `startTimeMillis` THEN 'COMPLETED' "
                + "ELSE 'INTERRUPTED' END, "
                + "`startTimeMillis`, NULL, NULL, NULL, NULL, "
                + "CASE WHEN `endTimeMillis` > `startTimeMillis` THEN `endTimeMillis` "
                + "ELSE NULL END, "
                + "NULL, NULL, NULL, "
                + "CASE WHEN `endTimeMillis` > `startTimeMillis` THEN `endTimeMillis` "
                + "ELSE NULL END, "
                + "NULL, 'UNAVAILABLE', 0.0, "
                + "`dayOfWeek`, `totalMovingSec`, `totalStopDwellSec`, `totalTrafficDelaySec`, "
                + "`avgSpeedKmh`, `topSpeedKmh`, `mapBaselineDurationSec`, "
                + "`isManualEntry`, `isSyntheticDebugData` FROM `trips`");

        db.execSQL("CREATE TABLE `" + TMP_STOP_LOGS + "` ("
                + "`logId` INTEGER NOT NULL, "
                + "`tripId` INTEGER NOT NULL, "
                + "`stopId` TEXT NOT NULL, "
                + "`predictedReachMillis` INTEGER NOT NULL, "
                + "`predictedLeaveMillis` INTEGER NOT NULL, "
                + "`initialBaselineReachMillis` INTEGER, "
                + "`livePredictedReachMillis` INTEGER, "
                + "`livePredictedLeaveMillis` INTEGER, "
                + "`actualReachMillis` INTEGER NOT NULL, "
                + "`actualLeaveMillis` INTEGER NOT NULL, "
                + "`segmentMovingSec` INTEGER NOT NULL, "
                + "`segmentTrafficDelaySec` INTEGER NOT NULL, "
                + "`haltReason` TEXT NOT NULL, "
                + "`observedCellId` TEXT, "
                + "`isManuallyEdited` INTEGER NOT NULL)");
        db.execSQL("INSERT INTO `" + TMP_STOP_LOGS + "` ("
                + "`logId`, `tripId`, `stopId`, `predictedReachMillis`, "
                + "`predictedLeaveMillis`, `initialBaselineReachMillis`, "
                + "`livePredictedReachMillis`, `livePredictedLeaveMillis`, "
                + "`actualReachMillis`, `actualLeaveMillis`, `segmentMovingSec`, "
                + "`segmentTrafficDelaySec`, `haltReason`, `observedCellId`, "
                + "`isManuallyEdited`) "
                + "SELECT `logId`, `tripId`, `stopId`, `predictedReachMillis`, "
                + "`predictedLeaveMillis`, NULL, NULL, NULL, "
                + "`actualReachMillis`, `actualLeaveMillis`, `segmentMovingSec`, "
                + "`segmentTrafficDelaySec`, `haltReason`, `observedCellId`, "
                + "`isManuallyEdited` FROM `stop_time_logs`");
    }

    private static void dropLegacyTables(@NonNull SupportSQLiteDatabase db) {
        db.execSQL("DROP TABLE IF EXISTS `stop_time_logs`");
        db.execSQL("DROP TABLE IF EXISTS `trips`");
        db.execSQL("DROP TABLE IF EXISTS `buses`");
    }

    private static void createCurrentTables(@NonNull SupportSQLiteDatabase db) {
        db.execSQL("CREATE TABLE IF NOT EXISTS `buses` ("
                + "`busId` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, "
                + "`displayName` TEXT NOT NULL, "
                + "`fleetOrRegNumber` TEXT, "
                + "`operator` TEXT NOT NULL, "
                + "`serviceClass` TEXT NOT NULL, "
                + "`usualDepartureMinuteOfDay` INTEGER, "
                + "`notes` TEXT)");

        db.execSQL("CREATE TABLE IF NOT EXISTS `bus_routes` ("
                + "`busId` INTEGER NOT NULL, "
                + "`routeId` TEXT NOT NULL, "
                + "PRIMARY KEY(`busId`, `routeId`), "
                + "FOREIGN KEY(`busId`) REFERENCES `buses`(`busId`) "
                + "ON UPDATE NO ACTION ON DELETE CASCADE , "
                + "FOREIGN KEY(`routeId`) REFERENCES `routes`(`routeId`) "
                + "ON UPDATE NO ACTION ON DELETE CASCADE )");
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_bus_routes_busId` "
                + "ON `bus_routes` (`busId`)");
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_bus_routes_routeId` "
                + "ON `bus_routes` (`routeId`)");

        db.execSQL("CREATE TABLE IF NOT EXISTS `trips` ("
                + "`tripId` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, "
                + "`routeId` TEXT NOT NULL, "
                + "`busId` INTEGER, "
                + "`operator` TEXT NOT NULL, "
                + "`serviceClass` TEXT NOT NULL, "
                + "`startStopId` TEXT NOT NULL, "
                + "`endStopId` TEXT NOT NULL, "
                + "`routeOriginStopId` TEXT, "
                + "`boardingStopId` TEXT, "
                + "`journeyStatus` TEXT NOT NULL, "
                + "`requestedAtMillis` INTEGER NOT NULL, "
                + "`boardingStandReachedMillis` INTEGER, "
                + "`actualBoardingMillis` INTEGER, "
                + "`observedOriginDepartureMillis` INTEGER, "
                + "`inferredOriginDepartureMillis` INTEGER, "
                + "`actualCompletionMillis` INTEGER, "
                + "`initialBaselineArrivalMillis` INTEGER, "
                + "`initialExpectedArrivalMillis` INTEGER, "
                + "`livePredictedArrivalMillis` INTEGER, "
                + "`actualArrivalMillis` INTEGER, "
                + "`arrivalDeviationMinutes` INTEGER, "
                + "`predictionSource` TEXT NOT NULL, "
                + "`predictionConfidence` REAL NOT NULL, "
                + "`dayOfWeek` INTEGER NOT NULL, "
                + "`totalMovingSec` INTEGER NOT NULL, "
                + "`totalStopDwellSec` INTEGER NOT NULL, "
                + "`totalTrafficDelaySec` INTEGER NOT NULL, "
                + "`avgSpeedKmh` REAL NOT NULL, "
                + "`topSpeedKmh` REAL NOT NULL, "
                + "`mapBaselineDurationSec` INTEGER NOT NULL, "
                + "`isManualEntry` INTEGER NOT NULL, "
                + "`isSyntheticDebugData` INTEGER NOT NULL, "
                + "FOREIGN KEY(`routeId`) REFERENCES `routes`(`routeId`) "
                + "ON UPDATE NO ACTION ON DELETE CASCADE , "
                + "FOREIGN KEY(`busId`) REFERENCES `buses`(`busId`) "
                + "ON UPDATE NO ACTION ON DELETE SET NULL , "
                + "FOREIGN KEY(`startStopId`) REFERENCES `stops`(`stopId`) "
                + "ON UPDATE NO ACTION ON DELETE RESTRICT , "
                + "FOREIGN KEY(`endStopId`) REFERENCES `stops`(`stopId`) "
                + "ON UPDATE NO ACTION ON DELETE RESTRICT )");
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_trips_routeId` ON `trips` (`routeId`)");
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_trips_busId` ON `trips` (`busId`)");
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_trips_startStopId` "
                + "ON `trips` (`startStopId`)");
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_trips_endStopId` "
                + "ON `trips` (`endStopId`)");
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_trips_journeyStatus` "
                + "ON `trips` (`journeyStatus`)");

        db.execSQL("CREATE TABLE IF NOT EXISTS `stop_time_logs` ("
                + "`logId` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, "
                + "`tripId` INTEGER NOT NULL, "
                + "`stopId` TEXT NOT NULL, "
                + "`predictedReachMillis` INTEGER NOT NULL, "
                + "`predictedLeaveMillis` INTEGER NOT NULL, "
                + "`initialBaselineReachMillis` INTEGER, "
                + "`livePredictedReachMillis` INTEGER, "
                + "`livePredictedLeaveMillis` INTEGER, "
                + "`actualReachMillis` INTEGER NOT NULL, "
                + "`actualLeaveMillis` INTEGER NOT NULL, "
                + "`segmentMovingSec` INTEGER NOT NULL, "
                + "`segmentTrafficDelaySec` INTEGER NOT NULL, "
                + "`haltReason` TEXT NOT NULL, "
                + "`observedCellId` TEXT, "
                + "`isManuallyEdited` INTEGER NOT NULL, "
                + "FOREIGN KEY(`tripId`) REFERENCES `trips`(`tripId`) "
                + "ON UPDATE NO ACTION ON DELETE CASCADE , "
                + "FOREIGN KEY(`stopId`) REFERENCES `stops`(`stopId`) "
                + "ON UPDATE NO ACTION ON DELETE CASCADE )");
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_stop_time_logs_tripId` "
                + "ON `stop_time_logs` (`tripId`)");
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_stop_time_logs_stopId` "
                + "ON `stop_time_logs` (`stopId`)");

        db.execSQL("CREATE TABLE IF NOT EXISTS `trip_telemetry_samples` ("
                + "`sampleId` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, "
                + "`tripId` INTEGER NOT NULL, "
                + "`timestampMillis` INTEGER NOT NULL, "
                + "`distanceAlongRouteKm` REAL NOT NULL, "
                + "`routeProgressFraction` REAL NOT NULL, "
                + "`speedKmh` REAL NOT NULL, "
                + "`locationAccuracyMeters` REAL, "
                + "`bearingDegrees` REAL, "
                + "`nearestStopId` TEXT, "
                + "`routeSegmentIndex` INTEGER NOT NULL, "
                + "FOREIGN KEY(`tripId`) REFERENCES `trips`(`tripId`) "
                + "ON UPDATE NO ACTION ON DELETE CASCADE )");
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_trip_telemetry_samples_tripId` "
                + "ON `trip_telemetry_samples` (`tripId`)");
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_trip_telemetry_samples_timestampMillis` "
                + "ON `trip_telemetry_samples` (`timestampMillis`)");
    }

    private static void restoreStagedData(@NonNull SupportSQLiteDatabase db) {
        db.execSQL("INSERT INTO `buses` ("
                + "`busId`, `displayName`, `fleetOrRegNumber`, `operator`, `serviceClass`, "
                + "`usualDepartureMinuteOfDay`, `notes`) "
                + "SELECT `busId`, `displayName`, `fleetOrRegNumber`, `operator`, `serviceClass`, "
                + "`usualDepartureMinuteOfDay`, `notes` FROM `" + TMP_BUSES + "`");
        db.execSQL("INSERT INTO `bus_routes` (`busId`, `routeId`) "
                + "SELECT `busId`, `routeId` FROM `" + TMP_BUS_ROUTES + "`");
        db.execSQL("INSERT INTO `trips` ("
                + "`tripId`, `routeId`, `busId`, `operator`, `serviceClass`, "
                + "`startStopId`, `endStopId`, `routeOriginStopId`, `boardingStopId`, "
                + "`journeyStatus`, `requestedAtMillis`, `boardingStandReachedMillis`, "
                + "`actualBoardingMillis`, `observedOriginDepartureMillis`, "
                + "`inferredOriginDepartureMillis`, `actualCompletionMillis`, "
                + "`initialBaselineArrivalMillis`, `initialExpectedArrivalMillis`, "
                + "`livePredictedArrivalMillis`, `actualArrivalMillis`, "
                + "`arrivalDeviationMinutes`, `predictionSource`, `predictionConfidence`, "
                + "`dayOfWeek`, `totalMovingSec`, `totalStopDwellSec`, `totalTrafficDelaySec`, "
                + "`avgSpeedKmh`, `topSpeedKmh`, `mapBaselineDurationSec`, "
                + "`isManualEntry`, `isSyntheticDebugData`) "
                + "SELECT `tripId`, `routeId`, `busId`, `operator`, `serviceClass`, "
                + "`startStopId`, `endStopId`, `routeOriginStopId`, `boardingStopId`, "
                + "`journeyStatus`, `requestedAtMillis`, `boardingStandReachedMillis`, "
                + "`actualBoardingMillis`, `observedOriginDepartureMillis`, "
                + "`inferredOriginDepartureMillis`, `actualCompletionMillis`, "
                + "`initialBaselineArrivalMillis`, `initialExpectedArrivalMillis`, "
                + "`livePredictedArrivalMillis`, `actualArrivalMillis`, "
                + "`arrivalDeviationMinutes`, `predictionSource`, `predictionConfidence`, "
                + "`dayOfWeek`, `totalMovingSec`, `totalStopDwellSec`, `totalTrafficDelaySec`, "
                + "`avgSpeedKmh`, `topSpeedKmh`, `mapBaselineDurationSec`, "
                + "`isManualEntry`, `isSyntheticDebugData` FROM `" + TMP_TRIPS + "`");
        db.execSQL("INSERT INTO `stop_time_logs` ("
                + "`logId`, `tripId`, `stopId`, `predictedReachMillis`, "
                + "`predictedLeaveMillis`, `initialBaselineReachMillis`, "
                + "`livePredictedReachMillis`, `livePredictedLeaveMillis`, "
                + "`actualReachMillis`, `actualLeaveMillis`, `segmentMovingSec`, "
                + "`segmentTrafficDelaySec`, `haltReason`, `observedCellId`, "
                + "`isManuallyEdited`) "
                + "SELECT `logId`, `tripId`, `stopId`, `predictedReachMillis`, "
                + "`predictedLeaveMillis`, `initialBaselineReachMillis`, "
                + "`livePredictedReachMillis`, `livePredictedLeaveMillis`, "
                + "`actualReachMillis`, `actualLeaveMillis`, `segmentMovingSec`, "
                + "`segmentTrafficDelaySec`, `haltReason`, `observedCellId`, "
                + "`isManuallyEdited` FROM `" + TMP_STOP_LOGS + "`");
    }

    private static void dropStagingTables(@NonNull SupportSQLiteDatabase db) {
        db.execSQL("DROP TABLE IF EXISTS `" + TMP_STOP_LOGS + "`");
        db.execSQL("DROP TABLE IF EXISTS `" + TMP_TRIPS + "`");
        db.execSQL("DROP TABLE IF EXISTS `" + TMP_BUS_ROUTES + "`");
        db.execSQL("DROP TABLE IF EXISTS `" + TMP_BUSES + "`");
    }
}
