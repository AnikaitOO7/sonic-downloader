import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import java.net.URI
import java.security.MessageDigest

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// Override the old raw engine shipped by the downloader AAR on both CPU architectures.
val engineVersion = "2026.12.12"
val engineHash = "64dc23fcd1838b1c085d20b4e60c63add7d8847f93348f58f28dc91ddf9a07cf"
val engineResources = layout.buildDirectory.dir("generated/sonicEngine/res")
val prepareEngine by tasks.registering {
    val resource = engineResources.map { it.file("raw/ytdlp") }
    inputs.property("version", engineVersion)
    inputs.property("sha256", engineHash)
    outputs.file(resource)
    doLast {
        val target = resource.get().asFile
        val url = URI("https://github.com/yt-dlp/yt-dlp/releases/download/$engineVersion/yt-dlp")
        val connection = url.toURL().openConnection().apply {
            connectTimeout = 15000
            readTimeout = 60000
        }
        val bytes = connection.getInputStream().use { it.readBytes() }
        val sha = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
        check(sha == engineHash) { "Unexpected yt-dlp archive checksum" }
        target.parentFile.mkdirs()
        target.writeBytes(bytes)
    }
}

tasks.named("preBuild") { dependsOn(prepareEngine) }

android {
    sourceSets["main"].res.srcDir(engineResources)
    namespace = "com.sonicdownloader.mobile"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.sonicdownloader.mobile"
        minSdk = 29
        targetSdk = 35
        versionCode = 28
        versionName = "1.7.0"
        resValue("string", "engine_version", engineVersion)
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlin {
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_17)
        }
    }
    packaging { jniLibs { useLegacyPackaging = true } }
    splits {
        abi {
            isEnable = true
            reset()
            include("arm64-v8a", "x86_64")
            isUniversalApk = false
        }
    }
}

dependencies {
    testImplementation("junit:junit:4.13.2")
    // Keep the downloader's JSON and archive parsers and Media3's Guava dependency patched.
    implementation(platform("com.fasterxml.jackson:jackson-bom:2.23.1"))
    constraints {
        implementation("commons-io:commons-io:2.22.0")
        implementation("org.apache.commons:commons-compress:1.28.0")
        implementation("com.google.guava:guava:33.8.0-android")
    }
    implementation("io.github.junkfood02.youtubedl-android:library:0.18.1")
    implementation("io.github.junkfood02.youtubedl-android:ffmpeg:0.18.1")
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.core:core-splashscreen:1.0.1")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("androidx.media3:media3-exoplayer:1.11.1")
    implementation("androidx.media3:media3-ui:1.11.1")
    implementation("androidx.media3:media3-session:1.11.1")
    implementation("org.nanohttpd:nanohttpd:2.3.1")
    implementation("org.libtorrent4j:libtorrent4j:2.1.0-39")
    implementation("org.libtorrent4j:libtorrent4j-android-arm64:2.1.0-39")
    implementation("org.libtorrent4j:libtorrent4j-android-x86_64:2.1.0-39")
}
