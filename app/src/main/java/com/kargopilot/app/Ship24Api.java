package com.kargopilot.app;

import org.json.*;
import java.io.*;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import javax.net.ssl.HttpsURLConnection;

/** Ship24 API v1 client: idempotent tracker creation + synchronous results in one call. */
final class Ship24Api {
    interface Transport { JSONObject post(String endpoint, String key, JSONObject request) throws Exception; }
    private static long lastRequest;

    private static synchronized void throttle() throws InterruptedException {
        long delay = 400 - (System.currentTimeMillis() - lastRequest);
        if (delay > 0) Thread.sleep(delay);
        lastRequest = System.currentTimeMillis();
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
            if (code == 401 || code == 403) throw new TrackingApi.Failure(code, "Ship24 API anahtarı veya hesap erişimi reddedildi.");
            if (code == 402) throw new TrackingApi.Failure(code, "Ship24 hesap kotan dolmuş görünüyor. Panelden kotanı kontrol et.");
            if (code == 429) throw new TrackingApi.Failure(code, "Ship24 sorgu sınırına ulaşıldı. Daha sonra tekrar dene.");
            if (code == 400) throw new TrackingApi.Failure(code, "Ship24 takip numarasını veya ek bilgileri geçersiz buldu.");
            if (code < 200 || code >= 300) throw new TrackingApi.Failure(code, "Ship24 servisine şu anda ulaşılamıyor (" + code + ").");
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            try (InputStream in = connection.getInputStream()) {
                byte[] block = new byte[8192];
                int count;
                while ((count = in.read(block)) != -1) {
                    bytes.write(block, 0, count);
                    if (bytes.size() > 2000000) throw new TrackingApi.Failure(-1, "Yanıt boyutu sınırı aşıldı.");
                }
            }
            return new JSONObject(bytes.toString("UTF-8"));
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
        JSONObject response = transport.post("trackers/track", key, request);
        return TrackingData.normalizeShip24(response, System.currentTimeMillis());
    }
}
