import java.net.URI

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.kapt)
    alias(libs.plugins.hilt)
}
val diagnosticsEndpoint = providers.gradleProperty("echoDiagnosticsEndpoint").orElse("").get()
require(diagnosticsEndpoint.isEmpty() || runCatching {
    val uri = URI(diagnosticsEndpoint)
    uri.scheme == "https" && uri.host != null && uri.rawUserInfo == null && uri.port in setOf(-1, 443) &&
        uri.rawQuery == null && uri.rawFragment == null && uri.rawPath == "/v1/errors"
}.getOrDefault(false)) { "echoDiagnosticsEndpoint must be an HTTPS URL ending in /v1/errors without credentials, query or fragment" }
val spotifyClientId = providers.gradleProperty("spotifyClientId").orElse("").get()
require(spotifyClientId.isEmpty() || spotifyClientId.matches(Regex("[a-zA-Z0-9]{32}"))) { "spotifyClientId must be the public 32-character Spotify app ID" }
android {
    namespace = "dev.echo.app"
    testBuildType = providers.gradleProperty("echoTestBuildType").getOrElse("debug")
    compileSdk = 36
    defaultConfig {
        applicationId = "dev.echo.music"
        minSdk = 26
        targetSdk = 36
        versionCode = providers.gradleProperty("echoVersionCode").orElse("22").get().toInt()
        versionName = providers.gradleProperty("echoVersionName").orElse("0.2.13").get()
        testInstrumentationRunner = "dev.echo.app.EchoTestRunner"
        buildConfigField("String", "SPOTIFY_CLIENT_ID", "\"$spotifyClientId\"")
        buildConfigField("String", "DIAGNOSTICS_ENDPOINT", "\"\"")
        buildConfigField("boolean", "STAGING", "false")
        buildConfigField("boolean", "LIVE_STAGE", "false")
        buildConfigField("String", "SPOTIFY_REDIRECT_SCHEME", "\"echomusic\"")
        manifestPlaceholders["spotifyRedirectScheme"] = "echomusic"
    }
    buildFeatures { compose = true; buildConfig = true }
    sourceSets["main"].assets.srcDir(rootProject.file("licenses"))
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17; isCoreLibraryDesugaringEnabled = true }
    kotlinOptions { jvmTarget = "17" }
    signingConfigs {
        val releaseKeystorePath = providers.environmentVariable("ECHO_RELEASE_KEYSTORE").orNull?.takeIf { it.isNotBlank() }
        if (releaseKeystorePath != null) {
            create("release") {
                val keystoreFile = file(releaseKeystorePath).canonicalFile
                val disallowed = setOf(
                    file("${System.getProperty("user.home")}/.android/debug.keystore").canonicalFile,
                    file("${System.getProperty("user.home")}/.local/share/echo-android-avd/emulator-test-only.keystore").canonicalFile,
                )
                require(keystoreFile.isFile && keystoreFile !in disallowed) {
                    "Production release signing requires the dedicated release keystore, not a debug or Stage test keystore."
                }
                storeFile = keystoreFile
                storePassword = requireNotNull(providers.environmentVariable("ECHO_RELEASE_STORE_PASSWORD").orNull?.takeIf { it.isNotBlank() }) {
                    "ECHO_RELEASE_STORE_PASSWORD is required when ECHO_RELEASE_KEYSTORE is set."
                }
                keyAlias = requireNotNull(providers.environmentVariable("ECHO_RELEASE_KEY_ALIAS").orNull?.takeIf { it.isNotBlank() }) {
                    "ECHO_RELEASE_KEY_ALIAS is required when ECHO_RELEASE_KEYSTORE is set."
                }
                keyPassword = requireNotNull(providers.environmentVariable("ECHO_RELEASE_KEY_PASSWORD").orNull?.takeIf { it.isNotBlank() }) {
                    "ECHO_RELEASE_KEY_PASSWORD is required when ECHO_RELEASE_KEYSTORE is set."
                }
            }
        }
        create("liveStageTest") {
            storeFile = providers.environmentVariable("ECHO_LIVE_STAGE_KEYSTORE").orNull?.let { file(it) }
            val debug = getByName("debug")
            storePassword = debug.storePassword
            keyAlias = debug.keyAlias
            keyPassword = debug.keyPassword
            storeType = debug.storeType
        }
    }
    buildTypes {
        release {
            applicationIdSuffix = ".v2"
            signingConfigs.findByName("release")?.let { signingConfig = it }
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
        create("stage") {
            initWith(getByName("debug"))
            matchingFallbacks += listOf("debug")
            applicationIdSuffix = ".stage"
            versionNameSuffix = "-stage"
            buildConfigField("boolean", "STAGING", "true")
            buildConfigField("String", "SPOTIFY_REDIRECT_SCHEME", "\"echomusic-stage\"")
            manifestPlaceholders["spotifyRedirectScheme"] = "echomusic-stage"
        }
        create("liveStage") {
            initWith(getByName("release"))
            matchingFallbacks += listOf("release")
            signingConfig = signingConfigs.getByName("liveStageTest")
            applicationIdSuffix = ".livestage"
            versionNameSuffix = "-live-stage"
            buildConfigField("boolean", "LIVE_STAGE", "true")
            buildConfigField("String", "SPOTIFY_REDIRECT_SCHEME", "\"echomusic-live-stage\"")
            manifestPlaceholders["spotifyRedirectScheme"] = "echomusic-live-stage"
        }
        // Configure after liveStage copies release so it inherits neither endpoint nor rules.
        if (diagnosticsEndpoint.isNotEmpty()) {
            getByName("release").apply {
                buildConfigField("String", "DIAGNOSTICS_ENDPOINT", "\"$diagnosticsEndpoint\"")
                proguardFile("diagnostics-rules.pro")
            }
        }
    }
    providers.gradleProperty("echoTestBuildType").orNull?.takeIf { it == "stage" || it == "liveStage" }?.let {
        sourceSets[it].java.srcDir("src/debug/java")
        if (it == "liveStage") {
            signingConfigs.getByName("debug").storeFile = providers.environmentVariable("ECHO_LIVE_STAGE_KEYSTORE").orNull?.let { path -> file(path) }
            buildTypes.getByName("liveStage").isMinifyEnabled = false
        }
    }
}
// Keep the separately signed test app from silently creating a default debug keystore.
val verifyLiveStageTestKey = tasks.register("verifyLiveStageTestKey") {
    doLast {
        val supplied = providers.environmentVariable("ECHO_LIVE_STAGE_KEYSTORE").orNull
        require(!supplied.isNullOrBlank()) { "Set ECHO_LIVE_STAGE_KEYSTORE to the existing isolated Stage test keystore." }
        val key = file(supplied).canonicalFile
        require(key.isFile && key != file("${System.getProperty("user.home")}/.android/debug.keystore").canonicalFile) {
            "Live Stage requires an existing isolated test keystore, not the default Android signing key."
        }
    }
}
tasks.configureEach {
    val taskName = name.lowercase()
    if (name != "verifyLiveStageTestKey" && "livestage" in taskName &&
        listOf("assemble", "bundle", "package", "install", "validatesigning", "connected").any(taskName::startsWith)) {
        dependsOn(verifyLiveStageTestKey)
    }
}
kapt { correctErrorTypes = true }
dependencies {
    coreLibraryDesugaring(libs.android.desugar)
    implementation(project(":core"))
    implementation(project(":data"))
    implementation(project(":playback"))
    implementation(platform(libs.compose.bom))
    implementation(libs.core.ktx)
    implementation(libs.activity.compose)
    implementation(libs.lifecycle.compose)
    implementation(libs.lifecycle.viewmodel)
    implementation(libs.navigation.compose)
    implementation(libs.compose.ui)
    implementation(libs.compose.material)
    implementation(libs.compose.icons)
    implementation(libs.coil)
    implementation(libs.media3.player)
    implementation(libs.browser)
    implementation(libs.okhttp)
    implementation(libs.hilt.android)
    kapt(libs.hilt.compiler)
    implementation(libs.coroutines.android)
    debugImplementation(libs.compose.tooling)
    testImplementation(libs.junit)
    androidTestImplementation(platform(libs.compose.bom))
    androidTestImplementation(libs.compose.test)
    androidTestImplementation(libs.androidx.test)
    androidTestImplementation(libs.androidx.runner)
}
