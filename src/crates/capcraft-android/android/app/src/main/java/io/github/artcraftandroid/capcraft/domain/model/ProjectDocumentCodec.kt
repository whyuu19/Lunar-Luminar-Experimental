package io.github.artcraftandroid.capcraft.domain.model

import io.github.artcraftandroid.capcraft.domain.time.FrameDuration
import io.github.artcraftandroid.capcraft.domain.time.FramePosition
import io.github.artcraftandroid.capcraft.domain.time.RationalFrameRate
import java.math.BigDecimal

/** Small JSON value tree used by migrations; no Android or third-party JSON runtime is required. */
sealed interface ProjectDocumentValue {
    data class ObjectValue(val fields: Map<String, ProjectDocumentValue>) : ProjectDocumentValue
    data class ArrayValue(val items: List<ProjectDocumentValue>) : ProjectDocumentValue
    data class StringValue(val value: String) : ProjectDocumentValue
    data class NumberValue(val value: BigDecimal) : ProjectDocumentValue
    data class BooleanValue(val value: Boolean) : ProjectDocumentValue
    data object NullValue : ProjectDocumentValue
}

data class ProjectDocument(
    val schemaVersion: Int,
    val payload: ProjectDocumentValue.ObjectValue,
) {
    init { require(schemaVersion > 0) }
}

/** One explicit, loss-aware schema step. Each step must advance exactly one version. */
interface ProjectSchemaMigration {
    val fromVersion: Int
    val toVersion: Int
    fun migrate(document: ProjectDocument): ProjectDocument
}

sealed interface ProjectDecodeResult {
    data class Success(val project: ProjectSnapshot, val validation: ProjectValidationReport) : ProjectDecodeResult
    data class InvalidProject(val project: ProjectSnapshot, val validation: ProjectValidationReport) : ProjectDecodeResult
    data class UnsupportedSchema(val foundVersion: Int, val supportedVersion: Int) : ProjectDecodeResult
    data class InvalidDocument(val message: String) : ProjectDecodeResult
}

class ProjectDocumentException(message: String, cause: Throwable? = null) : IllegalArgumentException(message, cause)

/**
 * Deterministic JSON codec for the canonical project document.
 *
 * Object keys are sorted when writing, arrays preserve semantic order, and decoding rejects
 * unknown structural keys rather than silently discarding data. Extension properties remain
 * available through ProjectValue maps.
 */
object ProjectDocumentCodec {
    fun encode(project: ProjectSnapshot): String {
        val report = ProjectValidator.validate(project)
        if (!report.isValid) {
            val detail = report.errors.joinToString("; ") { "${it.code} at ${it.path}: ${it.message}" }
            throw ProjectDocumentException("Project is invalid: $detail")
        }
        val root = ProjectDocument(
            schemaVersion = ProjectSnapshot.CURRENT_SCHEMA_VERSION,
            payload = projectToDocument(project),
        )
        return JsonWriter.write(ProjectDocumentValue.ObjectValue(
            root.payload.fields + ("schemaVersion" to number(root.schemaVersion.toLong())),
        ))
    }

    fun decode(
        json: String,
        migrations: List<ProjectSchemaMigration> = emptyList(),
    ): ProjectDecodeResult {
        return try {
            val root = JsonParser(json).parse() as? ProjectDocumentValue.ObjectValue
                ?: throw ProjectDocumentException("Project document root must be a JSON object.")
            val schema = root.requiredLong("schemaVersion").toIntExact("schemaVersion")
            val document = ProjectDocument(
                schemaVersion = schema,
                payload = ProjectDocumentValue.ObjectValue(root.fields - "schemaVersion"),
            )
            val migrated = migrate(document, migrations)
                ?: return ProjectDecodeResult.UnsupportedSchema(schema, ProjectSnapshot.CURRENT_SCHEMA_VERSION)
            if (migrated.schemaVersion != ProjectSnapshot.CURRENT_SCHEMA_VERSION) {
                return ProjectDecodeResult.UnsupportedSchema(
                    migrated.schemaVersion,
                    ProjectSnapshot.CURRENT_SCHEMA_VERSION,
                )
            }
            val project = documentToProject(migrated)
            val validation = ProjectValidator.validate(project)
            if (validation.isValid) ProjectDecodeResult.Success(project, validation)
            else ProjectDecodeResult.InvalidProject(project, validation)
        } catch (error: Exception) {
            ProjectDecodeResult.InvalidDocument(error.message ?: "Project document is malformed.")
        }
    }

    private fun migrate(
        initial: ProjectDocument,
        migrations: List<ProjectSchemaMigration>,
    ): ProjectDocument? {
        if (initial.schemaVersion > ProjectSnapshot.CURRENT_SCHEMA_VERSION) return null
        var document = initial
        val steps = migrations.groupBy { it.fromVersion }
        while (document.schemaVersion < ProjectSnapshot.CURRENT_SCHEMA_VERSION) {
            val migration = steps[document.schemaVersion]?.singleOrNull() ?: return null
            require(migration.toVersion == migration.fromVersion + 1) {
                "Migration must advance exactly one schema version."
            }
            val migrated = migration.migrate(document)
            require(migrated.schemaVersion == migration.toVersion) {
                "Migration returned schema ${migrated.schemaVersion}; expected ${migration.toVersion}."
            }
            document = migrated
        }
        return document
    }

    private fun projectToDocument(project: ProjectSnapshot): ProjectDocumentValue.ObjectValue =
        obj(
            "id" to str(project.id.value),
            "name" to str(project.name),
            "revision" to number(project.revision),
            "createdAtEpochMillis" to number(project.createdAtEpochMillis),
            "updatedAtEpochMillis" to number(project.updatedAtEpochMillis),
            "format" to obj(
                "width" to number(project.format.width.toLong()),
                "height" to number(project.format.height.toLong()),
                "frameRate" to obj(
                    "numerator" to number(project.format.frameRate.numerator),
                    "denominator" to number(project.format.frameRate.denominator),
                ),
            ),
            "tracks" to arr(project.tracks.map(::trackToDocument)),
            "assets" to arr(project.assets.map(::assetToDocument)),
            "properties" to propertiesToDocument(project.properties),
        )

    private fun trackToDocument(track: TimelineTrackSnapshot) = obj(
        "id" to str(track.id.value),
        "name" to str(track.name),
        "kind" to str(track.kind.name),
        "order" to number(track.order.toLong()),
        "isMuted" to bool(track.isMuted),
        "isHidden" to bool(track.isHidden),
        "isLocked" to bool(track.isLocked),
        "clips" to arr(track.clips.map(::clipToDocument)),
        "properties" to propertiesToDocument(track.properties),
    )

    private fun clipToDocument(clip: TimelineClipSnapshot) = obj(
        "id" to str(clip.id.value),
        "assetId" to (clip.assetId?.let { str(it.value) } ?: ProjectDocumentValue.NullValue),
        "timelineStartFrames" to number(clip.timelineStart.value),
        "durationFrames" to number(clip.duration.value),
        "sourceStartFrames" to number(clip.sourceStart.value),
        "enabled" to bool(clip.enabled),
        "transform" to transformToDocument(clip.transform),
        "properties" to propertiesToDocument(clip.properties),
    )

    private fun assetToDocument(asset: MediaAssetSnapshot) = obj(
        "id" to str(asset.id.value),
        "kind" to str(asset.kind.name),
        "sourceLocation" to str(asset.sourceLocation),
        "displayName" to str(asset.displayName),
        "durationMicroseconds" to (asset.durationMicroseconds?.let(::number) ?: ProjectDocumentValue.NullValue),
        "width" to (asset.width?.let { number(it.toLong()) } ?: ProjectDocumentValue.NullValue),
        "height" to (asset.height?.let { number(it.toLong()) } ?: ProjectDocumentValue.NullValue),
        "properties" to propertiesToDocument(asset.properties),
    )

    private fun transformToDocument(transform: Transform2D) = obj(
        "positionX" to number(transform.positionX.toDouble()),
        "positionY" to number(transform.positionY.toDouble()),
        "scaleX" to number(transform.scaleX.toDouble()),
        "scaleY" to number(transform.scaleY.toDouble()),
        "rotationDegrees" to number(transform.rotationDegrees.toDouble()),
        "anchorX" to number(transform.anchorX.toDouble()),
        "anchorY" to number(transform.anchorY.toDouble()),
        "opacity" to number(transform.opacity.toDouble()),
    )

    private fun documentToProject(document: ProjectDocument): ProjectSnapshot {
        val root = document.payload
        root.requireOnly(
            "id", "name", "revision", "createdAtEpochMillis", "updatedAtEpochMillis",
            "format", "tracks", "assets", "properties",
        )
        val format = root.requiredObject("format")
        format.requireOnly("width", "height", "frameRate")
        val frameRate = format.requiredObject("frameRate")
        frameRate.requireOnly("numerator", "denominator")
        val projectFormat = ProjectFormat(
            width = format.requiredLong("width").toIntExact("format.width"),
            height = format.requiredLong("height").toIntExact("format.height"),
            frameRate = RationalFrameRate.of(
                frameRate.requiredLong("numerator"),
                frameRate.requiredLong("denominator"),
            ),
        )
        return ProjectSnapshot(
            id = ProjectId(root.requiredString("id")),
            name = root.requiredString("name"),
            format = projectFormat,
            revision = root.requiredLong("revision"),
            createdAtEpochMillis = root.requiredLong("createdAtEpochMillis"),
            updatedAtEpochMillis = root.requiredLong("updatedAtEpochMillis"),
            schemaVersion = document.schemaVersion,
            tracks = root.requiredArray("tracks").mapIndexed { i, value -> value.asObject("tracks[$i]").toTrack() },
            assets = root.requiredArray("assets").mapIndexed { i, value -> value.asObject("assets[$i]").toAsset() },
            properties = root.optionalObject("properties")?.toProperties().orEmpty(),
        )
    }

    private fun ProjectDocumentValue.ObjectValue.toTrack(): TimelineTrackSnapshot {
        requireOnly("id", "name", "kind", "order", "isMuted", "isHidden", "isLocked", "clips", "properties")
        return TimelineTrackSnapshot(
            id = TrackId(requiredString("id")),
            name = requiredString("name"),
            kind = enumValue(requiredString("kind"), "track.kind"),
            order = requiredLong("order").toIntExact("track.order"),
            isMuted = optionalBoolean("isMuted") ?: false,
            isHidden = optionalBoolean("isHidden") ?: false,
            isLocked = optionalBoolean("isLocked") ?: false,
            clips = optionalArray("clips").orEmpty().mapIndexed { i, value ->
                value.asObject("track.clips[$i]").toClip()
            },
            properties = optionalObject("properties")?.toProperties().orEmpty(),
        )
    }

    private fun ProjectDocumentValue.ObjectValue.toClip(): TimelineClipSnapshot {
        requireOnly(
            "id", "assetId", "timelineStartFrames", "durationFrames", "sourceStartFrames",
            "enabled", "transform", "properties",
        )
        val assetValue = fields["assetId"]
        val assetId = when (assetValue) {
            null, ProjectDocumentValue.NullValue -> null
            is ProjectDocumentValue.StringValue -> AssetId(assetValue.value)
            else -> throw ProjectDocumentException("clip.assetId must be a string or null.")
        }
        return TimelineClipSnapshot(
            id = ClipId(requiredString("id")),
            assetId = assetId,
            timelineStart = FramePosition(requiredLong("timelineStartFrames")),
            duration = FrameDuration(requiredLong("durationFrames")),
            sourceStart = FramePosition(optionalLong("sourceStartFrames") ?: 0L),
            enabled = optionalBoolean("enabled") ?: true,
            transform = requiredObject("transform").toTransform(),
            properties = optionalObject("properties")?.toProperties().orEmpty(),
        )
    }

    private fun ProjectDocumentValue.ObjectValue.toAsset(): MediaAssetSnapshot {
        requireOnly(
            "id", "kind", "sourceLocation", "displayName", "durationMicroseconds", "width", "height", "properties",
        )
        return MediaAssetSnapshot(
            id = AssetId(requiredString("id")),
            kind = enumValue(requiredString("kind"), "asset.kind"),
            sourceLocation = requiredString("sourceLocation"),
            displayName = requiredString("displayName"),
            durationMicroseconds = optionalNullableLong("durationMicroseconds"),
            width = optionalNullableLong("width")?.toIntExact("asset.width"),
            height = optionalNullableLong("height")?.toIntExact("asset.height"),
            properties = optionalObject("properties")?.toProperties().orEmpty(),
        )
    }

    private fun ProjectDocumentValue.ObjectValue.toTransform(): Transform2D {
        requireOnly(
            "positionX", "positionY", "scaleX", "scaleY", "rotationDegrees", "anchorX", "anchorY", "opacity",
        )
        fun float(key: String, default: Double) = (optionalDouble(key) ?: default).toFloat()
        return Transform2D(
            positionX = float("positionX", 0.0),
            positionY = float("positionY", 0.0),
            scaleX = float("scaleX", 1.0),
            scaleY = float("scaleY", 1.0),
            rotationDegrees = float("rotationDegrees", 0.0),
            anchorX = float("anchorX", 0.5),
            anchorY = float("anchorY", 0.5),
            opacity = float("opacity", 1.0),
        )
    }

    private fun propertiesToDocument(properties: Map<String, ProjectValue>) =
        obj(*properties.map { it.key to it.value.toDocumentValue() }.toTypedArray())

    private fun ProjectDocumentValue.ObjectValue.toProperties() =
        fields.mapValues { (_, value) -> value.toProjectValue() }

    private fun ProjectValue.toDocumentValue(): ProjectDocumentValue = when (this) {
        is ProjectValue.ObjectValue -> obj(*fields.map { it.key to it.value.toDocumentValue() }.toTypedArray())
        is ProjectValue.ArrayValue -> arr(items.map { it.toDocumentValue() })
        is ProjectValue.StringValue -> str(value)
        is ProjectValue.NumberValue -> number(value)
        is ProjectValue.BooleanValue -> bool(value)
        ProjectValue.NullValue -> ProjectDocumentValue.NullValue
    }

    private fun ProjectDocumentValue.toProjectValue(): ProjectValue = when (this) {
        is ProjectDocumentValue.ObjectValue -> ProjectValue.ObjectValue(toProperties())
        is ProjectDocumentValue.ArrayValue -> ProjectValue.ArrayValue(items.map { it.toProjectValue() })
        is ProjectDocumentValue.StringValue -> ProjectValue.StringValue(value)
        is ProjectDocumentValue.NumberValue -> ProjectValue.NumberValue(value.toDouble())
        is ProjectDocumentValue.BooleanValue -> ProjectValue.BooleanValue(value)
        ProjectDocumentValue.NullValue -> ProjectValue.NullValue
    }

    private inline fun <reified T : Enum<T>> enumValue(value: String, path: String): T =
        runCatching { enumValueOf<T>(value) }
            .getOrElse { throw ProjectDocumentException("Unknown enum value '$value' at $path.", it) }

    private fun obj(vararg values: Pair<String, ProjectDocumentValue>) =
        ProjectDocumentValue.ObjectValue(linkedMapOf(*values))
    private fun arr(values: List<ProjectDocumentValue>) = ProjectDocumentValue.ArrayValue(values)
    private fun str(value: String) = ProjectDocumentValue.StringValue(value)
    private fun bool(value: Boolean) = ProjectDocumentValue.BooleanValue(value)
    private fun number(value: Long) = ProjectDocumentValue.NumberValue(BigDecimal.valueOf(value))
    private fun number(value: Double): ProjectDocumentValue {
        require(value.isFinite()) { "JSON numbers must be finite." }
        return ProjectDocumentValue.NumberValue(BigDecimal.valueOf(value))
    }

    private fun ProjectDocumentValue.asObject(path: String) =
        this as? ProjectDocumentValue.ObjectValue ?: throw ProjectDocumentException("$path must be an object.")

    private fun ProjectDocumentValue.ObjectValue.requireOnly(vararg allowed: String) {
        val unknown = fields.keys - allowed.toSet()
        if (unknown.isNotEmpty()) throw ProjectDocumentException("Unknown project fields: ${unknown.sorted().joinToString()}.")
    }

    private fun ProjectDocumentValue.ObjectValue.requiredString(key: String) =
        (fields[key] as? ProjectDocumentValue.StringValue)?.value
            ?: throw ProjectDocumentException("Required string '$key' is missing or invalid.")

    private fun ProjectDocumentValue.ObjectValue.requiredLong(key: String) =
        (fields[key] as? ProjectDocumentValue.NumberValue)?.value?.longValueExact()
            ?: throw ProjectDocumentException("Required integer '$key' is missing or invalid.")

    private fun ProjectDocumentValue.ObjectValue.requiredObject(key: String) =
        (fields[key] as? ProjectDocumentValue.ObjectValue)
            ?: throw ProjectDocumentException("Required object '$key' is missing or invalid.")

    private fun ProjectDocumentValue.ObjectValue.requiredArray(key: String) =
        (fields[key] as? ProjectDocumentValue.ArrayValue)?.items
            ?: throw ProjectDocumentException("Required array '$key' is missing or invalid.")

    private fun ProjectDocumentValue.ObjectValue.optionalObject(key: String) =
        when (val value = fields[key]) {
            null, ProjectDocumentValue.NullValue -> null
            is ProjectDocumentValue.ObjectValue -> value
            else -> throw ProjectDocumentException("'$key' must be an object.")
        }

    private fun ProjectDocumentValue.ObjectValue.optionalArray(key: String) =
        when (val value = fields[key]) {
            null, ProjectDocumentValue.NullValue -> null
            is ProjectDocumentValue.ArrayValue -> value.items
            else -> throw ProjectDocumentException("'$key' must be an array.")
        }

    private fun ProjectDocumentValue.ObjectValue.optionalLong(key: String) =
        when (val value = fields[key]) {
            null, ProjectDocumentValue.NullValue -> null
            is ProjectDocumentValue.NumberValue -> value.value.longValueExact()
            else -> throw ProjectDocumentException("'$key' must be an integer.")
        }

    private fun ProjectDocumentValue.ObjectValue.optionalNullableLong(key: String) = optionalLong(key)

    private fun ProjectDocumentValue.ObjectValue.optionalBoolean(key: String) =
        when (val value = fields[key]) {
            null, ProjectDocumentValue.NullValue -> null
            is ProjectDocumentValue.BooleanValue -> value.value
            else -> throw ProjectDocumentException("'$key' must be a boolean.")
        }

    private fun ProjectDocumentValue.ObjectValue.optionalDouble(key: String) =
        when (val value = fields[key]) {
            null, ProjectDocumentValue.NullValue -> null
            is ProjectDocumentValue.NumberValue -> value.value.toDouble()
            else -> throw ProjectDocumentException("'$key' must be a number.")
        }

    private fun ProjectDocumentValue.ObjectValue.toIntExact(key: String): Int =
        try { Math.toIntExact(this) } catch (error: ArithmeticException) {
            throw ProjectDocumentException("'$key' is outside the supported integer range.", error)
        }

    private fun Long.toIntExact(key: String): Int =
        try { Math.toIntExact(this) } catch (error: ArithmeticException) {
            throw ProjectDocumentException("'$key' is outside the supported integer range.", error)
        }
}

/** Private strict JSON parser and canonical writer for ProjectDocumentValue. */
private class JsonParser(private val source: String) {
    private var index = 0

    fun parse(): ProjectDocumentValue {
        skipWhitespace()
        val value = readValue()
        skipWhitespace()
        if (index != source.length) fail("Unexpected trailing content.")
        return value
    }

    private fun readValue(): ProjectDocumentValue {
        skipWhitespace()
        if (index >= source.length) fail("Unexpected end of JSON.")
        return when (source[index]) {
            '{' -> readObject()
            '[' -> readArray()
            '"' -> ProjectDocumentValue.StringValue(readString())
            't' -> { readLiteral("true"); ProjectDocumentValue.BooleanValue(true) }
            'f' -> { readLiteral("false"); ProjectDocumentValue.BooleanValue(false) }
            'n' -> { readLiteral("null"); ProjectDocumentValue.NullValue }
            '-', in '0'..'9' -> readNumber()
            else -> fail("Unexpected JSON token.")
        }
    }

    private fun readObject(): ProjectDocumentValue.ObjectValue {
        expect('{')
        skipWhitespace()
        val fields = linkedMapOf<String, ProjectDocumentValue>()
        if (consume('}')) return ProjectDocumentValue.ObjectValue(fields)
        while (true) {
            skipWhitespace()
            if (index >= source.length || source[index] != '"') fail("Object key must be a string.")
            val key = readString()
            skipWhitespace()
            expect(':')
            val value = readValue()
            if (fields.put(key, value) != null) fail("Duplicate object key '$key'.")
            skipWhitespace()
            if (consume('}')) break
            expect(',')
        }
        return ProjectDocumentValue.ObjectValue(fields)
    }

    private fun readArray(): ProjectDocumentValue.ArrayValue {
        expect('[')
        skipWhitespace()
        val items = mutableListOf<ProjectDocumentValue>()
        if (consume(']')) return ProjectDocumentValue.ArrayValue(items)
        while (true) {
            items += readValue()
            skipWhitespace()
            if (consume(']')) break
            expect(',')
        }
        return ProjectDocumentValue.ArrayValue(items)
    }

    private fun readString(): String {
        expect('"')
        return buildString {
            while (index < source.length) {
                val char = source[index++]
                when {
                    char == '"' -> return@buildString
                    char == '\\' -> {
                        if (index >= source.length) fail("Incomplete string escape.")
                        when (val escaped = source[index++]) {
                            '"' -> append('"')
                            '\\' -> append('\\')
                            '/' -> append('/')
                            'b' -> append('\b')
                            'f' -> append('\u000C')
                            'n' -> append('\n')
                            'r' -> append('\r')
                            't' -> append('\t')
                            'u' -> {
                                if (index + 4 > source.length) fail("Incomplete unicode escape.")
                                val code = source.substring(index, index + 4).toIntOrNull(16)
                                    ?: fail("Invalid unicode escape.")
                                append(code.toChar())
                                index += 4
                            }
                            else -> fail("Invalid string escape '$escaped'.")
                        }
                    }
                    char.code < 0x20 -> fail("Unescaped control character in string.")
                    else -> append(char)
                }
            }
            fail("Unterminated JSON string.")
        }
    }

    private fun readNumber(): ProjectDocumentValue.NumberValue {
        val start = index
        consume('-')
        if (!consume('0')) {
            if (index >= source.length || source[index] !in '1'..'9') fail("Invalid JSON number.")
            while (index < source.length && source[index].isDigit()) index++
        }
        if (consume('.')) {
            if (index >= source.length || !source[index].isDigit()) fail("Invalid JSON fraction.")
            while (index < source.length && source[index].isDigit()) index++
        }
        if (consume('e') || consume('E')) {
            if (!consume('+')) consume('-')
            if (index >= source.length || !source[index].isDigit()) fail("Invalid JSON exponent.")
            while (index < source.length && source[index].isDigit()) index++
        }
        val value = runCatching { BigDecimal(source.substring(start, index)) }
            .getOrElse { fail("Invalid JSON number.") }
        return ProjectDocumentValue.NumberValue(value)
    }

    private fun readLiteral(literal: String) {
        if (!source.startsWith(literal, index)) fail("Invalid JSON literal.")
        index += literal.length
    }

    private fun expect(char: Char) {
        if (index >= source.length || source[index] != char) fail("Expected '$char'.")
        index++
    }

    private fun consume(char: Char): Boolean {
        if (index < source.length && source[index] == char) { index++; return true }
        return false
    }

    private fun skipWhitespace() {
        while (index < source.length && source[index] in charArrayOf(' ', '\n', '\r', '\t')) index++
    }

    private fun fail(message: String): Nothing =
        throw ProjectDocumentException("$message (offset $index).")
}

private object JsonWriter {
    fun write(value: ProjectDocumentValue): String = buildString { appendValue(value) }

    private fun StringBuilder.appendValue(value: ProjectDocumentValue) {
        when (value) {
            is ProjectDocumentValue.ObjectValue -> {
                append('{')
                value.fields.toSortedMap().entries.forEachIndexed { index, entry ->
                    if (index > 0) append(',')
                    appendString(entry.key)
                    append(':')
                    appendValue(entry.value)
                }
                append('}')
            }
            is ProjectDocumentValue.ArrayValue -> {
                append('[')
                value.items.forEachIndexed { index, item ->
                    if (index > 0) append(',')
                    appendValue(item)
                }
                append(']')
            }
            is ProjectDocumentValue.StringValue -> appendString(value.value)
            is ProjectDocumentValue.NumberValue -> {
                val normalized = value.value.stripTrailingZeros()
                append(if (normalized.compareTo(BigDecimal.ZERO) == 0) "0" else normalized.toPlainString())
            }
            is ProjectDocumentValue.BooleanValue -> append(if (value.value) "true" else "false")
            ProjectDocumentValue.NullValue -> append("null")
        }
    }

    private fun StringBuilder.appendString(value: String) {
        append('"')
        for (char in value) {
            when (char) {
                '"' -> append("\\\"")
                '\\' -> append("\\\\")
                '\b' -> append("\\b")
                '\u000C' -> append("\\f")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> if (char.code < 0x20) append("\\u%04x".format(char.code)) else append(char)
            }
        }
        append('"')
    }
}
