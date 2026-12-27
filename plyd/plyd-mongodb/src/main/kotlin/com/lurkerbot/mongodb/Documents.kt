package com.lurkerbot.mongodb

import java.time.LocalDateTime
import java.time.ZoneOffset
import org.bson.BsonUndefined
import org.bson.Document

internal const val DATABASE = "lurker-bot"

/**
 * The field as text, or null if it's null or missing. Values that aren't text, such as numbers, are
 * converted, so that they don't stop everything else from being read.
 */
internal fun Document.textOrNull(field: String): String? =
    this[field].takeUnless { it is BsonUndefined }?.toString()

internal fun Document.text(field: String): String = textOrNull(field) ?: missing(field)

/**
 * The wall-clock time that was stored. The driver writes a [LocalDateTime] as if it were in UTC,
 * whatever the JVM's time zone, so it's read back the same way.
 */
internal fun Document.time(field: String): LocalDateTime =
    LocalDateTime.ofInstant((getDate(field) ?: missing(field)).toInstant(), ZoneOffset.UTC)

private fun Document.missing(field: String): Nothing =
    throw IllegalStateException("Document ${this["_id"]} has no $field")
