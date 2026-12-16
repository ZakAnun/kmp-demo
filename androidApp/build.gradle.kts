import java.util.Properties
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.androidApplication)
    alias(libs.plugins.kotlinAndroid)
    alias(libs.plugins.composeCompiler)
}

val localProperties = Properties().apply {
    val file = rootProject.file("local.properties")
    if (file.exists()) file.inputStream().use { load(it) }
}

// 环境变量优先。CI 会把 Secret 设成空字符串，这时不要回落到本机 local.properties。
fun deepSeekApiKey(): String {
    val fromEnv = System.getenv("DEEPSEEK_API_KEY")
    return if (fromEnv != null) fromEnv else localProperties.getProperty("deepseek.apiKey", "")
}

fun javaStringLiteral(value: String): String = buildString {
    append('"')
    value.forEach { ch ->
        when {
            ch == '\\' || ch == '"' -> append('\\').append(ch)
            ch == '\n' -> append("\\n")
            ch == '\r' -> append("\\r")
            ch.code < 0x20 -> append("\\u${ch.code.toString(16).padStart(4, '0')}")
            else -> append(ch)
        }
    }
    append('"')
}

val releaseStore = System.getenv("ANDROID_KEYSTORE_FILE").orEmpty()

android {
    namespace = "com.example.kmpdemo"
    compileSdk = libs.versions.android.compileSdk.get().toInt()

    defaultConfig {
        applicationId = "com.example.kmpdemo"
        minSdk = libs.versions.android.minSdk.get().toInt()
        targetSdk = libs.versions.android.targetSdk.get().toInt()
        versionCode = System.getenv("RELEASE_CODE")?.toIntOrNull() ?: 1
        versionName = System.getenv("RELEASE_VERSION")?.takeIf { it.isNotBlank() } ?: "1.0"
        buildConfigField(
            "String",
            "DEEPSEEK_API_KEY",
            javaStringLiteral(deepSeekApiKey()),
        )
    }
    if (releaseStore.isNotBlank()) {
        signingConfigs {
            create("ciRelease") {
                storeFile = rootProject.file(releaseStore)
                storePassword = System.getenv("ANDROID_KEYSTORE_PASSWORD").orEmpty()
                keyAlias = System.getenv("ANDROID_KEY_ALIAS").orEmpty()
                keyPassword = System.getenv("ANDROID_KEY_PASSWORD")?.takeIf { it.isNotBlank() }
                    ?: System.getenv("ANDROID_KEYSTORE_PASSWORD").orEmpty()
            }
        }
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildTypes {
        getByName("release") {
            isMinifyEnabled = false
            if (releaseStore.isNotBlank()) {
                signingConfig = signingConfigs.getByName("ciRelease")
            }
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
        // shared 的 litertlm 传递依赖带有 Kotlin 2.4 metadata，应用模块编译器仍是 2.2.21。
        freeCompilerArgs.add("-Xskip-metadata-version-check")
    }
}

dependencies {
    implementation(projects.shared)
    implementation(libs.androidx.activity.compose)
}
