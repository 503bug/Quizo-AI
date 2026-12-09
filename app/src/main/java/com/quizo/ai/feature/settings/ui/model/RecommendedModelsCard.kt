package com.quizo.ai.feature.settings.ui.model

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.quizo.ai.core.data.ModelProviderConfig
import com.quizo.ai.core.data.ModelSelection
import com.quizo.ai.core.ui.components.SectionCard
import com.quizo.ai.feature.settings.presentation.ModelDetectionState
import com.quizo.ai.feature.settings.presentation.ModelDetectionStatus
import com.quizo.ai.feature.settings.presentation.ModelTestState
import com.quizo.ai.feature.settings.presentation.ModelTestStatus
import `fun`.kirari.llm.core.RemoteModelOption
import java.math.BigDecimal
import java.math.RoundingMode

/**
 * 推荐模型区：按检测状态出——检测中 / 失败（文案 + 重试）/ 成功列表 / 空
 * （“未检测到模型”）。列表每行显示 displayName（与 id 不同时同时显示 id）、
 * 用途标签（多模态/适合OCR，接口返回 capabilities.vision 时；未知不显示，也
 * 不按模型名推断视觉能力）与价格（美元/百万 Token，接口返回 pricing 或合并
 * crowllm 价格后）；下架模型（unavailable）只在渲染层过滤，不进本列表。
 * 列表行可点选：点选经 onSelectModel 走模型设置页选择弹窗的同一写路径
 * （AppViewModel.updateModelSelection → 单模型制当前模型），并弹 Toast 确认；
 * 无确认弹窗、不跳转页面、不触发检测/连通性测试、不动收藏。每行下方另有测试
 * 行：测试状态文案（未测/测试中…/可用 · N ms/失败原因）加「测试」按钮，经
 * onTestModel 向该模型发 "hello" 验可用性（TESTING 时按钮禁用）；测试行另有
 * 「核验」按钮，点后经 onAddVerificationModel 把该行模型追加为核验模型
 * （去重/上限/Toast 由调用方处理）；列表之上另有「全部测试」按钮，对每个
 * 可见行逐个触发。
 */
@Composable
internal fun RecommendedModelsCard(
    provider: ModelProviderConfig,
    detectionState: ModelDetectionState,
    detectedModels: List<RemoteModelOption>,
    onDetectModels: (ModelProviderConfig) -> Unit,
    onSelectModel: (RemoteModelOption) -> Unit = {},
    /** 各（providerId, model）的模型测试状态（内存 StateFlow，不持久化）；默认空。 */
    modelTestStates: Map<Pair<String, String>, ModelTestState> = emptyMap(),
    /** 触发一次模型测试（发 "hello" 聊天请求验可用性）；默认空实现。 */
    onTestModel: (ModelProviderConfig, String) -> Unit = { _, _ -> },
    /** 推荐行「核验」按钮回调：把该行模型追加为交叉核验模型；去重/上限/Toast 由调用方处理。 */
    onAddVerificationModel: (ModelSelection) -> Unit = {}
) {
    val context = LocalContext.current
    SectionCard(title = "推荐模型") {
        val credentialsFilled = provider.apiKey.isNotBlank() && provider.baseUrl.isNotBlank()
        // 下架模型只在渲染层过滤：检测存储（ProviderRuntimeController）保留全量，
        // 检测计数/Toast 不受影响
        val visibleModels = detectedModels.filterNot { it.unavailable }
        if (!credentialsFilled) {
            Text(
                text = "填写 API Key 与 Base URL 后自动检测推荐模型",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            return@SectionCard
        }
        when {
            // 检测中（含进入页面后触发前的瞬间）
            detectionState.status == ModelDetectionStatus.DETECTING ||
                (detectionState.status == ModelDetectionStatus.IDLE && detectedModels.isEmpty()) -> {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                    Text(
                        text = "检测中…",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            // 失败：文案 + 重试按钮
            detectionState.status == ModelDetectionStatus.FAILED -> {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "检测失败：${detectionState.errorMessage.ifBlank { "未知错误" }}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                    TextButton(onClick = { onDetectModels(provider) }) {
                        Text("重试")
                    }
                }
            }
            // 成功且有列表（行可点选，点选即设为当前模型）
            visibleModels.isNotEmpty() -> {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    // 全部测试：对每个可见行逐个触发（进入本分支即 Key/地址已填）
                    TextButton(
                        onClick = {
                            visibleModels.forEach { model -> onTestModel(provider, model.id) }
                        },
                        modifier = Modifier.align(Alignment.End)
                    ) {
                        Text("全部测试")
                    }
                    visibleModels.forEach { model ->
                        Surface(
                            onClick = {
                                onSelectModel(model)
                                Toast.makeText(
                                    context,
                                    "已设为当前模型：${model.displayName}",
                                    Toast.LENGTH_SHORT
                                ).show()
                            },
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow
                        ) {
                            Column(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Text(
                                    text = model.displayName,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium
                                )
                                if (model.displayName != model.id) {
                                    Text(
                                        text = model.id,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                // 用途标签（按用途表述，不按模型名推断视觉能力）：
                                // 支持图片输入为多模态，否则适合 OCR；未知则不显示
                                val categoryLabel = when (model.supportsVision) {
                                    true -> "多模态"
                                    false -> "适合OCR"
                                    null -> null
                                }
                                if (categoryLabel != null) {
                                    Text(
                                        text = categoryLabel,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                // 价格行：输入/输出任一有值时显示，单位为美元/百万 Token。
                                // 两路均为 0.0 → 整行"免费"；仅一路为 0.0 → 该路"免费"；
                                // 任一路为 null → 该段不显示（现状保持）。格式用 BigDecimal
                                // 定 6 位小数四舍五入、去尾零、plain 输出，避免
                                // Double.toString 对小值出科学计数法；现成的 credits 紧凑
                                // 格式 helper 是 ModelPickerDialog 的私有函数、不可复用，
                                // 不引入新依赖
                                val promptPrice = model.promptPricePerToken
                                val completionPrice = model.completionPricePerToken
                                if (promptPrice != null || completionPrice != null) {
                                    val priceText = if (promptPrice == 0.0 && completionPrice == 0.0) {
                                        "免费"
                                    } else {
                                        listOfNotNull(
                                            promptPrice?.let { "输入 ${formatUsdPricePerMillionTokens(it)}" },
                                            completionPrice?.let { "输出 ${formatUsdPricePerMillionTokens(it)}" }
                                        ).joinToString(" / ")
                                    }
                                    Text(
                                        text = "价格（美元/百万 Token）：$priceText",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                // 测试行：状态文案 + 测试按钮。按钮消费点击，不触发
                                // 外层 Surface 的设为当前模型（点行设模型语义不变）
                                val testState = modelTestStates[provider.id to model.id]
                                val testStatusText = when {
                                    testState == null || testState.status == ModelTestStatus.IDLE -> "未测"
                                    testState.status == ModelTestStatus.TESTING -> "测试中…"
                                    testState.status == ModelTestStatus.SUCCESS -> "可用 · ${testState.latencyMs} ms"
                                    else -> "失败：${testState.errorMessage.ifBlank { "未知原因" }}"
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = testStatusText,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.weight(1f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    TextButton(
                                        onClick = { onTestModel(provider, model.id) },
                                        enabled = testState?.status != ModelTestStatus.TESTING
                                    ) {
                                        Text("测试")
                                    }
                                    // 「核验」按钮：恒可用，经 onAddVerificationModel
                                    // 把该行模型追加为交叉核验模型（去重/上限/Toast
                                    // 由调用方处理）；点击被本按钮消费，不触发外层
                                    // Surface 的点行设模型（与「测试」同机制）
                                    TextButton(
                                        onClick = { onAddVerificationModel(ModelSelection(providerId = provider.id, model = model.id)) }
                                    ) {
                                        Text("核验")
                                    }
                                }
                            }
                        }
                    }
                }
                Text(
                    text = "以上为检测到的可用模型，点任意一行即设为当前模型，点「核验」加入交叉核验模型。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp)
                )
            }
            // 成功但列表为空
            else -> {
                Text(
                    text = "未检测到模型；当前使用的模型请到「模型设置」页选择或自定义",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

/**
 * 美元/百万 Token 价格文本（仅推荐卡使用）：输入为美元/Token 价格，先 ×1_000_000，
 * 再 BigDecimal 定 6 位小数四舍五入、去尾零、plain 输出（如 0.12、0.44、0.0012；
 * 整数不带小数点）；0.0 → "免费"。
 */
private fun formatUsdPricePerMillionTokens(pricePerToken: Double): String {
    if (pricePerToken == 0.0) return "免费"
    val perMillion = BigDecimal.valueOf(pricePerToken)
        .multiply(BigDecimal(1_000_000L))
        .setScale(6, RoundingMode.HALF_UP)
        .stripTrailingZeros()
    return "$${perMillion.toPlainString()}"
}
