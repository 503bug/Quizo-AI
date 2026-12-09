package com.quizo.ai.feature.settings.ui.settings

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Description
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.quizo.ai.core.data.document.DocumentEntry
import com.quizo.ai.core.data.document.DocumentStats
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 上传支持的文档类型（系统文件选择器过滤用）。 */
private val DOCUMENT_MIME_TYPES = arrayOf(
    "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
    "application/msword",
    "application/pdf",
    "text/plain",
    "text/csv",
    "text/markdown"
)

/**
 * 文档知识库卡片（设置 → 本地题库页）。
 *
 * 上传操作手册、规范制度等文档（docx、doc、pdf、txt、md、csv），正文切段存本地；
 * 答题时按关键词召回相关段落，随提示词一起发给模型参考。未上传文档时不生效；
 * 同名文件再次上传会覆盖旧的。本地题库仍优先：题库命中直接返回，不调模型。
 */
@Composable
internal fun DocumentKnowledgeCard(
    documents: List<DocumentEntry>,
    stats: DocumentStats,
    lastMessage: String?,
    onImportDocument: (Uri) -> Unit,
    onDeleteDocument: (String) -> Unit,
    onClear: () -> Unit,
    onConsumeMessage: () -> Unit
) {
    val context = LocalContext.current
    var pendingDelete by remember { mutableStateOf<DocumentEntry?>(null) }
    var showClearConfirm by remember { mutableStateOf(false) }

    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) onImportDocument(uri)
    }

    val statsText = if (stats.documentCount == 0) {
        "未上传文档。支持 docx、doc、pdf、txt、md、csv；可添加多个文档，文档大小不限。"
    } else {
        "共 ${stats.documentCount} 份文档 · ${stats.totalChars} 字 · ${stats.totalChunks} 段（可继续添加多个文档）"
    }

    MoreSettingCard(
        icon = Icons.Default.Description,
        title = "文档知识库",
        subtitle = "答题时按关键词找出相关内容发给模型参考；未上传文档时不生效。"
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                text = statsText,
                style = androidx.compose.material3.MaterialTheme.typography.bodySmall,
                color = androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    modifier = Modifier.weight(1f),
                    onClick = {
                        runCatching { importLauncher.launch(DOCUMENT_MIME_TYPES) }
                            .onFailure {
                                Toast.makeText(
                                    context,
                                    "打不开文件选择器，请检查系统文件应用是否可用",
                                    Toast.LENGTH_LONG
                                ).show()
                            }
                    }
                ) { Text("上传文档") }
                OutlinedButton(
                    modifier = Modifier.weight(1f),
                    onClick = { showClearConfirm = true },
                    enabled = stats.documentCount > 0
                ) { Text("清空文档库") }
            }
            for (document in documents) {
                val added = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())
                    .format(Date(document.addedAtMillis))
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = androidx.compose.material3.MaterialTheme.colorScheme.surfaceContainerLow
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = document.fileName,
                                style = androidx.compose.material3.MaterialTheme.typography.bodyMedium
                            )
                            Text(
                                text = "${document.charCount} 字 · ${document.chunkCount} 段 · $added",
                                style = androidx.compose.material3.MaterialTheme.typography.bodySmall,
                                color = androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        TextButton(onClick = { pendingDelete = document }) { Text("删除") }
                    }
                }
            }
            Text(
                text = "上传后答题时自动引用：模型先看文档里相关的内容再作答。" +
                    "可添加多个文档，不同名文档共存；同名文件再次上传会覆盖旧的；" +
                    "文档大小不限，大文档导入可能较慢，请耐心等待；扫描版 PDF（图片型）" +
                    "会逐页调本地 OCR 识别，导入耗时更久（lite 版无本地 OCR，仍读不到文字）。",
                style = androidx.compose.material3.MaterialTheme.typography.bodySmall,
                color = androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (lastMessage != null) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = androidx.compose.material3.MaterialTheme.colorScheme.surfaceContainerLow
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            lastMessage,
                            modifier = Modifier.weight(1f),
                            style = androidx.compose.material3.MaterialTheme.typography.bodySmall
                        )
                        TextButton(onClick = onConsumeMessage) { Text("知道了") }
                    }
                }
            }
        }
    }

    pendingDelete?.let { document ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("删除文档") },
            text = { Text("将删除「${document.fileName}」，该操作不可恢复。确定删除吗？") },
            confirmButton = {
                TextButton(onClick = {
                    pendingDelete = null
                    onDeleteDocument(document.id)
                }) { Text("删除") }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) { Text("取消") }
            }
        )
    }

    if (showClearConfirm) {
        AlertDialog(
            onDismissRequest = { showClearConfirm = false },
            title = { Text("清空文档库") },
            text = { Text("将删除本地全部 ${stats.documentCount} 份文档，该操作不可恢复。确定清空吗？") },
            confirmButton = {
                TextButton(onClick = {
                    showClearConfirm = false
                    onClear()
                }) { Text("清空") }
            },
            dismissButton = {
                TextButton(onClick = { showClearConfirm = false }) { Text("取消") }
            }
        )
    }
}
