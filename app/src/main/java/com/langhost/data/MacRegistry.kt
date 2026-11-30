package com.langhost.data

import java.io.Reader
import java.util.Locale

internal data class MacAssignment(val registrant: String, val prefixBits: Int)

/** Offline longest-prefix lookup; no request containing a device MAC ever leaves the app. */
internal class MacRegistry private constructor(private val records: Map<String, String>) {
    val size: Int get() = records.size

    fun lookup(mac: String): MacAssignment? {
        val hex = normalizeMac(mac) ?: return null
        val first = hex.take(2).toInt(16)
        if (first and 3 != 0 || hex.all { it == '0' }) return null
        for (length in listOf(9, 7, 6)) {
            val name = records[hex.take(length)] ?: continue
            return MacAssignment(name, length * 4)
        }
        return null
    }

    companion object {
        fun normalizeMac(value: String): String? {
            val trimmed = value.trim()
            if (!Regex("(?i)(?:[0-9a-f]{12}|(?:[0-9a-f]{2}:){5}[0-9a-f]{2}|(?:[0-9a-f]{2}-){5}[0-9a-f]{2})").matches(trimmed)) return null
            return trimmed.replace(":", "").replace("-", "").uppercase(Locale.ROOT)
        }

        fun read(reader: Reader): MacRegistry {
            val records = mutableMapOf<String, String>()
            reader.buffered().useLines { lines ->
                lines.forEach { line ->
                    if (line.startsWith("#") || line.isBlank()) return@forEach
                    require(records.size < 200_000) { "Registry exceeds entry budget" }
                    val parts = line.split('\t', limit = 2)
                    require(parts.size == 2 && parts[0].length in setOf(6, 7, 9) &&
                        parts[0].all { it in "0123456789ABCDEF" }) { "Invalid registry prefix" }
                    val name = parts[1]
                    require(name.isNotBlank() && name.length <= 160 && name.none { Character.isISOControl(it) })
                    require(records.put(parts[0], name) == null) { "Duplicate registry prefix" }
                }
            }
            return MacRegistry(records.toMap())
        }

        fun fromLegacy(entries: Map<String, String>): MacRegistry =
            MacRegistry(entries.mapKeys { it.key.replace(":", "").uppercase(Locale.ROOT) })
    }
}
