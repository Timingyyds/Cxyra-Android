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

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.util.concurrent.atomic.AtomicLong

/**
 * 后台作业系统（文档第十一节）。
 * 输出环 = 有界 StringBuilder（保留尾部）；状态机 running→completed|killed|failed；
 * 归属隔离：任务属于启动它的会话；owner 取消时任务被取消。
 */
class JobRegistry(private val scope: CoroutineScope) {

    enum class Status { RUNNING, COMPLETED, KILLED, FAILED }

    class Job(
        val id: String,
        val kind: String,               // bash | subagent | workflow | schedule-run
        val label: String,
        val ownerSessionId: String,
        internal val deferred: CompletableDeferred<JobOutcome>,
        internal var handle: kotlinx.coroutines.Job? = null,
    ) {
        val output = StringBuilder()     // 输出环（尾部保留）
        var totalBytes = 0L
        @Volatile var status: Status = Status.RUNNING
        @Volatile var progressLine: String = ""
        var detail: String = ""

        fun appendOutput(text: String, maxBytes: Int = 256_000) {
            synchronized(output) {
                totalBytes += text.length
                output.append(text)
                if (output.length > maxBytes) output.delete(0, output.length - maxBytes)
            }
        }
        fun tail(n: Int = 8000): String = synchronized(output) {
            output.toString().takeLast(n)
        }
    }

    data class JobOutcome(val status: Status, val detail: String, val result: String? = null)

    private val nextId = AtomicLong(1)
    private val jobs = LinkedHashMap<String, Job>()

    /** 启动一个后台作业；run 挂起体结束时作业进入终态。 */
    fun start(kind: String, label: String, ownerSessionId: String, run: suspend (Job) -> String): Job {
        val id = "job_${nextId.getAndIncrement()}"
        val deferred = CompletableDeferred<JobOutcome>()
        val job = Job(id, kind, label, ownerSessionId, deferred)
        synchronized(jobs) { jobs[id] = job }
        job.handle = scope.launch {
            try {
                val result = run(job)
                if (job.status == Status.RUNNING) {
                    job.status = Status.COMPLETED
                    job.detail = "completed"
                    deferred.complete(JobOutcome(Status.COMPLETED, "completed", result))
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                job.status = Status.KILLED
                job.detail = "killed"
                deferred.complete(JobOutcome(Status.KILLED, "killed"))
            } catch (e: Exception) {
                job.status = Status.FAILED
                job.detail = e.message ?: e.toString()
                deferred.complete(JobOutcome(Status.FAILED, job.detail))
            }
            synchronized(jobs) { jobs.remove(id) }
        }
        return job
    }

    fun get(id: String): Job? = synchronized(jobs) { jobs[id] }

    fun list(ownerSessionId: String, all: Boolean): List<Job> = synchronized(jobs) {
        jobs.values.filter { all || it.ownerSessionId == ownerSessionId }
            .sortedByDescending { it.id.substringAfter("job_").toLongOrNull() ?: 0L }
    }

    fun kill(id: String): Boolean {
        val j = get(id) ?: return false
        if (j.status == Status.RUNNING) {
            j.status = Status.KILLED
            j.handle?.cancel()
        }
        return true
    }

    fun cancelAllFor(ownerSessionId: String) {
        synchronized(jobs) { jobs.values.filter { it.ownerSessionId == ownerSessionId } }.forEach { kill(it.id) }
    }

    /** JSON 描述（job_list 工具用）。 */
    fun jobJson(j: Job): JSONObject = JSONObject()
        .put("jobId", j.id)
        .put("kind", j.kind)
        .put("label", j.label)
        .put("status", j.status.name.lowercase())
        .put("progress", j.progressLine)
        .put("outputBytes", j.totalBytes)
        .put("detail", j.detail)
}
