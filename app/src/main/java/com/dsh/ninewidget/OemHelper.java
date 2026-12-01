package com.dsh.ninewidget;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;

import java.util.ArrayList;
import java.util.List;

/**
 * ColorOS / OPPO / 一加 / realme 的后台限制是隐藏页面，没有公开 API，
 * 只能按厂商私有组件名去跳。这里按命中率排列一串候选，
 * 逐个尝试，第一个能打开的就用。
 */
final class OemHelper {

    private static final String[][] CANDIDATES = {
        // ColorOS 12+ 自启动管理
        {"com.coloros.safecenter",
         "com.coloros.safecenter.permission.startup.StartupAppListActivity"},
        {"com.coloros.safecenter",
         "com.coloros.safecenter.startupapp.StartupAppListActivity"},
        // ColorOS 11 及更早
        {"com.oppo.safe",
         "com.oppo.safe.permission.startup.StartupAppListActivity"},
        {"com.oppo.safe",
         "com.oppo.safe.permission.startupapp.StartupAppListActivity"},
        // 一加
        {"com.oneplus.security",
         "com.oneplus.security.chainlaunch.view.ChainLaunchAppListActivity"},
        // realme
        {"com.coloros.safecenter",
         "com.coloros.phonemanager.startup.StartupAppListActivity"},
        // 耗电管理 / 应用速冻
        {"com.coloros.phonemanager",
         "com.coloros.phonemanager.appfreeze.AppFreezeActivity"},
        {"com.coloros.phonemanager",
         "com.coloros.phonemanager.ui.PowerSaveActivity"},
        // 兼容：ColorOS 后台管理主页
        {"com.coloros.safecenter",
         "com.coloros.safecenter.FakePrivacyActivity"},
    };

    /** 能否找到任意一个可跳转的厂商页面。 */
    static Intent findStartupIntent(Context c) {
        PackageManager pm = c.getPackageManager();
        for (String[] ca : CANDIDATES) {
            ComponentName cn = new ComponentName(ca[0], ca[1]);
            try {
                Intent i = new Intent();
                i.setComponent(cn);
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                if (pm.resolveActivity(i, 0) != null) {
                    return i;
                }
            } catch (Exception ignored) {
            }
        }
        return null;
    }

    /** 打开自启动管理页；找不到就退到应用设置页。返回跳到了哪一个。 */
    static String openStartupSettings(Context c) {
        Intent i = findStartupIntent(c);
        if (i != null) {
            try {
                c.startActivity(i);
                return "已打开自启动管理";
            } catch (Exception ignored) {
            }
        }
        // 退路 1：ColorOS 应用详情页
        for (String[] ca : new String[][]{
            {"com.coloros.safecenter", "com.coloros.safecenter.permission.appdetail.AppDetailActivity"},
            {"com.coloros.phonemanager", "com.coloros.phonemanager.appdetail.AppDetailActivity"},
        }) {
            try {
                Intent d = new Intent();
                d.setComponent(new ComponentName(ca[0], ca[1]));
                d.setData(Uri.parse("package:" + c.getPackageName()));
                d.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                c.startActivity(d);
                return "已打开应用详情";
            } catch (Exception ignored) {
            }
        }
        // 退路 2：系统标准应用详情
        try {
            Intent s = new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
            s.setData(Uri.parse("package:" + c.getPackageName()));
            s.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            c.startActivity(s);
            return "已打开应用详情";
        } catch (Exception ignored) {
        }
        return "跳转失败，请手动到 设置 → 电池 里允许后台运行";
    }

    /** 打开「闹钟和提醒」（Android 12+ 精确闹钟）。 */
    static void openExactAlarmSettings(Context c) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return;
        try {
            Intent i = new Intent(android.provider.Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM);
            i.setData(Uri.parse("package:" + c.getPackageName()));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            c.startActivity(i);
        } catch (Exception e) {
            try {
                Intent i2 = new Intent("android.settings.REQUEST_SCHEDULE_EXACT_ALARM");
                i2.setData(Uri.parse("package:" + c.getPackageName()));
                i2.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                c.startActivity(i2);
            } catch (Exception ignored) {
            }
        }
    }

    /** 能否安排精确闹钟（无法判断时按 true 处理）。 */
    static boolean canExactAlarm(Context c) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true;
        try {
            android.app.AlarmManager am =
                (android.app.AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
            return am == null || am.canScheduleExactAlarms();
        } catch (Throwable t) {
            return true;
        }
    }

    /** 是否已在电池优化白名单里。 */
    static boolean ignoringBattery(Context c) {
        try {
            android.os.PowerManager pm =
                (android.os.PowerManager) c.getSystemService(Context.POWER_SERVICE);
            return pm != null && pm.isIgnoringBatteryOptimizations(c.getPackageName());
        } catch (Throwable t) {
            return false;
        }
    }

    private OemHelper() {}
}
