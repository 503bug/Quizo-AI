package com.quizo.ai.app

import android.content.Context
import android.provider.Settings
import com.quizo.ai.core.data.SettingsRepository
import com.quizo.ai.core.data.SettingsStore
import com.quizo.ai.core.data.document.DocumentRepository
import com.quizo.ai.core.data.questionbank.QuestionBankRepository
import com.quizo.ai.platform.capture.ocr.LocalOcrManager
import com.quizo.ai.core.llm.NetworkClientProvider
import com.quizo.ai.core.network.ProviderModelsApi
import com.quizo.ai.core.network.QuizoLlmLogger
import com.quizo.ai.core.network.UnifiedLLMClient
import com.quizo.ai.core.network.update.AppUpdateApi
import com.quizo.ai.solve.runtime.WorkflowContainer
import java.security.MessageDigest

internal class AppContainer(appContext: Context) {
    val networkClientProvider = NetworkClientProvider(QuizoLlmLogger)
    val settingsStore = SettingsStore(appContext)
    val providerModelsApi = ProviderModelsApi(
        clientProvider = networkClientProvider
    )
    val unifiedLLMClient = UnifiedLLMClient(
        clientProvider = networkClientProvider,
        safetyIdentifier = stableSafetyIdentifier(appContext)
    )
    val localOcrManager = LocalOcrManager(appContext)
    val settingsRepository = SettingsRepository(settingsStore)
    val appUpdateApi = AppUpdateApi(networkClientProvider)
    val questionBankRepository = QuestionBankRepository(appContext)
    /** 文档知识库：用户上传的手册、规范等文档，切段后存本地，答题时按关键词召回。 */
    val documentRepository = DocumentRepository(appContext)
    val workflow = WorkflowContainer(
        appContext = appContext,
        settingsRepository = settingsRepository,
        unifiedLLMClient = unifiedLLMClient,
        localOcrManager = localOcrManager,
        questionBankRepository = questionBankRepository,
        documentRepository = documentRepository
    )
}

/**
 * kado.so 商业 Key 要求 chat/completions 请求带稳定的非个人信息 `safety_identifier`。
 * 取 ANDROID_ID 的 SHA-256：64 位小写十六进制（≤128 字符），同一设备同一签名下跨会话稳定，
 * 不含个人信息原文。取不到或异常时静默降级返回 null，不抛异常、不记原文。
 */
private fun stableSafetyIdentifier(context: Context): String? = runCatching {
    val androidId = Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID)
        ?.takeIf { it.isNotBlank() } ?: return@runCatching null
    MessageDigest.getInstance("SHA-256")
        .digest(androidId.toByteArray(Charsets.UTF_8))
        // Byte 先 & 0xFF 再格式化：Java Formatter 对负 byte 会符号扩展，
        // 直接 "%02x".format(byte) 会产出超过两位的十六进制，破坏 64 位定长。
        .joinToString("") { "%02x".format(it.toInt() and 0xFF) }
}.getOrNull()
