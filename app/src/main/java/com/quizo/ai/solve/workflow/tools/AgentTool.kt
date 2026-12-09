package com.quizo.ai.solve.workflow.tools

import com.quizo.ai.core.network.ToolDef
import kotlinx.serialization.json.JsonObject

internal interface AgentTool {
    val name: String
    val definition: ToolDef

    suspend fun invoke(args: JsonObject, ctx: ToolContext): ToolResult
}
