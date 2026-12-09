package com.quizo.ai.core.data.questionbank

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

/**
 * 题库 Excel 读写回环：写模板 → 再解析回来。CI 只跑 JVM 单元测试，
 * 覆盖解析/写入的逻辑；真机上的 POI 运行时问题由 R8 keep 规则兜底。
 */
class QuestionBankExcelTest {

    @Test
    fun template_roundTrip_parsesBackFiveEntries() {
        val bytes = ByteArrayOutputStream().also { writeQuestionBankTemplate(it) }.toByteArray()
        assertTrue(bytes.isNotEmpty())
        val result = parseQuestionBankExcel(ByteArrayInputStream(bytes), "题库模板.xlsx")
        assertEquals(5, result.entries.size)
        assertTrue(result.errorRows.isEmpty())
        assertEquals("单选", result.entries[0].questionType)
        assertEquals("中国的首都是哪里？", result.entries[0].question)
        assertEquals("A", result.entries[0].answer)
    }

    @Test
    fun parse_acceptsExtraOptionColumnsByPosition() {
        val bytes = ByteArrayOutputStream().also { writeQuestionBankTemplate(it) }.toByteArray()
        val result = parseQuestionBankExcel(ByteArrayInputStream(bytes), "模板.xlsx")
        // 模板第 1 条有 8 个选项列（A–H），解析应按位置全部收下。
        assertEquals(8, result.entries[0].options.size)
    }
}

/**
 * 导入去重（解析后整行完全一致口径）。去重键与过滤均为仓库内的 internal 纯函数，
 * 本测试直接断言条目级结果，不依赖 Android Context；解析层（cellText 的 trim）不在此覆盖。
 */
class QuestionBankDedupTest {

    private fun entry(
        question: String = "中国的首都是哪里？",
        options: List<String> = listOf("北京", "上海", "广州", "深圳"),
        answer: String = "A",
        questionType: String = "单选",
        explanation: String = "北京是首都。",
        category: String = "地理",
        difficulty: String = "简单",
        sourceRow: Int = 1
    ) = QuestionBankEntry(
        question = question,
        questionType = questionType,
        options = options,
        answer = answer,
        explanation = explanation,
        category = category,
        difficulty = difficulty,
        sourceRow = sourceRow
    )

    @Test
    fun dedupe_identicalFullRow_keepsOne() {
        // 仅来源行号不同（解析后整行字段完全一致，如仅末尾换行差异被解析 trim 抹平）。
        assertEquals(listOf(entry()), dedupeByFullRow(listOf(entry(), entry(sourceRow = 2))))
    }

    @Test
    fun dedupe_sameQuestionDifferentOptions_keepsBoth() {
        val a = entry(options = listOf("北京", "上海", "广州", "深圳"))
        val b = entry(options = listOf("北京", "上海", "天津", "重庆"))
        assertEquals(listOf(a, b), dedupeByFullRow(listOf(a, b)))
    }

    @Test
    fun dedupe_sameQuestionDifferentAnswer_keepsBoth() {
        val a = entry(answer = "A")
        val b = entry(answer = "B")
        assertEquals(listOf(a, b), dedupeByFullRow(listOf(a, b)))
    }

    @Test
    fun dedupe_onlyExplanationCategoryDifficultyDiffer_keepsBoth() {
        // 整行口径：题干/选项/答案相同，仅解析/分类/难度不同也要保留。
        val a = entry(explanation = "北京是首都。", category = "地理", difficulty = "简单")
        val b = entry(explanation = "京是首都。", category = "历史", difficulty = "中等")
        assertEquals(listOf(a, b), dedupeByFullRow(listOf(a, b)))
    }

    @Test
    fun dedupe_optionsOrderSensitive_keepsBoth() {
        val a = entry(options = listOf("北京", "上海"))
        val b = entry(options = listOf("上海", "北京"))
        assertEquals(listOf(a, b), dedupeByFullRow(listOf(a, b)))
    }

    @Test
    fun dedupe_optionsKeepEmptyStrings_keepsBoth() {
        // 选项按解析后完整列表原样比较：空串也是列表的一部分。
        val withEmpty = entry(options = listOf("北京", "上海", "", ""))
        val without = entry(options = listOf("北京", "上海"))
        assertEquals(listOf(withEmpty, without), dedupeByFullRow(listOf(withEmpty, without)))
    }

    @Test
    fun dedupe_noTextNormalization_variantsKept() {
        // 整行口径下不做任何归一化：全角/繁体/空白差异都是不同条目。
        val fullWidth = entry(question = "中國的首都是哪裡？", answer = "Ａ")
        val spaced = entry(question = "中国 的首都是 哪里？")
        assertEquals(listOf(entry(), fullWidth, spaced), dedupeByFullRow(listOf(entry(), fullWidth, spaced)))
    }

    @Test
    fun filterNewFullRows_existingIdenticalRowDropped_newRowKept() {
        val current = listOf(entry(sourceRow = 1))
        val duplicate = entry(sourceRow = 2) // 与 current 解析后整行一致
        val brandNew = entry(
            question = "地球是太阳系中离太阳最近的行星吗？",
            options = listOf("对", "错"),
            answer = "错"
        )
        assertEquals(
            listOf(brandNew),
            filterNewFullRows(current, listOf(duplicate, brandNew))
        )
    }
}

/**
 * 本地检索 findBestMatch 的匹配口径（纯函数，直接断言，不依赖 Context）：
 * 精确 1.0 → 包含 0.95 → 题干 bigram 召回率模糊（召回率 ≥ 0.85 且共享 bigram ≥ 8）。
 */
class QuestionBankMatchTest {

    private fun bankEntry(question: String) = QuestionBankEntry(question = question, answer = "A")

    // 30 字题干：15 个二字词拼接，29 个 bigram 全不重复。
    private val longStem = "地球围绕太阳公转运行一周大约需要整整一年时间才能完成这个过程"
    // 15 字题干：与 longStem 用字不重复，14 个 bigram 全不重复。
    private val otherLongStem = "月球背面环境极其神秘人类至今了"

    @Test
    fun match_exactQuery_returnsExact() {
        val e = bankEntry(longStem)
        val hit = listOf(e).findBestMatch("地球围绕太阳公转运行一周大约需要整整一年时间才能完成这个过程？")!!
        assertEquals(QuestionBankMatchKind.EXACT, hit.matchKind)
        assertEquals(1.0, hit.score, 0.0)
        assertSame(e, hit.entry)
    }

    @Test
    fun match_cleanFullscreenQuery_stillContainsNotFuzzy() {
        val e = bankEntry(longStem)
        val query = "第1题 地球围绕太阳公转运行一周大约需要整整一年时间才能完成这个过程？ A.正确 B.错误"
        val hit = listOf(e).findBestMatch(query)!!
        assertEquals(QuestionBankMatchKind.CONTAINS, hit.matchKind)
        assertEquals(0.95, hit.score, 0.0)
        assertSame(e, hit.entry)
    }

    @Test
    fun match_fullscreenQuery_stemTypo_fuzzyHit() {
        val e = bankEntry(longStem)
        val unrelated = bankEntry("光合作用需要二氧化碳和水")
        // 题干第 20 字「年」被 OCR 成「午」，「一年」「年时」两个字组丢失，召回率 27/29 ≈ 0.93。
        val query = "第12题 下列说法正确的是 地球围绕太阳公转运行一周大约需要整整一午时间才能完成这个过程 A.正确 B.错误 C.不确定 D.以上都不对"
        val hit = listOf(e, unrelated).findBestMatch(query)!!
        assertEquals(QuestionBankMatchKind.FUZZY, hit.matchKind)
        assertSame(e, hit.entry)
        assertEquals(27.0 / 29.0, hit.score, 1e-9)
    }

    @Test
    fun match_fullscreenQuery_stemMissingChar_fuzzyHit() {
        val e = bankEntry(longStem)
        // 题干第 20 字「年」漏识，同样丢失「一年」「年时」两个字组，召回率 27/29 ≈ 0.93。
        val query = "第12题 地球围绕太阳公转运行一周大约需要整整一时间才能完成这个过程 请选择正确答案"
        val hit = listOf(e).findBestMatch(query)!!
        assertEquals(QuestionBankMatchKind.FUZZY, hit.matchKind)
        assertSame(e, hit.entry)
        assertEquals(27.0 / 29.0, hit.score, 1e-9)
    }

    @Test
    fun match_recallBelowThreshold_noHit() {
        // 20 字题干（19 个 bigram）；查询只含前 14 字，共享 13 个（通过 ≥ 8 下限），
        // 但召回率 13/19 ≈ 0.68 < 0.85，不命中。
        val e = bankEntry("月球表面布满大量陨石坑洞这是公认事实之一")
        val query = "第5题 月球表面布满大量陨石坑洞这是 A.对 B.错"
        assertNull(listOf(e).findBestMatch(query))
    }

    @Test
    fun match_shortStemAccidentalBigrams_noHit() {
        // 8 字题干只有 7 个 bigram；查询含其中 6 个（召回率 6/7 ≈ 0.86 已达标），
        // 但共享 bigram 数 6 < 8 的防误撞下限，不命中。
        val e = bankEntry("地球是圆的呢对吧")
        val query = "第1题 地球是圆的呢 A.对 B.错"
        assertNull(listOf(e).findBestMatch(query))
    }

    @Test
    fun match_multipleCandidates_highestRecallWins() {
        val a = bankEntry(longStem)      // 查询含其错字版：召回率 27/29 ≈ 0.93
        val b = bankEntry(otherLongStem) // 查询含其错字版：召回率 12/14 ≈ 0.86
        val query = "第12题 下列说法正确的是 地球围绕太阳公转运行一周大约需要整整一午时间才能完成这个过程 " +
            "A.正确 B.错误 月球背面环境极奇神秘人类至今了 C.不确定 D.以上都不对"
        // b 排在前面，验证按召回率取最高分而非按条目顺序。
        val hit = listOf(b, a).findBestMatch(query)!!
        assertSame(a, hit.entry)
        assertEquals(QuestionBankMatchKind.FUZZY, hit.matchKind)
        assertEquals(27.0 / 29.0, hit.score, 1e-9)
    }
}
