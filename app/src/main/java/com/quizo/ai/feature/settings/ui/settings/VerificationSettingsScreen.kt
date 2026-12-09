package com.quizo.ai.feature.settings.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.quizo.ai.core.data.AppSettings

/**
 * 交叉验证独立设置页（设置菜单 → 交叉验证，位于模型设置与本地题库之间）。
 *
 * 原来放在本地题库页的模型交叉验证开关原样搬到这里；AI 交叉核验模型卡已移到
 * 模型设置页（ModelSettingsScreen 的 LazyColumn 末尾，FIX40）。开关经
 * SettingsRepository 持久化，作答链路每次实时读取，改完立即生效，不用重启。
 * 模型测试已移到模型设置页推荐模型列表（RecommendedModelsCard）的逐行测试行。
 */
@Composable
fun VerificationSettingsScreen(
    verificationEnabled: Boolean,
    onToggleVerificationEnabled: (Boolean) -> Unit,
    settings: AppSettings
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            VerificationSettingsCard(
                enabled = verificationEnabled,
                onToggleEnabled = onToggleVerificationEnabled
            )
        }
        item { Spacer(modifier = Modifier.height(80.dp)) }
    }
}
