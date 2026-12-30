package com.dsh.ninewidget;

import android.app.Service;
import android.appwidget.AppWidgetManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.os.IBinder;

import java.util.Map;

/** 后台取电压并刷新小组件。 */
public class VoltService extends Service {
    static final String ACTION_REFRESH = "com.dsh.ninewidget.REFRESH";

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        final Context ctx = getApplicationContext();
        new Thread(() -> {
            try {
                refresh(ctx);
            } catch (Throwable t) {
                Store.put(ctx, "last_error", String.valueOf(t.getMessage()));
            } finally {
                push(ctx);
                // 每次刷完把下一次闹钟排上，形成循环
                if (Store.hasLogin(ctx) && Store.getBool(ctx, "auto_on", true)) {
                    Ticker.start(ctx);
                }
                stopSelf(startId);
            }
        }, "volt-refresh").start();
        return START_NOT_STICKY;
    }

    static void refresh(Context c) throws Exception {
        Store.putLong(c, "last_try", System.currentTimeMillis());
        Store.incInt(c, "try_count");
        Store.ensureSession(c);
        String at = Store.get(c, "access_token", null);
        String uid = Store.get(c, "biz_uid", null);
        String dev = Store.deviceId(c);

        String sn = Store.get(c, "sn", null);
        if (sn == null) {
            String[] v = Api.vehicles(at, uid, dev);
            sn = v[0];
            Store.put(c, "sn", sn);
            Store.put(c, "vehicle_name", v[1]);
        }

        Map<String, String> bat = Api.battery(at, uid, dev, sn);
        Map<String, String> sum;
        try {
            sum = Api.summary(at, dev, sn);
        } catch (Exception e) {
            sum = new java.util.LinkedHashMap<>();
        }

        String volt = bat.get("volt");
        if (volt == null) volt = sum.get("volt");
        Store.put(c, "volt", volt == null ? "—" : volt);

        // 电量百分比：不用九号上报的值，改用电压按平台串数反推。
        // 九号的百分比来自 BMS 库仑计，循环几百次后会和实际电压对不上
        // （实测 88.1V 时报 54%，明显偏低）；电压是物理量，更可信。
        int platform = Battery.getPlatform(c);
        int pctCalc = Battery.percentFromString(volt, platform);
        if (pctCalc >= 0) {
            Store.put(c, "pct", String.valueOf(pctCalc));
            Store.put(c, "pct_source", "volt");
        } else {
            // 没拿到电压才退回九号的值，并在界面上标注来源
            String pct = bat.get("pct") != null ? bat.get("pct") : sum.get("pct");
            Store.put(c, "pct", pct == null ? "" : pct);
            Store.put(c, "pct_source", pct == null ? "none" : "ninebot");
        }
        double cellV = Battery.cellVoltage(volt, platform);
        Store.put(c, "cell_volt", cellV > 0 ? String.format(java.util.Locale.US, "%.3f", cellV) : "");
        Store.put(c, "temp", bat.get("temp") == null ? "" : bat.get("temp"));
        Store.put(c, "cycles", bat.get("cycles") == null ? "" : bat.get("cycles"));
        Store.put(c, "charging", bat.get("charging") == null ? "" : bat.get("charging"));
        Store.put(c, "mileage", sum.get("mileage") == null ? "" : sum.get("mileage"));
        Store.put(c, "lock", sum.get("lock") == null ? "" : sum.get("lock"));
        Store.put(c, "updated", String.valueOf(System.currentTimeMillis()));
        Store.put(c, "last_error", "");
        Store.incInt(c, "ok_count");
    }

    static void push(Context c) {
        AppWidgetManager m = AppWidgetManager.getInstance(c);
        int[] ids = m.getAppWidgetIds(new ComponentName(c, VoltWidgetProvider.class));
        if (ids.length > 0) VoltWidgetProvider.render(c, m, ids);
        int[] ids2 = m.getAppWidgetIds(new ComponentName(c, VoltProvider2.class));
        if (ids2.length > 0) VoltProvider2.render(c, m, ids2);
    }

    /** 前台场景（设置页点击）直接起服务。 */
    static void start(Context c) {
        Intent i = new Intent(c, VoltService.class);
        i.setAction(ACTION_REFRESH);
        try {
            c.startService(i);
        } catch (Throwable t) {
            // Android 12+ 后台不允许起服务时，退回广播路径
            request(c);
        }
    }

    /** 后台场景（小组件、定时器）一律走广播，避免被系统拦。 */
    static void request(Context c) {
        Intent i = new Intent(c, TickReceiver.class);
        i.setAction(TickReceiver.ACTION_TICK);
        try {
            c.sendBroadcast(i);
        } catch (Throwable ignored) {
        }
    }

    @Override
    public IBinder onBind(Intent intent) { return null; }
}
