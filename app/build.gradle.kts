import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "com.yellowgm.emby"
    compileSdk = 36

    // long：Release 默认关闭 R8 optimizer，只保留 shrink/obfuscate 与资源压缩，避免播放器 Compose 字节码被横向合并。
    // long：-PembyLiteReleaseOptimize=true 仅用于受控对比，正式发布门禁继续要求关闭 optimizer。
    val optimizeRelease = providers.gradleProperty("embyLiteReleaseOptimize").orNull == "true"

    signingConfigs {
        create("release") {
            val storePath = providers.gradleProperty("embyLiteReleaseStoreFile").orNull
            if (!storePath.isNullOrBlank()) {
                storeFile = file(storePath)
                storePassword = providers.gradleProperty("embyLiteReleaseStorePassword").orNull
                keyAlias = providers.gradleProperty("embyLiteReleaseKeyAlias").orNull
                keyPassword = providers.gradleProperty("embyLiteReleaseKeyPassword").orNull
            }
        }
    }

    defaultConfig {
        applicationId = "com.lonnnnnng.emby"
        minSdk = 26
        targetSdk = 36
        versionCode = 65
        versionName = "1.35.10"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        testBuildType = "release"
        testProguardFile("proguard-test-rules.pro")
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            signingConfig = signingConfigs.getByName("release")
            proguardFiles(
                getDefaultProguardFile(
                    if (optimizeRelease) "proguard-android-optimize.txt" else "proguard-android.txt",
                ),
                "proguard-rules.pro",
            )
        }
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
    }

    packaging {
        resources.excludes += setOf("/META-INF/{AL2.0,LGPL2.1}", "/META-INF/DEPENDENCIES")
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
        freeCompilerArgs.add("-opt-in=kotlin.RequiresOptIn")
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons)
    implementation(libs.androidx.compose.material.icons.extended)
    debugImplementation(libs.androidx.compose.ui.tooling)

    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.navigation.compose)

    implementation(libs.androidx.media3.exoplayer)
    implementation(libs.androidx.media3.exoplayer.hls)
    implementation(libs.androidx.media3.datasource.okhttp)
    implementation(libs.androidx.media3.session)
    implementation(libs.androidx.media3.ui)
    implementation(libs.androidx.media)

    implementation(libs.okhttp)
    implementation(libs.okhttp.brotli)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.coil.compose)
    implementation(libs.coil.network.okhttp)

    testImplementation(libs.junit)
    testImplementation(libs.okhttp.mockwebserver)
    androidTestImplementation(libs.junit)
    androidTestImplementation(libs.androidx.test.runner)
    // long：Release instrumentation 会单独经过 R8，保留 AndroidX Test 使用的注解类，避免测试 APK 因缺失类型无法压缩。
    androidTestImplementation(libs.errorprone.annotations)
}
