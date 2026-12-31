package com.quizo.ai.core.network

internal typealias ToolParam = com.quizo.ai.core.llm.ToolParam
internal typealias ToolDef = com.quizo.ai.core.llm.ToolDef

internal object ToolRegistry {
    val AUTOMATION_TOOLS: List<ToolDef> = com.quizo.ai.core.llm.ToolRegistry.AUTOMATION_TOOLS
}
