package com.quizo.ai.feature.settings.presentation

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.quizo.ai.core.data.document.DocumentEntry
import com.quizo.ai.core.data.document.DocumentExtractException
import com.quizo.ai.core.data.document.DocumentRepository
import com.quizo.ai.core.data.document.DocumentStats
import com.quizo.ai.core.data.document.extractDocumentText
import com.quizo.ai.core.debug.AppDebugLogStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 文档知识库设置控制器：SAF 上传 / 删除 / 清空 / 统计。
 *
 * 上传后读出正文（docx、doc、pdf、txt、md、csv），切段存本地；
 * 答题时按关键词召回相关段落，随提示词一起发给模型。
 * 没上传文档时不生效；同名文件再次上传会覆盖旧的。
 */
internal class DocumentKnowledgeController(
    private val scope: CoroutineScope,
    private val appContext: Context,
    private val repository: DocumentRepository
) {
    private val _documents = MutableStateFlow<List<DocumentEntry>>(emptyList())
    val documents: StateFlow<List<DocumentEntry>> = _documents.asStateFlow()

    private val _stats = MutableStateFlow(DocumentStats())
    val stats: StateFlow<DocumentStats> = _stats.asStateFlow()

    private val _lastMessage = MutableStateFlow<String?>(null)
    val lastMessage: StateFlow<String?> = _lastMessage.asStateFlow()

    init {
        refresh()
    }

    fun refresh() {
        scope.launch {
            val data = repository.load()
            _documents.value = data.documents
            _stats.value = DocumentStats(
                documentCount = data.documents.size,
                totalChars = data.documents.sumOf { it.charCount },
                totalChunks = data.chunks.size
            )
        }
    }

    fun consumeMessage() {
        _lastMessage.value = null
    }

    /** 从 SAF 选中的文档上传到知识库。 */
    fun importDocument(uri: Uri) {
        scope.launch {
            runCatching {
                val fileName = displayNameOf(uri)
                val format = fileName.substringAfterLast('.', "").lowercase()
                val text = withContext(Dispatchers.IO) {
                    appContext.contentResolver.openInputStream(uri)?.use { input ->
                        extractDocumentText(input, fileName, appContext)
                    } ?: throw DocumentExtractException("打不开这个文件")
                }
                repository.addDocument(fileName, format, text)
            }.onSuccess { entry ->
                refresh()
                AppDebugLogStore.i(
                    "DocumentKnowledge",
                    "已上传 ${entry.fileName}（${entry.charCount} 字，${entry.chunkCount} 段）"
                )
                _lastMessage.value = "已上传 ${entry.fileName}（${entry.charCount} 字，${entry.chunkCount} 段）"
            }.onFailure { error ->
                AppDebugLogStore.e("DocumentKnowledge", "上传失败", error)
                _lastMessage.value = "上传失败（${error::class.simpleName}）：${error.message ?: "未知错误"}"
            }
        }
    }

    fun deleteDocument(id: String) {
        scope.launch {
            repository.deleteDocument(id)
            refresh()
            _lastMessage.value = "已删除文档"
        }
    }

    fun clear() {
        scope.launch {
            repository.clear()
            refresh()
            _lastMessage.value = "文档知识库已清空"
        }
    }

    private fun displayNameOf(uri: Uri): String {
        return runCatching {
            appContext.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (index >= 0 && cursor.moveToFirst()) cursor.getString(index) else null
            }
        }.getOrNull() ?: uri.lastPathSegment?.substringAfterLast('/') ?: "document"
    }
}
