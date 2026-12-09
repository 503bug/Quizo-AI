package com.quizo.ai.feature.settings.ui.model

import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.quizo.ai.BuildConfig
import com.quizo.ai.core.data.AppSettings
import com.quizo.ai.core.data.MAX_VERIFICATION_AI_MODELS
import com.quizo.ai.core.data.ModelProviderConfig
import com.quizo.ai.core.data.ModelPurpose
import com.quizo.ai.core.data.ModelSelection
import com.quizo.ai.core.data.resolveModelProvider
import com.quizo.ai.feature.settings.presentation.ModelDetectionState
import com.quizo.ai.feature.settings.presentation.ModelTestState
import com.quizo.ai.feature.settings.ui.settings.VerificationAiModelsCard
import `fun`.kirari.llm.core.RemoteModelOption

@Composable
fun ModelSettingsScreen(
    settings: AppSettings,
    detectedModels: Map<String, List<RemoteModelOption>> = emptyMap(),
    /** 当前提供方的模型检测状态（viewModel.modelDetectionStates 按提供方 id 取值）。 */
    detectionState: ModelDetectionState = ModelDetectionState(),
    onPickModel: () -> Unit,
    onDetectModels: (ModelProviderConfig) -> Unit = {},
    /** 推荐模型行点选的写路径，与提供方详情页相同（updateModelSelection）。 */
    onSelectModel: (RemoteModelOption) -> Unit = {},
    /** 各（providerId, model）的模型测试状态（内存 StateFlow，不持久化），供推荐卡测试行显示；默认空。 */
    modelTestStates: Map<Pair<String, String>, ModelTestState> = emptyMap(),
    /** 触发一次模型测试（发 "hello" 聊天请求验可用性），供推荐卡测试行调用；默认空实现。 */
    onTestModel: (ModelProviderConfig, String) -> Unit = { _, _ -> },
    /** AI 交叉核验模型槽位的整体更新（写 AppSettings.verificationAiModels），供核验模型卡调用；默认空实现。 */
    onUpdateModels: (List<ModelSelection>) -> Unit = {},
    /** 交叉核验模型收藏切换（提供方 id + 模型名），供核验模型卡调用；默认空实现。 */
    onToggleFavoriteModel: (String, String) -> Unit = { _, _ -> },
    /** 新增交叉核验模型收藏（提供方 id + 模型名），供核验模型卡调用；默认空实现。 */
    onAddFavoriteModel: (String, String) -> Unit = { _, _ -> }
) {
    // 单模型制：当前提供方 = 解析层语义（selectedProviderId 匹配的可用提供方，
    // 无匹配时取第一个可用提供方）；文本与多模态共用，OCR 不在此页配置。
    val currentProvider = remember(settings) { settings.resolveModelProvider(ModelPurpose.TEXT) }
    // 推荐行「核验」按钮的 Toast 需要 context
    val context = LocalContext.current
    // 打开页面时自动检测当前提供方的模型（沿用现有 LaunchedEffect 写法，范围收敛到
    // 当前提供方；已检测列表为空才检测；没配 Key/地址的不发请求——detectProviderModels
    // 内部有空值守卫）。
    LaunchedEffect(currentProvider?.id) {
        val provider = currentProvider
        if (provider != null && detectedModels[provider.id].isNullOrEmpty()) {
            onDetectModels(provider)
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = 28.dp, bottom = 80.dp, start = 16.dp, end = 16.dp),
        verticalArrangement = Arrangement.spacedBy(24.dp)
    ) {
        // 顶层大标题区域
        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp)
            ) {
                Text(
                    text = "模型设置",
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = if (BuildConfig.HAS_MLKIT) {
                        // full：OCR 固定本地 ML Kit。
                        "主模型供文本与多模态作答共用；OCR 固定使用本地 ML Kit，交叉验证模型参与投票。"
                    } else {
                        // lite：OCR 由 API 视觉模型完成。
                        "主模型供文本与多模态作答共用；OCR 由 API 视觉模型完成，交叉验证模型参与投票。"
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // 当前提供方卡片
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(24.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                )
            ) {
                Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 20.dp)) {
                    Text(
                        text = "当前提供方",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    if (currentProvider != null) {
                        Text(
                            text = currentProvider.name,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    } else {
                        Text(
                            text = "未配置提供方",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.error
                        )
                        Text(
                            text = "请先到「提供方」页添加提供方并填写 API Key 与地址",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        // 唯一的“主模型”行：显示当前模型名，点选直接打开当前提供方的模型选择器
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(24.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                )
            ) {
                ModelRowItem(
                    provider = currentProvider,
                    onPick = onPickModel
                )
            }
        }

        // AI 交叉核验模型卡（原在交叉验证页，FIX40 起搬到本页，FIX42 起移到
        // 主模型行之后、推荐模型卡之前；不以 currentProvider 为条件，无提供方
        // 时卡片同样渲染，与核验页原行为一致）。
        item {
            VerificationAiModelsCard(
                settings = settings,
                models = settings.verificationAiModels,
                onUpdateModels = onUpdateModels,
                onToggleFavoriteModel = onToggleFavoriteModel,
                onAddFavoriteModel = onAddFavoriteModel
            )
        }

        // 推荐模型卡片：从提供方详情页搬来，只显示当前提供方的检测列表。
        // 检测状态/列表与详情页共用 ProviderRuntimeController 的检测存储（本页
        // 上方 LaunchedEffect 已负责进场自动检测）；当前提供方为空时不渲染
        // （上方已有“未配置提供方”卡片与指引）。
        if (currentProvider != null) {
            item {
                RecommendedModelsCard(
                    provider = currentProvider,
                    detectionState = detectionState,
                    detectedModels = detectedModels[currentProvider.id].orEmpty(),
                    onDetectModels = onDetectModels,
                    onSelectModel = onSelectModel,
                    modelTestStates = modelTestStates,
                    onTestModel = onTestModel,
                    onAddVerificationModel = { selection ->
                        when {
                            selection in settings.verificationAiModels ->
                                Toast.makeText(
                                    context,
                                    "已在交叉核验模型中",
                                    Toast.LENGTH_SHORT
                                ).show()
                            settings.verificationAiModels.size >= MAX_VERIFICATION_AI_MODELS ->
                                Toast.makeText(
                                    context,
                                    "核验模型已满（最多 5 个）",
                                    Toast.LENGTH_SHORT
                                ).show()
                            else -> {
                                onUpdateModels(settings.verificationAiModels + selection)
                                Toast.makeText(
                                    context,
                                    "已加入交叉核验模型：${selection.model}",
                                    Toast.LENGTH_SHORT
                                ).show()
                            }
                        }
                    }
                )
            }
        }
    }
}

@Composable
private fun ModelRowItem(
    provider: ModelProviderConfig?,
    onPick: () -> Unit
) {
    val model = provider?.chatModel.orEmpty()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = provider != null, onClick = onPick)
            .padding(horizontal = 16.dp, vertical = 20.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // 左侧：固定标签
        Text(
            text = "主模型",
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface
        )

        // 右侧：当前模型名（未配置时占位）
        Text(
            text = model.ifBlank { "未选择" },
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Medium,
            color = if (model.isNotBlank()) MaterialTheme.colorScheme.onSurfaceVariant
                    else MaterialTheme.colorScheme.error,
            textAlign = TextAlign.End
        )

        Spacer(modifier = Modifier.width(12.dp))

        Icon(
            imageVector = Icons.Filled.ChevronRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f),
            modifier = Modifier.size(20.dp)
        )
    }
}
