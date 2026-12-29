import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "com.cineo.tv"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.cineo.tv"
        minSdk = 24
        targetSdk = 35
        versionCode = (project.findProperty("appVersionCode") as String?)?.toIntOrNull() ?: 1
        versionName = (project.findProperty("appVersionName") as String?) ?: "1.0.0"
    }

    signingConfigs {
        val localSigningFile = rootProject.file("../monkeyballztv-signing/monkeyballztv-signing.properties")
        val localProps = Properties().apply {
            if (localSigningFile.exists()) localSigningFile.inputStream().use { load(it) }
        }
        val ksPath = (System.getenv("SIGNING_KEYSTORE_PATH") ?: localProps.getProperty("storeFile"))?.trim()
        if (!ksPath.isNullOrBlank() && file(ksPath).exists()) {
            create("release") {
                storeFile = file(ksPath)
                storePassword = (System.getenv("SIGNING_KEYSTORE_PASSWORD") ?: localProps.getProperty("storePassword"))?.trim()
                keyAlias = (System.getenv("SIGNING_KEY_ALIAS") ?: localProps.getProperty("keyAlias"))?.trim()
                keyPassword = (System.getenv("SIGNING_KEY_PASSWORD") ?: localProps.getProperty("keyPassword"))?.trim()
            }
            println("app-tv: using persistent release keystore $ksPath")
        }
    }

    buildTypes {
        getByName("debug") {
            signingConfigs.findByName("release")?.let { signingConfig = it }
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            // Use persistent release keystore when configured; fall back to debug key so APKs stay installable.
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
    }

    buildFeatures {
        compose = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }
}

composeCompiler {
    stabilityConfigurationFile = rootProject.layout.projectDirectory.file("compose_compiler_config.conf")
    if (project.findProperty("composeCompilerReports") == "true") {
        reportsDestination = layout.buildDirectory.dir("compose_compiler")
        metricsDestination = layout.buildDirectory.dir("compose_compiler")
    }
}

dependencies {
    implementation(project(":core:model"))
    implementation(project(":core:xtream"))
    implementation(project(":core:metadata"))
    implementation(project(":core:data"))
    implementation(project(":core:player"))

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.navigation.compose)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)
    implementation(libs.coil.compose)
    implementation(libs.zxing.core)
    implementation(libs.kotlinx.coroutines.android)
}
