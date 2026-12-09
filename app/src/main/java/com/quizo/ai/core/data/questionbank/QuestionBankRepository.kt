package com.quizo.ai.core.data.questionbank

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

/** 应用内部题库文件（不引入 Room，直接存 JSON）。 */
const val QUESTION_BANK_FILE_NAME = "question_bank.json"

/**
 * 解析后整行完全一致的去重键：题型、题干、选项列表（顺序敏感、空串原样）、答案、解析、分类、难度
 * 逐字段结构化相等。除解析已做的 trim 外不做任何归一化：不 NFKC、不折叠空白、不改大小写、不去标点、不剔选项字母。
 * [QuestionBankEntry.sourceRow] 刻意不参与：同一解析结果出现在不同 Excel 行号仍算重复。
 */
internal data class QuestionBankRowKey(
    val questionType: String,
    val question: String,
    val options: List<String>,
    val answer: String,
    val explanation: String,
    val category: String,
    val difficulty: String
)

/** 以解析后条目的全部业务字段构造整行去重键。 */
internal fun QuestionBankEntry.rowKey(): QuestionBankRowKey = QuestionBankRowKey(
    questionType = questionType,
    question = question,
    options = options,
    answer = answer,
    explanation = explanation,
    category = category,
    difficulty = difficulty
)

/** 全量覆盖导入的去重：解析后整行完全一致只留首条，顺序不变。 */
internal fun dedupeByFullRow(entries: List<QuestionBankEntry>): List<QuestionBankEntry> =
    entries.distinctBy { it.rowKey() }

/** 追加导入的过滤：已存在相同整行的条目不重复写入，按序返回新增条目。 */
internal fun filterNewFullRows(
    existing: List<QuestionBankEntry>,
    incoming: List<QuestionBankEntry>
): List<QuestionBankEntry> {
    val seen = existing.mapTo(mutableSetOf()) { it.rowKey() }
    return incoming.filter { seen.add(it.rowKey()) }
}

/**
 * 本地题库仓库：读写应用内部文件 question_bank.json。
 *
 * 导入语义：[replace] 全量覆盖（默认），[append] 追加并按解析后整行完全一致去重。
 * 检索不调 LLM，[find] 是纯内存匹配。
 */
class QuestionBankRepository(appContext: Context) {
    private val file: File = File(appContext.filesDir, QUESTION_BANK_FILE_NAME)
    private val mutex = Mutex()
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        prettyPrint = true
    }

    suspend fun load(): QuestionBankData = withContext(Dispatchers.IO) {
        mutex.withLock { readLocked() }
    }

    suspend fun stats(): QuestionBankStats = withContext(Dispatchers.IO) {
        mutex.withLock {
            val data = readLocked()
            QuestionBankStats(
                count = data.entries.size,
                fileName = data.fileName,
                importedAtMillis = data.importedAtMillis
            )
        }
    }

    /** 全量覆盖导入，返回导入后的总条数。 */
    suspend fun replace(entries: List<QuestionBankEntry>, fileName: String): Int =
        withContext(Dispatchers.IO) {
            mutex.withLock {
                val deduped = dedupeByFullRow(entries)
                val data = QuestionBankData(
                    entries = deduped,
                    importedAtMillis = System.currentTimeMillis(),
                    fileName = fileName
                )
                writeLocked(data)
                deduped.size
            }
        }

    /** 追加导入：按解析后整行完全一致去重，已存在的条目不重复写入。返回新增条数。 */
    suspend fun append(entries: List<QuestionBankEntry>, fileName: String): Int =
        withContext(Dispatchers.IO) {
            mutex.withLock {
                val current = readLocked()
                val fresh = filterNewFullRows(current.entries, entries)
                val data = current.copy(
                    entries = current.entries + fresh,
                    importedAtMillis = System.currentTimeMillis(),
                    fileName = fileName
                )
                writeLocked(data)
                fresh.size
            }
        }

    /** 清空题库（保留文件，条目置空）。 */
    suspend fun clear() = withContext(Dispatchers.IO) {
        mutex.withLock {
            writeLocked(QuestionBankData(entries = emptyList(), importedAtMillis = 0L, fileName = ""))
        }
    }

    /** 本地检索：精确 → 包含 → 模糊（阈值见 [QUESTION_BANK_FUZZY_THRESHOLD]）。 */
    suspend fun find(query: String): QuestionBankHit? = withContext(Dispatchers.IO) {
        mutex.withLock { readLocked().entries.findBestMatch(query) }
    }

    private fun readLocked(): QuestionBankData {
        if (!file.exists()) return QuestionBankData()
        return runCatching { json.decodeFromString<QuestionBankData>(file.readText()) }
            .getOrElse { QuestionBankData() }
    }

    private fun writeLocked(data: QuestionBankData) {
        file.parentFile?.mkdirs()
        file.writeText(json.encodeToString(data))
    }
}
