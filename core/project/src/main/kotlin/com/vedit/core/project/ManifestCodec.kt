package com.vedit.core.project

import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject

/** Why a manifest could not be read. [message] is shown to the owner as-is. */
sealed class ManifestException(message: String, cause: Throwable? = null) : Exception(message, cause) {
    class Corrupt(detail: String, cause: Throwable? = null) :
        ManifestException("The project file is damaged: $detail", cause)

    class NewerVersion(val found: Int, val supported: Int) : ManifestException(
        "This project was saved by a newer version of VEDIT Studio (project format $found). " +
            "This version can open project formats up to $supported. Install the newer app version to open it; " +
            "the project has not been changed.",
    )

    class MigrationFailed(val fromVersion: Int, detail: String, cause: Throwable? = null) :
        ManifestException("Could not upgrade the project from format $fromVersion: $detail", cause)
}

/** One upgrade step from [fromVersion] to `fromVersion + 1`, on the raw JSON tree. */
class Migration(val fromVersion: Int, val migrate: (JsonObject) -> JsonObject)

/** All real migration steps, in order. v1 is the first format, so there are none yet. */
object Migrations {
    val ALL: List<Migration> = emptyList()
}

/**
 * Encodes and decodes `project.json`. Older formats are upgraded one version step at a time;
 * formats newer than [currentVersion] are refused, never guessed at.
 */
class ManifestCodec(
    private val migrations: List<Migration> = Migrations.ALL,
    private val currentVersion: Int = CURRENT_SCHEMA_VERSION,
) {
    fun encode(manifest: ProjectManifest): String =
        json.encodeToString(ProjectManifest.serializer(), manifest.copy(schemaVersion = currentVersion)) + "\n"

    fun encodeBytes(manifest: ProjectManifest): ByteArray = encode(manifest).toByteArray(Charsets.UTF_8)

    fun decode(bytes: ByteArray): ProjectManifest = decode(bytes.toString(Charsets.UTF_8))

    fun decode(text: String): ProjectManifest {
        if (text.isBlank()) throw ManifestException.Corrupt("the file is empty")
        val root = try {
            json.parseToJsonElement(text).jsonObject
        } catch (e: SerializationException) {
            throw ManifestException.Corrupt("it is not valid JSON (${e.message?.lineSequence()?.first()})", e)
        } catch (e: IllegalArgumentException) {
            throw ManifestException.Corrupt("it is not a JSON object", e)
        }
        val version = (root["schemaVersion"] as? JsonPrimitive)?.intOrNull
            ?: throw ManifestException.Corrupt("it has no schemaVersion")
        if (version > currentVersion) throw ManifestException.NewerVersion(version, currentVersion)
        if (version < 1) throw ManifestException.Corrupt("schemaVersion $version is invalid")
        val migrated = migrate(root, version)
        val manifest = try {
            json.decodeFromJsonElement(ProjectManifest.serializer(), migrated)
        } catch (e: SerializationException) {
            throw ManifestException.Corrupt(e.message?.lineSequence()?.first() ?: "unreadable fields", e)
        } catch (e: IllegalArgumentException) {
            throw ManifestException.Corrupt(e.message ?: "invalid values", e)
        }
        if (manifest.id.isBlank()) throw ManifestException.Corrupt("the project id is empty")
        return manifest
    }

    private fun migrate(root: JsonObject, fromVersion: Int): JsonObject {
        var obj = root
        var version = fromVersion
        while (version < currentVersion) {
            val step = migrations.singleOrNull { it.fromVersion == version }
                ?: throw ManifestException.MigrationFailed(version, "no upgrade step exists for this format")
            obj = try {
                step.migrate(obj)
            } catch (e: Exception) {
                throw ManifestException.MigrationFailed(version, e.message ?: e.javaClass.simpleName, e)
            }
            val produced = (obj["schemaVersion"] as? JsonPrimitive)?.intOrNull
            if (produced != version + 1) {
                throw ManifestException.MigrationFailed(version, "upgrade step produced format $produced, expected ${version + 1}")
            }
            version++
        }
        return obj
    }

    companion object {
        const val CURRENT_SCHEMA_VERSION: Int = 1

        val json: Json = Json {
            prettyPrint = true
            encodeDefaults = true
            explicitNulls = true
            ignoreUnknownKeys = false
        }
    }
}
