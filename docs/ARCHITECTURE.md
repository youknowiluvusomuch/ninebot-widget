# 代码结构

13 个 Java 文件，零第三方依赖。按职责分四层：

```
┌─────────────────────────────────────────┐
│  UI 层                                   │
│  SetupActivity   设置页 + 权限自检        │
│  VoltWidgetProvider  4×2 小组件          │
│  VoltProvider2       2×1 小组件          │
└──────────────┬──────────────────────────┘
               │
┌──────────────▼──────────────────────────┐
│  调度层                                   │
│  Ticker          1–180 分钟闹钟调度       │
│  TickReceiver    闹钟落地点（广播）        │
│  BootReceiver    开机 / 覆盖安装后恢复     │
└──────────────┬──────────────────────────┘
               │
┌──────────────▼──────────────────────────┐
│  业务层                                   │
│  VoltService     拉数据 + 渲染            │
│  Battery         电压 → 电量百分比         │
│  Store           本地配置与缓存            │
│  OemHelper       国产 ROM 权限引导         │
└──────────────┬──────────────────────────┘
               │
┌──────────────▼──────────────────────────┐
│  网络 / 加密层                             │
│  Api      九号云接口                       │
│  Crypt    加密 + Passport 签名             │
│  Json     极简 JSON 解析                   │
└─────────────────────────────────────────┘
```

---

## 数据流

### 定时刷新

```
AlarmManager 到点
      ↓
TickReceiver.onReceive()        ← 广播接收器，不受后台 Service 限制
      ↓
VoltService.refresh()           ← 网络请求（在独立线程）
      ├→ Store.ensureSession()  ← token 快过期就先刷新
      ├→ Api.vehicles()         ← 首次运行才调，SN 缓存下来
      ├→ Api.battery()          ← ★ 拿 bms_volt
      └→ Api.summary()          ← 可选，拿续航
      ↓
写入 Store（volt / pct / temp / updated ...）
      ↓
VoltService.push()              ← 通知两个小组件重绘
      ↓
Ticker.start()                  ← 排下一次闹钟
```

### 手动点击刷新

```
用户点电压数字
      ↓
PendingIntent.getBroadcast → TickReceiver
      ↓
（同上）
```

### 首次登录

```
SetupActivity.doSave()
      ↓
Api.passportLogin(phone, pass)   ← 密码只在这里出现
      ↓
Store.saveTokens()               ← 只存 token，密码丢弃
      ↓
Api.businessLogin() → biz_uid
      ↓
VoltService.refresh()            ← 顺便拉一次数据
      ↓
Ticker.start()                   ← 启动定时
```

---

## 各文件职责

### 网络 / 加密

**`Crypt.java`**（约 400 行，最复杂的一个）
- `deriveKey(a,b,c,d)` —— 九号的 AES 密钥派生，靠位运算
- `buildWrapper()` / `buildInner()` —— 构造加密前明文
- `encryptRequest()` / `decryptResponse()` —— 请求加密 / 响应解密
- `passportSign()` —— Passport 登录的 SHA-256 签名
- `androidB64()` —— 九号特有的 base64（每 76 字符换行）
- 自己实现 base64，不依赖 `android.util.Base64`，方便桌面端测试

**`Api.java`**
- 四个接口的封装
- 通用请求头构造
- gzip 处理（九号响应用 gzip，不解压会 UTF-8 报错）
- 时间戳、nonce、随机 device-id

**`Json.java`**
- 200 行的极简 JSON 解析器
- 只支持本接口用到的类型（object / array / string / number / bool / null）
- 因为不想引入 Gson/Jackson（增加 APK 体积和依赖）

> 为什么不用 `org.json`？Android 自带 `org.json`，
> 但那样就没法在桌面 JVM 上跑同一份代码做联调了。
> 自己写一个 200 行的解析器，换来「加密逻辑可以脱离 Android 单测」。

### 调度

**`Ticker.java`**
- `minutes()` / `setMinutes()` —— 读写用户选的间隔，钳在 1–180
- `start()` —— `AlarmManager.setExactAndAllowWhileIdle`，落地点是**广播**
- `stop()` —— 取消
- `askExactAlarmPermission()` —— Android 12+ 引导去开精确闹钟

> **关键坑**：必须用 `PendingIntent.getBroadcast` 而不是 `getService`。
> Android 8+ 会**静默拒绝**后台启动 Service，表现就是「闹钟设了但从不刷新，
> 流量 0 B」。这个 bug 我踩过，排查了很久。

**`TickReceiver.java`**
- 广播接收器
- `goAsync()` + 独立线程 —— 因为网络请求不能在主线程
- 刷完排下一次闹钟，形成循环
- 用 `PendingResult.finish()` 告诉系统「我还没死」

**`BootReceiver.java`**
- 监听 `BOOT_COMPLETED` / `MY_PACKAGE_REPLACED` / `TIME_SET` / `TIMEZONE_CHANGED`
- 重新排闹钟（重启后 AlarmManager 里的一切都会清空）

### 业务

**`VoltService.java`**
- `refresh()` —— 核心：拉数据、写缓存
- `push()` —— 通知两个组件重绘
- `start()` —— 前台场景（设置页点刷新）直接起 Service
- `request()` —— 后台场景（小组件、定时器）走广播

**`Battery.java`**
- 电压 → 电量百分比的核心算法
- 两个平台（72V=20串 / 76V=21串）的串数定义
- 三元锂放电曲线锚点 + 分段线性插值
- 平台选择的读写（`getPlatform` / `setPlatform`）
- 详见 [BATTERY.md](BATTERY.md)

**`Store.java`**
- `SharedPreferences` 封装
- `ensureSession()` —— token 过期就先刷新
- 只存 token，**不存密码**（`relogin()` 已被删除）

**`OemHelper.java`**
- 检测后台白名单、精确闹钟状态
- 跳转到各家 ROM 的耗电管理页
- 因为国产 ROM 路径各不相同，这里做了多路兜底

### UI

**`SetupActivity.java`**
- 手机号 / 密码输入
- 刷新间隔滑动条（1–180 分钟）
- 自动刷新开关
- **权限自检面板** —— 显示闹钟响过几次、刷新成功几次、最近错误
- 三个引导按钮（后台白名单 / 精确闹钟 / 重启定时器）

**`VoltWidgetProvider.java`** / **`VoltProvider2.java`**
- `RemoteViews` 渲染
- 因为没有 Activity，只能用 `RemoteViews` 支持的控件（TextView / LinearLayout 等）
- 点击事件用 `PendingIntent`

---

## 几个设计取舍

### 为什么用广播而不是 Service

见上文。总结：Android 8+ 禁止后台启动 Service，闹钟落地必须用广播。

### 为什么自己写 JSON 和 Base64

为了「加密逻辑能脱离 Android 跑」。
开发时在桌面 JVM 上用同一份 `Crypt.java` + `Api.java` 联调，比反复装 APK 快得多。

### 为什么不用 WorkManager

WorkManager 的最小周期是 **15 分钟**，做不到 1 分钟。
所以用 `AlarmManager.setExactAndAllowWhileIdle`。

代价是要自己处理权限引导和各 ROM 的后台限制。

### 为什么不保存密码

安全优先。代价是 token 过期后需要手动重登（约一个月一次）。

如果哪天想加「自动重登」，在 `Store` 里存密码即可，但**不建议**。

### 为什么只有一个 Activity

小组件类应用不需要复杂的导航。所有设置塞在一个可滚动的 `LinearLayout` 里，
连布局 XML 都没用（纯代码构造），减少资源文件。

代价是可维护性一般，但文件少，改起来反而直观。

---

## 想改代码的话

常见的几个改动点：

| 想改什么 | 改哪里 |
|---|---|
| 显示内容 / 排版 | `res/layout/widget_volt.xml` |
| 加字段（比如锁车状态） | `VoltService.refresh()` 存 → `Store` → Provider 里读 |
| 换配色 / 字色 | `res/drawable/bg_widget.xml`、layout 里的 `textColor` |
| 加新尺寸小组件 | 新建 Provider + layout + `res/xml/*_info.xml` + Manifest 注册 |
| 改刷新下限 | `Ticker.MIN_MINUTES` |
| 支持其他品牌电动车 | 换掉 `Api.java` 里的接口实现，其他层不用动 |
