package com.quizo.ai.feature.settings.ui.settings

import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.quizo.ai.core.data.document.DocumentEntry
import com.quizo.ai.core.data.document.DocumentStats
import com.quizo.ai.core.data.questionbank.QuestionBankStats

/**
 * 本地题库独立设置页（设置菜单 → 本地题库）。
 *
 * 与「更多」里的题库卡片是同一份卡片、同一份数据：在这里导入/清空，在「更多」里
 * 看到的是同一状态。开关关闭后作答链路跳过本地检索；导入默认覆盖，也可追加
 * （按归一化题目去重）；本地检索优先级最高，命中直接返回题库答案，不调 LLM。
 */
@Composable
fun QuestionBankSettingsScreen(
    enabled: Boolean,
    stats: QuestionBankStats,
    lastMessage: String?,
    onToggleEnabled: (Boolean) -> Unit,
    onImportExcel: (Uri, Boolean) -> Unit,
    onExportTemplate: (Uri) -> Unit,
    onExportTemplateFallback: () -> Unit,
    onExportTemplateCancelled: () -> Unit,
    onClear: () -> Unit,
    onConsumeMessage: () -> Unit,
    documents: List<DocumentEntry>,
    documentStats: DocumentStats,
    documentMessage: String?,
    onImportDocument: (Uri) -> Unit,
    onDeleteDocument: (String) -> Unit,
    onClearDocuments: () -> Unit,
    onConsumeDocumentMessage: () -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            QuestionBankSettingsCard(
                enabled = enabled,
                stats = stats,
                lastMessage = lastMessage,
                onToggleEnabled = onToggleEnabled,
                onImportExcel = onImportExcel,
                onExportTemplate = onExportTemplate,
                onExportTemplateFallback = onExportTemplateFallback,
                onExportTemplateCancelled = onExportTemplateCancelled,
                onClear = onClear,
                onConsumeMessage = onConsumeMessage
            )
        }
        item {
            DocumentKnowledgeCard(
                documents = documents,
                stats = documentStats,
                lastMessage = documentMessage,
                onImportDocument = onImportDocument,
                onDeleteDocument = onDeleteDocument,
                onClear = onClearDocuments,
                onConsumeMessage = onConsumeDocumentMessage
            )
        }
        item { Spacer(modifier = Modifier.height(80.dp)) }
    }
}
