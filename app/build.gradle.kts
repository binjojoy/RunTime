plugins {
    alias(libs.plugins.android.application)
}

val localOsmBaseUrl = providers.gradleProperty("runtimeLocalOsmBaseUrl").orElse("").get()
val localOsmBaseUrlLiteral = "\"${localOsmBaseUrl.replace("\\", "\\\\").replace("\"", "\\\"")}\""

android {
    namespace = "com.titandev.runtime"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "com.titandev.runtime"
        minSdk = 24
        targetSdk = 36
        versionCode = 19
        versionName = "0.4.0-alpha"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        javaCompileOptions {
            annotationProcessorOptions {
                arguments += mapOf("room.schemaLocation" to "$projectDir/schemas")
            }
        }
    }

    buildTypes {
        debug {
            // Optional local mock OSM endpoint override for testing; empty in normal builds.
            buildConfigField("String", "LOCAL_OSM_BASE_URL", localOsmBaseUrlLiteral)
        }
        release {
            buildConfigField("String", "LOCAL_OSM_BASE_URL", "\"\"")
            optimization {
                enable = true
                packageScope = setOf("androidx.**")
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
        isCoreLibraryDesugaringEnabled = true
    }

    buildFeatures {
        viewBinding = true
        buildConfig = true
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

dependencies {
    coreLibraryDesugaring(libs.desugar.jdk.libs)

    implementation(libs.appcompat)
    implementation(libs.androidx.core)
    implementation(libs.core.splashscreen)
    implementation(libs.material)
    implementation(libs.constraintlayout)
    implementation(libs.recyclerview)
    implementation(libs.lifecycle.viewmodel)
    implementation(libs.lifecycle.livedata)

    implementation(libs.room.runtime)
    annotationProcessor(libs.room.compiler)

    implementation(libs.play.services.location)
    implementation(libs.okhttp)
    implementation(libs.gson)

    testImplementation(libs.junit)
    androidTestImplementation(libs.ext.junit)
    androidTestImplementation(libs.espresso.core)
}