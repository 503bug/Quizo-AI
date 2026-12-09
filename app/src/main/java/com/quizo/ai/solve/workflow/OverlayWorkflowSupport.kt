package com.quizo.ai.solve.workflow

import android.graphics.Bitmap
import android.util.Base64
import `fun`.kirari.llm.core.ChatMessage
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

internal fun assistantPromptWithCopyMarker(systemPrompt: String): String {
    val trimmed = systemPrompt.trim()
    if (trimmed.isBlank()) return trimmed
    return """
        你可以在回答中插入如下格式的可复制文本块：
        [copy:内容]
        其中"内容"会显示为一个小标签，点击复制图标后会写入同样的文本到剪贴板。
        对于问题的答案或用户需要填写到某个表单中的内容，你必须给出一键复制的标签。

        $trimmed
    """.trimIndent()
}

internal fun Bitmap.toBase64Jpeg(quality: Int = 92): String {
    val output = java.io.ByteArrayOutputStream()
    compress(Bitmap.CompressFormat.JPEG, quality, output)
    return Base64.encodeToString(output.toByteArray(), Base64.NO_WRAP)
}

internal fun textMessage(role: String, text: String): ChatMessage =
    ChatMessage(
        role = role,
        content = buildJsonArray {
            add(buildJsonObject {
                put("type", "input_text")
                put("text", text)
            })
        }
    )

internal fun userMessage(text: String, imagesBase64: List<String>): ChatMessage =
    ChatMessage(
        role = "user",
        content = buildJsonArray {
            if (text.isNotBlank()) {
                add(buildJsonObject {
                    put("type", "input_text")
                    put("text", text)
                })
            }
            imagesBase64.forEach { imageBase64 ->
                add(buildJsonObject {
                    put("type", "input_image")
                    put("image_url", "data:image/jpeg;base64,$imageBase64")
                })
            }
        }
    )
