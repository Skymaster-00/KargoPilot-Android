package com.kargopilot.app;

import org.junit.Test;
import static org.junit.Assert.*;
import org.json.*;
import java.util.*;

public class Ship24ApiTest {
    @Test public void sendsTrackingNumberAndPostalCodeAndNormalizesResponse() throws Exception {
        List<String> endpoints = new ArrayList<>();
        JSONObject shipment = new JSONObject().put("number", "TEST9999").put("postalCode", "34000");
        JSONObject result = Ship24Api.get(shipment, "apik_test_123456", (endpoint, key, request) -> {
            endpoints.add(endpoint);
            assertEquals("apik_test_123456", key);
            assertEquals("TEST9999", request.getString("trackingNumber"));
            assertEquals("34000", request.getString("destinationPostCode"));
            return new JSONObject().put("data", new JSONObject().put("trackings", new JSONArray().put(
                    new JSONObject()
                            .put("shipment", new JSONObject()
                                    .put("statusMilestone", "out_for_delivery")
                                    .put("delivery", new JSONObject().put("estimatedDeliveryDate", "2026-12-10T18:00:00Z")))
                            .put("couriers", new JSONArray().put(new JSONObject().put("courierCode", "yurtici").put("name", "Yurtiçi Kargo")))
                            .put("events", new JSONArray()
                                    .put(new JSONObject().put("occurrenceDatetime", "2026-12-08T08:00:00Z").put("status", "Transfer merkezinde").put("location", "Ankara"))
                                    .put(new JSONObject().put("occurrenceDatetime", "2026-12-08T12:00:00Z").put("status", "Dağıtıma çıktı").put("location", "İstanbul"))
                                    .put(new JSONObject().put("occurrenceDatetime", "2026-12-08T12:00:00Z").put("status", "Dağıtıma çıktı").put("location", "İstanbul")))
            )));
        });

        assertEquals(Collections.singletonList("trackers/track"), endpoints);
        assertEquals("Ship24", result.getString("source"));
        assertEquals("OutForDelivery", result.getString("status"));
        assertEquals("Yurtiçi Kargo", result.getString("providerName"));
        assertEquals(2, result.getJSONArray("events").length());
        assertEquals("Dağıtıma çıktı", result.getJSONArray("events").getJSONObject(0).getString("description"));
        assertEquals("2026-12-10T18:00:00Z", result.getJSONObject("eta").getString("from"));
        assertFalse(result.getJSONArray("events").getJSONObject(0).has("lat"));
    }

    @Test public void mapsAllShip24MilestonesAndEmptyTrackingsSafely() throws Exception {
        assertEquals("InfoReceived", TrackingData.mapShip24Milestone("info_received"));
        assertEquals("InTransit", TrackingData.mapShip24Milestone("in_transit"));
        assertEquals("AvailableForPickup", TrackingData.mapShip24Milestone("available_for_pickup"));
        assertEquals("OutForDelivery", TrackingData.mapShip24Milestone("out_for_delivery"));
        assertEquals("Delivered", TrackingData.mapShip24Milestone("delivered"));
        assertEquals("DeliveryFailure", TrackingData.mapShip24Milestone("failed_attempt"));
        assertEquals("DeliveryFailure", TrackingData.mapShip24Milestone("delivery_attempt_failed"));
        assertEquals("Exception", TrackingData.mapShip24Milestone("exception"));
        assertEquals("NotFound", TrackingData.mapShip24Milestone("pending"));
        assertEquals("NotFound", TrackingData.mapShip24Milestone(null));

        JSONObject empty = TrackingData.normalizeShip24(new JSONObject().put("data", new JSONObject().put("trackings", new JSONArray())), 555L);
        assertEquals("Ship24", empty.getString("source"));
        assertEquals("NotFound", empty.getString("status"));
        assertEquals(0, empty.getJSONArray("events").length());
        assertTrue(empty.getString("message").contains("Ship24"));
    }

    @Test public void extractsValidationErrorAndFallsBackToPerCallEndpointOn403() throws Exception {
        String extracted = Ship24Api.extractErrorMessage("{\"errors\":[{\"code\":\"validation_error\",\"message\":\"trackingNumber must be valid\"}]}");
        assertEquals("validation_error: trackingNumber must be valid", extracted);

        List<String> calls = new ArrayList<>();
        JSONObject result = Ship24Api.get(new JSONObject().put("number", "TEST9999"), "apik_test_123456", (endpoint, key, request) -> {
            calls.add(endpoint);
            if (endpoint.equals("trackers/track")) throw new TrackingApi.Failure(403, "no_active_subscription");
            return new JSONObject().put("data", new JSONObject().put("trackings", new JSONArray().put(
                    new JSONObject().put("shipment", new JSONObject().put("statusMilestone", "in_transit"))
                            .put("events", new JSONArray())
            )));
        });
        assertEquals(Arrays.asList("trackers/track", "tracking/search"), calls);
        assertEquals("InTransit", result.getString("status"));
    }
}
