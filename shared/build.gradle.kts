import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.plugin.mpp.apple.XCFramework

plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.androidLibrary)
    alias(libs.plugins.composeMultiplatform)
    alias(libs.plugins.composeCompiler)
    alias(libs.plugins.kotlinSerialization)
    `maven-publish`
}

group = "com.example.kmpdemo"
version = "1.0.0"

kotlin {
    androidTarget {
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_17)
            // litertlm-android 0.18.0 的 Kotlin metadata 是 2.4.0，当前编译器是 2.2.21。
            freeCompilerArgs.add("-Xskip-metadata-version-check")
        }
        publishLibraryVariants("release")
    }

    // compileCommonMainKotlinMetadata 不走 androidTarget。classpath 上的 kotlin-stdlib 2.4.0 需要同样跳过 metadata 版本检查。
    targets.matching { it.name == "metadata" }.configureEach {
        compilations.configureEach {
            compileTaskProvider.configure {
                compilerOptions {
                    freeCompilerArgs.add("-Xskip-metadata-version-check")
                }
            }
        }
    }

    val xcf = XCFramework("Shared")
    listOf(iosArm64(), iosSimulatorArm64()).forEach { iosTarget ->
        iosTarget.binaries.framework {
            baseName = "Shared"
            isStatic = true
            xcf.add(this)
        }
    }

    sourceSets {
        commonMain.dependencies {
            implementation(compose.runtime)
            implementation(compose.foundation)
            implementation(compose.material3)
            implementation(compose.ui)
            implementation(compose.materialIconsExtended)
            implementation(libs.kotlinx.coroutines.core)
            implementation(libs.kotlinx.serialization.json)
            implementation(libs.ktor.client.core)
            implementation(libs.ktor.client.content.negotiation)
            implementation(libs.ktor.serialization.kotlinx.json)
        }
        commonTest.dependencies {
            implementation(libs.kotlin.test)
            implementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.10.2")
        }
        androidMain.dependencies {
            implementation(libs.androidx.activity.compose)
            implementation(libs.ktor.client.okhttp)
            implementation(libs.litertlm.android)
            implementation(libs.mlkit.genai.prompt)
        }
        iosMain.dependencies {
            implementation(libs.ktor.client.darwin)
        }
    }
    sourceSets.commonMain.dependencies {
        implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.11.0")
    }
}

android {
    namespace = "com.example.kmpdemo.shared"
    compileSdk = libs.versions.android.compileSdk.get().toInt()
    defaultConfig {
        minSdk = libs.versions.android.minSdk.get().toInt()
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    testOptions {
        unitTests.isReturnDefaultValues = true
    }
    sourceSets.getByName("main").assets.apply {
        srcDir(rootProject.layout.projectDirectory.dir("models"))
        include("*.litertlm")
    }
    androidResources {
        noCompress += "litertlm"
    }
}

publishing {
    publications.withType<MavenPublication>().configureEach {
        pom {
            name.set("kmp-demo shared")
            description.set("KMP shared logic + Compose UI module")
        }
    }
}

tasks.register<Copy>("publishXcframeworkToDist") {
    group = "kmp-demo"
    description = "把 Release XCFramework 拷到仓库 dist/，供 iosHost 按制品接入"
    dependsOn("assembleSharedReleaseXCFramework")
    from(layout.buildDirectory.dir("XCFrameworks/release"))
    into(rootProject.layout.projectDirectory.dir("dist"))
}
