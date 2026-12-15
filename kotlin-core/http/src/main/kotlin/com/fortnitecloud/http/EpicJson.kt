package com.fortnitecloud.http

import com.google.gson.Gson
import com.google.gson.GsonBuilder
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser

/**
 * Gson is the one JSON reader for code that is not byte-constrained.
 *
 * The wire-exact request bodies in eosparties and cloudsync keep their small
 * formatter, because Python's ensure_ascii and key order are part of the
 * recorded bytes. New code and response parsing use this object.
 */
object EpicJson {

    val gson: Gson = GsonBuilder().disableHtmlEscaping().create()

    fun parse(text: String): JsonElement? = runCatching { JsonParser.parseString(text) }.getOrNull()

    fun parseObject(text: String): JsonObject? =
        parse(text)?.takeIf { it.isJsonObject }?.asJsonObject

    fun stringField(objectValue: JsonObject, name: String): String? {
        val element = objectValue.get(name) ?: return null
        if (!element.isJsonPrimitive) return null
        return runCatching { element.asString }.getOrNull()
    }
}
