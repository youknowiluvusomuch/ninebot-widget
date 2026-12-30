package com.dsh.ninewidget;

import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.Context;
import android.view.View;
import android.widget.RemoteViews;

/** 2x1 紧凑小组件：只显示电压和电量。 */
public class VoltProvider2 extends AppWidgetProvider {

    @Override
    public void onUpdate(Context c, AppWidgetManager m, int[] ids) {
        render(c, m, ids);
        VoltService.request(c);
    }

    static void render(Context c, AppWidgetManager m, int[] ids) {
        String volt = Store.get(c, "volt", null);
        String pct = Store.get(c, "pct", "");
        String charging = Store.get(c, "charging", "");
        String err = Store.get(c, "last_error", "");
        String upd = Store.get(c, "updated", null);

        for (int id : ids) {
            RemoteViews v = new RemoteViews(c.getPackageName(), R.layout.widget_volt_mini);
            if (volt == null) {
                v.setTextViewText(R.id.pct2main, "—%");
                v.setTextViewText(R.id.volt2, "");
                v.setTextViewText(R.id.pct2, Store.hasLogin(c) ? "读取中" : "未设置");
            } else {
                // 百分比是主角（由电压推算），电压退到旁边做参考
                v.setTextViewText(R.id.pct2main, pct.isEmpty() ? "—%" : pct + "%");
                v.setTextViewText(R.id.volt2, VoltWidgetProvider.trimV(volt));
                String s = "";
                if ("1".equals(charging)) s = "⚡ ";
                if (upd != null) {
                    String ts = VoltWidgetProvider.stamp(upd);
                    if (!ts.isEmpty()) s = s + ts;
                }
                v.setTextViewText(R.id.pct2, s);
            }
            v.setViewVisibility(R.id.err2,
                (err != null && !err.isEmpty()) ? View.VISIBLE : View.GONE);

            android.content.Intent open = new android.content.Intent(c, SetupActivity.class);
            open.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK
                | android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP);
            android.app.PendingIntent pi = android.app.PendingIntent.getActivity(c, 0, open,
                android.app.PendingIntent.FLAG_UPDATE_CURRENT
                    | android.app.PendingIntent.FLAG_IMMUTABLE);
            v.setOnClickPendingIntent(R.id.root2, pi);

            android.content.Intent rf = new android.content.Intent(c, TickReceiver.class);
            rf.setAction(TickReceiver.ACTION_TICK);
            android.app.PendingIntent rpi = android.app.PendingIntent.getBroadcast(c, 2, rf,
                android.app.PendingIntent.FLAG_UPDATE_CURRENT
                    | android.app.PendingIntent.FLAG_IMMUTABLE);
            v.setOnClickPendingIntent(R.id.volt2, rpi);
            v.setOnClickPendingIntent(R.id.pct2main, rpi);

            m.updateAppWidget(id, v);
        }
    }

    @Override
    public void onEnabled(Context c) {
        VoltService.request(c);
        if (Store.hasLogin(c)) Ticker.start(c);
    }
}
