package com.quizo.ai.core.data.document

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Rect
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.quizo.ai.core.debug.AppDebugLogStore
import com.quizo.ai.platform.capture.ocr.LocalOcrManager
import org.apache.poi.hwpf.HWPFDocument
import org.apache.poi.hwpf.extractor.WordExtractor
import org.apache.poi.xwpf.usermodel.XWPFDocument
import java.io.ByteArrayInputStream
import java.io.File
import java.io.InputStream
import kotlinx.coroutines.runBlocking
import kotlin.math.roundToInt

/** 文档解析失败时抛出的异常。 */
class DocumentExtractException(message: String) : Exception(message)

/**
 * PDFBox 的懒初始化兜底（幂等）。
 *
 * PDFBox Android 版要求先调 PDFBoxResourceLoader.init(context)，否则首次
 * 解析 PDF 时 GlyphList 类初始化失败（glyphlist.txt not found →
 * ExceptionInInitializerError），此后 PDFTextStripper 类被标记失败，再解析
 * 只报 NoClassDefFoundError。QuizoApplication.onCreate 里已初始化一次，
 * 这里再兜底一次，覆盖 Application 初始化被跳过 / 进程内首次调用即 PDF 的情况。
 */
@Volatile
private var pdfBoxInitialized = false

private const val LOG_TAG = "DocImportOcr"

/** OCR 兜底时单页位图的长边上限：控制大扫描件的内存占用。 */
private const val OCR_PAGE_MAX_EDGE = 2048

fun ensurePdfBoxInitialized(context: Context?) {
    if (pdfBoxInitialized || context == null) return
    synchronized(DocumentExtractException::class.java) {
        if (pdfBoxInitialized) return
        runCatching { PDFBoxResourceLoader.init(context) }.onSuccess { pdfBoxInitialized = true }
    }
}

/**
 * 从上传的文件流里读出正文。
 *
 * 支持：docx（段落 + 表格）、doc（旧版 Word）、pdf、txt / md / csv。
 * 注意：不要在文件顶层直接创建 POI / PDFBox 的对象——它们的类初始化
 * （log4j 等）一旦失败，整个文件类会被标记失败，此后只报 NoClassDefFoundError。
 * 所有解析都在函数里现用现建。
 *
 * @param context 用于 PDFBox 懒初始化；传 null 时跳过兜底（仍可解析非 PDF）。
 */
fun extractDocumentText(input: InputStream, fileName: String, context: Context? = null): String {
    // 大小不限：不再设文件字节上限、正文字符截断，整份读入后切段存本地。
    // 大文档导入会变慢（解析 + 切段 + 写 JSON），UI 文案已注明。
    val bytes = readAll(input)
    val ext = fileName.substringAfterLast('.', "").lowercase()
    val text = when (ext) {
        "docx" -> extractDocx(ByteArrayInputStream(bytes))
        "doc" -> extractDoc(ByteArrayInputStream(bytes))
        "pdf" -> extractPdf(ByteArrayInputStream(bytes), context)
        "txt", "md", "csv" -> bytes.toString(Charsets.UTF_8).removePrefix("\uFEFF")
        else -> throw DocumentExtractException(
            "不支持的文件格式：${ext.ifBlank { "（无扩展名）" }}（支持 docx、doc、pdf、txt、md、csv）"
        )
    }
    val cleaned = text.trim()
    if (cleaned.isBlank()) {
        // 仅 PDF 文字层读出空白（扫描版 PDF）时走本地 OCR 兜底；
        // 非 PDF 文件、文字层非空的 PDF 保持原有行为不动。
        if (ext == "pdf") {
            val ocrText = ocrScannedPdf(bytes, context)
            if (ocrText.isNotBlank()) return ocrText
        }
        throw DocumentExtractException("文件里没有读到文字（可能是扫描版 PDF 或空文件）")
    }
    return cleaned
}

private fun readAll(input: InputStream): ByteArray {
    val out = java.io.ByteArrayOutputStream()
    val buf = ByteArray(8192)
    while (true) {
        val n = input.read(buf)
        if (n < 0) break
        out.write(buf, 0, n)
    }
    return out.toByteArray()
}

private fun extractDocx(input: InputStream): String {
    XWPFDocument(input).use { doc ->
        val parts = mutableListOf<String>()
        for (paragraph in doc.paragraphs) {
            val text = paragraph.text.trim()
            if (text.isNotEmpty()) parts.add(text)
        }
        for (table in doc.tables) {
            for (row in table.rows) {
                val cells = row.tableCells.map { cell ->
                    cell.paragraphs.joinToString(" ") { it.text.trim() }
                }.filter { it.isNotBlank() }
                if (cells.isNotEmpty()) parts.add(cells.joinToString("\t"))
            }
        }
        return parts.joinToString("\n")
    }
}

private fun extractDoc(input: InputStream): String {
    HWPFDocument(input).use { doc ->
        WordExtractor(doc).use { extractor ->
            return extractor.text
                .replace('\r', '\n')
        }
    }
}

private fun extractPdf(input: InputStream, context: Context?): String {
    ensurePdfBoxInitialized(context)
    try {
        PDDocument.load(input).use { doc ->
            return PDFTextStripper().getText(doc)
        }
    } catch (e: ExceptionInInitializerError) {
        // GlyphList 类初始化失败（资源未找到）：PDFBox 未正确初始化。
        // 类已被标记失败，本次进程内再试也只会报 NoClassDefFoundError，
        // 转成可读错误，让用户重启应用后重试。
        throw DocumentExtractException("PDF 解析组件未初始化，请重启应用后重试")
    } catch (e: NoClassDefFoundError) {
        throw DocumentExtractException("PDF 解析组件未初始化，请重启应用后重试")
    }
}

/**
 * 扫描版 PDF（文字层为空）的本地 OCR 兜底：仅由 [extractDocumentText] 在
 * PDF 文字层读出空白后调用。用 PdfRenderer 逐页渲染成位图调本地 OCR，
 * 按页拼成正文后由调用方走既有切段入库。
 *
 * 失败回退：单页渲染失败、OCR 报错或某页识别为空都跳过该页；全部页都
 * 无文字、没有可用 OCR（lite 版）或整体出错时返回 ""，调用方继续抛
 * “文件里没有读到文字”的既有错误。混合 PDF（部分页有文字层）不会走到
 * 这里——文字层只要有内容就不算空白。
 *
 * 本函数不是挂起函数，而 [LocalOcrManager.recognize] 是挂起函数，用
 * runBlocking 桥接；调用方本就在 Dispatchers.IO 上执行，不阻塞主线程。
 */
private fun ocrScannedPdf(bytes: ByteArray, context: Context?): String {
    val ctx = context ?: return ""
    val ocr = LocalOcrManager(ctx)
    // lite 版 installed = false（recognize 也会直接抛错）：放弃兜底，保持现有报错。
    val hasOcr = runCatching { runBlocking { ocr.installationStatus().installed } }.getOrDefault(false)
    if (!hasOcr) return ""
    AppDebugLogStore.i(LOG_TAG, "pdf text layer blank, start ocr fallback bytes=${bytes.size}")
    val pdfFile = File.createTempFile("quizo-ocr-", ".pdf", ctx.cacheDir)
    try {
        pdfFile.outputStream().use { it.write(bytes) }
        return ParcelFileDescriptor.open(pdfFile, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
            PdfRenderer(fd).use { renderer ->
                val pageTexts = mutableListOf<String>()
                for (index in 0 until renderer.pageCount) {
                    val pageText = runCatching { recognizePage(renderer, index, ocr) }.getOrNull()
                    if (!pageText.isNullOrBlank()) pageTexts.add(pageText.trim())
                }
                AppDebugLogStore.i(
                    LOG_TAG,
                    "ocr fallback done pages=${renderer.pageCount} textPages=${pageTexts.size}"
                )
                pageTexts.joinToString("\n")
            }
        }
    } catch (t: Throwable) {
        AppDebugLogStore.e(LOG_TAG, "ocr fallback failed", t)
        return ""
    } finally {
        pdfFile.delete()
    }
}

/** 渲染 PDF 单页并 OCR；长边限宽，避免一页大扫描件占几十 MB 内存。 */
private fun recognizePage(renderer: PdfRenderer, index: Int, ocr: LocalOcrManager): String {
    renderer.openPage(index).use { page ->
        val scale = minOf(1f, OCR_PAGE_MAX_EDGE.toFloat() / maxOf(page.width, page.height))
        val width = maxOf(1, (page.width * scale).roundToInt())
        val height = maxOf(1, (page.height * scale).roundToInt())
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        try {
            page.render(
                bitmap,
                Rect(0, 0, width, height),
                null,
                PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY
            )
            return runBlocking { ocr.recognize(bitmap) }
        } finally {
            bitmap.recycle()
        }
    }
}
