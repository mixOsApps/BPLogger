import java.util.Properties
import java.io.FileInputStream

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
}


val localProperties = Properties()
val localPropertiesFile = rootProject.file("local.properties")
if (localPropertiesFile.exists()) {
    localProperties.load(FileInputStream(localPropertiesFile))
}

android {
    namespace = "com.bplogger.app"
    compileSdk { version = release(37) { minorApiLevel = 2 } }

    // Only register the release signing config when local.properties actually points at a
    // readable keystore, so clones/CI without the key can still run `assembleDebug` and `lint`.
    val releaseKeystore = localProperties.getProperty("KEYSTORE_FILE")?.let { file(it) }
    val canSignRelease = releaseKeystore?.exists() == true

    signingConfigs {
        if (canSignRelease) {
            create("release") {
                storeFile = releaseKeystore
                storePassword = localProperties.getProperty("KEYSTORE_PASSWORD")
                keyAlias = localProperties.getProperty("KEY_ALIAS")
                keyPassword = localProperties.getProperty("KEY_PASSWORD")
            }
        }
    }

    defaultConfig {
        applicationId = "com.bplogger.app"
        minSdk = 26
        targetSdk = 37
        versionCode = 17
        versionName = "2.3.0"
        // -PtestVersionCode=99 builds the "newer" APK for the update drills; normal builds use the lines above.
        (project.findProperty("testVersionCode") as String?)?.toInt()?.let { versionCode = it }
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        // Credential Manager's Google sign-in needs an OAuth *Web* client ID; the Android
        // OAuth client that backs AuthorizationClient is not enough on its own. Keep it out
        // of version control by putting GOOGLE_WEB_CLIENT_ID=<id> in local.properties.
        buildConfigField(
            "String",
            "GOOGLE_WEB_CLIENT_ID",
            "\"" + localProperties.getProperty("GOOGLE_WEB_CLIENT_ID").orEmpty() + "\""
        )
        
        // Test feed for the update drills: only from -PupdateTestFeed=<url> on the command line; a plain build leaves it empty.
        buildConfigField("String", "UPDATE_FEED_URL", "\"" + (project.findProperty("updateTestFeed") as String?).orEmpty() + "\"")

        // Room schema export location
        ksp {
            arg("room.schemaLocation", "$projectDir/schemas")
        }
    }



    buildTypes {
        getByName("release") {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            // Regression guard: without this the release APK/AAB comes out unsigned.
            if (canSignRelease) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
        getByName("debug") {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
        }
    }

    lint {
        abortOnError = true
        checkDependencies = true
        checkReleaseBuilds = true
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }

    // MigrationTestHelper loads the exported Room schemas from the test APK's assets.
    sourceSets.getByName("androidTest") {
        assets.directories.add("$projectDir/schemas")
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    // Play requires an App Bundle; keep every split on so per-device downloads stay small.
    bundle {
        language { enableSplit = true }
        density { enableSplit = true }
        abi { enableSplit = true }
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
            excludes += "META-INF/DEPENDENCIES"
            excludes += "META-INF/LICENSE"
            excludes += "META-INF/LICENSE.txt"
            excludes += "META-INF/NOTICE"
            excludes += "META-INF/NOTICE.txt"
            excludes += "META-INF/INDEX.LIST"
            excludes += "META-INF/*.kotlin_module"
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    constraints {
        // room-testing parses the exported schemas with kotlinx-serialization and is compiled
        // against 1.8.x, where GeneratedSerializer.typeParametersSerializers() has a default
        // implementation. AGP's consistent resolution pins the androidTest classpath to whatever
        // the app resolves, and lifecycle drags in 1.7.3 — which declares that method abstract,
        // so every MigrationTest dies with AbstractMethodError. Raise the floor here.
        implementation(libs.kotlinx.serialization.core)
    }

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)

    // Compose
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.graphics)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.compose.material3)
    implementation(libs.compose.material.icons)
    debugImplementation(libs.compose.ui.tooling)
    implementation(libs.compose.animation)
    // Navigation
    implementation(libs.navigation.compose)

    // Room
    implementation(libs.room.runtime)
    implementation(libs.room.ktx)
    ksp(libs.room.compiler)

    // CameraX
    implementation(libs.camera.camera2)
    implementation(libs.camera.lifecycle)
    implementation(libs.camera.view)

    // ML Kit OCR (Play-delivered model, see libs.versions.toml)
    implementation(libs.mlkit.text.recognition)

    // Glance Widget
    implementation(libs.glance.appwidget)
    implementation(libs.glance.material3)

    // WorkManager
    implementation(libs.work.runtime.ktx)

    // Charts
    implementation(libs.vico.compose.m3)

    // Ships the baseline profile AGP generates
    implementation(libs.androidx.profileinstaller)

    // Google auth and Sheets API
    implementation(libs.androidx.credentials)
    implementation(libs.androidx.credentials.play.services.auth)
    implementation(libs.google.identity.googleid)
    implementation(libs.google.play.services.auth)
    implementation(libs.google.api.client.android) {
        exclude(group = "org.apache.httpcomponents")
    }
    implementation(libs.google.api.services.sheets) {
        exclude(group = "org.apache.httpcomponents")
    }
    implementation(libs.google.http.client.gson)
    implementation(libs.google.http.client.android)

    // Coroutines
    implementation(libs.coroutines.android)

    // DataStore
    implementation(libs.datastore.preferences)

    // Unit tests
    testImplementation(libs.junit)
    testImplementation(libs.coroutines.test)

    // Instrumented tests
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.espresso.core)
    androidTestImplementation(platform(libs.compose.bom))
    androidTestImplementation(libs.compose.ui.test.junit4)
    androidTestImplementation(libs.room.testing)
    androidTestImplementation(libs.work.testing)
    debugImplementation(libs.compose.ui.test.manifest)
}
