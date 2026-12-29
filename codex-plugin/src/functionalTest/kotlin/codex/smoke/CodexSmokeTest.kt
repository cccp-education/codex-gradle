package codex.smoke

import codebase.store.DocumentChunk
import codebase.store.DoubtfulChunk
import codex.provenance.ChunkPageProvenance
import codex.provenance.PageProvenanceResolver
import codex.provenance.TocPageIndex
import codex.tasks.SemanticChunker
import codex.tasks.TocNoiseDetector
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * GBL-019 US-4 — deliverable smoke of the acquisition pipeline (pilot).
 *
 * The smoke replays the **production** acquisition domain on a reduced,
 * versioned fixture of three pages (one of them carries the OCR `[ILLISIBLE]`
 * marker): [SemanticChunker] produces the chunks, [TocNoiseDetector] overlays
 * the doubt (OCR markers + TOC pollution) and [PageProvenanceResolver] joins
 * every chunk to its source page through the TOC.
 *
 * The artefact is `chunks.json` — the very file the `chunkDocument` task writes,
 * serialized identically. The smoke asserts *usage* properties: the corpus is
 * non-empty, the page join rate is high enough to be trustworthy, and the
 * doubt survives the transport (a doubtful chunk is traceable to a page).
 *
 * The verdict is recorded as TSV in the `smoke.checksFile` system property file;
 * `writeSmokeReport` derives the verdict and writes `build/smoke/report.json`.
 */
@Tag("smoke")
class CodexSmokeTest {
    @field:TempDir
    lateinit var workDir: File

    @OptIn(ExperimentalSerializationApi::class)
    private val json =
        Json {
            prettyPrint = true
            prettyPrintIndent = "  "
            ignoreUnknownKeys = true
        }

    @Test
    fun `three pages produce a chunks json with page provenance and transported doubt`() {
        val started = System.currentTimeMillis()
        val checks = mutableListOf<Check>()
        var failure: Throwable? = null
        try {
            produce(checks)
        } catch (e: Throwable) {
            checks += Check(id = "smoke-harness", passed = false, detail = "${e.javaClass.simpleName}: ${e.message}")
            failure = e
        } finally {
            writeChecks(checks, System.currentTimeMillis() - started)
        }
        failure?.let { throw it }

        assertEquals(emptyList(), checks.filterNot { it.passed }, "every smoke check must pass")
    }

    private fun produce(checks: MutableList<Check>) {
        val book = fixture("smoke/book.md")
        val toc = fixture("smoke/toc.adoc")
        val text = book.readText()
        val tocSections = TocPageIndex.parse(toc.readText())
        assertTrue(tocSections.isNotEmpty(), "the fixture TOC must parse into section → page entries")

        val chunks = SemanticChunker.chunk(text, sourceDocument = "smoke-book", license = "CC-BY-4.0")
        checks += Check(id = "chunks-produced", passed = chunks.isNotEmpty(), detail = "chunks=${chunks.size}")

        // Production doubt overlay: OCR `[ILLISIBLE]` (N1 DoubtPolicy) + TOC noise.
        val doubtful = TocNoiseDetector.markDoubt(chunks).filter { it.doubt.doubtful }
        checks +=
            Check(
                id = "doubt-transported",
                passed = doubtful.isNotEmpty(),
                detail = "doubtful=${doubtful.size} ids=${doubtful.map { it.chunk.id }}",
            )

        val provenance = PageProvenanceResolver.resolve(chunks, tocSections, qualityReport = null)
        val joinRate = PageProvenanceResolver.joinRate(provenance)
        checks +=
            Check(
                id = "page-join-rate",
                passed = joinRate >= MIN_JOIN_RATE,
                detail = "joinRate=${"%.2f".format(joinRate)} (expected >= ${"%.2f".format(MIN_JOIN_RATE)})",
            )

        val chunksFile = workDir.resolve("chunks.json")
        chunksFile.writeText(json.encodeToString(chunks))
        val reloaded = json.decodeFromString<List<DocumentChunk>>(chunksFile.readText())
        checks +=
            Check(
                id = "chunks-json-roundtrip",
                passed = reloaded.map { it.id } == chunks.map { it.id },
                detail = "chunks.json=${chunksFile.name} reloaded=${reloaded.size}/${chunks.size}",
            )

        // Usage property — the doubt is *traceable to a page*: the chain the
        // CB-PAGE-PROVENANCE / DOUBT-BRIDGE EPICs were built for.
        val traceable = traceableDoubt(doubtful, provenance)
        checks +=
            Check(
                id = "doubt-traceable-to-page",
                passed = traceable.isNotEmpty(),
                detail = "doubtful chunks with a page=${traceable.map { "${it.chunkId}->${it.pages}" }}",
            )
        assertTrue(traceable.isNotEmpty(), "a doubtful chunk must resolve to its source page")
    }

    /** Doubtful chunks whose provenance resolved at least one page. */
    private fun traceableDoubt(
        doubtful: List<DoubtfulChunk>,
        provenance: List<ChunkPageProvenance>,
    ): List<ChunkPageProvenance> {
        val doubtfulIds = doubtful.map { it.chunk.id }.toSet()
        return provenance.filter { it.chunkId in doubtfulIds && it.pages.isNotEmpty() }
    }

    private fun fixture(path: String): File {
        val resource = javaClass.classLoader.getResource(path) ?: fail("fixture not found on the classpath: $path")
        return File(resource.toURI())
    }

    private fun writeChecks(
        checks: List<Check>,
        durationMs: Long,
    ) {
        val target = System.getProperty("smoke.checksFile") ?: return
        val file = File(target)
        file.parentFile?.mkdirs()
        file.writeText(
            buildString {
                appendLine("artifact=chunks")
                appendLine("durationMs=$durationMs")
                checks.forEach { check ->
                    appendLine("${if (check.passed) "PASS" else "FAIL"}\t${check.id}\t${check.detail}")
                }
            },
        )
    }

    private data class Check(
        val id: String,
        val passed: Boolean,
        val detail: String,
    )

    private companion object {
        /** Three sections, three TOC rows: the join is expected to be complete. */
        const val MIN_JOIN_RATE = 0.8
    }
}
