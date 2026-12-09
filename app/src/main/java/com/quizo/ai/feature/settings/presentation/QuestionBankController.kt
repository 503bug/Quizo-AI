package com.quizo.ai.feature.settings.presentation

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.core.content.FileProvider
import java.io.File
import java.io.FileOutputStream
import com.quizo.ai.core.data.questionbank.QuestionBankExcelException
import com.quizo.ai.core.data.questionbank.QuestionBankRepository
import com.quizo.ai.core.data.questionbank.QuestionBankStats
import com.quizo.ai.core.data.questionbank.parseQuestionBankExcel
import com.quizo.ai.core.data.questionbank.writeQuestionBankTemplate
import com.quizo.ai.core.debug.AppDebugLogStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 导入结果（设置页 Toast/提示用）。 */
data class QuestionBankImportResult(
    val importedCount: Int,
    val errorRows: List<Int>,
    val fileName: String,
    val replaced: Boolean
)

/**
 * 本地题库设置控制器：SAF 导入/导出、清空、统计。
 *
 * 导入默认覆盖（[replace] = true），追加时按归一化题目去重。
 * 统计在每次操作后刷新，设置页直接订阅 [stats]。
 */
internal class QuestionBankController(
    private val scope: CoroutineScope,
    private val appContext: Context,
    private val repository: QuestionBankRepository
) {
    private val _stats = MutableStateFlow(QuestionBankStats())
    val stats: StateFlow<QuestionBankStats> = _stats.asStateFlow()

    private val _lastMessage = MutableStateFlow<String?>(null)
    val lastMessage: StateFlow<String?> = _lastMessage.asStateFlow()

    init {
        refresh()
    }

    fun refresh() {
        scope.launch {
            _stats.value = repository.stats()
        }
    }

    fun consumeMessage() {
        _lastMessage.value = null
    }

    /** 从 SAF 选中的 Excel 导入题库。 */
    fun importExcel(uri: Uri, replace: Boolean, onDone: (QuestionBankImportResult?) -> Unit = {}) {
        scope.launch {
            val result = runCatching {
                val fileName = displayNameOf(uri)
                val parsed = withContext(Dispatchers.IO) {
                    appContext.contentResolver.openInputStream(uri)?.use { input ->
                        parseQuestionBankExcel(input, fileName)
                    } ?: throw QuestionBankExcelException("打不开这个文件")
                }
                val count = if (replace) {
                    repository.replace(parsed.entries, fileName)
                } else {
                    repository.append(parsed.entries, fileName)
                }
                QuestionBankImportResult(
                    importedCount = count,
                    errorRows = parsed.errorRows,
                    fileName = fileName,
                    replaced = replace
                )
            }.onFailure { error ->
                AppDebugLogStore.e("QuestionBank", "导入失败", error)
                _lastMessage.value = "导入失败（${error::class.simpleName}）：${error.message ?: "未知错误"}"
            }.getOrNull()
            if (result != null) {
                _stats.value = repository.stats()
                AppDebugLogStore.i(
                    "QuestionBank",
                    "已导入 ${result.importedCount} 条（${result.fileName}），失败 ${result.errorRows.size} 行"
                )
                val errorNote = if (result.errorRows.isNotEmpty()) {
                    "，${result.errorRows.size} 行解析失败（行号：${result.errorRows.joinToString("、")}）"
                } else ""
                _lastMessage.value = "已导入 ${result.importedCount} 条题库${errorNote}"
            }
            onDone(result)
        }
    }

    /** 把模板 xlsx 写到 SAF 选中的位置。 */
    fun exportTemplate(uri: Uri) {
        scope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    appContext.contentResolver.openOutputStream(uri)?.use { output ->
                        writeQuestionBankTemplate(output)
                    } ?: throw QuestionBankExcelException("打不开这个保存位置")
                }
                _lastMessage.value = "模板已导出"
                AppDebugLogStore.i("QuestionBank", "模板已导出")
            }.onFailure { error ->
                AppDebugLogStore.e("QuestionBank", "导出模板失败", error)
                _lastMessage.value = "导出模板失败（${error::class.simpleName}）：${error.message ?: "未知错误"}"
            }
        }
    }

    /** 系统文件选择器打不开时的兜底：模板写进缓存目录，返回 FileProvider 分享链接。 */
    fun exportTemplateToCache(): Uri? {
        return runCatching {
            val dir = File(appContext.cacheDir, "shared_images").apply { mkdirs() }
            val file = File(dir, "题库模板.xlsx")
            FileOutputStream(file).use { output ->
                writeQuestionBankTemplate(output)
            }
            FileProvider.getUriForFile(
                appContext,
                "${appContext.packageName}.fileprovider",
                file
            )
        }.onFailure { error ->
            AppDebugLogStore.e("QuestionBank", "导出模板（分享兜底）失败", error)
            _lastMessage.value = "导出模板失败（${error::class.simpleName}）：${error.message ?: "未知错误"}"
        }.getOrNull()
    }

    /** 用户在系统保存框里点了取消：只提示，不做任何事。 */
    fun noteExportTemplateCancelled() {
        _lastMessage.value = "未选择保存位置，模板未导出"
    }

    fun clear() {
        scope.launch {
            repository.clear()
            _stats.value = repository.stats()
            _lastMessage.value = "题库已清空"
        }
    }

    private fun displayNameOf(uri: Uri): String {
        return runCatching {
            appContext.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (index >= 0 && cursor.moveToFirst()) cursor.getString(index) else null
            }
        }.getOrNull() ?: uri.lastPathSegment?.substringAfterLast('/') ?: "question_bank.xlsx"
    }
}
