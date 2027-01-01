package com.titandev.runtime.data.export;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.titandev.runtime.data.local.entity.BusEntity;
import com.titandev.runtime.data.local.entity.RouteEntity;
import com.titandev.runtime.data.local.entity.StopEntity;
import com.titandev.runtime.data.local.entity.StopTimeLogEntity;
import com.titandev.runtime.data.local.entity.TripEntity;
import com.titandev.runtime.data.local.entity.TripTelemetrySampleEntity;
import com.titandev.runtime.data.local.model.StopTimeLogRow;
import com.titandev.runtime.domain.StopCoordinatePolicy;
import com.titandev.runtime.domain.StopTimeEditRules;
import com.titandev.runtime.domain.TripAnalytics;
import com.titandev.runtime.domain.TripArrivalStatus;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.time.temporal.ChronoField;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Pure-Java local journey export serializer for CSV, JSON, plain text and ZIP.
 *
 * <p>Exports contain the journey summary (timing, arrival result derived from the shared domain
 * rule, duration, speed and analyzer counters), per-stop timing logs and stored telemetry samples.
 * Missing values are written as null/Unavailable and are never invented.</p>
 */
public final class TripExportFormatter {

    private static final Gson GSON = new GsonBuilder()
            .setPrettyPrinting()
            .serializeNulls()
            .disableHtmlEscaping()
            .create();

    private static final DateTimeFormatter FILE_TIMESTAMP =
            new DateTimeFormatterBuilder()
                    .appendPattern("yyyyMMdd-HHmmss")
                    .toFormatter(Locale.US);

    private TripExportFormatter() {
    }

    @NonNull
    public static String buildFileName(
            @NonNull TripEntity trip,
            @NonNull TripExportFormat format,
            long nowMillis) {
        long safeNow = nowMillis > 0L ? nowMillis : System.currentTimeMillis();
        String stamp = FILE_TIMESTAMP.format(
                Instant.ofEpochMilli(safeNow).atZone(ZoneId.systemDefault()));
        return "runtime-journey-" + trip.tripId + "-" + stamp + "." + format.extension;
    }

    @NonNull
    public static byte[] buildBytes(
            @NonNull TripExportFormat format,
            @NonNull TripEntity trip,
            @Nullable RouteEntity route,
            @Nullable BusEntity bus,
            @Nullable StopEntity origin,
            @Nullable StopEntity destination,
            @Nullable List<StopTimeLogRow> logs,
            @Nullable List<TripTelemetrySampleEntity> samples) {
        return buildBytes(format, trip, route, bus, origin, destination, null, logs, samples);
    }

    @NonNull
    public static byte[] buildBytes(
            @NonNull TripExportFormat format,
            @NonNull TripEntity trip,
            @Nullable RouteEntity route,
            @Nullable BusEntity bus,
            @Nullable StopEntity origin,
            @Nullable StopEntity destination,
            @Nullable StopEntity alighting,
            @Nullable List<StopTimeLogRow> logs,
            @Nullable List<TripTelemetrySampleEntity> samples) {
        switch (format) {
            case CSV:
                return buildCsv(trip, route, bus, origin, destination, alighting, logs, samples)
                        .getBytes(StandardCharsets.UTF_8);
            case JSON:
                return buildJson(trip, route, bus, origin, destination, alighting, logs, samples)
                        .getBytes(StandardCharsets.UTF_8);
            case TEXT:
                return buildText(trip, route, bus, origin, destination, alighting, logs, samples)
                        .getBytes(StandardCharsets.UTF_8);
            case ZIP:
            default:
                return buildZip(trip, route, bus, origin, destination, alighting, logs, samples);
        }
    }

    @NonNull
    public static String buildJson(
            @NonNull TripEntity trip,
            @Nullable RouteEntity route,
            @Nullable BusEntity bus,
            @Nullable StopEntity origin,
            @Nullable StopEntity destination,
            @Nullable List<StopTimeLogRow> logs,
            @Nullable List<TripTelemetrySampleEntity> samples) {
        return buildJson(trip, route, bus, origin, destination, null, logs, samples);
    }

    @NonNull
    public static String buildJson(
            @NonNull TripEntity trip,
            @Nullable RouteEntity route,
            @Nullable BusEntity bus,
            @Nullable StopEntity origin,
            @Nullable StopEntity destination,
            @Nullable StopEntity alighting,
            @Nullable List<StopTimeLogRow> logs,
            @Nullable List<TripTelemetrySampleEntity> samples) {
        TripAnalytics analytics = TripAnalytics.from(trip, extractLogs(logs));
        JsonObject root = new JsonObject();
        root.addProperty("formatVersion", 1);
        root.addProperty("exportedAtMillis", System.currentTimeMillis());
        root.add("trip", buildSummaryJson(trip, route, bus, origin, destination, alighting,
                analytics));

        JsonArray stopArray = new JsonArray();
        if (logs != null) {
            for (StopTimeLogRow row : logs) {
                if (row == null || row.log == null) {
                    continue;
                }
                stopArray.add(buildStopJson(row));
            }
        }
        root.add("stopTimings", stopArray);

        JsonArray telemetryArray = new JsonArray();
        if (samples != null) {
            for (TripTelemetrySampleEntity sample : samples) {
                if (sample == null) {
                    continue;
                }
                telemetryArray.add(buildTelemetryJson(sample));
            }
        }
        root.add("telemetry", telemetryArray);
        return GSON.toJson(root);
    }

    @NonNull
    public static String buildCsv(
            @NonNull TripEntity trip,
            @Nullable RouteEntity route,
            @Nullable BusEntity bus,
            @Nullable StopEntity origin,
            @Nullable StopEntity destination,
            @Nullable List<StopTimeLogRow> logs,
            @Nullable List<TripTelemetrySampleEntity> samples) {
        return buildCsv(trip, route, bus, origin, destination, null, logs, samples);
    }

    @NonNull
    public static String buildCsv(
            @NonNull TripEntity trip,
            @Nullable RouteEntity route,
            @Nullable BusEntity bus,
            @Nullable StopEntity origin,
            @Nullable StopEntity destination,
            @Nullable StopEntity alighting,
            @Nullable List<StopTimeLogRow> logs,
            @Nullable List<TripTelemetrySampleEntity> samples) {
        StringBuilder out = new StringBuilder();
        out.append(buildSummaryCsv(trip, route, bus, origin, destination, alighting, logs));
        out.append('\n');
        out.append(buildStopTimingsCsv(logs));
        out.append('\n');
        out.append(buildTelemetryCsv(samples));
        return out.toString();
    }

    @NonNull
    public static String buildText(
            @NonNull TripEntity trip,
            @Nullable RouteEntity route,
            @Nullable BusEntity bus,
            @Nullable StopEntity origin,
            @Nullable StopEntity destination,
            @Nullable List<StopTimeLogRow> logs,
            @Nullable List<TripTelemetrySampleEntity> samples) {
        return buildText(trip, route, bus, origin, destination, null, logs, samples);
    }

    @NonNull
    public static String buildText(
            @NonNull TripEntity trip,
            @Nullable RouteEntity route,
            @Nullable BusEntity bus,
            @Nullable StopEntity origin,
            @Nullable StopEntity destination,
            @Nullable StopEntity alighting,
            @Nullable List<StopTimeLogRow> logs,
            @Nullable List<TripTelemetrySampleEntity> samples) {
        TripAnalytics analytics = TripAnalytics.from(trip, extractLogs(logs));
        boolean partial = trip.isPartialJourney();
        StringBuilder out = new StringBuilder();
        out.append("RunTime journey summary\n");
        out.append("Trip ID: ").append(trip.tripId).append('\n');
        out.append("Route: ").append(safeText(route != null ? route.routeName : null,
                trip.routeId)).append('\n');
        out.append("Operator / service class: ").append(enumName(trip.operator))
                .append(" / ").append(enumName(trip.serviceClass)).append('\n');
        out.append("Bus: ").append(bus != null && bus.displayName != null
                && !bus.displayName.trim().isEmpty()
                ? bus.displayName.trim() : "Unavailable").append('\n');
        out.append("From: ").append(stopText(origin, trip.startStopId)).append('\n');
        if (partial) {
            out.append("Planned destination: ")
                    .append(stopText(destination, trip.endStopId)).append('\n');
            out.append("Ended at: ")
                    .append(stopText(alighting, alightingFallbackId(trip))).append('\n');
        } else {
            out.append("To: ").append(stopText(destination, trip.endStopId)).append('\n');
        }
        out.append("Journey status: ").append(enumName(trip.journeyStatus)).append('\n');
        out.append("Journey outcome: ").append(enumName(trip.getEffectiveOutcome())).append('\n');
        out.append("Partial journey: ").append(partial ? "yes" : "no").append('\n');
        out.append("Manual entry: ").append(trip.isManualEntry ? "yes" : "no").append('\n');
        out.append("Synthetic debug data: ").append(trip.isSyntheticDebugData ? "yes" : "no")
                .append('\n');
        out.append("Start: ").append(formatIsoOrUnavailable(analytics.startMillis)).append('\n');
        out.append("Actual alighting: ").append(partial
                ? formatIsoOrUnavailable(trip.actualAlightingMillis != null
                        ? trip.actualAlightingMillis : 0L)
                : "Unavailable").append('\n');
        out.append("Actual arrival: ").append(formatIsoOrUnavailable(
                actualArrivalMillis(trip, analytics))).append('\n');
        out.append("Actual completion: ").append(formatIsoOrUnavailable(
                trip.actualCompletionMillis != null ? trip.actualCompletionMillis : 0L))
                .append('\n');
        out.append("Expected arrival: ").append(formatIsoOrUnavailable(
                trip.initialExpectedArrivalMillis != null ? trip.initialExpectedArrivalMillis : 0L))
                .append('\n');
        out.append("Actual duration: ").append(durationOrUnavailable(analytics.actualDurationSec))
                .append('\n');
        out.append("Expected duration: ").append(durationOrUnavailable(analytics.expectedDurationSec))
                .append('\n');
        out.append("Arrival result: ").append(analytics.arrival.label()).append('\n');
        out.append("Signed arrival deviation (min): ")
                .append(analytics.arrival.signedDeviationMinutesOrNull() == null
                        ? "Unavailable"
                        : String.valueOf(analytics.arrival.signedDeviationMinutesOrNull()))
                .append('\n');
        out.append("Moving time (s): ").append(analytics.movingSec).append('\n');
        out.append("Stop dwell time (s): ").append(analytics.dwellSec).append('\n');
        out.append("Confirmed traffic delay (s): ").append(analytics.confirmedTrafficDelaySec)
                .append('\n');
        out.append("Unexpected halt (s): ").append(analytics.unexpectedHaltSec).append('\n');
        out.append("Slow congestion estimate (s): ").append(analytics.slowCongestionSec)
                .append('\n');
        out.append("Estimated segment delay (s): ")
                .append(analytics.estimatedDelaySec == null
                        ? "Unavailable" : String.valueOf(analytics.estimatedDelaySec))
                .append('\n');
        out.append("Average speed (km/h): ").append(formatDecimal(trip.avgSpeedKmh)).append('\n');
        out.append("Top speed (km/h): ").append(formatDecimal(trip.topSpeedKmh)).append('\n');
        out.append("Map baseline duration (s): ").append(trip.mapBaselineDurationSec).append('\n');

        out.append("\nStop timings\n");
        List<StopTimeLogRow> safeLogs = logs != null ? logs : new ArrayList<StopTimeLogRow>();
        if (safeLogs.isEmpty()) {
            out.append("No stop time logs recorded.\n");
        } else {
            for (StopTimeLogRow row : safeLogs) {
                if (row == null || row.log == null) {
                    continue;
                }
                StopTimeLogEntity log = row.log;
                out.append("- ").append(stopText(row, log.stopId))
                        .append(" [").append(enumName(log.haltReason)).append("]")
                        .append(" reach=").append(formatIsoOrUnavailable(log.actualReachMillis))
                        .append(" leave=").append(formatIsoOrUnavailable(log.actualLeaveMillis))
                        .append(" dwellSec=").append(log.dwellSec)
                        .append(" source=").append(safeText(log.timingSource, "UNKNOWN"))
                        .append(" manual=").append(log.isManuallyEdited ? "yes" : "no")
                        .append(" inferred=").append(log.isPassageInferred ? "yes" : "no");
                if (StopTimeEditRules.hasLogLocationCorrection(log)) {
                    out.append(" correctedLocation=")
                            .append(formatDecimal(log.correctedLatitude))
                            .append(',')
                            .append(formatDecimal(log.correctedLongitude));
                }
                out.append('\n');
            }
        }

        out.append("\nTelemetry samples\n");
        List<TripTelemetrySampleEntity> safeSamples =
                samples != null ? samples : new ArrayList<TripTelemetrySampleEntity>();
        if (safeSamples.isEmpty()) {
            out.append("No telemetry samples recorded.\n");
        } else {
            for (TripTelemetrySampleEntity sample : safeSamples) {
                if (sample == null) {
                    continue;
                }
                out.append("- ").append(formatIsoOrUnavailable(sample.timestampMillis))
                        .append(" speed=").append(formatDecimal(sample.speedKmh)).append(" km/h")
                        .append(" progress=").append(formatDecimal(sample.routeProgressFraction))
                        .append(" distanceKm=").append(formatDecimal(sample.distanceAlongRouteKm))
                        .append(" accuracyM=").append(sample.locationAccuracyMeters == null
                                ? "Unavailable"
                                : formatDecimal(sample.locationAccuracyMeters))
                        .append(" nearestStop=").append(safeText(sample.nearestStopId, "Unavailable"))
                        .append('\n');
            }
        }
        return out.toString();
    }

    @NonNull
    public static byte[] buildZip(
            @NonNull TripEntity trip,
            @Nullable RouteEntity route,
            @Nullable BusEntity bus,
            @Nullable StopEntity origin,
            @Nullable StopEntity destination,
            @Nullable List<StopTimeLogRow> logs,
            @Nullable List<TripTelemetrySampleEntity> samples) {
        return buildZip(trip, route, bus, origin, destination, null, logs, samples);
    }

    @NonNull
    public static byte[] buildZip(
            @NonNull TripEntity trip,
            @Nullable RouteEntity route,
            @Nullable BusEntity bus,
            @Nullable StopEntity origin,
            @Nullable StopEntity destination,
            @Nullable StopEntity alighting,
            @Nullable List<StopTimeLogRow> logs,
            @Nullable List<TripTelemetrySampleEntity> samples) {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(bytes, StandardCharsets.UTF_8)) {
            writeEntry(zip, "summary.json",
                    buildJson(trip, route, bus, origin, destination, alighting, logs, samples));
            writeEntry(zip, "summary.txt",
                    buildText(trip, route, bus, origin, destination, alighting, logs, samples));
            writeEntry(zip, "stop-timings.csv", buildStopTimingsCsv(logs));
            writeEntry(zip, "telemetry.csv", buildTelemetryCsv(samples));
        } catch (IOException e) {
            // ByteArrayOutputStream does not perform real I/O; return whatever was written.
            return bytes.toByteArray();
        }
        return bytes.toByteArray();
    }

    private static void writeEntry(
            @NonNull ZipOutputStream zip,
            @NonNull String name,
            @NonNull String content) throws IOException {
        zip.putNextEntry(new ZipEntry(name));
        zip.write(content.getBytes(StandardCharsets.UTF_8));
        zip.closeEntry();
    }

    @NonNull
    private static JsonObject buildSummaryJson(
            @NonNull TripEntity trip,
            @Nullable RouteEntity route,
            @Nullable BusEntity bus,
            @Nullable StopEntity origin,
            @Nullable StopEntity destination,
            @Nullable StopEntity alighting,
            @NonNull TripAnalytics analytics) {
        boolean partial = trip.isPartialJourney();
        JsonObject json = new JsonObject();
        json.addProperty("tripId", trip.tripId);
        json.addProperty("routeId", trip.routeId);
        addNullableString(json, "routeName", route != null ? route.routeName : null);
        json.addProperty("operator", enumName(trip.operator));
        json.addProperty("serviceClass", enumName(trip.serviceClass));
        if (trip.busId != null) {
            json.addProperty("busId", trip.busId);
        } else {
            json.add("busId", JsonNull.INSTANCE);
        }
        addNullableString(json, "busName", bus != null ? bus.displayName : null);
        json.add("origin", buildStopEndpointJson(origin, trip.startStopId));
        json.add("destination", buildStopEndpointJson(destination, trip.endStopId));
        if (partial) {
            JsonObject alightJson = buildStopEndpointJson(alighting, alightingFallbackId(trip));
            json.add("alightingStop", alightJson);
            json.add("actualEndpoint", alightJson.deepCopy());
        } else {
            json.add("alightingStop", JsonNull.INSTANCE);
            json.add("actualEndpoint", buildStopEndpointJson(destination, trip.endStopId));
        }
        json.addProperty("journeyStatus", enumName(trip.journeyStatus));
        json.addProperty("journeyOutcome", enumName(trip.getEffectiveOutcome()));
        json.addProperty("isPartialJourney", partial);
        json.addProperty("isManualEntry", trip.isManualEntry);
        json.addProperty("isSyntheticDebugData", trip.isSyntheticDebugData);

        addTimestamp(json, "requestedAtMillis", trip.requestedAtMillis);
        addTimestamp(json, "startMillis", analytics.startMillis);
        addNullableTimestamp(json, "actualAlightingMillis",
                partial ? trip.actualAlightingMillis : null);
        addTimestamp(json, "actualArrivalMillis", actualArrivalMillis(trip, analytics));
        addTimestamp(json, "actualCompletionMillis",
                trip.actualCompletionMillis != null ? trip.actualCompletionMillis : 0L);
        addTimestamp(json, "initialExpectedArrivalMillis",
                trip.initialExpectedArrivalMillis != null ? trip.initialExpectedArrivalMillis : 0L);
        addTimestamp(json, "initialBaselineArrivalMillis",
                trip.initialBaselineArrivalMillis != null ? trip.initialBaselineArrivalMillis : 0L);
        addTimestamp(json, "livePredictedArrivalMillis",
                trip.livePredictedArrivalMillis != null ? trip.livePredictedArrivalMillis : 0L);

        addNullableNumber(json, "actualDurationSec", analytics.actualDurationSec);
        addNullableNumber(json, "expectedDurationSec", analytics.expectedDurationSec);
        json.addProperty("arrivalStatus", analytics.arrival.kind.name());
        json.addProperty("arrivalStatusLabel", analytics.arrival.label());
        Integer signedDeviation = analytics.arrival.signedDeviationMinutesOrNull();
        if (signedDeviation != null) {
            json.addProperty("arrivalDeviationMinutes", signedDeviation);
        } else {
            json.add("arrivalDeviationMinutes", JsonNull.INSTANCE);
        }
        json.addProperty("movingSec", analytics.movingSec);
        json.addProperty("stopDwellSec", analytics.dwellSec);
        json.addProperty("confirmedTrafficDelaySec", analytics.confirmedTrafficDelaySec);
        json.addProperty("unexpectedHaltSec", analytics.unexpectedHaltSec);
        json.addProperty("slowCongestionEstimateSec", analytics.slowCongestionSec);
        addNullableNumber(json, "estimatedSegmentDelaySec", analytics.estimatedDelaySec);
        json.addProperty("avgSpeedKmh", finiteOrZero(trip.avgSpeedKmh));
        json.addProperty("topSpeedKmh", finiteOrZero(trip.topSpeedKmh));
        json.addProperty("mapBaselineDurationSec", trip.mapBaselineDurationSec);
        return json;
    }

    private static JsonObject buildStopEndpointJson(
            @Nullable StopEntity stop,
            @NonNull String fallbackStopId) {
        JsonObject json = new JsonObject();
        json.addProperty("stopId", fallbackStopId);
        if (stop != null) {
            addNullableString(json, "name", stop.stopName);
            addNullableString(json, "code", stop.stopCode);
            addNullableString(json, "type", enumName(stop.stopType));
            StopCoordinatePolicy.Quality quality = StopCoordinatePolicy.classify(
                    stop.hasCoordinates,
                    stop.latitude,
                    stop.longitude,
                    stop.coordinateStatus);
            String normalizedStatus = StopCoordinatePolicy.normalizeStatus(
                    stop.hasCoordinates,
                    stop.latitude,
                    stop.longitude,
                    stop.coordinateStatus);
            boolean hasPin = StopCoordinatePolicy.hasPin(
                    stop.hasCoordinates,
                    stop.latitude,
                    stop.longitude,
                    stop.coordinateStatus);
            boolean usableAnchor = StopCoordinatePolicy.isUsableAnchor(
                    stop.hasCoordinates,
                    stop.latitude,
                    stop.longitude,
                    stop.coordinateStatus);
            json.addProperty("hasCoordinates", hasPin);
            addNullableString(json, "coordinateStatus", normalizedStatus);
            json.addProperty("coordinateQuality",
                    quality.name().toLowerCase(Locale.ROOT));
            json.addProperty("coordinatesUsable", usableAnchor);
            if (usableAnchor) {
                json.addProperty("latitude", finiteOrZero(stop.latitude));
                json.addProperty("longitude", finiteOrZero(stop.longitude));
            } else {
                json.add("latitude", JsonNull.INSTANCE);
                json.add("longitude", JsonNull.INSTANCE);
            }
        } else {
            json.add("name", JsonNull.INSTANCE);
            json.add("code", JsonNull.INSTANCE);
            json.add("type", JsonNull.INSTANCE);
            json.addProperty("hasCoordinates", false);
            json.add("coordinateStatus", JsonNull.INSTANCE);
            json.addProperty("coordinateQuality", "unresolved");
            json.addProperty("coordinatesUsable", false);
            json.add("latitude", JsonNull.INSTANCE);
            json.add("longitude", JsonNull.INSTANCE);
        }
        return json;
    }

    @NonNull
    private static JsonObject buildStopJson(@NonNull StopTimeLogRow row) {
        StopTimeLogEntity log = row.log;
        JsonObject json = new JsonObject();
        json.addProperty("logId", log.logId);
        json.addProperty("tripId", log.tripId);
        json.addProperty("stopId", log.stopId);
        addNullableString(json, "stopName", safeText(row.stopName, log.stopNameSnapshot));
        addNullableString(json, "stopCode",
                row.stopCode != null ? row.stopCode : log.stopCodeSnapshot);
        addNullableString(json, "stopType", row.stopType != null
                ? enumName(row.stopType) : log.stopTypeSnapshot);
        addTimestamp(json, "predictedReachMillis", log.predictedReachMillis);
        addTimestamp(json, "predictedLeaveMillis", log.predictedLeaveMillis);
        addNullableTimestamp(json, "initialBaselineReachMillis", log.initialBaselineReachMillis);
        addNullableTimestamp(json, "livePredictedReachMillis", log.livePredictedReachMillis);
        addNullableTimestamp(json, "livePredictedLeaveMillis", log.livePredictedLeaveMillis);
        addTimestamp(json, "actualReachMillis", log.actualReachMillis);
        addTimestamp(json, "actualLeaveMillis", log.actualLeaveMillis);
        json.addProperty("dwellSec", log.dwellSec);
        json.addProperty("segmentMovingSec", log.segmentMovingSec);
        json.addProperty("segmentTrafficDelaySec", log.segmentTrafficDelaySec);
        json.addProperty("segmentDelayEstimateSec", log.segmentDelayEstimateSec);
        json.addProperty("segmentUnexpectedHaltSec", log.segmentUnexpectedHaltSec);
        json.addProperty("haltReason", enumName(log.haltReason));
        addNullableString(json, "observedCellId", log.observedCellId);
        json.addProperty("isManuallyEdited", log.isManuallyEdited);
        json.addProperty("isPassageInferred", log.isPassageInferred);
        addNullableString(json, "timingSource", log.timingSource);
        // Journey-scoped location correction only; never the shared global stop coordinate.
        if (StopTimeEditRules.hasLogLocationCorrection(log)) {
            json.addProperty("correctedLatitude", log.correctedLatitude);
            json.addProperty("correctedLongitude", log.correctedLongitude);
        } else {
            json.add("correctedLatitude", JsonNull.INSTANCE);
            json.add("correctedLongitude", JsonNull.INSTANCE);
        }
        return json;
    }

    @NonNull
    private static JsonObject buildTelemetryJson(@NonNull TripTelemetrySampleEntity sample) {
        JsonObject json = new JsonObject();
        json.addProperty("sampleId", sample.sampleId);
        json.addProperty("tripId", sample.tripId);
        addTimestamp(json, "timestampMillis", sample.timestampMillis);
        json.addProperty("distanceAlongRouteKm", finiteOrZero(sample.distanceAlongRouteKm));
        json.addProperty("routeProgressFraction", finiteOrZero(sample.routeProgressFraction));
        json.addProperty("speedKmh", finiteOrZero(sample.speedKmh));
        if (sample.locationAccuracyMeters != null && Double.isFinite(sample.locationAccuracyMeters)) {
            json.addProperty("locationAccuracyMeters", sample.locationAccuracyMeters);
        } else {
            json.add("locationAccuracyMeters", JsonNull.INSTANCE);
        }
        if (sample.bearingDegrees != null && Double.isFinite(sample.bearingDegrees)) {
            json.addProperty("bearingDegrees", sample.bearingDegrees);
        } else {
            json.add("bearingDegrees", JsonNull.INSTANCE);
        }
        addNullableString(json, "nearestStopId", sample.nearestStopId);
        json.addProperty("routeSegmentIndex", sample.routeSegmentIndex);
        return json;
    }

    @NonNull
    private static String buildSummaryCsv(
            @NonNull TripEntity trip,
            @Nullable RouteEntity route,
            @Nullable BusEntity bus,
            @Nullable StopEntity origin,
            @Nullable StopEntity destination,
            @Nullable StopEntity alighting,
            @Nullable List<StopTimeLogRow> logs) {
        TripAnalytics analytics = TripAnalytics.from(trip, extractLogs(logs));
        boolean partial = trip.isPartialJourney();
        StringBuilder out = new StringBuilder();
        out.append(csvRow("field", "value")).append('\n');
        appendCsvSummaryValue(out, "tripId", String.valueOf(trip.tripId));
        appendCsvSummaryValue(out, "routeId", trip.routeId);
        appendCsvSummaryValue(out, "routeName", route != null ? route.routeName : null);
        appendCsvSummaryValue(out, "operator", enumName(trip.operator));
        appendCsvSummaryValue(out, "serviceClass", enumName(trip.serviceClass));
        appendCsvSummaryValue(out, "busId", trip.busId != null ? String.valueOf(trip.busId) : null);
        appendCsvSummaryValue(out, "busName", bus != null ? bus.displayName : null);
        appendCsvSummaryValue(out, "originStopId", trip.startStopId);
        appendCsvSummaryValue(out, "originStopName", origin != null ? origin.stopName : null);
        appendCsvSummaryValue(out, "originStopCode", origin != null ? origin.stopCode : null);
        appendCsvSummaryValue(out, "destinationStopId", trip.endStopId);
        appendCsvSummaryValue(out, "destinationStopName", destination != null
                ? destination.stopName : null);
        appendCsvSummaryValue(out, "destinationStopCode", destination != null
                ? destination.stopCode : null);
        appendCsvSummaryValue(out, "journeyStatus", enumName(trip.journeyStatus));
        appendCsvSummaryValue(out, "journeyOutcome", enumName(trip.getEffectiveOutcome()));
        appendCsvSummaryValue(out, "isPartialJourney", String.valueOf(partial));
        appendCsvSummaryValue(out, "alightingStopId", trip.alightingStopId);
        appendCsvSummaryValue(out, "alightingStopName",
                alighting != null ? alighting.stopName : null);
        appendCsvSummaryValue(out, "alightingStopCode",
                alighting != null ? alighting.stopCode : null);
        appendCsvSummaryValue(out, "actualAlightingMillis",
                timestampValue(partial && trip.actualAlightingMillis != null
                        ? trip.actualAlightingMillis : 0L));
        appendCsvSummaryValue(out, "actualEndpointStopId",
                partial ? trip.alightingStopId : trip.endStopId);
        appendCsvSummaryValue(out, "actualEndpointStopName", partial
                ? (alighting != null ? alighting.stopName : null)
                : (destination != null ? destination.stopName : null));
        appendCsvSummaryValue(out, "actualEndpointStopCode", partial
                ? (alighting != null ? alighting.stopCode : null)
                : (destination != null ? destination.stopCode : null));
        appendCsvSummaryValue(out, "isManualEntry", String.valueOf(trip.isManualEntry));
        appendCsvSummaryValue(out, "isSyntheticDebugData",
                String.valueOf(trip.isSyntheticDebugData));
        appendCsvSummaryValue(out, "requestedAtMillis", String.valueOf(trip.requestedAtMillis));
        appendCsvSummaryValue(out, "startMillis", timestampValue(analytics.startMillis));
        appendCsvSummaryValue(out, "actualArrivalMillis",
                timestampValue(actualArrivalMillis(trip, analytics)));
        appendCsvSummaryValue(out, "actualCompletionMillis",
                timestampValue(trip.actualCompletionMillis != null
                        ? trip.actualCompletionMillis : 0L));
        appendCsvSummaryValue(out, "initialExpectedArrivalMillis",
                trip.initialExpectedArrivalMillis != null
                        ? String.valueOf(trip.initialExpectedArrivalMillis) : "");
        appendCsvSummaryValue(out, "actualDurationSec", analytics.actualDurationSec == null
                ? "" : String.valueOf(analytics.actualDurationSec));
        appendCsvSummaryValue(out, "expectedDurationSec", analytics.expectedDurationSec == null
                ? "" : String.valueOf(analytics.expectedDurationSec));
        appendCsvSummaryValue(out, "arrivalStatus", analytics.arrival.kind.name());
        appendCsvSummaryValue(out, "arrivalStatusLabel", analytics.arrival.label());
        Integer signedDeviation = analytics.arrival.signedDeviationMinutesOrNull();
        appendCsvSummaryValue(out, "arrivalDeviationMinutes",
                signedDeviation != null ? String.valueOf(signedDeviation) : "");
        appendCsvSummaryValue(out, "movingSec", String.valueOf(analytics.movingSec));
        appendCsvSummaryValue(out, "stopDwellSec", String.valueOf(analytics.dwellSec));
        appendCsvSummaryValue(out, "confirmedTrafficDelaySec",
                String.valueOf(analytics.confirmedTrafficDelaySec));
        appendCsvSummaryValue(out, "unexpectedHaltSec", String.valueOf(analytics.unexpectedHaltSec));
        appendCsvSummaryValue(out, "slowCongestionEstimateSec",
                String.valueOf(analytics.slowCongestionSec));
        appendCsvSummaryValue(out, "estimatedSegmentDelaySec",
                analytics.estimatedDelaySec == null
                        ? "" : String.valueOf(analytics.estimatedDelaySec));
        appendCsvSummaryValue(out, "avgSpeedKmh", formatDecimal(trip.avgSpeedKmh));
        appendCsvSummaryValue(out, "topSpeedKmh", formatDecimal(trip.topSpeedKmh));
        appendCsvSummaryValue(out, "mapBaselineDurationSec",
                String.valueOf(trip.mapBaselineDurationSec));
        // Remove trailing newline for clean section chaining.
        if (out.length() > 0 && out.charAt(out.length() - 1) == '\n') {
            out.setLength(out.length() - 1);
        }
        return out.toString();
    }

    private static void appendCsvSummaryValue(
            @NonNull StringBuilder out,
            @NonNull String field,
            @Nullable String value) {
        out.append(csvRow(field, value != null ? value : "")).append('\n');
    }

    @NonNull
    private static String buildStopTimingsCsv(@Nullable List<StopTimeLogRow> logs) {
        StringBuilder out = new StringBuilder();
        out.append(csvRow(
                "logId", "tripId", "stopId", "stopName", "stopCode", "stopType",
                "predictedReachMillis", "predictedLeaveMillis", "initialBaselineReachMillis",
                "livePredictedReachMillis", "livePredictedLeaveMillis", "actualReachMillis",
                "actualLeaveMillis", "dwellSec", "segmentMovingSec", "segmentTrafficDelaySec",
                "segmentDelayEstimateSec", "segmentUnexpectedHaltSec", "haltReason",
                "isManuallyEdited", "isPassageInferred", "timingSource",
                "correctedLatitude", "correctedLongitude")).append('\n');
        if (logs == null) {
            return trimTrailingNewline(out);
        }
        for (StopTimeLogRow row : logs) {
            if (row == null || row.log == null) {
                continue;
            }
            StopTimeLogEntity log = row.log;
            out.append(csvRow(
                    String.valueOf(log.logId),
                    String.valueOf(log.tripId),
                    log.stopId,
                    safeText(row.stopName, log.stopNameSnapshot),
                    row.stopCode != null ? row.stopCode : log.stopCodeSnapshot,
                    row.stopType != null ? enumName(row.stopType) : log.stopTypeSnapshot,
                    String.valueOf(log.predictedReachMillis),
                    String.valueOf(log.predictedLeaveMillis),
                    nullableLongString(log.initialBaselineReachMillis),
                    nullableLongString(log.livePredictedReachMillis),
                    nullableLongString(log.livePredictedLeaveMillis),
                    String.valueOf(log.actualReachMillis),
                    String.valueOf(log.actualLeaveMillis),
                    String.valueOf(log.dwellSec),
                    String.valueOf(log.segmentMovingSec),
                    String.valueOf(log.segmentTrafficDelaySec),
                    String.valueOf(log.segmentDelayEstimateSec),
                    String.valueOf(log.segmentUnexpectedHaltSec),
                    enumName(log.haltReason),
                    String.valueOf(log.isManuallyEdited),
                    String.valueOf(log.isPassageInferred),
                    safeText(log.timingSource, ""),
                    StopTimeEditRules.hasLogLocationCorrection(log)
                            ? formatDecimal(log.correctedLatitude) : "",
                    StopTimeEditRules.hasLogLocationCorrection(log)
                            ? formatDecimal(log.correctedLongitude) : "")).append('\n');
        }
        return trimTrailingNewline(out);
    }

    @NonNull
    private static String buildTelemetryCsv(@Nullable List<TripTelemetrySampleEntity> samples) {
        StringBuilder out = new StringBuilder();
        out.append(csvRow(
                "sampleId", "tripId", "timestampMillis", "distanceAlongRouteKm",
                "routeProgressFraction", "speedKmh", "locationAccuracyMeters", "bearingDegrees",
                "nearestStopId", "routeSegmentIndex")).append('\n');
        if (samples == null) {
            return trimTrailingNewline(out);
        }
        for (TripTelemetrySampleEntity sample : samples) {
            if (sample == null) {
                continue;
            }
            out.append(csvRow(
                    String.valueOf(sample.sampleId),
                    String.valueOf(sample.tripId),
                    String.valueOf(sample.timestampMillis),
                    formatDecimal(sample.distanceAlongRouteKm),
                    formatDecimal(sample.routeProgressFraction),
                    formatDecimal(sample.speedKmh),
                    sample.locationAccuracyMeters == null
                            ? "" : formatDecimal(sample.locationAccuracyMeters),
                    sample.bearingDegrees == null ? "" : formatDecimal(sample.bearingDegrees),
                    safeText(sample.nearestStopId, ""),
                    String.valueOf(sample.routeSegmentIndex))).append('\n');
        }
        return trimTrailingNewline(out);
    }

    @NonNull
    private static String trimTrailingNewline(@NonNull StringBuilder builder) {
        if (builder.length() > 0 && builder.charAt(builder.length() - 1) == '\n') {
            builder.setLength(builder.length() - 1);
        }
        return builder.toString();
    }

    @NonNull
    private static String csvRow(@Nullable String... values) {
        StringBuilder line = new StringBuilder();
        for (int i = 0; i < values.length; i++) {
            if (i > 0) {
                line.append(',');
            }
            line.append(csvEscape(values[i]));
        }
        return line.toString();
    }

    @NonNull
    private static String csvEscape(@Nullable String value) {
        String safe = value != null ? value : "";
        boolean needsQuotes = safe.indexOf(',') >= 0
                || safe.indexOf('"') >= 0
                || safe.indexOf('\n') >= 0
                || safe.indexOf('\r') >= 0;
        if (!needsQuotes) {
            return safe;
        }
        return "\"" + safe.replace("\"", "\"\"") + "\"";
    }

    @NonNull
    private static List<StopTimeLogEntity> extractLogs(@Nullable List<StopTimeLogRow> logs) {
        List<StopTimeLogEntity> result = new ArrayList<>();
        if (logs != null) {
            for (StopTimeLogRow row : logs) {
                if (row != null && row.log != null) {
                    result.add(row.log);
                }
            }
        }
        return result;
    }

    private static void addTimestamp(
            @NonNull JsonObject json,
            @NonNull String key,
            long millis) {
        if (millis > 0L) {
            json.addProperty(key, millis);
            json.addProperty(key.replace("Millis", "Iso"), formatIsoOrNull(millis));
        } else {
            json.add(key, JsonNull.INSTANCE);
            addNullableString(json, key.replace("Millis", "Iso"), null);
        }
    }

    private static void addNullableTimestamp(
            @NonNull JsonObject json,
            @NonNull String key,
            @Nullable Long millis) {
        if (millis != null && millis > 0L) {
            addTimestamp(json, key, millis);
        } else {
            json.add(key, JsonNull.INSTANCE);
            addNullableString(json, key.replace("Millis", "Iso"), null);
        }
    }

    private static void addNullableString(
            @NonNull JsonObject json,
            @NonNull String key,
            @Nullable String value) {
        if (value == null) {
            json.add(key, JsonNull.INSTANCE);
        } else {
            json.addProperty(key, value);
        }
    }

    private static void addNullableNumber(
            @NonNull JsonObject json,
            @NonNull String key,
            @Nullable Number value) {
        if (value == null) {
            json.add(key, JsonNull.INSTANCE);
        } else {
            json.addProperty(key, value);
        }
    }

    @Nullable
    private static String formatIsoOrNull(long millis) {
        if (millis <= 0L) {
            return null;
        }
        ZonedDateTime zoned = Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault());
        return DateTimeFormatter.ISO_OFFSET_DATE_TIME.format(zoned);
    }

    @NonNull
    private static String formatIsoOrUnavailable(long millis) {
        String iso = formatIsoOrNull(millis);
        return iso != null ? iso : "Unavailable";
    }

    @NonNull
    private static String stopText(@Nullable StopEntity stop, @NonNull String fallbackStopId) {
        if (stop == null) {
            return fallbackStopId;
        }
        String name = stop.stopName != null ? stop.stopName.trim() : "";
        String code = stop.stopCode != null ? stop.stopCode.trim() : "";
        if (!code.isEmpty()) {
            return name.isEmpty() ? code : name + " (" + code + ")";
        }
        return name.isEmpty() ? fallbackStopId : name;
    }

    @NonNull
    private static String stopText(@NonNull StopTimeLogRow row, @NonNull String fallbackStopId) {
        String name = row.stopName != null && !row.stopName.trim().isEmpty()
                ? row.stopName.trim()
                : (row.log.stopNameSnapshot != null && !row.log.stopNameSnapshot.trim().isEmpty()
                        ? row.log.stopNameSnapshot.trim() : fallbackStopId);
        String code = row.stopCode != null && !row.stopCode.trim().isEmpty()
                ? row.stopCode.trim()
                : row.log.stopCodeSnapshot;
        if (code != null && !code.trim().isEmpty()) {
            return name + " (" + code.trim() + ")";
        }
        return name;
    }

    @NonNull
    private static String durationOrUnavailable(@Nullable Long seconds) {
        if (seconds == null) {
            return "Unavailable";
        }
        long safe = Math.max(0L, seconds);
        long hours = safe / 3600L;
        long minutes = (safe % 3600L) / 60L;
        long secs = safe % 60L;
        if (hours > 0L) {
            return hours + "h " + minutes + "m";
        }
        if (minutes > 0L) {
            return minutes + "m " + secs + "s";
        }
        return secs + "s";
    }

    @NonNull
    private static String formatDecimal(double value) {
        if (!Double.isFinite(value)) {
            return "Unavailable";
        }
        return String.format(Locale.US, "%.2f", value);
    }

    private static double finiteOrZero(double value) {
        return Double.isFinite(value) ? value : 0.0;
    }

    @NonNull
    private static String enumName(@Nullable Enum<?> value) {
        return value != null ? value.name() : "";
    }

    @NonNull
    private static String safeText(@Nullable String primary, @Nullable String fallback) {
        if (primary != null && !primary.trim().isEmpty()) {
            return primary.trim();
        }
        if (fallback != null && !fallback.trim().isEmpty()) {
            return fallback.trim();
        }
        return "";
    }

    @NonNull
    private static String alightingFallbackId(@NonNull TripEntity trip) {
        if (trip.alightingStopId != null && !trip.alightingStopId.trim().isEmpty()) {
            return trip.alightingStopId.trim();
        }
        return "Unavailable";
    }

    private static long actualArrivalMillis(
            @NonNull TripEntity trip,
            @NonNull TripAnalytics analytics) {
        if (trip.isPartialJourney()) {
            return 0L;
        }
        if (trip.actualArrivalMillis != null && trip.actualArrivalMillis > 0L) {
            return trip.actualArrivalMillis;
        }
        return analytics.endMillis;
    }

    @NonNull
    private static String timestampValue(long millis) {
        return millis > 0L ? String.valueOf(millis) : "";
    }

    @NonNull
    private static String nullableLongString(@Nullable Long value) {
        return value != null ? String.valueOf(value) : "";
    }
}
