import org.gradle.plugin.compatibility.compatibility

plugins {
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.plugin.publish)
    alias(libs.plugins.codebase)
    id("education.cccp.build.gradle-plugin") version "0.0.22"
    id("education.cccp.build.publishing") version "0.0.22"
    id("education.cccp.build.lint") version "0.0.22"
    id("education.cccp.build.kover") version "0.0.22"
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
            force("org.jetbrains.kotlin:kotlin-stdlib:2.3.21")
            force("org.jetbrains.kotlin:kotlin-stdlib-jdk8:2.3.21")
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
val centralChannel = providers.gradleProperty("channel").getOrElse("central") == "central"

dependencies {
    // Import BOM — CNV-16: the JitPack BOM POM is not a valid *platform*
    // (rewritten as plain dependencies, no module metadata), so the platform
    // stays on the last Maven Central release; the guard's injected value is the
    // same literal (no drift).
    if (centralChannel) {
        implementation(platform("education.cccp:workspace-bom:0.0.140"))
    } else {
        implementation(platform("com.github.cccp-education.workspace-bom:workspace-bom:0.0.136"))
    }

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
    implementation(ws.codebase.plugin)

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
    website = "https://cccp.education/"
    vcsUrl = "https://github.com/cccp-education/codex"
    plugins {
        create("codexDocPipeline") {
            id = "education.cccp.codex"
            implementationClass = "codex.CodexPlugin"
            displayName = "Codex — Pipeline d'acquisition de documents"
            description =
                """
                Pipeline Gradle d'acquisition de documents PDF/EPUB pour
                alimenter la base de connaissance RAG + Knowledge Graph.
                Extraction typographique, conversion Markdown/AsciiDoc,
                chunking sémantique, export structuré (JSON-L, Markdown, AsciiDoc).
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
            compatibility {
                features {
                    configurationCache.set(false)
                    isolatedProjects.set(false)
                }
            }
        }
    }
}

publishingConventions {
    publicationType = "PLUGIN"
}

publishing {
    publications {
        withType<MavenPublication> {
            pom {
                name.set(gradlePlugin.plugins.getByName("codexDocPipeline").displayName)
                description.set(gradlePlugin.plugins.getByName("codexDocPipeline").description)
            }
        }
    }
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

// ── CDX-5-3 — Dedicated Cucumber runner for licence routing (pattern S-082) ─────
// Scoped to CodexLicenceCucumberRunner so only codex_export_routed.feature runs,
// not the full src/test/resources/features/*.feature suite.
// Overrides cucumber.features from junit-platform.properties (which points to
// the full features dir for the default cucumberTest task).
tasks.register<Test>("cucumberTestLicence") {
    group = "verification"
    description = "Runs the codex_export_routed.feature Cucumber suite (CDX-5-3 licence routing)"
    testClassesDirs = sourceSets.getByName("test").output.classesDirs
    classpath = configurations.getByName("testRuntimeClasspath") +
        sourceSets.getByName("test").output +
        sourceSets.getByName("main").output
    useJUnitPlatform {
        excludeEngines("junit-jupiter")
    }
    filter {
        includeTestsMatching("codex.bdd.CodexLicenceCucumberRunner")
    }
    systemProperty("cucumber.junit-platform.naming-strategy", "long")
    systemProperty("cucumber.features", "src/test/resources/features/codex_export_routed.feature")
    systemProperty("cucumber.filter.tags", "@licence and @routing and not @wip and not @integration")
    shouldRunAfter(tasks.named("test"))
    outputs.upToDateWhen { false }
}

// ── CDX-3-3 — Dedicated Cucumber runner for ontology derivation (pattern S-082) ─
// Scoped to CodexOntologyCucumberRunner so only codex_derive_ontology.feature runs,
// not the full src/test/resources/features/*.feature suite.
// Overrides cucumber.features from junit-platform.properties (which points to
// the full features dir for the default cucumberTest task).
tasks.register<Test>("cucumberTestOntology") {
    group = "verification"
    description = "Runs the codex_derive_ontology.feature Cucumber suite (CDX-3-3 ontology derivation)"
    testClassesDirs = sourceSets.getByName("test").output.classesDirs
    classpath = configurations.getByName("testRuntimeClasspath") +
        sourceSets.getByName("test").output +
        sourceSets.getByName("main").output
    useJUnitPlatform {
        excludeEngines("junit-jupiter")
    }
    filter {
        includeTestsMatching("codex.bdd.CodexOntologyCucumberRunner")
    }
    systemProperty("cucumber.junit-platform.naming-strategy", "long")
    systemProperty("cucumber.features", "src/test/resources/features/codex_derive_ontology.feature")
    systemProperty("cucumber.filter.tags", "@ontology and @derivation and not @wip and not @integration")
    shouldRunAfter(tasks.named("test"))
    outputs.upToDateWhen { false }
}

// ── CDX-4-4 — Dedicated Cucumber runner for JSON LDD enrichment (pattern S-082) ─
// Scoped to CodexEnrichmentCucumberRunner so only codex_enrich_json_ldd.feature runs,
// not the full src/test/resources/features/*.feature suite.
// Overrides cucumber.features from junit-platform.properties (which points to
// the full features dir for the default cucumberTest task).
tasks.register<Test>("cucumberTestEnrichment") {
    group = "verification"
    description = "Runs the codex_enrich_json_ldd.feature Cucumber suite (CDX-4-4 enrichment)"
    testClassesDirs = sourceSets.getByName("test").output.classesDirs
    classpath = configurations.getByName("testRuntimeClasspath") +
        sourceSets.getByName("test").output +
        sourceSets.getByName("main").output
    useJUnitPlatform {
        excludeEngines("junit-jupiter")
    }
    filter {
        includeTestsMatching("codex.bdd.CodexEnrichmentCucumberRunner")
    }
    systemProperty("cucumber.junit-platform.naming-strategy", "long")
    systemProperty("cucumber.features", "src/test/resources/features/codex_enrich_json_ldd.feature")
    systemProperty("cucumber.filter.tags", "@enrichment and not @wip and not @integration")
    shouldRunAfter(tasks.named("test"))
    outputs.upToDateWhen { false }
}

// ── CDX-6-3 — Dedicated Cucumber runner for pipeline licence routing (pattern S-082) ─
// Scoped to CodexLicencePipelineCucumberRunner so only codex_licence_routing.feature runs,
// not the full src/test/resources/features/*.feature suite.
// Overrides cucumber.features from junit-platform.properties (which points to
// the full features dir for the default cucumberTest task).
tasks.register<Test>("cucumberTestPipelineRouting") {
    group = "verification"
    description = "Runs the codex_licence_routing.feature Cucumber suite (CDX-6-3 pipeline routing)"
    testClassesDirs = sourceSets.getByName("test").output.classesDirs
    classpath = configurations.getByName("testRuntimeClasspath") +
        sourceSets.getByName("test").output +
        sourceSets.getByName("main").output
    useJUnitPlatform {
        excludeEngines("junit-jupiter")
    }
    filter {
        includeTestsMatching("codex.bdd.CodexLicencePipelineCucumberRunner")
    }
    systemProperty("cucumber.junit-platform.naming-strategy", "long")
    systemProperty("cucumber.features", "src/test/resources/features/codex_licence_routing.feature")
    systemProperty("cucumber.filter.tags", "@licence and @routing and not @wip and not @integration")
    shouldRunAfter(tasks.named("test"))
    outputs.upToDateWhen { false }
}

// CDX-UNIFY-2 : dedicated Cucumber suite for codex_pipeline_unified_chunking.feature.
// Scoped to CodexPipelineUnifyCucumberRunner so only the unified-chunking feature runs,
// not the full src/test/resources/features/*.feature suite.
// Pattern S-082 inline — mirrors cucumberTestPipelineRouting above.
tasks.register<Test>("cucumberTestPipelineUnify") {
    group = "verification"
    description = "Runs the codex_pipeline_unified_chunking.feature Cucumber suite (CDX-UNIFY-2)"
    testClassesDirs = sourceSets.getByName("test").output.classesDirs
    classpath = configurations.getByName("testRuntimeClasspath") +
        sourceSets.getByName("test").output +
        sourceSets.getByName("main").output
    useJUnitPlatform {
        excludeEngines("junit-jupiter")
    }
    filter {
        includeTestsMatching("codex.bdd.CodexPipelineUnifyCucumberRunner")
    }
    systemProperty("cucumber.junit-platform.naming-strategy", "long")
    systemProperty("cucumber.features", "src/test/resources/features/codex_pipeline_unified_chunking.feature")
    systemProperty("cucumber.filter.tags", "@pipeline and @unify and not @wip and not @integration")
    shouldRunAfter(tasks.named("test"))
    outputs.upToDateWhen { false }
}

// ── CDX-RC-04-4 — Dedicated Cucumber runner for session memory (pattern S-082) ─
// Scoped to CodexSessionMemoryCucumberRunner so only codex_session_memory.feature runs,
// not the full src/test/resources/features/*.feature suite.
// Overrides cucumber.features from junit-platform.properties (which points to
// the full features dir for the default cucumberTest task).
tasks.register<Test>("cucumberTestSessionMemory") {
    group = "verification"
    description = "Runs the codex_session_memory.feature Cucumber suite (CDX-RC-04-4 session memory)"
    testClassesDirs = sourceSets.getByName("test").output.classesDirs
    classpath = configurations.getByName("testRuntimeClasspath") +
        sourceSets.getByName("test").output +
        sourceSets.getByName("main").output
    useJUnitPlatform {
        excludeEngines("junit-jupiter")
    }
    filter {
        includeTestsMatching("codex.bdd.CodexSessionMemoryCucumberRunner")
    }
    systemProperty("cucumber.junit-platform.naming-strategy", "long")
    systemProperty("cucumber.features", "src/test/resources/features/codex_session_memory.feature")
    systemProperty("cucumber.filter.tags", "@session-memory and not @wip and not @integration")
    shouldRunAfter(tasks.named("test"))
    outputs.upToDateWhen { false }
}

// ── CDX-OCR-4 — Dedicated Cucumber runner for OCR boundary (pattern S-082) ─────
// Scoped to CodexOcrCucumberRunner so only ocr-pipeline.feature @ocr-boundary
// scenarios run, not the full src/test/resources/features/*.feature suite.
// Overrides cucumber.features from junit-platform.properties (which points to
// the full features dir for the default cucumberTest task).
tasks.register<Test>("cucumberTestOcr") {
    group = "verification"
    description = "Runs the ocr-pipeline.feature @ocr-boundary Cucumber suite (CDX-OCR-4 boundary)"
    testClassesDirs = sourceSets.getByName("test").output.classesDirs
    classpath = configurations.getByName("testRuntimeClasspath") +
        sourceSets.getByName("test").output +
        sourceSets.getByName("main").output
    useJUnitPlatform {
        excludeEngines("junit-jupiter")
    }
    filter {
        includeTestsMatching("codex.bdd.CodexOcrCucumberRunner")
    }
    systemProperty("cucumber.junit-platform.naming-strategy", "long")
    systemProperty("cucumber.features", "src/test/resources/features/ocr-pipeline.feature")
    systemProperty("cucumber.filter.tags", "@ocr-boundary and not @wip and not @integration")
    shouldRunAfter(tasks.named("test"))
    outputs.upToDateWhen { false }
}

// ── OCR-QUALITY-1 — Dedicated Cucumber runner for OCR true confidence (pattern S-082) ──
// Scoped to CodexOcrQualityCucumberRunner so only codex_ocr_quality.feature runs,
// not the full src/test/resources/features/*.feature suite.
// Overrides cucumber.features from junit-platform.properties (which points to
// the full features dir for the default cucumberTest task).
tasks.register<Test>("cucumberTestOcrQuality") {
    group = "verification"
    description = "Runs the codex_ocr_quality.feature Cucumber suite (OCR-QUALITY-1 true confidence)"
    testClassesDirs = sourceSets.getByName("test").output.classesDirs
    classpath = configurations.getByName("testRuntimeClasspath") +
        sourceSets.getByName("test").output +
        sourceSets.getByName("main").output
    useJUnitPlatform {
        excludeEngines("junit-jupiter")
    }
    filter {
        includeTestsMatching("codex.bdd.CodexOcrQualityCucumberRunner")
    }
    systemProperty("cucumber.junit-platform.naming-strategy", "long")
    systemProperty("cucumber.features", "src/test/resources/features/codex_ocr_quality.feature")
    systemProperty("cucumber.filter.tags", "@ocr-quality and not @wip and not @integration")
    shouldRunAfter(tasks.named("test"))
    outputs.upToDateWhen { false }
}

// ── CDX-DOUBT-BRIDGE — Dedicated Cucumber runner for the doubt bridge (pattern S-082) ──
// Scoped to CodexDoubtBridgeCucumberRunner so only codex_doubt_bridge.feature runs,
// not the full src/test/resources/features/*.feature suite.
// Overrides cucumber.features from junit-platform.properties (which points to
// the full features dir for the default cucumberTest task).
tasks.register<Test>("cucumberTestDoubtBridge") {
    group = "verification"
    description = "Runs the codex_doubt_bridge.feature Cucumber suite (CDX-DOUBT-BRIDGE)"
    testClassesDirs = sourceSets.getByName("test").output.classesDirs
    classpath = configurations.getByName("testRuntimeClasspath") +
        sourceSets.getByName("test").output +
        sourceSets.getByName("main").output
    useJUnitPlatform {
        excludeEngines("junit-jupiter")
    }
    filter {
        includeTestsMatching("codex.bdd.CodexDoubtBridgeCucumberRunner")
    }
    systemProperty("cucumber.junit-platform.naming-strategy", "long")
    systemProperty("cucumber.features", "src/test/resources/features/codex_doubt_bridge.feature")
    systemProperty("cucumber.filter.tags", "@doubt-bridge and not @wip and not @integration")
    shouldRunAfter(tasks.named("test"))
    outputs.upToDateWhen { false }
}

// ── CDX-PAGE-PROVENANCE-4 — Dedicated Cucumber runner for page provenance (pattern S-082) ──
// Scoped to CodexPageProvenanceCucumberRunner so only codex_page_provenance.feature
// runs, not the full src/test/resources/features/*.feature suite.
tasks.register<Test>("cucumberTestPageProvenance") {
    group = "verification"
    description = "Runs the codex_page_provenance.feature Cucumber suite (CDX-PAGE-PROVENANCE-4)"
    testClassesDirs = sourceSets.getByName("test").output.classesDirs
    classpath = configurations.getByName("testRuntimeClasspath") +
        sourceSets.getByName("test").output +
        sourceSets.getByName("main").output
    useJUnitPlatform {
        excludeEngines("junit-jupiter")
    }
    filter {
        includeTestsMatching("codex.bdd.CodexPageProvenanceCucumberRunner")
    }
    systemProperty("cucumber.junit-platform.naming-strategy", "long")
    systemProperty("cucumber.features", "src/test/resources/features/codex_page_provenance.feature")
    systemProperty("cucumber.filter.tags", "@provenance and not @wip and not @integration")
    shouldRunAfter(tasks.named("test"))
    outputs.upToDateWhen { false }
}

// ── C-4 (S-233) — Dedicated Cucumber runner for TOC noise (pattern S-082) ───────
// Scoped to CodexTocNoiseCucumberRunner so only codex_toc_noise.feature
// runs, not the full src/test/resources/features/*.feature suite.
tasks.register<Test>("cucumberTestTocNoise") {
    group = "verification"
    description = "Runs the codex_toc_noise.feature Cucumber suite (C-4 TOC noise)"
    testClassesDirs = sourceSets.getByName("test").output.classesDirs
    classpath = configurations.getByName("testRuntimeClasspath") +
        sourceSets.getByName("test").output +
        sourceSets.getByName("main").output
    useJUnitPlatform {
        excludeEngines("junit-jupiter")
    }
    filter {
        includeTestsMatching("codex.bdd.CodexTocNoiseCucumberRunner")
    }
    systemProperty("cucumber.junit-platform.naming-strategy", "long")
    systemProperty("cucumber.features", "src/test/resources/features/codex_toc_noise.feature")
    systemProperty("cucumber.filter.tags", "@toc-noise and not @wip and not @integration")
    shouldRunAfter(tasks.named("test"))
    outputs.upToDateWhen { false }
}
