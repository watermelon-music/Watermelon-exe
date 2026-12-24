import java.net.URI
import java.security.MessageDigest

plugins {
    kotlin("jvm") version "1.9.23"
    kotlin("plugin.serialization") version "1.9.23"
    id("org.jetbrains.compose") version "1.6.10"
}

group = "com.watermelon.music"
// A release build takes its version from the tag (v1.2.1 -> 1.2.1).
val appVersion = System.getenv("APP_VERSION")?.trim()?.removePrefix("v")?.ifBlank { null } ?: "1.2.1"
version = appVersion

repositories {
    google()
    mavenCentral()
    maven("https://maven.pkg.jetbrains.space/public/p/compose/dev")
    maven("https://jitpack.io")
}

dependencies {
    implementation(compose.desktop.currentOs)
    implementation(compose.material)
    implementation(compose.materialIconsExtended)
    implementation(compose.ui)
    implementation(compose.foundation)
    
    // Coroutines
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.8.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-swing:1.8.0")
    
    // Networking
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    
    // Supabase & Ktor (for Desktop JVM)
    implementation("io.github.jan-tennert.supabase:gotrue-kt:2.1.4")
    implementation("io.github.jan-tennert.supabase:postgrest-kt:2.1.4")
    implementation("io.ktor:ktor-client-cio:2.3.8")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.6.2")
    
    // Coil (Image Loading)
    implementation("io.coil-kt.coil3:coil-compose:3.0.0-rc01")
    implementation("io.coil-kt.coil3:coil-network-okhttp:3.0.0-rc01")

    // JavaFX for Audio Playback
    implementation("org.openjfx:javafx-base:17.0.2:win")
    implementation("org.openjfx:javafx-graphics:17.0.2:win")
    implementation("org.openjfx:javafx-media:17.0.2:win")
    
    // NewPipe Extraction
    implementation("com.github.TeamNewPipe:NewPipeExtractor:v0.27.2")
    
    // Writes lyrics from other scripts in English letters
    implementation("com.ibm.icu:icu4j:75.1")

    // JSON
    implementation("org.json:json:20231013")

    testImplementation(kotlin("test-junit"))
}

// NewPipe is built with a newer Kotlin than this project. The code is compiled against this project's own
// standard library; the running app gets the newer one, which older code works with.
listOf("compileClasspath", "testCompileClasspath").forEach { name ->
    configurations.named(name) {
        resolutionStrategy.eachDependency {
            if (requested.group == "org.jetbrains.kotlin" && requested.name.startsWith("kotlin-stdlib")) useVersion("1.9.23")
        }
    }
}
kotlin { compilerOptions { freeCompilerArgs.add("-Xskip-metadata-version-check") } }

// The official yt-dlp program fetches the songs. It goes into the installer, so users need nothing else.
val ytDlpVersion = "2026.12.12"
val ytDlpSha256 = "4ecf269cf8d492df9a1e5c8b52658a2b531bb18cb7739045229707fa3d8c76b6"
val bundledTools = layout.buildDirectory.dir("bundled-tools")

val fetchYtDlp by tasks.registering {
    val target = bundledTools.map { it.file("windows/yt-dlp.exe") }
    val url = "https://github.com/yt-dlp/yt-dlp/releases/download/$ytDlpVersion/yt-dlp.exe"
    val expected = ytDlpSha256
    inputs.property("sha256", expected)
    outputs.file(target)
    doLast {
        val file = target.get().asFile
        file.parentFile.mkdirs()
        val bytes = URI(url).toURL().openStream().use { it.readBytes() }
        val actual = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
        check(actual == expected) { "yt-dlp.exe is not the expected file" }
        file.writeBytes(bytes)
    }
}
tasks.matching { it.name == "prepareAppResources" }.configureEach { dependsOn(fetchYtDlp) }

compose.desktop {
    application {
        mainClass = "com.watermelon.music.MainKt"
        nativeDistributions {
            targetFormats(org.jetbrains.compose.desktop.application.dsl.TargetFormat.Msi)
            packageName = "Watermelon"
            // From `gradlew suggestRuntimeModules`: the Java parts the app needs.
            modules("java.instrument", "java.management", "java.naming", "java.net.http", "java.prefs", "java.security.jgss", "java.sql", "jdk.dynalink", "jdk.jfr", "jdk.unsupported")
            appResourcesRootDir.set(bundledTools)
            packageVersion = appVersion
            windows {
                iconFile.set(project.file("src/main/resources/watermelon.ico"))
                menuGroup = "Watermelon Music"
                menu = true
                shortcut = true
                dirChooser = true
                upgradeUuid = "3d4a2c1e-5b6f-7890-abcd-ef1234567890"
            }
        }
        buildTypes.release.proguard {
            isEnabled.set(false)
        }
    }
}
