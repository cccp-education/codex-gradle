import build.CucumberTaskSpec
import build.workspace.WorkspaceCatalogCoordinates

plugins {
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.plugin.publish)
    alias(libs.plugins.codebase)
    id("education.cccp.build.gradle-plugin")
    id("education.cccp.build.publishing")
    id("education.cccp.build.lint")
    id("education.cccp.build.kover")
    id("education.cccp.build.cucumber")
    // GBL-019 US-4 — deliverable smoke (usable chunks.json, @Tag("smoke"), never in check).
    id("education.cccp.build.smoke")
    // CNV-21-4 — frozen quality policy (warnings-as-errors, explicit API, ABI, locking).
    id("education.cccp.build.quality")
    // CNV-HYG-3 — engineering hygiene convention resolved from the conventions
    // source tree (see `settings.gradle.kts` source substitution).
    id("education.cccp.build.hygiene")
}

// CNV-HYG-3 — `codex-plugin/` is the Gradle build directory while the git
// repository root holds `.github/` and `CHANGELOG.md`, so both guards point one
// level up. `evals` keeps its defaults (zero fixtures -> successful no-op).
hygieneConventions {
    actionsPinned {
        enabled = true
        rootDir = rootProject.projectDir.parentFile
    }
    changelog {
        enabled = true
        file = "../CHANGELOG.md"
    }
    evals {
        enabled = true
    }
}

// ── buildscript resolutionStrategy ────────────────────────────────────────────────
// Gradle 9.x pinne org.jetbrains:annotations:{strictly 13.0} via son Kotlin embed.
// codebase-plugin ne contraint plus annotations depuis la republo 0.0.2 locale,
// mais Gradle impose toujours 13.0 → les transitives (flexmark 24.0.1)
// sont bloquées. force() est la seule parade.
buildscript {
    configurations.all {
        resolutionStrategy {
            force("org.jetbrains:annotations:26.0.2-1")
            force("org.jetbrains.kotlin:kotlin-stdlib:2.5.0")
            force("org.jetbrains.kotlin:kotlin-stdlib-jdk8:2.5.0")
        }
    }
}

group = "education.cccp"
// MEM-CAT-ROLLOUT-2 (D3) — self version derived from the published workspace catalog.
version =
    ws.versions.codex.plugin
        .get()

// GBL-014 — the Central BOM is a real platform; the JitPack BOM POM loses
// `dependencyManagement` (not a valid platform) so the platform coordinate is
// channel-projected (same pattern as bakery-gradle).
// PINS-BOM-5 — channel-aware workspace-bom platform derived from the `ws` catalogue.
val workspaceBomPlatform: String =
    WorkspaceCatalogCoordinates.workspaceBomNotation(
        providers.gradleProperty("channel").getOrElse("central"),
        ws.versions.workspace.bom
            .get(),
    )

dependencies {
    // Import BOM — CNV-16: the JitPack BOM POM is not a valid *platform*
    // (rewritten as plain dependencies, no module metadata), so the platform
    // stays on the last Maven Central release; the guard's injected value is the
    // same literal (no drift).
    // Issue #5 — build-time only: publishing the platform pushed its
    // kotlin-stdlib 2.5.0 constraint onto the consumer's buildscript classpath.
    compileOnly(platform(workspaceBomPlatform))
    testImplementation(platform(workspaceBomPlatform))

    // Issue #5 — the Kotlin plugin adds `kotlin-stdlib` to `implementation` by
    // default; declaring it compileOnly suppresses that default (the Gradle
    // runtime provides the stdlib), so it is not published.
    compileOnly(kotlin("stdlib"))

    implementation(libs.kotlinx.serialization.json)

    // PDF extraction
    implementation(libs.pdfbox)
    implementation(libs.tika.core)
    implementation(libs.tika.parsers.standard)

    // Document conversion
    implementation(libs.flexmark.all)
    implementation(libs.asciidoctorj)

    // Sérialisation
    implementation(libs.jackson.module.kotlin)
    implementation(libs.jackson.dataformat.yaml)

    // koog Agentic Orchestrator — supprimé S-076 (dépendance morte : zéro usage dans src)
    // implementation(libs.koog.agents)

    // N0 codebase contracts — source unique de vérité (ContextChannel, ChannelBudget, CompositeContext, CompositeContextConfig)
    implementation(ws.codebase.contracts)

    // N1 codebase socle — RAG store (RagVectorStore + StoreStatements + RetrieveResult + DocumentChunk + IngestIndexing).
    // EPIC CDX-RAG-3: codex delegates the vector store to the N1 socle (single N2->N1 edge).
    implementation(ws.codebase.plugin) {
        // Issue #5 — codebase-plugin publishes kotlin-stdlib-jdk8:2.5.0; exclude it
        // so codex consumers keep the Gradle-embedded Kotlin.
        exclude(group = "org.jetbrains.kotlin", module = "kotlin-stdlib")
        exclude(group = "org.jetbrains.kotlin", module = "kotlin-stdlib-jdk7")
        exclude(group = "org.jetbrains.kotlin", module = "kotlin-stdlib-jdk8")
    }

    // N0 runtime contracts — SessionMemoryContract + LearnerProfile (CDX-RC-04 pont RAG session memory)
    implementation(ws.runtime.contracts)

    // N0 OCR contracts — cross-borough port (EPIC CDX-OCR-CONTRACTS US-2 typealiases)
    implementation(ws.ocr.contracts)

    // RAG/Embedding — ONNX pgvector (R2DBC)
    implementation(libs.langchain4j)
    implementation(libs.langchain4j.minilm)
    implementation(libs.r2dbc.postgresql)
    implementation(libs.r2dbc.pool)
    implementation(libs.r2dbc.spi)
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.coroutines.reactive)

    testImplementation(libs.testcontainers.core)
    testImplementation(libs.testcontainers.junit5)
    testImplementation(libs.testcontainers.postgresql)
    testRuntimeOnly(libs.docker.java.core)
    testRuntimeOnly(libs.docker.java.transport.httpclient5)
    testRuntimeOnly(libs.logback.classic)
    testRuntimeOnly(libs.slf4j.api)
    testImplementation(libs.junit.jupiter)
    testImplementation(gradleTestKit())

    // Cucumber BDD
    testImplementation(libs.cucumber.java)
    testImplementation(libs.cucumber.java8)
    testImplementation(libs.cucumber.junit.platform.engine)
    // Dedicated Cucumber runners (pattern S-082 — @Suite + @SelectClasspathResource)
    testImplementation(libs.junit.platform.suite)

    testRuntimeOnly(libs.junit.platform.launcher)
}

// C-3 (S-232) — publication hygiene guard: inject the *published* workspace catalog
// versions resolved by Gradle. `CodexPluginPublicationTest` must never read a
// neighbour repository's working tree (`../workspace-bom/...`) — that is racy
// between parallel sessions and absent from an isolated CI checkout — pattern
// graphify-gradle D5-RACE (S-029) / bakery BKY-CI-ISOLATION (S-243). A missing
// property is an explicit error in the guard, never a silent green.
tasks.test {
    systemProperty(
        "codex.publishedCatalog.codexVersion",
        ws.versions.codex.plugin
            .get(),
    )
    systemProperty(
        "codex.publishedCatalog.bomVersion",
        ws.versions.workspace.bom
            .get(),
    )
}

// GBL-021-4 — fast guard scope: Jupiter tests only (the Cucumber suite engine
// ignores the `--tests` selector and would run every BDD suite).
val guardsTest =
    tasks.register<Test>("guardsTest") {
        group = "verification"
        description = "GBL-021-4 — publication and stdlib boundary guards only."
        testClassesDirs = sourceSets["test"].output.classesDirs
        classpath = sourceSets["test"].runtimeClasspath
        useJUnitPlatform { includeEngines("junit-jupiter") }
        filter {
            includeTestsMatching("*PluginPublicationTest")
            includeTestsMatching("*PublishedKotlinStdBoundaryTest")
        }
        systemProperty(
            "codex.publishedCatalog.codexVersion",
            ws.versions.codex.plugin
                .get(),
        )
        systemProperty(
            "codex.publishedCatalog.bomVersion",
            ws.versions.workspace.bom
                .get(),
        )
    }

// EPIC CDX-RAG-3: adding `codebase-plugin` as implementation triggers
// `pluginUnderTestMetadata` and `validatePlugins` validation errors
// (java-gradle-plugin complains about the implicit dependency on the jar
// output). Declare them explicitly.
tasks.named("pluginUnderTestMetadata") {
    dependsOn("jar")
}
tasks.named("validatePlugins") {
    dependsOn("jar")
}

gradlePlugin {
    website = "https://github.com/cccp-education/codex-gradle"
    vcsUrl = "https://github.com/cccp-education/codex-gradle.git"
    plugins {
        create("codexDocPipeline") {
            id = "education.cccp.codex"
            implementationClass = "codex.CodexPlugin"
            displayName = "Codex — Document Acquisition Pipeline"
            description =
                """
                Gradle pipeline for PDF/EPUB document acquisition feeding the
                RAG knowledge base and Knowledge Graph. Typographic extraction,
                Markdown/AsciiDoc conversion, semantic chunking, structured
                export (JSON-L, Markdown, AsciiDoc).
                """.trimIndent()
            tags =
                listOf(
                    "pdf",
                    "epub",
                    "markdown",
                    "asciidoc",
                    "rag",
                    "knowledge-graph",
                    "text-extraction",
                    "chunking",
                    "kotlin",
                )
        }
    }
}

publishingConventions {
    publicationType = "PLUGIN"
    // CNV-20 pilot — the generic published-pin guard replaces the stale literal
    // check: expected version is injected from the published workspace catalogue.
    publishedPinArtifact = "codex-plugin"
    publishedPinExpectedVersion =
        ws.versions.codex.plugin
            .get()
    publishedPinPluginId = "education.cccp.codex"
    pomName = gradlePlugin.plugins.getByName("codexDocPipeline").displayName
    pomDescription = gradlePlugin.plugins.getByName("codexDocPipeline").description
}

publishing {
    repositories {
        mavenCentral()
        maven {
            name = "localRepo"
            url = uri(rootProject.layout.buildDirectory.dir("local-repo"))
        }
    }
}

kotlin {
    compilerOptions {
        freeCompilerArgs.addAll("-Xjsr305=strict")
    }
}

koverConventions {
    enabled = true
    // Kover 0.9.8 cannot instrument the TestKit (on-fly agent): keep the
    // reports off `check` (documented limitation) while still configuring the
    // measured source sets centrally.
    htmlOnCheck = false
    xmlOnCheck = false
}

// NOTE: Kover 0.9.8 does not support offline instrumentation (same limitation as 0.9.1).
// Gradle TestKit (ProjectBuilder) loads plugin bytecode in a separate
// classloader that the on-fly agent cannot intercept.
// This means tests for CodexPlugin, CodexExtension etc. pass but
// their coverage is not counted by Kover.
// Upgrade to Kover 1.x+ for offline instrumentation support (when released).

// ── CNV-19.2 — focused Cucumber runners, declarative (one spec per suite) ──────
// The `cucumber` convention registers each runner with the standard classpath,
// JUnit Platform (Cucumber engine only), runner filter, feature path and tags.
// `registerBaseTask = false`: codex only needs the focused runners (the full
// suite is exercised by the dedicated shards), not an aggregate `cucumberTest`.
cucumberConventions {
    registerBaseTask = false
    additionalTasks =
        listOf(
            CucumberTaskSpec(
                name = "cucumberTestLicence",
                runnerClass = "codex.bdd.CodexLicenceCucumberRunner",
                features = listOf("src/test/resources/features/codex_export_routed.feature"),
                tags = listOf("@licence", "@routing", "not @wip", "not @integration"),
                description = "Runs the codex_export_routed.feature Cucumber suite (CDX-5-3 licence routing)",
                alwaysRerun = true,
            ),
            CucumberTaskSpec(
                name = "cucumberTestOntology",
                runnerClass = "codex.bdd.CodexOntologyCucumberRunner",
                features = listOf("src/test/resources/features/codex_derive_ontology.feature"),
                tags = listOf("@ontology", "@derivation", "not @wip", "not @integration"),
                description = "Runs the codex_derive_ontology.feature Cucumber suite (CDX-3-3 ontology derivation)",
                alwaysRerun = true,
            ),
            CucumberTaskSpec(
                name = "cucumberTestEnrichment",
                runnerClass = "codex.bdd.CodexEnrichmentCucumberRunner",
                features = listOf("src/test/resources/features/codex_enrich_json_ldd.feature"),
                tags = listOf("@enrichment", "not @wip", "not @integration"),
                description = "Runs the codex_enrich_json_ldd.feature Cucumber suite (CDX-4-4 enrichment)",
                alwaysRerun = true,
            ),
            CucumberTaskSpec(
                name = "cucumberTestPipelineRouting",
                runnerClass = "codex.bdd.CodexLicencePipelineCucumberRunner",
                features = listOf("src/test/resources/features/codex_licence_routing.feature"),
                tags = listOf("@licence", "@routing", "not @wip", "not @integration"),
                description = "Runs the codex_licence_routing.feature Cucumber suite (CDX-6-3 pipeline routing)",
                alwaysRerun = true,
            ),
            CucumberTaskSpec(
                name = "cucumberTestPipelineUnify",
                runnerClass = "codex.bdd.CodexPipelineUnifyCucumberRunner",
                features = listOf("src/test/resources/features/codex_pipeline_unified_chunking.feature"),
                tags = listOf("@pipeline", "@unify", "not @wip", "not @integration"),
                description = "Runs the codex_pipeline_unified_chunking.feature Cucumber suite (CDX-UNIFY-2)",
                alwaysRerun = true,
            ),
            CucumberTaskSpec(
                name = "cucumberTestSessionMemory",
                runnerClass = "codex.bdd.CodexSessionMemoryCucumberRunner",
                features = listOf("src/test/resources/features/codex_session_memory.feature"),
                tags = listOf("@session-memory", "not @wip", "not @integration"),
                description = "Runs the codex_session_memory.feature Cucumber suite (CDX-RC-04-4 session memory)",
                alwaysRerun = true,
            ),
            CucumberTaskSpec(
                name = "cucumberTestOcr",
                runnerClass = "codex.bdd.CodexOcrCucumberRunner",
                features = listOf("src/test/resources/features/ocr-pipeline.feature"),
                tags = listOf("@ocr-boundary", "not @wip", "not @integration"),
                description = "Runs the ocr-pipeline.feature @ocr-boundary Cucumber suite (CDX-OCR-4 boundary)",
                alwaysRerun = true,
            ),
            CucumberTaskSpec(
                name = "cucumberTestOcrQuality",
                runnerClass = "codex.bdd.CodexOcrQualityCucumberRunner",
                features = listOf("src/test/resources/features/codex_ocr_quality.feature"),
                tags = listOf("@ocr-quality", "not @wip", "not @integration"),
                description = "Runs the codex_ocr_quality.feature Cucumber suite (OCR-QUALITY-1 true confidence)",
                alwaysRerun = true,
            ),
            CucumberTaskSpec(
                name = "cucumberTestDoubtBridge",
                runnerClass = "codex.bdd.CodexDoubtBridgeCucumberRunner",
                features = listOf("src/test/resources/features/codex_doubt_bridge.feature"),
                tags = listOf("@doubt-bridge", "not @wip", "not @integration"),
                description = "Runs the codex_doubt_bridge.feature Cucumber suite (CDX-DOUBT-BRIDGE)",
                alwaysRerun = true,
            ),
            CucumberTaskSpec(
                name = "cucumberTestPageProvenance",
                runnerClass = "codex.bdd.CodexPageProvenanceCucumberRunner",
                features = listOf("src/test/resources/features/codex_page_provenance.feature"),
                tags = listOf("@provenance", "not @wip", "not @integration"),
                description = "Runs the codex_page_provenance.feature Cucumber suite (CDX-PAGE-PROVENANCE-4)",
                alwaysRerun = true,
            ),
            CucumberTaskSpec(
                name = "cucumberTestTocNoise",
                runnerClass = "codex.bdd.CodexTocNoiseCucumberRunner",
                features = listOf("src/test/resources/features/codex_toc_noise.feature"),
                tags = listOf("@toc-noise", "not @wip", "not @integration"),
                description = "Runs the codex_toc_noise.feature Cucumber suite (C-4 TOC noise)",
                alwaysRerun = true,
            ),
        )
}

// GBL-019 US-4 — the deliverable smoke drives the production acquisition domain
// in-process (SemanticChunker, TocNoiseDetector, PageProvenanceResolver), so the
// functional test classpath needs the plugin's own classes (same seam the
// document and capsule pilots use).
configurations.named("functionalTestImplementation") {
    dependencies.add(project.dependencies.create(project.files(sourceSets.main.get().output)))
}

// GBL-019 US-4 — the deliverable is a *usable* `chunks.json` (non-empty, page
// provenance joined, doubt transported), proven by the @Tag("smoke")
// CodexSmokeTest. Declaring the deliverable enables `verifySmokeCoverage`.
smoke {
    deliverable = "chunks"
}

// GBL-019 US-4 — kover aggregates every Test task into its total report, which
// would drag `smokeTest` back into `check` (the smoke convention forbids it).
plugins.withId("org.jetbrains.kotlinx.kover") {
    extensions.configure<kotlinx.kover.gradle.plugin.dsl.KoverProjectExtension> {
        currentProject {
            instrumentation { disabledForTestTasks.add("smokeTest") }
        }
    }
}
