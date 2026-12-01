#!/system/bin/sh
# Cxyra 超级保活看门狗（由 APK 内置，root 安装到 /data/adb/service.d/）
#
# 为什么必须放在进程外面：app 内的协程/定时器都活在 app 进程里，
# 进程被杀它们全没了 ——「自己把自己救活」在逻辑上不成立。
# KernelSU / Magisk 会在开机时以 root 执行本目录下的脚本，
# 它和 app 进程完全独立，所以 app 被清掉它照样在，能秒级拉起服务。
#
# ═══ 设计原则：不依赖任何 ROM 私有开关 ═══
#
# 一开始我试图找出 ColorOS「允许完全后台行为」对应的那个设置项去直接写。
# 这条路走不通：设置项名字、存储位置、命名规律各机型都不一样，
# 换个 ROM 就失效，而且写错了会把用户别的配置弄坏。
#
# 改成「持续纠正」：每 2 秒看一眼进程的真实状态，被压回普通优先级就压回来、
# 被冻结就解冻、被杀就拉起。系统改一次我们改回来一次，不赌它保持。
# 只有 flag 文件消失（用户点了「退出程序」）才停。

PKG="cxyra.tool"
# applicationId 是 cxyra.tool，但 namespace 是 cxyra.agent，
# 所以必须写全类名。写 ".TurnForegroundService" 会被展开成
# cxyra.tool.TurnForegroundService —— 那个类不存在，am 只会回
# "Error: Not found"，看着像没这个服务，实际是名字错了。
SVC="cxyra.agent.TurnForegroundService"
FLAG="/data/user/0/$PKG/files/cxyra_keepalive.on"
LOG="/data/adb/cxyra_keepalive.log"
# 自己的 PID 落盘：外部靠它精确停掉本脚本。
# 不能用 pkill -f 脚本名 —— 那条 su 命令自己的命令行里就带着脚本路径，
# 模式匹配会把执行它的进程一起杀掉，实测必然「自杀」。
PIDFILE="/data/adb/cxyra_keepalive.pid"
echo $$ > "$PIDFILE" 2>/dev/null

log() {
  echo "$(date '+%m-%d %H:%M:%S') $*" >> "$LOG" 2>/dev/null
  # 只留最后 200 行，避免长期运行把 /data 写满
  tail -n 200 "$LOG" > "$LOG.tmp" 2>/dev/null && mv "$LOG.tmp" "$LOG" 2>/dev/null
}

# 应用 uid：写 netpolicy 白名单要用数字 uid，不能用包名
APP_UID=$(stat -c %u "/data/user/0/$PKG" 2>/dev/null)

log "watchdog started (pid $$, uid=${APP_UID:-?})"

# ═══ 系统级放行（幂等，随时可刷）═══
#
# 这些都是「标准接口」，各 ROM 都认，不涉及猜私有开关名：
#  · deviceidle whitelist —— 电池优化白名单，Doze 不限制它
#  · RUN_ANY_IN_BACKGROUND —— 后台执行不受限（省电模式会读这个）
#  · restrict-background-whitelist —— 后台流量白名单（Data Saver 不断它网）
#  · oplus_customize_app_freeze_whitelist —— ColorOS 冻结白名单，有就写，没有不报错
apply_policy() {
  [ -n "$APP_UID" ] && cmd netpolicy add restrict-background-whitelist "$APP_UID" >/dev/null 2>&1
  appops set "$PKG" RUN_ANY_IN_BACKGROUND allow >/dev/null 2>&1
  appops set "$PKG" RUN_IN_BACKGROUND allow >/dev/null 2>&1
  appops set "$PKG" WAKE_LOCK allow >/dev/null 2>&1
  cmd deviceidle whitelist "+$PKG" >/dev/null 2>&1

  # ColorOS / realme 系的冻结白名单，值是分号分隔（实测形如 "null;ti.DeepSeek.ming"）。
  # 先判重再追加，绝不整体覆盖 —— 覆盖会把用户其它已放行的应用一起抹掉。
  cur=$(settings get secure oplus_customize_app_freeze_whitelist 2>/dev/null)
  case "$cur" in
    *"$PKG"*) : ;;
    "") : ;;
    "null") settings put secure oplus_customize_app_freeze_whitelist "$PKG" >/dev/null 2>&1 ;;
    *) settings put secure oplus_customize_app_freeze_whitelist "$cur;$PKG" >/dev/null 2>&1 ;;
  esac
}

# ═══ 把进程从冻结状态拉出来 ═══
#
# ColorOS 进游戏/深度后台时会直接 freeze 整个进程（cgroup.freeze=1），
# 表现是「进程还在、但一点不动」，和被杀很像但 PID 不变。
# 解冻要写 cgroup 里的 cgroup.freeze，路径按 uid/pid 分层，机型间有差异，
# 所以用通配符扫一遍，找到几个写几个。
unfreeze() {
  pid=$1
  found=0
  for f in /sys/fs/cgroup/apps/uid_*/pid_$pid/cgroup.freeze \
           /sys/fs/cgroup/uid_*/pid_$pid/cgroup.freeze \
           /sys/fs/cgroup/freezer/apps/uid_*/pid_$pid/cgroup.freeze \
           /sys/fs/cgroup/freezer/uid_*/pid_$pid/cgroup.freeze; do
    if [ -f "$f" ]; then
      v=$(cat "$f" 2>/dev/null)
      if [ "$v" = "1" ]; then
        echo 0 > "$f" 2>/dev/null && log "unfreeze pid=$pid ($f)" && found=1
      fi
    fi
  done
  return $found
}

apply_policy
ROUND=0

while [ -f "$FLAG" ]; do
  PID=$(pidof "$PKG" 2>/dev/null)

  if [ -z "$PID" ]; then
    log "process gone, starting service"
    /system/bin/am start-foreground-service --user 0 -n "$PKG/$SVC" >> "$LOG" 2>&1
    # 拉起后等它真正起来再继续盯，避免同一秒连发几十条 am
    sleep 3
    continue
  fi

  # ── 1. 压住 oom 优先级 ──
  # 必须每轮都写：AMS 在进程状态变化（切后台、o-stop 介入）时会重算
  # oom_score_adj，把 -1000 覆盖回 50/100。实测过被覆盖后再看就是 50，
  # 只写一次管不了全程。
  cur_adj=$(cat /proc/$PID/oom_score_adj 2>/dev/null)
  if [ "$cur_adj" != "-1000" ]; then
    echo -1000 > /proc/$PID/oom_score_adj 2>/dev/null && \
      log "oom_score_adj $cur_adj -> -1000 (pid $PID)"
  fi

  # ── 2. 被冻结就解冻 ──
  unfreeze "$PID"

  # ── 3. 每 30 轮（约 1 分钟）重刷一次放行策略 ──
  # 不必每轮都刷：settings/appops 都是跨进程调用，2 秒一次太浪费。
  # 但也不能只刷一次 —— 系统在某些时机（省电模式切换、开机优化）会重置。
  ROUND=$((ROUND + 1))
  if [ $ROUND -ge 30 ]; then
    ROUND=0
    apply_policy
  fi

  sleep 2
done

log "flag removed, watchdog exit"