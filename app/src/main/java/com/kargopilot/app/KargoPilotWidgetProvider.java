package com.kargopilot.app;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.view.View;
import android.widget.RemoteViews;
import org.json.JSONArray;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public class KargoPilotWidgetProvider extends AppWidgetProvider {

    static void updateAll(Context context) {
        try {
            AppWidgetManager manager = AppWidgetManager.getInstance(context);
            if (manager == null) return;
            int[] ids = manager.getAppWidgetIds(new ComponentName(context, KargoPilotWidgetProvider.class));
            if (ids != null && ids.length > 0) {
                for (int id : ids) updateWidget(context, manager, id);
            }
        } catch (Exception ignored) {}
    }

    @Override
    public void onUpdate(Context context, AppWidgetManager manager, int[] appWidgetIds) {
        for (int id : appWidgetIds) updateWidget(context, manager, id);
    }

    private static void updateWidget(Context context, AppWidgetManager manager, int widgetId) {
        RemoteViews views = new RemoteViews(context.getPackageName(), R.layout.widget_kargopilot);
        Intent launch = new Intent(context, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent pending = PendingIntent.getActivity(context, 901, launch, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        views.setOnClickPendingIntent(R.id.widget_root, pending);

        TrackingEngine engine = new TrackingEngine(context);
        JSONArray shipments = engine.state().optJSONArray("shipments");
        JSONObject snapshots = engine.snapshots();
        List<JSONObject> active = new ArrayList<>();
        if (shipments != null) {
            for (int i = 0; i < shipments.length(); i++) {
                JSONObject s = shipments.optJSONObject(i);
                if (s == null || s.optBoolean("archived")) continue;
                JSONObject live = snapshots.optJSONObject(s.optString("id"));
                boolean delivered = "delivered".equals(s.optString("status"))
                        || (live != null && "Delivered".equals(live.optString("status")));
                if (!delivered) active.add(s);
            }
        }
        Collections.sort(active, (a, b) -> Long.compare(b.optLong("created"), a.optLong("created")));

        views.setTextViewText(R.id.widget_count, active.isEmpty() ? "Aktif kargo yok" : active.size() + " aktif gönderi");

        int[] rowIds = new int[]{R.id.widget_row_1, R.id.widget_row_2, R.id.widget_row_3};
        if (active.isEmpty()) {
            views.setViewVisibility(R.id.widget_empty, View.VISIBLE);
            for (int rowId : rowIds) views.setViewVisibility(rowId, View.GONE);
        } else {
            views.setViewVisibility(R.id.widget_empty, View.GONE);
            for (int i = 0; i < rowIds.length; i++) {
                if (i < active.size()) {
                    JSONObject s = active.get(i);
                    JSONObject live = snapshots.optJSONObject(s.optString("id"));
                    String status = live != null ? TrackingData.statusLabel(live.optString("status")) : s.optString("number");
                    views.setTextViewText(rowIds[i], s.optString("name", "Gönderi") + " · " + status);
                    views.setViewVisibility(rowIds[i], View.VISIBLE);
                } else {
                    views.setViewVisibility(rowIds[i], View.GONE);
                }
            }
        }
        manager.updateAppWidget(widgetId, views);
    }
}
