import java.security.MessageDigest
import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

val localProps = Properties().apply {
    val local = rootProject.file("local.properties")
    if (local.exists()) local.inputStream().use { load(it) }
}
val debugMapKey = localProps.getProperty("AMAP_ANDROID_DEBUG_KEY", "").trim()
val releaseMapKey = localProps.getProperty("AMAP_ANDROID_RELEASE_KEY", "").trim()
val keyFormat = Regex("[a-zA-Z0-9]{32}")
val offline = providers.gradleProperty("offlineOnly").isPresent
val withMap = debugMapKey.matches(keyFormat) && !offline
val official = providers.gradleProperty("officialRelease").isPresent
val rehearsal = providers.gradleProperty("releaseRehearsal").isPresent
val releaseOnline = official || rehearsal
val mapSdk = "com.amap.api:3dmap-location-search:11.3.300_loc11.3.300_sea9.8.1"
require(!(official && rehearsal) && !(releaseOnline && offline)) { "Conflicting release modes" }
if (official) {
    require(releaseMapKey.matches(keyFormat) && releaseMapKey != debugMapKey) {
        "Configure a separate AMAP_ANDROID_RELEASE_KEY for cc.solar42.nexttime in local.properties"
    }
}
if (releaseOnline) {
    // Do not package extra files from local development, or silently fall back to placeholders.
    val pinned = mapOf(
        "assets/fddm-seed-channel.bin" to "528d7c76aea2689c97a56ac96ff71c5711d2a2a82ec9fac551a579ec0508b4e1",
        "assets/fddm-seed-manifest.bin" to "dc6252b9b8261908ab6a6536291f6356e8af5aa3f481d0bf220a04cac730c71b",
        "assets/fddm-seed-snapshot.bin" to "24bf0dfc3c30547061d194ea10cf5d0105bb889fa85fc2dd320d7c35fbd33cf8",
        "res/drawable-nodpi/nexttime_art.png" to "7149cbec95e567d9c27f75a364eae13bffc6fa8b4ae2381649355bcbae0e64d1",
        "res/drawable-nodpi/solar42_avatar.png" to "c350ff4709a9e7fec12688a92c802c7788309c73ab53288fe444939c4b243815"
    )
    val base = file("src/internal")
    val staged = base.walkTopDown().filter { it.isFile }.associateBy { it.relativeTo(base).invariantSeparatorsPath }
    require(staged.keys == pinned.keys && staged.all { (name, input) ->
        MessageDigest.getInstance("SHA-256").digest(input.readBytes()).joinToString("") { "%02x".format(it) } == pinned[name]
    }) { "Release resources must match the reviewed r8 seed, icon and avatar exactly" }
}

android {
    namespace = "cc.solar42.nexttime"
    compileSdk { version = release(37) { minorApiLevel = 0 } }
    defaultConfig {
        applicationId = "cc.solar42.nexttime"
        minSdk = 29
        targetSdk = 37
        versionCode = 15
        versionName = "1.0.0"
        buildConfigField("boolean","ONLINE","false")
    }
    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            buildConfigField("boolean","ONLINE",withMap.toString())
            if (withMap) manifestPlaceholders["amapKey"] = debugMapKey
        }
        release {
            if (releaseOnline) {
                buildConfigField("boolean", "ONLINE", "true")
                manifestPlaceholders["amapKey"] = if (official) releaseMapKey else "REHEARSAL_NO_KEY"
                ndk { abiFilters += setOf("arm64-v8a", "armeabi-v7a") }
            }
            if (!official) versionNameSuffix = if (rehearsal) "-rehearsal" else "-offline"
        }
    }
    sourceSets["release"].apply {
        if (releaseOnline) {
            kotlin.srcDir("src/amap/kotlin")
            manifest.srcFile("src/amap/AndroidManifest.xml")
            assets.srcDir("src/internal/assets")
            res.srcDir("src/internal/res")
        } else kotlin.srcDir("src/offline/kotlin")
    }
    sourceSets["debug"].apply {
        if (withMap) {
            kotlin.srcDir("src/amap/kotlin")
            manifest.srcFile("src/amap/AndroidManifest.xml")
        } else kotlin.srcDir("src/offline/kotlin")
        assets.srcDir("src/internal/assets")
        res.srcDir("src/internal/res")
    }
    sourceSets["test"].resources.srcDir("../docs/test-fixtures")
    buildFeatures { compose = true; buildConfig = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    if (withMap) debugImplementation(mapSdk)
    if (releaseOnline) releaseImplementation(mapSdk)
    implementation("com.google.code.gson:gson:2.11.0")
    implementation(platform("androidx.compose:compose-bom:2025.10.01"))
    implementation("androidx.activity:activity-compose:1.11.0")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-core:1.7.8")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.9.4")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20250517")
}

// Opt in for release validation; both variants write the same interoperability fixtures.
if (releaseOnline) {
    androidComponents.beforeVariants(androidComponents.selector().withBuildType("release")) { variant ->
        variant.hostTests[com.android.build.api.variant.HostTestBuilder.UNIT_TEST_TYPE]?.enable = true
    }
}
