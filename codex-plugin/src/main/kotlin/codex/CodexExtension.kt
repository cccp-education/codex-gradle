package codex

import org.gradle.api.provider.Property

/**
 * Gradle extension `codex { ... }` for configuring the document pipeline.
 *
 * Allows setting the license zone and PostgreSQL/pgvector connection parameters.
 *
 * ```kotlin
 * codex {
 *     zone = LicenseZone.OSS
 *     pgvectorHost = "localhost"
 *     pgvectorPort = "5432"
 * }
 * ```
 *
 * @property zone project license zone (OSS/CSS/UNKNOWN)
 * @property pgvectorHost PostgreSQL/pgvector server host (default: "localhost")
 * @property pgvectorPort PostgreSQL/pgvector server port (default: "5432")
 * @property pgvectorDatabase database name (default: "codex")
 * @property pgvectorUser PostgreSQL username (default: "codex")
 * @property pgvectorPassword PostgreSQL password (default: "codex")
 */
public abstract class CodexExtension {
    public abstract val zone: Property<LicenseZone>

    public abstract val pgvectorHost: Property<String>
    public abstract val pgvectorPort: Property<String>
    public abstract val pgvectorDatabase: Property<String>
    public abstract val pgvectorUser: Property<String>
    public abstract val pgvectorPassword: Property<String>

    public abstract val ocrLanguage: Property<String>

    /**
     * OCR-QUALITY-2 — real-confidence threshold below which an acquired page is
     * flagged `LOW_CONFIDENCE` in the quality report (default: 0.5).
     */
    public abstract val ocrLowConfidenceThreshold: Property<Double>

    /**
     * When `true`, `transformCorpusToPdf` routes its output to `OSS/` or
     * `office/` based on the license detected in the source PDF. When
     * `false` (default), the output goes to the configured `outputFile`
     * (backward compat).
     */
    public abstract val licenceRouting: Property<Boolean>

    /**
     * CDX-DOUBT-BRIDGE-2 — when `true`, `generateCompositeContext` drops the
     * chunks flagged doubtful by the OCR policy from the Docs channel instead
     * of annotating them. Default `false` — doubtful chunks are kept and
     * annotated with the `[DOUBTFUL confidence=…]` marker (backward compat).
     */
    public abstract val excludeDoubtfulDocs: Property<Boolean>
}
