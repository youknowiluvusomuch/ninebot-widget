#!/usr/bin/env bash
#
# 一键构建 APK。不依赖 Gradle / Android Studio。
#
# 前置要求：
#   - JDK 17（javac / java / keytool）
#   - Android build-tools：aapt、d8、zipalign
#   - android.jar（platform 34 或更高）
#   - python3 + cryptography（仅签名用）
#
# 这些工具怎么装见 docs/BUILD.md。
#
# 环境变量（都有默认值，按需覆盖）：
#   ANDROID_JAR   android.jar 路径
#   AAPT          aapt 可执行文件
#   D8_JAR        d8.jar 路径
#   ZIPALIGN      zipalign 可执行文件
#   KEYSTORE      签名密钥（.pem 私钥）
#   CERT          签名证书（.pem）
#
set -euo pipefail

cd "$(dirname "$0")/.."
ROOT="$(pwd)"

ANDROID_JAR="${ANDROID_JAR:-$ANDROID_HOME/platforms/android-34/android.jar}"
AAPT="${AAPT:-aapt}"
D8_JAR="${D8_JAR:-$ANDROID_HOME/build-tools/34.0.0/lib/d8.jar}"
ZIPALIGN="${ZIPALIGN:-zipalign}"

# 默认把密钥放在项目外，避免误提交
KEY_DIR="${KEY_DIR:-$HOME/.ninebot-widget-signing}"
KEYSTORE="${KEYSTORE:-$KEY_DIR/key.pem}"
CERT="${CERT:-$KEY_DIR/cert.pem}"

OUT_DIR="build"
mkdir -p "$OUT_DIR"

echo "==> 检查工具"
for t in javac java python3; do
  command -v "$t" >/dev/null || { echo "缺少 $t"; exit 1; }
done
[ -f "$ANDROID_JAR" ] || { echo "缺少 android.jar：$ANDROID_JAR"; exit 1; }
[ -f "$D8_JAR" ] || { echo "缺少 d8.jar：$D8_JAR"; exit 1; }
echo "    android.jar  = $ANDROID_JAR"
echo "    d8.jar       = $D8_JAR"

echo "==> 生成 R.java"
rm -rf "$OUT_DIR/gen" "$OUT_DIR/classes"
mkdir -p "$OUT_DIR/gen" "$OUT_DIR/classes"
"$AAPT" package -f -m \
  -J "$OUT_DIR/gen" \
  -M app/src/main/AndroidManifest.xml \
  -S app/src/main/res \
  -I "$ANDROID_JAR"

echo "==> 编译 Java"
find app/src/main/java "$OUT_DIR/gen" -name '*.java' > "$OUT_DIR/sources.txt"

# javac 在内存紧张的机器上也会被 OOM killer 杀掉，同样带降堆重试
JAVAC_OK=0
for heap in 256m 192m 128m 96m; do
  for attempt in 1 2 3; do
    if javac -J-Xmx$heap -J-Xss512k -J-XX:+UseSerialGC -J-XX:TieredStopAtLevel=1 \
         -source 8 -target 8 \
         -classpath "$ANDROID_JAR:$OUT_DIR/gen" \
         -d "$OUT_DIR/classes" \
         @"$OUT_DIR/sources.txt" >/dev/null 2>&1; then
      echo "    编译成功（堆 ${heap}，第 ${attempt} 次）"
      JAVAC_OK=1
      break 2
    fi
  done
done
if [ "$JAVAC_OK" -ne 1 ]; then
  echo "    javac 失败：内存不足。关掉其他应用后重试。"
  exit 1
fi

echo "==> 转 dex"
rm -rf "$OUT_DIR/dex"; mkdir -p "$OUT_DIR/dex"
find "$OUT_DIR/classes" -name '*.class' > "$OUT_DIR/classes.txt"

# d8 比较吃内存，低配机器 / 手机上容易被系统杀掉，所以带重试和分档降堆
D8_OK=0
for heap in 384m 256m 192m 128m; do
  for attempt in 1 2 3; do
    if java -XX:+UseSerialGC -Xmx$heap -Xms16m \
         -XX:MaxMetaspaceSize=96m -XX:-UsePerfData -Xshare:off \
         -cp "$D8_JAR" com.android.tools.r8.D8 \
         --min-api 26 --release \
         --output "$OUT_DIR/dex" \
         @"$OUT_DIR/classes.txt" >/dev/null 2>&1; then
      if [ -f "$OUT_DIR/dex/classes.dex" ]; then
        echo "    dex 生成成功（堆 ${heap}，第 ${attempt} 次）"
        D8_OK=1
        break 2
      fi
    fi
  done
done
if [ "$D8_OK" -ne 1 ]; then
  echo "    d8 失败：内存不足。试试关掉其他应用，或改用更小的 -Xmx 手动运行"
  exit 1
fi

echo "==> 打包资源"
"$AAPT" package -f \
  -M app/src/main/AndroidManifest.xml \
  -S app/src/main/res \
  -I "$ANDROID_JAR" \
  -F "$OUT_DIR/unsigned.apk"

python3 - "$OUT_DIR/unsigned.apk" "$OUT_DIR/dex/classes.dex" <<'PY'
import sys, zipfile, shutil, os
apk, dex = sys.argv[1], sys.argv[2]
tmp = apk + '.tmp'
shutil.copy(apk, tmp)
with zipfile.ZipFile(tmp, 'a', zipfile.ZIP_DEFLATED) as z:
    z.write(dex, 'classes.dex')
os.replace(tmp, apk)
print("    classes.dex 已嵌入")
PY

echo "==> 对齐"
"$ZIPALIGN" -f -p 4 "$OUT_DIR/unsigned.apk" "$OUT_DIR/aligned.apk"

echo "==> 签名"
if [ ! -f "$KEYSTORE" ] || [ ! -f "$CERT" ]; then
  echo "    没有找到签名密钥，正在生成到 $KEY_DIR ..."
  python3 tools/genkey.py "$KEY_DIR"
fi
APK_NAME="ninebot-widget.apk"
python3 tools/apksign.py \
  "$OUT_DIR/aligned.apk" \
  "$OUT_DIR/$APK_NAME" \
  "$KEYSTORE" "$CERT"

echo
echo "构建完成：$ROOT/$OUT_DIR/$APK_NAME"
ls -la "$OUT_DIR/$APK_NAME"
