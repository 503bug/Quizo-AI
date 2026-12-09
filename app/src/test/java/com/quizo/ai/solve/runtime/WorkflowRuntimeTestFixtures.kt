package com.quizo.ai.solve.runtime

import com.quizo.ai.core.data.AppSettings
import com.quizo.ai.core.model.ProcessingResult
import com.quizo.ai.core.model.ProcessingRoute

internal class InMemoryWorkflowHistoryRepository(
    initialSettings: AppSettings = AppSettings()
) : WorkflowHistoryRepository {
    var settings: AppSettings = initialSettings
        private set

    override suspend fun read(): AppSettings = settings

    override suspend fun update(transform: (AppSettings) -> AppSettings) {
        settings = transform(settings)
    }
}

internal fun testProcessingResult(
    id: String,
    answer: String = "",
    screenshotPaths: List<String> = emptyList()
): ProcessingResult {
    return ProcessingResult(
        id = id,
        assistantName = "assistant",
        route = ProcessingRoute.OCR_THEN_LLM,
        answer = answer,
        screenshotPaths = screenshotPaths
    )
}
