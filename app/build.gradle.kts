import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.roborazzi)
}

// Screenshot baselines live next to the tests so reviewers can see visual changes in a diff.
// Record: ./gradlew :app:recordRoborazziDebug   Verify: ./gradlew :app:verifyRoborazziDebug
roborazzi {
    outputDir.set(layout.projectDirectory.dir("src/test/screenshots"))
}

android {
    namespace = "id.monev.widget"
    compileSdk = 35

    defaultConfig {
        applicationId = "id.monev.widget"
        minSdk = 26
        targetSdk = 35
        // First public release is 0.1.0. versionCode keeps counting up from the earlier 1.0.x builds (4), because
        // Android refuses to install a lower code over a higher one.
        versionCode = 10
        versionName = "0.2.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        val donationApiBase = (project.findProperty("MONEV_DONATION_API_BASE") as String?)
            ?.trim()
            .orEmpty()
            .ifEmpty { "https://monevwidget-donation.workers.dev" }
        val ed25519PublicKeyB64 = (project.findProperty("MONEV_ED25519_PUBLIC_KEY_B64") as String?)
            ?.trim()
            .orEmpty()

        // Tracking Teman needs the backend routes to be deployed. Off by default so a release can ship without them.
        val buddyEnabled = (project.findProperty("MONEV_BUDDY_ENABLED") as String?)?.trim().equals("true", ignoreCase = true)

        // Where the app looks for a newer release and the only address prefix it will download an APK from.
        // Overridable so a test build can point at a local server; a normal build always uses GitHub.
        val updateApiUrl = (project.findProperty("MONEV_UPDATE_API_URL") as String?)
            ?.trim()
            .orEmpty()
            .ifEmpty { "https://api.github.com/repos/monevwidget/MonevWidget/releases/latest" }
        val updateDownloadPrefix = (project.findProperty("MONEV_UPDATE_DOWNLOAD_PREFIX") as String?)
            ?.trim()
            .orEmpty()
            .ifEmpty { "https://github.com/monevwidget/MonevWidget/releases/download/" }

        buildConfigField("boolean", "BUDDY_ENABLED", buddyEnabled.toString())
        buildConfigField("String", "UPDATE_API_URL", "\"${updateApiUrl.replace("\"", "\\\"")}\"")
        buildConfigField("String", "UPDATE_DOWNLOAD_PREFIX", "\"${updateDownloadPrefix.replace("\"", "\\\"")}\"")
        buildConfigField("String", "DONATION_API_BASE", "\"${donationApiBase.replace("\"", "\\\"")}\"")
        buildConfigField("String", "ED25519_PUBLIC_KEY_B64", "\"${ed25519PublicKeyB64.replace("\"", "\\\"")}\"")
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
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
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }

    testOptions {
        unitTests {
            isReturnDefaultValues = true
            // Robolectric needs merged resources to render Compose screens in screenshot tests.
            isIncludeAndroidResources = true
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.core)

    implementation(libs.androidx.glance.appwidget)
    implementation(libs.androidx.glance.material3)

    implementation(libs.lottie.compose)
    implementation(libs.okhttp)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.android)

    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.security.crypto)
    implementation(libs.androidx.work.runtime.ktx)
    implementation(libs.tink.android)
    implementation(libs.zxing.core)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.okhttp.mockwebserver)
    testImplementation(libs.androidx.work.testing)
    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.compose.ui.test.junit4)
    testImplementation(libs.robolectric)
    testImplementation(libs.roborazzi)
    testImplementation(libs.roborazzi.compose)
    testImplementation(libs.roborazzi.junit.rule)

    debugImplementation(libs.androidx.compose.ui.tooling)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}
