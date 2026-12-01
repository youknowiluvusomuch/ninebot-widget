package com.dsh.ninewidget;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.zip.GZIPInputStream;

/** 九号云接口：passport 登录 / 业务登录 / 车辆电池电压。 */
final class Api {
    static final String PASSPORT_BASE = "https://api-passport-bj.ninebot.com";
    static final String BIZ_BASE = "https://api-jhcx-v6-bj.ninebot.com";
    static final String EBIKE_BASE = "https://ebike.ninebot.com";
    static final String MOTOR_BASE = "https://steeldust.ninebot.com";

    static final String CLIENT_VER = "610063322";
    static final String APP_VERSION = "610063322";
    static final String OS_VERSION = "13";
    static final String PLATFORM_VER = "13 Xiaomi";
    static final String RN_VERSION = "743";
    static final String CLIENT_KEY = "e177176a-3b3e-1513-e26e-d1123034cb66";

    static final String PATH_LOGIN = "/v6/user/login";
    static final String PATH_REFRESH = "/v3/user/refresh";
    static final String PATH_BIZ_LOGIN = "/user/user/login";
    static final String PATH_MY_VEHICLE = "/vehicle/binding/my-vehicle";
    static final String PATH_BATTERY = "/v6/vehicle/battery-info";
    static final String PATH_DESKTOP = "/vehicle/vehicle/desktop-component";

    private static final SecureRandom RND = new SecureRandom();

    // ---------------- HTTP ----------------

    private static String read(InputStream in, String enc) throws Exception {
        InputStream s = in;
        if (enc != null && enc.toLowerCase().contains("gzip")) s = new GZIPInputStream(in);
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = s.read(buf)) > 0) bo.write(buf, 0, n);
        s.close();
        return new String(bo.toByteArray(), StandardCharsets.UTF_8);
    }

    private static String post(String url, Map<String, String> headers, String body,
                               boolean gzipAccept) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setRequestMethod("POST");
        c.setConnectTimeout(12000);
        c.setReadTimeout(20000);
        c.setDoOutput(true);
        for (Map.Entry<String, String> e : headers.entrySet()) {
            c.setRequestProperty(e.getKey(), e.getValue());
        }
        if (gzipAccept) c.setRequestProperty("Accept-Encoding", "gzip");
        c.getOutputStream().write(body.getBytes(StandardCharsets.UTF_8));
        int code = c.getResponseCode();
        InputStream in = code >= 400 ? c.getErrorStream() : c.getInputStream();
        String text = in == null ? "" : read(in, c.getContentEncoding());
        if (code >= 400) throw new RuntimeException("HTTP " + code + ": " + text);
        return text;
    }

    // ---------------- Passport ----------------

    static Map<String, String> passportLogin(String phone, String password) throws Exception {
        long ts = System.currentTimeMillis();
        String body = "{\"areaCode\":\"86\",\"device\":\"ANDROID\",\"password\":"
            + Crypt.jstr(password) + ",\"username\":" + Crypt.jstr(phone) + "}";
        Map<String, String> sign = new LinkedHashMap<>();
        sign.put("app_version", APP_VERSION);
        sign.put("areaCode", "86");
        sign.put("device", "ANDROID");
        sign.put("os", "Android");
        sign.put("os_language", "zh-hans-cn");
        sign.put("os_version", OS_VERSION);
        sign.put("password", password);
        sign.put("timestamp", String.valueOf(ts));
        sign.put("username", phone);

        Map<String, String> h = new LinkedHashMap<>();
        h.put("App_version", APP_VERSION);
        h.put("Clientid", "vehicle_app_prod");
        h.put("Content-Type", "application/json; charset=UTF-8");
        h.put("Os", "Android");
        h.put("Os_language", "zh-hans-cn");
        h.put("Os_version", OS_VERSION);
        h.put("Timestamp", String.valueOf(ts));
        h.put("Sign", Crypt.passportSign(PATH_LOGIN, sign));

        String resp = post(PASSPORT_BASE + PATH_LOGIN, h, body, true);
        Map<String, Object> j = Json.obj(resp);
        String rc = Json.str(j.get("resultCode"));
        if (!"90000".equals(rc)) {
            throw new RuntimeException("登录失败：" + Json.str(j.get("resultDesc")));
        }
        @SuppressWarnings("unchecked")
        Map<String, Object> d = (Map<String, Object>) j.get("data");
        Map<String, String> tok = new LinkedHashMap<>();
        tok.put("access_token", Json.str(d.get("access_token")));
        tok.put("refresh_token", Json.str(d.get("refresh_token")));
        tok.put("uuid", Json.str(d.get("uuid")));
        tok.put("validity", Json.str(d.get("accessTokenValidity")));
        return tok;
    }

    static Map<String, String> passportRefresh(String accessToken, String refreshToken) throws Exception {
        long ts = System.currentTimeMillis();
        String body = "{\"access_token\":" + Crypt.jstr(accessToken)
            + ",\"device\":\"ANDROID\",\"refresh_token\":" + Crypt.jstr(refreshToken) + "}";
        Map<String, String> sign = new LinkedHashMap<>();
        sign.put("access_token", accessToken);
        sign.put("app_version", APP_VERSION);
        sign.put("device", "ANDROID");
        sign.put("os", "Android");
        sign.put("os_language", "zh-hans-cn");
        sign.put("os_version", OS_VERSION);
        sign.put("refresh_token", refreshToken);
        sign.put("timestamp", String.valueOf(ts));

        Map<String, String> h = new LinkedHashMap<>();
        h.put("App_version", APP_VERSION);
        h.put("Clientid", "vehicle_app_prod");
        h.put("Content-Type", "application/json; charset=UTF-8");
        h.put("Os", "Android");
        h.put("Os_language", "zh-hans-cn");
        h.put("Os_version", OS_VERSION);
        h.put("Timestamp", String.valueOf(ts));
        h.put("Sign", Crypt.passportSign(PATH_REFRESH, sign));

        String resp = post(PASSPORT_BASE + PATH_REFRESH, h, body, true);
        Map<String, Object> j = Json.obj(resp);
        if (!"90000".equals(Json.str(j.get("resultCode")))) {
            throw new RuntimeException("刷新失败：" + Json.str(j.get("resultDesc")));
        }
        @SuppressWarnings("unchecked")
        Map<String, Object> d = (Map<String, Object>) j.get("data");
        Map<String, String> tok = new LinkedHashMap<>();
        tok.put("access_token", Json.str(d.get("access_token")));
        tok.put("refresh_token", Json.str(d.get("refresh_token")));
        tok.put("validity", Json.str(d.get("accessTokenValidity")));
        return tok;
    }

    // ---------------- 业务层（加密） ----------------

    private static Map<String, String> bizHeaders(String accessToken, int businessType, String deviceId) {
        Map<String, String> h = new LinkedHashMap<>();
        h.put("User-Agent", "okhttp/4.9.1");
        h.put("Business-Type", String.valueOf(businessType));
        h.put("Cache-Control", "no-cache");
        h.put("Client-Ver", CLIENT_VER);
        h.put("Content-Type", "text/html;charset=UTF-8");
        h.put("Debug", "0");
        h.put("Device-Id", deviceId);
        h.put("Language", "zh");
        h.put("Login-Country", "CN");
        h.put("Need_decrypt", "1");
        h.put("Ninebot-Version", "2");
        h.put("Platform", "Android");
        h.put("Platform-Ver", OS_VERSION);
        h.put("Regionx", "bj");
        h.put("Request-Id", Crypt.randHex(16));
        h.put("Service-Time", String.valueOf(System.currentTimeMillis()));
        h.put("Sys-Language", "zh-hans-cn");
        if (accessToken != null) {
            h.put("Access_token", accessToken);
            h.put("Accept", "application/json");
            h.put("Rn-Module", "Track");
            h.put("Rn-Ver", RN_VERSION);
            h.put("Rn-Version", "0");
        }
        return h;
    }

    private static LinkedHashMap<String, Object> commonParams(String deviceId) {
        LinkedHashMap<String, Object> p = new LinkedHashMap<>();
        p.put("sys_language", "zh-hans-cn");
        p.put("client_ver", CLIENT_VER);
        p.put("device_id", deviceId);
        p.put("regionx", "bj");
        p.put("language", "zh");
        p.put("ostype", "and");
        p.put("lang", "zh");
        p.put("platform_ver", PLATFORM_VER);
        p.put("platform", "android");
        p.put("login_country", "CN");
        return p;
    }

    private static String encryptedCall(String host, String path, LinkedHashMap<String, Object> params,
                                        String accessToken, int businessType, String deviceId)
        throws Exception {
        String inner = Crypt.buildInner(params);
        Crypt.Req req = Crypt.encryptRequest(inner.getBytes(StandardCharsets.UTF_8));
        String resp = post(host + path, bizHeaders(accessToken, businessType, deviceId), req.body, true);
        Map<String, Object> outer = Json.obj(resp);
        String r = Json.str(outer.get("r"));
        if (r == null || r.isEmpty()) throw new RuntimeException("响应缺少 r 字段");
        return Crypt.decryptResponse(r, req);
    }

    static String businessLogin(Map<String, String> tok, String deviceId) throws Exception {
        LinkedHashMap<String, Object> p = commonParams(deviceId);
        p.put("access_token", tok.get("access_token"));
        p.put("uuid", nz(tok.get("uuid")));
        p.put("token", tok.get("access_token"));
        p.put("refresh_token", nz(tok.get("refresh_token")));
        p.put("region", "bj");
        p.put("serviceTime", System.currentTimeMillis());
        p.put("nonce", Crypt.nonce());
        String resp = encryptedCall(BIZ_BASE, PATH_BIZ_LOGIN, p, null, 0, deviceId);
        String code = Json.field(resp, "code");
        if (!"0".equals(code) && !"1".equals(code)) {
            throw new RuntimeException("业务登录失败：code=" + code);
        }
        String uid = Json.field(resp, "data.uid");
        if (uid == null) throw new RuntimeException("业务登录缺少 uid");
        return uid;
    }

    /** 车辆列表 → [sn, 车型名] */
    static String[] vehicles(String accessToken, String uid, String deviceId) throws Exception {
        String[] hosts = {MOTOR_BASE, EBIKE_BASE};
        String[] types = {"64", "65"};
        for (int i = 0; i < hosts.length; i++) {
            LinkedHashMap<String, Object> p = commonParams(deviceId);
            p.put("access_token", accessToken);
            p.put("uid", nz(uid));
            p.put("vehicle_type", types[i]);
            p.put("serviceTime", System.currentTimeMillis());
            p.put("nonce", Crypt.nonce());
            String resp = encryptedCall(hosts[i], PATH_MY_VEHICLE, p, accessToken, 2, deviceId);
            String sn = Json.field(resp, "data.0.wnumber");
            if (sn != null) {
                String name = Json.field(resp, "data.0.vehicle_name");
                return new String[] {sn, name == null ? "九号电动车" : name};
            }
        }
        throw new RuntimeException("账号下没有找到车辆");
    }

    /** 电池详情：bms_volt / electricity / charging / bat_temp */
    static Map<String, String> battery(String accessToken, String uid, String deviceId, String sn)
        throws Exception {
        LinkedHashMap<String, Object> p = commonParams(deviceId);
        p.put("access_token", accessToken);
        p.put("uid", nz(uid));
        p.put("wnumber", sn);
        p.put("serviceTime", System.currentTimeMillis());
        p.put("nonce", Crypt.nonce());
        String resp = encryptedCall(MOTOR_BASE, PATH_BATTERY, p, accessToken, 2, deviceId);
        String code = Json.field(resp, "code");
        if (!"0".equals(code) && !"1".equals(code)) {
            throw new RuntimeException("取电池信息失败：code=" + code + " " + Json.field(resp, "desc"));
        }
        Map<String, String> o = new LinkedHashMap<>();
        o.put("volt", Json.field(resp, "data.battery_list.0.bms_volt"));
        o.put("pct", Json.field(resp, "data.battery_list.0.electricity"));
        if (o.get("pct") == null) o.put("pct", Json.field(resp, "data.electricity"));
        o.put("temp", Json.field(resp, "data.battery_list.0.bat_temp"));
        o.put("charging", Json.field(resp, "data.charging"));
        o.put("cycles", Json.field(resp, "data.battery_list.0.bms_cycle"));
        return o;
    }

    /** 桌面卡片：剩余里程 / 锁车 / 充电 */
    static Map<String, String> summary(String accessToken, String deviceId, String sn) throws Exception {
        LinkedHashMap<String, Object> p = commonParams(deviceId);
        p.put("access_token", accessToken);
        p.put("sn_str", sn);
        p.put("serviceTime", System.currentTimeMillis());
        p.put("nonce", Crypt.nonce());
        String resp = encryptedCall(EBIKE_BASE, PATH_DESKTOP, p, accessToken, 2, deviceId);
        Map<String, String> o = new LinkedHashMap<>();
        o.put("pct", Json.field(resp, "data.0.dump_energy"));
        o.put("mileage", Json.field(resp, "data.0.estimate_mileage"));
        o.put("lock", Json.field(resp, "data.0.loc.lock"));
        o.put("charging", Json.field(resp, "data.0.charging"));
        return o;
    }

    private static String nz(String s) { return s == null ? "" : s; }

    static String randomDeviceId() {
        byte[] b = new byte[16];
        RND.nextBytes(b);
        return Crypt.hex(b);
    }

    private Api() {}
}
