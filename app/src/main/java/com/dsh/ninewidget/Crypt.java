package com.dsh.ninewidget;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.MessageDigest;
import java.security.PublicKey;
import java.security.SecureRandom;
import java.security.spec.X509EncodedKeySpec;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.TreeMap;

import javax.crypto.Cipher;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/** 网易加密层 + passport 签名（照 ninebot_crypto.py 移植）。 */
final class Crypt {
    static final String RSA_PEM =
        "MIGfMA0GCSqGSIb3DQEBAQUAA4GNADCBiQKBgQDT3m0c/8y9c13PzaFbATEg+Zwd" +
        "kpPcCy0V21VKBBSx16ckVtLERAQ7EH8d6DqgEbyzayAwlQd1gDhUmx27hDWafXr9" +
        "/evUZkkBegcsNnKrIlh93lPKccjk+LDXS1TnDIIFiTlSbNnaYwehI/9pUbKCI3h7" +
        "yE0pum6hJh/9QtGPlwIDAQAB";

    static final String CHARSET_KREQ;
    static {
        StringBuilder sb = new StringBuilder();
        for (char c = '!'; c <= '~'; c++) sb.append(c);
        CHARSET_KREQ = sb.toString();
    }
    static final String CHARSET_KD4 =
        "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789;-_.,+/";
    static final String HEX = "0123456789abcdef";

    private static final SecureRandom RND = new SecureRandom();
    private static final char[] B64 =
        "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/".toCharArray();

    static String randChars(int n, String set) {
        StringBuilder sb = new StringBuilder(n);
        for (int i = 0; i < n; i++) sb.append(set.charAt(RND.nextInt(set.length())));
        return sb.toString();
    }

    static String randHex(int n) { return randChars(n, HEX); }

    /** GenNonce：16 随机字节 → 32 hex，首字节小写、其余大写。 */
    static String nonce() {
        byte[] raw = new byte[16];
        RND.nextBytes(raw);
        String h = hex(raw);
        return h.substring(0, 2).toLowerCase() + h.substring(2).toUpperCase();
    }

    static String hex(byte[] b) {
        StringBuilder sb = new StringBuilder(b.length * 2);
        for (byte x : b) { sb.append(HEX.charAt((x >> 4) & 0xF)); sb.append(HEX.charAt(x & 0xF)); }
        return sb.toString();
    }

    static byte[] md5(byte[] d) {
        try { return MessageDigest.getInstance("MD5").digest(d); }
        catch (Exception e) { throw new RuntimeException(e); }
    }

    static String sha256Hex(String s) {
        try {
            return hex(MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) { throw new RuntimeException(e); }
    }

    static int rol32(int v, int n) {
        n &= 31;
        if (n == 0) return v;
        return (v << n) | (v >>> (32 - n));
    }

    static int rol8acc(byte[] s) {
        int v = 0;
        for (byte b : s) v = rol32(v, 8) ^ (b & 0xFF);
        return v;
    }

    /** DeriveKey(A,B,C,D) → 16 字节 AES 密钥。 */
    static byte[] deriveKey(byte[] a, byte[] b, byte[] c, byte[] d) {
        int A = rol8acc(a), B = rol8acc(b), C = rol8acc(c), D = rol8acc(d);
        int x = A ^ C, y = B ^ D;
        int fx = rol32(x, 8) ^ x ^ rol32(x, 24);
        int gy = rol32(y, 8) ^ y ^ rol32(y, 24);
        int a1 = A ^ gy, b1 = B ^ fx, c1 = C ^ gy, d1 = D ^ fx;
        int out3 = (c1 & b1) ^ a1;
        int tmp = ~(c1 ^ d1 ^ ((c1 | d1) ^ b1));
        int out2 = out3 ^ tmp;
        int out1 = (tmp | out3) ^ ((c1 | d1) ^ b1);
        int out0 = (~((c1 | d1) ^ b1) & out2) ^ d1;
        byte[] k = new byte[16];
        putLE(k, 0, out0); putLE(k, 4, out1); putLE(k, 8, out2); putLE(k, 12, out3);
        return k;
    }

    private static void putLE(byte[] o, int off, int v) {
        o[off] = (byte) v; o[off + 1] = (byte) (v >> 8);
        o[off + 2] = (byte) (v >> 16); o[off + 3] = (byte) (v >> 24);
    }

    static byte[] aes(byte[] key, byte[] data, boolean enc) {
        try {
            Cipher c = Cipher.getInstance("AES/CBC/PKCS5Padding");
            SecretKeySpec ks = new SecretKeySpec(key, "AES");
            IvParameterSpec iv = new IvParameterSpec(new byte[16]);
            c.init(enc ? Cipher.ENCRYPT_MODE : Cipher.DECRYPT_MODE, ks, iv);
            return c.doFinal(data);
        } catch (Exception e) { throw new RuntimeException("aes: " + e, e); }
    }

    static byte[] rsaEncrypt(byte[] data) {
        try {
            byte[] der = unb64(RSA_PEM);
            PublicKey pk = KeyFactory.getInstance("RSA").generatePublic(new X509EncodedKeySpec(der));
            Cipher c = Cipher.getInstance("RSA/ECB/PKCS1Padding");
            c.init(Cipher.ENCRYPT_MODE, pk);
            return c.doFinal(data);
        } catch (Exception e) { throw new RuntimeException("rsa: " + e, e); }
    }

    /** 标准 base64，每 76 字符插 \n，末尾再补一个 \n。 */
    static String androidB64(byte[] data) {
        String b = b64(data);
        if (b.isEmpty()) return "";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < b.length(); i += 76) {
            sb.append(b, i, Math.min(i + 76, b.length())).append('\n');
        }
        return sb.toString();
    }

    static String b64(byte[] data) {
        StringBuilder sb = new StringBuilder((data.length + 2) / 3 * 4);
        int i = 0;
        while (i + 2 < data.length) {
            int n = ((data[i] & 0xFF) << 16) | ((data[i + 1] & 0xFF) << 8) | (data[i + 2] & 0xFF);
            sb.append(B64[(n >> 18) & 63]).append(B64[(n >> 12) & 63])
              .append(B64[(n >> 6) & 63]).append(B64[n & 63]);
            i += 3;
        }
        int rem = data.length - i;
        if (rem == 1) {
            int n = (data[i] & 0xFF) << 16;
            sb.append(B64[(n >> 18) & 63]).append(B64[(n >> 12) & 63]).append("==");
        } else if (rem == 2) {
            int n = ((data[i] & 0xFF) << 16) | ((data[i + 1] & 0xFF) << 8);
            sb.append(B64[(n >> 18) & 63]).append(B64[(n >> 12) & 63])
              .append(B64[(n >> 6) & 63]).append('=');
        }
        return sb.toString();
    }

    static byte[] unb64(String s) {
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c != '\n' && c != '\r' && c != ' ' && c != '\t') sb.append(c);
        }
        int end = sb.length();
        while (end > 0 && sb.charAt(end - 1) == '=') end--;
        ByteArrayOutputStream out = new ByteArrayOutputStream(end * 3 / 4 + 3);
        int buf = 0, bits = 0;
        for (int i = 0; i < end; i++) {
            int v = idx64(sb.charAt(i));
            if (v < 0) throw new RuntimeException("bad base64 char");
            buf = (buf << 6) | v;
            bits += 6;
            if (bits >= 8) {
                bits -= 8;
                out.write((buf >> bits) & 0xFF);
            }
        }
        return out.toByteArray();
    }

    private static int idx64(char c) {
        if (c >= 'A' && c <= 'Z') return c - 'A';
        if (c >= 'a' && c <= 'z') return c - 'a' + 26;
        if (c >= '0' && c <= '9') return c - '0' + 52;
        if (c == '+') return 62;
        if (c == '/') return 63;
        return -1;
    }

    /** jsonEscapeString：标准 5 转义 + 首尾引号。 */
    static String jstr(String s) {
        StringBuilder sb = new StringBuilder(s.length() + 2);
        sb.append('"');
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            switch (ch) {
                case '"': sb.append("\\\""); break;
                case '\\': sb.append("\\\\"); break;
                case '\n': sb.append("\\n"); break;
                case '\r': sb.append("\\r"); break;
                case '\t': sb.append("\\t"); break;
                default: sb.append(ch);
            }
        }
        sb.append('"');
        return sb.toString();
    }

    /** 按插入顺序紧凑输出（模拟 Go struct 序列化）。 */
    static String buildJson(Map<String, Object> m) {
        StringBuilder sb = new StringBuilder("{");
        boolean first = true;
        for (Map.Entry<String, Object> e : m.entrySet()) {
            if (!first) sb.append(',');
            first = false;
            sb.append(jstr(e.getKey())).append(':');
            Object v = e.getValue();
            if (v instanceof String) sb.append(jstr((String) v));
            else if (v instanceof Boolean) sb.append(((Boolean) v) ? "true" : "false");
            else sb.append(String.valueOf(v));
        }
        return sb.append('}').toString();
    }

    /** 内层业务 JSON：先算无 checkcode 的 MD5(大写) 作 checkcode，再输出完整 JSON。 */
    static String buildInner(Map<String, Object> params) {
        String noCc = buildJson(params);
        String cc = hex(md5(noCc.getBytes(StandardCharsets.UTF_8))).toUpperCase();
        LinkedHashMap<String, Object> full = new LinkedHashMap<>(params);
        full.put("checkcode", cc);
        return buildJson(full);
    }

    static String jsonEscapeString(String innerJson) { return jstr(innerJson); }

    /** BuildWrapper：platform=2，timeStamp=Unix 秒。 */
    static String buildWrapper(byte[] data, String kd1, String kd2, String kd3, String kd4,
                               int platform, long tsSec) {
        return "{\n" +
            "\t\"data\" : " + jstr(androidB64(data)) + ",\n" +
            "\t\"keyDataFour\" : \"" + kd4 + "\",\n" +
            "\t\"keyDataOne\" : \"" + kd1 + "\",\n" +
            "\t\"keyDataThree\" : \"" + kd3 + "\",\n" +
            "\t\"keyDataTwo\" : \"" + kd2 + "\",\n" +
            "\t\"platform\" : " + platform + ",\n" +
            "\t\"timeStamp\" : " + tsSec + "\n}\n";
    }

    /** 请求体 {d,h,k,p,t} + 解密所需的 kd1..4。 */
    static final class Req {
        String body;
        String kd1, kd2, kd3, kd4;
    }

    static Req encryptRequest(byte[] plain) {
        byte[] aesKey = randChars(16, CHARSET_KREQ).getBytes(StandardCharsets.UTF_8);
        Req r = new Req();
        r.kd1 = randHex(11);
        r.kd2 = randHex(11);
        r.kd3 = randHex(10);
        r.kd4 = randChars(8, CHARSET_KD4);
        long ts = System.currentTimeMillis() / 1000L;
        byte[] wrapper = buildWrapper(plain, r.kd1, r.kd2, r.kd3, r.kd4, 2, ts)
            .getBytes(StandardCharsets.UTF_8);
        String d = b64(aes( aesKey, wrapper, true));
        String h = hex(md5(wrapper));
        String k = b64(rsaEncrypt(aesKey));
        r.body = "{\"d\":\"" + d + "\",\"h\":\"" + h + "\",\"k\":\"" + k +
            "\",\"p\":\"101\",\"t\":\"0\"}";
        return r;
    }

    /** 解 {"r": b64} → wrapper JSON → data 字段 → 业务 JSON 文本。 */
    static String decryptResponse(String rB64, Req req) {
        byte[] key = deriveKey(req.kd1.getBytes(StandardCharsets.UTF_8),
                               req.kd2.getBytes(StandardCharsets.UTF_8),
                               req.kd3.getBytes(StandardCharsets.UTF_8),
                               req.kd4.getBytes(StandardCharsets.UTF_8));
        byte[] plain = aes(key, unb64(rB64), false);
        String wrapperJson = new String(plain, StandardCharsets.UTF_8);
        String data = Json.field(wrapperJson, "data");
        if (data == null) throw new RuntimeException("missing 'data' field in wrapper");
        return new String(unb64(data), StandardCharsets.UTF_8);
    }

    /** PassportSign：sha256(排序后 k=v&k=v)，clientKey 自动补。 */
    static String passportSign(String url, Map<String, String> params) {
        TreeMap<String, String> sorted = new TreeMap<>(params);
        sorted.put("clientKey", Api.CLIENT_KEY);
        sorted.put("url", url);
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, String> e : sorted.entrySet()) {
            if (sb.length() > 0) sb.append('&');
            sb.append(e.getKey()).append('=').append(e.getValue());
        }
        return sha256Hex(sb.toString());
    }

    private Crypt() {}
}
