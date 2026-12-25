import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

val gitCommitCount = providers.exec {
    commandLine("git", "rev-list", "--count", "HEAD")
    isIgnoreExitValue = true
}.standardOutput.asText.map { it.trim().ifEmpty { "1" } }.orElse("1")

// The commit date, not today: two builds of one commit get the same version name.
val gitCommitDate = providers.exec {
    commandLine("git", "log", "-1", "--format=%cs")
    isIgnoreExitValue = true
}.standardOutput.asText.map { it.trim().ifEmpty { "unknown" } }.orElse("unknown")

val gitShortSha = providers.exec {
    commandLine("git", "rev-parse", "--short", "HEAD")
    isIgnoreExitValue = true
}.standardOutput.asText.map { it.trim().ifEmpty { "dev" } }.orElse("dev")

android {
    namespace = "no.synth.batterymon"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }

    signingConfigs {
        getByName("debug") {
            // CI runners are ephemeral, so AGP would make a new debug key on every run and a CI
            // APK would not install over the last one. Local builds set nothing and keep
            // ~/.android/debug.keystore.
            val store = System.getenv("DEBUG_STORE_FILE")?.takeIf { it.isNotBlank() }?.let { rootProject.file(it) }
            if (store != null) {
                val password = System.getenv("DEBUG_STORE_PASSWORD")
                val alias = System.getenv("DEBUG_KEY_ALIAS")
                val aliasPassword = System.getenv("DEBUG_KEY_PASSWORD")
                check(store.exists() && !password.isNullOrBlank() && !alias.isNullOrBlank() && !aliasPassword.isNullOrBlank()) {
                    "DEBUG_STORE_FILE is set, so DEBUG_STORE_PASSWORD, DEBUG_KEY_ALIAS and DEBUG_KEY_PASSWORD must be too"
                }
                storeFile = store
                storePassword = password
                keyAlias = alias
                keyPassword = aliasPassword
            }
        }
        create("release") {
            val local = Properties()
            rootProject.file("local.properties").takeIf { it.exists() }?.inputStream()?.use(local::load)
            fun setting(name: String) = System.getenv(name)?.takeIf { it.isNotBlank() } ?: local.getProperty(name)

            val store = setting("SIGNING_STORE_FILE")?.let { rootProject.file(it) }
            val password = setting("SIGNING_STORE_PASSWORD")
            val alias = setting("SIGNING_KEY_ALIAS")
            val aliasPassword = setting("SIGNING_KEY_PASSWORD")
            val complete = store?.exists() == true && !password.isNullOrBlank() && !alias.isNullOrBlank() &&
                !aliasPassword.isNullOrBlank()
            // In CI a release must be signed: an unsigned bundle would only fail later, at the Play upload.
            val releaseTask = gradle.startParameter.taskNames.any { "Release" in it }
            check(complete || System.getenv("CI") == null || !releaseTask) {
                "Release signing is incomplete: set SIGNING_STORE_FILE, SIGNING_STORE_PASSWORD, " +
                    "SIGNING_KEY_ALIAS and SIGNING_KEY_PASSWORD"
            }
            if (complete) {
                storeFile = store
                storePassword = password
                keyAlias = alias
                keyPassword = aliasPassword
            }
        }
    }

    defaultConfig {
        applicationId = "no.synth.batterymon"
        minSdk = 33
        targetSdk = 37
        val commitCount = gitCommitCount.get()
        versionCode = commitCount.toIntOrNull() ?: 1
        versionName = "$commitCount.${gitShortSha.get()} ${gitCommitDate.get()}"
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            signingConfig = signingConfigs.getByName("debug")
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            signingConfig = signingConfigs.getByName("release")
        }
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }
    testOptions {
        unitTests.isReturnDefaultValues = true
        unitTests.all { test ->
            test.testLogging { events("passed", "failed", "skipped") }
        }
    }
}

// Installs and launches on one device: ANDROID_SERIAL, else the first USB device, else any device.
tasks.register("runDebug") {
    group = "install"
    dependsOn("assembleDebug")
    val adbPath = androidComponents.sdkComponents.adb.map { it.asFile.path }
    val apk = layout.buildDirectory.file("outputs/apk/debug/app-debug.apk")
    val serialEnv = providers.environmentVariable("ANDROID_SERIAL")
    doLast {
        fun adb(vararg args: String) = ProcessBuilder(adbPath.get(), *args).redirectErrorStream(true).start()
            .run { inputStream.bufferedReader().readText().also { check(waitFor() == 0) { it } } }
        val devices = adb("devices", "-l").lines().filter { " device " in it }
        val serial = serialEnv.orNull
            ?: (devices.find { "usb:" in it } ?: devices.firstOrNull() ?: error("No device")).substringBefore(" ")
        adb("-s", serial, "install", "-r", "-d", apk.get().asFile.path)
        adb("-s", serial, "shell", "am", "start", "-n", "no.synth.batterymon.debug/no.synth.batterymon.MainActivity")
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.tooling.preview)
    implementation(libs.androidx.material3)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.glance.appwidget)
    implementation(libs.androidx.glance.material3)
    implementation(libs.androidx.work.runtime)
    implementation(libs.timber)
    debugImplementation(libs.androidx.ui.tooling)

    testImplementation(libs.junit)
}
