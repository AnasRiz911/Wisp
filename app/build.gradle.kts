import java.util.Properties

plugins { id("com.android.application"); id("org.jetbrains.kotlin.android"); id("org.jetbrains.kotlin.plugin.compose") }

val v = Properties().apply { rootProject.file("version.properties").inputStream().use { load(it) } }
val (major, minor, patch) = listOf("major", "minor", "patch").map { v.getProperty(it).toInt() }
val abi = (findProperty("abi") as String?) ?: "arm64-v8a"

android {
    namespace = "me.anasrizz.wisp"
    compileSdk = 36
    defaultConfig {
        applicationId = "me.anasrizz.wisp"
        minSdk = 26
        targetSdk = 35
        versionCode = major * 10000 + minor * 100 + patch
        versionName = "$major.$minor.$patch"
        ndk { abiFilters += abi }
    }
    signingConfigs { create("release") {
        storeFile = rootProject.file("release.jks")
        storePassword = System.getenv("KEY_PASS")
        keyAlias = "wisp"
        keyPassword = System.getenv("KEY_PASS")
    } }
    buildTypes { release { signingConfig = signingConfigs.getByName("release") } }
    buildFeatures { buildConfig = true; compose = true }
    // The default pattern drops folders starting with "_", which removes uBlock Origin's _locales.
    androidResources { ignoreAssetsPattern = "!.svn:!.git:!.ds_store:!*.scc:.*:!CVS:!thumbs.db:!picasa.ini:!*~" }
    lint { checkReleaseBuilds = false }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
    packaging { jniLibs.useLegacyPackaging = true }
}

dependencies {
    // Pinned so that update patches stay small. Upgrade on purpose.
    implementation("org.mozilla.geckoview:geckoview-$abi:140.0.20250707120347")
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation(platform("androidx.compose:compose-bom:2025.10.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3:1.5.0-alpha13")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.compose.animation:animation")
    implementation("androidx.media3:media3-exoplayer:1.4.1")
    implementation("androidx.media3:media3-exoplayer-hls:1.4.1")
    implementation("androidx.media3:media3-exoplayer-dash:1.4.1")
    implementation("androidx.media3:media3-ui:1.4.1")
}

// Privacy guard: the build fails if the code ever starts logging, reading the clipboard, or asking for camera, microphone, location or similar permissions.
val privacyGuard = tasks.register("privacyGuard") {
    val sources = fileTree("src/main") { include("**/*.kt") }
    val manifest = file("src/main/AndroidManifest.xml")
    doLast {
        val bad = mutableListOf<String>()
        val banned = Regex("""\bLog\.[a-z]\(|android\.util\.Log\b|\bprintln\(|printStackTrace|getPrimaryClip|\bprimaryClip\b""")
        sources.forEach { f -> f.readLines().forEachIndexed { i, line -> if (banned.containsMatchIn(line)) bad += "${f.name}:${i + 1}: ${line.trim()}" } }
        val risky = Regex("""CAMERA|RECORD_AUDIO|LOCATION|CONTACTS|BODY_SENSORS|READ_PHONE|BLUETOOTH|STORAGE|READ_MEDIA|NEARBY""")
        manifest.readLines().forEachIndexed { i, line ->
            if (line.contains("<uses-permission") && risky.containsMatchIn(line) && !line.contains("tools:node=\"remove\"")) bad += "AndroidManifest.xml:${i + 1}: ${line.trim()}"
        }
        if (bad.isNotEmpty()) throw GradleException("Privacy guard failed:\n" + bad.joinToString("\n"))
    }
}
tasks.configureEach { if (name == "preBuild") dependsOn(privacyGuard) }
