package com.quizo.ai.core.data.document

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream

class DocumentTextExtractorTest {

    @Test
    fun `large text over 1MB is no longer truncated`() {
        // 旧逻辑：正文超 1_000_000 字截断、文件超 20MB 报错；现已放开大小限制。
        val paragraph = "安全生产操作规程要求作业前检查设备状态，佩戴安全帽。"
        val text = (1..60000).joinToString("\n") { "$paragraph（第 $it 条）" }
        assertTrue(text.length > 1_000_000)
        val extracted = extractDocumentText(ByteArrayInputStream(text.toByteArray(Charsets.UTF_8)), "big.txt")
        assertEquals(text, extracted)
    }

    @Test
    fun `large text chunks keep all content`() {
        val paragraph = "安全生产操作规程要求作业前检查设备状态。"
        val text = (1..60000).joinToString("\n") { "$paragraph（第 $it 条）" }
        assertTrue(text.length > 1_000_000)
        val chunks = chunkDocumentText(text)
        assertTrue(chunks.size > 1)
        assertTrue(chunks.all { it.length <= DOCUMENT_CHUNK_MAX_CHARS })
        assertTrue(chunks.joinToString("\n").contains("第 30000 条"))
    }

    @Test
    fun `unsupported format still fails`() {
        runCatching {
            extractDocumentText(ByteArrayInputStream("x".toByteArray()), "a.xyz")
        }.onSuccess {
            throw AssertionError("expected DocumentExtractException")
        }.onFailure { error ->
            assertTrue(error is DocumentExtractException)
        }
    }
}

class DocumentDataMergeTest {

    private fun entry(id: String, fileName: String) =
        DocumentEntry(id = id, fileName = fileName, format = "txt", charCount = 10, chunkCount = 1, addedAtMillis = 0L)

    @Test
    fun `different named documents coexist`() {
        val first = DocumentData().withAddedDocument(
            entry("id-a", "a.txt"),
            listOf(DocumentChunk("id-a", 0, "甲文档内容"))
        )
        val merged = first.withAddedDocument(
            entry("id-b", "b.txt"),
            listOf(DocumentChunk("id-b", 0, "乙文档内容"))
        )
        assertEquals(2, merged.documents.size)
        assertEquals(2, merged.chunks.size)
        assertTrue(merged.chunks.any { it.text == "甲文档内容" })
        assertTrue(merged.chunks.any { it.text == "乙文档内容" })
    }

    @Test
    fun `same named document replaces the old one including chunks`() {
        val first = DocumentData().withAddedDocument(
            entry("id-old", "a.txt"),
            listOf(DocumentChunk("id-old", 0, "旧内容"))
        )
        val merged = first.withAddedDocument(
            entry("id-new", "a.txt"),
            listOf(DocumentChunk("id-new", 0, "新内容"))
        )
        assertEquals(1, merged.documents.size)
        assertEquals("id-new", merged.documents[0].id)
        assertEquals(1, merged.chunks.size)
        assertEquals("新内容", merged.chunks[0].text)
    }
}
