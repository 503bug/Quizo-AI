package com.quizo.ai.core.data.document

import com.quizo.ai.core.data.questionbank.normalizeQuestionText
import kotlin.math.abs
import kotlinx.serialization.Serializable

/** 文档知识库：用户上传的手册、规范、制度等文档（Word / PDF / 文本）。 */
@Serializable
data class DocumentEntry(
/** 唯一 id（UUID）。 */
val id: String,
/** 上传时的文件名。 */
val fileName: String,
/** 格式：docx / doc / pdf / txt / md / csv。 */
val format: String,
/** 正文总字数。 */
val charCount: Int,
/** 切段数。 */
val chunkCount: Int,
/** 上传时间（毫秒时间戳）。 */
val addedAtMillis: Long
)

/** 文档切段：一段正文，答题时按关键词召回。 */
@Serializable
data class DocumentChunk(
val docId: String,
val index: Int,
val text: String
)

/** 文档知识库文件内容（存在应用内部文件 document_knowledge.json）。 */
@Serializable
data class DocumentData(
val documents: List<DocumentEntry> = emptyList(),
val chunks: List<DocumentChunk> = emptyList()
)

/** 文档知识库统计（设置页展示用）。 */
data class DocumentStats(
val documentCount: Int = 0,
val totalChars: Int = 0,
val totalChunks: Int = 0
)

/** 一次文档检索的命中段落。 */
data class DocumentHit(
val chunk: DocumentChunk,
val documentName: String,
/** 0.0 ~ 1.0：查询 bigram 在该段落里的覆盖率。 */
val score: Double
)

/** 切段目标长度（字符数）。 */
const val DOCUMENT_CHUNK_MAX_CHARS = 1200

/** 检索时最多取的段落数。 */
const val DOCUMENT_RETRIEVE_MAX_CHUNKS = 5

/** 检索时给模型的参考资料总字数上限。 */
const val DOCUMENT_CONTEXT_MAX_CHARS = 6000

/** 命中段落的最低覆盖率，低于该分不算相关。 */
const val DOCUMENT_RETRIEVE_MIN_SCORE = 0.12

/**
 * 把一份新文档并入已有知识库（纯函数，供单测覆盖上传语义）：
 * 同名文件覆盖旧的（整份替换，含切段）；不同名文件共存。
 */
fun DocumentData.withAddedDocument(entry: DocumentEntry, newChunks: List<DocumentChunk>): DocumentData {
    val keptDocuments = documents.filter { it.fileName != entry.fileName }
    val keptChunks = chunks.filter { chunk ->
        keptDocuments.any { it.id == chunk.docId }
    }
    return copy(
        documents = keptDocuments + entry,
        chunks = keptChunks + newChunks
    )
}

/**
* 把正文切成段：按空行/换行分段，累积到接近 [maxChars] 切一段；
* 单段超长时按句号/分号再切，仍超长则按字符硬切。
* 不做重叠：一段就是一段，检索取多段即可覆盖边界。
*/
fun chunkDocumentText(text: String, maxChars: Int = DOCUMENT_CHUNK_MAX_CHARS): List<String> {
val cleaned = text.replace("\r\n", "\n").replace('\r', '\n')
val paragraphs = cleaned.split('\n').map { it.trim()}.filter { it.isNotBlank()}
val chunks = mutableListOf<String>()
val current = StringBuilder()
fun flush() {
if (current.isNotBlank()) {
chunks.add(current.toString().trim())
current.clear()
}
}
fun appendPiece(piece: String) {
if (piece.isEmpty()) return
if (current.isEmpty()) {
current.append(piece)
} else if (current.length + 1 + piece.length <= maxChars) {
current.append('\n').append(piece)
} else {
flush()
current.append(piece)
}
}
for (paragraph in paragraphs) {
if (paragraph.length <= maxChars) {
appendPiece(paragraph)
continue
}
// 超长段：先按句子切，句子仍超长则硬切。
val sentences = paragraph.split(Regex("(?<=[。！？；;])"))
.map { it.trim()}.filter { it.isNotEmpty()}
for (sentence in sentences) {
if (sentence.length <= maxChars) {
appendPiece(sentence)
} else {
var rest = sentence
while (rest.length > maxChars) {
appendPiece(rest.substring(0, maxChars))
rest = rest.substring(maxChars)
}
appendPiece(rest)
}
}
}
flush()
return chunks
}

/** 字符 bigram 集合（中文按字切，英文按字符切；过短文本直接用字符集）。 */
private fun termSet(normalized: String): Set<String> {
if (normalized.length < 4) return normalized.toSet().map { it.toString()}.toSet()
return (0 until normalized.length - 1)
.map { normalized.substring(it, it + 2)}
.toSet()
}

/**
* 在文档段落里检索与查询相关的内容。
*
* 评分：查询 bigram 在段落里的覆盖率（命中 bigram 数 / 查询 bigram 总数），
* 低于 [DOCUMENT_RETRIEVE_MIN_SCORE] 不算相关；按分数取前 [maxChunks] 段，
* 总字数不超过 [maxChars]。
*/
fun List<DocumentChunk>.findRelevantChunks(
query: String,
maxChunks: Int = DOCUMENT_RETRIEVE_MAX_CHUNKS,
maxChars: Int = DOCUMENT_CONTEXT_MAX_CHARS
): List<DocumentHit> {
return findRelevantChunksWithNames(query, emptyMap(), maxChunks, maxChars)
}

/**
* 同 [findRelevantChunks]，但用 [docNames]（docId → 文件名）给命中结果标上文档名。
*/
fun List<DocumentChunk>.findRelevantChunksWithNames(
query: String,
docNames: Map<String, String>,
maxChunks: Int = DOCUMENT_RETRIEVE_MAX_CHUNKS,
maxChars: Int = DOCUMENT_CONTEXT_MAX_CHARS
): List<DocumentHit> {
val normalizedQuery = normalizeQuestionText(query)
if (normalizedQuery.isBlank() || isEmpty()) return emptyList()
val queryTerms = termSet(normalizedQuery)
if (queryTerms.isEmpty()) return emptyList()
val scored = mapNotNull { chunk ->
val chunkTerms = termSet(normalizeQuestionText(chunk.text))
if (chunkTerms.isEmpty()) return@mapNotNull null
val hits = queryTerms.intersect(chunkTerms).size
val score = hits.toDouble() / queryTerms.size.toDouble()
if (score < DOCUMENT_RETRIEVE_MIN_SCORE) null
else DocumentHit(chunk, docNames[chunk.docId].orEmpty(), score)
}.sortedByDescending { it.score}
val picked = mutableListOf<DocumentHit>()
var totalChars = 0
for (hit in scored) {
if (picked.size >= maxChunks) break
val len = hit.chunk.text.length
if (picked.isNotEmpty() && totalChars + len > maxChars) continue
picked.add(hit)
totalChars += len
}
return picked
}

/** 把命中的段落拼成给模型的参考资料文本，每段标上来源文档名。 */
fun formatDocumentContext(hits: List<DocumentHit>): String {
if (hits.isEmpty()) return ""
return buildString {
for (hit in hits) {
if (isNotEmpty()) append("\n\n")
if (hit.documentName.isNotBlank()) {
append("\n")
}
append(hit.chunk.text)
}
}
}

/**
 * 邻段扩展（纯函数，只用于拼给模型的上下文字串）：仅给 top1 命中段
 * （分数最高者）补上下文——从 [chunks]（全部切段）里取同 docId 且 index
 * 在 [top.index - radius, top.index + radius] 内的段，按 index 升序组成
 * 连续块放在输出最前，其余命中段按原分数顺序跟在后面，并按 (docId, index)
 * 去重（邻段可能与其它命中段重合）。hits 为空时返回空列表。
 *
 * 邻段拼成的 [DocumentHit] 的 score 与 documentName 只是占位（取 top 命中
 * 段的值）：分数仅作占位，[formatDocumentContext] 不用分数。返回的列表
 * 只供 [formatDocumentContext] 拼字串用，绝不回写召回结果 docHits——
 * docHits 还用于可信度、段落抽取与投票，必须保持原样。
 *
 * 预算：总字数 ≤ [maxChars]。超出时从优先级最低处（末尾的其它命中段）起
 * 舍弃；连续块本身超预算时（radius=1 且单段 ≤ [DOCUMENT_CHUNK_MAX_CHARS]
 * 时理论上不会发生）也按同样规则防御性截断，top 段优先保留。
 */
fun List<DocumentHit>.withTopHitNeighbors(
    chunks: List<DocumentChunk>,
    radius: Int = 1,
    maxChars: Int = DOCUMENT_CONTEXT_MAX_CHARS
): List<DocumentHit> {
    if (isEmpty()) return emptyList()
    val top = first()
    val inTopBlock = { hit: DocumentHit ->
        hit.chunk.docId == top.chunk.docId &&
            hit.chunk.index in top.chunk.index - radius..top.chunk.index + radius
    }
    // 连续块：同文档、index 在 top 前后 radius 内的段，按 index 升序。
    val block = chunks
        .filter { it.docId == top.chunk.docId && it.index in top.chunk.index - radius..top.chunk.index + radius }
        .sortedBy { it.index }
        .map { DocumentHit(chunk = it, documentName = top.documentName, score = top.score) }
    // 连续块在前，其余命中段按原分数顺序在后；按 (docId, index) 去重。
    val ordered = buildList {
        val seen = mutableSetOf<Pair<String, Int>>()
        for (hit in block + this@withTopHitNeighbors) {
            val key = hit.chunk.docId to hit.chunk.index
            if (seen.add(key)) add(hit)
        }
    }
    if (ordered.sumOf { it.chunk.text.length } <= maxChars) return ordered
    // 超预算：优先级序列 = 连续块（按距 top 的 index 距离由近及远，同距按
    // index 升序；top 距离 0 排最前）+ 其余命中段保持原分数顺序；从末尾
    // （优先级最低）起舍弃直到 ≤ maxChars。keepCount > 1 保证 top 段即使
    // 单独超预算也保留（防御性截断）。
    val byPriority = ordered.indices.sortedWith(
        compareBy(
            { i -> if (inTopBlock(ordered[i])) 0 else 1 },
            { i -> if (inTopBlock(ordered[i])) abs(ordered[i].chunk.index - top.chunk.index) else i },
            { i -> ordered[i].chunk.index }
        )
    ).map { ordered[it] }
    var keepCount = byPriority.size
    while (keepCount > 1 && byPriority.take(keepCount).sumOf { it.chunk.text.length } > maxChars) keepCount--
    val kept = byPriority.take(keepCount).toSet()
    return ordered.filter { it in kept }
}
