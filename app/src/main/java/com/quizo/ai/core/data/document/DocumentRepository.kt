package com.quizo.ai.core.data.document

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID

/** 应用内部文档知识库文件（不引入 Room，直接存 JSON）。 */
const val DOCUMENT_KNOWLEDGE_FILE_NAME = "document_knowledge.json"

/**
 * 文档知识库仓库：读写应用内部文件 document_knowledge.json。
 *
 * 上传语义：同名文件再次上传时覆盖旧的（整份替换，含切段）；
 * 不同名文件共存。检索不调 LLM，[findRelevant] 是纯内存关键词匹配。
 */
class DocumentRepository(appContext: Context) {
    private val file: File = File(appContext.filesDir, DOCUMENT_KNOWLEDGE_FILE_NAME)
    private val mutex = Mutex()
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        prettyPrint = true
    }

    suspend fun load(): DocumentData = withContext(Dispatchers.IO) {
        mutex.withLock { readLocked() }
    }

    suspend fun stats(): DocumentStats = withContext(Dispatchers.IO) {
        mutex.withLock {
            val data = readLocked()
            DocumentStats(
                documentCount = data.documents.size,
                totalChars = data.documents.sumOf { it.charCount },
                totalChunks = data.chunks.size
            )
        }
    }

    /**
     * 上传一份文档：正文切段后存入，同名文件覆盖旧的。
     * 返回存入的文档条目。
     */
    suspend fun addDocument(fileName: String, format: String, text: String): DocumentEntry =
        withContext(Dispatchers.IO) {
            mutex.withLock {
                val current = readLocked()
                val chunks = chunkDocumentText(text)
                val entry = DocumentEntry(
                    id = UUID.randomUUID().toString(),
                    fileName = fileName,
                    format = format,
                    charCount = text.length,
                    chunkCount = chunks.size,
                    addedAtMillis = System.currentTimeMillis()
                )
                val newChunks = chunks.mapIndexed { index, chunkText ->
                    DocumentChunk(docId = entry.id, index = index, text = chunkText)
                }
                writeLocked(current.withAddedDocument(entry, newChunks))
                entry
            }
        }

    /** 删除一份文档（含其切段）。 */
    suspend fun deleteDocument(id: String) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val current = readLocked()
            writeLocked(
                current.copy(
                    documents = current.documents.filter { it.id != id },
                    chunks = current.chunks.filter { it.docId != id }
                )
            )
        }
    }

    /** 清空文档知识库（保留文件，内容置空）。 */
    suspend fun clear() = withContext(Dispatchers.IO) {
        mutex.withLock {
            writeLocked(DocumentData())
        }
    }

    /** 文档检索：按关键词覆盖率取最相关的段落（已按分数排好序）。 */
    suspend fun findRelevant(query: String): List<DocumentHit> = withContext(Dispatchers.IO) {
        mutex.withLock {
            val data = readLocked()
            if (data.documents.isEmpty() || data.chunks.isEmpty()) return@withLock emptyList()
            val docNames = data.documents.associate { it.id to it.fileName }
            data.chunks.findRelevantChunksWithNames(query, docNames)
        }
    }

    private fun readLocked(): DocumentData {
        if (!file.exists()) return DocumentData()
        return runCatching { json.decodeFromString<DocumentData>(file.readText()) }
            .getOrElse { DocumentData() }
    }

    private fun writeLocked(data: DocumentData) {
        file.parentFile?.mkdirs()
        file.writeText(json.encodeToString(data))
    }
}
