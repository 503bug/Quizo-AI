package com.quizo.ai.feature.settings.presentation

import com.quizo.ai.core.data.AppSettings
import com.quizo.ai.core.data.ModelProviderConfig
import com.quizo.ai.core.debug.AppDebugLogStore
import com.quizo.ai.core.network.ProviderModelsApi
import com.quizo.ai.core.network.UnifiedLLMClient
import `fun`.kirari.llm.core.LlmEvent
import `fun`.kirari.llm.core.RemoteModelOption
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

enum class ConnectionTestStatus {
    IDLE, TESTING, SUCCESS, FAILED
}

data class ConnectionTestState(
    val status: ConnectionTestStatus = ConnectionTestStatus.IDLE,
    val latencyMs: Long = 0,
    val errorMessage: String = ""
)

/** 模型检测状态：拉取提供方 /models 列表的结果。 */
enum class ModelDetectionStatus {
    IDLE, DETECTING, SUCCESS, FAILED
}

data class ModelDetectionState(
    val status: ModelDetectionStatus = ModelDetectionStatus.IDLE,
    val modelCount: Int = 0,
    val errorMessage: String = ""
)

/** 模型测试状态：逐个模型发聊天请求验证可用性的结果。 */
enum class ModelTestStatus {
    IDLE, TESTING, SUCCESS, FAILED
}

data class ModelTestState(
    val status: ModelTestStatus = ModelTestStatus.IDLE,
    val latencyMs: Long = 0,
    val errorMessage: String = ""
)

internal class ProviderRuntimeController(
    private val scope: CoroutineScope,
    private val settings: StateFlow<AppSettings>,
    private val providerModelsApi: ProviderModelsApi,
    private val unifiedLLMClient: UnifiedLLMClient
) {
    val connectionTestManager = ConnectionTestManager()
    private val connectionTestJobs = mutableMapOf<String, Job>()

    /** 按 providerId 存的已检测模型列表（本会话内有效，供模型设置页的推荐模型使用）。 */
    private val _detectedModels = MutableStateFlow<Map<String, List<RemoteModelOption>>>(emptyMap())
    val detectedModels: StateFlow<Map<String, List<RemoteModelOption>>> = _detectedModels.asStateFlow()

    private val _detectionStates = MutableStateFlow<Map<String, ModelDetectionState>>(emptyMap())
    val detectionStates: StateFlow<Map<String, ModelDetectionState>> = _detectionStates.asStateFlow()

    private val detectionJobs = mutableMapOf<String, Job>()

    /** 按（providerId, model）存的模型测试状态（本会话内有效，不持久化）。 */
    private val _modelTestStates = MutableStateFlow<Map<Pair<String, String>, ModelTestState>>(emptyMap())
    val modelTestStates: StateFlow<Map<Pair<String, String>, ModelTestState>> = _modelTestStates.asStateFlow()

    private val modelTestJobs = mutableMapOf<Pair<String, String>, Job>()

    fun testProviderConnection(provider: ModelProviderConfig) {
        val providerId = provider.id
        connectionTestJobs[providerId]?.cancel()
        connectionTestManager.setState(providerId, ConnectionTestState(status = ConnectionTestStatus.TESTING))
        connectionTestJobs[providerId] = scope.launch {
            val trustAll = settings.value.trustAllHttpsCertificates
            val result = runCatching {
                providerModelsApi.testConnection(provider, trustAll)
            }
            if (!isActive) return@launch
            result.fold(
                onSuccess = { testResult ->
                    if (testResult.success) {
                        AppDebugLogStore.i("ProviderTest", "连通性测试通过 ${provider.id} ${testResult.latencyMs}ms")
                    } else {
                        AppDebugLogStore.e("ProviderTest", "连通性测试失败 ${provider.id}：${testResult.errorMessage}")
                    }
                },
                onFailure = { error ->
                    AppDebugLogStore.e("ProviderTest", "连通性测试异常 ${provider.id}", error)
                }
            )
            connectionTestManager.setState(
                providerId,
                result.fold(
                    onSuccess = { testResult ->
                        if (testResult.success) {
                            ConnectionTestState(
                                status = ConnectionTestStatus.SUCCESS,
                                latencyMs = testResult.latencyMs
                            )
                        } else {
                            ConnectionTestState(
                                status = ConnectionTestStatus.FAILED,
                                latencyMs = testResult.latencyMs,
                                errorMessage = testResult.errorMessage
                            )
                        }
                    },
                    onFailure = { error ->
                        ConnectionTestState(
                            status = ConnectionTestStatus.FAILED,
                            errorMessage = error.message ?: "连接测试失败"
                        )
                    }
                )
            )
        }
    }

    fun resetConnectionTest(providerId: String) {
        connectionTestJobs[providerId]?.cancel()
        connectionTestJobs.remove(providerId)
        connectionTestManager.reset(providerId)
    }

    /**
     * 逐个模型测试可用性：经 UnifiedLLMClient 向模型发一条 "hello" 聊天请求
     * （与作答链路同一客户端），收集到第一个非空白 TextDelta 即取消收集并记
     * SUCCESS，latencyMs 为发起到首字的耗时；流失败或空回复记 FAILED。
     * 任务被取消（同键发起新测试）不写状态。状态只放内存，不持久化。
     */
    fun testVerificationModel(provider: ModelProviderConfig, model: String) {
        val key = provider.id to model
        modelTestJobs[key]?.cancel()
        _modelTestStates.update {
            it + (key to ModelTestState(status = ModelTestStatus.TESTING))
        }
        modelTestJobs[key] = scope.launch {
            val trustAll = settings.value.trustAllHttpsCertificates
            // 首字超时与作答链路同一默认值（ProcessingPipeline.ResolvedModels.firstDeltaTimeoutMillis 的取法）。
            val firstDeltaTimeoutMillis = settings.value.automation.autoModeTimeoutSeconds.coerceAtLeast(1) * 1000L
            val startTime = System.currentTimeMillis()
            val firstDelta = runCatching {
                unifiedLLMClient.stream(
                    provider = provider,
                    model = model,
                    systemPrompt = "",
                    userPrompt = "hello",
                    firstDeltaTimeoutMillis = firstDeltaTimeoutMillis,
                    trustAllHttpsCertificates = trustAll
                ).firstOrNull { event ->
                    event is LlmEvent.TextDelta && event.text.isNotBlank()
                }
            }
            if (!isActive) return@launch
            val latencyMs = System.currentTimeMillis() - startTime
            val state = firstDelta.fold(
                onSuccess = { delta ->
                    if (delta != null) {
                        AppDebugLogStore.i("ModelTest", "模型测试通过 ${provider.id} $model ${latencyMs}ms")
                        ModelTestState(
                            status = ModelTestStatus.SUCCESS,
                            latencyMs = latencyMs
                        )
                    } else {
                        AppDebugLogStore.i("ModelTest", "模型测试失败 ${provider.id} $model：空回复")
                        ModelTestState(
                            status = ModelTestStatus.FAILED,
                            latencyMs = latencyMs,
                            errorMessage = "模型无回复"
                        )
                    }
                },
                onFailure = { error ->
                    AppDebugLogStore.e("ModelTest", "模型测试失败 ${provider.id} $model", error)
                    ModelTestState(
                        status = ModelTestStatus.FAILED,
                        latencyMs = latencyMs,
                        errorMessage = error.message ?: "模型测试失败"
                    )
                }
            )
            _modelTestStates.update { it + (key to state) }
        }
    }

    /**
     * 检测提供方的可用模型：拉 /models 列表并存下来，供模型设置页的推荐模型使用。
     * 未填 Key 或地址时不发请求，直接记失败，避免无意义的网络调用。
     */
    fun detectProviderModels(provider: ModelProviderConfig) {
        val providerId = provider.id
        if (provider.apiKey.isBlank() || provider.baseUrl.isBlank()) {
            AppDebugLogStore.i("ProviderTest", "检测模型跳过 $providerId：未填 API Key 或 Base URL")
            _detectionStates.update {
                it + (providerId to ModelDetectionState(
                    status = ModelDetectionStatus.FAILED,
                    errorMessage = "请先填写 API Key 与 Base URL"
                ))
            }
            return
        }
        detectionJobs[providerId]?.cancel()
        _detectionStates.update {
            it + (providerId to ModelDetectionState(status = ModelDetectionStatus.DETECTING))
        }
        detectionJobs[providerId] = scope.launch {
            val trustAll = settings.value.trustAllHttpsCertificates
            val result = runCatching {
                providerModelsApi.listModels(provider, trustAll)
            }
            if (!isActive) return@launch
            result.fold(
                onSuccess = { models ->
                    AppDebugLogStore.i("ProviderTest", "检测到 ${models.size} 个模型 $providerId")
                    _detectedModels.update { it + (providerId to models) }
                    _detectionStates.update {
                        it + (providerId to ModelDetectionState(
                            status = ModelDetectionStatus.SUCCESS,
                            modelCount = models.size
                        ))
                    }
                },
                onFailure = { error ->
                    AppDebugLogStore.e("ProviderTest", "检测模型失败 $providerId", error)
                    _detectionStates.update {
                        it + (providerId to ModelDetectionState(
                            status = ModelDetectionStatus.FAILED,
                            errorMessage = error.message ?: "检测失败"
                        ))
                    }
                }
            )
        }
    }

    fun resetModelDetection(providerId: String) {
        detectionJobs[providerId]?.cancel()
        detectionJobs.remove(providerId)
        _detectionStates.update { it - providerId }
    }
}
