package com.titandev.runtime.data.map;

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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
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

    private static volatile OkHttpClient sharedClient;

    private final AppPreferences preferences;
    private final OkHttpClient client;
    private final Gson gson;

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

    @NonNull
    private static String serviceBase(@NonNull String path, @NonNull String productionBase) {
        String localBase = localOsmBaseUrl();
        return localBase == null ? productionBase : localBase + "/" + path;
    }

    @NonNull
    private String overpassEndpoint() {
        String localBase = localOsmBaseUrl();
        return localBase == null
                ? preferences.getOverpassMirrorUrl()
                : localBase + "/overpass/api/interpreter";
    }

    public OsmMapProvider(@NonNull AppPreferences preferences) {
        this.preferences = preferences;
        this.client = getSharedClient();
        this.gson = new Gson();
    }

    private static OkHttpClient getSharedClient() {
        if (sharedClient == null) {
            synchronized (OsmMapProvider.class) {
                if (sharedClient == null) {
                    sharedClient = new OkHttpClient.Builder()
                            .connectTimeout(15, TimeUnit.SECONDS)
                            .readTimeout(20, TimeUnit.SECONDS)
                            .writeTimeout(15, TimeUnit.SECONDS)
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
            StringBuilder url = new StringBuilder(NOMINATIM_BASE)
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
                if (body == null) {
                    return MapResult.error(MapResult.Status.SERVER_ERROR, "Empty Nominatim response");
                }
                JsonArray array = JsonParser.parseString(body.string()).getAsJsonArray();
                List<PlaceCandidate> results = new ArrayList<>();
                for (JsonElement element : array) {
                    PlaceCandidate candidate = parseNominatimPlace(element.getAsJsonObject());
                    if (candidate != null) {
                        results.add(candidate);
                    }
                }
                searchCache.put(cacheKey, Collections.unmodifiableList(new ArrayList<>(results)));
                return MapResult.success(results);
            }
        } catch (IOException e) {
            if (isOverpassTimeout(e)) {
                return MapResult.error(MapResult.Status.TIMEOUT, "Map service request timed out");
            }
            return MapResult.error(MapResult.Status.NETWORK_OFFLINE, e.getMessage());
        } catch (Exception e) {
            return MapResult.error(MapResult.Status.SERVER_ERROR, e.getMessage());
        }
    }

    @NonNull
    @Override
    public MapResult<PlaceCandidate> reverseGeocodeStand(double lat, double lon) {
        try {
            String url = String.format(
                    Locale.US,
                    "%s/reverse?format=jsonv2&addressdetails=1&extratags=1&lat=%.6f&lon=%.6f",
                    NOMINATIM_BASE,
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
                if (body == null) {
                    return MapResult.error(MapResult.Status.SERVER_ERROR, "Empty reverse response");
                }
                JsonObject obj = JsonParser.parseString(body.string()).getAsJsonObject();
                PlaceCandidate candidate = parseNominatimPlace(obj);
                if (candidate == null) {
                    return MapResult.error(MapResult.Status.NO_ROUTE, "No place found for coordinates");
                }
                return MapResult.success(candidate);
            }
        } catch (IOException e) {
            if (isOverpassTimeout(e)) {
                return MapResult.error(MapResult.Status.TIMEOUT, "Map service request timed out");
            }
            return MapResult.error(MapResult.Status.NETWORK_OFFLINE, e.getMessage());
        } catch (Exception e) {
            return MapResult.error(MapResult.Status.SERVER_ERROR, e.getMessage());
        }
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
                    OSRM_BASE,
                    origin.longitude, origin.latitude,
                    destination.longitude, destination.latitude);

            Request osrmRequest = new Request.Builder()
                    .url(osrmUrl)
                    .header("User-Agent", USER_AGENT)
                    .header("Accept", "application/json")
                    .get()
                    .build();

            enforceRateLimit(osrmLock, false);
            String encodedPolyline;
            double distanceKm;
            long durationSec;

            try (Response response = client.newCall(osrmRequest).execute()) {
                if (!response.isSuccessful()) {
                    return mapHttpError(response.code(), "OSRM route request failed");
                }
                ResponseBody body = response.body();
                if (body == null) {
                    return MapResult.error(MapResult.Status.SERVER_ERROR, "Empty OSRM response");
                }
                JsonObject root = JsonParser.parseString(body.string()).getAsJsonObject();
                String code = root.has("code") ? root.get("code").getAsString() : "";
                if (!"Ok".equalsIgnoreCase(code) || !root.has("routes")) {
                    return MapResult.error(MapResult.Status.NO_ROUTE, "OSRM returned no route");
                }
                JsonArray routes = root.getAsJsonArray("routes");
                if (routes.size() == 0) {
                    return MapResult.error(MapResult.Status.NO_ROUTE, "OSRM routes array empty");
                }
                if (!root.has("waypoints") || !root.get("waypoints").isJsonArray()) {
                    return MapResult.error(MapResult.Status.INVALID_RESPONSE,
                            "OSRM response is missing waypoint data");
                }
                JsonArray waypoints = root.getAsJsonArray("waypoints");
                if (waypoints.size() < 2) {
                    return MapResult.error(MapResult.Status.INVALID_RESPONSE,
                            "OSRM response does not contain both endpoints");
                }
                for (int i = 0; i < 2; i++) {
                    JsonObject waypoint = waypoints.get(i).getAsJsonObject();
                    if (!waypoint.has("distance") || !waypoint.get("distance").isJsonPrimitive()) {
                        return MapResult.error(MapResult.Status.INVALID_RESPONSE,
                                "OSRM response is missing waypoint snap distance");
                    }
                    double snapDistance = waypoint.get("distance").getAsDouble();
                    if (!Double.isFinite(snapDistance) || snapDistance < 0) {
                        return MapResult.error(MapResult.Status.INVALID_RESPONSE,
                                "OSRM returned an invalid waypoint snap distance");
                    }
                    if (snapDistance > MAX_OSRM_WAYPOINT_SNAP_METERS) {
                        String endpoint = i == 0 ? "Origin" : "Destination";
                        return MapResult.error(MapResult.Status.NO_ROUTE,
                                endpoint + " location snaps " + Math.round(snapDistance)
                                        + " m from a road; choose a location closer to the route");
                    }
                }
                JsonObject primaryRoute = routes.get(0).getAsJsonObject();
                if (!primaryRoute.has("geometry") || !primaryRoute.has("distance")
                        || !primaryRoute.has("duration")) {
                    return MapResult.error(MapResult.Status.INVALID_RESPONSE,
                            "OSRM route is missing geometry, distance or duration");
                }
                encodedPolyline = primaryRoute.get("geometry").getAsString();
                double distanceMeters = primaryRoute.get("distance").getAsDouble();
                double durationSeconds = primaryRoute.get("duration").getAsDouble();
                if (!Double.isFinite(distanceMeters) || distanceMeters <= 0
                        || !Double.isFinite(durationSeconds) || durationSeconds <= 0
                        || encodedPolyline == null || encodedPolyline.trim().isEmpty()) {
                    return MapResult.error(MapResult.Status.INVALID_RESPONSE,
                            "OSRM returned invalid route geometry, distance or duration");
                }
                distanceKm = distanceMeters / 1000.0;
                durationSec = Math.round(durationSeconds);
            }

            List<LatLngPoint> polylinePoints = PolylineCodec.decode(encodedPolyline);
            if (polylinePoints.size() < 2) {
                return MapResult.error(MapResult.Status.NO_ROUTE, "Decoded polyline has < 2 points");
            }

            // Fetch OSM stop candidates along the route geometry. A failure here is
            // returned as a typed error: the corridor must not be silently degraded
            // to a route that has only the origin and destination.
            MapResult<List<OverpassStop>> stopsResult = queryOverpassAlongPolyline(polylinePoints);
            if (!stopsResult.isSuccess() || stopsResult.data == null) {
                return MapResult.error(
                        stopsResult.status == MapResult.Status.SUCCESS
                                ? MapResult.Status.INVALID_RESPONSE
                                : stopsResult.status,
                        stopsResult.errorMessage != null
                                ? stopsResult.errorMessage
                                : "Stop retrieval failed");
            }
            List<CorridorStop> orderedStops = RouteStopMatcher.match(
                    origin, destination, polylinePoints, distanceKm, durationSec, stopsResult.data);

            return MapResult.success(new FetchedCorridor(
                    origin,
                    destination,
                    encodedPolyline,
                    polylinePoints,
                    distanceKm,
                    durationSec,
                    orderedStops,
                    OSM_ATTRIBUTION));
        } catch (IOException e) {
            if (isOverpassTimeout(e)) {
                return MapResult.error(MapResult.Status.TIMEOUT, "Map route request timed out");
            }
            return MapResult.error(MapResult.Status.NETWORK_OFFLINE, e.getMessage());
        } catch (Exception e) {
            return MapResult.error(MapResult.Status.SERVER_ERROR, e.getMessage());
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
        String query = buildOverpassStopQuery(filter);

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
     * Builds an Overpass query that collects bus-stop candidates from all relevant
     * OSM representations: nodes and ways tagged as bus stops / platforms /
     * bus stations / stop positions, plus public_transport stop-area relations
     * and route=bus relations.
     *
     * <p>The {@code filter} argument is either an {@code around:radius,lat,lon} clause
     * or an Overpass {@code south,west,north,east} bounding box.</p>
     */
    public static String buildOverpassStopQuery(String filter) {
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
        sb.append("relation[\"public_transport\"=\"stop_area\"](").append(filter).append(");");
        sb.append(");>;out body center;");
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

    private MapResult<List<OverpassStop>> queryOverpassAlongPolyline(List<LatLngPoint> polyline) {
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
        String query = buildOverpassStopQuery(filter);
        return executeOverpassQuery(query);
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
        String endpoint = overpassEndpoint();
        for (int attempt = 1; attempt <= OVERPASS_MAX_ATTEMPTS; attempt++) {
            MapResult<List<OverpassStop>> result = executeOverpassQueryOnce(endpoint, overpassQl);
            int code = result.httpStatusCode;
            boolean retryable = code == 502 || code == 503 || code == 504;
            if (!retryable || attempt == OVERPASS_MAX_ATTEMPTS) {
                return result;
            }
            try {
                long delayMs = result.retryAfterSeconds > 0
                        ? Math.min(30_000L, result.retryAfterSeconds * 1000L)
                        : 500L * (1L << (attempt - 1));
                Thread.sleep(delayMs);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return MapResult.error(MapResult.Status.TIMEOUT,
                        "Overpass request was interrupted");
            }
        }
        return MapResult.error(MapResult.Status.SERVER_ERROR, "Overpass request failed");
    }

    @NonNull
    private MapResult<List<OverpassStop>> executeOverpassQueryOnce(
            @NonNull String endpoint,
            @NonNull String overpassQl) {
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

        OkHttpClient overpassClient = client.newBuilder()
                .connectTimeout(15, TimeUnit.SECONDS)
                .readTimeout(45, TimeUnit.SECONDS)
                .writeTimeout(20, TimeUnit.SECONDS)
                .callTimeout(60, TimeUnit.SECONDS)
                .build();

        try (Response response = overpassClient.newCall(request).execute()) {
            int httpCode = response.code();
            if (!response.isSuccessful()) {
                String retryMessage = httpCode == 429
                        ? "Overpass rate limit reached"
                        : "Overpass query failed";
                MapResult.Status status = httpCode == 429 || httpCode == 403
                        ? MapResult.Status.RATE_LIMITED
                        : MapResult.Status.SERVER_ERROR;
                if (httpCode == 406) {
                    status = MapResult.Status.INVALID_RESPONSE;
                    retryMessage = "Overpass rejected the query";
                }
                int retryAfterSeconds = parseRetryAfter(response.header("Retry-After"));
                return MapResult.error(status, httpCode,
                        retryMessage + " with HTTP " + httpCode, retryAfterSeconds);
            }
            ResponseBody body = response.body();
            if (body == null) {
                return MapResult.error(MapResult.Status.INVALID_RESPONSE, httpCode,
                        "Overpass response body is empty");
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
                return MapResult.error(MapResult.Status.INVALID_RESPONSE, httpCode,
                        "Overpass returned an empty successful response");
            }
            JsonObject root;
            try {
                JsonElement element = JsonParser.parseString(content);
                if (!element.isJsonObject()) {
                    throw new IllegalStateException("Overpass response is not a JSON object");
                }
                root = element.getAsJsonObject();
            } catch (Exception e) {
                return MapResult.error(MapResult.Status.INVALID_RESPONSE, httpCode,
                        "Malformed Overpass response");
            }
            if (!root.has("elements") || !root.get("elements").isJsonArray()) {
                return MapResult.error(MapResult.Status.INVALID_RESPONSE, httpCode,
                        "Overpass response does not contain an elements array");
            }
            JsonArray elements = root.getAsJsonArray("elements");
            List<OverpassStop> list = new ArrayList<>();
            for (JsonElement elem : elements) {
                if (!elem.isJsonObject()) {
                    continue;
                }
                try {
                    OverpassStop stop = parseOverpassElement(elem.getAsJsonObject());
                    if (stop != null) {
                        list.add(stop);
                    }
                } catch (RuntimeException ignored) {
                    // Skip malformed individual elements; usable elements remain.
                }
            }
            return MapResult.success(list);
        } catch (InterruptedIOException e) {
            return MapResult.error(MapResult.Status.TIMEOUT, 0,
                    "Overpass request timed out");
        } catch (IOException e) {
            return MapResult.error(MapResult.Status.NETWORK_OFFLINE, 0,
                    "Overpass network request failed");
        }
    }

    private static boolean isOverpassTimeout(IOException e) {
        String name = e.getClass().getName();
        return name.contains("SocketTimeout") || name.contains("Timeout");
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
     * Nodes use their own coordinates. Ways use their own geometry or center.
     * Relations are not converted to candidates from their centroid.
     */
    private static OverpassStop parseOverpassElement(JsonObject obj) {
        long id = obj.has("id") ? obj.get("id").getAsLong() : 0L;
        String elementType = obj.has("type") ? obj.get("type").getAsString() : "node";

        double lat = 0.0;
        double lon = 0.0;
        boolean hasCoords = false;
        if (obj.has("lat") && obj.has("lon")) {
            lat = obj.get("lat").getAsDouble();
            lon = obj.get("lon").getAsDouble();
            hasCoords = true;
        } else if ("way".equals(elementType)
                && obj.has("geometry") && obj.get("geometry").isJsonArray()) {
            JsonArray geometry = obj.getAsJsonArray("geometry");
            double latSum = 0.0;
            double lonSum = 0.0;
            int coordinateCount = 0;
            for (JsonElement pointElement : geometry) {
                if (!pointElement.isJsonObject()) {
                    continue;
                }
                JsonObject point = pointElement.getAsJsonObject();
                if (!point.has("lat") || !point.has("lon")) {
                    continue;
                }
                double pointLat = point.get("lat").getAsDouble();
                double pointLon = point.get("lon").getAsDouble();
                if (Double.isFinite(pointLat) && Double.isFinite(pointLon)) {
                    latSum += pointLat;
                    lonSum += pointLon;
                    coordinateCount++;
                }
            }
            if (coordinateCount > 0) {
                lat = latSum / coordinateCount;
                lon = lonSum / coordinateCount;
                hasCoords = true;
            }
        } else if (obj.has("center") && obj.get("center").isJsonObject()) {
            JsonObject center = obj.getAsJsonObject("center");
            if (center.has("lat") && center.has("lon")) {
                lat = center.get("lat").getAsDouble();
                lon = center.get("lon").getAsDouble();
                hasCoords = true;
            }
        }
        if ("relation".equals(elementType)) {
            return null;
        }
        if (!hasCoords || !Double.isFinite(lat) || !Double.isFinite(lon)
                || lat < -90.0 || lat > 90.0 || lon < -180.0 || lon > 180.0) {
            return null;
        }

        JsonObject tags = obj.has("tags") && obj.get("tags").isJsonObject()
                ? obj.getAsJsonObject("tags")
                : null;
        String name = extractStopName(tags, id);
        StopType type = classifyStopType(name, tags);

        String stopId = "osm_" + elementType + "_" + id;
        String source = "OSM";
        if ("relation".equals(elementType)) {
            source = "OSM relation #" + id;
        }
        return new OverpassStop(stopId, name, lat, lon, type, source, elementType + "/" + id);
    }

    private PlaceCandidate parseNominatimPlace(JsonObject obj) {
        if (!obj.has("lat") || !obj.has("lon")) {
            return null;
        }
        double lat = Double.parseDouble(obj.get("lat").getAsString());
        double lon = Double.parseDouble(obj.get("lon").getAsString());
        String placeId = obj.has("osm_id")
                ? "osm_" + obj.get("osm_id").getAsString()
                : "osm_" + lat + "_" + lon;
        String displayName = obj.has("display_name") ? obj.get("display_name").getAsString() : "";
        String shortName = obj.has("name") && !obj.get("name").getAsString().isEmpty()
                ? obj.get("name").getAsString()
                : firstSegment(displayName);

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

    private static String extractStopName(@Nullable JsonObject tags, long osmId) {
        if (tags != null) {
            if (tags.has("name") && !tags.get("name").getAsString().trim().isEmpty()) {
                return tags.get("name").getAsString().trim();
            }
            if (tags.has("name:en") && !tags.get("name:en").getAsString().trim().isEmpty()) {
                return tags.get("name:en").getAsString().trim();
            }
        }
        return "Bus Stop #" + osmId;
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

    private void enforceRateLimit(Object lock, boolean isNominatim) {
        synchronized (lock) {
            long now = System.currentTimeMillis();
            long last = isNominatim ? lastNominatimCallMs : lastOsrmCallMs;
            long waitMs = MIN_REQUEST_INTERVAL_MS - (now - last);
            if (waitMs > 0) {
                try {
                    Thread.sleep(waitMs);
                } catch (InterruptedException ignored) {
                    Thread.currentThread().interrupt();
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
