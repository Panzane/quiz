plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "com.panzane.quiz"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.panzane.quiz"
        // Fonctionne d'Android 8 jusqu'aux versions récentes (Android 17 compris)
        minSdk = 26
        targetSdk = 35
        versionCode = 5
        versionName = "0.3.1"
        // Clé TMDB (catégorie « Film en 3 images »), hors du dépôt, dans ~/.gradle/gradle.properties
        buildConfigField("String", "TMDB_API_KEY", "\"${providers.gradleProperty("TMDB_API_KEY").orNull ?: ""}\"")
    }

    // Clé de signature hors du dépôt, dans ~/.gradle/gradle.properties
    // (ou variables ORG_GRADLE_PROJECT_*). Sans elle, la version release n'est pas signée.
    val releaseKeystore = providers.gradleProperty("PANZANEQUIZ_KEYSTORE").orNull
    signingConfigs {
        if (releaseKeystore != null) {
            create("release") {
                storeFile = file(releaseKeystore)
                storePassword = providers.gradleProperty("PANZANEQUIZ_KEYSTORE_PASSWORD").get()
                keyAlias = providers.gradleProperty("PANZANEQUIZ_KEY_ALIAS").get()
                keyPassword = providers.gradleProperty("PANZANEQUIZ_KEY_PASSWORD").get()
            }
        }
    }

    buildTypes {
        release {
            signingConfig = signingConfigs.findByName("release")
            isMinifyEnabled = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
}

// Fichiers produits : panzane-quiz-0.1.0-debug.apk, etc.
base {
    archivesName = "panzane-quiz-${android.defaultConfig.versionName}"
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.tooling.preview)
    implementation(libs.androidx.material3)
    debugImplementation(libs.androidx.ui.tooling)

    implementation(libs.kotlinx.serialization.json)
    implementation(libs.ktor.server.cio)
    implementation(libs.ktor.server.websockets)
    implementation(libs.zxing.core)
}
