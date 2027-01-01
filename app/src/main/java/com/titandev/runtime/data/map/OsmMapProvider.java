package com.titandev.runtime.data.map;

import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.titandev.runtime.data.local.AppPreferences;
import com.titandev.runtime.domain.GeoMath;
import com.titandev.runtime.domain.LatLngPoint;
import com.titandev.runtime.domain.PolylineCodec;
import com.titandev.runtime.domain.StopType;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;

import okhttp3.FormBody;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;

/**
 * OpenStreetMap-backed {@link MapProvider} using Nominatim, OSRM, and Overpass API.
 * Enforces >= 1100ms rate limiting on Nominatim and OSRM, custom User-Agent, and typed error handling.
 */
public final class OsmMapProvider implements MapProvider {

    private static final String TAG = "OsmMapProvider";
    public static final String OSM_ATTRIBUTION = "© OpenStreetMap contributors";
    public static final String USER_AGENT =
            "RunTime-Android/" + com.titandev.runtime.BuildConfig.VERSION_NAME
                    + " (+https://github.com/binjojoy/RunTime)";

    private static final String NOMINATIM_BASE =
            serviceBase("nominatim", "https://nominatim.openstreetmap.org");
    private static final String OSRM_BASE =
            serviceBase("osrm/route/v1/driving", "https://router.project-osrm.org/route/v1/driving");
    private static final long MIN_REQUEST_INTERVAL_MS = 1100L;
    private static final double BBOX_PADDING_DEG = 0.015;
    private static final double DEDUP_RADIUS_METERS = 35.0;
    private static final double MAX_OSRM_WAYPOINT_SNAP_METERS = 250.0;
    private static final int OVERPASS_MAX_ATTEMPTS = 3;
    private static final int MAX_SEARCH_CACHE_ENTRIES = 64;
    private static final int MAX_USER_REMARK_CHARS = 160;
    private static final int MAX_VERBOSE_REMARK_CHARS = 600;
    private static final String[] STOP_AREA_MEMBER_ROLES = {
            "stop", "platform", "stop_position", "stop_entry_only", "stop_exit_only",
            "platform_entry_only", "platform_exit_only"
    };

    static final class OverpassResponseData {
        final List<OverpassStop> candidates;
        final int rawElementCount;
        final int stopAreaRelationCount;
        final int referencedRelationMemberCount;
        final int returnedRelationMemberCount;

        OverpassResponseData(
                List<OverpassStop> candidates,
                int rawElementCount,
                int stopAreaRelationCount,
                int referencedRelationMemberCount,
                int returnedRelationMemberCount) {
            this.candidates = candidates;
            this.rawElementCount = rawElementCount;
            this.stopAreaRelationCount = stopAreaRelationCount;
            this.referencedRelationMemberCount = referencedRelationMemberCount;
            this.returnedRelationMemberCount = returnedRelationMemberCount;
        }
    }

    static final class StopDiscoveryData {
        final List<OverpassStop> candidates;
        final int primaryRawElementCount;
        final int parsedPrimaryCandidateCount;
        final int stopAreaRelationCount;
        final int referencedRelationMemberCount;
        final int returnedRelationMemberCount;
        final int parsedRelationCandidateCount;
        @Nullable
        final String relationEnrichmentWarning;

        StopDiscoveryData(
                List<OverpassStop> candidates,
                int primaryRawElementCount,
                int parsedPrimaryCandidateCount,
                int stopAreaRelationCount,
                int referencedRelationMemberCount,
                int returnedRelationMemberCount,
                int parsedRelationCandidateCount,
                @Nullable String relationEnrichmentWarning) {
            this.candidates = candidates;
            this.primaryRawElementCount = primaryRawElementCount;
            this.parsedPrimaryCandidateCount = parsedPrimaryCandidateCount;
            this.stopAreaRelationCount = stopAreaRelationCount;
            this.referencedRelationMemberCount = referencedRelationMemberCount;
            this.returnedRelationMemberCount = returnedRelationMemberCount;
            this.parsedRelationCandidateCount = parsedRelationCandidateCount;
            this.relationEnrichmentWarning = relationEnrichmentWarning;
        }
    }

    private static volatile OkHttpClient sharedClient;

    @Nullable
    private final AppPreferences preferences;
    private final OkHttpClient client;
    private final Gson gson;
    private final String nominatimBase;
    private final String osrmBase;
    @Nullable
    private final String overpassEndpointOverride;

    private final Object nominatimLock = new Object();
    private long lastNominatimCallMs = 0L;

    private final Object osrmLock = new Object();
    private long lastOsrmCallMs = 0L;

    private final Map<String, List<PlaceCandidate>> searchCache = Collections.synchronizedMap(
            new LinkedHashMap<String, List<PlaceCandidate>>(MAX_SEARCH_CACHE_ENTRIES, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, List<PlaceCandidate>> eldest) {
                    return size() > MAX_SEARCH_CACHE_ENTRIES;
                }
            });

    @Nullable
    private static String localOsmBaseUrl() {
        String override = com.titandev.runtime.BuildConfig.LOCAL_OSM_BASE_URL;
        if (override == null || override.trim().isEmpty()) {
            return null;
        }
        String base = override.trim();
        while (base.endsWith("/")) {
            base = base.substring(0, base.length() - 1);
        }
        return base.isEmpty() ? null : base;
    }

    /**
     * True only in a debug build configured with {@code -PruntimeLocalOsmBaseUrl=...}.
     * Release builds always compile an empty override.
     */
    public static boolean isLocalOsmOverrideConfigured() {
        return localOsmBaseUrl() != null;
    }

    @NonNull
    private static String serviceBase(@NonNull String path, @NonNull String productionBase) {
        String localBase = localOsmBaseUrl();
        return localBase == null ? productionBase : localBase + "/" + path;
    }

    @NonNull
    private String overpassEndpoint() {
        if (overpassEndpointOverride != null) {
            return overpassEndpointOverride;
        }
        String localBase = localOsmBaseUrl();
        if (localBase != null) {
            return localBase + "/overpass/api/interpreter";
        }
        return preferences != null
                ? preferences.getOverpassMirrorUrl()
                : AppPreferences.DEFAULT_OVERPASS_URL;
    }

    public OsmMapProvider(@NonNull AppPreferences preferences) {
        this(preferences, getSharedClient(), NOMINATIM_BASE, OSRM_BASE, null);
    }

    /**
     * Test seam for deterministic local HTTP mock tests. Production callers use the public
     * constructor above; endpoint bases here are never read from build configuration.
     */
    OsmMapProvider(
            @Nullable AppPreferences preferences,
            @NonNull OkHttpClient client,
            @NonNull String nominatimBase,
            @NonNull String osrmBase,
            @Nullable String overpassEndpointOverride) {
        this.preferences = preferences;
        this.client = client;
        this.gson = new Gson();
        this.nominatimBase = nominatimBase;
        this.osrmBase = osrmBase;
        this.overpassEndpointOverride = overpassEndpointOverride;
    }

    private boolean isDevVerboseLogging() {
        return preferences != null && preferences.isDevVerboseLogging();
    }

    private static OkHttpClient getSharedClient() {
        if (sharedClient == null) {
            synchronized (OsmMapProvider.class) {
                if (sharedClient == null) {
                    sharedClient = new OkHttpClient.Builder()
                            .connectTimeout(15, TimeUnit.SECONDS)
                            .readTimeout(20, TimeUnit.SECONDS)
                            .writeTimeout(15, TimeUnit.SECONDS)
                            .callTimeout(60, TimeUnit.SECONDS)
                            .build();
                }
            }
        }
        return sharedClient;
    }

    @NonNull
    @Override
    public MapResult<List<PlaceCandidate>> searchPlaces(
            @NonNull String query,
            @Nullable Double biasLat,
            @Nullable Double biasLon) {
        String trimmed = query != null ? query.trim() : "";
        if (trimmed.isEmpty()) {
            return MapResult.error(MapResult.Status.INVALID_INPUT, "Search query is empty");
        }

        String cacheKey = trimmed.toLowerCase(Locale.ROOT) + "|" + biasLat + "|" + biasLon;
        List<PlaceCandidate> cached = searchCache.get(cacheKey);
        if (cached != null) {
            return MapResult.success(new ArrayList<>(cached));
        }

        try {
            String encoded = URLEncoder.encode(trimmed, StandardCharsets.UTF_8.name());
            StringBuilder url = new StringBuilder(nominatimBase)
                    .append("/search?format=jsonv2&addressdetails=1&extratags=1&limit=10&q=")
                    .append(encoded);
            if (biasLat != null && biasLon != null) {
                double delta = 0.5;
                url.append(String.format(Locale.US,
                        "&viewbox=%.5f,%.5f,%.5f,%.5f&bounded=0",
                        biasLon - delta, biasLat + delta, biasLon + delta, biasLat - delta));
            }

            Request request = new Request.Builder()
                    .url(url.toString())
                    .header("User-Agent", USER_AGENT)
                    .header("Accept", "application/json")
                    .get()
                    .build();

            enforceRateLimit(nominatimLock, true);
            try (Response response = client.newCall(request).execute()) {
                if (!response.isSuccessful()) {
                    return mapHttpError(response.code(), "Nominatim search failed");
                }
                ResponseBody body = response.body();
                MapResult<List<PlaceCandidate>> parsed = parseNominatimSearchResponse(
                        body == null ? null : body.string());
                if (parsed.isSuccess() && parsed.data != null) {
                    searchCache.put(cacheKey,
                            Collections.unmodifiableList(new ArrayList<>(parsed.data)));
                }
                return parsed;
            }
        } catch (IOException e) {
            if (isTimeoutOrInterrupted(e)) {
                return MapResult.error(MapResult.Status.TIMEOUT, "Map service request timed out");
            }
            String detail = e.getMessage();
            return MapResult.error(MapResult.Status.NETWORK_OFFLINE,
                    detail == null ? "Map network request failed" : detail);
        } catch (Exception e) {
            return MapResult.error(MapResult.Status.SERVER_ERROR,
                    e.getMessage() == null ? "Place search failed" : e.getMessage());
        }
    }

    /**
     * Parses a Nominatim search response strictly. Malformed JSON, non-array payloads
     * (captive-portal HTML, error objects) and non-empty arrays with no usable candidates are
     * typed {@link MapResult.Status#INVALID_RESPONSE}, never a fabricated empty success.
     */
    @NonNull
    static MapResult<List<PlaceCandidate>> parseNominatimSearchResponse(@Nullable String body) {
        if (body == null || body.trim().isEmpty()) {
            return MapResult.error(MapResult.Status.INVALID_RESPONSE,
                    "Nominatim returned an empty response");
        }
        JsonElement root;
        try {
            root = JsonParser.parseString(body);
        } catch (RuntimeException e) {
            return MapResult.error(MapResult.Status.INVALID_RESPONSE,
                    "Malformed Nominatim JSON response");
        }
        if (root == null || !root.isJsonArray()) {
            return MapResult.error(MapResult.Status.INVALID_RESPONSE,
                    "Nominatim response is not a result list");
        }
        JsonArray array = root.getAsJsonArray();
        List<PlaceCandidate> results = new ArrayList<>();
        for (JsonElement element : array) {
            if (element == null || !element.isJsonObject()) {
                continue;
            }
            try {
                PlaceCandidate candidate = parseNominatimPlace(element.getAsJsonObject());
                if (candidate != null) {
                    results.add(candidate);
                }
            } catch (RuntimeException ignored) {
                // Skip a malformed individual hit; usable hits in the same response remain.
            }
        }
        if (array.size() > 0 && results.isEmpty()) {
            return MapResult.error(MapResult.Status.INVALID_RESPONSE,
                    "Nominatim returned no usable places");
        }
        return MapResult.success(results);
    }

    @NonNull
    @Override
    public MapResult<PlaceCandidate> reverseGeocodeStand(double lat, double lon) {
        try {
            String url = String.format(
                    Locale.US,
                    "%s/reverse?format=jsonv2&addressdetails=1&extratags=1&lat=%.6f&lon=%.6f",
                    nominatimBase,
                    lat, lon);
            Request request = new Request.Builder()
                    .url(url)
                    .header("User-Agent", USER_AGENT)
                    .header("Accept", "application/json")
                    .get()
                    .build();

            enforceRateLimit(nominatimLock, true);
            try (Response response = client.newCall(request).execute()) {
                if (!response.isSuccessful()) {
                    return mapHttpError(response.code(), "Nominatim reverse failed");
                }
                ResponseBody body = response.body();
                return parseNominatimReverseResponse(body == null ? null : body.string());
            }
        } catch (IOException e) {
            if (isTimeoutOrInterrupted(e)) {
                return MapResult.error(MapResult.Status.TIMEOUT, "Map service request timed out");
            }
            String detail = e.getMessage();
            return MapResult.error(MapResult.Status.NETWORK_OFFLINE,
                    detail == null ? "Map network request failed" : detail);
        } catch (Exception e) {
            return MapResult.error(MapResult.Status.SERVER_ERROR,
                    e.getMessage() == null ? "Reverse geocode failed" : e.getMessage());
        }
    }

    @NonNull
    static MapResult<PlaceCandidate> parseNominatimReverseResponse(@Nullable String body) {
        if (body == null || body.trim().isEmpty()) {
            return MapResult.error(MapResult.Status.INVALID_RESPONSE,
                    "Nominatim returned an empty reverse response");
        }
        JsonElement root;
        try {
            root = JsonParser.parseString(body);
        } catch (RuntimeException e) {
            return MapResult.error(MapResult.Status.INVALID_RESPONSE,
                    "Malformed Nominatim JSON response");
        }
        if (root == null || !root.isJsonObject()) {
            return MapResult.error(MapResult.Status.INVALID_RESPONSE,
                    "Nominatim reverse response is not a JSON object");
        }
        PlaceCandidate candidate;
        try {
            candidate = parseNominatimPlace(root.getAsJsonObject());
        } catch (RuntimeException e) {
            candidate = null;
        }
        if (candidate == null) {
            return MapResult.error(MapResult.Status.NO_ROUTE, "No place found for coordinates");
        }
        return MapResult.success(candidate);
    }

    @NonNull
    @Override
    public MapResult<FetchedCorridor> fetchCorridorRoute(
            @NonNull PlaceCandidate origin,
            @NonNull PlaceCandidate destination) {
        try {
            // OSRM requires lon,lat order
            String osrmUrl = String.format(
                    Locale.US,
                    "%s/%.6f,%.6f;%.6f,%.6f?overview=full&geometries=polyline",
                    osrmBase,
                    origin.longitude, origin.latitude,
                    destination.longitude, destination.latitude);

            Request osrmRequest = new Request.Builder()
                    .url(osrmUrl)
                    .header("User-Agent", USER_AGENT)
                    .header("Accept", "application/json")
                    .get()
                    .build();
            if (isDevVerboseLogging()) {
                Log.d(TAG, "OSRM endpoint host=" + osrmRequest.url().host());
            }

            enforceRateLimit(osrmLock, false);
            String encodedPolyline;
            double distanceKm;
            // Raw OSRM driving duration from route/v1/driving (map baseline input, not a bus ETA).
            long durationSec;

            try (Response response = client.newCall(osrmRequest).execute()) {
                if (!response.isSuccessful()) {
                    MapResult<FetchedCorridor> error =
                            mapHttpError(response.code(), "OSRM route request failed");
                    logMapFailure("OSRM", error.status, error.httpStatusCode, error.errorMessage);
                    return error;
                }
                ResponseBody body = response.body();
                if (body == null) {
                    MapResult<FetchedCorridor> error = MapResult.error(
                            MapResult.Status.INVALID_RESPONSE, "OSRM response body is empty");
                    logMapFailure("OSRM", error.status, error.httpStatusCode, error.errorMessage);
                    return error;
                }
                JsonObject root = JsonParser.parseString(body.string()).getAsJsonObject();
                String code = root.has("code") ? root.get("code").getAsString() : "";
                if (isDevVerboseLogging()) {
                    Log.d(TAG, "OSRM HTTP=200, serviceCode=" + code);
                }
                if (!"Ok".equalsIgnoreCase(code) || !root.has("routes")) {
                    String serviceDetail = code.length() > 80
                            ? code.substring(0, 80) : code;
                    MapResult<FetchedCorridor> error =
                            MapResult.error(MapResult.Status.NO_ROUTE,
                                    "OSRM returned no route (service code: "
                                            + serviceDetail + ")");
                    logMapFailure("OSRM", error.status, 200, error.errorMessage);
                    return error;
                }
                JsonArray routes = root.getAsJsonArray("routes");
                if (routes.size() == 0) {
                    MapResult<FetchedCorridor> error =
                            MapResult.error(MapResult.Status.NO_ROUTE, "OSRM routes array empty");
                    logMapFailure("OSRM", error.status, 200, error.errorMessage);
                    return error;
                }
                if (!root.has("waypoints") || !root.get("waypoints").isJsonArray()) {
                    logMapFailure("OSRM", MapResult.Status.INVALID_RESPONSE, 200,
                            "OSRM response is missing waypoint data");
                    return MapResult.error(MapResult.Status.INVALID_RESPONSE,
                            "OSRM response is missing waypoint data");
                }
                JsonArray waypoints = root.getAsJsonArray("waypoints");
                if (waypoints.size() < 2) {
                    logMapFailure("OSRM", MapResult.Status.INVALID_RESPONSE, 200,
                            "OSRM response does not contain both endpoints");
                    return MapResult.error(MapResult.Status.INVALID_RESPONSE,
                            "OSRM response does not contain both endpoints");
                }
                for (int i = 0; i < 2; i++) {
                    JsonObject waypoint = waypoints.get(i).getAsJsonObject();
                    if (!waypoint.has("distance") || !waypoint.get("distance").isJsonPrimitive()) {
                        logMapFailure("OSRM", MapResult.Status.INVALID_RESPONSE, 200,
                                "OSRM response is missing waypoint snap distance");
                        return MapResult.error(MapResult.Status.INVALID_RESPONSE,
                                "OSRM response is missing waypoint snap distance");
                    }
                    double snapDistance = waypoint.get("distance").getAsDouble();
                    if (!Double.isFinite(snapDistance) || snapDistance < 0) {
                        logMapFailure("OSRM", MapResult.Status.INVALID_RESPONSE, 200,
                                "OSRM returned an invalid waypoint snap distance");
                        return MapResult.error(MapResult.Status.INVALID_RESPONSE,
                                "OSRM returned an invalid waypoint snap distance");
                    }
                    if (snapDistance > MAX_OSRM_WAYPOINT_SNAP_METERS) {
                        String endpoint = i == 0 ? "Origin" : "Destination";
                        String detail = endpoint + " location snaps "
                                + Math.round(snapDistance) + " m from a road";
                        logMapFailure("OSRM", MapResult.Status.NO_ROUTE, 200, detail);
                        return MapResult.error(MapResult.Status.NO_ROUTE,
                                detail + "; choose a location closer to the route");
                    }
                    if (isDevVerboseLogging()) {
                        Log.d(TAG, (i == 0 ? "OSRM origin" : "OSRM destination")
                                + " snap distance m=" + snapDistance);
                    }
                }
                JsonObject primaryRoute = routes.get(0).getAsJsonObject();
                if (!primaryRoute.has("geometry") || !primaryRoute.has("distance")
                        || !primaryRoute.has("duration")) {
                    logMapFailure("OSRM", MapResult.Status.INVALID_RESPONSE, 200,
                            "OSRM route is missing geometry, distance or duration");
                    return MapResult.error(MapResult.Status.INVALID_RESPONSE,
                            "OSRM route is missing geometry, distance or duration");
                }
                encodedPolyline = primaryRoute.get("geometry").getAsString();
                double distanceMeters = primaryRoute.get("distance").getAsDouble();
                double durationSeconds = primaryRoute.get("duration").getAsDouble();
                if (!Double.isFinite(distanceMeters) || distanceMeters <= 0
                        || !Double.isFinite(durationSeconds) || durationSeconds <= 0
                        || encodedPolyline == null || encodedPolyline.trim().isEmpty()) {
                    logMapFailure("OSRM", MapResult.Status.INVALID_RESPONSE, 200,
                            "OSRM returned invalid route geometry, distance or duration");
                    return MapResult.error(MapResult.Status.INVALID_RESPONSE,
                            "OSRM returned invalid route geometry, distance or duration");
                }
                distanceKm = distanceMeters / 1000.0;
                // Keep the raw driving duration as an input; bus timing is derived later.
                durationSec = Math.round(durationSeconds);
            }

            List<LatLngPoint> polylinePoints = PolylineCodec.decode(encodedPolyline);
            if (polylinePoints.size() < 2) {
                logMapFailure("OSRM", MapResult.Status.NO_ROUTE, 200,
                        "Decoded route geometry contains fewer than two points");
                return MapResult.error(MapResult.Status.NO_ROUTE, "Decoded polyline has < 2 points");
            }
            if (isDevVerboseLogging()) {
                Log.d(TAG, "OSRM route accepted; geometry points=" + polylinePoints.size()
                        + ", distance km=" + distanceKm + ", duration sec=" + durationSec);
            }

            // Fetch OSM stop candidates along the route geometry. A failure here is
            // returned as a typed error: the corridor must not be silently degraded
            // to a route that has only the origin and destination.
            MapResult<StopDiscoveryData> stopsResult = queryOverpassAlongPolyline(polylinePoints);
            if (!stopsResult.isSuccess() || stopsResult.data == null) {
                logMapFailure("Overpass", stopsResult.status,
                        stopsResult.httpStatusCode, stopsResult.errorMessage);
                return MapResult.error(
                        stopsResult.status == MapResult.Status.SUCCESS
                                ? MapResult.Status.INVALID_RESPONSE
                                : stopsResult.status,
                        stopsResult.errorMessage != null
                                ? stopsResult.errorMessage
                                : "Stop retrieval failed");
            }
            RouteStopMatcher.MatchResult matchResult = RouteStopMatcher.matchWithStats(
                    origin, destination, polylinePoints, distanceKm, durationSec,
                    stopsResult.data.candidates);
            List<CorridorStop> orderedStops = matchResult.orderedStops;
            if (isDevVerboseLogging()) {
                Log.d(TAG, "Overpass primary stage raw elements="
                        + stopsResult.data.primaryRawElementCount
                        + ", parsed primary candidates="
                        + stopsResult.data.parsedPrimaryCandidateCount);
                Log.d(TAG, "Overpass enrichment stage stop-area relations="
                        + stopsResult.data.stopAreaRelationCount
                        + ", referenced members=" + stopsResult.data.referencedRelationMemberCount
                        + ", returned members=" + stopsResult.data.returnedRelationMemberCount
                        + ", parsed relation candidates="
                        + stopsResult.data.parsedRelationCandidateCount
                        + (stopsResult.data.relationEnrichmentWarning == null
                        ? "" : ", warning=" + stopsResult.data.relationEnrichmentWarning));
                Log.d(TAG, "Corridor matching complete; merged candidates="
                        + stopsResult.data.candidates.size()
                        + ", matched route stops=" + matchResult.matchedRouteStopCount
                        + ", rejected off-route=" + matchResult.rejectedOffRouteCount
                        + ", deduplicated=" + matchResult.deduplicatedCount
                        + ", final ordered stops=" + orderedStops.size());
            }

            return MapResult.success(new FetchedCorridor(
                    origin,
                    destination,
                    encodedPolyline,
                    polylinePoints,
                    distanceKm,
                    durationSec,
                    orderedStops,
                    OSM_ATTRIBUTION,
                    stopsResult.data.relationEnrichmentWarning));
        } catch (IOException e) {
            if (isTimeoutOrInterrupted(e)) {
                logMapFailure("Map services", MapResult.Status.TIMEOUT, 0,
                        "Request timed out or was interrupted");
                return MapResult.error(MapResult.Status.TIMEOUT, "Map route request timed out");
            }
            logMapFailure("Map services", MapResult.Status.NETWORK_OFFLINE, 0,
                    e.getClass().getSimpleName());
            return MapResult.error(MapResult.Status.NETWORK_OFFLINE, "Map network request failed");
        } catch (Exception e) {
            Log.e(TAG, "OSRM response parsing failed; status="
                    + MapResult.Status.INVALID_RESPONSE + ", HTTP=200, exception="
                    + e.getClass().getSimpleName());
            return MapResult.error(MapResult.Status.INVALID_RESPONSE,
                    "Map service response could not be parsed");
        }
    }

    @NonNull
    @Override
    public MapResult<List<CorridorStop>> fetchNearbyStops(double lat, double lon, int radiusMeters) {
        if (radiusMeters <= 0) {
            return MapResult.error(MapResult.Status.INVALID_INPUT, "Radius must be positive");
        }
        String filter = String.format(
                Locale.US, "around:%d,%.6f,%.6f", radiusMeters, lat, lon);
        String query = buildOverpassPrimaryStopQuery(filter);

        MapResult<List<OverpassStop>> result = executeOverpassQuery(query);
        if (!result.isSuccess() || result.data == null) {
            return MapResult.error(result.status, result.errorMessage);
        }
        List<OverpassStop> deduped = GeoMath.deduplicateStops(result.data, DEDUP_RADIUS_METERS);
        List<CorridorStop> stops = new ArrayList<>();
        for (int i = 0; i < deduped.size(); i++) {
            OverpassStop s = deduped.get(i);
            double distKm = GeoMath.haversineMeters(lat, lon, s.getLatitude(), s.getLongitude()) / 1000.0;
            stops.add(new CorridorStop(
                    s.stopId,
                    s.getName(),
                    GeoMath.suggestStopCode(s.getName(), s.getStopType()),
                    s.getStopType(),
                    s.getStopType() != StopType.PASSING_STOP,
                    s.getLatitude(),
                    s.getLongitude(),
                    i,
                    distKm,
                    0L,
                    s.source));
        }
        return MapResult.success(stops);
    }

    /**
     * Builds the primary stop-discovery query from explicitly tagged nodes and ways.
     *
     * <p>The {@code filter} argument is either an {@code around:radius,lat,lon} clause
     * or an Overpass {@code south,west,north,east} bounding box.</p>
     */
    public static String buildOverpassStopQuery(String filter) {
        return buildOverpassPrimaryStopQuery(filter);
    }

    public static String buildOverpassPrimaryStopQuery(String filter) {
        StringBuilder sb = new StringBuilder();
        sb.append("[out:json][timeout:25];(");
        sb.append("node[\"highway\"=\"bus_stop\"](").append(filter).append(");");
        sb.append("node[\"public_transport\"=\"platform\"](").append(filter).append(");");
        sb.append("node[\"public_transport\"=\"stop_position\"](").append(filter).append(");");
        sb.append("node[\"amenity\"=\"bus_station\"](").append(filter).append(");");
        sb.append("node[\"highway\"=\"platform\"](").append(filter).append(");");
        sb.append("way[\"highway\"=\"bus_stop\"](").append(filter).append(");");
        sb.append("way[\"public_transport\"=\"platform\"](").append(filter).append(");");
        sb.append("way[\"public_transport\"=\"stop_position\"](").append(filter).append(");");
        sb.append("way[\"amenity\"=\"bus_station\"](").append(filter).append(");");
        sb.append("way[\"highway\"=\"platform\"](").append(filter).append(");");
        sb.append(");out body center;");
        return sb.toString();
    }

    public static String buildOverpassStopAreaEnrichmentQuery(String filter) {
        StringBuilder sb = new StringBuilder();
        sb.append("[out:json][timeout:25];");
        sb.append("relation[\"public_transport\"=\"stop_area\"](")
                .append(filter).append(")->.areas;");
        sb.append("(.areas;");
        for (String role : STOP_AREA_MEMBER_ROLES) {
            sb.append("node(r.areas:\"").append(role).append("\");");
            sb.append("way(r.areas:\"").append(role).append("\");");
        }
        sb.append(");out body center;");
        return sb.toString();
    }

    /**
     * Constructs an Overpass bounding box in required South,West,North,East order.
     */
    public static String buildOverpassBoundingBoxFilter(
            double minLat, double minLon, double maxLat, double maxLon) {
        return String.format(Locale.US, "%.5f,%.5f,%.5f,%.5f",
                minLat, minLon, maxLat, maxLon);
    }

    private MapResult<StopDiscoveryData> queryOverpassAlongPolyline(List<LatLngPoint> polyline) {
        double minLat = Double.MAX_VALUE;
        double maxLat = -Double.MAX_VALUE;
        double minLon = Double.MAX_VALUE;
        double maxLon = -Double.MAX_VALUE;

        for (LatLngPoint pt : polyline) {
            if (pt.latitude < minLat) minLat = pt.latitude;
            if (pt.latitude > maxLat) maxLat = pt.latitude;
            if (pt.longitude < minLon) minLon = pt.longitude;
            if (pt.longitude > maxLon) maxLon = pt.longitude;
        }

        if (minLat == Double.MAX_VALUE || minLon == Double.MAX_VALUE) {
            return MapResult.error(MapResult.Status.INVALID_INPUT, "Route polyline has no points");
        }

        minLat -= BBOX_PADDING_DEG;
        maxLat += BBOX_PADDING_DEG;
        minLon -= BBOX_PADDING_DEG;
        maxLon += BBOX_PADDING_DEG;

        String filter = buildOverpassBoundingBoxFilter(minLat, minLon, maxLat, maxLon);
        if (isDevVerboseLogging()) {
            Log.d(TAG, "Overpass search bounding box prepared");
        }
        String primaryQuery = buildOverpassPrimaryStopQuery(filter);
        if (isDevVerboseLogging()) {
            Log.d(TAG, "Overpass query stage=primary stop discovery");
        }
        MapResult<OverpassResponseData> primary =
                executeOverpassQueryData(primaryQuery, "primary");
        if (!primary.isSuccess() || primary.data == null) {
            return propagateError(primary);
        }

        String enrichmentQuery = buildOverpassStopAreaEnrichmentQuery(filter);
        if (isDevVerboseLogging()) {
            Log.d(TAG, "Overpass query stage=stop-area enrichment");
        }
        MapResult<OverpassResponseData> enrichment =
                executeOverpassQueryData(enrichmentQuery, "stop-area enrichment");
        return combineStopDiscovery(primary, enrichment);
    }

    static MapResult<StopDiscoveryData> combineStopDiscovery(
            MapResult<OverpassResponseData> primary,
            MapResult<OverpassResponseData> enrichment) {
        if (!primary.isSuccess() || primary.data == null) {
            return propagateError(primary);
        }
        OverpassResponseData primaryData = primary.data;
        if (!enrichment.isSuccess() || enrichment.data == null) {
            String detail = enrichment.errorMessage == null
                    ? "unspecified enrichment failure" : enrichment.errorMessage;
            if (enrichment.httpStatusCode > 0) {
                detail += " (HTTP " + enrichment.httpStatusCode + ")";
            }
            String warning = "Stop-area enrichment failed after primary discovery: " + detail;
            return MapResult.success(new StopDiscoveryData(
                    new ArrayList<>(primaryData.candidates),
                    primaryData.rawElementCount,
                    primaryData.candidates.size(),
                    0,
                    0,
                    0,
                    0,
                    warning));
        }

        OverpassResponseData enrichmentData = enrichment.data;
        Map<String, OverpassStop> merged = new LinkedHashMap<>();
        for (OverpassStop stop : primaryData.candidates) {
            merged.put(stop.stopId, stop);
        }
        for (OverpassStop stop : enrichmentData.candidates) {
            OverpassStop existing = merged.get(stop.stopId);
            if (existing == null) {
                merged.put(stop.stopId, stop);
            } else {
                String source = existing.source;
                if (!source.contains(stop.source)) {
                    source = source + ", " + stop.source;
                }
                merged.put(stop.stopId, new OverpassStop(
                        existing.stopId,
                        existing.name,
                        existing.latitude,
                        existing.longitude,
                        existing.stopType,
                        source,
                        existing.osmRef));
            }
        }
        return MapResult.success(new StopDiscoveryData(
                new ArrayList<>(merged.values()),
                primaryData.rawElementCount,
                primaryData.candidates.size(),
                enrichmentData.stopAreaRelationCount,
                enrichmentData.referencedRelationMemberCount,
                enrichmentData.returnedRelationMemberCount,
                enrichmentData.candidates.size(),
                null));
    }

    private static <T> MapResult<T> propagateError(MapResult<?> result) {
        return MapResult.error(
                result.status,
                result.httpStatusCode,
                result.errorMessage,
                result.retryAfterSeconds,
                result.diagnosticMessage);
    }

    /**
     * Executes a raw Overpass query.
     *
     * <p>This method never throws for transport failures: HTTP errors, timeouts,
     * rate limits and malformed responses are returned as typed
     * {@link MapResult} errors instead of an ordinary empty result.</p>
     */
    @NonNull
    private MapResult<List<OverpassStop>> executeOverpassQuery(@NonNull String overpassQl) {
        MapResult<OverpassResponseData> result =
                executeOverpassQueryData(overpassQl, "primary");
        if (!result.isSuccess() || result.data == null) {
            return propagateError(result);
        }
        return MapResult.success(result.data.candidates);
    }

    @NonNull
    private MapResult<OverpassResponseData> executeOverpassQueryData(
            @NonNull String overpassQl,
            @NonNull String queryStage) {
        String endpoint = overpassEndpoint();
        for (int attempt = 1; attempt <= OVERPASS_MAX_ATTEMPTS; attempt++) {
            MapResult<OverpassResponseData> result =
                    executeOverpassQueryOnce(endpoint, overpassQl, queryStage);
            int code = result.httpStatusCode;
            if (isDevVerboseLogging()) {
                Log.d(TAG, "Overpass stage=" + queryStage + ", attempt=" + attempt
                        + ", HTTP=" + code + ", status=" + result.status
                        + (result.errorMessage == null ? "" : ", error=" + result.errorMessage));
            }
            if (!isRetryableOverpassFailure(result) || attempt == OVERPASS_MAX_ATTEMPTS) {
                return result;
            }
            try {
                long delayMs = result.retryAfterSeconds > 0
                        ? Math.min(30_000L, result.retryAfterSeconds * 1000L)
                        : 1000L * (1L << (attempt - 1));
                Thread.sleep(delayMs);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return MapResult.error(MapResult.Status.TIMEOUT,
                        "Overpass request was interrupted");
            }
        }
        return MapResult.error(MapResult.Status.SERVER_ERROR, "Overpass request failed");
    }

    static boolean isRetryableOverpassFailure(@NonNull MapResult<?> result) {
        int code = result.httpStatusCode;
        if (code == 502 || code == 503 || code == 504) {
            return true;
        }
        if (result.status == MapResult.Status.TIMEOUT && code == 200) {
            return true;
        }
        if (result.status != MapResult.Status.SERVER_ERROR || code != 200
                || result.errorMessage == null) {
            return false;
        }
        return result.errorMessage.startsWith("Overpass database/server failure")
                || result.errorMessage.startsWith("Overpass query timed out");
    }

    @NonNull
    private MapResult<OverpassResponseData> executeOverpassQueryOnce(
            @NonNull String endpoint,
            @NonNull String overpassQl,
            @NonNull String queryStage) {
        FormBody formBody = new FormBody.Builder()
                .add("data", overpassQl)
                .build();

        Request request = new Request.Builder()
                .url(endpoint)
                .header("User-Agent", USER_AGENT)
                .header("Accept", "application/json")
                .header("Content-Type", "application/x-www-form-urlencoded; charset=utf-8")
                .post(formBody)
                .build();
        if (isDevVerboseLogging()) {
            Log.d(TAG, "Overpass stage=" + queryStage
                    + ", endpoint host=" + request.url().host());
        }

        OkHttpClient overpassClient = client.newBuilder()
                .connectTimeout(15, TimeUnit.SECONDS)
                .readTimeout(45, TimeUnit.SECONDS)
                .writeTimeout(20, TimeUnit.SECONDS)
                .callTimeout(60, TimeUnit.SECONDS)
                .build();

        try (Response response = overpassClient.newCall(request).execute()) {
            int httpCode = response.code();
            if (!response.isSuccessful()) {
                int retryAfterSeconds = parseRetryAfter(response.header("Retry-After"));
                String errorBody = "";
                ResponseBody body = response.body();
                if (body != null) {
                    try {
                        errorBody = body.string();
                    } catch (IOException bodyReadError) {
                        Log.w(TAG, "Overpass HTTP error body could not be read; HTTP="
                                + httpCode);
                    }
                }
                MapResult<OverpassResponseData> error =
                        mapOverpassHttpError(httpCode, retryAfterSeconds, errorBody);
                logOverpassResult(queryStage, request.url().host(), httpCode,
                        response.header("Content-Type"), error.status,
                        error.errorMessage, error.diagnosticMessage);
                return error;
            }
            ResponseBody body = response.body();
            if (body == null) {
                MapResult<OverpassResponseData> error = MapResult.error(
                        MapResult.Status.INVALID_RESPONSE, httpCode,
                        "Overpass response body is empty");
                logOverpassResult(queryStage, request.url().host(), httpCode,
                        response.header("Content-Type"), error.status,
                        error.errorMessage, error.diagnosticMessage);
                return error;
            }
            String content;
            try {
                content = body.string();
            } catch (IOException e) {
                if (isOverpassTimeout(e)) {
                    return MapResult.error(MapResult.Status.TIMEOUT, httpCode,
                            "Overpass response timed out");
                }
                return MapResult.error(MapResult.Status.NETWORK_OFFLINE, httpCode,
                        "Failed to read Overpass response");
            }
            if (content == null || content.trim().isEmpty()) {
                MapResult<OverpassResponseData> error = MapResult.error(
                        MapResult.Status.INVALID_RESPONSE, httpCode,
                        "Overpass returned an empty successful response");
                logOverpassResult(queryStage, request.url().host(), httpCode,
                        response.header("Content-Type"), error.status,
                        error.errorMessage, error.diagnosticMessage);
                return error;
            }
            MapResult<OverpassResponseData> parsed =
                    parseOverpassResponseData(content, response.header("Content-Type"), httpCode);
            int retryAfterSeconds = parseRetryAfter(response.header("Retry-After"));
            if (parsed.status == MapResult.Status.SERVER_ERROR && retryAfterSeconds > 0) {
                parsed = MapResult.error(parsed.status, parsed.httpStatusCode,
                        parsed.errorMessage, retryAfterSeconds, parsed.diagnosticMessage);
            }
            logOverpassResult(queryStage, request.url().host(), httpCode,
                    response.header("Content-Type"), parsed.status,
                    parsed.errorMessage, parsed.diagnosticMessage);
            if (isDevVerboseLogging() && parsed.isSuccess()) {
                Log.d(TAG, "Overpass stage=" + queryStage + " parsed; raw elements="
                        + parsed.data.rawElementCount
                        + ", stop-area relations=" + parsed.data.stopAreaRelationCount
                        + ", referenced members=" + parsed.data.referencedRelationMemberCount
                        + ", returned members=" + parsed.data.returnedRelationMemberCount
                        + ", parsed stop candidates=" + parsed.data.candidates.size());
            }
            return parsed;
        } catch (InterruptedIOException e) {
            return MapResult.error(MapResult.Status.TIMEOUT, 0,
                    "Overpass request timed out");
        } catch (IOException e) {
            return MapResult.error(MapResult.Status.NETWORK_OFFLINE, 0,
                    "Overpass network request failed");
        }
    }

    @NonNull
    static MapResult<List<OverpassStop>> parseOverpassResponseBody(
            @Nullable String content,
            @Nullable String contentType,
            int httpStatusCode) {
        MapResult<OverpassResponseData> result =
                parseOverpassResponseData(content, contentType, httpStatusCode);
        if (!result.isSuccess() || result.data == null) {
            return propagateError(result);
        }
        return MapResult.success(result.data.candidates);
    }

    @NonNull
    static MapResult<OverpassResponseData> parseOverpassResponseData(
            @Nullable String content,
            @Nullable String contentType,
            int httpStatusCode) {
        if (content == null || content.trim().isEmpty()) {
            return MapResult.error(MapResult.Status.INVALID_RESPONSE, httpStatusCode,
                    "Overpass returned an empty successful response");
        }
        String trimmed = content.trim();
        String normalizedContentType = contentType == null
                ? "" : contentType.toLowerCase(Locale.ROOT);
        if (trimmed.startsWith("<") || normalizedContentType.contains("text/html")
                || normalizedContentType.contains("application/xml")
                || normalizedContentType.contains("text/xml")) {
            return overpassRemarkError(trimmed, httpStatusCode);
        }

        JsonObject root;
        try {
            JsonElement element = JsonParser.parseString(content);
            if (!element.isJsonObject()) {
                throw new IllegalStateException("Overpass response is not a JSON object");
            }
            root = element.getAsJsonObject();
        } catch (Exception e) {
            return MapResult.error(MapResult.Status.INVALID_RESPONSE, httpStatusCode,
                    "Malformed Overpass JSON response");
        }
        if (root.has("remark")) {
            JsonElement remarkElement = root.get("remark");
            String remark = remarkElement != null && remarkElement.isJsonPrimitive()
                    ? remarkElement.getAsString() : "Overpass returned a non-text error remark";
            return overpassRemarkError(remark, httpStatusCode);
        }
        if (!root.has("elements") || !root.get("elements").isJsonArray()) {
            return MapResult.error(MapResult.Status.INVALID_RESPONSE, httpStatusCode,
                    "Overpass response does not contain an elements array");
        }

        JsonArray elements = root.getAsJsonArray("elements");
        Map<String, List<String>> relationMemberSources = new LinkedHashMap<>();
        Map<String, List<String>> relationMemberNames = new LinkedHashMap<>();
        Set<String> expectedRelationMemberRefs = new HashSet<>();
        Set<String> returnedElementRefs = new HashSet<>();
        int stopAreaRelationCount = 0;
        for (JsonElement element : elements) {
            if (!element.isJsonObject()) {
                continue;
            }
            JsonObject relation = element.getAsJsonObject();
            if (relation.has("type") && relation.has("id")) {
                returnedElementRefs.add(
                        relation.get("type").getAsString() + "/" + relation.get("id").getAsLong());
            }
            if (!isStopAreaRelation(relation)) {
                continue;
            }
            stopAreaRelationCount++;
            if (!relation.has("members") || !relation.get("members").isJsonArray()) {
                continue;
            }
            long relationId = relation.has("id") ? relation.get("id").getAsLong() : 0L;
            JsonObject relationTags = relation.getAsJsonObject("tags");
            String relationName = extractStopName(relationTags);
            for (JsonElement memberElement : relation.getAsJsonArray("members")) {
                if (!memberElement.isJsonObject()) {
                    continue;
                }
                JsonObject member = memberElement.getAsJsonObject();
                if (!member.has("type") || !member.has("ref")) {
                    continue;
                }
                String type = member.get("type").getAsString();
                long ref = member.get("ref").getAsLong();
                String role = member.has("role") ? member.get("role").getAsString() : "";
                if (!isStopAreaMemberRole(role)) {
                    continue;
                }
                String refKey = type + "/" + ref;
                expectedRelationMemberRefs.add(refKey);
                List<String> sources = relationMemberSources.get(refKey);
                if (sources == null) {
                    sources = new ArrayList<>();
                    relationMemberSources.put(refKey, sources);
                }
                String source = "stop_area relation #" + relationId
                        + (role.isEmpty() ? "" : " (" + role + ")");
                if (!sources.contains(source)) {
                    sources.add(source);
                }
                if (relationName != null) {
                    List<String> names = relationMemberNames.get(refKey);
                    if (names == null) {
                        names = new ArrayList<>();
                        relationMemberNames.put(refKey, names);
                    }
                    if (!names.contains(relationName)) {
                        names.add(relationName);
                    }
                }
            }
        }

        List<OverpassStop> list = new ArrayList<>();
        for (JsonElement elem : elements) {
            if (!elem.isJsonObject()) {
                continue;
            }
            try {
                JsonObject object = elem.getAsJsonObject();
                String refKey = object.has("type") && object.has("id")
                        ? object.get("type").getAsString() + "/" + object.get("id").getAsLong()
                        : "";
                List<String> sources = relationMemberSources.get(refKey);
                List<String> names = relationMemberNames.get(refKey);
                boolean relationMember = sources != null && !sources.isEmpty();
                OverpassStop stop = parseOverpassElement(object, relationMember, sources, names);
                if (stop != null) {
                    list.add(stop);
                }
            } catch (RuntimeException ignored) {
                // Skip malformed individual elements; usable elements remain.
            }
        }
        Set<String> returnedRelationMemberRefs = new HashSet<>(expectedRelationMemberRefs);
        returnedRelationMemberRefs.retainAll(returnedElementRefs);
        return MapResult.success(new OverpassResponseData(
                list,
                elements.size(),
                stopAreaRelationCount,
                expectedRelationMemberRefs.size(),
                returnedRelationMemberRefs.size()));
    }

    private static MapResult<OverpassResponseData> overpassRemarkError(
            @NonNull String remark,
            int httpStatusCode) {
        String lowerRemark = remark.toLowerCase(Locale.ROOT);
        MapResult.Status status;
        String prefix;
        if (lowerRemark.contains("timed out") || lowerRemark.contains("timeout")) {
            status = MapResult.Status.TIMEOUT;
            prefix = "Overpass query timed out";
        } else if (lowerRemark.contains("out of memory")
                || lowerRemark.contains("memory limit")
                || lowerRemark.contains("memory exhausted")
                || lowerRemark.contains("maxsize")) {
            status = MapResult.Status.SERVER_ERROR;
            prefix = "Overpass memory exhaustion";
        } else if (lowerRemark.contains("database")
                || lowerRemark.contains("runtime error")
                || lowerRemark.contains("dispatcher")
                || lowerRemark.contains("server error")
                || lowerRemark.contains("exception")) {
            status = MapResult.Status.SERVER_ERROR;
            prefix = "Overpass database/server failure";
        } else {
            status = MapResult.Status.SERVER_ERROR;
            prefix = "Overpass query failed";
        }
        String userExcerpt = sanitizeOverpassRemark(remark, MAX_USER_REMARK_CHARS);
        String verboseExcerpt = sanitizeOverpassRemark(remark, MAX_VERBOSE_REMARK_CHARS);
        String message = prefix + ": " + userExcerpt + " (HTTP " + httpStatusCode + ")";
        String diagnostic = prefix + ": " + verboseExcerpt;
        return MapResult.error(status, httpStatusCode, message, 0, diagnostic);
    }

    @NonNull
    static String sanitizeOverpassRemark(@NonNull String remark, int maxChars) {
        String withoutTags = remark.replaceAll("(?s)<[^>]*>", " ");
        withoutTags = withoutTags.replaceAll(
                "(?<![\\w.])[-+]?\\d{1,3}\\.\\d{3,}(?![\\w.])", "[coordinate]");
        StringBuilder safe = new StringBuilder(withoutTags.length());
        for (int i = 0; i < withoutTags.length(); i++) {
            char character = withoutTags.charAt(i);
            safe.append(Character.isISOControl(character) ? ' ' : character);
        }
        String normalized = safe.toString()
                .replace("&nbsp;", " ")
                .replace("&amp;", "&")
                .replaceAll("\\s+", " ")
                .trim();
        int limit = Math.max(0, maxChars);
        return normalized.length() > limit
                ? normalized.substring(0, limit).trim()
                : normalized;
    }

    private static boolean isStopAreaRelation(@NonNull JsonObject relation) {
        if (!relation.has("type") || !"relation".equals(relation.get("type").getAsString())
                || !relation.has("tags") || !relation.get("tags").isJsonObject()) {
            return false;
        }
        JsonObject tags = relation.getAsJsonObject("tags");
        return tags.has("public_transport")
                && "stop_area".equalsIgnoreCase(tags.get("public_transport").getAsString());
    }

    private static boolean isStopAreaMemberRole(@Nullable String role) {
        if (role == null) {
            return false;
        }
        String normalized = role.trim().toLowerCase(Locale.ROOT);
        for (String allowedRole : STOP_AREA_MEMBER_ROLES) {
            if (normalized.equals(allowedRole)) {
                return true;
            }
        }
        return false;
    }

    private void logOverpassResult(
            @NonNull String queryStage,
            @NonNull String endpointHost,
            int httpStatusCode,
            @Nullable String contentType,
            @NonNull MapResult.Status status,
            @Nullable String errorMessage,
            @Nullable String diagnosticMessage) {
        String line = "Overpass stage=" + queryStage
                + ", host=" + endpointHost
                + ", HTTP=" + httpStatusCode
                + ", contentType=" + sanitizeContentType(contentType)
                + ", result=" + status
                + (errorMessage == null ? "" : ", detail=" + errorMessage);
        if (status == MapResult.Status.SUCCESS) {
            if (isDevVerboseLogging()) {
                Log.d(TAG, line);
            }
        } else {
            Log.w(TAG, line);
            if (isDevVerboseLogging() && diagnosticMessage != null
                    && !diagnosticMessage.equals(errorMessage)) {
                Log.d(TAG, "Overpass stage=" + queryStage
                        + " sanitized diagnostic=" + diagnosticMessage);
            }
        }
    }

    private void logMapFailure(
            @NonNull String service,
            @NonNull MapResult.Status status,
            int httpStatusCode,
            @Nullable String detail) {
        Log.w(TAG, service + " failed; status=" + status
                + ", HTTP=" + httpStatusCode
                + (detail == null ? "" : ", detail=" + detail));
    }

    @NonNull
    static <T> MapResult<T> mapOverpassHttpError(int httpCode, int retryAfterSeconds) {
        return mapOverpassHttpError(httpCode, retryAfterSeconds, null);
    }

    @NonNull
    static <T> MapResult<T> mapOverpassHttpError(
            int httpCode,
            int retryAfterSeconds,
            @Nullable String responseBody) {
        String message;
        MapResult.Status status;
        if (httpCode == 406) {
            status = MapResult.Status.HTTP_NOT_ACCEPTABLE;
            message = "Overpass rejected this request";
        } else if (httpCode == 403 || httpCode == 429) {
            status = MapResult.Status.RATE_LIMITED;
            message = httpCode == 429
                    ? "Overpass rate limit reached"
                    : "Overpass access was denied";
        } else {
            status = MapResult.Status.SERVER_ERROR;
            message = "Overpass query failed";
        }
        message += " with HTTP " + httpCode;
        String excerpt = responseBody == null
                ? "" : sanitizeOverpassRemark(responseBody, MAX_USER_REMARK_CHARS);
        String diagnostic = responseBody == null
                ? null : sanitizeOverpassRemark(responseBody, MAX_VERBOSE_REMARK_CHARS);
        if (!excerpt.isEmpty()) {
            message += ": " + excerpt;
        }
        return MapResult.error(status, httpCode, message, retryAfterSeconds, diagnostic);
    }

    @NonNull
    private static String sanitizeContentType(@Nullable String contentType) {
        if (contentType == null) {
            return "unknown";
        }
        String value = contentType.replaceAll("[^A-Za-z0-9._+;= /-]", "");
        return value.length() > 80 ? value.substring(0, 80) : value;
    }

    private static boolean isTimeoutOrInterrupted(IOException e) {
        // SocketTimeoutException extends InterruptedIOException; OkHttp call timeouts and
        // interrupted/cancelled requests also surface as InterruptedIOException.
        if (e instanceof InterruptedIOException) {
            return true;
        }
        String name = e.getClass().getName();
        return name.contains("SocketTimeout") || name.contains("Timeout");
    }

    private static boolean isOverpassTimeout(IOException e) {
        return isTimeoutOrInterrupted(e);
    }

    private static int parseRetryAfter(@Nullable String value) {
        if (value == null || value.trim().isEmpty()) {
            return 0;
        }
        try {
            return Math.max(0, Integer.parseInt(value.trim()));
        } catch (NumberFormatException ignored) {
            return 0;
        }
    }

    /**
     * Converts a single Overpass element into an {@link OverpassStop}.
     * Nodes use their own coordinates; ways use the Overpass center.
     * Relations are not converted to candidates from their centroid.
     */
    private static OverpassStop parseOverpassElement(
            JsonObject obj,
            boolean relationMember,
            @Nullable List<String> relationSources,
            @Nullable List<String> relationNames) {
        if (!obj.has("id") || !obj.has("type")) {
            return null;
        }
        long id = obj.get("id").getAsLong();
        String elementType = obj.get("type").getAsString();
        if (!"node".equals(elementType) && !"way".equals(elementType)) {
            return null;
        }

        double lat = 0.0;
        double lon = 0.0;
        boolean hasCoords = false;
        if (obj.has("lat") && obj.has("lon")) {
            lat = obj.get("lat").getAsDouble();
            lon = obj.get("lon").getAsDouble();
            hasCoords = true;
        } else if (obj.has("center") && obj.get("center").isJsonObject()) {
            JsonObject center = obj.getAsJsonObject("center");
            if (center.has("lat") && center.has("lon")) {
                lat = center.get("lat").getAsDouble();
                lon = center.get("lon").getAsDouble();
                hasCoords = true;
            }
        }
        if (!hasCoords || !Double.isFinite(lat) || !Double.isFinite(lon)
                || lat < -90.0 || lat > 90.0 || lon < -180.0 || lon > 180.0) {
            return null;
        }

        JsonObject tags = obj.has("tags") && obj.get("tags").isJsonObject()
                ? obj.getAsJsonObject("tags")
                : null;
        if (!hasStopCandidateTags(tags) && !relationMember) {
            return null;
        }
        String name = extractStopName(tags);
        if (name == null && relationNames != null && !relationNames.isEmpty()) {
            name = relationNames.get(0);
        }
        if (name == null) {
            name = "Unnamed bus stop";
        }
        StopType type = classifyStopType(name, tags);

        String stopId = "osm_" + elementType + "_" + id;
        String source = relationMember && relationSources != null
                ? "OSM " + String.join(", ", relationSources)
                : "OSM";
        return new OverpassStop(stopId, name, lat, lon, type, source, elementType + "/" + id);
    }

    private static boolean hasStopCandidateTags(@Nullable JsonObject tags) {
        if (tags == null) {
            return false;
        }
        return hasTag(tags, "highway", "bus_stop")
                || hasTag(tags, "public_transport", "platform")
                || hasTag(tags, "public_transport", "stop_position")
                || hasTag(tags, "amenity", "bus_station")
                || hasTag(tags, "highway", "platform");
    }

    private static boolean hasTag(
            @NonNull JsonObject tags,
            @NonNull String key,
            @NonNull String value) {
        return tags.has(key) && value.equalsIgnoreCase(tags.get(key).getAsString());
    }

    @Nullable
    private static PlaceCandidate parseNominatimPlace(JsonObject obj) {
        if (!obj.has("lat") || !obj.has("lon")
                || !obj.get("lat").isJsonPrimitive() || !obj.get("lon").isJsonPrimitive()) {
            return null;
        }
        double lat;
        double lon;
        try {
            lat = Double.parseDouble(obj.get("lat").getAsString());
            lon = Double.parseDouble(obj.get("lon").getAsString());
        } catch (RuntimeException e) {
            return null;
        }
        if (!GeoMath.isValidCoordinate(lat, lon)) {
            return null;
        }
        String placeId = obj.has("osm_id")
                ? "osm_" + obj.get("osm_id").getAsString()
                : "osm_" + lat + "_" + lon;
        String displayName = obj.has("display_name") && obj.get("display_name").isJsonPrimitive()
                ? obj.get("display_name").getAsString().trim() : "";
        String rawName = obj.has("name") && obj.get("name").isJsonPrimitive()
                ? obj.get("name").getAsString().trim() : "";
        if (displayName.isEmpty() && rawName.isEmpty()) {
            return null;
        }
        String shortName = !rawName.isEmpty() ? rawName : firstSegment(displayName);
        if (shortName.isEmpty()) {
            return null;
        }

        String typeTag = obj.has("type") ? obj.get("type").getAsString() : "";
        String category = obj.has("category") ? obj.get("category").getAsString() : "";
        StopType stopType = classifyNominatimStopType(shortName, displayName, category, typeTag);
        String code = GeoMath.suggestStopCode(shortName, stopType);

        return new PlaceCandidate(placeId, displayName, shortName, lat, lon, stopType, code);
    }

    private static String firstSegment(String displayName) {
        if (displayName == null || displayName.isEmpty()) {
            return "Stop";
        }
        int comma = displayName.indexOf(',');
        return comma > 0 ? displayName.substring(0, comma).trim() : displayName;
    }

    @Nullable
    private static String extractStopName(@Nullable JsonObject tags) {
        if (tags != null) {
            String[] nameTags = {
                    "name", "name:ml", "name:en", "official_name", "short_name", "loc_name"
            };
            for (String tag : nameTags) {
                if (tags.has(tag) && tags.get(tag).isJsonPrimitive()) {
                    String value = tags.get(tag).getAsString().trim();
                    if (!value.isEmpty()) {
                        return value;
                    }
                }
            }
        }
        return null;
    }

    private static StopType classifyStopType(String name, @Nullable JsonObject tags) {
        String lower = name.toLowerCase(Locale.ROOT);
        if (tags != null && tags.has("amenity") && "bus_station".equalsIgnoreCase(tags.get("amenity").getAsString())) {
            return StopType.STAND;
        }
        if (lower.contains("bus stand") || lower.contains("ksrtc")
                || lower.contains("private stand") || lower.contains("depot")
                || lower.contains("bus station")) {
            return StopType.STAND;
        }
        if (lower.contains("junction") || lower.endsWith(" jn") || lower.contains("town")) {
            return StopType.MAJOR_HUB;
        }
        return StopType.PASSING_STOP;
    }

    private static StopType classifyNominatimStopType(String shortName, String displayName, String category, String typeTag) {
        String combined = (shortName + " " + displayName).toLowerCase(Locale.ROOT);
        if ("bus_station".equalsIgnoreCase(typeTag) || combined.contains("bus stand")
                || combined.contains("ksrtc") || combined.contains("private stand")
                || combined.contains("depot")) {
            return StopType.STAND;
        }
        if ("town".equalsIgnoreCase(typeTag) || "city".equalsIgnoreCase(typeTag)
                || "suburb".equalsIgnoreCase(typeTag) || combined.contains("junction")) {
            return StopType.MAJOR_HUB;
        }
        if ("bus_stop".equalsIgnoreCase(typeTag) || "highway".equalsIgnoreCase(category)) {
            return StopType.PASSING_STOP;
        }
        return StopType.MAJOR_HUB;
    }

    private void enforceRateLimit(Object lock, boolean isNominatim)
            throws InterruptedIOException {
        synchronized (lock) {
            long now = System.currentTimeMillis();
            long last = isNominatim ? lastNominatimCallMs : lastOsrmCallMs;
            long waitMs = MIN_REQUEST_INTERVAL_MS - (now - last);
            if (waitMs > 0) {
                try {
                    Thread.sleep(waitMs);
                } catch (InterruptedException ignored) {
                    Thread.currentThread().interrupt();
                    throw new InterruptedIOException(
                            "Interrupted while waiting for map service rate limit");
                }
            }
            long updated = System.currentTimeMillis();
            if (isNominatim) {
                lastNominatimCallMs = updated;
            } else {
                lastOsrmCallMs = updated;
            }
        }
    }

    private static <T> MapResult<T> mapHttpError(int httpCode, String message) {
        if (httpCode == 403 || httpCode == 429) {
            return MapResult.error(MapResult.Status.RATE_LIMITED, httpCode, message + " (HTTP " + httpCode + ")");
        }
        return MapResult.error(MapResult.Status.SERVER_ERROR, httpCode, message + " (HTTP " + httpCode + ")");
    }
}
