# Add project specific ProGuard rules here.
# You can control the set of applied configuration files using the
# proguardFiles setting in build.gradle.
#
# For more details, see
#   http://developer.android.com/guide/developing/tools/proguard.html

# If your project uses WebView with JS, uncomment the following
# and specify the fully qualified class name to the JavaScript interface
# class:
#-keepclassmembers class fqcn.of.javascript.interface.for.webview {
#   public *;
#}

# Uncomment this to preserve the line number information for
# debugging stack traces.
#-keepattributes SourceFile,LineNumberTable

# If you keep the line number information, uncomment this to
# hide the original source file name.
#-renamesourcefileattribute SourceFile

# Compose and Kotlin serialization rely on generated/metadata-driven code.
-keepattributes KotlinMetadata,InnerClasses,EnclosingMethod,Signature
-keep class kotlinx.serialization.** { *; }
-keep class **$$serializer { *; }

# Preserve Android Log calls in release builds for remote troubleshooting.
-keep class android.util.Log { *; }

# JLaTeXMath relies on reflection for environment/macro dispatch (matrix, bmatrix, etc.).
-keep class org.scilab.forge.jlatexmath.** { *; }
-keep class ru.noties.jlatexmath.** { *; }

# Shizuku user service is instantiated out-of-process and must keep stable names.
-keep class com.quizo.ai.platform.capture.shizuku.ShizukuShellService {
    public <init>();
    public *;
}
-keep class com.quizo.ai.platform.capture.shizuku.IShizukuShellService { *; }
-keep class com.quizo.ai.platform.capture.shizuku.IShizukuShellService$Stub { *; }
-keep class com.quizo.ai.platform.capture.shizuku.IShizukuShellService$Stub$Proxy { *; }

# LSPosed HiddenApiBypass - relies on Unsafe and reflection, must not be obfuscated
-keep class org.lsposed.hiddenapibypass.** { *; }
-dontwarn org.lsposed.hiddenapibypass.**

# R8 缺失类：POI 的传递依赖（log4j、curvesapi）引用了 Android 上没有的类
# （OSGi、aQute、java.awt），这些引用在运行时不会走到，加 dontwarn 让 R8 放行。
# 但 log4j 本身要完整保留：DataFormatter 的类初始化会跑 LogManager，
# ServiceLoader 找 Provider 是运行时按名加载，R8 静态分析看不到，误删会导致
# DataFormatter 初始化失败、进而整个题库文件类被标记失败（NoClassDefFoundError）。
-keep class org.apache.logging.log4j.** { *; }
-dontwarn aQute.bnd.annotation.**
-dontwarn org.osgi.framework.**
-dontwarn org.apache.logging.log4j.**
-dontwarn com.graphbuilder.**
-dontwarn java.awt.**

# Apache POI (本地题库 Excel 导入/模板导出) - XML 解析与反射较多，保留核心类。
-keep class org.apache.poi.** { *; }
-keep class org.apache.xmlbeans.** { *; }
-keep class schemasMicrosoftComOfficeOffice.** { *; }
-keep class org.openxmlformats.schemas.** { *; }
# POI 运行时依赖：部分类只在运行时经反射/间接引用，R8 可达性分析可能误删。
-keep class org.apache.commons.io.** { *; }
-keep class org.apache.commons.compress.** { *; }
-keep class org.apache.commons.collections4.** { *; }
-keep class com.zaxxer.sparsebitset.** { *; }
# 本地题库：导入/导出入口类，防 R8 误删导致真机上报 ClassNotFound。
-keep class com.quizo.ai.core.data.questionbank.** { *; }
-dontwarn org.apache.poi.**
-dontwarn org.apache.xmlbeans.**
-dontwarn org.openxmlformats.**
-dontwarn org.apache.commons.compress.**
-dontwarn com.zaxxer.sparsebitset.**

# 文档知识库：PDFBox Android 版（tom-roush）与旧版 Word（poi-scratchpad）。
# PDFBox 用反射与 ServiceLoader 找字体/解析器，R8 静态分析看不到，整体保留。
# 根因记录（2026-12-03 真机日志）：PDF 上传失败 GlyphList
# 'com/tom_roush/pdfbox/resources/glyphlist/glyphlist.txt' not found →
# ExceptionInInitializerError，之后 PDFTextStripper 只报 NoClassDefFoundError。
# 该资源是类路径资源，R8/资源收缩都无法按名保留，修复靠运行时初始化：
# QuizoApplication.onCreate 调 PDFBoxResourceLoader.init(context)，
# extractPdf 前再做一次幂等懒初始化兜底；这里的 -keep 只防类被混淆/删除。
-keep class com.tom_roush.pdfbox.util.PDFBoxResourceLoader { *; }
-keep class com.tom_roush.pdfbox.** { *; }
-keep class com.tom_roush.fontbox.** { *; }
-keep class com.tom_roush.harmony.** { *; }
-keep class com.quizo.ai.core.data.document.** { *; }
-dontwarn com.tom_roush.**
-dontwarn org.apache.poi.hwpf.**
