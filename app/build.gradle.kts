plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Путь к релизному ключу: сначала переменная окружения (GitHub Actions),
// затем gradle.properties, затем локальный файл по умолчанию.
val releaseKeystorePath = System.getenv("KEYSTORE_PATH")
    ?: findProperty("KEYSTORE_PATH") as String?
    ?: "../release-key.jks"
val hasReleaseKey = file(releaseKeystorePath).exists()

android {
    namespace = "com.google.notes"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.google.notes"
        minSdk = 24
        targetSdk = 34
        versionCode = 32
        versionName = "8.4 (964644232)"
        ndk {
            abiFilters += listOf("arm64-v8a", "armeabi-v7a") // исправил arm6-v8a -> arm64-v8a
        }
    }

    signingConfigs {
        getByName("debug") {
            storeFile = file(releaseKeystorePath)
            storePassword = System.getenv("KEYSTORE_PASSWORD") ?: findProperty("KEYSTORE_PASSWORD") as String? ?: ""
            keyAlias = System.getenv("KEY_ALIAS") ?: findProperty("KEY_ALIAS") as String? ?: ""
            keyPassword = System.getenv("KEY_PASSWORD") ?: findProperty("KEY_PASSWORD") as String? ?: ""
        }

        // RELEASE: ключ из переменных окружения GitHub Actions либо из gradle.properties.
        create("release") {
            storeFile = file(releaseKeystorePath)
            storePassword = System.getenv("KEYSTORE_PASSWORD") ?: findProperty("KEYSTORE_PASSWORD") as String? ?: ""
            keyAlias = System.getenv("KEY_ALIAS") ?: findProperty("KEY_ALIAS") as String? ?: ""
            keyPassword = System.getenv("KEY_PASSWORD") ?: findProperty("KEY_PASSWORD") as String? ?: ""
        }
    }

    buildTypes {
        debug {
            isMinifyEnabled = false
            isShrinkResources = false
            isDebuggable = true
            signingConfig = signingConfigs.getByName("debug") // отдельный debug-ключ
        }
        release {
            isMinifyEnabled = false
            isShrinkResources = false
            // Подписываем только если ключ реально доступен, иначе сборка не упадёт.
            if (hasReleaseKey) {
                signingConfig = signingConfigs.getByName("release")
            }
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
        isCoreLibraryDesugaringEnabled = true
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }
}

dependencies {

    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs:2.0.4")

    implementation(platform("androidx.compose:compose-bom:2024.10.01"))

    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")

    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")

    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")

    debugImplementation("androidx.compose.ui:ui-tooling")

    // MapLibre
    implementation("org.maplibre.gl:android-sdk:11.7.0")
    implementation("org.maplibre.gl:android-plugin-annotation-v9:3.0.0")

    // GraphHopper 5.0 для оффлайн-роутинга
    implementation("com.graphhopper:graphhopper-core:5.0") {
        // Исключаем проблемные транзитивные зависимости
        exclude(group = "com.fasterxml.jackson.dataformat", module = "jackson-dataformat-xml")
    }

    // ВЕРСИИ, СОВМЕСТИМЫЕ С GraphHopper 5.0:
    implementation("org.slf4j:slf4j-android:1.7.36")
    implementation("net.sf.trove4j:trove4j:3.0.3")
    implementation("com.carrotsearch:hppc:0.7.3")  // ← ВАЖНО: 0.7.3, а не 0.9.1!
    implementation("com.fasterxml.jackson.core:jackson-databind:2.15.2")

    // Локальный сервер
    implementation("org.nanohttpd:nanohttpd:2.3.1")

    // OCR
    implementation("androidx.exifinterface:exifinterface:1.3.7")
    implementation("com.google.mlkit:text-recognition:16.0.1")

    // Google Play Services для GPS
    implementation("com.google.android.gms:play-services-location:21.3.0")

    // Coroutines для задач Google Play Services
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-play-services:1.7.3")
}