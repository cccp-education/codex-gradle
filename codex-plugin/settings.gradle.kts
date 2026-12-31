@file:Suppress("UnstableApiUsage")

import java.io.File

pluginManagement {
    repositories {
        mavenLocal()
        gradlePluginPortal()
        mavenCentral()
    }
}

// CNV-HYG-3 — source substitution for the `education.cccp.build.*` conventions
// (`education.cccp.build.hygiene` is not in the published 0.0.61 artefact yet).
// CI checks out `cccp-education/conventions-gradle` under `.deps/` before any
// Gradle command; local sessions use the sibling working tree.
val conventionsSourceCandidates =
    listOf(
        File(settingsDir, ".deps/conventions-gradle/conventions-plugin"),
        File(settingsDir, "../.deps/conventions-gradle/conventions-plugin"),
        File(settingsDir, "../conventions-gradle/conventions-plugin"),
        File(settingsDir, "../../conventions-gradle/conventions-plugin"),
    )
val conventionsSource =
    conventionsSourceCandidates.firstOrNull { dir ->
        dir.isDirectory && dir.resolve("settings.gradle.kts").isFile && dir.resolve("build.gradle.kts").isFile
    }
if (conventionsSource != null) {
    includeBuild(conventionsSource.absolutePath)
}

plugins {
    id("org.gradle.toolchains.foojay-resolver-convention").version("1.0.0")
    // CNV-20.6 / CNV-21-4 / CNV-25 — channel, repositories, workspace catalogue
    // `ws`, JitPack shim and Central Portal (nmcp) settings are supplied by the
    // shared settings plugin (data below).
    id("education.cccp.build.workspace") version "0.0.62"
}

workspaceConventions {
    catalogVersion = "0.0.281"
    jitpackCatalogVersion = "0.0.136"
    jitpackConventionsVersion = "0.0.19"
    projectName = "codex-plugin"
}
