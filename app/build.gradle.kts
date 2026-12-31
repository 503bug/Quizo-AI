import java.io.FileInputStream
import java.util.Properties

val keystorePropertiesFile = rootProject.file("keystore.properties")
val keystoreProperties = Properties().apply {
    if (keystorePropertiesFile.exists()) {
        load(FileInputStream(keystorePropertiesFile))
    }
}

fun gradleStringProperty(name: String, envName: String? = null, default: String = ""): String {
    return providers.gradleProperty(name).orNull
        ?: envName?.let(System::getenv)
        ?: default
}

fun gradleBooleanProperty(name: String, envName: String? = null, default: Boolean): Boolean {
    val raw = gradleStringProperty(name, envName, default.toString())
    return raw.equals("true", ignoreCase = true)
}

fun quoteBuildConfig(value: String): String = buildString {
    append('"')
    value.forEach { ch ->
        when (ch) {
            '\\' -> append("\\\\")
            '"' -> append("\\\"")
            '\n' -> append("\\n")
            '\r' -> append("\\r")
            '\t' -> append("\\t")
            else -> append(ch)
        }
    }
    append('"')
}

val showDebugLogs = gradleBooleanProperty(
    name = "quizoShowDebugLogs",
    envName = "QUIZO_SHOW_DEBUG_LOGS",
    default = false
)
val verboseLlmLogs = gradleBooleanProperty(
    name = "quizoVerboseLlmLogs",
    envName = "QUIZO_VERBOSE_LLM_LOGS",
    default = false
)
plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "com.quizo.ai"
    compileSdk {
        version = release(36)
    }

    defaultConfig {
        applicationId = "com.quizo.ai"
        minSdk = 26
        targetSdk = 35

        // 不需要版本号：之前没填 versionName，打出来的包在系统应用信息里显示 null。
        // 这里给空字符串，系统里版本号一栏就是空白，不显示 null，也不显示具体版本。
        versionCode = 1
        versionName = ""

        buildConfigField("boolean", "SHOW_DEBUG_LOGS", showDebugLogs.toString())
        buildConfigField("boolean", "VERBOSE_LLM_LOGS", verboseLlmLogs.toString())

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    flavorDimensions += "edition"
    productFlavors {
        create("full") {
            dimension = "edition"
            buildConfigField("boolean", "HAS_MLKIT", "true")
        }
        create("lite") {
            dimension = "edition"
            buildConfigField("boolean", "HAS_MLKIT", "false")
        }
    }

    androidResources {
        localeFilters += "zh"
    }

    if (keystorePropertiesFile.exists()) {
        signingConfigs {
            create("release") {
                storeFile = file(keystoreProperties["storeFile"] as String)
                storePassword = keystoreProperties["storePassword"] as String
                keyAlias = keystoreProperties["keyAlias"] as String
                keyPassword = keystoreProperties["keyPassword"] as String
            }
        }
    }

    buildTypes {
        debug {
            // 成品 debug 包也做瘦身，和 release 用同一套混淆/瘦身规则
            // （R8 可能误删反射调用的代码，装机后先完整试一遍：作答、转写、题库、账号通道）。
            // debug 包默认开调试日志：设置 → 调试日志里能看到关键流程与报错，方便定位问题。
            buildConfigField("boolean", "SHOW_DEBUG_LOGS", "true")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            if (keystorePropertiesFile.exists()) {
                signingConfig = signingConfigs.getByName("release")
            }
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    splits {
        abi {
            isEnable = true
            reset()
            include("arm64-v8a", "armeabi-v7a")
            isUniversalApk = false
        }
    }

    compileOptions {
        isCoreLibraryDesugaringEnabled = true
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    kotlinOptions {
        jvmTarget = "11"
    }
    buildFeatures {
        compose = true
        aidl = true
        buildConfig = true
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
            // BouncyCastle 的后量子密码（PQC）参数表：Picnic/SIKE 算法用的 .properties，
            // 只有实例化那些算法时才加载，App 从不用（PDFBox 只用它的 ASN.1 与常规加解密）。
            // 约 4MB，直接从包里排除。
            excludes += "org/bouncycastle/pqc/**"
        }
    }
}

dependencies {
    coreLibraryDesugaring(libs.desugar.jdk.libs)
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.okhttp.sse)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.ktx)
    implementation(libs.androidx.lifecycle.service)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.savedstate)
    implementation(libs.androidx.datastore.preferences)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.material.icons.extended)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.jetbrains.markdown)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.play.services)
    implementation(libs.okhttp)
    implementation(libs.coil.compose)
    implementation(libs.jlatexmath)
    implementation(libs.jlatexmath.font.greek)
    implementation(libs.jlatexmath.font.cyrillic)
    implementation(libs.shizuku.api)
    implementation(libs.shizuku.provider)
    implementation(libs.hiddenapibypass)
    implementation(libs.poi.ooxml)
    implementation(libs.poi.scratchpad)
    implementation(libs.pdfbox.android)
    "fullImplementation"(libs.mlkit.text.recognition.chinese)
    testImplementation(libs.junit)
    testImplementation(libs.mockwebserver)
    testImplementation(libs.kotlinx.coroutines.test)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    debugImplementation(libs.androidx.compose.ui.tooling)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}
