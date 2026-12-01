#!/data/data/com.termux/files/usr/bin/bash
# ============================================================
#  Cxyra.term 打包脚本（在 Android 设备上离线构建 APK）
#  用法：
#      bash build.sh              # 打 debug 包（默认）
#      bash build.sh release      # 打 release 包
#      bash build.sh clean        # 清理后重打 debug
# ============================================================
set -o pipefail

R='\033[0;31m'; G='\033[0;32m'; Y='\033[1;33m'; B='\033[0;36m'; N='\033[0m'
info(){ printf "${B}[*]${N} %s\n" "$*"; }
ok(){   printf "${G}[+]${N} %s\n" "$*"; }
warn(){ printf "${Y}[!]${N} %s\n" "$*"; }
err(){  printf "${R}[x]${N} %s\n" "$*"; }

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
cd "$ROOT" || { err "无法进入 $ROOT"; exit 1; }
info "工程目录: $ROOT"

find_tc() {
  local cands=(
    "$TC"
    "/data/data/com.termux/files/usr/opt/tc"
    "/data/user/0/ti.ming.toolchain/files/tc"
    "/data/data/ti.ming.toolchain/files/tc"
  )
  for c in "${cands[@]}"; do
    [ -n "$c" ] && [ -x "$c/jdk/bin/java" ] && { echo "$c"; return 0; }
  done
  return 1
}
TC="$(find_tc)" || {
  err "找不到工具链（需要 jdk/bin/java）"
  warn "请设置环境变量后重试：export TC=/path/to/tc   # 内含 jdk/ sdk/ gradle/ aapt2"
  exit 1
}
ok "工具链: $TC"

JDK="$TC/jdk"
SDK="$TC/sdk"
GRADLE_JAR="$TC/gradle/lib/gradle-launcher-8.14.jar"
AAPT2="$TC/aapt2"

[ -x "$JDK/bin/java" ] || { err "缺少 $JDK/bin/java"; exit 1; }
[ -f "$GRADLE_JAR" ]   || { err "缺少 $GRADLE_JAR"; exit 1; }
[ -d "$SDK" ]          || { err "缺少 SDK 目录 $SDK"; exit 1; }
[ -f "$AAPT2" ]        || warn "找不到 $AAPT2（离线可能失败）"

LIBDIR=""
for d in /data/app/*/ti.ming.toolchain-*/lib/arm64; do
  [ -d "$d" ] && LIBDIR="$d" && break
done
if [ -n "$LIBDIR" ]; then ok "原生库: $LIBDIR"; else warn "未找到 toolchain 原生库目录"; fi

if [ ! -f local.properties ] || ! grep -q '^sdk.dir=' local.properties 2>/dev/null; then
  echo "sdk.dir=$SDK" > local.properties
  ok "已生成 local.properties -> $SDK"
fi

export PATH="$JDK/bin:$PATH"
export JAVA_HOME="$JDK"
export GRADLE_USER_HOME="${GRADLE_USER_HOME:-$TC/gradle-home}"
export LD_LIBRARY_PATH="$LIBDIR:$JDK/lib:$JDK/lib/server${LD_LIBRARY_PATH:+:$LD_LIBRARY_PATH}"
GRADLE_ARGS=(--offline --no-daemon)
[ -f "$AAPT2" ] && GRADLE_ARGS+=("-Pandroid.aapt2FromMavenOverride=$AAPT2")

MODE="${1:-debug}"
case "$MODE" in
  clean)   TASK="assembleDebug"; DO_CLEAN=1 ;;
  debug)   TASK="assembleDebug"; DO_CLEAN=0 ;;
  release) TASK="assembleRelease"; DO_CLEAN=0 ;;
  *)       err "未知参数: $MODE（可选 debug / release / clean）"; exit 1 ;;
esac

info "检查 assets 关键文件..."
MISSING=0
check_asset() {
  local p="$1" min="$2" desc="$3"
  if [ -f "$p" ]; then
    local sz; sz=$(stat -c %s "$p" 2>/dev/null || echo 0)
    if [ "$sz" -ge "$min" ]; then ok "$desc  $sz 字节"; else err "$desc 体积异常: $sz（应 >= $min）"; MISSING=1; fi
  else
    warn "$desc 缺失: $p（源码仓库不含大二进制，需自行放回）"; MISSING=1
  fi
}
check_asset "app/src/main/assets/bootstrap-aarch64.zip" 90000000 "引导环境 bootstrap-aarch64.zip"
check_asset "app/src/main/assets/sherpa/zh14m/encoder-epoch-99-avg-1.int8.onnx" 20000000 "语音模型 encoder"
check_asset "app/src/main/assets/sherpa/zh14m/decoder-epoch-99-avg-1.int8.onnx" 1000000 "语音模型 decoder"
check_asset "app/src/main/assets/sherpa/zh14m/joiner-epoch-99-avg-1.int8.onnx" 1000000 "语音模型 joiner"
check_asset "app/src/main/jniLibs/arm64-v8a/libonnxruntime.so" 10000000 "onnxruntime 原生库"
[ "$MISSING" -eq 1 ] && { err "assets 不完整，终止构建（避免产出残缺 APK）"; exit 1; }

if [ -n "$DSH_KEYSTORE" ] && [ -f "$DSH_KEYSTORE" ]; then ok "签名密钥 $DSH_KEYSTORE"; else warn "未设置 DSH_KEYSTORE，使用默认 debug 签名"; fi

[ "$DO_CLEAN" -eq 1 ] && { info "清理旧产物..."; "$JDK/bin/java" -cp "$GRADLE_JAR" org.gradle.launcher.GradleMain --offline --no-daemon clean; }

echo
info "开始构建: $TASK"
echo "----------------------------------------"
START=$(date +%s)
"$JDK/bin/java" -cp "$GRADLE_JAR" org.gradle.launcher.GradleMain "${GRADLE_ARGS[@]}" "$TASK" 2>&1 | tail -40
RC=${PIPESTATUS[0]}
END=$(date +%s)
echo "----------------------------------------"

if [ "$RC" -ne 0 ]; then
  err "构建失败（退出码 $RC），耗时 $((END-START)) 秒"
  exit "$RC"
fi
ok "构建成功，耗时 $((END-START)) 秒"

echo
info "产物："
FOUND=0
while IFS= read -r apk; do
  [ -z "$apk" ] && continue
  FOUND=1
  sz=$(stat -c %s "$apk")
  mb=$(awk -v s="$sz" 'BEGIN{printf "%.1f", s/1048576}')
  printf "  %s\n    %.1f MB  %d bytes\n" "$apk" "$mb" "$sz"
  if command -v unzip >/dev/null 2>&1; then
    _lst=$(unzip -l "$apk" 2>/dev/null)
    if grep -q "bootstrap-aarch64.zip" <<<"$_lst"; then ok "  包内含 bootstrap-aarch64.zip"; else err "  包内缺少 bootstrap-aarch64.zip"; fi
  fi
done < <(find app/build/outputs -name "*.apk" 2>/dev/null | sort)

[ "$FOUND" -eq 0 ] && { err "构建成功但没找到 APK"; exit 1; }
echo
ok "完成。安装: adb install -r <上面那个 apk>"
