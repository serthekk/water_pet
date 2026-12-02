import java.net.URI
import java.security.MessageDigest

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.devtools.ksp")
}

ksp {
    // the database schema of every version, for migrations later (app/schemas, committed)
    arg("room.schemaLocation", "$projectDir/schemas")
}

android {
    namespace = "com.serthekk.watercat"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.serthekk.watercat"
        minSdk = 26
        targetSdk = 35
        versionCode = 11
        versionName = "1.3.1"
    }

    // Release key: WATERCAT_KEYSTORE (path to the .p12), WATERCAT_KEYSTORE_PASSWORD and
    // WATERCAT_KEY_ALIAS from the environment (release.yml fills them from repo secrets).
    // Every published APK must use this same key, or phones refuse it as an update.
    // Without them (local builds, PR CI) the release APK falls back to the debug key.
    val releaseKeystore = System.getenv("WATERCAT_KEYSTORE")?.takeIf { it.isNotBlank() }
    signingConfigs {
        if (releaseKeystore != null) {
            create("release") {
                storeFile = file(releaseKeystore)
                storeType = "pkcs12"
                storePassword = System.getenv("WATERCAT_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("WATERCAT_KEY_ALIAS") ?: "watercat"
                keyPassword = System.getenv("WATERCAT_KEYSTORE_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = if (releaseKeystore != null) signingConfigs.getByName("release")
                            else signingConfigs.getByName("debug")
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
    }
}

// Nothing's Glyph Developer Kit (the lights on Nothing phones, GlyphLights.kt). It has no licence
// that lets this repo re-share it, so it is not committed: the build downloads it from Nothing's
// GitHub at a pinned commit and checks its SHA-256 (app/libs is gitignored).
val glyphAar = file("libs/glyph-matrix-sdk-2.0.aar")
val glyphSha256 = "329393019db5f0f987c6245855d13fa273d06756c68829ca0f6ae686ba336da1"
fun sha256(f: File) = MessageDigest.getInstance("SHA-256").digest(f.readBytes()).joinToString("") { "%02x".format(it) }
if (!glyphAar.exists() || sha256(glyphAar) != glyphSha256) {
    val url = "https://raw.githubusercontent.com/Nothing-Developer-Programme/Glyph-Developer-Kit/8ee807a9312a640b0d43051450924e3446bc1d78/sdk/glyph-matrix-sdk-2.0.aar"
    glyphAar.parentFile.mkdirs()
    val tmp = File(glyphAar.path + ".part")
    URI(url).toURL().openStream().use { input -> tmp.outputStream().use { input.copyTo(it) } }
    check(sha256(tmp) == glyphSha256) { "Glyph SDK download does not match its SHA-256" }
    tmp.renameTo(glyphAar)
}

dependencies {
    implementation(files(glyphAar))
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.work:work-runtime-ktx:2.10.0")
    // sound settings (mute / volume / meow style) + pausing sound with the app
    implementation("androidx.datastore:datastore-preferences:1.1.1")
    implementation("androidx.lifecycle:lifecycle-process:2.8.7")
    // goals, rewards ledger, inventory (Room) + the screens' state (ViewModel)
    implementation("androidx.room:room-runtime:2.6.1")
    implementation("androidx.room:room-ktx:2.6.1")
    ksp("androidx.room:room-compiler:2.6.1")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}
