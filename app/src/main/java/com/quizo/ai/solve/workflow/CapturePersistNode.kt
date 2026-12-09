package com.quizo.ai.solve.workflow

import android.content.Context
import android.graphics.Bitmap
import com.quizo.ai.core.model.saveToHistoryFile
import com.quizo.ai.solve.workflow.NodeResult
import com.quizo.ai.solve.workflow.WorkflowContext
import com.quizo.ai.solve.workflow.WorkflowNode
import java.util.UUID

internal class CapturePersistNode(
    private val appContext: Context
) : WorkflowNode<List<Bitmap>, CapturedImages> {
    override val id: String = "capture_persist"

    override suspend fun run(input: List<Bitmap>, ctx: WorkflowContext): NodeResult<CapturedImages> {
        val historyId = UUID.randomUUID().toString()
        val screenshotPaths = input.mapIndexed { index, bitmap ->
            bitmap.saveToHistoryFile(appContext, "${historyId}_$index")
        }
        return NodeResult(
            output = CapturedImages(
                historyId = historyId,
                bitmaps = input,
                screenshotPaths = screenshotPaths
            ),
            artifacts = screenshotPaths.mapIndexed { index, path -> "screenshot_$index" to path }.toMap(),
            checkpointSummary = "saved ${screenshotPaths.size} screenshots"
        )
    }
}
