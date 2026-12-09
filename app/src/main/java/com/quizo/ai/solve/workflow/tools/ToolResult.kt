package com.quizo.ai.solve.workflow.tools

import com.quizo.ai.core.model.ProcessingEvent

internal data class ToolResult(
    val text: String,
    val events: List<ProcessingEvent> = emptyList(),
    val hasSideEffect: Boolean = false,
    val summary: String? = null
)
