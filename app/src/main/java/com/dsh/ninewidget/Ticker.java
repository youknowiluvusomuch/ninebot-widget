package com.dsh.ninewidget;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.SystemClock;

/**
 * 按用户选的间隔（1–180 分钟）定时触发刷新。
 *
 * 两个坑：
 * 1. AppWidgetProviderInfo.updatePeriodMillis 最小只能 30 分钟；
 * 2. Android 8+ 用 setExactAndAllowWhileIdle 拉起的「后台 Service」会被直接拒绝
 *    （BackgroundServiceStartNotAllowed），所以这里落地到 BroadcastReceiver。
 */
final class Ticker {
    static final int MIN_MINUTES = 1;
    static final int MAX_MINUTES = 180;
    static final int DEFAULT_MINUTES = 15;

    private static final int REQ = 1001;

    static int minutes(Context c) {
        int v = Store.getInt(c, "interval_min", DEFAULT_MINUTES);
        if (v < MIN_MINUTES) v = MIN_MINUTES;
        if (v > MAX_MINUTES) v = MAX_MINUTES;
        return v;
    }

    static void setMinutes(Context c, int v) {
        if (v < MIN_MINUTES) v = MIN_MINUTES;
        if (v > MAX_MINUTES) v = MAX_MINUTES;
        Store.putInt(c, "interval_min", v);
    }

    static long intervalMs(Context c) {
        return minutes(c) * 60_000L;
    }

    private static PendingIntent pi(Context c) {
        Intent i = new Intent(c, TickReceiver.class);
        i.setAction(TickReceiver.ACTION_TICK);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            flags |= PendingIntent.FLAG_IMMUTABLE;
        }
        return PendingIntent.getBroadcast(c, REQ, i, flags);
    }

    /** 安排下一次刷新。重复调用幂等（FLAG_UPDATE_CURRENT + 固定 requestCode）。 */
    static void start(Context c) {
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        if (am == null) return;
        long at = SystemClock.elapsedRealtime() + intervalMs(c);
        PendingIntent p = pi(c);
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                am.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, at, p);
            } else {
                am.setExact(AlarmManager.ELAPSED_REALTIME_WAKEUP, at, p);
            }
        } catch (SecurityException e) {
            // 没给精确闹钟权限时退化：不精确但依然会触发
            am.set(AlarmManager.ELAPSED_REALTIME_WAKEUP, at, p);
        }
    }

    static void stop(Context c) {
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        if (am == null) return;
        am.cancel(pi(c));
    }

    /** 当前是否已拿到「闹钟和提醒」权限。 */
    static boolean hasExactAlarm(Context c) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true;
        try {
            AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
            return am == null || am.canScheduleExactAlarms();
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * 申请「闹钟和提醒」权限。
     * 返回 true 表示已经授权，false 表示还没授权（已跳到设置页让用户开）。
     */
    static boolean askExactAlarmPermission(Context c) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true;
        if (hasExactAlarm(c)) return true;
        OemHelper.openExactAlarmSettings(c);
        return false;
    }
}
