import java.nio.file.Files
import java.security.MessageDigest
import java.util.Properties
import java.net.URI

plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.compose)
    id("org.jetbrains.compose") version "1.8.2"
}

java { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
kotlin {
    compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
    sourceSets.main {
        kotlin.srcDir("../data/src/main/java")
        kotlin.srcDir("../app/src/main/java")
        kotlin.include("dev/echo/desktop/**", "dev/echo/data/provider/YouTubeProvider.kt", "dev/echo/data/provider/YouTubeDownloader.kt",
            "dev/echo/data/provider/RecordingMatch.kt", "dev/echo/data/library/ListeningHistory.kt",
            "dev/echo/app/DiscoveryMix.kt", "dev/echo/app/ListeningPreferences.kt", "dev/echo/app/QueueActions.kt",
            "dev/echo/data/firebase/**", "dev/echo/app/account/CloudPlaylistSnapshot.kt",
            "dev/echo/app/account/PlaylistSyncMerge.kt", "dev/echo/app/account/SyncDeviceReport.kt",
            "dev/echo/data/spotify/PlaylistFile.kt", "dev/echo/data/spotify/SpotifyPlaylistLinks.kt",
            "dev/echo/data/provider/TrackMatcher.kt", "dev/echo/data/offline/OfflinePolicy.kt")
    }
}

dependencies {
    implementation(project(":core"))
    implementation(compose.desktop.currentOs)
    implementation(compose.material3)
    implementation(compose.materialIconsExtended)
    implementation(libs.coroutines.core)
    implementation(libs.okhttp)
    implementation(libs.newpipe.extractor)
    implementation("javax.inject:javax.inject:1")
    implementation("org.json:json:20240303")
    implementation("uk.co.caprica:vlcj:4.12.1")
    testImplementation(libs.junit)
}

val desktopOAuthValue = providers.environmentVariable("ECHO_DESKTOP_GOOGLE_CLIENT_SECRET")
val desktopOAuthClientId = providers.environmentVariable("ECHO_DESKTOP_GOOGLE_CLIENT_ID")
val desktopOAuthResources = layout.buildDirectory.dir("generated/desktop-oauth")

// Official VideoLAN Windows x64 archive, verified before any native code enters the package.
val vlcVersion = "3.0.24"
val vlcSha256 = "fcf30850371ad10c9373cc4f0f4501e7dee49e3e9ae9f20c72fb2661a1ca6323"
val vlcArchive = layout.buildDirectory.file("vlc/vlc-$vlcVersion-win64.zip")
val vlcResources = layout.buildDirectory.dir("generated/vlc-resources")
val prepareWindowsVlc = tasks.register("prepareWindowsVlc") {
    inputs.property("vlcVersion", vlcVersion)
    inputs.property("vlcSha256", vlcSha256)
    // Revalidate the archive on each packaging run, including a user-supplied archive.
    outputs.upToDateWhen { false }
    outputs.dir(vlcResources)
    doLast {
        val archive = vlcArchive.get().asFile
        val suppliedArchive = providers.gradleProperty("echoVlcArchive").orNull?.let { rootProject.file(it) }
        val input = suppliedArchive ?: archive
        if (!input.isFile && suppliedArchive == null) {
            archive.parentFile.mkdirs()
            val temporary = archive.resolveSibling(archive.name + ".download")
            try {
                val connection = URI("https://download.videolan.org/pub/videolan/vlc/$vlcVersion/win64/vlc-$vlcVersion-win64.zip").toURL().openConnection()
                connection.connectTimeout = 30000
                connection.readTimeout = 120000
                connection.getInputStream().use { source -> temporary.outputStream().use { source.copyTo(it) } }
                temporary.copyTo(archive, overwrite = true)
            } finally { temporary.delete() }
        }
        require(input.isFile) { "VLC archive not found: $input" }
        val digest = MessageDigest.getInstance("SHA-256")
        input.inputStream().use { stream ->
            val buffer = ByteArray(65536)
            while (true) { val count = stream.read(buffer); if (count < 0) break; digest.update(buffer, 0, count) }
        }
        val actual = digest.digest().joinToString("") { "%02x".format(it) }
        require(actual == vlcSha256) { "VLC archive SHA-256 mismatch; remove $input and retry" }
        val destination = vlcResources.get().dir("windows-x64/vlc").asFile
        project.delete(destination)
        project.copy {
            from(zipTree(input)) {
                include("vlc-$vlcVersion/libvlc.dll", "vlc-$vlcVersion/libvlccore.dll", "vlc-$vlcVersion/plugins/**", "vlc-$vlcVersion/COPYING.txt", "vlc-$vlcVersion/AUTHORS.txt")
                eachFile { relativePath = org.gradle.api.file.RelativePath(true, *relativePath.segments.drop(1).toTypedArray()) }
                includeEmptyDirs = false
            }
            into(destination)
        }
        require(destination.resolve("libvlc.dll").isFile && destination.resolve("libvlccore.dll").isFile && destination.resolve("plugins").isDirectory) {
            "Verified VLC archive is missing required runtime files"
        }
    }
}

tasks.matching { it.name == "prepareAppResources" }.configureEach {
    if (System.getProperty("os.name").startsWith("Windows", ignoreCase = true)) dependsOn(prepareWindowsVlc)
}
val generateDesktopOAuth = tasks.register("generateDesktopOAuth") {
    inputs.property("configurationFingerprint", desktopOAuthValue.map { value ->
        MessageDigest.getInstance("SHA-256").digest(value.toByteArray()).toList()
    }.orElse(emptyList()))
    inputs.property("desktopClientId", desktopOAuthClientId.orElse(""))
    outputs.dir(desktopOAuthResources)
    doLast {
        val output = desktopOAuthResources.get().file("echo-desktop-oauth-client").asFile
        val value = desktopOAuthValue.orNull
        if (value == null) {
            Files.deleteIfExists(output.toPath())
        } else {
            require(value.matches(Regex("[A-Za-z0-9_-]{1,4096}"))) { "Invalid Echo Desktop OAuth client value" }
            output.parentFile.mkdirs()
            val clientId = desktopOAuthClientId.orNull.orEmpty()
            require(clientId.isEmpty() || clientId.matches(Regex("886330954520-[A-Za-z0-9_-]{1,128}\\.apps\\.googleusercontent\\.com"))) {
                "Desktop OAuth client ID must belong to Echo's Firebase project"
            }
            output.writeText("$clientId\n$value")
        }
    }
}

sourceSets.main {
    resources.srcDir(rootProject.file("licenses"))
    resources.srcDir(generateDesktopOAuth)
}

tasks.register<JavaExec>("runStage") {
    group = "application"
    description = "Run the isolated Windows Stage app with production playback and connected devices."
    dependsOn(tasks.classes)
    classpath = sourceSets.main.get().runtimeClasspath
    mainClass.set("dev.echo.desktop.StageInstaller")
    jvmArgs("--add-modules=jdk.httpserver")
}

val stageInstaller = providers.gradleProperty("echoStageInstaller").orNull?.let {
    require(it == "true" || it == "false") { "echoStageInstaller must be true or false" }
    it == "true"
} ?: false

val diagnosticsEndpoint = if (stageInstaller) "" else providers.gradleProperty("echoDiagnosticsEndpoint").orNull.orEmpty()
val diagnosticsResources = layout.buildDirectory.dir("generated/desktop-diagnostics")
val generateDesktopDiagnostics = tasks.register("generateDesktopDiagnostics") {
    inputs.property("endpoint", diagnosticsEndpoint)
    outputs.dir(diagnosticsResources)
    doLast {
        if (diagnosticsEndpoint.isNotEmpty()) {
            val uri = runCatching { URI(diagnosticsEndpoint) }.getOrNull()
            require(uri != null && uri.scheme == "https" && !uri.host.isNullOrBlank() && uri.port in setOf(-1, 443) &&
                uri.rawPath == "/v1/errors" && uri.rawUserInfo == null && uri.rawQuery == null && uri.rawFragment == null) {
                "echoDiagnosticsEndpoint must be a public HTTPS /v1/errors endpoint without credentials, query or fragment"
            }
        }
        val output = diagnosticsResources.get().file("echo-diagnostics-endpoint.txt").asFile
        output.parentFile.mkdirs()
        output.writeText(diagnosticsEndpoint)
    }
}
sourceSets.main { resources.srcDir(generateDesktopDiagnostics) }

compose.desktop {
    application {
        mainClass = if (stageInstaller) "dev.echo.desktop.StageInstaller" else "dev.echo.desktop.MainKt"
        providers.gradleProperty("desktopJavaHome").orNull?.let { javaHome = it }
        jvmArgs += listOf("--add-modules=jdk.httpserver")
        nativeDistributions {
            appResourcesRootDir.set(vlcResources)
            targetFormats(org.jetbrains.compose.desktop.application.dsl.TargetFormat.Msi)
            packageName = if (stageInstaller) "EchoMusicStageLive" else "EchoMusic"
            packageVersion = "0.2.13"
            windows {
                iconFile.set(project.file("resources/echo.ico"))
                installationPath = if (stageInstaller) "EchoMusicStageLiveDesktop" else "EchoMusicDesktop"
                upgradeUuid = if (stageInstaller) "7aa1a882-8a82-4d8f-a22c-d1f8bbf21aba" else "a810ba6c-3581-4e29-a09d-f344ca0230ad"
                menu = true
                shortcut = true
                perUserInstall = true
                dirChooser = false
            }
            modules("jdk.httpserver", "java.instrument", "java.net.http", "java.scripting", "jdk.dynalink", "jdk.unsupported")
        }
    }
}

tasks.register<JavaExec>("playbackCheck") {
    group = "verification"
    description = "Opt-in real VLC playback check using a generated temporary WAV (and YouTube with -PechoLiveYouTube=true)."
    dependsOn(tasks.testClasses)
    classpath = sourceSets.test.get().runtimeClasspath
    mainClass.set("dev.echo.desktop.PlaybackCheckKt")
    jvmArgs("--add-modules=jdk.httpserver")
    if (providers.gradleProperty("echoLiveYouTube").orNull == "true") args("--youtube")
    if (providers.gradleProperty("echoVideoCapablePlayback").orNull == "true") args("--video-capable")
    if (providers.gradleProperty("echoPackagedRuntimeCheck").orNull == "true") {
        providers.gradleProperty("desktopJavaHome").orNull?.let { executable = "$it/bin/java.exe" }
        doFirst {
            val release = Properties().apply {
                layout.buildDirectory.file("compose/binaries/main/app/EchoMusic/runtime/release").get().asFile.inputStream().use(::load)
            }
            val modules = release.getProperty("MODULES").trim('"').split(' ')
            require(modules.all { it.matches(Regex("[A-Za-z][A-Za-z0-9_.]*")) })
            jvmArgs("--limit-modules=${modules.joinToString(",")}")
        }
    }
}

tasks.register<JavaExec>("firebaseReadinessCheck") {
    group = "verification"
    description = "Opt-in saved-user Firebase login and read-only library readiness check; no library upload."
    dependsOn(tasks.testClasses)
    classpath = sourceSets.test.get().runtimeClasspath
    mainClass.set("dev.echo.desktop.FirebaseReadinessCheckKt")
    jvmArgs("--add-modules=jdk.httpserver")
    providers.gradleProperty("echoDesktopOauthJson").orNull?.let { args("--import-and-sign-in", it) }
}

tasks.register<JavaExec>("connectedPlaybackLiveCheck") {
    group = "verification"
    description = "Explicit saved-account RTDB acceptance with two temporary native players; no library sync or installation."
    dependsOn(tasks.testClasses)
    classpath = sourceSets.test.get().runtimeClasspath
    mainClass.set("dev.echo.desktop.ConnectedPlaybackLiveCheckKt")
    jvmArgs("--add-modules=jdk.httpserver")
    if (providers.gradleProperty("echoConnectedLocalOnly").orNull == "true") args("--local-only")
    else if (providers.gradleProperty("echoConnectedAndroidPeer").orNull == "true") args("--android-peer")
}

tasks.register<JavaExec>("connectedPlaybackV2NativeLiveCheck") {
    group = "verification"
    description = "Opt-in real Windows VLC and Android Media3 Move/Together acceptance against the local demo RTDB emulator; optionally add a second Android peer."
    dependsOn(tasks.testClasses)
    classpath = sourceSets.test.get().runtimeClasspath
    mainClass.set("dev.echo.desktop.ConnectedPlaybackV2NativeLiveCheckKt")
    jvmArgs("--add-modules=jdk.httpserver")
    systemProperty("echo.connected.v2.live", providers.gradleProperty("echoConnectedV2Live").orNull ?: "false")
    systemProperty("echo.connected.v2.secondaryAndroidId", providers.gradleProperty("echoConnectedV2SecondaryAndroidId").orNull.orEmpty())
    systemProperty("echo.connected.v2.production", providers.gradleProperty("echoConnectedV2Production").orNull ?: "false")
    providers.gradleProperty("echoConnectedV2AcceptanceRun").orNull?.let {
        systemProperty("echo.connected.v2.acceptanceRun", it)
    }
}

tasks.register<JavaExec>("cloudSyncCheck") {
    group = "verification"
    description = "Explicit real-account sync acceptance; may upload/apply library changes."
    dependsOn(tasks.testClasses)
    classpath = sourceSets.test.get().runtimeClasspath
    mainClass.set("dev.echo.desktop.DesktopCloudSyncCheckKt")
    jvmArgs("--add-modules=jdk.httpserver")
    args(providers.gradleProperty("echoCloudAction").getOrElse("sync"))
    providers.gradleProperty("echoAndroidSnapshot").orNull?.let { args(rootProject.file(it).absolutePath) }
    providers.gradleProperty("echoVerifyPlaylist").orNull?.let {
        args(it, providers.gradleProperty("echoVerifyPresence").getOrElse("present"))
    }
}

tasks.register<JavaExec>("msiCheck") {
    group = "verification"
    description = "Read-only identity inspection of the built Windows MSI; never installs."
    dependsOn(tasks.testClasses)
    classpath = sourceSets.test.get().runtimeClasspath
    mainClass.set("dev.echo.desktop.DesktopMsiCheckKt")
    args(providers.gradleProperty("echoMsiPath").getOrElse(layout.buildDirectory.file("compose/binaries/main/msi/EchoMusic-0.2.13.msi").get().asFile.absolutePath),
        providers.gradleProperty("echoMsiVersion").getOrElse("0.2.13"))
}

tasks.register<JavaExec>("publishedWindowsUpdateCheck") {
    group = "verification"
    description = "Opt-in live GitHub Windows update check; no download or installation."
    dependsOn(tasks.testClasses)
    classpath = sourceSets.test.get().runtimeClasspath
    mainClass.set("dev.echo.desktop.DesktopUpdateCheckKt")
    providers.gradleProperty("echoDiagnoseWindowsBaseline").orNull?.let { args("--diagnose-from-version", it) }
        ?: providers.gradleProperty("echoPublishedWindowsBaseline").orNull?.let { args("--download-from-version", it) }
}
tasks.register<JavaExec>("stageCacheNativeCheck") {
    group = "verification"
    description = "Verify generated Stage cache bytes with native VLC and a disabled synthetic origin."
    dependsOn(tasks.testClasses)
    classpath = sourceSets.test.get().runtimeClasspath
    mainClass.set("dev.echo.desktop.DesktopStageCacheNativeCheckKt")
    jvmArgs("--add-modules=jdk.httpserver")
}
tasks.register<JavaExec>("stageStreamCaptureNativeCheck") {
    group = "verification"
    description = "Verify VLC can cache a generated stream without an additional download."
    dependsOn(tasks.testClasses)
    classpath = sourceSets.test.get().runtimeClasspath
    mainClass.set("dev.echo.desktop.DesktopStageStreamCaptureNativeCheckKt")
    jvmArgs("--add-modules=jdk.httpserver")
}

tasks.register<JavaExec>("realVideoAcceptanceCheck") {
    group = "verification"
    description = "Opt-in native YouTube audio-video-audio acceptance check using temporary playback state."
    dependsOn(tasks.testClasses)
    classpath = sourceSets.test.get().runtimeClasspath
    mainClass.set("dev.echo.desktop.RealVideoAcceptanceCheckKt")
    jvmArgs("--add-modules=jdk.httpserver")
    doFirst {
        require(providers.gradleProperty("echoRealVideoAcceptance").orNull == "true") {
            "Pass -PechoRealVideoAcceptance=true to run the live native video check."
        }
    }
}
