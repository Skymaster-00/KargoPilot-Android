package com.kargopilot.app;

import android.app.Activity;
import android.os.Bundle;
import android.os.Build;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Insets;
import android.view.View;
import android.view.WindowInsets;
import android.content.Intent;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ActivityNotFoundException;
import android.net.Uri;
import android.webkit.*;
import android.widget.Toast;
import android.window.OnBackInvokedCallback;
import android.window.OnBackInvokedDispatcher;
import java.io.*;
import java.nio.charset.StandardCharsets;
import org.json.JSONObject;

public class MainActivity extends Activity {
    private WebView web;
    private String pendingBackup;
    private TrackingEngine tracking;
    private String pendingShipmentId;
    private String pendingSharedText;
    private OnBackInvokedCallback backCallback;
    private static final String ORIGIN = "https://kargopilot.local/";

    private boolean isInitialDark() {
        try {
            String raw = getSharedPreferences("kargopilot", MODE_PRIVATE).getString("data", "");
            if (!raw.isEmpty()) {
                JSONObject prefs = new JSONObject(raw).optJSONObject("preferences");
                if (prefs != null) {
                    String theme = prefs.optString("theme", "system");
                    if ("dark".equals(theme)) return true;
                    if ("light".equals(theme)) return false;
                }
            }
        } catch (Exception ignored) {}
        return (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
    }

    private void applySystemBars(boolean dark) {
        int background = dark ? 0xFF181A19 : 0xFFF6F7F3;
        if (web != null) web.setBackgroundColor(background);
        getWindow().getDecorView().setBackgroundColor(background);
        if (Build.VERSION.SDK_INT < 35) {
            getWindow().setStatusBarColor(background);
            getWindow().setNavigationBarColor(dark ? 0xFF212422 : Build.VERSION.SDK_INT >= 27 ? Color.WHITE : 0xFF124E40);
        }
        if (Build.VERSION.SDK_INT >= 30) {
            android.view.WindowInsetsController ctrl = getWindow().getInsetsController();
            if (ctrl != null) {
                int lightBars = android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                        | android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
                ctrl.setSystemBarsAppearance(dark ? 0 : lightBars, lightBars);
            }
        } else {
            int flags = dark ? 0 : View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
            if (!dark && Build.VERSION.SDK_INT >= 27) flags |= View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
            getWindow().getDecorView().setSystemUiVisibility(flags);
        }
    }

    private void captureIntent(Intent intent) {
        if (intent == null) return;
        String sid = intent.getStringExtra("shipmentId");
        if (sid != null && !sid.isEmpty()) pendingShipmentId = sid;
        if (Intent.ACTION_SEND.equals(intent.getAction()) && "text/plain".equals(intent.getType())) {
            String shared = intent.getStringExtra(Intent.EXTRA_TEXT);
            if (shared != null && !shared.trim().isEmpty()) {
                pendingSharedText = shared.length() > 1000 ? shared.substring(0, 1000) : shared;
            }
        }
    }

    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        tracking = new TrackingEngine(this);
        tracking.createChannel();
        tracking.schedule();
        captureIntent(getIntent());

        boolean startDark = isInitialDark();
        web = new WebView(this);
        applySystemBars(startDark);
        if (Build.VERSION.SDK_INT >= 35) {
            web.setOnApplyWindowInsetsListener((v, insets) -> {
                Insets bars = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                Insets ime = insets.getInsets(WindowInsets.Type.ime());
                v.setPadding(bars.left, bars.top, bars.right, Math.max(bars.bottom, ime.bottom));
                return WindowInsets.CONSUMED;
            });
        }

        WebSettings settings = web.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(false);
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(false);
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        settings.setMediaPlaybackRequiresUserGesture(true);
        settings.setUserAgentString(settings.getUserAgentString() + " KargoPilot/" + com.kargopilot.app.BuildConfig.VERSION_NAME + " (https://github.com/Skymaster-00/KargoPilot-Android)");
        web.addJavascriptInterface(new Bridge(), "Native");
        web.setWebViewClient(new WebViewClient() {
            @Override
            public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
                Uri u = request.getUrl();
                if ("kargopilot.local".equals(u.getHost()) && "https".equals(u.getScheme())) {
                    String path = u.getPath();
                    if (path == null || path.equals("/")) path = "/index.html";
                    if (path.contains("..")) return blocked();
                    String mime = path.endsWith(".css") ? "text/css"
                            : path.endsWith(".js") ? "application/javascript"
                            : path.endsWith(".json") ? "application/json"
                            : path.endsWith(".png") ? "image/png"
                            : path.endsWith(".woff2") ? "font/woff2"
                            : path.endsWith(".ttf") ? "font/ttf"
                            : "text/html";
                    try { return new WebResourceResponse(mime, "UTF-8", getAssets().open(path.substring(1))); }
                    catch (IOException ex) { return blocked(); }
                }
                // The only remote WebView content is user-requested OSM raster tiles.
                if ("https".equals(u.getScheme()) && "tile.openstreetmap.org".equals(u.getHost())
                        && u.getPath() != null && u.getPath().matches("/[0-9]{1,2}/[0-9]+/[0-9]+\\.png")) {
                    return null;
                }
                return blocked();
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                if (request.isForMainFrame()) openExternal(request.getUrl().toString());
                return true;
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                pushTracking();
                openPendingShipment();
                deliverPendingSharedText();
            }
        });
        setContentView(web);

        if (Build.VERSION.SDK_INT >= 33) {
            backCallback = this::handleBackNavigation;
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, backCallback);
        }

        web.loadUrl(ORIGIN + "index.html");
    }

    private void handleBackNavigation() {
        if (web == null) { finish(); return; }
        web.evaluateJavascript("window.handleBack && window.handleBack()", value -> {
            if (!"true".equals(value)) {
                if (Build.VERSION.SDK_INT >= 33) finish();
                else super.onBackPressed();
            }
        });
    }

    private void pushTracking() {
        if (web == null || isFinishing() || isDestroyed()) return;
        String snaps = TrackingData.escapeForJs(tracking.snapshots().toString());
        String conn = TrackingData.escapeForJs(tracking.connection().toString());
        web.evaluateJavascript("window.receiveTracking && window.receiveTracking(" + snaps + "," + conn + ")", null);
    }

    private void openPendingShipment() {
        if (pendingShipmentId != null && web != null) {
            String quoted = TrackingData.escapeForJs(JSONObject.quote(pendingShipmentId));
            web.evaluateJavascript("window.openNotificationShipment && window.openNotificationShipment(" + quoted + ")", null);
            pendingShipmentId = null;
        }
    }

    private void deliverPendingSharedText() {
        if (pendingSharedText != null && web != null) {
            String quoted = TrackingData.escapeForJs(JSONObject.quote(pendingSharedText));
            web.evaluateJavascript("window.receiveSharedText && window.receiveSharedText(" + quoted + ")", null);
            pendingSharedText = null;
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (web != null) {
            pushTracking();
            tracking.schedule();
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        captureIntent(intent);
        openPendingShipment();
        deliverPendingSharedText();
    }

    @Override
    public void onRequestPermissionsResult(int request, String[] permissions, int[] grants) {
        super.onRequestPermissionsResult(request, permissions, grants);
        tracking.schedule(true);
        pushTracking();
    }

    private WebResourceResponse blocked() {
        return new WebResourceResponse("text/plain", "UTF-8", 403, "Blocked", java.util.Collections.emptyMap(), new ByteArrayInputStream(new byte[0]));
    }

    private void tell(String msg) { runOnUiThread(() -> Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()); }

    private void openExternal(String url) { openExternal(url, false); }

    private void openExternal(String url, boolean trackingTab) {
        runOnUiThread(() -> {
            try {
                Uri uri = Uri.parse(url);
                if (!"https".equals(uri.getScheme()) || uri.getHost() == null || uri.getUserInfo() != null) {
                    tell("Geçerli bir HTTPS adresi gerekli.");
                    return;
                }
                Intent browser = new Intent(Intent.ACTION_VIEW, uri).addCategory(Intent.CATEGORY_BROWSABLE);
                if (trackingTab) {
                    Bundle options = new Bundle();
                    options.putBinder("android.support.customtabs.extra.SESSION", null);
                    browser.putExtras(options);
                }
                startActivity(browser);
            } catch (ActivityNotFoundException ex) { tell("Takip sayfası için bir tarayıcı yükleyin."); }
            catch (Exception ex) { tell("Bağlantı açılamadı."); }
        });
    }

    private class Bridge {
        @JavascriptInterface public String read() { return getSharedPreferences("kargopilot", MODE_PRIVATE).getString("data", ""); }

        @JavascriptInterface public boolean save(String json) {
            if (json.length() > 2000000) return false;
            try {
                new JSONObject(json);
                boolean ok = getSharedPreferences("kargopilot", MODE_PRIVATE).edit().putString("data", json).commit();
                if (ok) {
                    tracking.prune();
                    KargoPilotWidgetProvider.updateAll(MainActivity.this);
                }
                return ok;
            } catch (Exception ex) { return false; }
        }

        @JavascriptInterface public void open(String url) { openExternal(url); }
        @JavascriptInterface public void openTracking(String url) { openExternal(url, true); }
        @JavascriptInterface public String trackingSnapshot() { return tracking.snapshots().toString(); }
        @JavascriptInterface public String trackingConnection() { return tracking.connection().toString(); }
        @JavascriptInterface public boolean systemDark() { return (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES; }

        @JavascriptInterface public boolean setTrackingProvider(String provider) {
            boolean ok = tracking.setProvider(provider);
            runOnUiThread(MainActivity.this::pushTracking);
            return ok;
        }

        @JavascriptInterface public boolean setTrackingKey(String key) {
            boolean ok = SecureTrackingKey.save(MainActivity.this, tracking.provider(), key.trim());
            tracking.schedule(true);
            return ok;
        }

        @JavascriptInterface public boolean refreshTracking(String id) {
            if (tracking.shipment(id) == null || !TrackingEngine.BUSY.add(id)) return false;
            TrackingEngine.MANUAL_EXECUTOR.execute(() -> {
                String outcome = TrackingEngine.REFRESH_ERROR;
                try { outcome = tracking.refresh(id, false); }
                finally {
                    TrackingEngine.BUSY.remove(id);
                    final boolean cooledDown = TrackingEngine.REFRESH_COOLED_DOWN.equals(outcome);
                    runOnUiThread(() -> {
                        if (!isFinishing() && !isDestroyed() && web != null) {
                            String qid = TrackingData.escapeForJs(JSONObject.quote(id));
                            String snaps = TrackingData.escapeForJs(tracking.snapshots().toString());
                            String conn = TrackingData.escapeForJs(tracking.connection().toString());
                            web.evaluateJavascript("window.finishTracking && window.finishTracking(" + qid + "," + snaps + "," + conn + "," + cooledDown + ")", null);
                        }
                    });
                }
            });
            return true;
        }

        @JavascriptInterface public void setNotifications(boolean enabled) {
            tracking.setNotifications(enabled);
            runOnUiThread(() -> {
                if (enabled && Build.VERSION.SDK_INT >= 33 && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                    requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS}, 17);
                } else {
                    pushTracking();
                }
            });
        }

        @JavascriptInterface public void setNotificationOptions(int intervalHours, boolean quietHours, boolean importantOnly) {
            tracking.setNotificationOptions(intervalHours, quietHours, importantOnly);
            runOnUiThread(MainActivity.this::pushTracking);
        }

        @JavascriptInterface public void testNotification() {
            runOnUiThread(() -> {
                if (tracking.permission()) tracking.testNotification();
                else tell("Önce bildirim iznini aç.");
            });
        }

        @JavascriptInterface public void notificationSettings() {
            runOnUiThread(() -> {
                Intent intent = new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName()));
                startActivity(intent);
            });
        }

        @JavascriptInterface public void checkUpdate() {
            TrackingEngine.MANUAL_EXECUTOR.execute(() -> {
                JSONObject res = tracking.checkUpdate();
                runOnUiThread(() -> {
                    if (!isFinishing() && !isDestroyed() && web != null) {
                        String payload = TrackingData.escapeForJs(res.toString());
                        web.evaluateJavascript("window.receiveUpdateCheck && window.receiveUpdateCheck(" + payload + ")", null);
                    }
                });
            });
        }

        @JavascriptInterface public void theme(boolean dark) {
            runOnUiThread(() -> applySystemBars(dark));
        }

        @JavascriptInterface public void copy(String text) {
            runOnUiThread(() -> {
                ClipboardManager cb = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                if (cb != null) cb.setPrimaryClip(ClipData.newPlainText("Kargo takip numarası", text));
            });
        }

        @JavascriptInterface public String readClipboard() {
            try {
                ClipboardManager cb = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                if (cb == null || !cb.hasPrimaryClip()) return "";
                ClipData clip = cb.getPrimaryClip();
                if (clip == null || clip.getItemCount() == 0) return "";
                CharSequence cs = clip.getItemAt(0).coerceToText(MainActivity.this);
                if (cs == null) return "";
                String s = cs.toString().trim();
                return s.length() > 500 ? s.substring(0, 500) : s;
            } catch (Exception ex) { return ""; }
        }

        @JavascriptInterface public void share(String text) {
            runOnUiThread(() -> {
                Intent intent = new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text);
                try { startActivity(Intent.createChooser(intent, "Gönderiyi paylaş")); }
                catch (ActivityNotFoundException ex) { tell("Paylaşım uygulaması bulunamadı."); }
            });
        }

        @JavascriptInterface public void exportBackup(String json) {
            if (json.length() > 2000000) return;
            pendingBackup = json;
            runOnUiThread(() -> {
                try {
                    startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT)
                            .addCategory(Intent.CATEGORY_OPENABLE)
                            .setType("application/json")
                            .putExtra(Intent.EXTRA_TITLE, "KargoPilot-yedek.json"), 10);
                } catch (ActivityNotFoundException ex) { tell("Dosya seçici bulunamadı."); }
            });
        }

        @JavascriptInterface public void importBackup() {
            runOnUiThread(() -> {
                try {
                    startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT)
                            .addCategory(Intent.CATEGORY_OPENABLE)
                            .setType("*/*"), 11);
                } catch (ActivityNotFoundException ex) { tell("Dosya seçici bulunamadı."); }
            });
        }
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (result != RESULT_OK || data == null || data.getData() == null) return;
        try {
            if (request == 10 && pendingBackup != null) {
                try (OutputStream out = getContentResolver().openOutputStream(data.getData(), "wt")) {
                    if (out == null) throw new IOException("Cannot open output stream");
                    out.write(pendingBackup.getBytes(StandardCharsets.UTF_8));
                }
                pendingBackup = null;
                tell("Yedek dosyası kaydedildi.");
            } else if (request == 11) {
                try (InputStream in = getContentResolver().openInputStream(data.getData()); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
                    if (in == null) throw new IOException("Cannot open input stream");
                    byte[] buffer = new byte[8192];
                    int count;
                    while ((count = in.read(buffer)) != -1) {
                        out.write(buffer, 0, count);
                        if (out.size() > 2000000) throw new IOException("Large file");
                    }
                    String json = out.toString("UTF-8");
                    web.evaluateJavascript("window.receiveBackup(" + TrackingData.escapeForJs(JSONObject.quote(json)) + ")", null);
                }
            }
        } catch (Exception ex) { tell("Dosya okunamadı veya kaydedilemedi."); }
    }

    @Override
    public void onBackPressed() { handleBackNavigation(); }

    @Override
    protected void onDestroy() {
        if (Build.VERSION.SDK_INT >= 33 && backCallback != null) {
            getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(backCallback);
        }
        if (web != null) {
            web.removeJavascriptInterface("Native");
            web.destroy();
        }
        super.onDestroy();
    }
}
