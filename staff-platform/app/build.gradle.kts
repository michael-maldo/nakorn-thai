import java.net.URI

plugins {
    alias(libs.plugins.android.application)
}

val staffApiBaseUrl = providers.gradleProperty("apiBaseUrl")
    .getOrElse("https://nakorn-thai.tech-labs.dev/")
val staffApiUri = URI(staffApiBaseUrl)
require(staffApiUri.scheme == "https" && staffApiUri.host != null &&
    staffApiUri.userInfo == null && staffApiUri.query == null &&
    staffApiUri.fragment == null && staffApiBaseUrl.endsWith("/")) {
    "apiBaseUrl must be an HTTPS URL without credentials/query and with a trailing slash"
}

android {
    namespace = "dev.techlabs.staffplatform"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "dev.techlabs.staffplatform"
        minSdk = 26
        targetSdk = 37
        versionCode = 1
        versionName = "1.0"

        testInstrumentationRunner = "dev.techlabs.staffplatform.auth.StaffPlatformTestRunner"
        buildConfigField("String", "API_BASE_URL", "\"" + staffApiBaseUrl + "\"")
    }

    buildTypes {
        release {
            optimization {
                enable = true
                packageScope = setOf("androidx.**", "kotlin.**", "kotlinx.**")
            }
        }
    }
    buildFeatures {
        viewBinding = true
        buildConfig = true
    }
    compileOptions {
        isCoreLibraryDesugaringEnabled = true
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
}

dependencies {
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs:2.1.5")
    implementation(libs.activity.ktx)
    implementation(libs.appcompat)
    implementation(libs.constraintlayout)
    implementation(libs.material)
    implementation("com.google.code.gson:gson:2.13.2")
    implementation("com.squareup.retrofit2:retrofit:2.11.0")
    implementation("com.squareup.retrofit2:converter-gson:2.11.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    testImplementation("com.squareup.okhttp3:mockwebserver:4.12.0")

    // AndroidX Lifecycle - MVVM
    implementation(libs.lifecycle.viewmodel)
    implementation(libs.lifecycle.livedata)


    testImplementation(libs.junit)
    androidTestImplementation(libs.espresso.core)
    androidTestImplementation(libs.ext.junit)
}