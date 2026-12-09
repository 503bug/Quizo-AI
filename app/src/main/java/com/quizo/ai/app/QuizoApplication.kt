package com.quizo.ai.app

import android.app.Application
import android.content.Context
import android.content.Intent
import com.quizo.ai.core.debug.AppDebugLogStore
import com.quizo.ai.feature.overlay.OverlayDependencies
import com.quizo.ai.feature.overlay.OverlayDependenciesProvider
import com.quizo.ai.feature.overlay.window.AntiScreenshotHelper
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import ru.noties.jlatexmath.JLatexMathAndroid

internal class QuizoApplication : Application(), OverlayDependenciesProvider {
    internal lateinit var container: AppContainer
        private set
    override val overlayDependencies: OverlayDependencies
        get() = OverlayDependencies(
            settingsRepository = container.settingsRepository,
            solveOperations = container.workflow.operations,
            mainActivityIntent = ::mainActivityIntent
        )

    override fun onCreate() {
        super.onCreate()
        AntiScreenshotHelper.initialize()
        JLatexMathAndroid.init(this)
        // PDFBox Android 版必须先调 PDFBoxResourceLoader.init(context)，否则
        // GlyphList（glyphlist.txt）等类路径资源找不到，首次解析 PDF 时抛
        // ExceptionInInitializerError，此后 PDFTextStripper 类被标记失败，
        // 再解析只报 NoClassDefFoundError。初始化失败只记日志、不阻断启动，
        // extractPdf 里还有一次懒初始化兜底。
        runCatching { PDFBoxResourceLoader.init(this) }
            .onSuccess { AppDebugLogStore.i("QuizoApplication", "PDFBoxResourceLoader 初始化完成") }
            .onFailure { AppDebugLogStore.e("QuizoApplication", "PDFBoxResourceLoader 初始化失败", it) }
        container = AppContainer(applicationContext)
        instance = this
    }

    private fun mainActivityIntent(context: Context): Intent {
        return Intent(context, MainActivity::class.java)
    }

    companion object {
        lateinit var instance: QuizoApplication
            private set
    }
}
