package com.quizo.ai.feature.settings.ui.provider

import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowForwardIos
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.outlined.NetworkCheck
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.quizo.ai.core.data.ModelProviderConfig
import com.quizo.ai.feature.settings.ui.provider.components.ProviderEditor
import `fun`.kirari.llm.core.RemoteModelOption
import com.quizo.ai.core.ui.components.SectionCard
import com.quizo.ai.feature.settings.presentation.ConnectionTestState
import com.quizo.ai.feature.settings.presentation.ConnectionTestStatus
import com.quizo.ai.feature.settings.presentation.ModelDetectionState
import com.quizo.ai.feature.settings.presentation.ModelDetectionStatus
import kotlinx.coroutines.delay

@Composable
fun GenericProviderDetailScreen(
    provider: ModelProviderConfig,
    connectionTestState: ConnectionTestState,
    detectionState: ModelDetectionState,
    detectedModels: List<RemoteModelOption> = emptyList(),
    onUpdateProvider: (ModelProviderConfig) -> Unit,
    onViewModels: () -> Unit,
    onTestConnection: (ModelProviderConfig) -> Unit,
    onDetectModels: (ModelProviderConfig) -> Unit,
    onSelectModel: (RemoteModelOption) -> Unit = {}
) {
    val context = LocalContext.current
    // 自动检测（唯一的检测触发点，覆盖“进入详情页”与“保存提供方”两种时机）：
    // 已检测列表为空且 Key/地址已填时触发一次。ProviderEditor 的每个字段提交都会
    // 经 onUpdateProvider 落库并重组本页——Key/地址首次填满的刹那条件即成立，
    // 因而不必在保存回调里再单独触发；检测开始后 status 变为 DETECTING，
    // 条件不再满足，不会重复触发（无 Key/地址时 detectProviderModels 内部守卫不发请求）。
    // 进场时机：armed 在进页约 400ms 后才置位，把“进入详情页”触发的首次网络请求
    // 推迟到滑入+淡入动画结束之后，避免检测状态/模型列表更新与动画窗口重叠造成掉帧；
    // 离页时两个 effect 随组合销毁一起取消，armed 不置位、不发多余请求。效果因状态/
    // 列表变化重启时闭包重新捕获当次重组的 provider 等参数，判断用最新快照而非陈旧值。
    val credentialsFilled = provider.apiKey.isNotBlank() && provider.baseUrl.isNotBlank()
    var autoDetectArmed by remember(provider.id) { mutableStateOf(false) }
    LaunchedEffect(provider.id) {
        delay(400L)
        autoDetectArmed = true
    }
    LaunchedEffect(
        provider.id, credentialsFilled, detectionState.status, detectedModels.size, autoDetectArmed
    ) {
        if (autoDetectArmed && credentialsFilled && detectedModels.isEmpty() &&
            detectionState.status == ModelDetectionStatus.IDLE
        ) {
            onDetectModels(provider)
        }
    }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            SectionCard(title = "提供方配置") {
                ProviderEditor(
                    provider = provider,
                    readOnly = false,
                    onChange = onUpdateProvider,
                    onImportResult = { message ->
                        Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
                    }
                )
            }
        }
        item {
            ProviderOperationsCard(
                provider = provider,
                connectionTestState = connectionTestState,
                detectionState = detectionState,
                onViewModels = onViewModels,
                onTestConnection = onTestConnection,
                onDetectModels = onDetectModels
            )
        }
        item { Spacer(modifier = Modifier.height(80.dp)) }
    }
}

@Composable
private fun ProviderOperationsCard(
    provider: ModelProviderConfig,
    connectionTestState: ConnectionTestState,
    detectionState: ModelDetectionState,
    onViewModels: () -> Unit,
    onTestConnection: (ModelProviderConfig) -> Unit,
    onDetectModels: (ModelProviderConfig) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = "操作",
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(horizontal = 4.dp)
        )

        Surface(
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(vertical = 6.dp)) {
                Surface(
                    onClick = onViewModels,
                    color = Color.Transparent,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 18.dp, vertical = 15.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Icon(
                                Icons.Outlined.Search,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                "查看可用模型",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium
                            )
                        }
                        Icon(
                            Icons.Default.ArrowForwardIos,
                            contentDescription = null,
                            modifier = Modifier.size(14.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                HorizontalDivider(
                    modifier = Modifier.padding(horizontal = 18.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
                )
                ConnectionTestRow(
                    provider = provider,
                    state = connectionTestState,
                    detectionState = detectionState,
                    onTestConnection = onTestConnection,
                    onDetectModels = onDetectModels
                )
            }
        }
    }
}

@Composable
private fun ConnectionTestRow(
    provider: ModelProviderConfig,
    state: ConnectionTestState,
    detectionState: ModelDetectionState,
    onTestConnection: (ModelProviderConfig) -> Unit,
    onDetectModels: (ModelProviderConfig) -> Unit
) {
    val isTesting = state.status == ConnectionTestStatus.TESTING
    val isSuccess = state.status == ConnectionTestStatus.SUCCESS
    val isFail = state.status == ConnectionTestStatus.FAILED
    val isDetecting = detectionState.status == ModelDetectionStatus.DETECTING
    val detectSuccess = detectionState.status == ModelDetectionStatus.SUCCESS
    val detectFail = detectionState.status == ModelDetectionStatus.FAILED

    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 9.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier.weight(1f, fill = false),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Icon(
                    Icons.Outlined.NetworkCheck,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp)
                )
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        "程序自检",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium
                    )
                    Text(
                        "校验 API Key、网关连通性，并拉取可用模型列表",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                AnimatedVisibility(visible = isSuccess || isFail, enter = fadeIn(), exit = fadeOut()) {
                    val tint = if (isSuccess) Color(0xFF10B981) else MaterialTheme.colorScheme.error
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            if (isSuccess) Icons.Default.CheckCircle else Icons.Default.ErrorOutline,
                            contentDescription = null,
                            tint = tint,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            if (isSuccess) "${state.latencyMs}ms" else "失败",
                            style = MaterialTheme.typography.labelSmall,
                            color = tint,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
                Button(
                    onClick = {
                        onTestConnection(provider)
                        onDetectModels(provider)
                    },
                    enabled = !isTesting && !isDetecting,
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    if (isTesting || isDetecting) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(14.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                    } else {
                        Text("开始检测", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
        if (detectSuccess) {
            Text(
                text = "已检测到 ${detectionState.modelCount} 个模型，模型设置里的推荐按此列表出",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 18.dp, end = 18.dp, bottom = 10.dp)
            )
        }
        if (detectFail && detectionState.errorMessage.isNotBlank()) {
            Text(
                text = "检测失败：${detectionState.errorMessage}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(start = 18.dp, end = 18.dp, bottom = 10.dp)
            )
        }
        if (isFail && state.errorMessage.isNotBlank()) {
            Text(
                text = state.errorMessage,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(start = 18.dp, end = 18.dp, bottom = 10.dp)
            )
        }
    }
}
