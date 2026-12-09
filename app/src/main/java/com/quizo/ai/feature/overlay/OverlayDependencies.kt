package com.quizo.ai.feature.overlay

import android.content.Context
import android.content.Intent
import com.quizo.ai.core.data.SettingsRepository
import com.quizo.ai.solve.application.SolveOperations

internal data class OverlayDependencies(
    val settingsRepository: SettingsRepository,
    val solveOperations: SolveOperations,
    val mainActivityIntent: (Context) -> Intent
)

internal interface OverlayDependenciesProvider {
    val overlayDependencies: OverlayDependencies
}
