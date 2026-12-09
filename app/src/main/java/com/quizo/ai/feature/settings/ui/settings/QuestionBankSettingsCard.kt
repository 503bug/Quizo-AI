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
import androidx.compose.material.icons.filled.MenuBook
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
import com.quizo.ai.core.data.questionbank.QuestionBankStats
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 本地题库卡片（设置 → 更多）。
 *
 * 开关关闭后作答链路跳过本地检索；导入默认覆盖，也可追加（按归一化题目去重）；
 * 本地检索优先级最高：命中直接返回题库答案，不调 LLM。
 * 是否交叉核验由交叉核验总开关（AppSettings.verificationEnabled）统一控制。
 */
@Composable
internal fun QuestionBankSettingsCard(
    enabled: Boolean,
    stats: QuestionBankStats,
    lastMessage: String?,
    onToggleEnabled: (Boolean) -> Unit,
    onImportExcel: (Uri, Boolean) -> Unit,
    onExportTemplate: (Uri) -> Unit,
    onExportTemplateFallback: () -> Unit,
    onExportTemplateCancelled: () -> Unit,
    onClear: () -> Unit,
    onConsumeMessage: () -> Unit
) {
    val context = LocalContext.current
    var pendingReplace by remember { mutableStateOf(true) }
    var showClearConfirm by remember { mutableStateOf(false) }

    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) onImportExcel(uri, pendingReplace)
    }
    val exportTemplateLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument(
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
        )
    ) { uri: Uri? ->
        if (uri != null) onExportTemplate(uri) else onExportTemplateCancelled()
    }

    // 导入/导出结果直接显示在卡片里（全文保留，点“知道了”才消失）：Toast 几秒就没，
    // 长报错看不全。

    val statsText = if (stats.count == 0) {
        "未导入题库。先导出模板填好，再导入 Excel。"
    } else {
        val updated = if (stats.importedAtMillis > 0L) {
            SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())
                .format(Date(stats.importedAtMillis))
        } else {
            "未知"
        }
        "共 ${stats.count} 条" +
            (if (stats.fileName.isNotBlank()) " · ${stats.fileName}" else "") +
            " · 更新于 $updated"
    }

    MoreSettingCard(
        icon = Icons.Default.MenuBook,
        title = "本地题库",
        subtitle = if (enabled) {
            "已开启：检索到题目时优先用本地答案，不调模型。"
        } else {
            "已关闭：作答直接走模型，不查本地题库。"
        }
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            SwitchSettingRow(
                title = "启用本地题库",
                subtitle = statsText,
                checked = enabled,
                onCheckedChange = onToggleEnabled
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    modifier = Modifier.weight(1f),
                    onClick = {
                        pendingReplace = true
                        runCatching {
                            importLauncher.launch(
                                arrayOf(
                                    "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                                    "application/vnd.ms-excel"
                                )
                            )
                        }.onFailure {
                            Toast.makeText(context, "打不开文件选择器，请检查系统文件应用是否可用", Toast.LENGTH_LONG).show()
                        }
                    }
                ) { Text("导入 Excel（覆盖）") }
                OutlinedButton(
                    modifier = Modifier.weight(1f),
                    onClick = {
                        pendingReplace = false
                        runCatching {
                            importLauncher.launch(
                                arrayOf(
                                    "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                                    "application/vnd.ms-excel"
                                )
                            )
                        }.onFailure {
                            Toast.makeText(context, "打不开文件选择器，请检查系统文件应用是否可用", Toast.LENGTH_LONG).show()
                        }
                    }
                ) { Text("导入 Excel（追加）") }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    modifier = Modifier.weight(1f),
                    onClick = {
                        // 系统文件选择器打不开（部分机型）时走分享兜底；取消只提示，不做任何事。
                        runCatching { exportTemplateLauncher.launch("题库模板.xlsx") }
                            .onFailure { onExportTemplateFallback() }
                    }
                ) { Text("导出导入模板") }
                OutlinedButton(
                    modifier = Modifier.weight(1f),
                    onClick = { showClearConfirm = true },
                    enabled = stats.count > 0
                ) { Text("清空题库") }
            }
            Text(
                text = "模板表头：题目、选项A、选项B、选项C、选项D、答案、解析、分类、难度。" +
                    "选择题填选项字母，填空/简答直接填答案文本。",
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

    if (showClearConfirm) {
        AlertDialog(
            onDismissRequest = { showClearConfirm = false },
            title = { Text("清空题库") },
            text = { Text("将删除本地全部 ${stats.count} 条题目，该操作不可恢复。确定清空吗？") },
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
