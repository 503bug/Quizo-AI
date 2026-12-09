package com.quizo.ai.feature.overlay.ui

import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.quizo.ai.core.model.ProcessingRoute
import com.quizo.ai.core.model.shortLabel
import kotlinx.coroutines.delay

@Composable
internal fun ModeModelRow(
    route: ProcessingRoute,
    ocrModel: String,
    llmModel: String,
    llmProviderName: String?
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(24.dp),
        contentAlignment = Alignment.Center
    ) {
        androidx.compose.animation.AnimatedContent(
            targetState = route,
            transitionSpec = { verticalTextTransform() },
            label = "modeModelRow"
        ) { currentRoute ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                // 路线只展示：悬浮窗内不再提供路线切换入口。
                Text(
                    text = currentRoute.shortLabel,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1
                )
                if (currentRoute == ProcessingRoute.OCR_THEN_LLM) {
                    ModelConfigCarousel(
                        items = listOf(
                            // OCR 固定本地 ML Kit：仅展示，不提供点选入口。
                            ModelConfigItem(
                                label = "OCR",
                                model = ocrModel,
                                providerName = null
                            ),
                            // 模型只在「模型设置」页设置：悬浮窗里仅展示，不提供点选入口。
                            ModelConfigItem(
                                label = "LLM",
                                model = llmModel,
                                providerName = llmProviderName
                            )
                        )
                    )
                } else {
                    ModelConfigCarousel(
                        items = listOf(
                            ModelConfigItem(
                                label = "LLM",
                                model = llmModel,
                                providerName = llmProviderName
                            )
                        )
                    )
                }
            }
        }
    }
}

@Composable
private fun ModelConfigCarousel(
    items: List<ModelConfigItem>
) {
    var index by remember(items) { mutableStateOf(0) }
    LaunchedEffect(items) {
        if (items.size <= 1) return@LaunchedEffect
        while (true) {
            delay(3_000)
            index = (index + 1) % items.size
        }
    }
    Box(
        modifier = Modifier
            .width(220.dp)
            .height(20.dp),
        contentAlignment = Alignment.CenterStart
    ) {
        androidx.compose.animation.AnimatedContent(
            targetState = items[index % items.size],
            transitionSpec = { verticalTextTransform() },
            label = "modelConfigCarousel"
        ) { item ->
            Box(
                modifier = Modifier.fillMaxWidth(),
                contentAlignment = Alignment.CenterEnd
            ) {
                ModelConfigText(
                    label = item.label,
                    model = item.model,
                    providerName = item.providerName
                )
            }
        }
    }
}

private data class ModelConfigItem(
    val label: String,
    val model: String,
    val providerName: String?
)

@Composable
private fun ModelConfigText(
    label: String,
    model: String,
    providerName: String?
) {
    val text = buildString {
        append(label)
        append("：")
        append(model.ifBlank { "未配置模型" })
        providerName?.takeIf { it.isNotBlank() }?.let {
            append("（")
            append(it)
            append("）")
        }
    }
    Text(
        text = text,
        modifier = Modifier
            .fillMaxWidth(),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
        textAlign = TextAlign.End,
        overflow = TextOverflow.Ellipsis,
        lineHeight = 20.sp
    )
}

private fun verticalTextTransform() = (
    androidx.compose.animation.slideInVertically(
        animationSpec = androidx.compose.animation.core.tween(
            durationMillis = 240,
            easing = androidx.compose.animation.core.FastOutSlowInEasing
        )
    ) { it / 2 } + androidx.compose.animation.fadeIn(
        animationSpec = androidx.compose.animation.core.tween(180)
    )
).togetherWith(
    androidx.compose.animation.slideOutVertically(
        animationSpec = androidx.compose.animation.core.tween(
            durationMillis = 240,
            easing = androidx.compose.animation.core.FastOutSlowInEasing
        )
    ) { -it / 2 } + androidx.compose.animation.fadeOut(
        animationSpec = androidx.compose.animation.core.tween(180)
    )
)
