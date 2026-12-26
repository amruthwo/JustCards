// SPDX-License-Identifier: GPL-3.0-or-later
import java.util.Properties
import javax.inject.Inject

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

// Release signing: keystore.properties (git-ignored, local) or environment variables (CI, from GitHub
// secrets). Without either, release builds use the shared debug key so local builds still install.
val keyProps = Properties().apply {
    rootProject.file("keystore.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) }
}
fun secret(name: String, env: String): String? = keyProps.getProperty(name) ?: System.getenv(env)
val releaseStore = secret("storeFile", "JUSTCARDS_KEYSTORE_PATH")

android {
    namespace = "io.github.amruthwo.justcards"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }

    defaultConfig {
        applicationId = providers.gradleProperty("justcards.applicationId").get()
        minSdk = 29
        targetSdk = 37
        versionCode = providers.gradleProperty("justcards.versionCode").get().toInt()
        versionName = providers.gradleProperty("justcards.versionName").get()
        buildConfigField("String", "GITHUB_REPO", "\"${providers.gradleProperty("justcards.githubRepo").get()}\"")
    }

    signingConfigs {
        // Shared debug key (committed on purpose; not secret) so debug builds from any machine install over each other.
        getByName("debug") {
            storeFile = file("debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
        if (releaseStore != null) create("release") {
            storeFile = file(releaseStore.replaceFirst("~", System.getProperty("user.home")))
            storePassword = secret("storePassword", "JUSTCARDS_KEYSTORE_PASSWORD")
            keyAlias = secret("keyAlias", "JUSTCARDS_KEY_ALIAS")
            keyPassword = secret("keyPassword", "JUSTCARDS_KEY_PASSWORD")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
        }
        // For trying things on a phone: as fast as a release (a debug build draws about three times slower), installed
        // in the debug app's place with its data, signed with the shared debug key.
        create("preview") {
            initWith(getByName("release"))
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-preview"
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += "release"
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
        resources.excludes += listOf("/META-INF/{AL2.0,LGPL2.1}", "/META-INF/INDEX.LIST", "/META-INF/io.netty.versions.properties")
    }

    // No Google-only encrypted dependency metadata in the APK.
    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }
}

// The web client (assets/web/) so the host can serve it to browsers, and the shared design files (assets/design/).
abstract class CopyAppAssets @Inject constructor(private val fs: FileSystemOperations) : DefaultTask() {
    @get:InputFiles abstract val web: ConfigurableFileCollection
    @get:InputFiles abstract val design: ConfigurableFileCollection
    @get:OutputDirectory abstract val outputDir: DirectoryProperty

    @TaskAction
    fun run() {
        fs.sync {
            into(outputDir)
            from(web) { into("web") }
            from(design) { into("design") }
        }
    }
}

val copyAppAssets = tasks.register<CopyAppAssets>("copyAppAssets") {
    web.from(project(":web").tasks.named("bundle"))
    design.from(rootProject.fileTree("design") { include("*.json") })
    outputDir.set(layout.buildDirectory.dir("generated/appAssets"))
}

androidComponents {
    onVariants { variant ->
        variant.sources.assets?.addGeneratedSourceDirectory(copyAppAssets, CopyAppAssets::outputDir)
    }
}

kotlin {
    compilerOptions {
        optIn.addAll(
            "androidx.compose.material3.ExperimentalMaterial3Api",
            "androidx.compose.material3.ExperimentalMaterial3ExpressiveApi",
        )
    }
}

dependencies {
    implementation(project(":core"))
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.compose.material3)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.ktor.server.cio)
    implementation(libs.ktor.server.websockets)
    implementation(libs.ktor.client.cio)
    implementation(libs.zxing.core)
    debugImplementation(libs.compose.ui.tooling)
    testImplementation(libs.junit)
}
