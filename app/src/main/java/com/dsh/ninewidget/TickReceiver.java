package com.dsh.ninewidget;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/**
 * 闹钟落地点。
 *
 * 必须是广播接收器：Android 8+ 禁止后台启动 Service，
 * 之前用 PendingIntent.getService 的写法会被系统静默丢弃（表现就是「流量 0 B、从不刷新」）。
 */
public class TickReceiver extends BroadcastReceiver {
    static final String ACTION_TICK = "com.dsh.ninewidget.TICK";

    @Override
    public void onReceive(Context c, Intent intent) {
        final Context ctx = c.getApplicationContext();
        // 记录闹钟确实响过（用于设置页诊断）
        Store.putLong(ctx, "last_tick", System.currentTimeMillis());
        Store.incInt(ctx, "tick_count");

        final PendingResult pr = goAsync();
        new Thread(() -> {
            try {
                VoltService.refresh(ctx);
            } catch (Throwable t) {
                Store.put(ctx, "last_error", String.valueOf(t.getMessage()));
            } finally {
                VoltService.push(ctx);
                if (Store.hasLogin(ctx) && Store.getBool(ctx, "auto_on", true)) {
                    Ticker.start(ctx);
                }
                try {
                    pr.finish();
                } catch (Throwable ignored) {
                }
            }
        }, "volt-tick").start();
    }
}
