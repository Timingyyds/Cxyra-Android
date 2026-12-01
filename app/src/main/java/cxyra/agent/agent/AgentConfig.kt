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
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import org.json.JSONObject

/**
 * Agent 引擎全局配置。
 * 持久化在 SharedPreferences（"cxyra_agent"），所有引擎子系统从这里读取。
 * 默认值对齐 DeepSeek Harness 的生产参数（见功能实现文档附录 B）。
 */
object AgentConfig {
    private lateinit var prefs: SharedPreferences

    /* ---- 连接 ---- */
    var baseUrl: String = "https://api.deepseek.com/v1"
    var apiKey: String = ""
    var model: String = "deepseek-chat"
    var reasoningEffort: String = "medium"          // off | low | medium | high（部分端点支持）

    /* ---- 多厂商（模型选择面板）---- */
    var vendorId: String = "deepseek"
    var customBaseUrl: String = ""

    /* ---- 自定义视觉模型（识图优先走这条）----
     *
     * 主对话模型不一定支持图片输入（DeepSeek 就不支持）。这里单独配一个
     * OpenAI 兼容的视觉端点，填了之后 image_analyze / 发图识别都先走它，
     * 失败再回落到本地 OCR。
     *
     * 默认值给智谱 glm-4.6v-flash：官方标「永久免费、token 不限量、国内直连」，
     * 拿来当识图兜底最省事；用户也可以换成任意兼容端点。
     */
    var visionEnabled: Boolean = false
    var visionBaseUrl: String = "https://open.bigmodel.cn/api/paas/v4"
    var visionApiKey: String = ""
    var visionModel: String = "glm-4.6v-flash"

    /** 视觉模型是否可用：开关打开且三项都填了。 */
    fun visionReady(): Boolean =
        visionEnabled && visionBaseUrl.isNotBlank() && visionApiKey.isNotBlank() && visionModel.isNotBlank()
    var lastSessionId: String = ""                  // 上次退出时正在进行的会话，重启恢复
    var agentMode: String = "plan"                  // 智能体模式持久化
    var phoneControlMode: String = "virtual"        // virtual=虚拟屏（默认）/ main=主屏幕直控
    private val vendorKeys = mutableMapOf<String, String>()
    private val vendorModels = mutableMapOf<String, List<String>>()   // 拉取缓存的模型列表

    /* ---- 上下文窗口自动识别 ---- */
    // LiteLLM 开源模型库（assets/model_windows.json，~4700 个模型的 max_input_tokens）
    private val litellmWindows = mutableMapOf<String, Int>()
    // 厂商 /models 接口实测窗口（context_length 字段），按厂商缓存
    private val apiWindows = mutableMapOf<String, MutableMap<String, Int>>()

    /** 查 LiteLLM 库：精确 → 补厂商前缀 → 相互包含（取最长键名匹配）。 */
    fun litellmLookup(model: String): Int? {
        val m = model.lowercase().trim()
        litellmWindows[m]?.let { return it }
        litellmWindows["$vendorId/$m"]?.let { return it }
        var best: Pair<String, Int>? = null
        for ((k, w) in litellmWindows) {
            if (k == m || k.endsWith("/$m") || m.startsWith(k) || k.endsWith(m) || m.contains(k) || k.contains(m)) {
                if (best == null || k.length > best!!.first.length) best = k to w
            }
        }
        return best?.second
    }

    fun apiWindowOf(vendorId: String, model: String): Int? =
        apiWindows[vendorId]?.get(model.lowercase())

    fun setVendorWindows(id: String, windows: Map<String, Int>) {
        if (windows.isEmpty()) return
        apiWindows[id] = windows.toMutableMap()
        if (this::prefs.isInitialized) {
            prefs.edit().putString("apiWindows_$id", JSONObject(windows).toString()).apply()
        }
    }

    /** 当前生效厂商。 */
    fun vendor(): Vendor = Vendors.byId(vendorId)

    fun keyOf(id: String): String = vendorKeys[id] ?: ""
    fun modelsOf(id: String): List<String> = vendorModels[id] ?: Vendors.byId(id).defaultModels

    fun setKey(id: String, key: String) {
        vendorKeys[id] = key
        prefs.edit().putString("key_$id", key).apply()
        if (id == vendorId) apiKey = key
    }

    fun setModels(id: String, models: List<String>) {
        vendorModels[id] = models
        prefs.edit().putString("models_$id", models.joinToString("\n")).apply()
    }

    fun updateCustomBaseUrl(url: String) {
        customBaseUrl = url
        prefs.edit().putString("customBaseUrl", url).apply()
        if (vendorId == "custom") baseUrl = url
    }

    /** 厂商的有效 baseUrl（custom 用用户填的端点）。 */
    fun vendorBaseUrl(v: Vendor): String =
        if (v.id == "custom") customBaseUrl.trim() else v.baseUrl

    /** 选中厂商 + 模型：写入生效配置（baseUrl/apiKey/model/上下文窗口）。 */
    fun selectModel(id: String, modelId: String) {
        vendorId = id
        val v = Vendors.byId(id)
        baseUrl = vendorBaseUrl(v).ifBlank { baseUrl }
        apiKey = keyOf(id)
        model = modelId
        // 手动设置过的窗口优先，不被厂商默认值覆盖（否则 8K 会被悄悄重置成 128K/1000K）
        if (!windowManual) contextWindow = windowFor(v, modelId)
        save()
    }

    /** 模型上下文窗口。 */
    fun windowFor(v: Vendor, modelId: String): Int = Vendors.windowFor(v, modelId)

    /**
     * 厂商是否已配置可用：看 API Key 是否已填（或无 Key 渠道）。
     */
    fun vendorReady(id: String): Boolean {
        val v = Vendors.byId(id)
        return when (v.id) {
            "custom" -> customBaseUrl.isNotBlank() && keyOf(id).isNotBlank()
            else -> keyOf(id).isNotBlank() || !v.needsKey
        }
    }

    /* ---- 窗口与生成 ---- */
    var contextWindow: Int = 64_000                 // 模型上下文窗口（token）
    /** 用户是否手动指定过窗口：为 true 时切换模型不再自动覆盖。 */
    var windowManual: Boolean = false
    /**
     * 单次输出上限（token）。0 = 不限制：请求里不发送 max_tokens 字段，
     * 由服务端按模型能力自行决定能生成多少，直到自然结束。
     */
    var maxTokens: Int = 0
    /** 输出预留：maxTokens=0（不限制）时按窗口比例估算，供压缩预算使用。 */
    fun outputReserveTokens(): Int =
        if (maxTokens > 0) maxTokens
        else (contextWindow * 0.30f).toInt().coerceIn(1_024, 65_536)
    var thresholdRatio: Float = 0.8f                // 压缩触发阈值（窗口占比）
    var headroomTokens: Int = 65_536                // 压缩预留（实际生效值不超过单次输出预留）
    var retainRatio: Float = 0.16f                  // 压缩时保留尾部比例
    var autoCompact: Boolean = true
    var compactionRetries: Int = 1                  // 摘要失败重试次数（Harness 默认 1）
    var maxOverflowRetries: Int = 1                 // 上下文溢出后“压缩再重试”次数

    /* ---- 工具与安全 ---- */
    var webAccess: Boolean = true                   // 网络访问：web_search / web_fetch / 浏览器
    var terminalEnabled: Boolean = true             // 终端：shell / adb / 后台任务
    var mcpEnabled: Boolean = true                  // 扩展工具：手机控制 / 子代理 / 定时任务
    var workspace: String = "/storage/emulated/0"   // 工具的工作目录根
    /**
     * 私有工作区（files/world）显示用的名称。
     * 取自首次向导里填的「工作区名称」，为空时回退 world。
     */
    var workspaceName: String = ""
    /**
     * 是否已经完成过首次启动向导。
     *
     * 只有 [cxyra.agent.BuildFlags.ONBOARDING_EVERY_LAUNCH] = false 时才用它：
     * 首次启动写 true，之后启动直接进主界面。
     */
    var onboarded: Boolean = false
    var approvalMode: String = "auto"               // auto | ask（ask=写文件/命令前弹审批卡）
    /** 结论里的链接点击后在哪打开：inapp=内置浏览器，external=系统浏览器 */
    var linkOpenMode: String = "inapp"
    var displayName: String = ""                    // 个人资料：显示名称
    var role: String = ""                           // 个人资料：角色
    var email: String = ""                          // 个人资料：邮箱
    var profileLanguage: String by androidx.compose.runtime.mutableStateOf("zh-CN") // 应用语言偏好，切换时触发 Compose 重组
    var homeRegion: String = ""                      // 用户自行填写的地区；不从时区推断
    var timeZoneId: String = java.util.TimeZone.getDefault().id
    var shellTimeoutMs: Long = 120_000L
    var shellMaxTimeoutMs: Long = 600_000L
    var maxOutputBytes: Int = 64_000
    /** 极端保护阈值：正常单轮只受上下文窗口限制，不做固定步数截断。 */
    var maxStepsPerTurn: Int = 5000
    var maxParallelToolCalls: Int = 4
    var subagentMaxDepth: Int = 2
    var subagentMaxActive: Int = 3

    /* ---- 网络 ---- */
    var webSearchApiKey: String = ""                // 留空则 web_search 走免费抓取降级
    var searchProviderId: String = "deepseek-search-api"
    var streamIdleTimeoutMs: Long = 300_000L        // SSE 空闲看门狗

    /* ---- 重试 ---- */
    var maxRetries: Int = 5
    var retryInitialMs: Long = 500L
    var retryMaxMs: Long = 10_000L

    /**
     * 是否可用（决定「能不能发送」）：API Key 是否已填 —— 与 [vendorReady] 同一套口径。
     * 两边不一致的话，会出现「面板里能选、发出去却弹设置」的割裂。
     */
    fun isConfigured(): Boolean = apiKey.isNotBlank()

    fun load(context: Context) {
        prefs = context.getSharedPreferences("cxyra_agent", Context.MODE_PRIVATE)
        baseUrl = prefs.getString("baseUrl", baseUrl) ?: baseUrl
        apiKey = prefs.getString("apiKey", apiKey) ?: apiKey
        model = prefs.getString("model", model) ?: model
        contextWindow = prefs.getInt("contextWindow", contextWindow)
        windowManual = prefs.getBoolean("windowManual", false)
        // 默认不限制（0）；老版本默认写过 8192，视为「从未设置」也归 0
        maxTokens = prefs.getInt("maxTokens", 0)
            .let { if (it == 8_192) 0 else it.coerceAtLeast(0) }
        workspace = prefs.getString("workspace", workspace) ?: workspace
        workspaceName = prefs.getString("workspaceName", workspaceName) ?: workspaceName
        onboarded = prefs.getBoolean("onboarded", onboarded)
        approvalMode = prefs.getString("approvalMode", approvalMode) ?: approvalMode
        webAccess = prefs.getBoolean("webAccess", webAccess)
        terminalEnabled = prefs.getBoolean("terminalEnabled", terminalEnabled)
        mcpEnabled = prefs.getBoolean("mcpEnabled", mcpEnabled)
        linkOpenMode = prefs.getString("linkOpenMode", linkOpenMode) ?: linkOpenMode
        displayName = prefs.getString("displayName", displayName) ?: displayName
        role = prefs.getString("role", role) ?: role
        email = prefs.getString("email", email) ?: email
        profileLanguage = prefs.getString("profileLanguage", profileLanguage) ?: profileLanguage
        homeRegion = prefs.getString("homeRegion", homeRegion) ?: homeRegion
        timeZoneId = prefs.getString("timeZoneId", java.util.TimeZone.getDefault().id)
            ?.takeIf { it in java.util.TimeZone.getAvailableIDs() }
            ?: java.util.TimeZone.getDefault().id
        webSearchApiKey = prefs.getString("webSearchApiKey", webSearchApiKey) ?: webSearchApiKey
        autoCompact = prefs.getBoolean("autoCompact", autoCompact)
        thresholdRatio = prefs.getFloat("thresholdRatio", thresholdRatio)
        headroomTokens = prefs.getInt("headroomTokens", headroomTokens)
        retainRatio = prefs.getFloat("retainRatio", retainRatio)
        compactionRetries = prefs.getInt("compactionRetries", compactionRetries)
        maxOverflowRetries = prefs.getInt("maxOverflowRetries", maxOverflowRetries)
        reasoningEffort = prefs.getString("reasoningEffort", reasoningEffort) ?: reasoningEffort
        vendorId = prefs.getString("vendorId", vendorId) ?: vendorId
        customBaseUrl = prefs.getString("customBaseUrl", customBaseUrl) ?: customBaseUrl
        // 自定义视觉模型（识图优先走这条）
        visionEnabled = prefs.getBoolean("visionEnabled", visionEnabled)
        visionBaseUrl = prefs.getString("visionBaseUrl", visionBaseUrl) ?: visionBaseUrl
        visionApiKey = prefs.getString("visionApiKey", visionApiKey) ?: visionApiKey
        visionModel = prefs.getString("visionModel", visionModel) ?: visionModel
        lastSessionId = prefs.getString("lastSessionId", "") ?: ""
        agentMode = prefs.getString("agentMode", agentMode) ?: agentMode
        phoneControlMode = prefs.getString("phoneControlMode", phoneControlMode) ?: phoneControlMode
        for (v in Vendors.all) {
            prefs.getString("key_${v.id}", null)?.let { vendorKeys[v.id] = it }
            prefs.getString("models_${v.id}", null)?.let { s ->
                val list = s.split("\n").filter { it.isNotBlank() }
                if (list.isNotEmpty()) vendorModels[v.id] = list
            }
            prefs.getString("apiWindows_${v.id}", null)?.let { s ->
                runCatching {
                    val o = JSONObject(s)
                    val map = mutableMapOf<String, Int>()
                    for (k in o.keys()) map[k.lowercase()] = o.optInt(k)
                    if (map.isNotEmpty()) apiWindows[v.id] = map
                }
            }
        }
        // LiteLLM 开源模型窗口库（~4700 个模型）
        runCatching {
            context.assets.open("model_windows.json").bufferedReader().use { r ->
                val o = JSONObject(r.readText())
                for (k in o.keys()) litellmWindows[k.lowercase()] = o.optInt(k)
            }
        }
        // 恢复生效配置
        val v = Vendors.byId(vendorId)
        baseUrl = if (v.id == "custom") customBaseUrl.ifBlank { baseUrl } else v.baseUrl
        apiKey = keyOf(vendorId)
    }

    fun save() {
        if (!this::prefs.isInitialized) return
        prefs.edit()
            .putString("baseUrl", baseUrl)
            .putString("apiKey", apiKey)
            .putString("model", model)
            .putInt("contextWindow", contextWindow)
            .putBoolean("windowManual", windowManual)
            .putInt("maxTokens", maxTokens)
            .putString("workspace", workspace)
            .putString("workspaceName", workspaceName)
            .putBoolean("onboarded", onboarded)
            .putString("approvalMode", approvalMode)
            .putBoolean("webAccess", webAccess)
            .putBoolean("terminalEnabled", terminalEnabled)
            .putBoolean("mcpEnabled", mcpEnabled)
            .putString("linkOpenMode", linkOpenMode)
            .putString("displayName", displayName)
            .putString("role", role)
            .putString("email", email)
            .putString("profileLanguage", profileLanguage)
            .putString("homeRegion", homeRegion)
            .putString("timeZoneId", timeZoneId)
            .putString("webSearchApiKey", webSearchApiKey)
            .putBoolean("autoCompact", autoCompact)
            .putFloat("thresholdRatio", thresholdRatio)
            .putInt("headroomTokens", headroomTokens)
            .putFloat("retainRatio", retainRatio)
            .putInt("compactionRetries", compactionRetries)
            .putInt("maxOverflowRetries", maxOverflowRetries)
            .putString("reasoningEffort", reasoningEffort)
            .putString("vendorId", vendorId)
            .putString("customBaseUrl", customBaseUrl)
            .putBoolean("visionEnabled", visionEnabled)
            .putString("visionBaseUrl", visionBaseUrl)
            .putString("visionApiKey", visionApiKey)
            .putString("visionModel", visionModel)
            .putString("lastSessionId", lastSessionId)
            .putString("agentMode", agentMode)
            .putString("phoneControlMode", phoneControlMode)
            .apply()
    }

    /* ---- 压缩预算（对齐 Harness compaction-basic/config.ts）---- */

    /** 消息预算 = 上下文窗口 − 单次输出预留。 */
    /** 消息预算 = 窗口 − 输出预留；小窗口时输出预留自动收敛，避免预算变成 0 使压缩永不触发。 */
    fun messageBudgetTokens(): Int {
        val reserve = minOf(outputReserveTokens(), (contextWindow * 0.30f).toInt())
        return (contextWindow - reserve).coerceAtLeast(1)
    }

    /**
     * 实际生效的 headroom：配置值可能按大窗口设置（Harness 默认 65536），
     * 但摘要本身也受单次输出预留限制，因此不能超过输出预留。
     */
    fun effectiveHeadroomTokens(): Int =
        minOf(headroomTokens, outputReserveTokens()).coerceAtLeast(0)

    /** 用户手动设置窗口：记住这是手动值，后续切模型不覆盖。 */
    fun setContextWindowManually(size: Int) {
        contextWindow = size
        windowManual = true
        save()
    }

    /** 恢复自动跟随模型窗口。 */
    fun useAutoWindow() {
        windowManual = false
        contextWindow = windowFor(vendor(), model)
        save()
    }

    /** 压缩阈值（token）= min(窗口×ratio, 消息预算 − headroom)。 */
    /**
     * 压缩阈值 —— 对齐 Harness resolveCompactSpec：
     * threshold = floor(min(窗口 × thresholdRatio, 消息预算 − headroom))。
     * headroom 按配置值生效；仅当它大到把预算吃空时，才退化为预算本身，
     * 避免出现“阈值 1”这种永远立刻触发的荒谬值。
     */
    fun thresholdTokens(): Int {
        val byRatio = (contextWindow * thresholdRatio).toInt()
        val messageBudget = messageBudgetTokens()
        if (messageBudget <= 0) return byRatio.coerceAtLeast(1)
        val pressureBudget = messageBudget - effectiveHeadroomTokens()
        if (pressureBudget <= 0) {
            // 预算不足以容纳 headroom：只用比例口径，保证仍是个有效阈值
            return byRatio.coerceAtLeast(1)
        }
        return minOf(byRatio, pressureBudget).coerceAtLeast(1)
    }

    /**
     * 保留尾部预算 —— 对齐 Harness：retain = floor(消息预算 × retainRatio)。
     * 必须小于阈值；超出时钳到阈值的 90%，保证一定存在可压缩区间。
     */
    fun retainTokens(): Int {
        val messageBudget = messageBudgetTokens().coerceAtLeast(0)
        val retain = (messageBudget * retainRatio).toInt()
        val threshold = thresholdTokens()
        val ceiling = (threshold * 0.9f).toInt().coerceAtLeast(0)
        return retain.coerceIn(0, ceiling)
    }
}
