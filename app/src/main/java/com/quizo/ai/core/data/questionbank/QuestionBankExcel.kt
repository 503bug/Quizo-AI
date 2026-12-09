package com.quizo.ai.core.data.questionbank

import org.apache.poi.hssf.usermodel.HSSFWorkbook
import org.apache.poi.ss.usermodel.Cell
import org.apache.poi.ss.usermodel.DataFormatter
import org.apache.poi.ss.usermodel.Workbook
import org.apache.poi.xssf.usermodel.XSSFWorkbook
import java.io.InputStream
import java.io.OutputStream

/** 题库 Excel 模板表头（第 1 行），导入与导出共用同一顺序。
 * 列顺序固定：A 题型，B 题目，C 起为选项列，一直填到“答案”列为止，之后是 解析 / 分类 / 难度。
 * 必填列（标红）：题型、题目、选项、答案；其余为可选项。
 * 校验只看题目、选项、答案：题型列保留在 A 列，但导入时不校验，可空、可缺列。
 * 选项列不限个数：需要更多选项时，在“答案”列前插入新列即可，导入按位置取 B 列之后、“答案”列之前的所有列。
 * 答案：单选填 A；多选填 AB / A,B；判断填 对 / 错；填空/简答填答案文本。 */
val QUESTION_BANK_TEMPLATE_HEADERS = listOf(
    "题型", "题目", "选项A", "选项B", "选项C", "选项D", "选项E", "选项F", "选项G", "选项H", "答案", "解析", "分类", "难度"
)

/** 必填列下标（模板生成时标红）：题型、题目、全部选项列、答案。 */
val QUESTION_BANK_REQUIRED_HEADERS = setOf("题型", "题目", "选项A", "选项B", "选项C", "选项D", "选项E", "选项F", "选项G", "选项H", "答案")

/** Excel 解析结果：成功条目 + 出错行号（1 起的 Excel 行号）。 */
data class QuestionBankExcelResult(
    val entries: List<QuestionBankEntry>,
    /** 解析失败的行号（题目为空，或选项全空，或答案为空的行）。 */
    val errorRows: List<Int>,
    /** 跳过的空行数。 */
    val skippedBlankRows: Int
)

/** 解析失败时抛出的异常（扩展名不支持等）。 */
class QuestionBankExcelException(message: String) : Exception(message)

/**
 * 注意：不要在文件顶层直接 new DataFormatter()。
 * 真机上 DataFormatter 的类初始化（LogManager 等）一旦失败，整个 QuestionBankExcelKt
 * 会被标记为初始化失败，此后每次访问都只报 NoClassDefFoundError: QuestionBankExcelKt，
 * 看不到真正缺失的类。lazy 让它在首次使用时才创建，失败时报的就是真实原因。
 */
private val formatter by lazy { DataFormatter() }

private fun cellText(cell: Cell?): String {
    if (cell == null) return ""
    return formatter.formatCellValue(cell).trim()
}

private fun headerKey(raw: String): String =
    raw.trim().lowercase().replace(Regex("\\s+"), "")

/** 表头列下标：兼容中文头与英文头。
 * 选项列按位置定：题目列之后、“答案”列之前的所有列，不论表头写的是 选项A/选项B 还是其他文字，都按列顺序收进选项列表。 */
private fun mapHeaderColumns(headerRow: List<String>): Pair<Map<String, Int>, List<Int>> {
    val result = mutableMapOf<String, Int>()
    val optionColumns = mutableListOf<Int>()
    headerRow.forEachIndexed { index, raw ->
        val key = headerKey(raw)
        when {
            key in setOf("题目", "question", "title", "题干") -> result["question"] = index
            key in setOf("题型", "type", "题型/类型", "questiontype") -> result["questionType"] = index
            key in setOf("答案", "answer", "正确答案") -> result["answer"] = index
            key in setOf("解析", "explanation", "analysis", "详解") -> result["explanation"] = index
            key in setOf("分类", "category", "科目", "章节") -> result["category"] = index
            key in setOf("难度", "difficulty", "level") -> result["difficulty"] = index
            key.matches(Regex("选项[a-z0-9]+")) || key.matches(Regex("option[a-z0-9]+")) || key.matches(Regex("[a-z]")) -> optionColumns += index
        }
    }
    // 选项列以位置为准：题目列之后、答案列之前的所有列。
    val questionCol = result["question"]
    val answerCol = result["answer"]
    if (questionCol != null && answerCol != null && answerCol > questionCol + 1) {
        return result to ((questionCol + 1) until answerCol).toList()
    }
    return result to optionColumns.sorted()
}

private fun openWorkbook(input: InputStream, fileName: String): Workbook {
    return when {
        fileName.endsWith(".xlsx", ignoreCase = true) -> XSSFWorkbook(input)
        fileName.endsWith(".xls", ignoreCase = true) -> HSSFWorkbook(input)
        else -> runCatching { XSSFWorkbook(input) }
            .getOrElse { throw QuestionBankExcelException("不支持的文件格式，仅支持 .xlsx / .xls") }
    }
}

/**
 * 解析题库 Excel：优先 .xlsx，兼容 .xls。
 * 第 1 行是表头；从第 2 行起每行一条题目；空行跳过；只校验题目、选项、答案——
 * 题目为空、选项全空或答案为空的行记入 [QuestionBankExcelResult.errorRows]；题型不校验。
 */
fun parseQuestionBankExcel(input: InputStream, fileName: String): QuestionBankExcelResult {
    val workbook = openWorkbook(input, fileName)
    return workbook.use {
        val sheet = it.getSheetAt(0)
            ?: throw QuestionBankExcelException("Excel 里没有工作表")
        val headerRow = sheet.getRow(0)
            ?: throw QuestionBankExcelException("第 1 行表头缺失")
        val headers = (0 until headerRow.lastCellNum.toInt()).map { cellText(headerRow.getCell(it)) }
        val (columns, optionColumns) = mapHeaderColumns(headers)
        val questionCol = columns["question"]
            ?: throw QuestionBankExcelException(
                "表头缺少“题目”列（B 列），实际表头：${headers.joinToString("、").ifBlank { "（空）" }}"
            )
        val answerCol = columns["answer"]
            ?: throw QuestionBankExcelException(
                "表头缺少“答案”列，实际表头：${headers.joinToString("、").ifBlank { "（空）" }}"
            )

        val entries = mutableListOf<QuestionBankEntry>()
        val errorRows = mutableListOf<Int>()
        var skippedBlankRows = 0
        for (rowIndex in 1..sheet.lastRowNum) {
            val row = sheet.getRow(rowIndex)
            if (row == null) {
                skippedBlankRows++
                continue
            }
            val rowNumber = rowIndex + 1 // Excel 行号（1 起）
            val get = { key: String -> columns[key]?.let { cellText(row.getCell(it)) }.orEmpty() }
            val options = optionColumns.map { cellText(row.getCell(it)) }
            val question = get("question")
            val answer = get("answer")
            if (question.isBlank() && answer.isBlank() && options.all { it.isBlank() }) {
                skippedBlankRows++
                continue
            }
            // 只校验题目、选项、答案；题型不校验。
            if (question.isBlank() || options.all { it.isBlank() } || answer.isBlank()) {
                errorRows += rowNumber
                continue
            }
            entries += QuestionBankEntry(
                question = question,
                questionType = get("questionType"),
                options = options,
                answer = answer,
                explanation = get("explanation"),
                category = get("category"),
                difficulty = get("difficulty"),
                sourceRow = rowNumber
            )
        }
        QuestionBankExcelResult(entries, errorRows, skippedBlankRows)
    }
}

/** 生成可导入的题库模板（.xlsx）：同表头 + 5 行示例（单选/多选/判断）。
 * 必填列（题型、题目、选项、答案）表头填红色，可选列（解析、分类、难度）填灰色。 */
fun writeQuestionBankTemplate(output: OutputStream) {
    val workbook = XSSFWorkbook()
    val sheet = workbook.createSheet("题库")
    // 冻结第 1 行表头：向下滚动时标题栏始终可见。
    sheet.createFreezePane(0, 1)
    val requiredStyle = workbook.createCellStyle().apply {
        fillForegroundColor = org.apache.poi.ss.usermodel.IndexedColors.ROSE.index
        fillPattern = org.apache.poi.ss.usermodel.FillPatternType.SOLID_FOREGROUND
        val font = workbook.createFont().apply { bold = true; color = org.apache.poi.ss.usermodel.IndexedColors.DARK_RED.index }
        setFont(font)
    }
    val optionalStyle = workbook.createCellStyle().apply {
        fillForegroundColor = org.apache.poi.ss.usermodel.IndexedColors.GREY_25_PERCENT.index
        fillPattern = org.apache.poi.ss.usermodel.FillPatternType.SOLID_FOREGROUND
        val font = workbook.createFont().apply { bold = true }
        setFont(font)
    }
    val headerRow = sheet.createRow(0)
    QUESTION_BANK_TEMPLATE_HEADERS.forEachIndexed { index, header ->
        val cell = headerRow.createCell(index)
        cell.setCellValue(header)
        cell.cellStyle = if (header in QUESTION_BANK_REQUIRED_HEADERS) requiredStyle else optionalStyle
        sheet.setColumnWidth(index, 20 * 256)
    }
    sheet.setColumnWidth(0, 12 * 256)
    sheet.setColumnWidth(1, 48 * 256)
    sheet.setColumnWidth(11, 32 * 256)

    // 示例：单选 / 多选（8 个选项，答案可多个：ABE）/ 判断（选项为 对/错）/ 单选 / 多选
    // 校验只看题目、选项、答案，所以示例行都带选项；需要更多选项时，在“答案”列前插入新列即可。
    val examples = listOf(
        listOf("单选", "中国的首都是哪里？", "北京", "上海", "广州", "深圳", "", "", "", "", "A", "北京是中国的首都。", "地理", "简单"),
        listOf("多选", "以下哪些是中国的直辖市？", "北京", "上海", "广州", "深圳", "重庆", "天津", "武汉", "成都", "ABE", "北京、上海、重庆是直辖市。", "地理", "中等"),
        listOf("判断", "地球是太阳系中离太阳最近的行星。", "对", "错", "", "", "", "", "", "", "错", "离太阳最近的是水星。", "地理", "简单"),
        listOf("单选", "下列哪种动物是哺乳动物？", "鲸鱼", "鲨鱼", "章鱼", "企鹅", "", "", "", "", "A", "鲸鱼是哺乳动物。", "生物", "简单"),
        listOf("多选", "以下哪些属于可再生能源？", "太阳能", "风能", "煤炭", "水能", "石油", "", "", "", "ABD", "太阳能、风能、水能是可再生能源。", "地理", "中等")
    )
    examples.forEachIndexed { rowIndex, values ->
        val row = sheet.createRow(rowIndex + 1)
        values.forEachIndexed { index, value -> row.createCell(index).setCellValue(value) }
    }

    workbook.use { it.write(output) }
}
