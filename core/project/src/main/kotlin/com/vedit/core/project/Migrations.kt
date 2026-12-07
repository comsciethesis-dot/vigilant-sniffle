package com.vedit.core.project

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * All real migration steps, in order: one function per version step, each with a fixture test
 * (CLAUDE.md). Steps work on the raw JSON and spell out what they write, so they never change when
 * the Kotlin classes change later.
 */
object Migrations {
    val ALL: List<Migration> = listOf(
        Migration(1, ::v1ToV2),
    )

    /** PRJ-13: v1 → v2 adds an empty timeline. Everything else is kept exactly as it was. */
    fun v1ToV2(v1: JsonObject): JsonObject {
        require(!v1.containsKey("timeline")) { "a format 1 project already has a timeline" }
        val emptyTimeline = JsonObject(
            mapOf(
                "tracks" to JsonArray(emptyList()),
                "markers" to JsonArray(emptyList()),
                "inUs" to JsonNull,
                "outUs" to JsonNull,
                "nextId" to JsonPrimitive(1),
            ),
        )
        return JsonObject(v1 + ("schemaVersion" to JsonPrimitive(2)) + ("timeline" to emptyTimeline))
    }
}
