# 九号云接口说明

本项目读取电池电压，只用到 **4 个读接口**。这里记录接口路径、请求字段和响应字段，
方便后续维护 —— 九号官方随时可能改，届时需要照着这里改代码。

> ⚠️ 这些是九号出行 App 的**私有接口**，不是公开 API。
> 本文档仅记录本项目实际用到的部分，用于学习与维护。
> 请勿高频请求，请勿用于商业用途。

---

## 一、整体链路

```
passport 登录（明文 + SHA256 签名）
      ↓  拿到 access_token
业务登录（AES + RSA 加密层）
      ↓  拿到 uid
车辆列表  →  电池信息 / 桌面卡片
```

涉及三个域名：

| 常量 | 域名 | 用途 |
|---|---|---|
| `PASSPORT_BASE` | `api-passport-bj.ninebot.com` | 账号登录、token 刷新 |
| `BIZ_BASE` | `api-jhcx-v6-bj.ninebot.com` | 业务登录 |
| `EBIKE_BASE` | `ebike.ninebot.com` | 车辆列表、桌面卡片 |
| `MOTOR_BASE` | `steeldust.ninebot.com` | 车辆列表、电池信息 |

`bj` 是区域（北京），`regionx` / `region` 字段都传 `bj`。

---

## 二、Passport 登录

**`POST https://api-passport-bj.ninebot.com/v6/user/login`**

请求头：

```
App_version: 610063322
Clientid:    vehicle_app_prod
Content-Type: application/json; charset=UTF-8
Os:          Android
Os_language: zh-hans-cn
Os_version:  13
Timestamp:   <毫秒时间戳>
Sign:        <签名>
Accept-Encoding: gzip
```

请求体：

```json
{"areaCode":"86","device":"ANDROID","password":"<密码>","username":"<手机号>"}
```

### Sign 的计算

把参与签名的字段**按 key 字典序排序**，拼成 `k1=v1&k2=v2&...`，
再对整串做 SHA-256 取小写 hex。

参与字段（共 11 个，`clientKey` 自动补）：

```
app_version, areaCode, device, os, os_language, os_version,
password, timestamp, url, username, clientKey
```

其中 `url` 是接口路径 `/v6/user/login`，
`clientKey` 是固定值 `e177176a-3b3e-1513-e26e-d1123034cb66`。

响应（注意是 gzip 压缩的，要解压）：

```json
{
  "resultCode": "90000",
  "resultDesc": "success",
  "data": {
    "uuid": "...",
    "phone": "...",
    "access_token": "...",
    "refresh_token": "...",
    "accessTokenValidity": 1797450976353,
    "region": "bj"
  }
}
```

- **成功判定是 `resultCode == "90000"`**，不是 `code == 0`。这个坑踩过。
- `accessTokenValidity` 是**毫秒绝对时间戳**，用来判断何时刷新。

---

## 三、Token 刷新

**`POST https://api-passport-bj.ninebot.com/v3/user/refresh`**

签名方式同上，`url` 换成 `/v3/user/refresh`，参与字段换成
`access_token` / `refresh_token` 等。

响应同为 `resultCode == "90000"` 判定成功。

> 本项目在 `Store.ensureSession()` 里，当 token 剩余有效期 < 5 分钟时自动刷新。
> 刷新失败则提示用户重新登录（因为**不保存密码**）。

---

## 四、加密层（网易 NET 加密）

业务接口用一套自定义加密。概括：

**请求**

```
明文 wrapper = {
  "data":          AndroidB64(业务 JSON),
  "keyDataOne":    kd1,   // randHex(11)
  "keyDataTwo":    kd2,   // randHex(11)
  "keyDataThree":  kd3,   // randHex(10)
  "keyDataFour":   kd4,   // randCharset(8, 69字符集)
  "platform":      2,
  "timeStamp":     <Unix 秒>
}
wire body = {
  "d": base64(AES-128-CBC(wrapper, key=GenKReq(), iv=0)),
  "h": md5hex(wrapper),
  "k": base64(RSA-1024-PKCS1(GenKReq())),
  "p": "101",
  "t": "0"
}
```

**响应**

```
{ "r": base64(AES-128-CBC 密文) }
  → 解密 key = DeriveKey(kd1, kd2, kd3, kd4)
  → wrapper JSON
  → data 字段 AndroidB64 解码
  → 业务 JSON
```

**业务 JSON** 需要带 `checkcode`：

```
checkcode = md5(不含 checkcode 的紧凑 JSON).uppercase()
```

字段顺序必须与 App 一致（`LinkedHashMap` 保证），不能排序。

### 关键常量

| 名称 | 值 |
|---|---|
| `CLIENT_VER` / `APP_VERSION` | `610063322` |
| `RN_VER` | `743` |
| `CLIENT_KEY` | `e177176a-3b3e-1513-e26e-d1123034cb66` |
| `platform`（wrapper 内） | `2` |
| `p` / `t`（wire） | `"101"` / `"0"` |

这些实现都在 `Crypt.java` 里，约 150 行。

---

## 五、业务登录

**`POST https://api-jhcx-v6-bj.ninebot.com/user/user/login`**

业务参数（公共 10 个字段，顺序固定）：

```
sys_language=zh-hans-cn, client_ver, device_id, regionx=bj, language=zh,
ostype=and, lang=zh, platform_ver, platform=android, login_country=CN
```

再加 `access_token` / `uuid` / `token` / `refresh_token` / `region` /
`serviceTime` / `nonce`，最后补 `checkcode`。

响应：

```json
{"code":1,"data":{"uid":"...","username":"...","nickname":"..."},"desc":"成功"}
```

> **坑**：业务接口成功码是 `code == 1`（不是 0）。
> Passport 是 `resultCode == "90000"`，业务是 `code == 1`，两者不同。

---

## 六、车辆列表

向两个域名各请求一次，合并去重：

```
POST https://steeldust.ninebot.com/vehicle/binding/my-vehicle   (vehicle_type=64)
POST https://ebike.ninebot.com/vehicle/binding/my-vehicle       (vehicle_type=65)
```

请求参数额外加：`access_token` / `uid` / `vehicle_type` / `serviceTime` / `nonce`。

响应 `data` 是车辆数组，本项目只取：

| 字段 | 含义 |
|---|---|
| `wnumber` | 车辆序列号，后续接口的 `sn` / `wnumber` 都传它 |
| `vehicle_name` | 车型名，显示在小组件标题 |

---

## 七、电池信息（本项目核心）

**`POST https://steeldust.ninebot.com/v6/vehicle/battery-info`**

请求参数额外加：`access_token` / `uid` / `wnumber=<SN>` / `serviceTime` / `nonce`。

响应：

```json
{
  "code": 1,
  "data": {
    "charging": 0,
    "electricity": 83,
    "battery_list": [
      {
        "electricity": "83",     // 电量 %
        "bat_temp":    "27",     // 电池温度 ℃
        "bms_volt":    "87.0",   // ★ 电压 V —— 小组件显示的就是这个
        "bms_cycle":   "100"     // 循环次数
      }
    ]
  },
  "desc": "成功"
}
```

**`data.battery_list[0].bms_volt`** 就是要显示的电压，字符串，带一位小数。

> 没有 `battery_list` 的车型会走 `data.electricity` 兜底，
> 此时读不到电压，小组件会显示 `—`。

---

## 八、桌面卡片摘要（可选）

**`POST https://ebike.ninebot.com/vehicle/vehicle/desktop-component`**

请求参数额外加：`access_token` / `sn_str=<SN>`。

> **坑**：这里序列号的字段名是 `sn_str`，不是 `wnumber`。

响应 `data` 是数组，本项目取 `data[0]`：

| 字段 | 含义 |
|---|---|
| `dump_energy` | 电量 % |
| `estimate_mileage` | 预估续航 km |
| `ain` / `charging` | 是否充电中 |
| `loc.lock` | 是否锁车 |

这个接口是**可选**的 —— 失败不影响电压显示，只是续航那些信息空着。
`VoltService.refresh()` 里用 try/catch 包着。

---

## 九、请求头（业务接口通用）

```
User-Agent:       okhttp/4.9.1
Business-Type:    0（业务登录）/ 2（其他）
Client-Ver:       610063322
Content-Type:     text/html;charset=UTF-8
Device-Id:        <本机生成的 32 hex>
Language:         zh
Login-Country:    CN
Need_decrypt:     1
Ninebot-Version:  2
Platform:         Android
Platform-Ver:     13
Regionx:          bj
Request-Id:       <16 字节随机 hex>
Service-Time:     <毫秒时间戳>
Sys-Language:     zh-hans-cn
Access_token:     <有 token 时>
Accept:           application/json
Rn-Ver:           743
Rn-Version:       0
Rn-Module:        Track
```

`Device-Id` 在首次启动时随机生成并持久化，不代表真实设备。

---

## 十、频率与限制

九号接口没有公开的频率上限，但 App 的正常行为是：

- 打开首页时拉一次车辆 + 电池
- 停留在首页时大约每分钟刷新一次

本项目默认 15 分钟，最小 1 分钟。
**不建议设置 1 分钟以下**（本项目也不允许），既没必要也可能触发风控。

---

## 十一、致谢

加密层与接口细节的还原，参考了这些公开的逆向分析工作：

- [kxn/ninebot-recon](https://github.com/kxn/ninebot-recon) —— 云 API 逆向 + 加密层纯 Python 实现
- [likz0421/ninebot-go](https://github.com/likz0421/ninebot-go) —— Go 语言客户端
- [PrintNow/ninebot-monitor](https://github.com/PrintNow/ninebot-monitor) —— 数据采集与电量曲线

本项目只把用得到的部分（登录、车辆、电池）用 Java 重写，不含任何控制类接口。
