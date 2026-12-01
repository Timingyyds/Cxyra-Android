/*
 * Cxyra —— Android 上的 AI Agent 客户端
 * Copyright (C) 2026 Timingyyds
 *
 * 本程序是自由软件：你可以依据 GNU 通用公共许可证第 3 版
 * （或由你选择的任何更新版本）重新发布和/或修改它。
 *
 * 本程序按「希望它有用」的方式发布，但不提供任何担保，
 * 甚至不包含适销性或特定用途适用性的隐含担保。
 * 详见 GNU 通用公共许可证。
 *
 * 你应当已随本程序收到一份 GNU 通用公共许可证副本；
 * 如果没有，请见 <https://www.gnu.org/licenses/>。
 *
 * 重要：本程序的修改版本一旦对外发布（分发 APK、上架应用商店、
 * 提供下载、预装进设备等），必须同样以 GPLv3 公开其完整对应源码。
 * 详见 LICENSE 与 NOTICE.md。
 */

package cxyra.agent

import android.content.Context
import android.content.Intent
import java.io.File

/**
 * 有 root 时的「超级保活」。
 *
 * ═══ 它到底解决了什么 ═══
 *
 * 前台服务（[TurnForegroundService]）只做了一半的事：让进程保持 active、
 * 不被冻进 cgroup freezer，但进程**依然可以被杀死** ——
 *  · 内存紧张时 LMK 照挑不误（前台服务只是降低被挑中的概率，不是豁免）；
 *  · 用户在最近任务里划掉、系统自带的「清理后台」按钮，都会直接 kill。
 *
 * root 补上的正是这两件：
 *  1. oom_score_adj 压到 -1000 —— LMK 的绝对豁免档，系统宁可杀别的进程。
 *  2. 在**进程外面**放一个 root 看门狗，进程没了就秒级把服务拉回来。
 *
 * ═══ 看门狗为什么装在 /data/adb/service.d/ ═══
 *
 * 踩过的坑，别走回头路：最早是用 `su -c "nohup sh 脚本 &"` 起后台循环，
 * 实测根本活不下来 —— `su` 这条命令一返回，它所在的会话和进程组被回收，
 * 后台子进程一起被带走。nohup / setsid / 重定向 /dev/null 全都挡不住。
 * 实测证据：心跳脚本 2 秒时写了 1 行，再隔一次调用看已是最后一行、进程消失。
 *
 * KernelSU / Magisk 会在开机时以 root 执行 /data/adb/service.d/ 下的脚本，
 * 那是**系统的一部分**，不依附于任何 su 会话，app 被清掉它照跑。
 * 这是唯一能让看门狗真正常驻的位置。
 *
 * ═══ 脚本是内置在 APK 里的 ═══
 *
 * assets/cxyra_keepalive.sh 原样拷过去。好处是脚本和应用同版本发布，
 * 改了服务名/包名不会出现「装着旧脚本救不起新版本」的错位。
 */
object RootKeepAlive {

    /** 这个文件存在 = 用户没点「退出程序」。看门狗以它为唯一开关。 */
    private const val FLAG = "cxyra_keepalive.on"

    /** 应用私有目录里的 pid 记录（不再需要 su 起后台进程，留作兼容清理）。 */
    private const val PIDFILE = "cxyra_keepalive.pid"

    /** 开机脚本的落地位置。 */
    private const val BOOT_DIR = "/data/adb/service.d"
    private const val BOOT_SCRIPT = "cxyra_keepalive.sh"
    private const val LOG_PATH = "/data/adb/cxyra_keepalive.log"

    /**
     * 看门狗自己写的 PID 文件（脚本启动时 `echo $$` 落盘）。
     *
     * 放在 /data/adb 而不是应用私有目录：应用杀进程时是 root 身份，
     * 而 /data/adb 只有 root 能读，正好。
     * 用它按 PID 精确定位进程，就**不需要** pkill -f 模式匹配 ——
     * 那个方式会让 su 命令杀掉自己（详见 installBootScript 的注释）。
     */
    private const val PID_PATH = "/data/adb/cxyra_keepalive.pid"

    /**
     * 本应用包名，写死而不是用 ctx.packageName。
     *
     * 这些 shell 命令是在 su 子进程里拼字符串执行的，不经过 Context；
     * 而 applicationId 就是 cxyra.tool（namespace 是 cxyra.agent，别搞混）。
     * 写死能让常量在 object 初始化期就可用，省去到处传 ctx。
     */
    private const val APP_PKG = "cxyra.tool"

    /**
     * ColorOS 耗电管理里「允许完全后台行为」的**真实**持久化位置。
     *
     * 踩过的坑，别再找错地方：
     * 之前我写了两处 —— deviceidle 白名单（Doze）和
     * oplus_customize_app_freeze_whitelist（冻结白名单），都写成功了，
     * 面板据此显示「已授权」，可系统设置里那一项依然是关的。
     * 因为它们是三条互相独立的链路，这一项才是「完全允许后台行为」本身。
     *
     * 实测该文件内容形如：
     *   <boolean name="cxyra.toolbackground" value="false" />
     *   <boolean name="cxyra.termbackground" value="true" />   ← 已放行的样子
     * 所以判据就是 `<包名>background` 这个布尔值。
     */
    private const val POWER_PREFS =
        "/data/user_de/0/com.oplus.battery/shared_prefs/power_settings_is_changed.xml"

    /**
     * 该开关的缓存值：true/false = 已读到真实状态；null = 读不到（非 ColorOS 或没 root）。
     *
     * 必须缓存：读它要走 su + grep 文件，几百毫秒起步，
     * 而 Compose 每帧都会问「授没授权」，直接同步读会把 UI 卡死。
     */
    @Volatile
    var colorOsFullBackground: Boolean? = null
        private set

    private fun flagFile(ctx: Context) = File(ctx.filesDir, FLAG)
    private fun pidFile(ctx: Context) = File(ctx.filesDir, PIDFILE)
    private fun bootScript() = File(BOOT_DIR, BOOT_SCRIPT)

    /** 保活标志是否在（用户没退出过）。 */
    fun isEnabled(ctx: Context): Boolean = flagFile(ctx).exists()

    /**
     * 开机脚本是否已就位。
     *
     * ═══ 这里踩过一个很坑的错 ═══
     *
     * 原来写的是 `bootScript().exists()`，结果面板永远显示「脚本未就位」，
     * 可脚本明明躺在那儿（1701 字节、权限 755）。
     * 原因：/data/adb 的权限是 `drwx------ root root`，应用进程（u0_aXXX）
     * 连这个目录都进不去，File.exists() 只会静默返回 false ——
     * 它不是「文件不存在」，而是「你没资格知道它存不存在」。
     *
     * root 能力只活在 `su` 子进程里，应用自己的文件 API 一点都用不上。
     * 所以这里必须借 su 去 test，不能直接用 File。
     */
    fun installed(): Boolean = runCatching {
        if (!RootShell.available()) return false
        val out = RootShell.exec(
            "if [ -f ${bootScript().absolutePath} ]; then echo yes; else echo no; fi",
            6_000,
        )
        out.contains("yes")
    }.getOrDefault(false)

    /** 面板上显示的当前状态：root 是否有、脚本是否已装、是否在守护。 */
    fun status(ctx: Context): String = when {
        !RootShell.available() -> "no_root"
        !flagFile(ctx).exists() -> "off"
        !installed() -> "missing"
        else -> "on"
    }

    /** 面板「去允许」用：直接把「允许完全后台行为」写成 true，并把结果读回来。 */
    fun grantFullBackground(): Boolean = runCatching {
        if (!setColorOsFullBackground()) return false
        // 写完立刻回读一次，确保文件真的落成 true（写失败时不能骗用户说成功了）
        refreshColorOsFullBackground() == true
    }.getOrDefault(false)

    /**
     * 读 ColorOS「允许完全后台行为」的真实状态。
     *
     * 返回 null 表示判断不了（没有 root，或这台机器不是 ColorOS）——
     * 调用方要把它当成「不确定」而不是「未授权」，否则非 OPPO 机器
     * 上这一项永远报红。
     *
     * 走 su + grep 读那个 xml：/data/user_de/0/com.oplus.battery 属主是
     * system:system 且目录 drwx------，应用自己连列目录都做不到。
     */
    fun refreshColorOsFullBackground(): Boolean? {
        val value = runCatching {
            if (!RootShell.available()) return null
            val out = RootShell.exec(
                "grep -o 'name=\"${APP_PKG}background\" value=\"[a-z]*\"' $POWER_PREFS 2>/dev/null",
                8_000,
            )
            when {
                /*
                 * 文件在、但里面没有 `包名background` 这个键 = 从没设置过 = 未允许。
                 *
                 * 这里**必须返回 false，不能返回 null**。
                 * 原来写的是 null，上层会退回 PermChecks 的估算值
                 * （那个估算只看 Doze 和冻结白名单），于是又显示「已授权」——
                 * 正好就是用户报的「系统里没完全允许，面板却说已授权」。
                 */
                out.isBlank() -> false
                out.contains("value=\"true\"") -> true
                else -> false
            }
        }.getOrNull()
        colorOsFullBackground = value
        return value
    }

    /**
     * 直接写这个开关为 true。
     *
     * 改 xml 文件本身（而不是想办法去调用 OPPO 的私有接口）：
     *  · 该文件在 com.oplus.battery 的 user_de 目录下，root 才写得了；
     *  · 它是 SharedPreferences 的持久化文件，com.oplus.battery 下次读配置时生效；
     *  · 只替换/插入 `包名background` 这一条，其余条目原样保留 ——
     *    整文件覆盖会把用户其它应用的放行状态一起抹掉。
     *
     * 同时补 `<pkg>foreground` 键：实测文件里两个键成对出现，
     * 只写 background 会让某些 ROM 版本判为数据不完整。
     */
    private fun setColorOsFullBackground(): Boolean = runCatching {
        if (!RootShell.available()) return false
        val pkg = APP_PKG
        // 用 sed 就地替换；键不存在时用 sed 在 </map> 前插入
        val cmd = buildString {
            append("f=$POWER_PREFS; ")
            append("if [ ! -f \$f ]; then mkdir -p \$(dirname \$f); ")
            append("printf '%s\\n<map>\\n</map>\\n' '<?xml version=\"1.0\" encoding=\"utf-8\" standalone=\"yes\" ?>' > \$f; fi; ")
            append("if grep -q 'name=\"${pkg}background\"' \$f; then ")
            append("  sed -i 's|name=\"${pkg}background\" value=\"[a-z]*\"|name=\"${pkg}background\" value=\"true\"|g' \$f; ")
            append("else ")
            append("  sed -i 's|</map>|<boolean name=\"${pkg}background\" value=\"true\" />\\n</map>|' \$f; ")
            append("fi; ")
            append("if ! grep -q 'name=\"${pkg}foreground\"' \$f; then ")
            append("  sed -i 's|</map>|<boolean name=\"${pkg}foreground\" value=\"false\" />\\n</map>|' \$f; ")
            append("fi; ")
            append("chown system:system \$f 2>/dev/null; chmod 660 \$f 2>/dev/null; restorecon \$f 2>/dev/null; ")
            append("echo done")
        }
        val ok = RootShell.exec(cmd, 15_000).contains("done")
        if (ok) colorOsFullBackground = true
        ok
    }.getOrDefault(false)

    /**
     * 开启保活：写 flag + 装开机脚本 + 贴系统级保护 + 立即拉起服务。
     *
     * 幂等：重复调用只是把脚本重装一遍（这正好保证内容是最新的）。
     */
    fun enable(ctx: Context): Boolean {
        if (!RootShell.available()) return false
        return runCatching {
            flagFile(ctx).writeText(System.currentTimeMillis().toString())
            applyProtection(ctx)
            val ok = installBootScript(ctx)
            /*
             * 立常驻标记并把服务真的拉起来。
             *
             * 不能省：进程内看守协程每 500ms 用 sync() 判一次「要不要常驻」，
             * 只写 flag 文件它读不到（它看的是内存开关），
             * 于是「手上没任务」时服务照样被停，root 保护等于没开。
             */
            TurnForegroundService.setPersistent(true)
            TurnForegroundService.sync(ctx, running = false)
            ok
        }.getOrDefault(false)
    }

    /**
     * 把 assets 里的看门狗拷到 /data/adb/service.d/ 并给可执行权限。
     *
     * 用 `su -c cp` 而不是直接 File.writeText：/data/adb 是 root 专属目录，
     * 应用自身（u0_aXXX）写不进去，必须借 root。
     *
     * 备份旧文件再覆盖：万一新脚本有问题，用户还能从 .bak 找回上一版。
     */
    private fun installBootScript(ctx: Context): Boolean {
        val tmp = File(ctx.filesDir, BOOT_SCRIPT)
        // 1) 先落到应用私有目录（应用自己可写），顺便从 assets 取最新内容
        ctx.assets.open(BOOT_SCRIPT).use { input ->
            tmp.outputStream().use { output -> input.copyTo(output) }
        }
        tmp.setReadable(true, false)

        /*
         * ═══ 装脚本、停旧进程、起新进程，必须分成三次独立的 su 调用 ═══
         *
         * 踩了很久的坑：原先全塞进一条 `su -c` 里，其中有一句
         * `pkill -f 'cxyra_keepalive[.]sh'` 想清掉旧看门狗。
         * 以为写成字符类就能避开自杀，实际没用 —— 同一条命令里的
         * cp / chmod / chown / setsid 参数**到处**都是字面量 cxyra_keepalive.sh，
         * 而 pkill -f 匹配的是整个命令行，照样匹配到自己，
         * 于是 pkill 先把自己杀掉，后面的 setsid 根本没执行。
         *
         * 结果就是：脚本内容改了好几轮，看门狗从来没被启动过，
         * 日志里一条新记录都没有。这也是「后台 30 秒就断」的真正根因。
         *
         * 现在彻底不用模式匹配：
         *  · 停旧进程 → 读 pidfile 按 PID kill，不碰命令行
         *  · 装文件、停进程、起进程 → 拆成三次调用，任何一条里都不再出现
         *    会匹配到自身的模式
         */

        // 第 1 步：拷文件 + 给权限（这条命令里没有任何 kill）
        val installCmd = buildString {
            append("mkdir -p $BOOT_DIR; ")
            append("if [ -f ${bootScript().absolutePath} ]; then cp -f ${bootScript().absolutePath} ${bootScript().absolutePath}.bak 2>/dev/null; fi; ")
            append("cp -f ${tmp.absolutePath} ${bootScript().absolutePath}; ")
            append("chmod 755 ${bootScript().absolutePath}; ")
            append("chown 0:0 ${bootScript().absolutePath}; ")
            append("echo copied")
        }
        val copied = RootShell.exec(installCmd, 15_000).contains("copied")
        if (!copied) return false

        // 第 2 步：按 pidfile 停掉旧看门狗（没有 pidfile 就算了，不猜）
        stopWatchdog()

        // 第 3 步：启动新看门狗
        startWatchdog()

        // 第 4 步：自检 —— 进程真的起来了才算成功
        return installed() && watchdogAlive()
    }

    /** 从旧的 pidfile 读 PID 掉看门狗。绝不使用模式匹配，避免杀掉调用者自身。 */
    private fun stopWatchdog() {
        runCatching {
            RootShell.exec(
                "if [ -f $PID_PATH ]; then kill \$(cat $PID_PATH) 2>/dev/null; rm -f $PID_PATH; fi; echo stopped",
                8_000,
            )
        }
    }

    /**
     * 启动看门狗。
     *
     * 必须 setsid，不能只 nohup：
     * `su -c "nohup sh 脚本 &"` 实测活不下来 —— su 命令一返回，
     * 它所在的会话/进程组被回收，后台子进程连坐。nohup 只挡 SIGHUP，挡不住这个。
     * setsid 让脚本成为新会话的首进程，父进程是 init(1)，
     * 从一开始就不在 su 的会话里，su 退出影响不到它。
     * 三重标准流全部重定向到 /dev/null，否则应用侧管道读端一关，
     * 脚本下次写日志会收到 SIGPIPE 而死。
     */
    private fun startWatchdog() {
        runCatching {
            RootShell.exec(
                "setsid sh ${bootScript().absolutePath} < /dev/null > /dev/null 2>&1 & echo started",
                8_000,
            )
        }
    }

    /** 看门狗进程是否在跑（按 pidfile 判活，比名字匹配准）。 */
    fun watchdogAlive(): Boolean = runCatching {
        if (!RootShell.available()) return false
        RootShell.exec(
            "if [ -f $PID_PATH ]; then p=\$(cat $PID_PATH); " +
                "if [ -d /proc/\$p ]; then echo alive; fi; fi",
            6_000,
        ).contains("alive")
    }.getOrDefault(false)

    /**
     * 关掉保活，但**不退出程序**（面板上的开关用这个）。
     *
     * 和 [quit] 的区别：这里只撤掉「杀了也要活」的那层保护，
     * 应用本身照常用 —— 用户可能只是不想让它一直占着后台地位。
     * 所以不动 Doze、不杀进程，只清 flag + 卸脚本 + 收掉常驻服务。
     */
    fun disable(ctx: Context) {
        runCatching { flagFile(ctx).delete() }
        // 按 pidfile 精确停掉看门狗，不用模式匹配（避免 su 命令自杀，详见 installBootScript）
        stopWatchdog()
        runCatching {
            RootShell.exec(
                "rm -f ${bootScript().absolutePath} ${bootScript().absolutePath}.bak; echo ok",
                8_000,
            )
        }
        runCatching {
            /*
             * 只把 oom 豁免撤回成「普通前台服务」档，不撤 Doze 开关：
             * Doze 是全局设置，用户可能还要靠它跑别的长任务；
             * 真要在退出时恢复，走 quit()。
             */
            val pid = android.os.Process.myPid()
            RootShell.exec("echo 0 > /proc/$pid/oom_score_adj 2>/dev/null; echo ok", 6_000)
        }
        runCatching { TurnForegroundService.setPersistent(false) }
        // 让进程内看守协程下一轮（500ms）按「没任务就收」正常收掉服务
        TurnForegroundService.sync(ctx, running = false)
    }

    /** 进程被救活后重新贴一遍按进程生效的保护（oom 豁免等）。 */
    fun reapplyProtection(ctx: Context) {
        if (!RootShell.available()) return
        runCatching { applyProtection(ctx) }
    }

    /**
     * 系统级豁免：oom 优先级 + 电池优化白名单 + OPPO 后台白名单 + 关掉 Doze。
     *
     * ═══ 为什么必须动 OPPO 自己的白名单 ═══
     *
     * 这台是 ColorOS。实测抓到的击杀记录是：
     *   am_kill: [0,26609,cxyra.tool,50,stop cxyra.tool due to o-stop(40)]
     * `o-stop` 是 athena / com.oplus.battery 那套自家的后台管理，**不是 LMK**。
     * 它不看 Android 标准的 oom 规则，只看自己的白名单 ——
     * 所以只做 `deviceidle whitelist` 根本拦不住它（实测 16 秒就被杀）。
     * 必须把包名写进 `oplus_customize_app_freeze_whitelist`，
     * 也就是系统设置里那个「耗电管理 → 允许完全后台行为」。
     *
     * ═══ 为什么 oom 要由看门狗每 2 秒重写，而不是这里写一次 ═══
     *
     * AMS 在进程状态变化时会重算 oom_score_adj，把 -1000 覆盖回 50/100。
     * 实测：手动写 -1000 后进程能活下来，但过一阵再看又变回 50。
     * 这里写一次只保证「刚开启的那一下」，长期维持交给看门狗轮询。
     *
     * ═══ 待机桶故意不设 ═══
     *
     * `am set-standby-bucket <pkg> exempted`（和数字 5）在这台 ROM 上直接报
     * `Cannot set the standby bucket to 5` —— 只有系统应用能进 exempted 档。
     * 白名单已经能给到同样的免限流效果，所以不再发这条必然失败的调用。
     *
     * `cmd deviceidle disable` 是**全局**关掉 Doze 深度休眠，比较激进，
     * 但它正是「省电模式下也要保持流畅」唯一能落地的办法：
     * Doze 一进深度休眠就把数据连接挂起，只留维护窗口放行，
     * 前台服务、唤醒锁都挡不住 —— 网络请求会卡在那里等几十分钟。
     * 用户点「退出程序」时会恢复成 enable。
     */
    private fun applyProtection(ctx: Context) {
        val pkg = ctx.packageName
        val pid = android.os.Process.myPid()
        RootShell.exec(
            buildString {
                // -1000 是 LMK 的绝对豁免档，会覆盖前台服务那点优待
                append("echo -1000 > /proc/$pid/oom_score_adj 2>/dev/null; ")
                append("cmd deviceidle whitelist +$pkg >/dev/null 2>&1; ")
                // 后台行为不受限（标准 appops，部分 ROM 的省电模式会读它）
                append("appops set $pkg RUN_ANY_IN_BACKGROUND allow >/dev/null 2>&1; ")
                append("cmd deviceidle disable >/dev/null 2>&1; ")
                /*
                 * OPPO / ColorOS 自家的冻结白名单。
                 *
                 * 值格式是分号分隔的包名列表（实测机器上是 "null;ti.DeepSeek.ming"），
                 * 所以先读出来、判重、再追加，不能直接覆盖 ——
                 * 覆盖会把用户其它已放行的应用一起抹掉。
                 */
                append("cur=\$(settings get secure oplus_customize_app_freeze_whitelist 2>/dev/null); ")
                append("case \"\$cur\" in ")
                append("  *$pkg*) : ;; ")
                append("  *null*|'') settings put secure oplus_customize_app_freeze_whitelist \"$pkg\" >/dev/null 2>&1 ;; ")
                append("  *) settings put secure oplus_customize_app_freeze_whitelist \"\$cur;$pkg\" >/dev/null 2>&1 ;; ")
                append("esac; ")
                append("echo ok")
            },
            12_000,
        )
        /*
         * 再写「允许完全后台行为」本身。
         *
         * 这和上面那条冻结白名单**不是**一回事，三条链路互相独立：
         *  1. deviceidle whitelist      → Doze 不限制
         *  2. freeze_whitelist          → 不被冻结
         *  3. power_settings 里的
         *     <pkg>background=true      → 耗电管理「允许完全后台行为」
         * 前两条我都写过并成功了，所以面板一度显示「已授权」，
         * 可系统设置里那一项仍然是关的 —— 缺的就是第三条。
         */
        runCatching { setColorOsFullBackground() }
    }

    /** 看门狗日志（面板上排查用）。同样必须借 su —— 应用读不了 /data/adb。 */
    fun log(): String = runCatching {
        if (!RootShell.available()) return ""
        RootShell.exec("tail -n 20 $LOG_PATH 2>/dev/null", 6_000).trim()
    }.getOrDefault("")

    /**
     * 真正的退出：撤掉一切、杀掉自己。这是全程序唯一的「关掉」出口。
     *
     * 顺序不能反：先删 flag 让看门狗别再救，再杀看门狗，
     * 最后才杀本进程 —— 反过来做，杀完自己就没人去关看门狗了，
     * 几秒后它会把这个「已退出」的进程重新拉起来。
     */
    fun quit(ctx: Context) {
        /*
         * 先撤常驻标记。
         *
         * AgentRuntime 的看守协程还在另一个线程上每 500ms 跑一次 sync()；
         * 不撤标记的话，它会以「开了 root 保活、服务必须常驻」为由
         * 把刚停掉的服务又拉起来 —— 用户点了退出，服务却还在。
         */
        runCatching { TurnForegroundService.setPersistent(false) }

        // 删 flag：看门狗下一轮（2 秒内）看到它就自行退出
        runCatching { flagFile(ctx).delete() }

        runCatching {
            val pidTxt = pidFile(ctx).readText().trim()
            pidFile(ctx).delete()
            // 兼容旧版本用 su 起过的后台进程，顺手清掉
            if (pidTxt.isNotBlank()) RootShell.exec("kill $pidTxt 2>/dev/null; echo ok", 6_000)
        }

        /*
         * 先把看门狗杀掉再删脚本。
         *
         * 只删脚本不杀进程的话，已经在跑的那个 sh 已经把脚本读进内存，
         * 删文件对它没影响 —— 它会继续守护并把应用拉起来。
         *
         * 用 pidfile 按 PID 精确 kill，**不要**用 pkill -f 匹配脚本名：
         * 那条 su 命令自己的命令行里就带着脚本路径，模式匹配会把执行它的
         * 进程一起杀掉，后面的 rm 就不执行了（实测必然「自杀」）。
         */
        stopWatchdog()
        runCatching {
            RootShell.exec(
                "rm -f ${bootScript().absolutePath} ${bootScript().absolutePath}.bak; echo ok",
                8_000,
            )
        }

        // 把全局 Doze 恢复回去，别为了一个 App 永久改掉整台手机的省电行为
        runCatching { RootShell.exec("cmd deviceidle enable >/dev/null 2>&1; echo ok", 6_000) }

        runCatching { ctx.stopService(Intent(ctx, TurnForegroundService::class.java)) }
        // 应用不在运行时 sync() 不会再被调到，这里复位去重状态
        TurnForegroundService.resetActive()

        runCatching { android.os.Process.killProcess(android.os.Process.myPid()) }
        kotlin.system.exitProcess(0)
    }
}