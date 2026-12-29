package codex.tasks

import codex.ontology.OntologyDeriver
import codex.ontology.OntologyMapping
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import org.gradle.api.DefaultTask
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.work.DisableCachingByDefault

/**
 * Derives an [OntologyMapping] from the SQL LMD script produced by
 * [ImportBookSqlTask] and the LDD nodes produced by
 * [AsciiDocToJsonLddTask].
 *
 * The computed mapping exposes three archetypal views (P1-19 spec):
 * bounded contexts (FK connectivity), aggregates (CASCADE roots),
 * and value objects (tables without outgoing FK). The result is
 * written as JSON for downstream consumers (knowledge graph,
 * documentation, DDD analysis).
 *
 * @property sqlFile input SQL DDL/INSERT script (output of `collectBookSql`).
 * @property jsonFile input JSON LDD file (output of `transformToJsonLdd`).
 * @property outputFile output JSON ontology mapping file.
 */
@DisableCachingByDefault(because = "SQL LMD → ontology mapping — deterministic pure computation, non-cacheable")
public abstract class DeriveOntologyTask : DefaultTask() {
    public companion object {
        // `prettyPrintIndent` is still experimental in kotlinx.serialization
        // (no stable equivalent preserves the 2-space indent), so the format
        // is opted-in once here and reused — pattern AsciiDocToJsonLddTask.
        @OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
        private val prettyJson =
            Json {
                prettyPrint = true
                prettyPrintIndent = "  "
            }
    }

    @get:InputFile
    @get:PathSensitive(PathSensitivity.RELATIVE)
    public abstract val sqlFile: RegularFileProperty

    @get:InputFile
    @get:PathSensitive(PathSensitivity.RELATIVE)
    public abstract val jsonFile: RegularFileProperty

    @get:OutputFile
    public abstract val outputFile: RegularFileProperty

    @TaskAction
    public fun derive() {
        val sqlInput = sqlFile.asFile.get()
        val lddInput = jsonFile.asFile.get()
        val output = outputFile.asFile.get()

        logger.lifecycle("[codex] deriveOntology : ${sqlInput.name} + ${lddInput.name} -> ${output.name}")

        val json = Json { ignoreUnknownKeys = true }
        val lddNodes = json.decodeFromString(ListSerializer(LddNode.serializer()), lddInput.readText())

        val mapping = OntologyDeriver.derive(lddNodes, sqlInput.readText())

        output.writeText(prettyJson.encodeToString(OntologyMapping.serializer(), mapping))

        logger.lifecycle(
            "[codex] ontology : ${mapping.boundedContexts.size} bounded contexts, " +
                "${mapping.aggregates.size} aggregates, ${mapping.valueObjects.size} value objects",
        )
    }
}
