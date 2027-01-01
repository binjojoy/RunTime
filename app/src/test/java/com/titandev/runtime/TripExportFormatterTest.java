package com.titandev.runtime;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.titandev.runtime.data.export.TripExportFormat;
import com.titandev.runtime.data.export.TripExportFormatter;
import com.titandev.runtime.data.local.entity.BusEntity;
import com.titandev.runtime.data.local.entity.RouteEntity;
import com.titandev.runtime.data.local.entity.StopEntity;
import com.titandev.runtime.data.local.entity.StopTimeLogEntity;
import com.titandev.runtime.data.local.entity.TripEntity;
import com.titandev.runtime.data.local.entity.TripTelemetrySampleEntity;
import com.titandev.runtime.data.local.model.StopTimeLogRow;
import com.titandev.runtime.domain.EtaEstimateSource;
import com.titandev.runtime.domain.HaltReason;
import com.titandev.runtime.domain.JourneyOutcome;
import com.titandev.runtime.domain.JourneyStatus;
import com.titandev.runtime.domain.Operator;
import com.titandev.runtime.domain.ServiceClass;
import com.titandev.runtime.domain.StopTimeEditRules;
import com.titandev.runtime.domain.StopType;

import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

public class TripExportFormatterTest {

    private static final long START = 1_700_000_000_000L;
    private static final long EXPECTED_ARRIVAL = START + 600_000L;
    // Manual destination correction: actual reach is on time; completion (leave) is later.
    private static final long ACTUAL_ARRIVAL = EXPECTED_ARRIVAL + 30_000L;
    private static final long COMPLETION = EXPECTED_ARRIVAL + 75_000L;

    private static TripEntity buildTrip() {
        TripEntity trip = new TripEntity(
                "route_1",
                null,
                Operator.KSRTC,
                ServiceClass.ORD,
                "stop_origin",
                "stop_dest",
                "stop_origin",
                null,
                JourneyStatus.COMPLETED,
                START,
                null,
                null,
                null,
                null,
                COMPLETION,
                null,
                EXPECTED_ARRIVAL,
                null,
                ACTUAL_ARRIVAL,
                0,
                EtaEstimateSource.SERVICE_CLASS_BASELINE,
                0.8,
                2,
                500L,
                30L,
                10L,
                30.5,
                45.0,
                1_800L,
                false,
                false);
        trip.tripId = 77L;
        return trip;
    }

    private static TripEntity buildPartialTrip() {
        TripEntity trip = buildTrip();
        trip.actualArrivalMillis = null;
        trip.actualCompletionMillis = START + 300_000L;
        trip.journeyOutcome = JourneyOutcome.ALIGHTED_EARLY;
        trip.alightingStopId = "stop_mid";
        trip.actualAlightingMillis = START + 300_000L;
        return trip;
    }

    private static RouteEntity buildRoute() {
        return new RouteEntity(
                "route_1",
                "Route, \"A\"",
                "stop_origin",
                "stop_dest",
                12.0,
                1_800L,
                null,
                "OSM",
                1_700_000_000_000L);
    }

    private static BusEntity buildBus() {
        return new BusEntity(
                "KSRTC Fast", "KL01AB1234", Operator.KSRTC, ServiceClass.ORD, 420, null);
    }

    private static StopEntity buildStop(String id, String name, String code, StopType type) {
        return new StopEntity(
                id, name, code, type, false, 10.0, 76.0, 30, null, "seed",
                true, "mapped_bus_stop");
    }

    private static StopTimeLogRow buildLogRow() {
        StopTimeLogEntity log = new StopTimeLogEntity(
                77L,
                "stop_dest",
                EXPECTED_ARRIVAL,
                EXPECTED_ARRIVAL + 30_000L,
                null,
                null,
                null,
                ACTUAL_ARRIVAL,
                COMPLETION,
                450L,
                0L,
                20L,
                0L,
                45L,
                HaltReason.NONE,
                null,
                true,
                false,
                "MANUAL",
                "Destination \"Stand\"",
                "DST",
                StopType.STAND.name());
        log.logId = 91L;
        StopTimeLogRow row = new StopTimeLogRow();
        row.log = log;
        row.stopName = "Destination \"Stand\"";
        row.stopCode = "DST";
        row.stopType = StopType.STAND;
        return row;
    }

    private static TripTelemetrySampleEntity buildSample(long timestamp, double speed) {
        return new TripTelemetrySampleEntity(
                77L, timestamp, 4.2, 0.35, speed, 8.5, 90.0, "stop_origin", 1);
    }

    @Test
    public void jsonExportContainsSummaryStopTimingsAndTelemetryWithHonestValues() {
        String json = TripExportFormatter.buildJson(
                buildTrip(),
                buildRoute(),
                buildBus(),
                buildStop("stop_origin", "Origin", "ORG", StopType.STAND),
                buildStop("stop_dest", "Destination \"Stand\"", "DST", StopType.STAND),
                Collections.singletonList(buildLogRow()),
                Collections.singletonList(buildSample(START + 100_000L, 32.5)));

        JsonObject root = JsonParser.parseString(json).getAsJsonObject();
        assertEquals(1, root.get("formatVersion").getAsInt());
        JsonObject trip = root.getAsJsonObject("trip");
        assertEquals(77L, trip.get("tripId").getAsLong());
        assertEquals("Route, \"A\"", trip.get("routeName").getAsString());
        assertEquals("KSRTC Fast", trip.get("busName").getAsString());
        assertEquals("ON_TIME", trip.get("arrivalStatus").getAsString());
        assertEquals("On time", trip.get("arrivalStatusLabel").getAsString());
        assertEquals(ACTUAL_ARRIVAL, trip.get("actualArrivalMillis").getAsLong());
        assertEquals(COMPLETION, trip.get("actualCompletionMillis").getAsLong());
        assertEquals(675L, trip.get("actualDurationSec").getAsLong());
        assertEquals(600L, trip.get("expectedDurationSec").getAsLong());
        assertEquals(20L, trip.get("estimatedSegmentDelaySec").getAsLong());
        assertEquals(10L, trip.get("confirmedTrafficDelaySec").getAsLong());
        assertEquals(0, trip.get("arrivalDeviationMinutes").getAsInt());

        JsonArray stopTimings = root.getAsJsonArray("stopTimings");
        assertEquals(1, stopTimings.size());
        JsonObject stopLog = stopTimings.get(0).getAsJsonObject();
        assertEquals(91L, stopLog.get("logId").getAsLong());
        assertTrue(stopLog.get("isManuallyEdited").getAsBoolean());
        assertEquals("MANUAL", stopLog.get("timingSource").getAsString());
        assertEquals(45L, stopLog.get("dwellSec").getAsLong());
        assertTrue(stopLog.get("correctedLatitude").isJsonNull());
        assertTrue(stopLog.get("correctedLongitude").isJsonNull());

        JsonArray telemetry = root.getAsJsonArray("telemetry");
        assertEquals(1, telemetry.size());
        assertEquals(32.5, telemetry.get(0).getAsJsonObject().get("speedKmh").getAsDouble(),
                1e-9);
    }

    @Test
    public void jsonAndTextExportUnavailableValuesInsteadOfInventingData() {
        String json = TripExportFormatter.buildJson(
                buildTrip(), null, null, null, null, null, null);
        JsonObject root = JsonParser.parseString(json).getAsJsonObject();
        JsonObject trip = root.getAsJsonObject("trip");
        assertTrue(trip.get("estimatedSegmentDelaySec").isJsonNull());
        assertTrue(trip.get("routeName").isJsonNull());
        assertTrue(trip.get("busName").isJsonNull());
        assertEquals(0, root.getAsJsonArray("stopTimings").size());
        assertEquals(0, root.getAsJsonArray("telemetry").size());

        String text = TripExportFormatter.buildText(
                buildTrip(), null, null, null, null, null, null);
        assertTrue(text.contains("Estimated segment delay (s): Unavailable"));
        assertTrue(text.contains("No stop time logs recorded."));
        assertTrue(text.contains("No telemetry samples recorded."));
        assertTrue(text.contains("Arrival result: On time"));
        assertTrue(text.contains("Synthetic debug data: no"));
        assertTrue(text.contains("Route: route_1"));
    }

    @Test
    public void csvExportEscapesFieldsAndSeparatesSections() {
        String csv = TripExportFormatter.buildCsv(
                buildTrip(),
                buildRoute(),
                buildBus(),
                buildStop("stop_origin", "Origin", "ORG", StopType.STAND),
                buildStop("stop_dest", "Destination \"Stand\"", "DST", StopType.STAND),
                Collections.singletonList(buildLogRow()),
                Collections.singletonList(buildSample(START + 100_000L, 32.5)));

        assertTrue(csv.contains("field,value"));
        assertTrue(csv.contains("\"Route, \"\"A\"\"\""));
        assertTrue(csv.contains("actualArrivalMillis," + ACTUAL_ARRIVAL));
        assertTrue(csv.contains("actualCompletionMillis," + COMPLETION));
        assertTrue(csv.contains("arrivalStatus,ON_TIME"));
        assertTrue(csv.contains("estimatedSegmentDelaySec,20"));

        assertTrue(csv.contains("logId,tripId,stopId,stopName"));
        assertTrue(csv.contains("\"Destination \"\"Stand\"\"\""));
        assertTrue(csv.contains(",20,0,NONE,true,false,MANUAL"));

        assertTrue(csv.contains("sampleId,tripId,timestampMillis"));
        assertTrue(csv.contains("32.50"));
        // Empty optional values are empty CSV cells, never fabricated numbers.
        assertTrue(csv.contains("bearingDegrees"));
    }

    @Test
    public void correctedLogLocationIsExportedInEveryFormat() {
        StopTimeLogRow row = buildLogRow();
        row.log.correctedLatitude = 10.1234;
        row.log.correctedLongitude = 76.1234;

        String json = TripExportFormatter.buildJson(
                buildTrip(), buildRoute(), buildBus(),
                buildStop("stop_origin", "Origin", "ORG", StopType.STAND),
                buildStop("stop_dest", "Destination \"Stand\"", "DST", StopType.STAND),
                Collections.singletonList(row),
                Collections.<TripTelemetrySampleEntity>emptyList());
        JsonObject stopLog = JsonParser.parseString(json).getAsJsonObject()
                .getAsJsonArray("stopTimings").get(0).getAsJsonObject();
        assertEquals(10.1234, stopLog.get("correctedLatitude").getAsDouble(), 1e-9);
        assertEquals(76.1234, stopLog.get("correctedLongitude").getAsDouble(), 1e-9);

        String csv = TripExportFormatter.buildCsv(
                buildTrip(), buildRoute(), buildBus(),
                buildStop("stop_origin", "Origin", "ORG", StopType.STAND),
                buildStop("stop_dest", "Destination \"Stand\"", "DST", StopType.STAND),
                Collections.singletonList(row),
                Collections.<TripTelemetrySampleEntity>emptyList());
        assertTrue(csv.contains("correctedLatitude,correctedLongitude"));
        assertTrue(csv.contains(",MANUAL,10.12,76.12"));

        String text = TripExportFormatter.buildText(
                buildTrip(), buildRoute(), buildBus(),
                buildStop("stop_origin", "Origin", "ORG", StopType.STAND),
                buildStop("stop_dest", "Destination \"Stand\"", "DST", StopType.STAND),
                Collections.singletonList(row),
                Collections.<TripTelemetrySampleEntity>emptyList());
        assertTrue(text.contains("correctedLocation=10.12,76.12"));
    }

    @Test
    public void jsonExportPreservesCoordinateQualityAndHidesNonUsableCoordinates() {
        StopEntity conflict = new StopEntity(
                "stop_conflict", "Conflict Stop", null, StopType.PASSING_STOP, false,
                10.11, 76.31, 30, null, "seed", true, "route_geometry_conflict");
        StopEntity approximate = new StopEntity(
                "stop_approx", "Approx Stop", null, StopType.PASSING_STOP, false,
                10.12, 76.32, 30, null, "seed", true, "approximate_anchor");

        String json = TripExportFormatter.buildJson(
                buildTrip(), buildRoute(), buildBus(), conflict, approximate,
                Collections.<StopTimeLogRow>emptyList(),
                Collections.<TripTelemetrySampleEntity>emptyList());
        JsonObject root = JsonParser.parseString(json).getAsJsonObject()
                .getAsJsonObject("trip");
        JsonObject origin = root.getAsJsonObject("origin");
        JsonObject destination = root.getAsJsonObject("destination");
        assertNotNull(root.toString(), origin);
        assertNotNull(root.toString(), destination);
        assertEquals("route_geometry_conflict",
                origin.get("coordinateStatus").getAsString());
        assertEquals("conflict", origin.get("coordinateQuality").getAsString());
        assertTrue(origin.get("hasCoordinates").getAsBoolean());
        assertFalse(origin.get("coordinatesUsable").getAsBoolean());
        assertTrue(origin.get("latitude").isJsonNull());
        assertTrue(origin.get("longitude").isJsonNull());

        assertEquals("approximate_anchor",
                destination.get("coordinateStatus").getAsString());
        assertEquals("approximate", destination.get("coordinateQuality").getAsString());
        assertTrue(destination.get("hasCoordinates").getAsBoolean());
        assertTrue(destination.get("coordinatesUsable").getAsBoolean());
        assertEquals(10.12, destination.get("latitude").getAsDouble(), 1e-9);
        assertEquals(76.32, destination.get("longitude").getAsDouble(), 1e-9);
    }

    @Test
    public void partialJourneyExportsNoFullRouteExpectedDurationInAnyFormat() throws IOException {
        TripEntity partial = buildPartialTrip();
        StopEntity origin = buildStop("stop_origin", "Origin", "ORG", StopType.STAND);
        StopEntity destination = buildStop("stop_dest", "Destination", "DST", StopType.STAND);
        StopEntity alighting = buildStop("stop_mid", "Mid Stop", "MID", StopType.STAND);

        String json = TripExportFormatter.buildJson(
                partial, buildRoute(), buildBus(), origin, destination, alighting,
                Collections.<StopTimeLogRow>emptyList(),
                Collections.<TripTelemetrySampleEntity>emptyList());
        JsonObject trip = JsonParser.parseString(json).getAsJsonObject()
                .getAsJsonObject("trip");
        assertEquals(300L, trip.get("actualDurationSec").getAsLong());
        assertTrue(trip.get("expectedDurationSec").isJsonNull());

        String text = TripExportFormatter.buildText(
                partial, buildRoute(), buildBus(), origin, destination, alighting,
                Collections.<StopTimeLogRow>emptyList(),
                Collections.<TripTelemetrySampleEntity>emptyList());
        assertTrue(text.contains("Actual duration: 5m 0s"));
        assertTrue(text.contains("Expected duration: Unavailable"));
        assertFalse(text.contains("Expected duration: 10m 0s"));

        String csv = TripExportFormatter.buildCsv(
                partial, buildRoute(), buildBus(), origin, destination, alighting,
                Collections.<StopTimeLogRow>emptyList(),
                Collections.<TripTelemetrySampleEntity>emptyList());
        assertTrue(csv.contains("actualDurationSec,300"));
        assertTrue(csv.contains("expectedDurationSec,\n"));
        assertFalse(csv.contains("expectedDurationSec,600"));

        Map<String, String> entries = readZip(TripExportFormatter.buildBytes(
                TripExportFormat.ZIP,
                partial, buildRoute(), buildBus(), origin, destination, alighting,
                Collections.<StopTimeLogRow>emptyList(),
                Collections.<TripTelemetrySampleEntity>emptyList()));
        assertEquals(4, entries.size());
        JsonObject zipTrip = JsonParser.parseString(entries.get("summary.json"))
                .getAsJsonObject().getAsJsonObject("trip");
        assertEquals(300L, zipTrip.get("actualDurationSec").getAsLong());
        assertTrue(zipTrip.get("expectedDurationSec").isJsonNull());
        assertTrue(entries.get("summary.txt").contains("Expected duration: Unavailable"));
        assertFalse(entries.get("summary.txt").contains("Expected duration: 10m 0s"));
    }

    @Test
    public void partialJourneyAfterAlightingManualEditKeepsAllFormatsConsistent()
            throws IOException {
        TripEntity partial = buildPartialTrip();
        long predictedReach = START + 300_000L;
        long editedReach = START + 250_000L;
        long editedLeave = START + 280_000L;
        StopTimeLogEntity log = new StopTimeLogEntity(
                77L,
                "stop_mid",
                predictedReach,
                predictedReach + 30_000L,
                null,
                null,
                null,
                START + 200_000L,
                START + 230_000L,
                300L,
                0L,
                15L,
                0L,
                30L,
                HaltReason.BOARDING_DWELL,
                null,
                false,
                false,
                "OBSERVED",
                "Mid Stop",
                "MID",
                StopType.STAND.name());
        log.logId = 92L;
        assertEquals(StopTimeEditRules.Result.APPLIED, StopTimeEditRules.apply(
                partial, log, editedReach, editedLeave, HaltReason.NONE,
                StopTimeEditRules.EndpointRole.PARTIAL_ALIGHTING));
        StopTimeLogRow row = new StopTimeLogRow();
        row.log = log;
        row.stopName = "Mid Stop";
        row.stopCode = "MID";
        row.stopType = StopType.STAND;
        StopEntity origin = buildStop("stop_origin", "Origin", "ORG", StopType.STAND);
        StopEntity destination = buildStop("stop_dest", "Destination", "DST", StopType.STAND);
        StopEntity alighting = buildStop("stop_mid", "Mid Stop", "MID", StopType.STAND);
        java.util.List<StopTimeLogRow> rows = Collections.singletonList(row);

        String json = TripExportFormatter.buildJson(
                partial, buildRoute(), buildBus(), origin, destination, alighting,
                rows, Collections.<TripTelemetrySampleEntity>emptyList());
        JsonObject jsonTrip = JsonParser.parseString(json).getAsJsonObject()
                .getAsJsonObject("trip");
        assertEquals(280L, jsonTrip.get("actualDurationSec").getAsLong());
        assertEquals(300L, jsonTrip.get("expectedDurationSec").getAsLong());
        assertEquals(editedReach, jsonTrip.get("actualAlightingMillis").getAsLong());
        assertEquals(editedLeave, jsonTrip.get("actualCompletionMillis").getAsLong());
        assertTrue(jsonTrip.get("actualArrivalMillis").isJsonNull());
        assertEquals("UNAVAILABLE", jsonTrip.get("arrivalStatus").getAsString());

        String text = TripExportFormatter.buildText(
                partial, buildRoute(), buildBus(), origin, destination, alighting,
                rows, Collections.<TripTelemetrySampleEntity>emptyList());
        assertTrue(text.contains("Actual duration: 4m 40s"));
        assertTrue(text.contains("Expected duration: 5m 0s"));
        assertTrue(text.contains("Actual arrival: Unavailable"));
        assertTrue(text.contains("MANUAL"));

        String csv = TripExportFormatter.buildCsv(
                partial, buildRoute(), buildBus(), origin, destination, alighting,
                rows, Collections.<TripTelemetrySampleEntity>emptyList());
        assertTrue(csv.contains("actualDurationSec,280"));
        assertTrue(csv.contains("expectedDurationSec,300"));
        assertTrue(csv.contains("actualAlightingMillis," + editedReach));
        assertTrue(csv.contains("actualCompletionMillis," + editedLeave));
        assertTrue(csv.contains("actualArrivalMillis,\n"));

        Map<String, String> entries = readZip(TripExportFormatter.buildBytes(
                TripExportFormat.ZIP,
                partial, buildRoute(), buildBus(), origin, destination, alighting,
                rows, Collections.<TripTelemetrySampleEntity>emptyList()));
        JsonObject zipTrip = JsonParser.parseString(entries.get("summary.json"))
                .getAsJsonObject().getAsJsonObject("trip");
        assertEquals(280L, zipTrip.get("actualDurationSec").getAsLong());
        assertEquals(300L, zipTrip.get("expectedDurationSec").getAsLong());
        assertEquals(editedReach, zipTrip.get("actualAlightingMillis").getAsLong());
        assertTrue(zipTrip.get("actualArrivalMillis").isJsonNull());
        assertTrue(entries.get("summary.txt").contains("Actual duration: 4m 40s"));
        assertTrue(entries.get("stop-timings.csv").contains("MANUAL"));
    }

    @Test
    public void zipExportContainsSummaryStopTimingsAndTelemetryEntries() throws IOException {
        byte[] bytes = TripExportFormatter.buildBytes(
                TripExportFormat.ZIP,
                buildTrip(),
                buildRoute(),
                buildBus(),
                buildStop("stop_origin", "Origin", "ORG", StopType.STAND),
                buildStop("stop_dest", "Destination \"Stand\"", "DST", StopType.STAND),
                Collections.singletonList(buildLogRow()),
                Collections.singletonList(buildSample(START + 100_000L, 32.5)));

        Map<String, String> entries = readZip(bytes);
        assertEquals(4, entries.size());
        assertNotNull(entries.get("summary.json"));
        assertNotNull(entries.get("summary.txt"));
        assertNotNull(entries.get("stop-timings.csv"));
        assertNotNull(entries.get("telemetry.csv"));
        assertTrue(entries.get("summary.json").contains("\"tripId\": 77"));
        assertTrue(entries.get("stop-timings.csv").contains("MANUAL"));
        assertTrue(entries.get("telemetry.csv").contains("32.50"));
    }

    @Test
    public void allFormatsAreUtf8BytesAndFileNameUsesTripAndExtension() {
        TripEntity trip = buildTrip();

        String txt = new String(
                TripExportFormatter.buildBytes(
                        TripExportFormat.TEXT,
                        trip, null, null, null, null,
                        Collections.<StopTimeLogRow>emptyList(),
                        Collections.<TripTelemetrySampleEntity>emptyList()),
                StandardCharsets.UTF_8);
        assertTrue(txt.startsWith("RunTime journey summary"));
        assertTrue(txt.contains("Trip ID: 77"));

        String baseName = TripExportFormatter.buildFileName(trip, TripExportFormat.CSV, 1_700_000_000_000L);
        assertTrue(baseName.startsWith("runtime-journey-77-"));
        assertTrue(baseName.endsWith(".csv"));
        assertTrue(TripExportFormatter.buildFileName(trip, TripExportFormat.ZIP, 0L).endsWith(".zip"));
        assertEquals("text/plain", TripExportFormat.TEXT.mimeType);
        assertEquals("txt", TripExportFormat.TEXT.extension);
    }

    private static Map<String, String> readZip(byte[] bytes) throws IOException {
        Map<String, String> entries = new HashMap<>();
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(bytes))) {
            ZipEntry entry;
            byte[] buffer = new byte[1024];
            while ((entry = zip.getNextEntry()) != null) {
                StringBuilder content = new StringBuilder();
                int read;
                while ((read = zip.read(buffer)) > 0) {
                    content.append(new String(buffer, 0, read, StandardCharsets.UTF_8));
                }
                entries.put(entry.getName(), content.toString());
                zip.closeEntry();
            }
        }
        return entries;
    }
}
