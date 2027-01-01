package com.titandev.runtime.data.map;

import com.titandev.runtime.domain.StopType;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import okhttp3.OkHttpClient;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * Deterministic end-to-end tests of {@link OsmMapProvider} against an in-process HTTP server.
 * Each offline/error class is exercised through the real OkHttp transport and parser paths.
 */
public class OsmMapProviderMockHttpTest {

    private MockOsmServer server;

    @Before
    public void setUp() throws IOException {
        server = new MockOsmServer();
    }

    @After
    public void tearDown() {
        if (server != null) {
            server.close();
        }
    }

    @Test
    public void searchSuccessParsesRealResponseAndSendsRunTimeUserAgent() {
        server.setHandler(request -> {
            if (request.path.startsWith("/search")) {
                return MockResponse.json("[" + nominatimPlace(
                        "1001", "Mock Bus Stand", "Mock Bus Stand, Mock Town",
                        10.0, 76.0) + "]");
            }
            return MockResponse.json("[]");
        });
        OsmMapProvider provider = provider(server, fastClient());

        MapResult<List<PlaceCandidate>> result = provider.searchPlaces("mock", null, null);

        assertTrue(result.isSuccess());
        assertEquals(1, result.data.size());
        assertEquals("Mock Bus Stand", result.data.get(0).shortName);
        assertEquals("osm_1001", result.data.get(0).placeId);
        assertEquals(StopType.STAND, result.data.get(0).stopType);
        assertEquals(10.0, result.data.get(0).latitude, 0.00001);
        assertEquals(76.0, result.data.get(0).longitude, 0.00001);
        assertEquals(1, server.requests().size());
        assertEquals(OsmMapProvider.USER_AGENT,
                server.requests().get(0).headers.get("user-agent"));
    }

    @Test
    public void searchEmptyArrayIsSuccessfulEmptyResult() {
        server.setHandler(request -> MockResponse.json("[]"));
        OsmMapProvider provider = provider(server, fastClient());

        MapResult<List<PlaceCandidate>> result = provider.searchPlaces("nothing", null, null);

        assertTrue(result.isSuccess());
        assertNotNull(result.data);
        assertTrue(result.data.isEmpty());
    }

    @Test
    public void searchCaptivePortalHtmlWithHttp200IsInvalidResponse() {
        server.setHandler(request -> MockResponse.html(
                "<html><body>Sign in to Wi-Fi</body></html>"));
        OsmMapProvider provider = provider(server, fastClient());

        MapResult<List<PlaceCandidate>> result = provider.searchPlaces("captive", null, null);

        assertFalse(result.isSuccess());
        assertEquals(MapResult.Status.INVALID_RESPONSE, result.status);
        assertNull(result.data);
    }

    @Test
    public void searchMalformedJsonAndNonEmptyUnusablePayloadAreInvalidResponse() {
        server.setHandler(request -> MockResponse.json("{not-json"));
        OsmMapProvider malformedProvider = provider(server, fastClient());

        MapResult<List<PlaceCandidate>> malformed =
                malformedProvider.searchPlaces("malformed", null, null);
        assertEquals(MapResult.Status.INVALID_RESPONSE, malformed.status);

        server.setHandler(request -> MockResponse.json("["
                + "{\"osm_id\":\"1\",\"display_name\":\"Missing coordinates\"},"
                + "{\"osm_id\":\"2\",\"name\":\"Out of range\","
                + "\"display_name\":\"Out of range\",\"lat\":\"999\",\"lon\":\"76\"}"
                + "]"));
        OsmMapProvider unusableProvider = provider(server, fastClient());

        MapResult<List<PlaceCandidate>> unusable =
                unusableProvider.searchPlaces("unusable", null, null);
        assertFalse(unusable.isSuccess());
        assertEquals(MapResult.Status.INVALID_RESPONSE, unusable.status);
    }

    @Test
    public void searchMixedMalformedAndUsableHitsKeepsUsableCandidate() {
        server.setHandler(request -> MockResponse.json("["
                + "{\"osm_id\":\"bad\",\"display_name\":\"Broken\","
                + "\"lat\":\"not-a-number\",\"lon\":\"76\"},"
                + "{\"osm_id\":\"good\",\"name\":\"Good Stop\","
                + "\"display_name\":\"Good Stop, Town\",\"lat\":\"10.0\",\"lon\":\"76.0\"}"
                + "]"));
        OsmMapProvider provider = provider(server, fastClient());

        MapResult<List<PlaceCandidate>> result = provider.searchPlaces("mixed", null, null);

        assertTrue(result.isSuccess());
        assertEquals(1, result.data.size());
        assertEquals("osm_good", result.data.get(0).placeId);
    }

    @Test
    public void searchRateLimitAndServerErrorPreserveHttpStatus() {
        server.setHandler(request -> {
            if (request.query.contains("q=rate")) {
                return MockResponse.json(429, "{\"error\":\"rate limited\"}")
                        .withHeader("Retry-After", "5");
            }
            return MockResponse.json(503, "{\"error\":\"upstream unavailable\"}");
        });
        OkHttpClient client = fastClient();

        MapResult<List<PlaceCandidate>> rate =
                provider(server, client).searchPlaces("rate", null, null);
        MapResult<List<PlaceCandidate>> down =
                provider(server, client).searchPlaces("down", null, null);

        assertEquals(MapResult.Status.RATE_LIMITED, rate.status);
        assertEquals(429, rate.httpStatusCode);
        assertEquals(MapResult.Status.SERVER_ERROR, down.status);
        assertEquals(503, down.httpStatusCode);
    }

    @Test
    public void searchReadTimeoutReturnsTimeout() {
        server.setHandler(request -> MockResponse.json("[]").withDelay(900));
        OkHttpClient client = new OkHttpClient.Builder()
                .connectTimeout(1, TimeUnit.SECONDS)
                .readTimeout(200, TimeUnit.MILLISECONDS)
                .writeTimeout(1, TimeUnit.SECONDS)
                .callTimeout(2, TimeUnit.SECONDS)
                .build();
        OsmMapProvider provider = provider(server, client);

        MapResult<List<PlaceCandidate>> result = provider.searchPlaces("slow", null, null);

        assertEquals(MapResult.Status.TIMEOUT, result.status);
    }

    @Test
    public void searchInterruptedRequestReturnsTimeout() {
        OkHttpClient client = new OkHttpClient.Builder()
                .addInterceptor(chain -> {
                    throw new InterruptedIOException("mock interrupted");
                })
                .build();

        MapResult<List<PlaceCandidate>> result =
                provider(server, client).searchPlaces("interrupted", null, null);

        assertEquals(MapResult.Status.TIMEOUT, result.status);
    }

    @Test
    public void searchDnsFailureReturnsNetworkOffline() {
        OkHttpClient client = new OkHttpClient.Builder()
                .addInterceptor(chain -> {
                    throw new UnknownHostException("mock dns failure");
                })
                .build();

        MapResult<List<PlaceCandidate>> result =
                provider(server, client).searchPlaces("dns", null, null);

        assertEquals(MapResult.Status.NETWORK_OFFLINE, result.status);
    }

    @Test
    public void corridorRouteSuccessWithEnrichmentRemarkKeepsPrimaryStopsAndWarning() {
        server.setHandler(request -> {
            if (request.path.startsWith("/route/")) {
                return MockResponse.json(osrmSuccessJson());
            }
            if (request.path.equals("/interpreter")) {
                if (request.body.contains("stop_area")) {
                    return MockResponse.json(
                            "{\"remark\":\"runtime error: database unavailable\",\"elements\":[]}");
                }
                return MockResponse.json(overpassPrimaryJson());
            }
            return MockResponse.text(404, "text/plain", "not found");
        });
        OsmMapProvider provider = provider(server, fastClient());

        MapResult<FetchedCorridor> result =
                provider.fetchCorridorRoute(origin(), destination());

        assertTrue(result.isSuccess());
        assertNotNull(result.data);
        assertNotNull(result.data.stopEnrichmentWarning);
        assertTrue(result.data.stopEnrichmentWarning.contains("database unavailable"));
        assertEquals(OsmMapProvider.OSM_ATTRIBUTION, result.data.attribution);
        assertTrue(result.data.orderedStops.size() >= 3);
        assertTrue(result.data.orderedStops.stream().anyMatch(
                stop -> "Mock Mid Stop".equals(stop.stopName)));
        assertTrue(server.requests().size() >= 3);
        for (MockRequest request : server.requests()) {
            assertEquals(OsmMapProvider.USER_AGENT, request.headers.get("user-agent"));
        }
    }

    @Test
    public void corridorRoutePrimaryOverpassFailureIsNotDegradedToSuccess() {
        server.setHandler(request -> {
            if (request.path.startsWith("/route/")) {
                return MockResponse.json(osrmSuccessJson());
            }
            if (request.path.equals("/interpreter")) {
                return MockResponse.json(
                        "{\"remark\":\"runtime error: out of memory while allocating result\"}");
            }
            return MockResponse.text(404, "text/plain", "not found");
        });
        OsmMapProvider provider = provider(server, fastClient());

        MapResult<FetchedCorridor> result =
                provider.fetchCorridorRoute(origin(), destination());

        assertFalse(result.isSuccess());
        assertEquals(MapResult.Status.SERVER_ERROR, result.status);
        assertNull(result.data);
        assertTrue(result.errorMessage.contains("memory exhaustion"));
    }

    @Test
    public void corridorRouteRateLimitedOsrmReturnsRateLimitedWithoutCallingOverpass() {
        AtomicInteger overpassCalls = new AtomicInteger();
        server.setHandler(request -> {
            if (request.path.startsWith("/route/")) {
                return MockResponse.json(429, "{\"message\":\"too many requests\"}");
            }
            overpassCalls.incrementAndGet();
            return MockResponse.json("{}");
        });
        OsmMapProvider provider = provider(server, fastClient());

        MapResult<FetchedCorridor> result =
                provider.fetchCorridorRoute(origin(), destination());

        assertEquals(MapResult.Status.RATE_LIMITED, result.status);
        assertEquals(429, result.httpStatusCode);
        assertEquals(0, overpassCalls.get());
    }

    private static OsmMapProvider provider(MockOsmServer server, OkHttpClient client) {
        return new OsmMapProvider(
                null,
                client,
                server.baseUrl(),
                server.baseUrl() + "/route",
                server.baseUrl() + "/interpreter");
    }

    private static OkHttpClient fastClient() {
        return new OkHttpClient.Builder()
                .connectTimeout(1, TimeUnit.SECONDS)
                .readTimeout(2, TimeUnit.SECONDS)
                .writeTimeout(1, TimeUnit.SECONDS)
                .callTimeout(3, TimeUnit.SECONDS)
                .build();
    }

    private static PlaceCandidate origin() {
        return new PlaceCandidate(
                "osm_origin", "Mock Origin Stand, Mock Town", "Mock Origin Stand",
                10.0, 76.0, StopType.STAND, "MO");
    }

    private static PlaceCandidate destination() {
        return new PlaceCandidate(
                "osm_dest", "Mock Destination Stand, Mock Town", "Mock Destination Stand",
                10.02, 76.02, StopType.STAND, "MD");
    }

    private static String osrmSuccessJson() {
        String polyline = encodePolyline(new double[][]{
                {10.0, 76.0}, {10.01, 76.01}, {10.02, 76.02}
        });
        return "{"
                + "\"code\":\"Ok\","
                + "\"routes\":[{"
                + "\"geometry\":\"" + polyline + "\","
                + "\"distance\":3140.5,"
                + "\"duration\":300.0"
                + "}],"
                + "\"waypoints\":[{\"distance\":5.0},{\"distance\":5.0}]"
                + "}";
    }

    private static String overpassPrimaryJson() {
        return "{\"version\":0.6,\"elements\":["
                + "{\"type\":\"node\",\"id\":910002,\"lat\":10.01,\"lon\":76.01,"
                + "\"tags\":{\"highway\":\"bus_stop\",\"name\":\"Mock Mid Stop\"}}"
                + "]}";
    }

    private static String nominatimPlace(
            String osmId, String name, String displayName, double lat, double lon) {
        return "{"
                + "\"osm_id\":\"" + osmId + "\","
                + "\"name\":\"" + name + "\","
                + "\"display_name\":\"" + displayName + "\","
                + "\"lat\":\"" + lat + "\","
                + "\"lon\":\"" + lon + "\","
                + "\"category\":\"amenity\","
                + "\"type\":\"bus_station\""
                + "}";
    }

    private static String encodePolyline(double[][] points) {
        StringBuilder output = new StringBuilder();
        long prevLat = 0;
        long prevLon = 0;
        for (double[] point : points) {
            long lat = Math.round(point[0] * 100000.0);
            long lon = Math.round(point[1] * 100000.0);
            encodeValue(lat - prevLat, output);
            encodeValue(lon - prevLon, output);
            prevLat = lat;
            prevLon = lon;
        }
        return output.toString();
    }

    private static void encodeValue(long value, StringBuilder output) {
        long encoded = value < 0 ? ~(value << 1) : (value << 1);
        while (encoded >= 0x20) {
            output.append((char) ((0x20 | (encoded & 0x1F)) + 63));
            encoded >>= 5;
        }
        output.append((char) (encoded + 63));
    }

    private static final class MockRequest {
        final String method;
        final String path;
        final String query;
        final String body;
        final Map<String, String> headers;

        MockRequest(
                String method,
                String path,
                String query,
                String body,
                Map<String, String> headers) {
            this.method = method;
            this.path = path;
            this.query = query;
            this.body = body;
            this.headers = headers;
        }
    }

    private static final class MockResponse {
        final int status;
        final String contentType;
        final String body;
        final long delayMs;
        final Map<String, String> headers;

        MockResponse(int status, String contentType, String body, long delayMs,
                     Map<String, String> headers) {
            this.status = status;
            this.contentType = contentType;
            this.body = body;
            this.delayMs = delayMs;
            this.headers = headers;
        }

        static MockResponse json(String body) {
            return new MockResponse(200, "application/json; charset=utf-8", body, 0,
                    Collections.emptyMap());
        }

        static MockResponse json(int status, String body) {
            return new MockResponse(status, "application/json; charset=utf-8", body, 0,
                    Collections.emptyMap());
        }

        static MockResponse html(String body) {
            return new MockResponse(200, "text/html; charset=utf-8", body, 0,
                    Collections.emptyMap());
        }

        static MockResponse text(int status, String contentType, String body) {
            return new MockResponse(status, contentType, body, 0, Collections.emptyMap());
        }

        MockResponse withDelay(long delayMs) {
            return new MockResponse(status, contentType, body, delayMs, headers);
        }

        MockResponse withHeader(String name, String value) {
            Map<String, String> updated = new HashMap<>(headers);
            updated.put(name, value);
            return new MockResponse(status, contentType, body, delayMs, updated);
        }
    }

    @FunctionalInterface
    private interface Handler {
        MockResponse handle(MockRequest request) throws Exception;
    }

    private static final class MockOsmServer implements AutoCloseable {
        private final ServerSocket serverSocket;
        private final ExecutorService executor = Executors.newCachedThreadPool();
        private final Thread acceptThread;
        private final List<MockRequest> captured =
                Collections.synchronizedList(new ArrayList<>());
        private volatile Handler handler = request -> MockResponse.text(404, "text/plain", "not found");

        MockOsmServer() throws IOException {
            serverSocket = new ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"));
            acceptThread = new Thread(this::acceptLoop, "mock-osm-accept");
            acceptThread.setDaemon(true);
            acceptThread.start();
        }

        void setHandler(Handler handler) {
            this.handler = handler;
        }

        String baseUrl() {
            return "http://127.0.0.1:" + serverSocket.getLocalPort();
        }

        List<MockRequest> requests() {
            synchronized (captured) {
                return new ArrayList<>(captured);
            }
        }

        private void acceptLoop() {
            while (!serverSocket.isClosed()) {
                try {
                    Socket socket = serverSocket.accept();
                    executor.execute(() -> handleSocket(socket));
                } catch (IOException e) {
                    if (serverSocket.isClosed()) {
                        return;
                    }
                }
            }
        }

        private void handleSocket(Socket socket) {
            try (Socket connection = socket) {
                connection.setSoTimeout(5000);
                InputStream input = connection.getInputStream();
                String headerBlock = readHeaderBlock(input);
                if (headerBlock == null) {
                    return;
                }
                String[] lines = headerBlock.split("\r\n");
                if (lines.length == 0) {
                    return;
                }
                String[] requestLine = lines[0].split(" ");
                if (requestLine.length < 2) {
                    return;
                }
                String method = requestLine[0];
                String target = requestLine[1];
                String path = target;
                String query = "";
                int queryStart = target.indexOf('?');
                if (queryStart >= 0) {
                    path = target.substring(0, queryStart);
                    query = target.substring(queryStart + 1);
                }
                Map<String, String> headers = new HashMap<>();
                int contentLength = 0;
                for (int i = 1; i < lines.length; i++) {
                    int colon = lines[i].indexOf(':');
                    if (colon <= 0) {
                        continue;
                    }
                    String name = lines[i].substring(0, colon).trim().toLowerCase(Locale.ROOT);
                    String value = lines[i].substring(colon + 1).trim();
                    headers.put(name, value);
                    if ("content-length".equals(name)) {
                        try {
                            contentLength = Integer.parseInt(value);
                        } catch (NumberFormatException ignored) {
                            contentLength = 0;
                        }
                    }
                }
                byte[] requestBody = new byte[Math.max(0, contentLength)];
                int read = 0;
                while (read < requestBody.length) {
                    int count = input.read(requestBody, read, requestBody.length - read);
                    if (count < 0) {
                        break;
                    }
                    read += count;
                }
                MockRequest request = new MockRequest(
                        method,
                        path,
                        query,
                        new String(requestBody, 0, read, StandardCharsets.UTF_8),
                        headers);
                captured.add(request);
                MockResponse response;
                try {
                    response = handler.handle(request);
                } catch (Exception e) {
                    response = MockResponse.text(500, "text/plain", "mock error");
                }
                if (response.delayMs > 0) {
                    try {
                        Thread.sleep(response.delayMs);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                }
                byte[] responseBytes = response.body.getBytes(StandardCharsets.UTF_8);
                StringBuilder responseHead = new StringBuilder()
                        .append("HTTP/1.1 ").append(response.status).append(' ')
                        .append(reasonPhrase(response.status)).append("\r\n")
                        .append("Content-Type: ").append(response.contentType).append("\r\n")
                        .append("Content-Length: ").append(responseBytes.length).append("\r\n")
                        .append("Connection: close\r\n");
                for (Map.Entry<String, String> header : response.headers.entrySet()) {
                    responseHead.append(header.getKey()).append(": ")
                            .append(header.getValue()).append("\r\n");
                }
                responseHead.append("\r\n");
                try {
                    OutputStream output = connection.getOutputStream();
                    output.write(responseHead.toString().getBytes(StandardCharsets.UTF_8));
                    output.write(responseBytes);
                    output.flush();
                } catch (IOException ignored) {
                    // The client may have already closed a timed-out connection.
                }
            } catch (IOException ignored) {
                // Connection closed early by timeout/cancellation.
            }
        }

        private static String readHeaderBlock(InputStream input) throws IOException {
            ByteArrayOutputStream buffer = new ByteArrayOutputStream();
            int matched = 0;
            while (true) {
                int value = input.read();
                if (value < 0) {
                    return null;
                }
                buffer.write(value);
                if ((matched == 0 || matched == 2) && value == '\r') {
                    matched++;
                } else if ((matched == 1 || matched == 3) && value == '\n') {
                    matched++;
                    if (matched == 4) {
                        return buffer.toString(StandardCharsets.UTF_8.name());
                    }
                } else {
                    matched = value == '\r' ? 1 : 0;
                }
            }
        }

        private static String reasonPhrase(int status) {
            switch (status) {
                case 200:
                    return "OK";
                case 400:
                    return "Bad Request";
                case 403:
                    return "Forbidden";
                case 404:
                    return "Not Found";
                case 429:
                    return "Too Many Requests";
                case 500:
                    return "Internal Server Error";
                case 503:
                    return "Service Unavailable";
                default:
                    return "Status";
            }
        }

        @Override
        public void close() {
            try {
                serverSocket.close();
            } catch (IOException ignored) {
                // Best effort test cleanup.
            }
            executor.shutdownNow();
        }
    }
}
