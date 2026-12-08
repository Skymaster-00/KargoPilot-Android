package com.kargopilot.app;

import android.app.*;
import android.app.job.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.os.Build;
import org.json.*;
import java.io.*;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import javax.net.ssl.HttpsURLConnection;

final class TrackingEngine {
    static final int JOB_ID = 76121;
    static final String CHANNEL = "shipment_updates";
    static final ExecutorService MANUAL_EXECUTOR = Executors.newSingleThreadExecutor();
    static final ExecutorService BACKGROUND_EXECUTOR = Executors.newSingleThreadExecutor();
    static final ExecutorService EXECUTOR = MANUAL_EXECUTOR;
    static final Set<String> BUSY = Collections.synchronizedSet(new HashSet<>());

    static final String REFRESH_UPDATED = "updated";
    static final String REFRESH_COOLED_DOWN = "cooled_down";
    static final String REFRESH_ERROR = "error";
    static final String REFRESH_SKIPPED = "skipped";

    private final Context context;

    TrackingEngine(Context context) { this.context = context.getApplicationContext(); }

    private android.content.SharedPreferences prefs() { return context.getSharedPreferences("tracking", 0); }

    JSONObject state() {
        try { return new JSONObject(context.getSharedPreferences("kargopilot", 0).getString("data", "{}")); }
        catch (Exception ex) { return new JSONObject(); }
    }

    JSONObject shipment(String id) {
        JSONArray shipments = state().optJSONArray("shipments");
        if (shipments != null) for (int i = 0; i < shipments.length(); i++) {
            JSONObject s = shipments.optJSONObject(i);
            if (s != null && id.equals(s.optString("id"))) return s;
        }
        return null;
    }

    private JSONObject cached(String id) {
        try { return new JSONObject(prefs().getString("record-" + id, "{}")); }
        catch (Exception e) { return new JSONObject(); }
    }

    JSONObject snapshots() {
        JSONObject result = new JSONObject();
        JSONArray shipments = state().optJSONArray("shipments");
        if (shipments != null) for (int i = 0; i < shipments.length(); i++) {
            try {
                JSONObject s = shipments.getJSONObject(i);
                JSONObject cache = cached(s.getString("id"));
                if (TrackingData.identity(s).equals(cache.optString("identity"))) result.put(s.getString("id"), cache);
            } catch (Exception ignored) {}
        }
        return result;
    }

    void prune() {
        Set<String> keys = new HashSet<>();
        JSONArray items = state().optJSONArray("shipments");
        if (items != null) for (int i = 0; i < items.length(); i++) {
            JSONObject s = items.optJSONObject(i);
            if (s != null) keys.add("record-" + s.optString("id"));
        }
        android.content.SharedPreferences.Editor edit = prefs().edit();
        for (String key : prefs().getAll().keySet()) {
            if (key.startsWith("record-") && !keys.contains(key)) edit.remove(key);
        }
        edit.apply();
    }

    boolean permission() {
        if (Build.VERSION.SDK_INT >= 33 && context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return false;
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        if (manager == null) return false;
        if (Build.VERSION.SDK_INT >= 24 && !manager.areNotificationsEnabled()) return false;
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel channel = manager.getNotificationChannel(CHANNEL);
            if (channel != null && channel.getImportance() == NotificationManager.IMPORTANCE_NONE) return false;
        }
        return true;
    }

    int intervalHours() {
        int v = prefs().getInt("intervalHours", 6);
        return (v == 2 || v == 6 || v == 12) ? v : 6;
    }

    String provider() {
        String p = prefs().getString("provider", "17track");
        return "ship24".equals(p) ? "ship24" : "17track";
    }

    boolean setProvider(String p) {
        String safe = "ship24".equals(p) ? "ship24" : "17track";
        boolean ok = prefs().edit().putString("provider", safe).commit();
        schedule(true);
        return ok;
    }

    boolean isActiveConfigured() {
        return !SecureTrackingKey.read(context, provider()).isEmpty();
    }

    boolean quietHours() { return prefs().getBoolean("quietHours", false); }

    boolean importantOnly() { return prefs().getBoolean("importantOnly", false); }

    private boolean isJobPending(JobScheduler jobs) {
        if (jobs == null) return false;
        if (Build.VERSION.SDK_INT >= 24) return jobs.getPendingJob(JOB_ID) != null;
        for (JobInfo job : jobs.getAllPendingJobs()) if (job.getId() == JOB_ID) return true;
        return false;
    }

    JSONObject connection() {
        JSONObject out = new JSONObject();
        try {
            JobScheduler jobs = context.getSystemService(JobScheduler.class);
            String activeProvider = provider();
            boolean has17 = !SecureTrackingKey.read(context, "17track").isEmpty();
            boolean hasShip24 = !SecureTrackingKey.read(context, "ship24").isEmpty();
            out.put("provider", activeProvider)
               .put("configured17Track", has17)
               .put("configuredShip24", hasShip24)
               .put("configured", "ship24".equals(activeProvider) ? hasShip24 : has17)
               .put("notificationsEnabled", prefs().getBoolean("notifications", false))
               .put("permissionGranted", permission())
               .put("backgroundScheduled", isJobPending(jobs))
               .put("intervalHours", intervalHours())
               .put("quietHours", quietHours())
               .put("importantOnly", importantOnly());
        } catch (Exception ignored) {}
        return out;
    }

    void schedule() { schedule(false); }

    void schedule(boolean force) {
        JobScheduler jobs = context.getSystemService(JobScheduler.class);
        if (jobs == null) return;
        if (!isActiveConfigured() || !prefs().getBoolean("notifications", false) || !permission()) {
            jobs.cancel(JOB_ID);
            prefs().edit().remove("scheduledInterval").apply();
            return;
        }
        int hours = intervalHours();
        if (!force && isJobPending(jobs) && prefs().getInt("scheduledInterval", -1) == hours) {
            return;
        }
        long periodMs = hours * 60L * 60L * 1000L;
        long flexMs = Math.min(60L * 60L * 1000L, periodMs / 2L);
        JobInfo.Builder job = new JobInfo.Builder(JOB_ID, new ComponentName(context, TrackingJobService.class))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setPersisted(true);
        if (Build.VERSION.SDK_INT >= 24) job.setPeriodic(periodMs, flexMs);
        else job.setPeriodic(periodMs);
        if (Build.VERSION.SDK_INT >= 26) job.setRequiresBatteryNotLow(true);
        jobs.schedule(job.build());
        prefs().edit().putInt("scheduledInterval", hours).apply();
    }

    void setNotifications(boolean enabled) {
        prefs().edit().putBoolean("notifications", enabled).commit();
        schedule(true);
    }

    void setNotificationOptions(int intervalHours, boolean quietHours, boolean importantOnly) {
        int safeHours = (intervalHours == 2 || intervalHours == 6 || intervalHours == 12) ? intervalHours : 6;
        prefs().edit()
                .putInt("intervalHours", safeHours)
                .putBoolean("quietHours", quietHours)
                .putBoolean("importantOnly", importantOnly)
                .commit();
        schedule(true);
    }

    void createChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel channel = new NotificationChannel(CHANNEL, "Kargo hareketleri", NotificationManager.IMPORTANCE_DEFAULT);
            channel.setDescription("Takip servisinde yeni kargo hareketi veya durum değişikliği");
            NotificationManager nm = context.getSystemService(NotificationManager.class);
            if (nm != null) nm.createNotificationChannel(channel);
        }
    }

    private int carrierCode(String carrier) throws Exception {
        try (InputStream in = context.getAssets().open("carrier-mapping.json"); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] b = new byte[4096];
            int n;
            while ((n = in.read(b)) != -1) out.write(b, 0, n);
            JSONObject codes = new JSONObject(out.toString("UTF-8"));
            if (!codes.has(carrier) && !carrier.startsWith("custom-")) {
                throw new TrackingApi.Failure(-2, "Bu firma için API desteği doğrulanmadı. Resmî takip bağlantısını kullanabilirsin.");
            }
            return codes.optInt(carrier);
        }
    }

    String refresh(String id, boolean background) {
        JSONObject s = shipment(id);
        if (s == null) return REFRESH_SKIPPED;
        String identity = TrackingData.identity(s);
        JSONObject rawPrevious = cached(id);
        boolean updateParams = TrackingData.extraFieldsChanged(rawPrevious.optString("identity"), s);
        JSONObject previous = identity.equals(rawPrevious.optString("identity")) ? rawPrevious : new JSONObject();
        long now = System.currentTimeMillis();

        // Cooldown applies only to successful recent attempts so retries after errors are never blocked.
        if (previous.optString("error").isEmpty() && previous.optLong("attemptAt", 0L) > 0L && now - previous.optLong("attemptAt") < 60000L) {
            return REFRESH_COOLED_DOWN;
        }

        JSONObject next;
        boolean failed = false;
        String activeProvider = provider();
        String activeSource = "ship24".equals(activeProvider) ? "Ship24" : "17TRACK";
        try {
            String key = SecureTrackingKey.read(context, activeProvider);
            if (key.isEmpty()) {
                throw new TrackingApi.Failure(-3, "Canlı takip için Ayarlar’dan " + activeSource + " API anahtarını bağla.");
            }
            if ("ship24".equals(activeProvider)) {
                next = Ship24Api.get(s, key);
            } else {
                next = TrackingApi.get(s, carrierCode(s.optString("carrier")), key, updateParams);
            }
        } catch (Exception error) {
            failed = true;
            try {
                next = new JSONObject(previous.toString());
                if (next.optString("source").isEmpty()) next.put("source", activeSource);
                next.put("error", error instanceof TrackingApi.Failure
                        ? error.getMessage()
                        : error instanceof java.net.SocketTimeoutException
                        ? "Takip servisi zaman aşımına uğradı. Son kayıt korunuyor."
                        : "Ağ bağlantısı kurulamadı veya takip yanıtı okunamadı. Son kayıt korunuyor.");
            } catch (Exception ignored) { return REFRESH_ERROR; }
        }

        try {
            next.put("identity", identity);
            if (failed) {
                next.put("attemptAt", 0L);
            } else {
                next.remove("error");
                next.put("attemptAt", now);
            }
            JSONObject current = shipment(id);
            if (current == null || !identity.equals(TrackingData.identity(current))) return REFRESH_SKIPPED;
            if (!prefs().edit().putString("record-" + id, next.toString()).commit()) return REFRESH_ERROR;
            KargoPilotWidgetProvider.updateAll(context);

            // Push notifications are emitted only for background checks, respecting quiet hours & importance filters.
            if (!failed && background && prefs().getBoolean("notifications", false) && permission()
                    && !current.optBoolean("archived")
                    && TrackingData.changed(previous, next)) {
                boolean allowedByImportance = !importantOnly() || TrackingData.isImportantStatus(next.optString("status"));
                int hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY);
                boolean quiet = TrackingData.inQuietHours(hour, quietHours(), 23, 8);
                if (allowedByImportance && !quiet) {
                    notifyShipment(current, next);
                }
            }
            return failed ? REFRESH_ERROR : REFRESH_UPDATED;
        } catch (Exception ignored) { return REFRESH_ERROR; }
    }

    private void notifyShipment(JSONObject shipment, JSONObject result) {
        createChannel();
        String id = shipment.optString("id");
        Intent intent = new Intent(context, MainActivity.class)
                .putExtra("shipmentId", id)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent target = PendingIntent.getActivity(context, id.hashCode(), intent, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        String title = shipment.optString("name", "KargoPilot");
        String text = TrackingData.statusLabel(result.optString("status"));
        JSONArray events = result.optJSONArray("events");
        if (events != null && events.length() > 0) text += " · " + events.optJSONObject(0).optString("description");
        Notification.Builder builder = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(context, CHANNEL)
                : new Notification.Builder(context);
        builder.setSmallIcon(com.kargopilot.app.R.drawable.ic_notification)
                .setContentTitle(title)
                .setContentText(text)
                .setStyle(new Notification.BigTextStyle().bigText(text))
                .setContentIntent(target)
                .setAutoCancel(true)
                .setVisibility(Notification.VISIBILITY_PRIVATE)
                .setCategory(Notification.CATEGORY_STATUS);
        NotificationManager nm = context.getSystemService(NotificationManager.class);
        if (nm != null) nm.notify(id.hashCode(), builder.build());
    }

    void testNotification() {
        if (!permission()) return;
        try {
            notifyShipment(
                    new JSONObject().put("id", "notification-test").put("name", "KargoPilot bildirim testi"),
                    new JSONObject().put("status", "NotFound").put("events", new JSONArray().put(new JSONObject().put("description", "Bu bir test bildirimidir; gerçek kargo hareketi değildir.")))
            );
        } catch (Exception ignored) {}
    }

    JSONObject checkUpdate() {
        JSONObject out = new JSONObject();
        try {
            out.put("current", BuildConfig.VERSION_NAME);
            HttpsURLConnection conn = (HttpsURLConnection) new URL("https://api.github.com/repos/Skymaster-00/KargoPilot-Android/releases/latest").openConnection();
            conn.setInstanceFollowRedirects(false);
            conn.setRequestMethod("GET");
            conn.setConnectTimeout(10000);
            conn.setReadTimeout(15000);
            conn.setRequestProperty("Accept", "application/vnd.github+json");
            conn.setRequestProperty("User-Agent", "KargoPilot/" + BuildConfig.VERSION_NAME);
            try {
                int code = conn.getResponseCode();
                if (code != 200) return out.put("ok", false).put("error", "Sürüm bilgisi alınamadı (" + code + ").");
                ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                try (InputStream in = conn.getInputStream()) {
                    byte[] block = new byte[4096];
                    int count;
                    while ((count = in.read(block)) != -1) {
                        bytes.write(block, 0, count);
                        if (bytes.size() > 262144) return out.put("ok", false).put("error", "Yanıt boyutu sınırı aşıldı.");
                    }
                }
                JSONObject rel = new JSONObject(bytes.toString("UTF-8"));
                String tag = rel.optString("tag_name", "");
                String url = rel.optString("html_url", "https://github.com/Skymaster-00/KargoPilot-Android/releases/latest");
                String latest = tag.startsWith("v") || tag.startsWith("V") ? tag.substring(1) : tag;
                boolean hasUpdate = !latest.isEmpty() && TrackingData.compareSemver(latest, BuildConfig.VERSION_NAME) > 0;
                return out.put("ok", true).put("latest", latest).put("hasUpdate", hasUpdate).put("url", url).put("name", rel.optString("name", tag));
            } finally { conn.disconnect(); }
        } catch (Exception ex) {
            try { out.put("ok", false).put("error", "Güncelleme kontrolü yapılamadı. İnternet bağlantını kontrol et."); } catch (Exception ignored) {}
            return out;
        }
    }
}
