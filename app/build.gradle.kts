plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
}

android {
    namespace = "com.plenara.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.plenara.app"
        minSdk = 26
        targetSdk = 35
        versionCode = 39
        versionName = "0.19.0"
    }

    // Fixed signing (v0.13.1): credentials come from the environment only
    // (CI secrets -> env, never committed). When any value is missing the
    // release signing config is simply not created and builds fall back to
    // the default debug signature instead of failing.
    signingConfigs {
        val keystorePath = System.getenv("KEYSTORE_PATH")
        val keystorePassword = System.getenv("KEYSTORE_PASSWORD")
        val keyAlias = System.getenv("KEY_ALIAS")
        val keyPassword = System.getenv("KEY_PASSWORD")
        if (!keystorePath.isNullOrBlank() && !keystorePassword.isNullOrBlank() &&
            !keyAlias.isNullOrBlank() && !keyPassword.isNullOrBlank()
        ) {
            create("release") {
                storeFile = file(keystorePath)
                storeType = "PKCS12"
                storePassword = keystorePassword
                this.keyAlias = keyAlias
                this.keyPassword = keyPassword
            }
        }
    }

    buildTypes {
        // v0.7.0 PERF: the shipped debug APK is R8-minified + resource-shrunk
        // (still debuggable / debug-signed, signing unchanged). Rules are
        // deliberately conservative; see proguard-rules.pro.
        debug {
            // Ship the debug APK with the fixed release signature when the
            // signing env is present; otherwise keep the debug signature.
            signingConfigs.findByName("release")?.let { signingConfig = it }
            isMinifyEnabled = true
            isShrinkResources = true
            isDebuggable = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
        release {
            signingConfigs.findByName("release")?.let { signingConfig = it }
            isMinifyEnabled = false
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
    }
    lint {
        abortOnError = true
        // Compose stability lint: Map state holders are read-only snapshots here.
        disable += "UnstableCollections"
        // produceState producers assign value = null first; lint still flags it.
        disable += "ProduceStateDoesNotAssignValue"
        warningsAsErrors = false
        checkReleaseBuilds = false
        // Baseline only when present: generate it once with
        // `gradle :app:updateLintBaseline` and commit app/lint-baseline.xml;
        // until then lint reports all existing issues (errors fail the
        // build, warnings do not). Guarded so a missing file is not an error.
        val lintBaseline = file("lint-baseline.xml")
        if (lintBaseline.exists()) {
            baseline = lintBaseline
        }
    }
    testOptions {
        unitTests {
            // android.* stubs return default values instead of throwing
            // "Stub!". Note org.json is still the stub implementation and
            // will NOT parse/serialize for real; use Robolectric (real
            // android-all, including org.json) for JSON-dependent logic.
            isReturnDefaultValues = true
            // Robolectric needs merged resources/manifest on the unit-test
            // classpath (also enables Compose screenshot tests).
            isIncludeAndroidResources = true
        }
    }
    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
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
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.okhttp)
    // Feed periodic background generation (v0.19.0).
    implementation("androidx.work:work-runtime-ktx:2.9.1")
    implementation(libs.kotlinx.coroutines.android)
    testImplementation("junit:junit:4.13.2")
    // Robolectric 4.14.1: compatible with AGP 8.7 / Kotlin 2.0 / SDK 35.
    // Runs Android-framework code (incl. real org.json) on the JVM.
    testImplementation("org.robolectric:robolectric:4.14.1")
    testImplementation(platform(libs.androidx.compose.bom))
    // Version aligned by the Compose BOM above; for Compose UI/screenshot
    // tests under Robolectric.
    testImplementation("androidx.compose.ui:ui-test-junit4")
    // ApplicationProvider for Robolectric tests (not guaranteed transitive).
    testImplementation("androidx.test:core:1.6.1")
    // ComponentActivity host for createComposeRule screenshot tests.
    debugImplementation("androidx.compose.ui:ui-test-manifest")
    // Android CLI `android preview` renders @Preview from the debug variant
    // classpath; ui-tooling must be present there (debug only, not in APK
    // release). Version aligned by the Compose BOM above.
    debugImplementation(libs.androidx.compose.ui.tooling)
}
