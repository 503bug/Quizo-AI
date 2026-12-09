package com.quizo.ai.feature.settings.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FactCheck
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.quizo.ai.core.data.AppSettings
import com.quizo.ai.core.data.MAX_VERIFICATION_AI_MODELS
import com.quizo.ai.core.data.ModelSelection
import com.quizo.ai.core.data.availableProviders
import com.quizo.ai.feature.settings.ui.model.components.CustomModelDialog
import com.quizo.ai.feature.settings.ui.model.components.ModelPickerDialog
import com.quizo.ai.feature.settings.ui.provider.ProviderSelectDialog

/**
 * 模型交叉验证卡片（设置菜单 → 交叉验证页）。
 *
 * 开关绑定 AppSettings.verificationEnabled，经 SettingsRepository 持久化，
 * 作答链路每次通过 verificationEnabledProvider 实时读取，改完立即生效，
 * 不用重启。默认开启。
 */
@Composable
internal fun VerificationSettingsCard(
    enabled: Boolean,
    onToggleEnabled: (Boolean) -> Unit
) {
    MoreSettingCard(
        icon = Icons.Default.FactCheck,
        title = "模型交叉验证",
        subtitle = if (enabled) {
            "已开启：本地题库、文档知识库、AI 三路独立作答再投票。"
        } else {
            "已关闭：只走单路作答，不做交叉验证。"
        }
    ) {
        SwitchSettingRow(
            title = "启用模型交叉验证",
            subtitle = "开启后三路答案投票，取共识或可信度最高的答案；" +
                "关闭后只走单路作答（题库命中直接返回、否则单次模型作答），" +
                "省一次模型调用。",
            checked = enabled,
            onCheckedChange = onToggleEnabled
        )
    }
}

/**
 * AI 交叉核验模型卡片（FIX40 起已从交叉验证页搬到模型设置页
 * ModelSettingsScreen，FIX42 起位于主模型行之后、推荐模型卡之前，无提供方时
 * 同样渲染）。
 *
 * 没有题库命中、文档也无命中时（AI-only 模式），这里配置的模型与主答题模型
 * 各独立作答一次再投票；题库/文档有候选时是否调它们由题库页“API 交叉核验”
 * 开关决定（开启时也参与核验）。最多
 * [MAX_VERIFICATION_AI_MODELS] 个 AI 候选（含主答题模型），每多一个模型
 * 多一次调用。选模型复用模型设置页同一套提供方 + 模型选择对话框。
 */
@Composable
internal fun VerificationAiModelsCard(
    settings: AppSettings,
    models: List<ModelSelection>,
    onUpdateModels: (List<ModelSelection>) -> Unit,
    onToggleFavoriteModel: (String, String) -> Unit,
    onAddFavoriteModel: (String, String) -> Unit
) {
    var pickingSlot by remember { mutableStateOf<Int?>(null) }
    var pickingProviderId by remember { mutableStateOf<String?>(null) }
    var customModelTitle by remember { mutableStateOf<String?>(null) }
    val providers = settings.availableProviders()

    // 把选好的模型写进槽位：已有槽位替换，pickingSlot == models.size 时追加。
    fun applySelection(selection: ModelSelection) {
        val slot = pickingSlot ?: return
        val next = if (slot < models.size) {
            models.toMutableList().also { it[slot] = selection }
        } else {
            models + selection
        }
        onUpdateModels(next)
    }

    MoreSettingCard(
        icon = Icons.Default.AutoAwesome,
        title = "AI 交叉核验模型",
        subtitle = "无题库、无文档时必用；题库/文档命中时是否用由题库页“API 交叉核验”开关决定。" +
            "与主答题模型各独立作答一次再投票。" +
            "最多 ${MAX_VERIFICATION_AI_MODELS} 个 AI 候选（含主答题模型），每多一个模型多一次调用。"
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (providers.isEmpty()) {
                Text(
                    text = "未选择",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                models.forEachIndexed { index, selection ->
                    val providerName = providers.firstOrNull { it.id == selection.providerId }?.name
                        ?: "已删除的提供方"
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .clickable { pickingSlot = index }
                                .padding(vertical = 4.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = "模型 ${index + 1} · $providerName",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = selection.model,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        IconButton(onClick = {
                            onUpdateModels(models.filterIndexed { i, _ -> i != index })
                        }) {
                            Icon(Icons.Default.Delete, contentDescription = "删除模型 ${index + 1}")
                        }
                        Icon(
                            imageVector = Icons.Default.ChevronRight,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f),
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
            if (providers.isNotEmpty() && models.size < MAX_VERIFICATION_AI_MODELS) {
                OutlinedButton(
                    modifier = Modifier.fillMaxWidth(),
                    onClick = { pickingSlot = models.size }
                ) {
                    Icon(Icons.Default.Add, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("添加模型（${models.size}/${MAX_VERIFICATION_AI_MODELS}）")
                }
            }
        }
    }

    if (pickingSlot != null && pickingProviderId == null) {
        ProviderSelectDialog(
            providers = providers,
            includeLocalOcr = false,
            localOcrInstalled = settings.localOcr.installed,
            title = "选择交叉核验模型提供方",
            onDismiss = { pickingSlot = null },
            onPick = { pickingProviderId = it }
        )
    }
    val pickingProvider = providers.firstOrNull { it.id == pickingProviderId }
    if (pickingSlot != null && pickingProvider != null) {
        ModelPickerDialog(
            provider = pickingProvider,
            title = "选择交叉核验模型",
            onDismiss = {
                pickingSlot = null
                pickingProviderId = null
            },
            onPick = { model, isFavorite ->
                applySelection(ModelSelection(providerId = pickingProvider.id, model = model))
                if (isFavorite) onAddFavoriteModel(pickingProvider.id, model)
                pickingSlot = null
                pickingProviderId = null
            },
            onToggleFavorite = { model, _ -> onToggleFavoriteModel(pickingProvider.id, model) },
            onCustomModelRequest = { customModelTitle = it },
            trustAllHttpsCertificates = settings.trustAllHttpsCertificates
        )
    }
    customModelTitle?.let { title ->
        CustomModelDialog(
            title = title,
            onDismiss = { customModelTitle = null },
            onConfirm = { model ->
                val providerId = pickingProviderId ?: return@CustomModelDialog
                applySelection(ModelSelection(providerId = providerId, model = model))
                onAddFavoriteModel(providerId, model)
                customModelTitle = null
                pickingSlot = null
                pickingProviderId = null
            }
        )
    }
}
