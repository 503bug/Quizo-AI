package com.quizo.ai.core.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.quizo.ai.core.data.verification.SourceAnswer
import com.quizo.ai.core.data.verification.VerificationResult
import com.quizo.ai.core.data.verification.VerificationSource
import com.quizo.ai.core.data.verification.VerificationStatus
import com.quizo.ai.core.ui.richtext.MarkdownLatexText
import kotlin.math.roundToInt

/**
 * 交叉验证卡片：悬浮窗答案页与历史详情页共用。
 *
 * 每路一行：颜色块 + 来源文字标签（不只靠颜色区分）+ 可信度百分比（标注“估算”）+ 答案；
 * 顶部一条共识横幅。颜色在深浅主题下都用深色底 + 白字标签，保证可读。
 * 非选择题直接显示各路全文（Markdown 渲染）。
 * 传入 [onSelectAnswer] 时每路答案行可点击（悬浮窗结果不一致时点选某路答案），
 * 选中的行带“已选”标记；不传时只读不可点（历史详情页）。
 */
@Composable
internal fun VerificationCard(
    verifiedAnswers: List<SourceAnswer>,
    verification: VerificationResult?,
    working: Boolean = false,
    selectedAnswer: SourceAnswer? = null,
    onSelectAnswer: ((SourceAnswer) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    if (working && verifiedAnswers.isEmpty()) {
        ResultContentCard(title = "交叉验证", modifier = modifier) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                CircularProgressIndicator(strokeWidth = 2.dp)
                Text("正在交叉验证…")
            }
        }
        return
    }
    if (verifiedAnswers.isEmpty() || verification == null) return
    ResultContentCard(title = "交叉验证", modifier = modifier) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                text = verificationBannerText(verification),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = "可信度为估算值，仅供参考，不是模型给出的真实概率。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            for (answer in verifiedAnswers) {
                val selected = selectedAnswer == answer
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(
                            if (onSelectAnswer != null) {
                                Modifier.clickable { onSelectAnswer(answer) }
                            } else {
                                Modifier
                            }
                        ),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(12.dp)
                                .clip(CircleShape)
                                .background(answer.source.chipColor)
                        )
                        Text(
                            text = answer.label,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold
                        )
                        if (selected) {
                            Text(
                                text = "已选",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        Text(
                            text = "${(answer.confidence * 100).roundToInt()}%（估算）",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (answer.note.isNotBlank()) {
                            Text(
                                text = answer.note,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    MarkdownLatexText(
                        content = answer.answerText,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
    }
}

/** 来源配色：本地题库绿、文档蓝、AI 紫（深色底，白字标签可读）。 */
private val VerificationSource.chipColor: Color
    get() = when (this) {
        VerificationSource.LOCAL_BANK -> Color(0xFF2E7D32)
        VerificationSource.DOCUMENT -> Color(0xFF1565C0)
        VerificationSource.AI -> Color(0xFF6A1B9A)
    }

private fun verificationBannerText(verification: VerificationResult): String {
    val recommended = verification.recommendedOption
        ?: verification.recommendedAnswerText.take(40).ifBlank { "见下方" }
    return when (verification.status) {
        VerificationStatus.ALL_AGREE -> "三路一致，推荐答案：$recommended"
        VerificationStatus.PARTIAL_AGREE -> "部分一致，推荐答案：$recommended"
        VerificationStatus.ALL_CONFLICT -> "三路冲突，推荐可信度最高答案：$recommended"
        VerificationStatus.NO_CHOICE -> "已交叉验证（非选择题），推荐答案见下方"
    }
}
