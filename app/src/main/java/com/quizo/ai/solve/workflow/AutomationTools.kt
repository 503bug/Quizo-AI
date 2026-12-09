package com.quizo.ai.solve.workflow

import com.quizo.ai.solve.workflow.tools.AgentTool
import com.quizo.ai.solve.workflow.tools.ToolContext
import com.quizo.ai.solve.workflow.tools.ToolResult
import com.quizo.ai.core.model.ProcessingEvent
import com.quizo.ai.core.network.ToolDef
import com.quizo.ai.core.network.ToolRegistry
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive

internal class RegistryToolAgentTool(
    override val definition: ToolDef
) : AgentTool {
    override val name: String = definition.name

    override suspend fun invoke(args: JsonObject, ctx: ToolContext): ToolResult {
        val text = args["text"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        return ToolResult(
            text = text,
            events = listOf(
                ProcessingEvent(
                    title = "工具调用准备完成",
                    detail = "${definition.name}: $text"
                )
            ),
            hasSideEffect = true,
            summary = definition.name
        )
    }
}

internal fun automationAgentTools(): List<AgentTool> {
    return ToolRegistry.AUTOMATION_TOOLS.map(::RegistryToolAgentTool)
}
