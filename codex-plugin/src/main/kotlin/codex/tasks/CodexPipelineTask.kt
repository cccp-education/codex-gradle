package codex.tasks

import codex.LicenseZone
import codex.LicenseZoneDetector
import codex.licence.LicenseRouter
import codex.licence.PdfLicenseDetector
import kotlinx.serialization.Serializable
import org.apache.pdfbox.Loader
import org.apache.pdfbox.text.PDFTextStripper
import org.apache.pdfbox.text.TextPosition
import org.apache.tika.metadata.Metadata
import org.apache.tika.parser.AutoDetectParser
import org.apache.tika.parser.ParseContext
import org.apache.tika.sax.ToXMLContentHandler
import org.gradle.api.DefaultTask
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputDirectory
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.Optional
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.work.DisableCachingByDefault
import org.w3c.dom.Element
import org.w3c.dom.Node
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import codex.Metadata as CodexMetadata

@Serializable
public data class PipelineResult(
    val sourceDocument: String,
    val format: String,
    val license: String,
    val totalDocuments: Int,
    val totalChunks: Int,
    val output: String,
)

@DisableCachingByDefault(because = "PDF/Tika/ONNX extraction pipeline — external processes, non-cacheable")
public abstract class CodexPipelineTask : DefaultTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.RELATIVE)
    public abstract val sourceFile: RegularFileProperty

    @get:Optional
    @get:Input
    public abstract val licenseName: Property<String>

    @get:OutputFile
    public abstract val outputFile: RegularFileProperty

    @get:Input
    public abstract val pgHost: Property<String>

    @get:Input
    public abstract val pgPort: Property<String>

    @get:Input
    public abstract val pgDatabase: Property<String>

    @get:Input
    public abstract val pgUser: Property<String>

    @get:Input
    public abstract val pgPassword: Property<String>

    @get:Optional
    @get:Input
    public abstract val batchSize: Property<String>

    /**
     * When `true`, the pipeline routes its output to `baseDir/OSS/` or
     * `baseDir/office/` based on the license detected in the PDF source
     * via [PdfLicenseDetector] + [LicenseRouter]. When `false` (default),
     * the output is written to [outputFile] (backward compat).
     */
    @get:Input
    public abstract val licenceRouting: Property<Boolean>

    /**
     * Base directory under which zone subdirectories (`OSS/`, `office/`)
     * are resolved when [licenceRouting] is enabled.
     */
    @get:Optional
    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    public abstract val baseDir: DirectoryProperty

    /**
     * Fallback license zone used when the PDF content yields
     * [LicenseZone.UNKNOWN]. Defaults to [LicenseZone.UNKNOWN]
     * (which routes to `office/` per [LicenseRouter]).
     */
    @get:Optional
    @get:Input
    public abstract val fallbackZone: Property<LicenseZone>

    init {
        // Backward compat : licenceRouting defaults to false.
        // Without this convention, querying the property before it is
        // explicitly set throws MissingValueException (Gradle 9 strictness).
        licenceRouting.convention(false)
    }

    @TaskAction
    public fun pipeline() {
        val file = sourceFile.asFile.get()
        val format =
            when {
                file.name.lowercase().endsWith(".pdf") -> "PDF"
                file.name.lowercase().endsWith(".epub") -> "EPUB"
                else -> "UNKNOWN"
            }

        logger.lifecycle("[codex] transformCorpusToPdf : ${file.name} (format=$format)")

        val adocContent =
            when (format) {
                "PDF" -> extractPdf(file)
                "EPUB" -> extractEpub(file)
                else -> throw IllegalArgumentException("Format non supporté: $format")
            }
        val mdContent = convertToMd(adocContent)
        val license = licenseName.orNull ?: LicenseZoneDetector.detect(file.absolutePath).name
        val chunks = SemanticChunker.chunk(mdContent, file.name, license)

        val output = resolveOutput(file, format)
        output.writeText(adocContent)

        logger.lifecycle("[codex] ✓ transformCorpusToPdf termine — ${chunks.size} chunks, format=$format → ${output.absolutePath}")

        val codexMetadata =
            CodexMetadata.forBrooklyn(
                type = "pipeline",
                model = "onnx-local",
                sessions = 1,
                dependencies = listOf("queens"),
            )
        CodexMetadata.writeTo(output.parentFile, codexMetadata)
    }

    /**
     * Resolves the output file location according to [licenceRouting].
     *
     * When routing is disabled (default), the output goes to [outputFile]
     * (backward compat). When enabled, [PdfLicenseDetector] scans the
     * source PDF, [LicenseRouter] resolves the target directory under
     * [baseDir], and the output file name is derived from the source
     * file name (stem + `.adoc`).
     */
    private fun resolveOutput(
        source: java.io.File,
        format: String,
    ): File {
        if (!licenceRouting.getOrElse(false)) {
            return outputFile.asFile.get()
        }
        val base = baseDir.asFile.get()
        val detected =
            if (format == "PDF") {
                PdfLicenseDetector.detect(source)
            } else {
                LicenseZone.UNKNOWN
            }
        val effective =
            if (detected == LicenseZone.UNKNOWN) {
                fallbackZone.getOrElse(LicenseZone.UNKNOWN)
            } else {
                detected
            }
        val routed = LicenseRouter.route(effective, base)
        routed.mkdirs()
        val stem = source.nameWithoutExtension
        return File(routed, "$stem.adoc")
    }

    private fun extractPdf(pdfFile: java.io.File): String {
        Loader.loadPDF(pdfFile).use { document ->
            val allLines = mutableListOf<ExtractBookStructureTask.PositionedLine>()
            for (pageIndex in 0 until document.numberOfPages) {
                val stripper =
                    object : PDFTextStripper() {
                        val linesForPage = mutableListOf<ExtractBookStructureTask.PositionedLine>()

                        init {
                            sortByPosition = true
                            lineSeparator = "\n"
                            startPage = pageIndex + 1
                            endPage = pageIndex + 1
                        }

                        override fun writeString(
                            text: String,
                            textPositions: List<TextPosition>,
                        ) {
                            if (text.isBlank()) return
                            val y = textPositions.firstOrNull()?.yDirAdj?.toDouble() ?: 0.0
                            val x = textPositions.firstOrNull()?.xDirAdj?.toDouble() ?: 0.0
                            val fs = textPositions.maxOfOrNull { it.fontSizeInPt.toDouble() } ?: 0.0
                            val fn = textPositions.firstOrNull()?.font?.name
                            linesForPage.add(
                                ExtractBookStructureTask.PositionedLine(
                                    text.replace("\\s+".toRegex(), " ").trim(),
                                    fs.toFloat(),
                                    FontStyleDetector.detect(fn ?: ""),
                                    y.toFloat(),
                                ),
                            )
                        }
                    }
                stripper.getText(document)
                allLines.addAll(stripper.linesForPage)
            }
            return buildPdfAdoc(allLines)
        }
    }

    private fun buildPdfAdoc(lines: List<ExtractBookStructureTask.PositionedLine>): String {
        if (lines.isEmpty()) return "= [Document vide]\n\n"
        val nonCode = lines.filter { it.fontStyle != FontStyle.MONOSPACE }
        val sizes = nonCode.map { it.fontSize.toDouble() }
        val max = sizes.maxOrNull() ?: 0.0
        val min = sizes.minOrNull() ?: 0.0
        val range = max - min
        val h1 = if (range <= 0.5) max + 0.1 else max * 0.95
        val h2 = if (range <= 0.5) max + 0.1 else max * 0.75
        val h3 = if (range <= 0.5) max + 0.1 else max * 0.50

        val sb = StringBuilder()
        sb.appendLine("= Structure extraite du PDF")
        sb.appendLine()
        sb.appendLine("[NOTE]")
        sb.appendLine("====")
        sb.appendLine("Document genere automatiquement — pipeline auto-detection PDF/EPUB.")
        sb.appendLine("====")
        sb.appendLine()

        var pending = 0
        val codeLines = mutableListOf<String>()
        var inCode = false

        fun flush() {
            if (codeLines.isNotEmpty()) {
                sb.appendLine("[source,text]")
                sb.appendLine("----")
                codeLines.forEach { sb.appendLine(it) }
                sb.appendLine("----")
                sb.appendLine()
            }
            codeLines.clear()
            inCode = false
        }

        for (line in lines) {
            val isMono = line.fontStyle.isMonospace()
            val isBold = line.fontStyle.isBold() && !isMono
            if (isMono) {
                if (!inCode) {
                    flush()
                    inCode = true
                }
                codeLines.add(line.text)
                continue
            }
            if (inCode) flush()
            if (line.text.isBlank()) {
                pending++
                continue
            }
            val lvl =
                when {
                    line.fontSize.toDouble() >= h1 && isBold -> 1
                    line.fontSize.toDouble() >= h1 -> 2
                    line.fontSize.toDouble() >= h2 && isBold -> 2
                    line.fontSize.toDouble() >=
                        h2 -> 3
                    line.fontSize.toDouble() >= h3 && isBold -> 3
                    else -> 0
                }
            if (pending > 0) {
                sb.appendLine()
                pending = 0
            }
            when (lvl) {
                1 -> {
                    sb.appendLine()
                    sb.appendLine("= ${line.text}")
                    sb.appendLine()
                    pending = 0
                }
                2 -> {
                    sb.appendLine()
                    sb.appendLine("== ${line.text}")
                    sb.appendLine()
                    pending =
                        0
                }
                3 -> {
                    sb.appendLine()
                    sb.appendLine("=== ${line.text}")
                    sb.appendLine()
                    pending = 0
                }
                else -> sb.appendLine(line.text)
            }
        }
        if (inCode) flush()
        return sb.toString().trimEnd() + "\n"
    }

    private fun extractEpub(epubFile: java.io.File): String {
        val parser = AutoDetectParser()
        val handler = ToXMLContentHandler()
        epubFile.inputStream().use { parser.parse(it, handler, Metadata(), ParseContext()) }
        val xhtml = handler.toString()
        if (xhtml.isBlank()) return "= [EPUB vide]\n\n"

        val factory = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
        val doc = factory.newDocumentBuilder().parse(xhtml.byteInputStream())
        val body = findElement(doc.documentElement, "body") ?: return "= [EPUB vide]\n\n"

        val sb = StringBuilder()
        sb.appendLine("= Structure extraite de l'EPUB")
        sb.appendLine()
        sb.appendLine("[NOTE]")
        sb.appendLine("====")
        sb.appendLine("Document genere automatiquement — pipeline auto-detection PDF/EPUB.")
        sb.appendLine("====")
        sb.appendLine()
        traverse(body, sb)
        return sb.toString().trimEnd() + "\n"
    }

    private fun findElement(
        node: Node,
        tagName: String,
    ): Element? {
        if (node.nodeType == Node.ELEMENT_NODE) {
            val el = node as Element
            if (el.localName.equals(tagName, ignoreCase = true)) return el
            for (i in 0 until el.childNodes.length) {
                findElement(el.childNodes.item(i), tagName)?.let { return it }
            }
        }
        return null
    }

    private fun traverse(
        element: Element,
        sb: StringBuilder,
    ) {
        for (i in 0 until element.childNodes.length) traverseNode(element.childNodes.item(i), sb)
    }

    private fun traverseNode(
        node: Node,
        sb: StringBuilder,
    ) {
        when (node.nodeType) {
            Node.ELEMENT_NODE -> {
                val el = node as Element
                when (el.localName.lowercase()) {
                    "h1" -> {
                        sb.appendLine()
                        sb.appendLine("= ${el.textContent.trim()}")
                        sb.appendLine()
                    }
                    "h2" -> {
                        sb.appendLine()
                        sb.appendLine("== ${el.textContent.trim()}")
                        sb.appendLine()
                    }
                    "h3" -> {
                        sb.appendLine()
                        sb.appendLine("=== ${el.textContent.trim()}")
                        sb.appendLine()
                    }
                    "h4" -> {
                        sb.appendLine()
                        sb.appendLine("==== ${el.textContent.trim()}")
                        sb.appendLine()
                    }
                    "h5" -> {
                        sb.appendLine()
                        sb.appendLine("===== ${el.textContent.trim()}")
                        sb.appendLine()
                    }
                    "h6" -> {
                        sb.appendLine()
                        sb.appendLine("====== ${el.textContent.trim()}")
                        sb.appendLine()
                    }
                    "pre" -> {
                        val code = el.textContent.trimEnd()
                        if (code.isNotBlank()) {
                            sb.appendLine("[source,text]")
                            sb.appendLine("----")
                            code.lines().forEach { sb.appendLine(it) }
                            sb.appendLine("----")
                            sb.appendLine()
                        }
                    }
                    "p", "div" -> sb.appendLine(el.textContent.trim())
                    else -> traverse(el, sb)
                }
            }
            Node.TEXT_NODE -> {
                val txt = node.textContent.trim()
                if (txt.isNotBlank()) sb.appendLine(txt)
            }
        }
    }

    private fun convertToMd(adoc: String): String {
        val lines = adoc.lines()
        val sb = StringBuilder()
        val codeBlockCollector = mutableListOf<String>()
        var inCodeBlock = false
        var codeLanguage = "text"

        fun flushCodeBlock() {
            if (codeBlockCollector.isNotEmpty()) {
                sb.appendLine("```$codeLanguage")
                codeBlockCollector.forEach { sb.appendLine(it) }
                sb.appendLine("```")
                sb.appendLine()
                codeBlockCollector.clear()
            }
            inCodeBlock = false
            codeLanguage = "text"
        }

        var pendingBlank = 0

        for ((idx, line) in lines.withIndex()) {
            val trimmed = line.trim()
            if (trimmed.startsWith("//")) continue
            if (inCodeBlock) {
                if (trimmed == "----") {
                    flushCodeBlock()
                    pendingBlank = 0
                } else {
                    codeBlockCollector.add(line)
                }
                continue
            }
            if (trimmed == "----") continue
            if (trimmed.startsWith("[source,")) {
                flushCodeBlock()
                codeLanguage = Regex("""\[source,(\w+)]""").find(trimmed)?.groupValues?.get(1) ?: "text"
                inCodeBlock = true
                codeBlockCollector.clear()
                continue
            }
            if (trimmed.startsWith("[") && trimmed.endsWith("]") && trimmed.getOrNull(1) != null && trimmed[1].isUpperCase()) {
                val label = trimmed.removeSurrounding("[", "]").lowercase()
                sb.appendLine("> **${label.replaceFirstChar { it.uppercase() }}**")
                pendingBlank = 0
                continue
            }
            if (trimmed == "====") {
                sb.appendLine()
                pendingBlank = 0
                continue
            }

            val headingRegex = Regex("""^(=+)\s+(.+)$""")
            val headingMatch = headingRegex.find(trimmed)
            if (headingMatch != null) {
                val level = headingMatch.groupValues[1].length
                val title = headingMatch.groupValues[2]
                val prefix = "#".repeat(level.coerceAtMost(6))
                if (pendingBlank > 0) sb.appendLine()
                sb.appendLine("$prefix $title")
                sb.appendLine()
                pendingBlank = 0
                continue
            }

            if (trimmed.isBlank()) {
                pendingBlank++
                continue
            }
            if (pendingBlank >= 2) sb.appendLine()
            sb.appendLine(trimmed)
            pendingBlank = 0
        }
        flushCodeBlock()
        return sb.toString().trimEnd() + "\n"
    }
}
