package com.myrgic.stage.core

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull

// Reads that treat a missing field, a null and a wrong type alike: as absent.

internal fun JsonObject.string(name: String): String? =
    (this[name] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull

internal fun JsonObject.long(name: String): Long? = (this[name] as? JsonPrimitive)?.longOrNull

/** Times can come as whole or fractional seconds. */
internal fun JsonObject.seconds(name: String): Long? = (this[name] as? JsonPrimitive)?.doubleOrNull?.toLong()

internal fun JsonObject.bool(name: String): Boolean = (this[name] as? JsonPrimitive)?.booleanOrNull ?: false

internal fun JsonObject.obj(name: String): JsonObject? = this[name] as? JsonObject

internal fun JsonObject.array(name: String): List<JsonElement> = (this[name] as? JsonArray).orEmpty()

internal fun JsonObject.objects(name: String): List<JsonObject> = array(name).filterIsInstance<JsonObject>()

internal fun JsonObject.has(name: String): Boolean = this[name] != null && this[name] !is JsonNull
