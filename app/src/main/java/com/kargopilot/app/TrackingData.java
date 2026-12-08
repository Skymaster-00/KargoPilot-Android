package com.kargopilot.app;

import org.json.*;
import java.util.*;
import java.text.SimpleDateFormat;

/** Pure normalization; no network, UI, credentials or fabricated coordinates. */
public final class TrackingData {
    private TrackingData() {}

    public static String identity(JSONObject shipment) {
        return shipment.optString("carrier") + "|" + shipment.optString("number") + "|" + shipment.optString("postalCode") + "|" + shipment.optString("phoneLast4");
    }

    public static String baseIdentity(JSONObject shipment) {
        return shipment.optString("carrier") + "|" + shipment.optString("number");
    }

    public static boolean extraFieldsChanged(String previousIdentity, JSONObject shipment) {
        if (previousIdentity == null || previousIdentity.isEmpty()) return false;
        String base = baseIdentity(shipment) + "|";
        if (!previousIdentity.startsWith(base)) return false;
        return !previousIdentity.equals(identity(shipment));
    }

    public static JSONObject normalize(JSONObject accepted, long now) throws JSONException {
        JSONObject info = accepted.optJSONObject("track_info");
        if (info == null) throw new JSONException("Tracking information is not ready");
        JSONObject result = new JSONObject();
        result.put("source", "17TRACK");
        result.put("carrierCode", accepted.optInt("carrier"));
        result.put("status", info.optJSONObject("latest_status") == null ? "NotFound" : info.getJSONObject("latest_status").optString("status", "NotFound"));
        result.put("syncedAt", now);
        JSONArray providers = info.optJSONObject("tracking") == null ? null : info.getJSONObject("tracking").optJSONArray("providers");
        List<JSONObject> events = new ArrayList<>();
        String providerName = "";
        if (providers != null) for (int i = 0; i < providers.length(); i++) {
            JSONObject provider = providers.optJSONObject(i); if (provider == null) continue;
            JSONObject details = provider.optJSONObject("provider");
            if (details != null && providerName.isEmpty()) providerName = details.optString("name", "");
            JSONArray items = provider.optJSONArray("events");
            if (items != null) for (int j = 0; j < items.length(); j++) { JSONObject item = items.optJSONObject(j); if (item != null) events.add(event(item)); }
        }
        JSONObject latest = info.optJSONObject("latest_event");
        if (latest != null) events.add(event(latest));
        Collections.sort(events, (a, b) -> Long.compare(timeMillis(b.optString("time")), timeMillis(a.optString("time"))));
        Set<String> seen = new HashSet<>(); JSONArray normalized = new JSONArray();
        for (JSONObject event : events) {
            String key = event.optString("time") + "|" + event.optString("description") + "|" + event.optString("location");
            if (seen.add(key) && normalized.length() < 120) normalized.put(event);
        }
        result.put("events", normalized);
        result.put("providerName", providerName);
        JSONObject eta = info.optJSONObject("time_metrics") == null ? null : info.getJSONObject("time_metrics").optJSONObject("estimated_delivery_date");
        if (eta != null) result.put("eta", new JSONObject().put("from", string(eta, "from")).put("to", string(eta, "to")).put("source", string(eta, "source")));
        return result;
    }

    public static String mapShip24Milestone(String milestone) {
        if (milestone == null) return "NotFound";
        switch (milestone.trim().toLowerCase(Locale.US)) {
            case "info_received": return "InfoReceived";
            case "in_transit": return "InTransit";
            case "available_for_pickup": return "AvailableForPickup";
            case "out_for_delivery": return "OutForDelivery";
            case "delivered": return "Delivered";
            case "failed_attempt":
            case "delivery_attempt_failed": return "DeliveryFailure";
            case "exception": return "Exception";
            default: return "NotFound";
        }
    }

    public static JSONObject normalizeShip24(JSONObject response, long now) throws JSONException {
        JSONObject data = response.optJSONObject("data");
        JSONArray trackings = data == null ? response.optJSONArray("trackings") : data.optJSONArray("trackings");
        if (trackings == null || trackings.length() == 0) {
            return new JSONObject()
                    .put("source", "Ship24")
                    .put("status", "NotFound")
                    .put("syncedAt", now)
                    .put("events", new JSONArray())
                    .put("providerName", "")
                    .put("message", "Ship24 henüz bu gönderi için hareket bulamadı. Biraz sonra tekrar yenile.");
        }
        JSONObject tracking = trackings.getJSONObject(0);
        JSONObject shipment = tracking.optJSONObject("shipment");
        String milestone = shipment == null ? "" : string(shipment, "statusMilestone");
        String providerName = "";
        JSONArray couriers = tracking.optJSONArray("couriers");
        if (couriers != null && couriers.length() > 0) {
            JSONObject firstCourier = couriers.optJSONObject(0);
            if (firstCourier != null) {
                providerName = string(firstCourier, "name");
                if (providerName.isEmpty()) providerName = string(firstCourier, "courierCode");
            }
        }
        List<JSONObject> events = new ArrayList<>();
        JSONArray rawEvents = tracking.optJSONArray("events");
        if (rawEvents != null) {
            for (int i = 0; i < rawEvents.length(); i++) {
                JSONObject raw = rawEvents.optJSONObject(i);
                if (raw == null) continue;
                String time = string(raw, "occurrenceDatetime");
                if (time.isEmpty()) time = string(raw, "datetime");
                String desc = string(raw, "status");
                if (desc.isEmpty()) desc = string(raw, "statusCode");
                String loc = string(raw, "location");
                if (providerName.isEmpty()) providerName = string(raw, "courierCode");
                if (milestone.isEmpty()) milestone = string(raw, "statusMilestone");
                events.add(new JSONObject().put("time", time).put("description", desc).put("location", loc));
            }
        }
        Collections.sort(events, (a, b) -> Long.compare(timeMillis(b.optString("time")), timeMillis(a.optString("time"))));
        Set<String> seen = new HashSet<>();
        JSONArray normalized = new JSONArray();
        for (JSONObject ev : events) {
            String key = ev.optString("time") + "|" + ev.optString("description") + "|" + ev.optString("location");
            if (seen.add(key) && normalized.length() < 120) normalized.put(ev);
        }
        JSONObject result = new JSONObject();
        result.put("source", "Ship24");
        result.put("status", mapShip24Milestone(milestone));
        result.put("syncedAt", now);
        result.put("events", normalized);
        result.put("providerName", providerName);
        if (shipment != null) {
            JSONObject delivery = shipment.optJSONObject("delivery");
            String est = delivery == null ? "" : string(delivery, "estimatedDeliveryDate");
            if (!est.isEmpty()) {
                result.put("eta", new JSONObject().put("from", est).put("to", "").put("source", "Ship24"));
            }
        }
        return result;
    }

    private static JSONObject event(JSONObject raw) throws JSONException {
        JSONObject translated = raw.optJSONObject("description_translation");
        String description = translated == null ? "" : string(translated, "description");
        if (description.isEmpty()) description = string(raw, "description");
        JSONObject event = new JSONObject().put("time", string(raw, "time_utc")).put("description", description).put("location", string(raw, "location"));
        if (event.optString("time").isEmpty()) event.put("time", string(raw, "time_iso"));
        JSONObject address = raw.optJSONObject("address");
        if (address != null) {
            if (event.optString("location").isEmpty()) {
                List<String> parts = new ArrayList<>();
                for (String field : new String[]{"city", "state", "country"}) {
                    String value = string(address, field);
                    if (!value.isEmpty() && !parts.contains(value)) parts.add(value);
                }
                StringBuilder location = new StringBuilder();
                for (String part : parts) { if (location.length() > 0) location.append(", "); location.append(part); }
                event.put("location", location.toString());
            }
            JSONObject coords = address.optJSONObject("coordinates");
            if (coords != null && !coords.isNull("latitude") && !coords.isNull("longitude")) {
                double lat = coords.optDouble("latitude", Double.NaN), lon = coords.optDouble("longitude", Double.NaN);
                if (!Double.isNaN(lat) && !Double.isNaN(lon) && Math.abs(lat) <= 90 && Math.abs(lon) <= 180) event.put("lat", lat).put("lon", lon);
            }
        }
        return event;
    }

    private static String string(JSONObject object, String key) { return object.isNull(key) ? "" : object.optString(key, ""); }

    static long timeMillis(String value) {
        try {
            if (value.length() < 19) return 0;
            String zone = "GMT";
            java.util.regex.Matcher match = java.util.regex.Pattern.compile("([+-][0-9]{2}):?([0-9]{2})$").matcher(value);
            if (match.find()) zone = "GMT" + match.group(1) + ":" + match.group(2);
            SimpleDateFormat format = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US);
            format.setLenient(false);
            format.setTimeZone(TimeZone.getTimeZone(zone));
            Date parsed = format.parse(value.substring(0, 19));
            return parsed == null ? 0 : parsed.getTime();
        } catch (Exception invalid) { return 0; }
    }

    public static String fingerprint(JSONObject snapshot) {
        StringBuilder value = new StringBuilder(snapshot.optString("status"));
        JSONArray events = snapshot.optJSONArray("events");
        if (events != null) for (int i = 0; i < events.length(); i++) {
            JSONObject e = events.optJSONObject(i);
            if (e != null) value.append('|').append(e.optString("time")).append('|').append(e.optString("description")).append('|').append(e.optString("location"));
        }
        return value.toString();
    }

    public static boolean changed(JSONObject previous, JSONObject next) {
        if (next == null || !next.optString("error").isEmpty() || next.optString("status").equals("NotFound")) return false;
        return previous == null || !fingerprint(previous).equals(fingerprint(next));
    }

    public static boolean isImportantStatus(String status) {
        if (status == null) return false;
        switch (status) {
            case "OutForDelivery":
            case "AvailableForPickup":
            case "Delivered":
            case "DeliveryFailure":
            case "Exception":
                return true;
            default:
                return false;
        }
    }

    public static boolean inQuietHours(int hourOfDay, boolean enabled, int startHour, int endHour) {
        if (!enabled) return false;
        if (startHour == endHour) return false;
        if (startHour > endHour) return hourOfDay >= startHour || hourOfDay < endHour;
        return hourOfDay >= startHour && hourOfDay < endHour;
    }

    public static String escapeForJs(String json) {
        if (json == null) return "null";
        return json.replace("\u2028", "\\u2028").replace("\u2029", "\\u2029");
    }

    public static int compareSemver(String a, String b) {
        int[] pa = parseSemver(a), pb = parseSemver(b);
        for (int i = 0; i < 3; i++) {
            if (pa[i] != pb[i]) return Integer.compare(pa[i], pb[i]);
        }
        return 0;
    }

    private static int[] parseSemver(String raw) {
        int[] out = new int[]{0, 0, 0};
        if (raw == null) return out;
        String clean = raw.trim();
        if (clean.startsWith("v") || clean.startsWith("V")) clean = clean.substring(1);
        int dash = clean.indexOf('-');
        if (dash >= 0) clean = clean.substring(0, dash);
        String[] parts = clean.split("\\.");
        for (int i = 0; i < Math.min(3, parts.length); i++) {
            try { out[i] = Integer.parseInt(parts[i]); } catch (NumberFormatException ignored) {}
        }
        return out;
    }

    public static String statusLabel(String status) {
        switch (status) {
            case "InfoReceived": return "Gönderi bilgisi alındı";
            case "InTransit": return "Yolda";
            case "AvailableForPickup": return "Teslim noktasında";
            case "OutForDelivery": return "Dağıtıma çıktı";
            case "Delivered": return "Teslim edildi";
            case "DeliveryFailure": return "Teslimat yapılamadı";
            case "Exception": return "İşlem gerekiyor";
            case "Expired": return "Takip süresi doldu";
            default: return "Henüz hareket yok";
        }
    }
}
