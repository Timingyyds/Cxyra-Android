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

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.UUID

/**
 * 定时任务调度（文档第十二节）。
 * 持久化 JSON（schedules.json）；Host 拥有，独立于会话存活；
 * 到期投递 = 带归属的普通用户消息进入目标会话。
 */
class Scheduler(
    private val file: File,
    private val scope: kotlinx.coroutines.CoroutineScope,
    private val deliver: suspend (prompt: String, scheduleId: String) -> Unit,
) {
    data class Schedule(
        val id: String,
        val prompt: String,
        val kind: String,             // after | at | every | daily
        val afterSeconds: Long = 0,
        val atIso: String? = null,
        val intervalMinutes: Long = 0,
        val dailyTime: String? = null,
        val timeZone: String = "Asia/Shanghai",
        var nextRunAt: Long = 0,
        var lastRunAt: Long = 0,
        var createdAt: Long = System.currentTimeMillis(),
    )

    private val items = mutableListOf<Schedule>()
    private val lock = Any()

    init {
        load()
        scope.launch {
            while (isActive) {
                kotlinx.coroutines.delay(15_000)
                poll()
            }
        }
    }
    fun create(prompt: String, timing: JSONObject): JSONObject {
        val kind = timing.optString("kind", "after")
        val zone = runCatching { ZoneId.of(timing.optString("timeZone", AgentConfig.timeZoneId)) }
            .getOrDefault(ZoneId.systemDefault())
        val now = System.currentTimeMillis()
        val s = Schedule(
            id = "sch_" + UUID.randomUUID().toString().replace("-", "").take(10),
            prompt = prompt,
            kind = kind,
            afterSeconds = timing.optLong("afterSeconds", 60),
            atIso = timing.optString("time", null),
            intervalMinutes = timing.optLong("intervalMinutes", 60),
            dailyTime = timing.optString("time", null),
            timeZone = zone.id,
            nextRunAt = when (kind) {
                "after" -> now + timing.optLong("afterSeconds", 60) * 1000
                "at" -> runCatching {
                    Instant.parse(timing.getString("time")).toEpochMilli()
                }.getOrElse { now + 60_000 }
                "every" -> now + timing.optLong("intervalMinutes", 60) * 60_000
                "daily" -> nextDaily(timing.optString("time", "09:00"), zone, now)
                else -> now + 60_000
            },
        )
        synchronized(lock) { items += s }
        save()
        return toJson(s)
    }

    private fun nextDaily(hhmm: String, zone: ZoneId, now: Long): Long {
        val parts = hhmm.split(":")
        val h = parts.getOrNull(0)?.toIntOrNull() ?: 9
        val m = parts.getOrNull(1)?.toIntOrNull() ?: 0
        val today = LocalDateTime.ofInstant(Instant.ofEpochMilli(now), zone)
            .withHour(h).withMinute(m).withSecond(0).withNano(0)
        val t = today.atZone(zone).toInstant().toEpochMilli()
        return if (t > now) t else today.plusDays(1).atZone(zone).toInstant().toEpochMilli()
    }

    fun list(): JSONArray = synchronized(lock) { JSONArray(items.map { toJson(it) }) }

    fun delete(id: String): Boolean = synchronized(lock) {
        val removed = items.removeIf { it.id == id }
        if (removed) save()
        removed
    }

    private suspend fun poll() {
        val now = System.currentTimeMillis()
        val due = synchronized(lock) { items.filter { it.nextRunAt <= now } }
        for (s in due) {
            if (!currentCoroutineContext().isActive) return
            synchronized(lock) {
                s.lastRunAt = now
                s.nextRunAt = when (s.kind) {
                    "after", "at" -> Long.MAX_VALUE      // 一次性：投递后删除
                    "every" -> now + s.intervalMinutes * 60_000
                    "daily" -> nextDaily(s.dailyTime ?: "09:00", ZoneId.of(s.timeZone), now)
                    else -> Long.MAX_VALUE
                }
            }
            runCatching { deliver(s.prompt, s.id) }
            if (s.kind == "after" || s.kind == "at") delete(s.id)
            save()
        }
    }

    private fun toJson(s: Schedule): JSONObject = JSONObject()
        .put("id", s.id)
        .put("prompt", s.prompt.take(200))
        .put("kind", s.kind)
        .put("nextRunAt", if (s.nextRunAt == Long.MAX_VALUE) JSONObject.NULL else s.nextRunAt)
        .put("lastRunAt", if (s.lastRunAt == 0L) JSONObject.NULL else s.lastRunAt)

    private fun save() {
        runCatching {
            file.parentFile?.mkdirs()
            file.writeText(JSONArray(synchronized(lock) { items.map { toJson(it) } }).toString(2))
        }
    }

    private fun load() {
        runCatching {
            if (!file.exists()) return
            val arr = JSONArray(file.readText())
            synchronized(lock) {
                items.clear()
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    // 重启补投：错过的 nextRunAt 直接改为现在
                    val next = o.optLong("nextRunAt", 0)
                    items += Schedule(
                        id = o.getString("id"),
                        prompt = o.getString("prompt"),
                        kind = o.optString("kind", "after"),
                        atIso = o.optString("time", null),
                        dailyTime = o.optString("time", null),
                        nextRunAt = if (next in 1 until System.currentTimeMillis()) System.currentTimeMillis() + 5_000 else next,
                    )
                }
            }
        }
    }

    companion object {
        private val ISO_FMT: DateTimeFormatter = DateTimeFormatter.ISO_DATE_TIME
    }
}
