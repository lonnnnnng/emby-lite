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
        applicationId = "com.yellowgm.emby"
        minSdk = 26
        targetSdk = 36
        versionCode = 11
        versionName = "1.6.0"

        // Optional local defaults for the login form. Kept out of the repository:
        // set them in ~/.gradle/gradle.properties if you want the app to prefill your own server.
        buildConfigField(
            "String",
            "DEFAULT_SERVER",
            "\"${providers.gradleProperty("embyLiteDefaultServer").orNull.orEmpty()}\"",
        )
        buildConfigField(
            "String",
            "DEFAULT_USER",
            "\"${providers.gradleProperty("embyLiteDefaultUser").orNull.orEmpty()}\"",
        )
        buildConfigField(
            "String",
            "DEFAULT_PASSWORD",
            "\"${providers.gradleProperty("embyLiteDefaultPassword").orNull.orEmpty()}\"",
        )
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            signingConfig = signingConfigs.getByName("release").takeIf { it.storeFile != null }
                ?: signingConfigs.getByName("debug")
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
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
        buildConfig = true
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
    debugImplementation(libs.androidx.compose.ui.tooling)

    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.navigation.compose)

    implementation(libs.androidx.media3.exoplayer)
    implementation(libs.androidx.media3.exoplayer.hls)
    implementation(libs.androidx.media3.ui)

    implementation(libs.okhttp)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.coil.compose)
    implementation(libs.coil.network.okhttp)
}
