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

/**
 * 思考强度阶梯。
 *
 * ## 为什么需要它
 *
 * 旧实现把「思考强度」写死成 `off / low / medium / high / max` 五档，但那套名字
 * **只有 OpenAI 系接口认**。每条渠道的真实档位各不相同：
 *
 * | 渠道 | 上游 `reasoning_effort` 取值 |
 * | --- | --- |
 * | OpenAI 兼容 | `minimal` / `low` / `medium` / `high` |
 * | Anthropic 兼容 | 走预算 token，不发该字段 |
 *
 * 于是旧实现必须做一次「面板档位 → 上游档位」的映射，用户拖到 `medium`、
 * 上游收到的却是 `high` —— **滑块显示的和真实生效的不是一回事**。
 *
 * 现在改成：滑块直接枚举**该模型真实支持的档位**，选中值**原样**发给上游。
 * 拖到哪一档，上游收到的就是哪一档。
 */
object EffortLadder {

    /** 一档。`id` 是直接发给上游的值，`label` 是展示名。 */
    data class Level(val id: String, val label: String)

    /**
     * 某个模型的可用档位。
     *
     * `levels` 为空表示该模型不受思考强度控制（例如上游声明
     * `support_thinking=false`，或这是纯文本非推理模型）—— 界面应显示
     * 「该模型不提供思考强度」而不是给一个发了没用的滑块。
     */
    data class Ladder(
        val levels: List<Level>,
        /** 当前应发出去的值；必定在 [levels] 内，或为空（不发送）。 */
        val current: String,
        /** 档位来自哪里，用于界面标注，避免用户以为所有渠道都一样。 */
        val source: String,
    ) {
        val supported: Boolean get() = levels.isNotEmpty()
        val index: Int get() = levels.indexOfFirst { it.id == current }.coerceAtLeast(0)
    }

    /* ── OpenAI 系通用档位 ── */
    private val OPENAI = listOf(
        Level("none", "关闭"),
        Level("low", "低"),
        Level("medium", "中"),
        Level("high", "高"),
    )

    /** 上游档位原生名 → 展示名，直接透传。 */
    private val LEVEL_LABELS = mapOf(
        "light" to "轻",
        "high" to "高",
        "extra_high" to "极高",
        "xhigh" to "极高",
        "max" to "最大",
        "medium" to "中",
        "low" to "低",
        "none" to "关闭",
        "off" to "关闭",
        "on" to "开启",
    )

    /**
     * 档位顺序（从弱到强），用于把远端乱序结果排好。
     *
     * `off` 必须在最左、`on` 必须在最右：只有开关两档的模型如果把 `on`
     * 排在前面，滑块右边就会显示成「关」，看起来像没有开启选项。
     */
    private val LEVEL_ORDER = listOf(
        "off", "none", "disabled",
        "light", "low",
        "medium",
        "high", "xhigh", "extra_high", "max",
        "on", "enabled",
    )

    private fun orderOf(id: String): Int = LEVEL_ORDER.indexOf(id).takeIf { it >= 0 } ?: 50

    /** 当前渠道的可用档位（OpenAI 兼容端点统一四档）。 */
    fun forModel(vendorId: String, modelId: String): Ladder = Ladder(
        levels = OPENAI,
        current = normalizeOpenAi(AgentConfig.reasoningEffort),
        source = "OpenAI 兼容",
    )

    /** 把远端声明的一组档位名整理成阶梯。 */
    private fun fromDeclared(declared: List<String>, current: String, source: String): Ladder {
        if (declared.isEmpty()) return Ladder(emptyList(), "", source)
        val ordered = declared.sortedBy { orderOf(it) }
        val levels = ordered.map { Level(it, LEVEL_LABELS[it] ?: it) }
        // 当前值不在该模型档位里（换模型了）：落到最接近的一档，别硬发非法值
        val hit = levels.firstOrNull { it.id == current }
            ?: levels.firstOrNull { it.id == "high" }
            ?: levels.firstOrNull { it.id == "medium" }
            // 只剩开关两档时默认「开」：思考关掉等于把这个模型降级成普通模型
            ?: levels.firstOrNull { it.id == "on" }
            ?: levels.last()
        return Ladder(levels, hit.id, source)
    }

    private fun normalizeOpenAi(raw: String): String = when (raw) {
        "off", "none" -> "none"
        "low", "minimal" -> "low"
        "high", "xhigh", "max", "extra_high" -> "high"
        "medium" -> "medium"
        else -> "medium"
    }

    /**
     * 设定档位并落盘。
     *
     * 存的是**上游原生值**（`light` / `extra_high` / `on` …），不是展示名。
     */
    fun apply(ladder: Ladder, levelId: String) {
        if (ladder.levels.none { it.id == levelId }) return
        AgentConfig.reasoningEffort = levelId
        AgentConfig.save()
    }

    /**
     * 发送前的最终取值。
     *
     * 非推理模型（阶梯为空）一律返回 `null` —— **不要**退回到旧的面板档位，
     * 那会给不支持思考的模型发一个它不认的字段。
     */
    fun wireValue(vendorId: String, modelId: String): String? {
        val ladder = forModel(vendorId, modelId)
        if (!ladder.supported) return null
        val v = ladder.current.ifBlank { ladder.levels.first().id }
        return v.takeIf { it != "none" && it != "off" }
    }
}
