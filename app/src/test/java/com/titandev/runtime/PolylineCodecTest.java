package com.titandev.runtime;

import com.titandev.runtime.domain.LatLngPoint;
import com.titandev.runtime.domain.PolylineCodec;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class PolylineCodecTest {

    @Test
    public void encodeDecodeRoundtrip_preservesLatLonOrderAndPrecision() {
        List<LatLngPoint> original = Arrays.asList(
                new LatLngPoint(10.10760, 76.35160),
                new LatLngPoint(10.15180, 76.39210),
                new LatLngPoint(10.22050, 76.44020)
        );

        String encoded = PolylineCodec.encode(original);
        List<LatLngPoint> decoded = PolylineCodec.decode(encoded);

        assertEquals(original.size(), decoded.size());
        for (int i = 0; i < original.size(); i++) {
            assertEquals(original.get(i).latitude, decoded.get(i).latitude, 1e-5);
            assertEquals(original.get(i).longitude, decoded.get(i).longitude, 1e-5);
        }
    }

    @Test
    public void decode_emptyOrNull_returnsEmptyList() {
        assertTrue(PolylineCodec.decode("").isEmpty());
        assertTrue(PolylineCodec.decode(null).isEmpty());
        assertEquals("", PolylineCodec.encode(Collections.emptyList()));
    }
}
