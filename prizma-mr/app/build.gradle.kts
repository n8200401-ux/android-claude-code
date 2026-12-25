import java.net.URI
import java.security.MessageDigest

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
}

android {
    namespace = "dev.prizma.mr"
    compileSdk = 36

    defaultConfig {
        applicationId = "dev.prizma.mr"
        minSdk = 28
        targetSdk = 36
        versionCode = 3
        versionName = "1.1.1"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            // Приложение ставится файлом, не через магазин, поэтому хватает отладочной подписи.
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    splits {
        abi {
            isEnable = true
            reset()
            // Для эмулятора: -Pabi=x86_64. Для телефонов хватает двух остальных.
            include(*(findProperty("abi")?.toString()?.split(",") ?: listOf("arm64-v8a", "armeabi-v7a")).toTypedArray())
            isUniversalApk = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        buildConfig = true
    }

    androidResources {
        noCompress += "task"
    }

    // Снимки кистей общие с проверками ядра.
    sourceSets["test"].resources.srcDir("../core/src/test/resources")

    testOptions {
        unitTests.isIncludeAndroidResources = true
        unitTests.all {
            it.maxHeapSize = "1500m"
            it.maxParallelForks = 2
            // Папка для кадров, которые рисует стенд: -Pshots=/путь
            it.systemProperty("shots", findProperty("shots")?.toString() ?: layout.buildDirectory.dir("shots").get().asFile.path)
            it.systemProperty("robolectric.dependency.repo.url", "https://maven-central.storage-download.googleapis.com/maven2")
            it.systemProperty("robolectric.graphicsMode", "NATIVE")
            // Рисовать без экрана и видеокарты.
            it.environment("EGL_PLATFORM", "surfaceless")
            it.testLogging { showStandardStreams = true }
        }
    }

    lint {
        abortOnError = true
        warningsAsErrors = false
        disable += setOf("GradleDependency", "AndroidGradlePluginVersion", "NewerVersionAvailable", "OldTargetApi")
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
        allWarningsAsErrors.set(false)
    }
}

dependencies {
    implementation(project(":core"))
    implementation(libs.arcore)
    // Загрузчик моделей из Google Play не нужен, а с ним пришли бы автозапуск и фоновая служба.
    implementation(libs.mediapipe.vision) { exclude(group = "com.google.android.play") }

    // Стенд: приложение целиком рисует кадры на обычном компьютере, без телефона и эмулятора.
    testImplementation(kotlin("test-junit"))
    testImplementation(libs.robolectric)
    testImplementation(libs.lwjgl)
    testImplementation(libs.lwjgl.gles)
    testImplementation(libs.lwjgl.egl)
    testRuntimeOnly(variantOf(libs.lwjgl) { classifier("natives-linux") })
    testRuntimeOnly(variantOf(libs.lwjgl.gles) { classifier("natives-linux") })
}

/** Модель распознавания рук Google (Apache 2.0), 7,8 МБ. Скачивается один раз и сверяется с контрольной суммой. */
abstract class FetchHandModel : DefaultTask() {
    @get:OutputFile
    abstract val target: RegularFileProperty

    @TaskAction
    fun run() {
        val file = target.get().asFile
        if (file.exists() && sum(file) == SHA256) return
        file.parentFile.mkdirs()
        URI(URL).toURL().openStream().use { input -> file.outputStream().use { input.copyTo(it) } }
        check(sum(file) == SHA256) { file.delete(); "Модель рук скачалась с ошибкой, запусти сборку ещё раз" }
    }

    private fun sum(f: File) = MessageDigest.getInstance("SHA-256").digest(f.readBytes()).joinToString("") { "%02x".format(it) }

    companion object {
        const val URL = "https://storage.googleapis.com/mediapipe-models/hand_landmarker/hand_landmarker/float16/1/hand_landmarker.task"
        const val SHA256 = "fbc2a30080c3c557093b5ddfc334698132eb341044ccee322ccf8bcf3607cde1"
    }
}

val fetchHandModel by tasks.registering(FetchHandModel::class) {
    target.set(layout.projectDirectory.file("src/main/assets/hand_landmarker.task"))
}

tasks.named("preBuild") { dependsOn(fetchHandModel) }
