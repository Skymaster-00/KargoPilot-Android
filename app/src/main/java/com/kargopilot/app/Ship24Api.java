package com.kargopilot.app;

import org.json.*;
import java.io.*;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import javax.net.ssl.HttpsURLConnection;

/** Ship24 API v1 client: supports Per-Shipment (/trackers/track) with automatic Per-Call (/tracking/search) fallback. */
final class Ship24Api {
    interface Transport { JSONObject post(String endpoint, String key, JSONObject request) throws Exception; }
    private static long lastRequest;

    private static synchronized void throttle() throws InterruptedException {
        long delay = 400 - (System.currentTimeMillis() - lastRequest);
        if (delay > 0) Thread.sleep(delay);
        lastRequest = System.currentTimeMillis();
    }

    private static String readStream(InputStream stream) throws Exception {
        if (stream == null) return "";
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (InputStream in = stream) {
            byte[] block = new byte[8192];
            int count;
            while ((count = in.read(block)) != -1) {
                bytes.write(block, 0, count);
                if (bytes.size() > 2000000) throw new TrackingApi.Failure(-1, "Yanıt boyutu sınırı aşıldı.");
            }
        }
        return bytes.toString("UTF-8");
    }

    static String extractErrorMessage(String rawBody) {
        if (rawBody == null || rawBody.trim().isEmpty()) return "";
        try {
            JSONObject obj = new JSONObject(rawBody);
            JSONArray errors = obj.optJSONArray("errors");
            if (errors != null && errors.length() > 0) {
                JSONObject first = errors.optJSONObject(0);
                if (first != null) {
                    String msg = first.optString("message", "").trim();
                    String errCode = first.optString("code", "").trim();
                    if (!msg.isEmpty() && !errCode.isEmpty()) return errCode + ": " + msg;
                    if (!msg.isEmpty()) return msg;
                    if (!errCode.isEmpty()) return errCode;
                }
            }
            String message = obj.optString("message", "").trim();
            if (!message.isEmpty()) return message;
        } catch (Exception ignored) {}
        return "";
    }

    private static JSONObject post(String endpoint, String key, JSONObject request) throws Exception {
        throttle();
        HttpsURLConnection connection = (HttpsURLConnection) new URL("https://api.ship24.com/public/v1/" + endpoint).openConnection();
        connection.setInstanceFollowRedirects(false);
        connection.setRequestMethod("POST");
        connection.setConnectTimeout(15000);
        connection.setReadTimeout(35000);
        connection.setRequestProperty("Content-Type", "application/json; charset=utf-8");
        connection.setRequestProperty("Authorization", "Bearer " + key);
        connection.setDoOutput(true);
        try {
            try (OutputStream out = connection.getOutputStream()) {
                out.write(request.toString().getBytes(StandardCharsets.UTF_8));
            }
            int code = connection.getResponseCode();
            if (code >= 200 && code < 300) {
                return new JSONObject(readStream(connection.getInputStream()));
            }
            String detail = extractErrorMessage(readStream(connection.getErrorStream()));
            String suffix = detail.isEmpty() ? "" : " (" + detail + ")";
            if (code == 401) throw new TrackingApi.Failure(code, "Ship24 API anahtarı geçersiz veya yetkisiz." + suffix);
            if (code == 403) throw new TrackingApi.Failure(code, "Ship24 plan veya erişim izni reddedildi." + suffix);
            if (code == 402) throw new TrackingApi.Failure(code, "Ship24 hesap kotan dolmuş görünüyor. Panelden kotanı kontrol et.");
            if (code == 429) throw new TrackingApi.Failure(code, "Ship24 sorgu sınırına ulaşıldı. Daha sonra tekrar dene.");
            if (code == 400 || code == 422) {
                String friendly = detail.isEmpty()
                        ? "Ship24 takip numarasını veya ek bilgileri doğrulayamadı (" + code + ")."
                        : "Ship24 doğrulama hatası (" + code + "): " + detail;
                throw new TrackingApi.Failure(code, friendly);
            }
            throw new TrackingApi.Failure(code, "Ship24 servisine şu anda ulaşılamıyor (" + code + ")." + suffix);
        } finally {
            connection.disconnect();
        }
    }

    static JSONObject get(JSONObject shipment, String key) throws Exception {
        return get(shipment, key, Ship24Api::post);
    }

    static JSONObject get(JSONObject shipment, String key, Transport transport) throws Exception {
        JSONObject request = new JSONObject().put("trackingNumber", shipment.getString("number"));
        String postal = shipment.optString("postalCode", "");
        if (!postal.isEmpty()) request.put("destinationPostCode", postal);
        try {
            JSONObject response = transport.post("trackers/track", key, request);
            return TrackingData.normalizeShip24(response, System.currentTimeMillis());
        } catch (TrackingApi.Failure err) {
            // If user subscribed to Ship24's Per-Call free tier instead of Per-Shipment, fall back to /tracking/search.
            if (err.code == 403) {
                try {
                    JSONObject fallback = transport.post("tracking/search", key, request);
                    return TrackingData.normalizeShip24(fallback, System.currentTimeMillis());
                } catch (Exception ignored) {
                    throw err;
                }
            }
            throw err;
        }
    }
}
