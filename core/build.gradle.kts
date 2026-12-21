plugins { alias(libs.plugins.kotlin.jvm) }
java { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }
dependencies {
    implementation(libs.okhttp)
    testImplementation(libs.junit)
}

// Match the relay's tracked source names. Source archives can still build without Git.
val diagnosticSources = if (rootDir.resolve(".git").exists()) providers.exec {
    workingDir(rootDir)
    commandLine("git", "ls-files", "--", "*/src/main/*.kt")
}.standardOutput.asText.map { it.lines() } else providers.provider {
    rootDir.listFiles().orEmpty().flatMap { module ->
        module.resolve("src/main").walkTopDown().filter { it.extension == "kt" }.map { it.name }.toList()
    }
}
val generateDiagnosticSources by tasks.registering {
    val names = diagnosticSources.map { paths -> paths.map { it.substringAfterLast('/') }
        .filter { it.matches(Regex("[A-Za-z][A-Za-z0-9_]{0,63}\\.kt")) }.distinct().sorted() }
    val output = layout.buildDirectory.file("generated/diagnostics/echo-sources.txt")
    inputs.property("sources", names)
    outputs.file(output)
    doLast { output.get().asFile.writeText(names.get().joinToString("\n")) }
}
tasks.processResources { from(generateDiagnosticSources) }
