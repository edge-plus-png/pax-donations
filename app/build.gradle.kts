plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.kapt")
}

val debugApplicationIdSuffix = providers.gradleProperty("donationsApplicationIdSuffix").orNull ?: ".debug"
val debugVersionNameSuffix = providers.gradleProperty("donationsDebugVersionNameSuffix").orNull ?: "-debug"
val releaseStoreFilePath = providers.gradleProperty("donationsReleaseStoreFile").orNull
    ?: System.getenv("DONATIONS_RELEASE_STORE_FILE")
val releaseStorePassword = providers.gradleProperty("donationsReleaseStorePassword").orNull
    ?: System.getenv("DONATIONS_RELEASE_STORE_PASSWORD")
val releaseKeyAlias = providers.gradleProperty("donationsReleaseKeyAlias").orNull
    ?: System.getenv("DONATIONS_RELEASE_KEY_ALIAS")
val releaseKeyPassword = providers.gradleProperty("donationsReleaseKeyPassword").orNull
    ?: System.getenv("DONATIONS_RELEASE_KEY_PASSWORD")
val hasReleaseSigning =
    !releaseStoreFilePath.isNullOrBlank() &&
        !releaseStorePassword.isNullOrBlank() &&
        !releaseKeyAlias.isNullOrBlank() &&
        !releaseKeyPassword.isNullOrBlank()

android {
    namespace = "uk.edge.donations"
    compileSdk = 35

    defaultConfig {
        applicationId = "uk.edge.donations"
        minSdk = 24
        targetSdk = 35
        versionCode = 9
        versionName = "1.0.8"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        vectorDrawables {
            useSupportLibrary = true
        }
    }

    signingConfigs {
        if (hasReleaseSigning) {
            create("release") {
                storeFile = file(requireNotNull(releaseStoreFilePath))
                storePassword = releaseStorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
            }
        }
    }

    buildTypes {
        release {
            // PAX runtime and POSitive SDK classes are loaded dynamically across
            // app and device boundaries. Keep the release build unminified to
            // avoid brittle runtime failures in production on terminal hardware.
            isMinifyEnabled = false
            if (hasReleaseSigning) {
                signingConfig = signingConfigs.getByName("release")
            }
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
        debug {
            if (debugApplicationIdSuffix.isNotEmpty()) {
                applicationIdSuffix = debugApplicationIdSuffix
            }
            if (debugVersionNameSuffix.isNotEmpty()) {
                versionNameSuffix = debugVersionNameSuffix
            }
        }
    }

    compileOptions {
        isCoreLibraryDesugaringEnabled = true
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        viewBinding = true
    }

    packaging {
        jniLibs {
            useLegacyPackaging = true
        }
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

dependencies {
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs:2.1.4")
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.android.material:material:1.12.0")
    implementation("androidx.constraintlayout:constraintlayout:2.2.1")
    implementation("androidx.activity:activity-ktx:1.10.1")
    implementation("androidx.fragment:fragment-ktx:1.8.6")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-ktx:2.8.7")
    implementation("androidx.navigation:navigation-fragment-ktx:2.8.9")
    implementation("androidx.navigation:navigation-ui-ktx:2.8.9")
    implementation("androidx.datastore:datastore-preferences:1.1.1")
    implementation("androidx.room:room-runtime:2.6.1")
    implementation("androidx.room:room-ktx:2.6.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
    implementation("org.nanohttpd:nanohttpd:2.3.1")
    implementation("com.journeyapps:zxing-android-embedded:4.3.0")
    implementation(files("libs/NeptuneLiteApi_V3.24.00_20210519.jar"))
    debugImplementation(files("libs/libpositive-0.01.20.4807-debug.aar"))
    releaseImplementation(files("libs/libpositive-0.01.20.4807-release.aar"))
    kapt("androidx.room:room-compiler:2.6.1")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.8.1")
    testImplementation("androidx.room:room-testing:2.6.1")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test.espresso:espresso-core:3.6.1")
}

kapt {
    correctErrorTypes = true
}
