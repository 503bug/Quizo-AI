package com.quizo.ai.solve.application

import com.quizo.ai.core.data.AppSettings
import com.quizo.ai.core.data.ModelProviderConfig
import com.quizo.ai.core.data.ModelSelection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class SolveOperationsTest {
    private val textProvider = ModelProviderConfig(id = "text-provider", name = "Text", chatModel = "text-model")
    private val visionProvider = ModelProviderConfig(id = "vision-provider", name = "Vision", chatModel = "vision-model")
    private val conversationProvider = ModelProviderConfig(id = "conversation-provider", name = "Conversation", chatModel = "legacy-conversation-model")
    private val providers = listOf(textProvider, visionProvider, conversationProvider)

    private val overrideSelection = ModelSelection("conversation-provider", "conversation-model")

    @Test
    fun conversationModel_overridesTargetProviderAndSwitchesSelection() {
        val settings = AppSettings(
            providers = providers,
            selectedProviderId = "text-provider"
        )

        val updated = settings.withConversationModel(overrideSelection)

        assertEquals("conversation-provider", updated.selectedProviderId)
        assertEquals("conversation-model", updated.providers.single { it.id == "conversation-provider" }.chatModel)
        assertEquals("text-model", updated.providers.single { it.id == "text-provider" }.chatModel)
        assertEquals("vision-model", updated.providers.single { it.id == "vision-provider" }.chatModel)
    }

    @Test
    fun conversationModel_overridesChatModelOfAlreadySelectedProvider() {
        val settings = AppSettings(
            providers = providers,
            selectedProviderId = "conversation-provider"
        )

        val updated = settings.withConversationModel(overrideSelection)

        assertEquals("conversation-provider", updated.selectedProviderId)
        assertEquals("conversation-model", updated.providers.single { it.id == "conversation-provider" }.chatModel)
        assertEquals("text-model", updated.providers.single { it.id == "text-provider" }.chatModel)
        assertEquals("vision-model", updated.providers.single { it.id == "vision-provider" }.chatModel)
    }

    @Test
    fun conversationModel_nullSelection_returnsSameSettings() {
        val settings = AppSettings(
            providers = providers,
            selectedProviderId = "text-provider"
        )

        val updated = settings.withConversationModel(null)

        assertSame(settings, updated)
        assertEquals("text-provider", updated.selectedProviderId)
        assertEquals(providers, updated.providers)
    }
}
