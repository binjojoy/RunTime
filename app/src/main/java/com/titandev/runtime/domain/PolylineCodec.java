package com.titandev.runtime.domain;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Google Encoded Polyline (precision 1e5 / polyline5) encoder and decoder.
 */
public final class PolylineCodec {

    private PolylineCodec() {
    }

    public static List<LatLngPoint> decode(String encoded) {
        if (encoded == null || encoded.isEmpty()) {
            return Collections.emptyList();
        }
        List<LatLngPoint> points = new ArrayList<>();
        int index = 0;
        int len = encoded.length();
        int lat = 0;
        int lng = 0;

        while (index < len) {
            int b;
            int shift = 0;
            int result = 0;
            do {
                if (index >= len) {
                    return points;
                }
                b = encoded.charAt(index++) - 63;
                result |= (b & 0x1f) << shift;
                shift += 5;
            } while (b >= 0x20);
            int dlat = ((result & 1) != 0) ? ~(result >> 1) : (result >> 1);
            lat += dlat;

            shift = 0;
            result = 0;
            do {
                if (index >= len) {
                    return points;
                }
                b = encoded.charAt(index++) - 63;
                result |= (b & 0x1f) << shift;
                shift += 5;
            } while (b >= 0x20);
            int dlng = ((result & 1) != 0) ? ~(result >> 1) : (result >> 1);
            lng += dlng;

            points.add(new LatLngPoint(lat / 1e5, lng / 1e5));
        }
        return points;
    }

    public static String encode(List<LatLngPoint> points) {
        if (points == null || points.isEmpty()) {
            return "";
        }
        StringBuilder result = new StringBuilder();
        long prevLat = 0;
        long prevLng = 0;

        for (LatLngPoint point : points) {
            long lat = Math.round(point.latitude * 1e5);
            long lng = Math.round(point.longitude * 1e5);

            encodeSignedValue(lat - prevLat, result);
            encodeSignedValue(lng - prevLng, result);

            prevLat = lat;
            prevLng = lng;
        }
        return result.toString();
    }

    private static void encodeSignedValue(long value, StringBuilder out) {
        long sgn = value < 0 ? ~(value << 1) : (value << 1);
        while (sgn >= 0x20) {
            out.append((char) ((0x20 | (sgn & 0x1f)) + 63));
            sgn >>= 5;
        }
        out.append((char) (sgn + 63));
    }
}
