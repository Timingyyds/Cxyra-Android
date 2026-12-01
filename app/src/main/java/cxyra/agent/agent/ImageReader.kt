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
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import com.google.android.gms.tasks.Task
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * 无视觉模型的「眼睛」：离线 OCR（中文+拉丁）+ 二维码/条码识别。
 * 不依赖任何云服务，也不依赖 Google Play Services（ML Kit bundled 模型）。
 */
object ImageReader {

    data class Line(val text: String, val x: Int, val y: Int, val w: Int, val h: Int)

    data class Analysis(
        val path: String,
        val width: Int,
        val height: Int,
        val barcodes: List<Pair<String, String>>,
        val lines: List<Line>,
    ) {
        fun text(): String = buildString {
            appendLine("图片：$path（$width × $height）")
            if (barcodes.isEmpty()) {
                appendLine("二维码/条码：未识别到")
            } else {
                barcodes.forEachIndexed { i, (fmt, value) ->
                    appendLine("二维码/条码 ${i + 1}（$fmt）：$value")
                }
            }
            if (lines.isEmpty()) {
                appendLine("文字：未识别到")
            } else {
                appendLine("识别到的文字（${lines.size} 行，按自上而下、自左而右排）：")
                lines.forEachIndexed { i, l ->
                    appendLine("[${i + 1}] (${l.x},${l.y} ${l.w}×${l.h}) ${l.text}")
                }
            }
        }
    }

    suspend fun analyze(
        ctx: Context,
        path: String,
        ocr: Boolean = true,
        qr: Boolean = true,
        maxChars: Int = 8000,
    ): Analysis = withContext(Dispatchers.Default) {
        val file = resolve(ctx, path)
            ?: throw java.io.FileNotFoundException("图片不存在或无权访问：$path")
        val bitmap = decodeSampled(file, 2000)
            ?: throw IllegalStateException("图片解码失败：${file.absolutePath}")
        try {
            val barcodes = if (qr) scanBarcodes(bitmap) else emptyList()
            val lines = if (ocr) recognizeText(bitmap, maxChars) else emptyList()
            Analysis(file.absolutePath, bitmap.width, bitmap.height, barcodes, lines)
        } finally {
            bitmap.recycle()
        }
    }

    /** 支持普通路径、file:// 与 content://（后者复制到缓存再读）。 */
    fun resolve(ctx: Context, raw: String): File? {
        if (raw.isBlank()) return null
        val p = raw.trim().trim('"', '\'', '`')
        if (p.startsWith("content://")) {
            val tmp = File(ctx.cacheDir, "analyze-${System.currentTimeMillis()}.img")
            return runCatching {
                ctx.contentResolver.openInputStream(Uri.parse(p))?.use { input ->
                    tmp.outputStream().use { input.copyTo(it) }
                }
                if (tmp.exists() && tmp.length() > 0) tmp else null
            }.getOrNull()
        }
        val path = if (p.startsWith("file://")) {
            runCatching { Uri.parse(p).path }.getOrNull().orEmpty()
        } else p
        val f = File(path)
        return if (f.exists() && !f.isDirectory) f else null
    }

    private fun decodeSampled(file: File, target: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (bounds.outWidth / sample > target * 2) sample *= 2
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        return BitmapFactory.decodeFile(file.absolutePath, opts)
    }

    private suspend fun scanBarcodes(bitmap: Bitmap): List<Pair<String, String>> {
        val scanner = BarcodeScanning.getClient()
        try {
            val found = scanner.process(InputImage.fromBitmap(bitmap, 0)).await()
            return found.mapNotNull { b ->
                val value = b.rawValue ?: b.displayValue ?: return@mapNotNull null
                val format = when (b.format) {
                    Barcode.FORMAT_QR_CODE -> "QR"
                    Barcode.FORMAT_DATA_MATRIX -> "DataMatrix"
                    Barcode.FORMAT_AZTEC -> "Aztec"
                    Barcode.FORMAT_PDF417 -> "PDF417"
                    Barcode.FORMAT_CODE_128 -> "Code128"
                    Barcode.FORMAT_CODE_39 -> "Code39"
                    Barcode.FORMAT_EAN_13 -> "EAN13"
                    Barcode.FORMAT_EAN_8 -> "EAN8"
                    Barcode.FORMAT_UPC_A -> "UPCA"
                    Barcode.FORMAT_UPC_E -> "UPCE"
                    else -> "Barcode(${b.format})"
                }
                format to value
            }
        } finally {
            scanner.close()
        }
    }

    private suspend fun recognizeText(bitmap: Bitmap, maxChars: Int): List<Line> {
        val recognizer = TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build())
        try {
            val result = recognizer.process(InputImage.fromBitmap(bitmap, 0)).await()
            val out = mutableListOf<Line>()
            var used = 0
            var full = false
            for (block in result.textBlocks) {
                if (full) break
                for (line in block.lines) {
                    val t = line.text.trim()
                    if (t.isEmpty()) continue
                    if (used + t.length > maxChars) {
                        full = true
                        break
                    }
                    used += t.length
                    val box = line.boundingBox
                    out += Line(
                        t,
                        box?.left ?: 0, box?.top ?: 0,
                        box?.width() ?: 0, box?.height() ?: 0,
                    )
                }
            }
            return out.sortedWith(compareBy({ it.y }, { it.x }))
        } finally {
            recognizer.close()
        }
    }

    private suspend fun <T> Task<T>.await(): T = suspendCancellableCoroutine { cont ->
        addOnSuccessListener { cont.resume(it) }
        addOnFailureListener { cont.resumeWithException(it) }
        addOnCanceledListener { cont.cancel() }
    }
}