plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

fun prop(name: String): String = providers.gradleProperty("citylink.$name").get()

android {
    namespace = "tv.citylink.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "tv.citylink.app"
        minSdk = 26
        targetSdk = 34
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        versionCode = prop("versionCode").toInt()
        versionName = prop("versionName")
        buildConfigField("String", "SERVER_URL", "\"${prop("serverUrl")}\"")
    }

    signingConfigs {
        create("citylink") {
            storeFile = rootProject.file(prop("keystore"))
            storePassword = prop("keystorePassword")
            keyAlias = prop("keyAlias")
            keyPassword = prop("keyPassword")
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".native"
            signingConfig = signingConfigs.getByName("citylink")
        }
        release {
            // -Pcitylink.appIdSuffix=.r8test — поставить release рядом с основной установкой (проверка R8)
            providers.gradleProperty("citylink.appIdSuffix").orNull?.let { applicationIdSuffix = it }
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName("citylink")
        }
    }

    // server — клиент сервера CityLinkTV (как было); standalone — автономное приложение
    // (локальная SQLite + скрейпер karelia.pro), ставится рядом: tv.citylink.app.local.
    flavorDimensions += "backend"
    productFlavors {
        create("server") {
            dimension = "backend"
            isDefault = true
        }
        create("standalone") {
            dimension = "backend"
            applicationIdSuffix = ".local"
            versionCode = prop("local.versionCode").toInt()
            versionName = prop("local.versionName")
        }
    }

    packaging {
        // Local uses LibVLC for live TV on ARM TVs and set-top boxes. x86 keeps ExoPlayer.
        jniLibs.excludes += setOf(
            "lib/x86/libvlc.so", "lib/x86/libvlcjni.so",
            "lib/x86_64/libvlc.so", "lib/x86_64/libvlcjni.so",
        )
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
        freeCompilerArgs += listOf(
            "-opt-in=androidx.compose.ui.ExperimentalComposeUiApi",
            "-opt-in=androidx.compose.foundation.ExperimentalFoundationApi",
            "-opt-in=androidx.tv.material3.ExperimentalTvMaterial3Api",
        )
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.foundation)
    implementation(libs.compose.material.icons)
    implementation(libs.compose.ui.tooling.preview)
    debugImplementation(libs.compose.ui.tooling)
    implementation(libs.tv.material)
    implementation(libs.lifecycle.viewmodel.compose)
    implementation(libs.lifecycle.runtime.compose)
    implementation(libs.lifecycle.service)
    implementation(libs.navigation.compose)
    implementation(libs.media3.exoplayer)
    implementation(libs.media3.exoplayer.hls)
    implementation(libs.media3.session)
    implementation(libs.media3.ui)
    implementation(libs.media3.datasource.okhttp)
    implementation(libs.jlayer)
    implementation(libs.coil.compose)
    implementation(libs.coil.network.okhttp)
    implementation(libs.okhttp)
    implementation(libs.retrofit)
    implementation(libs.retrofit.serialization)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.datastore.preferences)
    implementation(libs.profileinstaller)

    "standaloneImplementation"(libs.libvlc)
    "standaloneImplementation"(libs.jsoup)
    "standaloneImplementation"(libs.pdfbox)
    "standaloneImplementation"(libs.zxing)
    "standaloneImplementation"(libs.sqlite)
    "standaloneImplementation"(libs.sqlite.bundled)
    "standaloneImplementation"(libs.lifecycle.process)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.okhttp.mockwebserver)
    androidTestImplementation(platform(libs.compose.bom))
    androidTestImplementation(libs.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.test.runner)
    debugImplementation(libs.compose.ui.test.manifest)
    // JVM-тесты standalone гоняют настоящую SQLite через JDBC-адаптер к SQLiteDriver
    "testStandaloneImplementation"(libs.sqlite.jdbc)
}

// Имя на лаунчере: флейвор + β для debug (обе пары ставятся рядом).
androidComponents {
    onVariants { variant ->
        val local = variant.productFlavors.any { it.second == "standalone" }
        val name = (if (local) "CityLinkTV Local" else "CityLinkTV") +
            (if (variant.buildType == "debug") " β" else "")
        variant.resValues.put(
            variant.makeResValueKey("string", "app_name"),
            com.android.build.api.variant.ResValue(name),
        )
    }
}
