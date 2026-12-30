package com.dsh.ninewidget;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.Context;
import android.content.Intent;
import android.view.View;
import android.widget.RemoteViews;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** 4x2 小组件：大字电压 + 电量 / 温度 / 剩余里程。 */
public class VoltWidgetProvider extends AppWidgetProvider {

    @Override
    public void onUpdate(Context c, AppWidgetManager m, int[] ids) {
        render(c, m, ids);
        VoltService.request(c);
    }

    static void render(Context c, AppWidgetManager m, int[] ids) {
        String volt = Store.get(c, "volt", null);
        String pct = Store.get(c, "pct", "");
        String pctSource = Store.get(c, "pct_source", "volt");
        String cellVolt = Store.get(c, "cell_volt", "");
        String temp = Store.get(c, "temp", "");
        String cycles = Store.get(c, "cycles", "");
        String mileage = Store.get(c, "mileage", "");
        String charging = Store.get(c, "charging", "");
        String upd = Store.get(c, "updated", null);
        String err = Store.get(c, "last_error", "");
        String name = Store.get(c, "vehicle_name", "电动车");
        int platform = Battery.getPlatform(c);

        for (int id : ids) {
            RemoteViews v = new RemoteViews(c.getPackageName(), R.layout.widget_volt);

            if (volt == null) {
                v.setTextViewText(R.id.volt, "—");
                v.setTextViewText(R.id.pct, "");
                v.setTextViewText(R.id.sub, Store.hasLogin(c) ? "正在读取…" : "点这里设置账号");
            } else {
                v.setTextViewText(R.id.volt, trimV(volt));
                // 电量百分比：由电压推算，像手机电量那样大字显示
                if (!pct.isEmpty()) {
                    v.setTextViewText(R.id.pct, pct + "%");
                } else {
                    v.setTextViewText(R.id.pct, "—%");
                }
                StringBuilder sb = new StringBuilder();
                if ("1".equals(charging)) sb.append("充电中");
                if (sb.length() == 0) sb.append(name);
                v.setTextViewText(R.id.sub, sb.toString());
            }

            v.setTextViewText(R.id.title, name);

            StringBuilder meta = new StringBuilder();
            if (!cellVolt.isEmpty()) meta.append(cellVolt).append("V/节");
            if (!mileage.isEmpty()) {
                if (meta.length() > 0) meta.append("   ");
                meta.append("续航 ").append(round1(mileage)).append("km");
            }
            if (!temp.isEmpty()) {
                if (meta.length() > 0) meta.append("   ");
                meta.append("电池 ").append(temp).append("°C");
            }
            if (!cycles.isEmpty()) {
                if (meta.length() > 0) meta.append("   ");
                meta.append("循环 ").append(cycles).append("次");
            }
            v.setTextViewText(R.id.meta, meta.toString());

            String plat = platform == Battery.PLATFORM_76 ? "76V" : "72V";
            String foot;
            if (err != null && !err.isEmpty()) foot = "⚠ " + err;
            else if (upd != null) foot = "更新于 " + stamp(upd) + " · " + plat;
            else foot = "点击刷新";
            v.setTextViewText(R.id.foot, foot);

            v.setViewVisibility(R.id.meta, meta.length() > 0 ? View.VISIBLE : View.GONE);

            Intent open = new Intent(c, SetupActivity.class);
            open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            PendingIntent pi = PendingIntent.getActivity(c, 0, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            v.setOnClickPendingIntent(R.id.root, pi);

            Intent rf = new Intent(c, TickReceiver.class);
            rf.setAction(TickReceiver.ACTION_TICK);
            PendingIntent rpi = PendingIntent.getBroadcast(c, 1, rf,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            v.setOnClickPendingIntent(R.id.volt, rpi);
            v.setOnClickPendingIntent(R.id.pct, rpi);

            m.updateAppWidget(id, v);
        }
    }

    static String trimV(String v) {
        String s = v.trim();
        if (!s.endsWith("V") && !s.endsWith("v")) s = s + "V";
        return s;
    }

    static String round1(String s) {
        try {
            double d = Double.parseDouble(s);
            return String.format(Locale.US, "%.1f", d);
        } catch (Exception e) { return s; }
    }

    static String hhmm(String millis) {
        try {
            return new SimpleDateFormat("HH:mm", Locale.CHINA).format(new Date(Long.parseLong(millis)));
        } catch (Exception e) { return ""; }
    }

    /** 「11月17日 04:43」，24 小时制。 */
    static String stamp(String millis) {
        try {
            return new SimpleDateFormat("M月d日 HH:mm", Locale.CHINA)
                .format(new Date(Long.parseLong(millis)));
        } catch (Exception e) { return ""; }
    }

    @Override
    public void onEnabled(Context c) {
        VoltService.request(c);
        if (Store.hasLogin(c)) Ticker.start(c);
    }

    @Override
    public void onDisabled(Context c) {
        Ticker.stop(c);
    }
}
