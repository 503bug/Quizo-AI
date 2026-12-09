package com.quizo.ai.solve.model

import com.quizo.ai.core.model.QuotedFragment

internal sealed interface ConversationIntent {
    data class NewTurn(val prompt: String, val quotedFragments: List<QuotedFragment> = emptyList()) : ConversationIntent
    data object RegenerateLatest : ConversationIntent
}
