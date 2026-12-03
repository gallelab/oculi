import org.gradle.api.DefaultTask
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.tasks.InputDirectory
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import java.io.File

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.roborazzi)
    alias(libs.plugins.ksp)
}

abstract class SyncOculiDataAssetsTask : DefaultTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val checklistFile: RegularFileProperty

    @get:InputFile
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val licensesFile: RegularFileProperty

    @get:InputFile
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val mediaCreditsFile: RegularFileProperty

    @get:InputFile
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val audioCreditsFile: RegularFileProperty

    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val speciesDir: DirectoryProperty

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @TaskAction
    fun sync() {
        val outRoot = outputDir.get().asFile
        outRoot.deleteRecursively()
        outRoot.mkdirs()

        checklistFile.get().asFile.copyTo(File(outRoot, "checklist_valle.csv"), overwrite = true)
        licensesFile.get().asFile.copyTo(File(outRoot, "LICENSES.md"), overwrite = true)
        mediaCreditsFile.get().asFile.copyTo(File(outRoot, "media_credits.csv"), overwrite = true)
        audioCreditsFile.get().asFile.copyTo(File(outRoot, "audio_credits.csv"), overwrite = true)

        val outSpecies = File(outRoot, "species").apply { mkdirs() }
        speciesDir.get().asFile.listFiles { file ->
            file.isFile && file.extension.equals("md", ignoreCase = true)
        }?.forEach { mdFile ->
            mdFile.copyTo(File(outSpecies, mdFile.name), overwrite = true)
        }
    }
}

android {
    namespace = "org.gallelab.oculi"
    compileSdk = 35
    testBuildType = providers.gradleProperty("oculi.testBuildType").orElse("debug").get()

    defaultConfig {
        applicationId = "org.gallelab.oculi"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "0.1.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        ndk {
            val abiProp = providers.gradleProperty("oculi.abiFilters").orElse("arm64-v8a").get()
            abiFilters += abiProp.split(",").map { it.trim() }.filter { it.isNotEmpty() }
        }

        resourceConfigurations += listOf("es", "es-rCO", "en")
    }

    signingConfigs {
        getByName("debug") {
            val keystorePath = System.getenv("OCULI_DEBUG_KEYSTORE_PATH")
            if (!keystorePath.isNullOrBlank() && File(keystorePath).exists()) {
                storeFile = File(keystorePath)
                storePassword = System.getenv("OCULI_DEBUG_KEYSTORE_PASS") ?: "oculi-debug-pass"
                keyAlias = System.getenv("OCULI_DEBUG_KEY_ALIAS") ?: "oculi-debug"
                keyPassword = System.getenv("OCULI_DEBUG_KEY_PASS") ?: "oculi-debug-pass"
            }
        }
        create("release") {
            val keystorePath = System.getenv("OCULI_RELEASE_KEYSTORE_PATH")
            if (!keystorePath.isNullOrBlank() && File(keystorePath).exists()) {
                storeFile = File(keystorePath)
                storePassword = System.getenv("OCULI_RELEASE_KEYSTORE_PASS")
                keyAlias = System.getenv("OCULI_RELEASE_KEY_ALIAS")
                keyPassword = System.getenv("OCULI_RELEASE_KEY_PASS")
            }
        }
    }

    buildTypes {
        debug {
            signingConfig = signingConfigs.getByName("debug")
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            val relSigning = signingConfigs.getByName("release")
            signingConfig = if (relSigning.storeFile != null) relSigning else signingConfigs.getByName("debug")
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            testProguardFiles("proguard-rules.pro")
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

    packaging {
        jniLibs {
            useLegacyPackaging = false
        }
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }

    lint {
        abortOnError = true
        checkReleaseBuilds = false
        textReport = true
        textOutput = file("stdout")
        disable += setOf("GradleDependency", "NewerVersionAvailable")
    }

    testOptions {
        unitTests {
            isReturnDefaultValues = true
            isIncludeAndroidResources = true
        }
    }
}

androidComponents {
    onVariants { variant ->
        val taskName = "syncOculiDataAssets${variant.name.replaceFirstChar { it.uppercase() }}"
        val syncTask = tasks.register<SyncOculiDataAssetsTask>(taskName) {
            checklistFile.set(rootProject.layout.projectDirectory.file("data/checklist_valle.csv"))
            licensesFile.set(rootProject.layout.projectDirectory.file("LICENSES.md"))
            mediaCreditsFile.set(rootProject.layout.projectDirectory.file("data/media_credits.csv"))
            audioCreditsFile.set(rootProject.layout.projectDirectory.file("data/audio_credits.csv"))
            speciesDir.set(rootProject.layout.projectDirectory.dir("data/species"))
            outputDir.set(layout.buildDirectory.dir("generated/assets/oculiData/${variant.name}"))
        }
        variant.sources.assets?.addGeneratedSourceDirectory(
            syncTask,
            SyncOculiDataAssetsTask::outputDir,
        )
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
    implementation(libs.androidx.compose.material.icons.extended)
    implementation(libs.androidx.navigation.compose)
    debugImplementation(libs.androidx.compose.ui.tooling)
    debugImplementation(libs.androidx.compose.ui.test.manifest)

    implementation(libs.androidx.work.runtime.ktx)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.exifinterface)

    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)

    implementation(libs.androidx.camera.core)
    implementation(libs.androidx.camera.camera2)
    implementation(libs.androidx.camera.lifecycle)
    implementation(libs.androidx.camera.view)

    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)

    implementation(libs.onnxruntime.android)
    implementation(libs.maplibre.android)
    implementation(libs.okhttp)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.okhttp.mockwebserver)
    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.compose.ui.test.junit4)
    testImplementation(libs.robolectric)
    testImplementation(libs.roborazzi)
    testImplementation(libs.roborazzi.compose)
    testImplementation(libs.roborazzi.junit.rule)
    testImplementation(libs.androidx.room.testing)

    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test:rules:1.6.1")
    androidTestImplementation("androidx.test.uiautomator:uiautomator:2.3.0")
}

configurations.configureEach {
    resolutionStrategy.force("com.google.code.findbugs:jsr305:3.0.2")
}
