package com.quizo.ai.solve.workflow

import android.content.Context
import android.graphics.Bitmap
import com.quizo.ai.BuildConfig
import com.quizo.ai.core.data.ModelProviderConfig
import com.quizo.ai.core.data.ModelSelection
import com.quizo.ai.core.data.document.DocumentHit
import com.quizo.ai.core.data.document.DocumentRepository
import com.quizo.ai.core.data.document.formatDocumentContext
import com.quizo.ai.core.data.document.withTopHitNeighbors
import com.quizo.ai.core.data.questionbank.QuestionBankHit
import com.quizo.ai.core.data.questionbank.QuestionBankMatchKind
import com.quizo.ai.core.data.questionbank.QuestionBankRepository
import com.quizo.ai.core.data.verification.AI_BASE_CONFIDENCE
import com.quizo.ai.core.data.verification.JudgeQuestionKind
import com.quizo.ai.core.data.verification.aiOnlyExtraSelections
import com.quizo.ai.core.data.verification.selectExtraAiModels
import com.quizo.ai.core.data.verification.SourceAnswer
import com.quizo.ai.core.data.verification.VerificationResult
import com.quizo.ai.core.data.verification.VerificationStatus
import com.quizo.ai.core.data.verification.VerificationSource
import com.quizo.ai.core.data.verification.bankConfidence
import com.quizo.ai.core.data.verification.detectJudgeQuestionKind
import com.quizo.ai.core.data.verification.documentConfidence
import com.quizo.ai.core.data.verification.extractOption
import com.quizo.ai.core.data.verification.parseJudgeChoiceLetter
import com.quizo.ai.core.data.verification.parseJudgeVerdictLetter
import com.quizo.ai.core.data.verification.VerifiedOutcome
import com.quizo.ai.core.data.verification.verifyCandidates
import com.quizo.ai.core.debug.AppDebugLogStore
import com.quizo.ai.core.model.AnswerVersion
import com.quizo.ai.core.model.AutomationActionRecord
import com.quizo.ai.core.model.AutomationActionDelivery
import com.quizo.ai.core.model.ProcessingEvent
import com.quizo.ai.core.model.ProcessingResult
import com.quizo.ai.core.model.ProcessingRoute
import com.quizo.ai.core.model.ProcessingStatus
import com.quizo.ai.core.model.latestAnswerText
import com.quizo.ai.core.network.UnifiedLLMClient
import com.quizo.ai.platform.capture.ocr.LocalOcrManager
import com.quizo.ai.solve.model.AutomationResult
import com.quizo.ai.solve.model.bubbleLettersAction
import com.quizo.ai.solve.model.clipboardAction
import com.quizo.ai.solve.workflow.ProcessingPipeline
import com.quizo.ai.solve.workflow.WorkflowContext
import com.quizo.ai.solve.workflow.WorkflowRunner
import `fun`.kirari.llm.core.LlmEvent
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope

/** 文档直接返回门（快速通道）门槛：top 命中段的查询 bigram 覆盖率 ≥ 0.5。 */
private const val DOCUMENT_DIRECT_RETURN_MIN_SCORE = 0.50

/** 按选项做自动动作：选项字母/对错上球，否则写剪贴板。 */
internal fun actionForOption(option: String): AutomationActionRecord {
    val bubblePattern = Regex("^[A-Za-z]{1,8}$|^(对|错|√|×)$")
    return if (bubblePattern.matches(option)) {
        bubbleLettersAction(option.uppercase())
    } else {
        clipboardAction(option)
    }
}

/**
 * 对自动动作做交叉验证（纯函数，不调模型/不读仓库，可 JVM 单测）。
 *
 * 复用 [verifyCandidates] 投票，不另写一套：开关关闭、候选不足 2 路时不验证，
 * 原动作不变；有推荐选项时动作换成推荐选项（共识否则最高可信度，同分按
 * 题库 > 文档 > AI 破平，见 verifyCandidates）；推荐选项为空（如非选择题）
 * 时动作不变，但仍返回验证结论供结果页展示。
 */
internal fun verifiedAutomationResult(
    verificationEnabled: Boolean,
    candidates: List<SourceAnswer>,
    original: AutomationResult
): Pair<AutomationResult, VerifiedOutcome?> {
    if (!verificationEnabled || candidates.size < 2) return original to null
    val outcome = verifyCandidates(candidates)
    val option = outcome.verification.recommendedOption ?: return original to outcome
    val verifiedAction = actionForOption(option)
    if (verifiedAction == original.action) return original to outcome
    return original.copy(action = verifiedAction) to outcome
}

/** 自动流程（runAutomationWorkflow）题库命中后的分流结果。 */
internal enum class AutomationBankHitRoute {
    /** 直接返回题库答案：总开关关闭、EXACT/CONTAINS 命中，或无 AI 且文档无命中。 */
    DIRECT_BANK_RETURN,
    /** 无 AI、文档有命中：本地题库 + 文档核验（不调模型），既有行为不变。 */
    LOCAL_BANK_DOCUMENT_VERIFY,
    /** 有 AI（文档有无命中均可）：不直接返回，落到主模型作答路径，核验后投票。 */
    MAIN_MODEL_THEN_VERIFY
}

/**
 * 自动流程题库命中分流（纯函数，不调模型 / 不读仓库，可 JVM 单测）。
 *
 * 交叉核验总开关关闭或命中分档非 FUZZY（EXACT/CONTAINS）时一律直接返回题库答案。
 * FUZZY + 总开关开启时：有 AI 则不直接返回、落到主模型作答路径——主模型与已配置的
 * 额外核验模型独立作答、最后投票，题库答案只作为独立候选参与投票且不喂给任何模型；
 * 无 AI 时与手动流程一致——文档有命中走本地题库 + 文档核验（不调模型），文档无命中
 * 直接返回题库答案。只有文档库（题库未命中）不经过本分流，走现有无题库命中路径。
 */
internal fun automationBankHitRoute(
    verificationEnabled: Boolean,
    fuzzyMatch: Boolean,
    documentHitsNonEmpty: Boolean,
    aiAvailable: Boolean
): AutomationBankHitRoute = when {
    !verificationEnabled -> AutomationBankHitRoute.DIRECT_BANK_RETURN
    !fuzzyMatch -> AutomationBankHitRoute.DIRECT_BANK_RETURN
    aiAvailable -> AutomationBankHitRoute.MAIN_MODEL_THEN_VERIFY
    documentHitsNonEmpty -> AutomationBankHitRoute.LOCAL_BANK_DOCUMENT_VERIFY
    else -> AutomationBankHitRoute.DIRECT_BANK_RETURN
}

/**
 * 多模态直出是否先跑一遍本地 OCR、只为题库 / 文档检索取查询文本（纯函数，可 JVM 单测）。
 *
 * 仅 full（有本地 ML Kit）+ AI 可用 + 本地有可查数据（题库有条目或文档库有文档）
 * 时跑：精确 / 包含命中直接返回、不调 API；模糊命中按既有分流进交叉验证；
 * 没命中照旧发图给视觉模型。lite 无本地 OCR 不跑——云端 OCR 本身就是一次 API
 * 调用，与“命中就不调 API”相悖，多模态下题库仍跳过。AI 不可用时走既有本地
 * OCR 兜底（[QuizoWorkflowFactory.localOcrFallbackModels]），不经此门。
 */
internal fun shouldRunMultimodalLookupOcr(
    route: ProcessingRoute,
    aiAvailable: Boolean,
    hasMlkit: Boolean,
    hasLocalLookupData: Boolean
): Boolean =
    route == ProcessingRoute.MULTIMODAL_DIRECT && aiAvailable && hasMlkit && hasLocalLookupData

internal class QuizoWorkflowFactory(
    appContext: Context,
    private val unifiedClient: UnifiedLLMClient,
    private val localOcrManager: LocalOcrManager,
    private val pipeline: ProcessingPipeline,
    private val workflowRunner: WorkflowRunner = WorkflowRunner(),
    private val questionBankRepository: QuestionBankRepository? = null,
    /** 本地题库总开关（AppSettings.questionBankEnabled），未提供时默认开启。 */
    private val questionBankEnabledProvider: (suspend () -> Boolean)? = null,
    /** 交叉验证总开关（AppSettings.verificationEnabled），未提供时默认开启。 */
    private val verificationEnabledProvider: (suspend () -> Boolean)? = null,
    /** AI 交叉核验模型配置（AppSettings.verificationAiModels），未提供时为空。 */
    private val verificationAiModelsProvider: (suspend () -> List<ModelSelection>)? = null,
    /** 全部提供方（按 id 解析额外核验模型），未提供时只认主模型所在提供方。 */
    private val providersProvider: (suspend () -> List<ModelProviderConfig>)? = null,
    /** 文档知识库（未提供或未上传文档时不走文档召回）。 */
    private val documentRepository: DocumentRepository? = null
) : QuizoWorkflowEngine {
    private val capturePersistNode = CapturePersistNode(appContext)

    private fun bankAnswerOutput(
        bankHit: QuestionBankHit,
        capturedImages: CapturedImages,
        ocrOutput: OcrNodeOutput?,
        ctx: WorkflowContext
    ): AnswerWorkflowOutput {
        val bankAnswer = bankHit.entry.formattedAnswer()
        return AnswerWorkflowOutput(
            capturedImages = capturedImages,
            ocrOutput = ocrOutput,
            answerOutput = AnswerNodeOutput(
                answer = bankAnswer,
                messageTraceSummary = "local_question_bank"
            ),
            checkpoints = ctx.checkpoints()
        )
    }

    /**
     * 本地题库检索（最高优先级）。
     * 查询文本取 OCR 文本（多模态直出在 full 版且本地有数据时，先跑本地 OCR
     * 只为检索取文本，见 multimodalLookupText；lite 多模态无文本时返回 null）。
     * 开关关闭、仓库未接线、文本为空时同样跳过。
     */
    private suspend fun lookupLocalQuestionBank(queryText: String?): QuestionBankHit? {
        val text = queryText?.trim().orEmpty()
        if (text.isBlank()) return null
        if (questionBankEnabledProvider?.invoke() == false) return null
        val repository = questionBankRepository ?: return null
        return repository.find(text)
    }

    /**
     * 文档知识库检索：用 OCR 文本按关键词召回相关段落。
     * 没上传文档、没命中时返回空列表。多模态直出无检索文本时跳过（full 版
     * 本地有数据时检索文本来自本地 OCR，见 multimodalLookupText）。
     */
    private suspend fun lookupDocumentHits(queryText: String?): List<DocumentHit> {
        val text = queryText?.trim().orEmpty()
        if (text.isBlank()) return emptyList()
        val repository = documentRepository ?: return emptyList()
        val hits = runCatching { repository.findRelevant(text) }.getOrNull().orEmpty()
        if (hits.isNotEmpty()) {
            AppDebugLogStore.i(
                "QuizoWorkflow",
                "文档知识库命中 ${hits.size} 段（${hits.sumOf { it.chunk.text.length }} 字）"
            )
        }
        return hits
    }

    /** 把召回段落拼成给模型的参考资料；无命中时返回 null。 */
    private fun documentContextOf(hits: List<DocumentHit>): String? {
        if (hits.isEmpty()) return null
        return formatDocumentContext(hits)
    }

    /**
     * 喂模型的文档上下文（top1 ±1 邻段扩展版）：分数最高的命中段前后各补
     * 1 个同文档邻段，让模型看到命中段所在章节的上下文（参照 exam-helper
     * 只扩 top1 章节、封顶条数的纪律，不扩全部命中段以免引入噪声）。
     * 扩展只影响拼出来的上下文字串；docHits 列表本身不动——可信度
     * （documentConfidence 的 topScore）、段落抽取、投票与进度事件仍用
     * 原列表。documentRepository 未接线或无命中时退回原 documentContextOf
     * 行为；load() 每次全量读本地 JSON，与 findRelevant 的读同一量级，
     * 接受，不做缓存。
     */
    private suspend fun expandedDocumentContext(hits: List<DocumentHit>): String? {
        if (hits.isEmpty()) return null
        val repository = documentRepository ?: return documentContextOf(hits)
        val chunks = repository.load().chunks
        return formatDocumentContext(hits.withTopHitNeighbors(chunks))
    }

    private suspend fun verificationEnabled(): Boolean =
        verificationEnabledProvider?.invoke() ?: true

    /** 本次作答的 AI 提供方与模型（与 AnswerAgentNode 取模型的方式一致）。 */
    private fun aiProviderAndModel(models: ProcessingPipeline.ResolvedModels): Pair<ModelProviderConfig?, String> =
        when (models.route) {
            ProcessingRoute.OCR_THEN_LLM -> models.textProvider to models.textModel
            // 视觉路线（含已下线、仅旧历史可能残留的 AUDIO_AND_SCREEN）
            else -> models.visionProvider to models.visionModel
        }

    private fun isAiAvailable(models: ProcessingPipeline.ResolvedModels): Boolean {
        val (provider, model) = aiProviderAndModel(models)
        return provider != null && model.isNotBlank()
    }

    /**
     * 未配置任何 AI 且未配置 OCR 模型时，用本地 OCR 兜底只取查询文本（仅 full 版；
     * lite 版无本地 ML Kit，OCR 本就走当前主模型的 API 视觉识别，不兜底、原样返回）。
     *
     * 兜底只为本地题库 / 文档检索提供查询文本，不改变任何模型校验：返回值只
     * 把 usingLocalOcr 置为 true（OCR 步内据此走内置本地 OCR，离线可用、不联网），
     * 其余字段（route、各 provider/model、超时等）原样保留；步外的题库 / 文档
     * 检索、交叉验证、AnswerAgentNode / AutomationAgentNode 与模型校验一律仍用
     * 原 models。配了任一 AI 模型但缺 OCR 配置时不在此兜底，OCR 步守卫仍会报原
     * “请先在模型设置中配置 OCR 模型”错误。
     */
    private fun localOcrFallbackModels(models: ProcessingPipeline.ResolvedModels): ProcessingPipeline.ResolvedModels {
        val noAi = !isAiAvailable(models)
        val noOcrConfigured = models.ocrProvider == null && models.ocrModel.isBlank()
        // 仅 full（有本地 ML Kit）才兜底；lite 的 usingLocalOcr 恒为 false（OCR
        // 走当前主模型 API 视觉识别），这里原样返回 models，不再把 lite 拽回
        // 会抛异常的本地 OCR 路径。
        return if (noAi && noOcrConfigured && BuildConfig.HAS_MLKIT) models.copy(usingLocalOcr = true) else models
    }

    /** 本地是否有可查数据：题库开启且有条目，或文档库有文档。查不到 / 出错按无处理。 */
    private suspend fun hasLocalLookupData(): Boolean {
        val bankRepository = questionBankRepository
        val bankHasData = bankRepository != null &&
            questionBankEnabledProvider?.invoke() != false &&
            runCatching { bankRepository.stats().count > 0 }.getOrDefault(false)
        if (bankHasData) return true
        val repository = documentRepository ?: return false
        return runCatching { repository.stats().documentCount > 0 }.getOrDefault(false)
    }

    /**
     * 多模态直出先查本地：跑一遍本地 OCR 取查询文本（best-effort，失败 / 为空
     * 返回 null，退回原行为发图给视觉模型）。只取文本做题库 / 文档检索，不置
     * ocrOutput——下游 AnswerAgentNode / AutomationAgentNode 以 ocrOutput 是否
     * 为空决定发图还是发文本，多模态没命中时必须照旧发图。是否跑见
     * [shouldRunMultimodalLookupOcr]。
     */
    private suspend fun multimodalLookupText(
        models: ProcessingPipeline.ResolvedModels,
        capturedImages: CapturedImages,
        ctx: WorkflowContext,
        onOcrDelta: suspend (String) -> Unit
    ): String? {
        // 先判不依赖仓库的三项，避免 OCR 路线每次作答白查仓库统计。
        if (!shouldRunMultimodalLookupOcr(
                route = models.route,
                aiAvailable = isAiAvailable(models),
                hasMlkit = BuildConfig.HAS_MLKIT,
                hasLocalLookupData = true
            ) || !hasLocalLookupData()
        ) return null
        val output = runCatching {
            workflowRunner.runNode(
                OcrNode(unifiedClient = unifiedClient, localOcrManager = localOcrManager),
                OcrNodeInput(
                    capturedImages = capturedImages,
                    models = models.copy(usingLocalOcr = true)
                ),
                ctx
            ).output
        }.getOrNull() ?: return null
        onOcrDelta(output.text)
        return output.text
    }

    /** 单次非流式模型调用（只收文本，用于文档独立答案）。 */
    private suspend fun collectModelText(
        provider: ModelProviderConfig,
        model: String,
        systemPrompt: String,
        userPrompt: String,
        models: ProcessingPipeline.ResolvedModels
    ): String {
        val text = StringBuilder()
        unifiedClient.stream(
            provider = provider,
            model = model,
            systemPrompt = systemPrompt,
            userPrompt = userPrompt,
            firstDeltaTimeoutMillis = models.firstDeltaTimeoutMillis,
            trustAllHttpsCertificates = models.trustAllHttpsCertificates
        ).collect { event ->
            if (event is LlmEvent.TextDelta) text.append(event.text)
        }
        return text.toString()
    }

    /** 本地题库那路的独立答案。 */
    private fun bankCandidate(bankHit: QuestionBankHit): SourceAnswer =
        SourceAnswer(
            source = VerificationSource.LOCAL_BANK,
            answerText = bankHit.entry.formattedAnswer(),
            option = extractOption(bankHit.entry.answer),
            confidence = bankConfidence(bankHit.score)
        )

    /** AI 主答案那路的独立答案。 */
    private fun aiCandidate(answerText: String): SourceAnswer =
        SourceAnswer(
            source = VerificationSource.AI,
            answerText = answerText.trim(),
            option = extractOption(answerText),
            confidence = AI_BASE_CONFIDENCE
        )

    /**
     * 文档直接返回门（FIX10，快速通道；手动/自动两条流程共用同一判断）：
     * 题库未命中（[bankHit] 为 null）时，若分数最高的命中段（top 段）覆盖
     * 查询 bigram ≥ [DOCUMENT_DIRECT_RETURN_MIN_SCORE] 且该段原文能抽出选项，
     * 则返回段落抽取答案——调用方跳过模型调用与交叉验证直接落点。
     *
     * 分数与抽取都基于原始 docHits：FIX8 的邻段扩展只影响喂模型的上下文，
     * 不参与此门。门未满足返回 null，现有流程一字不动。
     */
    private fun documentDirectReturnCandidate(
        bankHit: QuestionBankHit?,
        docHits: List<DocumentHit>
    ): SourceAnswer? {
        if (bankHit != null || docHits.isEmpty()) return null
        val top = docHits.maxByOrNull { it.score } ?: return null
        if (top.score < DOCUMENT_DIRECT_RETURN_MIN_SCORE) return null
        if (extractOption(top.chunk.text) == null) return null
        // docHits 按分数降序（findRelevant 保证）且 top 段可抽选项，下面的回退
        // 正好取到 top 段的“选项 X（段落抽取）”，可信度用 documentConfidence(topScore)。
        return documentExtractionFallback(docHits)
    }

    /**
     * 文档无模型配置 / 模型调用失败或返回空时的段落抽取回退：从召回段落里
     * 用正则抽选项（置信度打折并标注“段落抽取”；抽不到选项时用首段原文
     * 当答案）。FIX10 起文档直接返回门也复用此结果作为直接返回的答案。
     */
    private fun documentExtractionFallback(hits: List<DocumentHit>): SourceAnswer {
        val topScore = hits.maxOf { it.score }
        val extracted = hits.firstNotNullOfOrNull { extractOption(it.chunk.text) }
        return if (extracted != null) {
            val chunkText = hits.first { extractOption(it.chunk.text) == extracted }.chunk.text
            SourceAnswer(
                source = VerificationSource.DOCUMENT,
                answerText = "选项 $extracted（段落抽取）\n${chunkText.take(300)}",
                option = extracted,
                confidence = documentConfidence(topScore, extractedFallback = true),
                note = "段落抽取"
            )
        } else {
            SourceAnswer(
                source = VerificationSource.DOCUMENT,
                answerText = hits.first().chunk.text,
                option = null,
                confidence = documentConfidence(topScore, extractedFallback = true),
                note = "段落抽取"
            )
        }
    }

    /**
     * 文档那路的独立答案：用已召回段落调一次“只按资料回答”的文本模型调用；
     * 无模型配置、调用失败或返回空时，回退到段落抽取（见 [documentExtractionFallback]）。
     */
    private suspend fun documentAnswer(
        models: ProcessingPipeline.ResolvedModels,
        query: String,
        hits: List<DocumentHit>
    ): SourceAnswer? {
        if (hits.isEmpty()) return null
        val context = expandedDocumentContext(hits).orEmpty()
        val topScore = hits.maxOf { it.score }
        val (provider, model) = aiProviderAndModel(models)
        if (provider != null && model.isNotBlank()) {
            val answer = runCatching {
                collectModelText(
                    provider = provider,
                    model = model,
                    systemPrompt = "你是题目解答助手。只根据下面提供的资料回答，不要用资料以外的知识。" +
                        "如果资料中没有答案，只回答“资料中没有”。回答先给出答案选项" +
                        "（单选填一个字母如 A，多选填 AB，对错填 对或错；非选择题直接写答案），再简要说明依据。",
                    userPrompt = "题目：\n$query\n\n资料：\n$context",
                    models = models
                )
            }.getOrNull()?.trim().orEmpty()
            if (answer.isNotBlank()) {
                return SourceAnswer(
                    source = VerificationSource.DOCUMENT,
                    answerText = answer,
                    option = extractOption(answer),
                    confidence = documentConfidence(topScore, extractedFallback = false)
                )
            }
        }
        return documentExtractionFallback(hits)
    }

    /**
     * 判定分支（FIX11）：对有明确信号的选择题/判断题（见 [detectJudgeQuestionKind]）
     * 用判定提示词调一次模型。调用形态与 [documentAnswer] 相同（同一文本/多模态
     * 模型、“只按资料回答”约束、top1±1 邻段扩展上下文），只换提示词：system
     * 要求只根据资料判断、资料没写明就答无法判断；输出固定为选项字母（选择题）
     * 或“正确/错误”（判断题）。解析取首个有效字母/verdict 词；解析失败（无有效
     * 字母、无“正确/错误”、答“无法判断”）返回 null——调用方丢弃判定结果走
     * 现有流程，不把解析失败的原文当答案。
     */
    private suspend fun judgeDocumentAnswer(
        models: ProcessingPipeline.ResolvedModels,
        query: String,
        docHits: List<DocumentHit>
    ): SourceAnswer? {
        val kind = detectJudgeQuestionKind(query) ?: return null
        val context = expandedDocumentContext(docHits)
        if (context.isNullOrBlank()) return null
        val (provider, model) = aiProviderAndModel(models)
        if (provider == null || model.isBlank()) return null
        val systemPrompt = if (kind == JudgeQuestionKind.CHOICE) {
            "你是题目判定助手。只根据提供的资料判断，资料没写明就答无法判断，不要用资料以外的知识。" +
                "只输出选项字母（A/B/C/D），可附一句依据（另起一行，前缀“依据：”）。不要输出字母之外的任何内容。"
        } else {
            "你是题目判定助手。只根据提供的资料判断，资料没写明就答无法判断，不要用资料以外的知识。" +
                "只输出“正确”或“错误”，可附一句依据（另起一行，前缀“依据：”）。不要输出判定之外的任何内容。"
        }
        val output = runCatching {
            collectModelText(
                provider = provider,
                model = model,
                systemPrompt = systemPrompt,
                userPrompt = "题目：\n$query\n\n资料：\n$context",
                models = models
            )
        }.getOrNull()?.trim().orEmpty()
        if (output.isBlank()) return null
        val letter = if (kind == JudgeQuestionKind.CHOICE) {
            parseJudgeChoiceLetter(output)
        } else {
            parseJudgeVerdictLetter(output)
        } ?: return null
        return judgeSourceAnswer(kind, letter, output, docHits)
    }

    /**
     * 判定候选（文档来源）：可信度取 documentConfidence(topScore, extractedFallback
     * = false)。答案主文案首行必须是字母——选择题为字母本身，判断题为“A（正确）”/
     * “B（错误）”（A=正确、B=错误是 Robbie 的题库约定）；第二行起为模型依据与段落
     * 出处。候选 option 统一为字母（判断题 verdict 已映射 A/B），投票与自动动作
     * （local_document 规则：字母/对错上球）都按字母走。
     */
    private fun judgeSourceAnswer(
        kind: JudgeQuestionKind,
        letter: String,
        modelOutput: String,
        docHits: List<DocumentHit>
    ): SourceAnswer {
        val topScore = docHits.maxOf { it.score }
        val topHit = docHits.maxByOrNull { it.score }
        val basis = Regex("依据\\s*[：:]\\s*(.*)").find(modelOutput)?.groupValues?.get(1)?.trim().orEmpty()
        val firstLine = if (kind == JudgeQuestionKind.CHOICE) {
            letter
        } else {
            "$letter（${if (letter == "A") "正确" else "错误"}）"
        }
        val answerText = buildString {
            appendLine(firstLine)
            if (basis.isNotBlank()) appendLine("依据：$basis")
            append("段落出处：")
            if (topHit != null && topHit.documentName.isNotBlank()) {
                append("《${topHit.documentName}》")
            }
            append(topHit?.chunk?.text?.take(300) ?: docHits.first().chunk.text.take(300))
        }
        return SourceAnswer(
            source = VerificationSource.DOCUMENT,
            answerText = answerText,
            option = letter,
            confidence = documentConfidence(topScore, extractedFallback = false),
            note = "资料判定"
        )
    }

    /**
     * 文档来源候选（判定分支优先，FIX11；手动/自动两路共用）。触发条件（缺一不可）：
     * 题库未命中、FIX10 门未满足（门在调用方已先判断过；这里复用同一纯函数复查，
     * 不改门代码）、docHits 非空、有可用文本/多模态模型。判定候选与普通文档候选
     * 同占一个文档候选名额——二者不会同时进投票，投票数学与 verifyCandidates 不变；
     * 题型信号不足、模型调用失败或解析失败时丢弃判定结果，回落 [documentAnswer]
     * 现有流程。无模型时判定本就不触发（[isAiAvailable] 守卫），与现有无模型路径
     * （段落抽取回退）行为一致。
     */
    private suspend fun documentCandidateWithJudgment(
        models: ProcessingPipeline.ResolvedModels,
        query: String?,
        docHits: List<DocumentHit>,
        bankHit: QuestionBankHit?
    ): SourceAnswer? {
        if (bankHit == null && docHits.isNotEmpty() && isAiAvailable(models) &&
            documentDirectReturnCandidate(bankHit, docHits) == null
        ) {
            judgeDocumentAnswer(models, query.orEmpty(), docHits)?.let { return it }
        }
        return documentAnswer(models, query.orEmpty(), docHits)
    }

    private suspend fun verificationAiModels(): List<ModelSelection> =
        verificationAiModelsProvider?.invoke().orEmpty()

    /**
     * 额外 AI 候选（作答与自动两路共用的组装函数）。
     *
     * 是否调额外模型由交叉核验总开关决定：总开关开启时，题库/文档有候选
     * 也调额外模型参与核验；总开关关闭时保持 AI-only 行为——只有题库与文档都无候选
     * 时才调，有任一候选时直接返回空列表，不多花 token。
     * 每个额外模型用 [collectModelText] 独立调一次文本调用，
     * 问题文本与主答案同一份：OCR 路线用查询文本；多模态直出在 full 版且
     * 本地有数据时用本地检索 OCR 文本，否则用模型思考复述当查询文本（思考里
     * 一般会复述题干）；图片本身不传给额外模型——多模态直出下额外模型只能
     * 看到文本，看不到原图，质量不如直接看图的模型，这是已知限制。额外调用并行跑，单个失败/
     * 返回空时跳过该路，不让整个验证失败；超时/失败也不阻塞主答案返回。
     */
    private suspend fun collectExtraAiCandidates(
        models: ProcessingPipeline.ResolvedModels,
        query: String?,
        hasBankCandidate: Boolean,
        hasDocumentCandidate: Boolean
    ): List<SourceAnswer> {
        val text = query?.trim().orEmpty()
        if (text.isBlank()) return emptyList()
        val (mainProvider, mainModel) = aiProviderAndModel(models)
        val configured = verificationAiModels()
        val selections = if (verificationEnabled()) {
            // 总开关开启：题库/文档有候选时额外核验模型也参与（仍受上限约束，主模型会被跳过）。
            selectExtraAiModels(
                mainProviderId = mainProvider?.id,
                mainModel = mainModel,
                configured = configured
            )
        } else {
            aiOnlyExtraSelections(
                hasBankCandidate = hasBankCandidate,
                hasDocumentCandidate = hasDocumentCandidate,
                mainProviderId = mainProvider?.id,
                mainModel = mainModel,
                configured = configured
            )
        }
        if (selections.isEmpty()) return emptyList()
        val providers = buildList {
            providersProvider?.invoke()?.let { addAll(it) }
            mainProvider?.let { add(it) }
        }.distinctBy { it.id }
        return coroutineScope {
            selections.map { selection ->
                async {
                    val provider = providers.firstOrNull { it.id == selection.providerId }
                        ?: return@async null
                    runCatching {
                        collectModelText(
                            provider = provider,
                            model = selection.model,
                            systemPrompt = "你是题目解答助手。请回答下面的题目：先给出答案选项" +
                                "（单选填一个字母如 A，多选填 AB，对错填 对或错；非选择题直接写答案），" +
                                "再简要说明依据。",
                            userPrompt = "题目：\n$text",
                            models = models
                        ).trim()
                    }.getOrNull()?.takeIf { it.isNotBlank() }?.let { answer ->
                        SourceAnswer(
                            source = VerificationSource.AI,
                            label = "AI · ${selection.model}",
                            answerText = answer,
                            option = extractOption(answer),
                            confidence = AI_BASE_CONFIDENCE
                        )
                    }
                }
            }.awaitAll().filterNotNull()
        }
    }

    private fun verificationSummaryText(verification: VerificationResult): String = when (verification.status) {
        VerificationStatus.ALL_AGREE ->
            "三路一致，推荐答案：${verification.recommendedOption ?: verification.recommendedAnswerText}"
        VerificationStatus.PARTIAL_AGREE ->
            "部分一致，推荐答案：${verification.recommendedOption ?: verification.recommendedAnswerText}"
        VerificationStatus.ALL_CONFLICT ->
            "三路冲突，推荐可信度最高答案：${verification.recommendedOption ?: verification.recommendedAnswerText}"
        VerificationStatus.NO_CHOICE ->
            "已交叉验证（非选择题），推荐答案见验证卡片"
    }

    /** 本地命中时自动模式的动作：选择题（答案是选项字母/对错）上球，否则写剪贴板。 */
    private fun QuestionBankHit.toAutomationResult(): AutomationResult {
        val answer = entry.answer.trim()
        val bubblePattern = Regex("^[A-Za-z]{1,8}$|^(对|错|√|×)$")
        val action = if (entry.isChoice && bubblePattern.matches(answer)) {
            bubbleLettersAction(answer.uppercase())
        } else {
            clipboardAction(answer)
        }
        return AutomationResult(
            thought = "本地题库命中（${matchKind.displayName}，分数 ${"%.2f".format(score)}）",
            action = action
        )
    }

    private fun QuestionBankHit.progressEvent(): ProcessingEvent = ProcessingEvent(
        title = "本地题库命中",
        detail = "匹配方式：${matchKind.displayName}，分数 ${"%.2f".format(score)}，未调用模型"
    )

    /**
     * 本地文档命中直接定自动动作（local_document 落点，FIX10 起文档门与
     * 本地-only 分支共用）：动作规则与 [QuestionBankHit.toAutomationResult]
     * 一致——选项是字母/对错时上球（[actionForOption]），否则把答案全文写剪贴板。
     */
    private suspend fun documentLocalAutomationReturn(
        docCandidate: SourceAnswer,
        capturedImages: CapturedImages,
        ocrOutput: OcrNodeOutput?,
        ctx: WorkflowContext,
        onThoughtDelta: suspend (String) -> Unit,
        onProgressEvent: suspend (ProcessingEvent) -> Unit
    ): AutomationWorkflowOutput {
        val bubblePattern = Regex("^[A-Za-z]{1,8}$|^(对|错|√|×)$")
        val option = docCandidate.option
        val action = if (option != null && bubblePattern.matches(option)) {
            actionForOption(option)
        } else {
            clipboardAction(docCandidate.answerText)
        }
        val docAutomationResult = AutomationResult(
            thought = "本地文档知识库命中（段落抽取，未调用模型）",
            action = action
        )
        onProgressEvent(
            ProcessingEvent(
                title = "本地文档知识库命中",
                detail = "已从本地文档知识库召回段落抽取答案，未调用模型"
            )
        )
        onThoughtDelta(docAutomationResult.thought)
        return AutomationWorkflowOutput(
            capturedImages = capturedImages,
            ocrOutput = ocrOutput,
            automationOutput = AutomationNodeOutput(
                automationResult = docAutomationResult,
                toolTraceSummary = "local_document"
            ),
            checkpoints = ctx.checkpoints(),
            verifiedAnswers = listOf(docCandidate),
            verification = verifyCandidates(listOf(docCandidate)).verification
        )
    }

    /** OCR 走文本模型，视觉模式走视觉模型。 */
    private fun modelSummaryOf(models: ProcessingPipeline.ResolvedModels): String = when (models.route) {
        ProcessingRoute.OCR_THEN_LLM -> pipeline.buildModelSummary(models.textModel, models.textProvider?.name)
        else -> pipeline.buildModelSummary(models.visionModel, models.visionProvider?.name)
    }

    override suspend fun prepareBaseResult(
        models: ProcessingPipeline.ResolvedModels,
        bitmaps: List<Bitmap>,
        detail: String
    ): Pair<ProcessingResult, CapturedImages> {
        val workflowId = java.util.UUID.randomUUID().toString()
        val workflowContext = WorkflowContext(workflowId = workflowId)
        val captureResult = workflowRunner.runNode(capturePersistNode, bitmaps, workflowContext)
        val captured = captureResult.output
        val baseResult = ProcessingResult(
            id = captured.historyId,
            assistantName = models.assistant.name,
            route = models.route,
            status = ProcessingStatus.RUNNING,
            modelSummary = modelSummaryOf(models),
            detail = detail,
            screenshotPath = captured.screenshotPaths.firstOrNull(),
            screenshotPaths = captured.screenshotPaths,
            extractedText = "",
            events = listOf(
                ProcessingEvent(
                    title = "请求开始",
                    detail = "已创建处理记录"
                )
            )
        )
        return baseResult to captured
    }

    override fun prepareRegenerationBaseResult(
        existingResult: ProcessingResult,
        models: ProcessingPipeline.ResolvedModels,
        bitmaps: List<Bitmap>,
        detail: String
    ): Pair<ProcessingResult, CapturedImages> {
        val capturedImages = CapturedImages(
            historyId = existingResult.id,
            bitmaps = bitmaps,
            screenshotPaths = existingResult.allScreenshotPaths
        )
        val baseResult = existingResult.copy(
            assistantName = models.assistant.name,
            route = models.route,
            status = ProcessingStatus.RUNNING,
            modelSummary = modelSummaryOf(models),
            detail = detail,
            extractedText = "",
            answer = existingResult.latestAnswerText(),
            automationThought = "",
            automationAction = null,
            events = listOf(ProcessingEvent(title = "重新生成开始", detail = "沿用原截图重新生成")),
            checkpoints = emptyList()
        )
        return baseResult to capturedImages
    }

    override suspend fun runAnswerWorkflow(
        models: ProcessingPipeline.ResolvedModels,
        capturedImages: CapturedImages,
        onOcrDelta: suspend (String) -> Unit,
        onAnswerDelta: suspend (String) -> Unit,
        onProgressEvent: suspend (ProcessingEvent) -> Unit
    ): AnswerWorkflowOutput {
        val ctx = WorkflowContext(workflowId = capturedImages.historyId)
        // 未配置任何 AI 且未配置 OCR 模型时，本地 OCR 兜底只为本地检索提供查询
        // 文本，不改变任何模型校验——配了任一 AI 模型但缺 OCR 配置时，下方守卫
        // 仍报原“请先在模型设置中配置 OCR 模型”错。兜底仅作用于本 OCR 步，步外
        // 逻辑（题库 / 文档检索、核查、AnswerAgentNode、模型校验）继续用原 models。
        val ocrModels = localOcrFallbackModels(models)
        // OCR 路线必跑 OCR；多模态直出路线在“AI 不可用且 OCR 走本地”时补跑一次，
        // 只为拿到查询文本做本地题库 / 文档检索（本地 OCR 不联网）。AI 可用时
        // ocrOutput 保持 null（照旧发图给视觉模型），但 full 版且本地有可查数据时
        // 另跑一遍本地 OCR 只取检索文本（见 multimodalLookupText），题库精确 /
        // 包含命中直接返回、不调 API。
        val ocrOutput = if (models.route == ProcessingRoute.OCR_THEN_LLM ||
            (models.route == ProcessingRoute.MULTIMODAL_DIRECT &&
                !isAiAvailable(models) && ocrModels.usingLocalOcr)
        ) {
            // OCR 这步只需要 OCR 模型；文本模型只在真正调 AI 时才需要——
            // 交叉验证可能只有题库 + 文档两路，不调模型也能完成。
            if (!ocrModels.usingLocalOcr && (ocrModels.ocrProvider == null || ocrModels.ocrModel.isBlank())) {
                error("请先在模型设置中配置 OCR 模型")
            }
            val result = workflowRunner.runNode(
                OcrNode(unifiedClient = unifiedClient, localOcrManager = localOcrManager),
                OcrNodeInput(capturedImages = capturedImages, models = ocrModels),
                ctx
            )
            onOcrDelta(result.output.text)
            result.output
        } else {
            // 视觉模式不做 OCR：视觉模型只在真正调 AI 时才验，
            // 题库 / 文档检索不需要模型（离线且 OCR 走本地时除外，见上）。
            null
        }
        // 本地题库、文档、AI 三路收集：可用来源 ≥2 且交叉核验总开关开启时走交叉验证，
        // 题库命中时还要求命中分档为 FUZZY（模糊）——精确/包含命中直接返回本地答案、
        // 不调模型；无题库命中时不受分档限制。
        // 否则保留原行为（题库命中直接返回、不调模型；否则单次模型作答）。
        // AI-only 模式：题库与文档都无候选时，配置的额外 AI 模型也算一路来源。
        val lookupText = ocrOutput?.text
            ?: multimodalLookupText(models, capturedImages, ctx, onOcrDelta)
        val bankQuery = lookupText?.takeIf { it.isNotBlank() }
        val bankHit = lookupLocalQuestionBank(bankQuery)
        val docHits = lookupDocumentHits(bankQuery)
        // 文档直接返回门（FIX10，快速通道；题库未命中时才看，与自动流程同一
        // 判断）：top 命中段覆盖一半以上查询 bigram 且能抽出选项时，跳过模型
        // 调用与交叉验证，段落抽取结果直接返回（不联网、不调模型）。
        documentDirectReturnCandidate(bankHit, docHits)?.let { docCandidate ->
            onProgressEvent(
                ProcessingEvent(
                    title = "本地文档知识库命中",
                    detail = "top 段关键词覆盖过半，段落抽取直接返回，未调用模型"
                )
            )
            onAnswerDelta(docCandidate.answerText)
            return AnswerWorkflowOutput(
                capturedImages = capturedImages,
                ocrOutput = ocrOutput,
                answerOutput = AnswerNodeOutput(
                    answer = docCandidate.answerText,
                    messageTraceSummary = "local_document"
                ),
                checkpoints = ctx.checkpoints(),
                verifiedAnswers = listOf(docCandidate),
                verification = verifyCandidates(listOf(docCandidate)).verification
            )
        }
        val aiOnlyExtras = if (bankHit == null && docHits.isEmpty() && isAiAvailable(models)) {
            val (mainProvider, mainModel) = aiProviderAndModel(models)
            aiOnlyExtraSelections(
                hasBankCandidate = false,
                hasDocumentCandidate = false,
                mainProviderId = mainProvider?.id,
                mainModel = mainModel,
                configured = verificationAiModels()
            )
        } else {
            emptyList()
        }
        val sourceCount = (if (bankHit != null) 1 else 0) +
            (if (docHits.isNotEmpty()) 1 else 0) +
            (if (isAiAvailable(models)) 1 else 0) +
            (if (aiOnlyExtras.isNotEmpty()) 1 else 0)
        // 本地-only：题库未命中但文档有命中且 AI 不可用时，不论交叉验证总开关
        // 是否开启，都走已验证路径（此时只有文档一路本地候选；无模型时段落
        // 抽取回退，不调模型、不联网）。
        val localOnlyDocumentVerification =
            !isAiAvailable(models) && bankHit == null && docHits.isNotEmpty()
        if (localOnlyDocumentVerification ||
            (verificationEnabled() && sourceCount >= 2 &&
                (bankHit == null || bankHit.matchKind == QuestionBankMatchKind.FUZZY))
        ) {
            return runVerifiedAnswerWorkflow(
                models = models,
                capturedImages = capturedImages,
                ctx = ctx,
                bankHit = bankHit,
                docHits = docHits,
                query = bankQuery,
                ocrOutput = ocrOutput,
                onAnswerDelta = onAnswerDelta,
                onProgressEvent = onProgressEvent
            )
        }
        if (bankHit != null) {
            val bankAnswer = bankHit.entry.formattedAnswer()
            onProgressEvent(bankHit.progressEvent())
            onAnswerDelta(bankAnswer)
            return bankAnswerOutput(bankHit, capturedImages, ocrOutput, ctx)
        }
        // 本地-only（AI 不可用）：题库与文档都无命中时直接报错——本地检索无结果、
        // 又没有可用模型，不再做模型校验，也不发起任何网络调用。
        if (!isAiAvailable(models)) {
            error("本地题库和文档知识库中均未找到相关内容，且未配置 API 模型")
        }
        // 文档知识库：题库没命中时，按关键词召回相关段落，随提示词一起发给模型。
        val documentContext = expandedDocumentContext(docHits)
        if (!documentContext.isNullOrBlank()) {
            onProgressEvent(
                ProcessingEvent(
                    title = "文档知识库已引用",
                    detail = "已把相关资料（${documentContext.length} 字）发给模型参考"
                )
            )
        }
        // 单次模型作答（非验证路径）：到这里才真正需要 AI 模型，验一次。
        if (models.route == ProcessingRoute.OCR_THEN_LLM) {
            pipeline.validateOcrThenLlmModels(models)
        } else {
            pipeline.validateVisionModels(models)
        }
        val answerNode = AnswerAgentNode(
            unifiedClient = unifiedClient,
            onAnswerDelta = onAnswerDelta
        )
        val answerResult = workflowRunner.runNode(
            answerNode,
            AnswerNodeInput(
                capturedImages = capturedImages,
                models = models,
                ocrOutput = ocrOutput,
                documentContext = documentContext
            ),
            ctx
        )
        return AnswerWorkflowOutput(
            capturedImages = capturedImages,
            ocrOutput = ocrOutput,
            answerOutput = answerResult.output,
            checkpoints = ctx.checkpoints()
        )
    }

    /**
     * 交叉验证作答：收集题库 / 文档 / AI 三路独立答案后投票。
     * 可用来源 ≥2 且交叉验证开关开启时进入（调用方已判断，含题库页
     * “API 交叉核验”开关判断）；AI 不可用且题库未命中、文档有命中时也进入
     * （本地-only，只有文档一路本地候选）。AI 不可用时不调额外核验模型
     * （它们也是 API 模型，调了会联网）。主答案取推荐答案全文。
     */
    private suspend fun runVerifiedAnswerWorkflow(
        models: ProcessingPipeline.ResolvedModels,
        capturedImages: CapturedImages,
        ctx: WorkflowContext,
        bankHit: QuestionBankHit?,
        docHits: List<DocumentHit>,
        query: String?,
        ocrOutput: OcrNodeOutput?,
        onAnswerDelta: suspend (String) -> Unit,
        onProgressEvent: suspend (ProcessingEvent) -> Unit
    ): AnswerWorkflowOutput {
        val candidates = mutableListOf<SourceAnswer>()
        bankHit?.let {
            candidates += bankCandidate(it)
            onProgressEvent(it.progressEvent())
        }
        val documentContext = expandedDocumentContext(docHits)
        if (!documentContext.isNullOrBlank()) {
            onProgressEvent(
                ProcessingEvent(
                    title = "文档知识库已引用",
                    detail = if (isAiAvailable(models)) {
                        "已把相关资料（${documentContext.length} 字）发给模型参考"
                    } else {
                        // 本地-only（AI 不可用）：不调模型，文案不出现“发给模型”。
                        "本地文档召回（${documentContext.length} 字），未联网"
                    }
                )
            )
        }
        var aiAnswer: String? = null
        if (isAiAvailable(models)) {
            onProgressEvent(
                ProcessingEvent(
                    title = "正在交叉验证",
                    detail = "已收集 ${candidates.size} 路答案，正在请模型作答"
                )
            )
            val answerNode = AnswerAgentNode(
                unifiedClient = unifiedClient,
                onAnswerDelta = onAnswerDelta
            )
            val answerResult = workflowRunner.runNode(
                answerNode,
                AnswerNodeInput(
                    capturedImages = capturedImages,
                    models = models,
                    ocrOutput = ocrOutput,
                    documentContext = documentContext
                ),
                ctx
            )
            aiAnswer = answerResult.output.answer
            if (!aiAnswer.isNullOrBlank()) candidates += aiCandidate(aiAnswer)
        }
        // 文档独立答案（判定分支优先，FIX11：题库未命中、门未满足、题型信号明确
        // 且有模型时用判定提示词调模型；解析失败回落 documentAnswer 现有流程）。
        documentCandidateWithJudgment(models, query, docHits, bankHit)?.let { candidates += it }
        // 额外 AI 模型各独立作答一次再投票：交叉核验总开关开启时，即使有题库/文档
        // 候选也参与；关闭时只在 AI-only（题库与文档都无候选）下调（省 token）。
        // 多模态直出无查询文本时也跳过
        // （问题只在图片里，额外模型不收图片，见 collectExtraAiCandidates 注释）。
        // AI 不可用（本地-only）时完全跳过：额外核验模型也是 API 模型，调它们会
        // 联网。主提供方为空时 selectExtraAiModels 本身不会崩溃（空安全比较），
        // 但解析到提供方的额外模型会发起网络调用，故在此做最小守卫。
        if (isAiAvailable(models)) {
            candidates += collectExtraAiCandidates(
                models = models,
                query = query,
                hasBankCandidate = bankHit != null,
                hasDocumentCandidate = docHits.isNotEmpty()
            )
        }
        val outcome = verifyCandidates(candidates)
        val recommendedText = outcome.verification.recommendedAnswerText
        if (aiAnswer.isNullOrBlank() && recommendedText.isNotBlank()) {
            // 无 AI 流式输出时（如只有题库 + 文档），把推荐答案推给悬浮窗实时显示。
            onAnswerDelta(recommendedText)
        }
        onProgressEvent(
            ProcessingEvent(
                title = "交叉验证完成",
                detail = verificationSummaryText(outcome.verification)
            )
        )
        return AnswerWorkflowOutput(
            capturedImages = capturedImages,
            ocrOutput = ocrOutput,
            answerOutput = AnswerNodeOutput(
                answer = recommendedText.ifBlank { aiAnswer.orEmpty() },
                messageTraceSummary = "verified"
            ),
            checkpoints = ctx.checkpoints(),
            verifiedAnswers = outcome.answers,
            verification = outcome.verification
        )
    }

    override suspend fun runAutomationWorkflow(
        models: ProcessingPipeline.ResolvedModels,
        capturedImages: CapturedImages,
        onOcrDelta: suspend (String) -> Unit,
        onThoughtDelta: suspend (String) -> Unit,
        onProgressEvent: suspend (ProcessingEvent) -> Unit
    ): AutomationWorkflowOutput {
        val ctx = WorkflowContext(workflowId = capturedImages.historyId)
        // 未配置任何 AI 且未配置 OCR 模型时，本地 OCR 兜底只为本地检索提供查询
        // 文本，不改变任何模型校验——配了任一 AI 模型但缺 OCR 配置时，下方守卫
        // 仍报原“请先在模型设置中配置 OCR 模型”错。兜底仅作用于本 OCR 步，步外
        // 逻辑（题库 / 文档检索、核查、AutomationAgentNode、模型校验）继续用原 models。
        val ocrModels = localOcrFallbackModels(models)
        // 与 runAnswerWorkflow 相同：OCR 路线必跑 OCR；多模态直出路线在
        // “AI 不可用且 OCR 走本地”时补跑一次，只为拿到查询文本做本地检索（不联网）。
        // AI 可用时 ocrOutput 保持 null（照旧发图），full 版且本地有可查数据时另跑
        // 本地 OCR 只取检索文本（见 multimodalLookupText），命中直接返回、不调 API。
        val ocrOutput = if (models.route == ProcessingRoute.OCR_THEN_LLM ||
            (models.route == ProcessingRoute.MULTIMODAL_DIRECT &&
                !isAiAvailable(models) && ocrModels.usingLocalOcr)
        ) {
            // 与 runAnswerWorkflow 相同：OCR 这步只需要 OCR 模型，
            // 题库 + 文档交叉验证不调模型也能完成，全量模型校验推迟到真正跑自动化模型前。
            if (!ocrModels.usingLocalOcr && (ocrModels.ocrProvider == null || ocrModels.ocrModel.isBlank())) {
                error("请先在模型设置中配置 OCR 模型")
            }
            val result = workflowRunner.runNode(
                OcrNode(unifiedClient = unifiedClient, localOcrManager = localOcrManager),
                OcrNodeInput(capturedImages = capturedImages, models = ocrModels),
                ctx
            )
            onOcrDelta(result.output.text)
            result.output
        } else {
            null
        }
        // 本地题库优先：与 runAnswerWorkflow 相同，命中直接把答案作为自动动作返回，不调 LLM。
        // 验证开启且命中分档为 FUZZY（模糊）时按 automationBankHitRoute 分流（见文件顶部纯函数）：
        // 无 AI 且文档有命中走本地题库 + 文档核验（不调模型，既有行为）；有 AI（文档有无命中
        // 均可）不直接返回，落到下方主模型作答路径，题库答案经 carriedBankHit 透传到核验后
        // 投票作独立候选（主模型与额外核验模型看不到题库答案）；其余情况——总开关关闭、
        // EXACT/CONTAINS 命中、无 AI 且文档无命中——直接返回题库动作。
        val lookupText = ocrOutput?.text
            ?: multimodalLookupText(models, capturedImages, ctx, onOcrDelta)
        val bankQuery = lookupText?.takeIf { it.isNotBlank() }
        val bankHit = lookupLocalQuestionBank(bankQuery)
        // 仅 FUZZY + 总开关开 + 有 AI 这一分支会把题库命中透传到下方核验后投票；
        // 其余流程走到这里时它为 null，核验候选收集语义与原先逐字一致。
        var carriedBankHit: QuestionBankHit? = null
        if (bankHit != null) {
            val docHits = lookupDocumentHits(bankQuery)
            when (automationBankHitRoute(
                verificationEnabled = verificationEnabled(),
                fuzzyMatch = bankHit.matchKind == QuestionBankMatchKind.FUZZY,
                documentHitsNonEmpty = docHits.isNotEmpty(),
                aiAvailable = isAiAvailable(models)
            )) {
                AutomationBankHitRoute.LOCAL_BANK_DOCUMENT_VERIFY -> {
                    val docCandidate = documentAnswer(models, bankQuery.orEmpty(), docHits)
                    val candidates = listOfNotNull(bankCandidate(bankHit), docCandidate)
                    if (candidates.size >= 2) {
                        val outcome = verifyCandidates(candidates)
                        val option = outcome.verification.recommendedOption
                        val action = if (option != null) actionForOption(option)
                        else bankHit.toAutomationResult().action
                        onProgressEvent(
                            ProcessingEvent(
                                title = "交叉验证完成",
                                detail = verificationSummaryText(outcome.verification)
                            )
                        )
                        onThoughtDelta("交叉验证：${verificationSummaryText(outcome.verification)}")
                        return AutomationWorkflowOutput(
                            capturedImages = capturedImages,
                            ocrOutput = ocrOutput,
                            automationOutput = AutomationNodeOutput(
                                automationResult = AutomationResult(
                                    thought = "交叉验证：${verificationSummaryText(outcome.verification)}",
                                    action = action
                                ),
                                toolTraceSummary = "verified_local_and_document"
                            ),
                            checkpoints = ctx.checkpoints(),
                            verifiedAnswers = outcome.answers,
                            verification = outcome.verification
                        )
                    }
                }
                AutomationBankHitRoute.MAIN_MODEL_THEN_VERIFY -> {
                    // 不直接返回题库答案：落到下方主模型（AutomationAgentNode）作答路径。
                    // 主模型输入只有 OCR 文本 / 截图，不含题库答案；文档有命中时文档上下文
                    // 照常随核验阶段文档候选的模型调用发送（documentCandidateWithJudgment），
                    // 文档候选也计入投票。
                    carriedBankHit = bankHit
                }
                AutomationBankHitRoute.DIRECT_BANK_RETURN -> {}
            }
            if (carriedBankHit == null) {
                val bankAutomationResult = bankHit.toAutomationResult()
                onProgressEvent(bankHit.progressEvent())
                onThoughtDelta(bankAutomationResult.thought)
                return AutomationWorkflowOutput(
                    capturedImages = capturedImages,
                    ocrOutput = ocrOutput,
                    automationOutput = AutomationNodeOutput(
                        automationResult = bankAutomationResult,
                        toolTraceSummary = "local_question_bank"
                    ),
                    checkpoints = ctx.checkpoints()
                )
            }
        }
        // 文档直接返回门（FIX10，快速通道；题库未命中时才看，与手动流程同一
        // 判断）：top 命中段覆盖一半以上查询 bigram 且能抽出选项时，跳过自动
        // 化模型与交叉验证，段落抽取结果直接定动作（不联网、不调模型）。
        val gateDocHits = lookupDocumentHits(bankQuery)
        documentDirectReturnCandidate(bankHit, gateDocHits)?.let { docCandidate ->
            return documentLocalAutomationReturn(
                docCandidate = docCandidate,
                capturedImages = capturedImages,
                ocrOutput = ocrOutput,
                ctx = ctx,
                onThoughtDelta = onThoughtDelta,
                onProgressEvent = onProgressEvent
            )
        }
        // 本地-only（AI 不可用）：题库未命中时不走模型。文档有命中时用段落抽取
        // 的本地答案直接定自动动作（不联网）；文档也无命中时报错，不做模型校验。
        // docHits 复用上方文档门的召回（同一查询文本、同一本地结果）。
        if (!isAiAvailable(models)) {
            val docCandidate = documentAnswer(models, bankQuery.orEmpty(), gateDocHits)
            if (docCandidate != null) {
                return documentLocalAutomationReturn(
                    docCandidate = docCandidate,
                    capturedImages = capturedImages,
                    ocrOutput = ocrOutput,
                    ctx = ctx,
                    onThoughtDelta = onThoughtDelta,
                    onProgressEvent = onProgressEvent
                )
            }
            error("本地题库和文档知识库中均未找到相关内容，且未配置 API 模型")
        }
        // 跑自动化模型前才验全量模型配置（题库命中 / 题库+文档验证已在前面处理完）。
        if (models.route == ProcessingRoute.OCR_THEN_LLM) {
            pipeline.validateOcrThenLlmModels(models)
        } else {
            pipeline.validateVisionModels(models)
        }
        val automationNode = AutomationAgentNode(
            unifiedClient = unifiedClient,
            onThoughtDelta = onThoughtDelta,
            onProgressEvent = onProgressEvent,
            // 联网搜索已下架：只挂自动作答工具，不挂搜索工具。
            toolsProvider = { automationAgentTools() }
        )
        val automationResult = workflowRunner.runNode(
            automationNode,
            AutomationNodeInput(
                capturedImages = capturedImages,
                models = models,
                ocrOutput = ocrOutput
            ),
            ctx
        )
        // 自动化模型跑完后再验证：题库 / 文档 / AI 三路收集后投票，复用
        // runAnswerWorkflow 的同一套 verifyCandidates（不另写投票）。
        // 查询文本优先用 OCR / 本地检索 OCR 文本；多模态直出没有文本时（lite，
        // 或本地无可查数据），用模型自己的思考复述当查询（思考里一般会复述题干，
        // 题库包含匹配、文档关键词召回都能用；AI 跑之前的文档召回仍按原样跳过）。
        var finalAutomationResult = automationResult.output.automationResult
        var verifiedAnswers: List<SourceAnswer> = emptyList()
        var verification: VerificationResult? = null
        val verifyEnabled = verificationEnabled()
        if (verifyEnabled) {
            val verificationQuery = bankQuery
                ?: finalAutomationResult.thought.takeIf { it.isNotBlank() }
            if (!verificationQuery.isNullOrBlank()) {
                // 多模态直出没有文本时用思考复述补查；OCR 路线前面已查过且未命中，重复查不到，不再查。
                // 例外：FUZZY + 总开关开 + 有 AI 分支透传的题库命中（carriedBankHit）在此作为独立
                // 候选计入投票——题库查询前面已做过，直接复用命中结果，不再查。
                val postBankHit = if (bankQuery == null) {
                    lookupLocalQuestionBank(verificationQuery)
                } else {
                    carriedBankHit
                }
                val docHits = lookupDocumentHits(verificationQuery)
                val candidates = mutableListOf<SourceAnswer>()
                postBankHit?.let { candidates += bankCandidate(it) }
                documentCandidateWithJudgment(models, verificationQuery, docHits, postBankHit)?.let { candidates += it }
                val aiText = finalAutomationResult.action?.text
                    ?: finalAutomationResult.thought
                // AI 那路的选项以工具调用的动作为准（多模态直出里就是上球字母），
                // 没动作时才从思考文本里抽。
                val aiOption = extractOption(finalAutomationResult.action?.text)
                    ?: extractOption(finalAutomationResult.thought)
                if (aiText.isNotBlank()) {
                    candidates += SourceAnswer(
                        source = VerificationSource.AI,
                        answerText = finalAutomationResult.thought.ifBlank { aiText },
                        option = aiOption,
                        confidence = AI_BASE_CONFIDENCE
                    )
                }
                // 额外 AI 模型各独立作答一次再投票：交叉核验总开关开启时，即使有题库/文档
                // 候选也参与；关闭时只在 AI-only（题库与文档都无候选）下调。
                // 放在主 AI 候选之后：AI 之间同分破平时按候选顺序取第一个，即主答案优先。
                candidates += collectExtraAiCandidates(
                    models = models,
                    query = verificationQuery,
                    hasBankCandidate = postBankHit != null,
                    hasDocumentCandidate = docHits.isNotEmpty()
                )
                if (candidates.size >= 2) {
                    val (verifiedResult, outcome) = verifiedAutomationResult(
                        verificationEnabled = verifyEnabled,
                        candidates = candidates,
                        original = finalAutomationResult
                    )
                    verifiedAnswers = outcome?.answers.orEmpty()
                    verification = outcome?.verification
                    if (outcome != null) {
                        if (verifiedResult.action != finalAutomationResult.action) {
                            finalAutomationResult = verifiedResult.copy(
                                thought = "交叉验证：${verificationSummaryText(outcome.verification)}"
                            )
                        }
                        onProgressEvent(
                            ProcessingEvent(
                                title = "交叉验证完成",
                                detail = verificationSummaryText(outcome.verification)
                            )
                        )
                    }
                }
            }
        }
        return AutomationWorkflowOutput(
            capturedImages = capturedImages,
            ocrOutput = ocrOutput,
            automationOutput = AutomationNodeOutput(
                automationResult = finalAutomationResult,
                toolTraceSummary = automationResult.output.toolTraceSummary
            ),
            checkpoints = ctx.checkpoints(),
            verifiedAnswers = verifiedAnswers,
            verification = verification
        )
    }

    override fun buildAnswerResult(
        base: ProcessingResult,
        models: ProcessingPipeline.ResolvedModels,
        output: AnswerWorkflowOutput,
        progressEvents: List<ProcessingEvent>
    ): ProcessingResult {
        val events = base.events.toMutableList()
        output.ocrOutput?.let {
            events += ProcessingEvent(title = "OCR 完成", detail = "已提取 ${it.text.length} 个字符")
        }
        events += progressEvents
        events += ProcessingEvent(title = "答案完成", detail = "已生成 ${output.answerOutput.answer.length} 个字符")
        // 交叉验证时主答案取推荐答案全文（buildAnswerResult 外的调用方只看 answer 字段）。
        val finalAnswer = output.verification?.recommendedAnswerText?.takeIf { it.isNotBlank() }
            ?: output.answerOutput.answer
        return base.copy(
            status = ProcessingStatus.SUCCESS,
            detail = "处理完成",
            extractedText = output.ocrOutput?.text ?: "",
            answer = finalAnswer,
            answerVersions = listOf(AnswerVersion(finalAnswer)),
            verifiedAnswers = output.verifiedAnswers,
            verification = output.verification,
            events = events,
            checkpoints = output.checkpoints.toProcessingCheckpointSummaries()
        )
    }

    override fun buildAutomationResult(
        base: ProcessingResult,
        models: ProcessingPipeline.ResolvedModels,
        output: AutomationWorkflowOutput,
        progressEvents: List<ProcessingEvent>
    ): Pair<AutomationActionRecord?, ProcessingResult> {
        val events = base.events.toMutableList()
        output.ocrOutput?.let {
            events += ProcessingEvent(title = "OCR 完成", detail = "已提取 ${it.text.length} 个字符")
        }
        events += progressEvents
        val action = output.automationOutput.automationResult.action
        events += if (action != null) {
            ProcessingEvent(
                title = "工具动作完成",
                detail = "${action.type}: ${action.text}"
            )
        } else {
            ProcessingEvent(
                title = "未收到有效工具调用",
                detail = "已保留模型原始输出"
            )
        }
        val result = base.copy(
            status = ProcessingStatus.SUCCESS,
            detail = "自动处理完成",
            extractedText = output.ocrOutput?.text.orEmpty(),
            answer = "",
            automationThought = output.automationOutput.automationResult.thought,
            automationAction = action,
            automationActionDelivery = if (action == null) {
                AutomationActionDelivery.COMPLETED
            } else {
                AutomationActionDelivery.PENDING
            },
            verifiedAnswers = output.verifiedAnswers,
            verification = output.verification,
            events = events,
            checkpoints = output.checkpoints.toProcessingCheckpointSummaries()
        )
        return action to result
    }
}
