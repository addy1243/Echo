plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.kapt)
    alias(libs.plugins.hilt)
}
val stageFirebaseApiKey = providers.environmentVariable("ECHO_STAGE_FIREBASE_API_KEY").orElse("").get()
require(stageFirebaseApiKey.isEmpty() || stageFirebaseApiKey.matches(Regex("[A-Za-z0-9_-]{20,200}"))) { "Invalid Stage Firebase API key" }
val spotifyClientId = providers.gradleProperty("spotifyClientId").orElse("").get()
require(spotifyClientId.isEmpty() || spotifyClientId.matches(Regex("[a-zA-Z0-9]{32}"))) { "spotifyClientId must be the public 32-character Spotify app ID" }
android {
    testBuildType = providers.gradleProperty("echoTestBuildType").orElse("debug").get()
    namespace = "dev.echo.app"
    compileSdk = 36
    defaultConfig {
        applicationId = "dev.echo.music"
        minSdk = 26
        targetSdk = 36
        versionCode = providers.gradleProperty("echoVersionCode").orElse("18").get().toInt()
        versionName = providers.gradleProperty("echoVersionName").orElse("0.2.7").get()
        testInstrumentationRunner = if (providers.gradleProperty("echoTestBuildType").orElse("debug").get() == "stage") "androidx.test.runner.AndroidJUnitRunner" else "dev.echo.app.EchoTestRunner"
        buildConfigField("String", "SPOTIFY_CLIENT_ID", "\"$spotifyClientId\"")
        buildConfigField("boolean", "STAGING", "false")
        manifestPlaceholders["spotifyRedirectScheme"] = "echomusic"
    }
    buildFeatures { compose = true; buildConfig = true }
    sourceSets["main"].assets.srcDir(rootProject.file("licenses"))
    if (providers.gradleProperty("echoTestBuildType").orElse("debug").get() == "stage") sourceSets["androidTest"].java.setSrcDirs(emptyList<String>())
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17; isCoreLibraryDesugaringEnabled = true }
    kotlinOptions { jvmTarget = "17" }
    buildTypes {
        release { isMinifyEnabled = true; proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro") }
        create("stage") {
            initWith(getByName("debug"))
            matchingFallbacks += listOf("debug")
            applicationIdSuffix = ".stage"
            versionNameSuffix = "-stage"
            buildConfigField("boolean", "STAGING", "true")
            buildConfigField("String", "STAGE_FIREBASE_API_KEY", "\"$stageFirebaseApiKey\"")
            manifestPlaceholders["spotifyRedirectScheme"] = "echomusic-stage"
        }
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
    implementation(libs.browser)
    implementation(libs.okhttp)
    implementation(libs.hilt.android)
    kapt(libs.hilt.compiler)
    implementation(libs.coroutines.android)
    debugImplementation(libs.compose.tooling)
    testImplementation(libs.junit)
    testImplementation("org.json:json:20240303")
    androidTestImplementation(platform(libs.compose.bom))
    androidTestImplementation(libs.compose.test)
    androidTestImplementation(libs.androidx.test)
    androidTestImplementation(libs.androidx.runner)
}
