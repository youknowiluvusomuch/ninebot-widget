package com.dsh.ninewidget;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.Map;

/** 账号 / token / 车辆缓存。全部存在本机 SharedPreferences。 */
final class Store {
    private static final String PREF = "ninewidget";

    static String get(Context c, String k, String def) {
        return prefs(c).getString(k, def);
    }

    static void put(Context c, String k, String v) {
        prefs(c).edit().putString(k, v).apply();
    }

    static boolean getBool(Context c, String k, boolean def) {
        return prefs(c).getBoolean(k, def);
    }

    static void putBool(Context c, String k, boolean v) {
        prefs(c).edit().putBoolean(k, v).apply();
    }

    static int getInt(Context c, String k, int def) {
        return prefs(c).getInt(k, def);
    }

    static void putInt(Context c, String k, int v) {
        prefs(c).edit().putInt(k, v).apply();
    }

    static int incInt(Context c, String k) {
        int v = prefs(c).getInt(k, 0) + 1;
        prefs(c).edit().putInt(k, v).apply();
        return v;
    }

    static long getLong(Context c, String k, long def) {
        return prefs(c).getLong(k, def);
    }

    static void putLong(Context c, String k, long v) {
        prefs(c).edit().putLong(k, v).apply();
    }

    static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(PREF, Context.MODE_PRIVATE);
    }

    static String deviceId(Context c) {
        String d = get(c, "device_id", null);
        if (d == null) {
            d = Api.randomDeviceId();
            put(c, "device_id", d);
        }
        return d;
    }

    static boolean hasLogin(Context c) {
        return get(c, "access_token", null) != null;
    }

    static void saveTokens(Context c, Map<String, String> t) {
        if (t.get("access_token") != null) put(c, "access_token", t.get("access_token"));
        if (t.get("refresh_token") != null) put(c, "refresh_token", t.get("refresh_token"));
        if (t.get("uuid") != null) put(c, "uuid", t.get("uuid"));
        if (t.get("validity") != null) put(c, "validity", t.get("validity"));
    }

    static boolean tokenExpiring(Context c) {
        String v = get(c, "validity", null);
        if (v == null) return false;
        try {
            long ms = Long.parseLong(v);
            return ms - System.currentTimeMillis() < 300000L;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    /** 确保有可用的 access_token / business uid，需要时自动刷新或重登。 */
    static void ensureSession(Context c) throws Exception {
        String at = get(c, "access_token", null);
        String rt = get(c, "refresh_token", null);
        if (at == null) throw new RuntimeException("还没登录九号账号");

        if (tokenExpiring(c)) {
            try {
                Map<String, String> t = Api.passportRefresh(at, rt);
                if (t.get("access_token") != null) {
                    saveTokens(c, t);
                    at = t.get("access_token");
                }
            } catch (Exception e) {
                // 刷新失败：本机不存密码，只能提示重新填账号
                throw new RuntimeException("登录已过期，请打开 App 重新登录一次");
            }
        }

        String uid = get(c, "biz_uid", null);
        if (uid == null) {
            uid = Api.businessLogin(mapOf("access_token", at, "refresh_token", rt, "uuid", get(c, "uuid", "")),
                deviceId(c));
            put(c, "biz_uid", uid);
        }
    }

    static java.util.LinkedHashMap<String, String> mapOf(String... kv) {
        java.util.LinkedHashMap<String, String> m = new java.util.LinkedHashMap<>();
        for (int i = 0; i + 1 < kv.length; i += 2) m.put(kv[i], kv[i + 1] == null ? "" : kv[i + 1]);
        return m;
    }

    private Store() {}
}
