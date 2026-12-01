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

package cxyra.agent.agent

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * 工作区（Workspace）实体：每个被切换过的目录都是一个独立条目，互不打扰。
 * - id 直接用路径：同一目录永远是同一个工作区，切回来还是原来那组对话；
 * - 名称只在首次创建时按目录名生成，之后切换别的目录不会改名；
 * - 会话在创建时记录所属工作区（SessionMeta.workspaceId），对话中途换工作区也不会改归属。
 */
data class Workspace(
    val id: String,
    val name: String,
    val path: String,
    val createdAt: Long,
) {
    fun toJson(): JSONObject = JSONObject()
        .put("id", id).put("name", name).put("path", path).put("createdAt", createdAt)

    companion object {
        fun defaultName(path: String): String {
            val p = path.trimEnd('/')
            if (p.isEmpty() || p == "/") return "根目录"
            if (p == "/storage/emulated/0" || p.endsWith("/emulated/0")) return "内部存储"
            return p.substringAfterLast('/').ifBlank { "工作区" }
        }

        fun fromJson(o: JSONObject): Workspace {
            val path = o.optString("path").ifBlank { o.optString("id") }
            return Workspace(
                id = o.optString("id").ifBlank { path },
                name = o.optString("name").ifBlank { defaultName(path) },
                path = path,
                createdAt = o.optLong("createdAt", 0L),
            )
        }
    }
}

object WorkspaceStore {
    private const val PREFS = "cxyra_agent"
    private const val KEY = "workspacesJson"
    private const val CUR = "currentWorkspacePath"

    /** 手机存储（相当于「0」）。 */
    const val EXTERNAL_ROOT = "/storage/emulated/0"

    /** 私有空间的总工作区名，固定不变。 */
    const val WORLD = "world"

    @Volatile private var list: List<Workspace> = emptyList()
    @Volatile private var current: String = ""
    @Volatile private var privateRootPath: String = ""
    /** world 里那个唯一文件夹的名字（= 向导里填的工作区名）。 */
    @Volatile private var privateName: String = "工作区"

    /**
     * 私有空间总根：固定 `files/world`。
     *
     * 相当于手机存储的「0」映射进应用私有空间：
     * 展示为 world/…，实际落在 filesDir/world/…，不受分区存储限制。
     */
    fun privateRoot(ctx: Context): java.io.File =
        java.io.File(ctx.filesDir, WORLD).apply { if (!exists()) mkdirs() }

    /**
     * world 里那个「用户工作区」目录：`files/world/<向导名>`。
     * 首次进入私有空间时，world 里只有这一个文件夹。
     */
    fun privateHome(ctx: Context): java.io.File =
        java.io.File(privateRoot(ctx), privateName).apply { if (!exists()) mkdirs() }

    /** world 里那个文件夹的显示名。 */
    fun homeName(): String = privateName

    fun isPrivate(ctx: Context): Boolean =
        current.isNotBlank() && isPrivatePath(ctx, current)

    /**
     * 归一化本应用的数据目录前缀。
     *
     * Android 同时存在两个等价路径指向同一个目录：
     *   /data/data/<pkg>  和  /data/user/0/<pkg>
     * 一个来自 filesDir，另一个可能来自用户选择或历史存量。
     * 不做归一化，字符串比较会失败（displayPath/isPrivatePath 全失效，
     * 界面就把 data/user/0/... 原样打出来）。
     */
    private fun normalize(path: String): String {
        val p = path.trimEnd('/')
        return p
            .replace("/data/user/0/", "/data/data/")
            .replace("/data/user/", "/data/data/")
    }

    /** 某个绝对路径是否位于私有根（world）之下。 */
    fun isPrivatePath(ctx: Context, path: String): Boolean {
        val root = normalize(privateRoot(ctx).absolutePath)
        val p = normalize(path)
        return p == root || p.startsWith("$root/")
    }

    /** 是否已获得「所有文件访问」：没有就只能用私有空间。 */
    fun storageGranted(): Boolean = runCatching {
        android.os.Build.VERSION.SDK_INT < 30 ||
            android.os.Environment.isExternalStorageManager()
    }.getOrDefault(false)

    /** 外部路径 → 私有路径（/storage/emulated/0/a → files/world/a）。 */
    fun toPrivate(ctx: Context, path: String): String {
        val root = privateRoot(ctx).absolutePath
        val p = path.trimEnd('/')
        if (isPrivatePath(ctx, p)) return p
        if (p == EXTERNAL_ROOT) return root
        if (p.startsWith("$EXTERNAL_ROOT/")) return root + p.removePrefix(EXTERNAL_ROOT)
        return root
    }

    /** 私有路径 → 外部路径（files/world/a → /storage/emulated/0/a）。 */
    fun toExternal(ctx: Context, path: String): String {
        val root = privateRoot(ctx).absolutePath.trimEnd('/')
        val p = path.trimEnd('/')
        if (p == root) return EXTERNAL_ROOT
        if (p.startsWith("$root/")) return EXTERNAL_ROOT + p.removePrefix(root)
        return p
    }

    /**
     * 展示用路径：只显示两个固定标签，绝不暴露真实路径。
     *  - 私有空间下的一切路径 → 「world」
     *  - 手机存储下的一切路径 → 「0」
     *  - 任何 /data/ 开头的路径兜底也归入 world（防止等价路径漏网）
     * 其它（如外部挂载点）原样返回。
     */
    fun displayPath(ctx: Context, path: String): String {
        if (isPrivatePath(ctx, path)) return WORLD
        val p = normalize(path)
        if (p == EXTERNAL_ROOT || p.startsWith("$EXTERNAL_ROOT/")) return "0"
        // 兜底：本应用数据目录下的任何残留路径都不外泄
        if (p.startsWith("/data/")) return WORLD
        return p
    }

    fun init(ctx: Context) {
        val p = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        list = runCatching {
            val raw = p.getString(KEY, "") ?: ""
            if (raw.isBlank()) emptyList() else {
                val arr = JSONArray(raw)
                (0 until arr.length()).mapNotNull { i -> arr.optJSONObject(i)?.let { Workspace.fromJson(it) } }
            }
        }.getOrDefault(emptyList())
            /* 规范化路径（去尾斜杠）→ 去重 → 修掉历史上把整条路径当名称的条目 */
            .map { it.copy(id = it.path.trimEnd('/'), path = it.path.trimEnd('/')) }
            .distinctBy { it.path }
            .map { if (it.name.contains("/")) it.copy(name = Workspace.defaultName(it.path)) else it }
        current = p.getString(CUR, "") ?: ""

        // world 里那个文件夹的名字：优先用向导里填的工作区名
        val storedHome = p.getString("privateWorkspaceName", "") ?: ""
        privateName = storedHome.ifBlank { AgentConfig.workspaceName.ifBlank { "工作区" } }
            // 不能与 world 同名，否则会和总根混淆
            .let { if (it.contains("/") || it == WORLD) "工作区" else it }
        privateRootPath = privateRoot(ctx).absolutePath
        // world 里那个用户工作区目录：启动时就建好，保证切过去立刻能用
        runCatching { privateHome(ctx).mkdirs() }

        if (list.isEmpty()) {
            /*
             * 全新用户：第一个工作区**必须**是私有目录里那个以自己的
             * 工作区名命名的文件夹，而不是手机存储 —— 即使已经给了全部文件权限。
             * 私有目录不依赖任何存储权限，永远可用。
             */
            current = ensure(ctx, privateHome(ctx).absolutePath).id
            AgentConfig.workspace = current
            AgentConfig.save()
        } else if (current.isBlank() || list.none { it.id == current }) {
            current = list.first().id
            AgentConfig.workspace = list.first().path
        }
        persist(ctx)
    }

    /**
     * 向导填写工作区名之后调用：把 world 里那个文件夹改成这个名字，
     * 并把默认工作区指向它（全新用户第一次进来时的落点）。
     */
    fun applyOnboardingName(ctx: Context, name: String) {
        setPrivateName(ctx, name)
        val home = privateHome(ctx).absolutePath
        if (list.isEmpty() || list.all { it.path == EXTERNAL_ROOT }) {
            current = ensure(ctx, home).id
            AgentConfig.workspace = home
            AgentConfig.save()
            persist(ctx)
        }
    }

    /** 记住 world 里那个文件夹的名字（= 向导里的工作区名）。 */
    fun setPrivateName(ctx: Context, name: String) {
        val n = name.trim()
        if (n.isEmpty() || n.contains("/")) return
        val oldHome = privateHome(ctx)
        privateName = n
        val newHome = privateHome(ctx)
        // world 里那个文件夹改名：老目录还在且新名字不同 → 物理重命名，保住里面已有文件
        runCatching {
            if (oldHome.exists() && oldHome.absolutePath != newHome.absolutePath) {
                oldHome.renameTo(newHome)
            }
        }
        privateRootPath = privateRoot(ctx).absolutePath
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString("privateWorkspaceName", n).apply()
        // 已注册的私有工作区条目名称同步更新
        list = list.map {
            if (it.path == privateRootPath || it.path == oldHome.absolutePath) {
                it.copy(id = newHome.absolutePath, path = newHome.absolutePath, name = n)
            } else it
        }
        persist(ctx)
    }

    /**
     * 在手机存储与程序私有目录之间切换。
     *
     * 方向判定只看 [fromPath]（用户当前正在浏览的路径），不看「已选工作区」：
     * 否则面板里浏览到别处时点切换，会按旧状态判断方向，来回跳。
     *
     * 切到私有空间时**直接落在 world 里那个文件夹**（privateHome），
     * 不是停在 world 根。没有存储权限时只允许私有空间。
     *
     * @param fromPath 当前浏览路径，用于判断切去哪一边。
     * @return 切换后的工作区条目。
     */
    fun toggleExternalPrivate(ctx: Context, fromPath: String = current): Workspace {
        val onPrivateSide = isPrivatePath(ctx, fromPath)
        val canExternal = storageGranted()
        val target = when {
            // 在私有空间 + 有权限 → 切到手机存储根
            onPrivateSide && canExternal -> EXTERNAL_ROOT
            // 在私有空间 + 无权限 → 原地（保持私有）
            onPrivateSide -> privateHome(ctx).absolutePath
            // 在手机存储 → 切到私有空间里自己的工作区
            else -> privateHome(ctx).absolutePath
        }
        val ws = ensure(ctx, target)
        current = ws.id
        AgentConfig.workspace = ws.path
        AgentConfig.save()
        persist(ctx)
        return ws
    }

    fun all(): List<Workspace> = list

    fun currentPath(): String = current

    fun current(): Workspace? = list.firstOrNull { it.id == current }

    /** 新会话归属用：当前工作区路径；未初始化时退回配置里的路径。 */
    fun currentIdOrFallback(): String = current.ifBlank { AgentConfig.workspace }

    fun ofPath(path: String): Workspace? = list.firstOrNull { it.path == path }

    fun ensure(ctx: Context, rawPath: String): Workspace {
        val path = rawPath.trim().ifBlank { AgentConfig.workspace }.trimEnd('/').ifBlank { "/" }
        list.firstOrNull { it.path == path }?.let { return it }
        val ws = Workspace(path, Workspace.defaultName(path), path, System.currentTimeMillis())
        list = list + ws
        persist(ctx)
        return ws
    }

    /** 切换工作区：新目录→新建条目；已存在→原样复用，绝不改名、绝不动原有对话。 */
    fun switchTo(ctx: Context, rawPath: String): Workspace {
        val ws = ensure(ctx, rawPath)
        current = ws.id
        AgentConfig.workspace = ws.path
        AgentConfig.save()
        persist(ctx)
        return ws
    }

    fun rename(ctx: Context, id: String, name: String) {
        val n = name.trim()
        if (n.isEmpty()) return
        list = list.map { if (it.id == id) it.copy(name = n) else it }
        persist(ctx)
    }

    private fun persist(ctx: Context) {
        val arr = JSONArray()
        list.forEach { arr.put(it.toJson()) }
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY, arr.toString())
            .putString(CUR, current)
            .apply()
    }
}
