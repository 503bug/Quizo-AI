package com.quizo.ai.core.data.document

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DocumentModelsTest {

@Test
fun `chunker keeps short text in one chunk`() {
val text = "第一章 总则。\n\n第二章 适用范围。"
val chunks = chunkDocumentText(text)
assertEquals(1, chunks.size)
assertTrue(chunks[0].contains("第一章"))
}

@Test
fun `chunker splits long text into bounded chunks`() {
val paragraph = "安全生产操作规程要求作业前检查设备状态。"
val text = (1..100).joinToString("\n") { "$paragraph（第 $it 条）"}
val chunks = chunkDocumentText(text)
assertTrue(chunks.size > 1)
assertTrue(chunks.all { it.length <= DOCUMENT_CHUNK_MAX_CHARS})
assertTrue(chunks.joinToString("\n").contains("第 100 条"))
}

@Test
fun `chunker returns empty for blank text`() {
assertTrue(chunkDocumentText(" \n\n ").isEmpty())
}

@Test
fun `retrieval ranks the relevant chunk first`() {
val chunks = listOf(
DocumentChunk("doc1", 0, "安全生产操作规程：作业前必须检查设备状态，佩戴安全帽。"),
DocumentChunk("doc2", 0, "财务报销制度：差旅费报销需附发票与审批单。"),
DocumentChunk("doc1", 1, "设备检修流程：停机、挂牌、上锁、验电后方可作业。")
)
val hits = chunks.findRelevantChunksWithNames(
query = "作业前要检查什么设备",
docNames = mapOf("doc1" to "安全手册.docx", "doc2" to "财务制度.pdf")
)
assertTrue(hits.isNotEmpty())
assertEquals("安全手册.docx", hits[0].documentName)
assertTrue(hits[0].score > 0.2)
}

@Test
fun `retrieval returns empty for unrelated query`() {
val chunks = listOf(
DocumentChunk("doc1", 0, "安全生产操作规程：作业前必须检查设备状态。")
)
val hits = chunks.findRelevantChunks("今天天气怎么样适合出门吗")
assertTrue(hits.isEmpty())
}

@Test
fun `formatDocumentContext marks the source document`() {
val hits = listOf(
DocumentHit(
DocumentChunk("doc1", 0, "作业前必须检查设备状态。"),
"安全手册.docx",
0.8
)
)
val context = formatDocumentContext(hits)
assertTrue(context.contains(""))
assertTrue(context.contains("作业前必须检查设备状态"))
}
}
