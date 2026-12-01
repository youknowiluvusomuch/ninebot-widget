# 构建说明

本项目**不需要 Android Studio，不需要 Gradle**。只用四个命令行工具就能出 APK：

```
aapt  →  javac  →  d8  →  apksign.py
```

这样设计的原因是：项目很小（13 个 Java 文件），Gradle 那套下载依赖反而更慢；
而且这套流程能在手机 Termux 里跑起来。

---

## 一、准备工具

### Linux / macOS

```bash
# JDK 17
sudo apt install openjdk-17-jdk-headless        # Debian / Ubuntu
brew install openjdk@17                          # macOS

# Python 3 + cryptography（签名用）
pip install cryptography

# Android 命令行工具
# 装 Android SDK command-line tools 后：
sdkmanager "platforms;android-34" "build-tools;34.0.0"
```

装好后确认这几个文件存在：

| 变量 | 典型路径 |
|---|---|
| `ANDROID_JAR` | `$ANDROID_HOME/platforms/android-34/android.jar` |
| `AAPT` | `$ANDROID_HOME/build-tools/34.0.0/aapt` |
| `D8_JAR` | `$ANDROID_HOME/build-tools/34.0.0/lib/d8.jar` |
| `ZIPALIGN` | `$ANDROID_HOME/build-tools/34.0.0/zipalign` |

### Android 手机（Termux）

本项目的构建流程最初就是在手机上跑通的。要点：

```bash
pkg install openjdk-17 aapt apksigner d8 zipalign python
pip install cryptography
```

> **注意**：Termux 里的 `aapt` / `zipalign` 依赖 `libc++_shared.so`、`libpng16.so`、
> `libz.so.1` 等动态库。如果直接运行报
> `CANNOT LINK EXECUTABLE ... library "libz.so.1" not found`，
> 需要把 Termux 的库目录加进 `LD_LIBRARY_PATH`：
>
> ```bash
> export LD_LIBRARY_PATH=$PREFIX/lib
> ```
>
> 但 `javac` / `java` **不能**带这个环境变量（会破坏它们自己的库查找），
> 所以构建时最好给 `aapt` 和 `zipalign` 各包一个小脚本，只在脚本内设置。

---

## 二、构建

```bash
# 如果已有自己的密钥，放到 keys/ 下（key.pem + cert.pem）
# 没有的话构建脚本会自动调用 tools/genkey.py 生成

export ANDROID_JAR=$ANDROID_HOME/platforms/android-34/android.jar
export D8_JAR=$ANDROID_HOME/build-tools/34.0.0/lib/d8.jar
export AAPT=$ANDROID_HOME/build-tools/34.0.0/aapt
export ZIPALIGN=$ANDROID_HOME/build-tools/34.0.0/zipalign

bash tools/build.sh
```

产物在 `build/ninebot-widget.apk`。

### 构建脚本做了什么

1. `aapt package -m` 由 `AndroidManifest.xml` + `res/` 生成 `R.java`
2. `javac` 编译所有 Java（`-source 8 -target 8`，兼容旧设备）
3. `d8` 把 `.class` 转成 `classes.dex`（`--min-api 26`）
4. `aapt package` 打包资源和清单
5. 用 Python 把 `classes.dex` 塞进 APK（zip 追加）
6. `zipalign -p 4` 对齐（4 字节对齐 + `.so` 页对齐）
7. `tools/apksign.py` 打 v2 签名

---

## 三、关于签名

`tools/apksign.py` 是**纯 Python 的 APK Signature Scheme v2 实现**，
不依赖 JVM，也不依赖 `apksigner.jar`。之所以自己写，是因为在手机上跑
`java -jar apksigner.jar` 很容易被系统 OOM killer 杀掉。

它实现的内容：

- 分块摘要：每块 = `SHA256(0xa5 ‖ u32(块长) ‖ 块内容)`，块大小 1 MiB
- 顶层摘要：`SHA256(0x5a ‖ u32(块数) ‖ 所有块摘要)`
- 签名块插入到 ZIP 中央目录之前，同步修正 EOCD 里的中央目录偏移
- 签名算法 `SHA256withRSA`（算法 ID `0x0103`）
- 摘要覆盖三段：`[0, cd_offset)`、`[cd_offset, cd_offset+cd_size)`、EOCD 到文件尾

> **提醒**：这个实现只做 v2。因为 `minSdkVersion = 26`（Android 8.0），
> 而 Android 7.0 起只认 v2 就能安装，不需要 v1（JAR 签名）。

### 校验

```bash
apksigner verify -v --min-sdk-version 26 build/ninebot-widget.apk
```

应输出：

```
Verifies
Verified using v2 scheme (APK Signature Scheme v2): true
```

### 密钥安全

`keys/key.pem` 是你的签名私钥。**同一个 App 的所有版本必须用同一把密钥**，
否则用户升级会报「应用未安装」。

- 备份好 `keys/` 目录
- 不要把 `keys/` 提交到公开仓库（`.gitignore` 已排除）
- 如果你要发版给别人用，一旦丢了这个密钥，就只能让用户先卸载再装新版

---

## 四、常见构建问题

**`error: cannot find symbol R`**
`R.java` 没生成成功。检查 `aapt` 是否可执行、`res/` 目录是否完整。

**`ExceptionInInitializerError` / `InvalidAlgorithmParameterException: trustAnchors`**
JDK 的 `cacerts` 有问题。本项目不联网下载依赖，不影响构建；
如果签名报错，检查 `python3 -c "import cryptography"` 是否正常。

**`java.lang.OutOfMemoryError` 或进程被 Killed**
`d8` 比较吃内存。构建脚本已加 `-Xmx384m`，如果还是被杀，
尝试 `-Xmx256m` 并关掉其他 App。

**`aapt: CANNOT LINK EXECUTABLE ... libz.so.1 not found`**
见上文 Termux 说明，需要 `LD_LIBRARY_PATH`，但只对 aapt / zipalign 生效。

---

## 五、不开 Gradle 的代价

诚实地说，这套流程有一些不便：

- 没有依赖管理（本项目也刻意不引入任何第三方库，全部手写，所以没关系）
- 没有 lint / 单元测试（验证靠装到真机上看）
- IDE 里不能直接点 Run（可以用 `adb install` 或直接拷 APK）

对一个 13 个文件、零依赖的小项目来说，这些代价可以接受。
