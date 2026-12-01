package com.langhost.data.update

/**
 * Strict flat schema emitted by release_metadata.py. All contract strings are
 * ASCII and need no JSON escapes. Reject duplicate/unknown fields, coercions,
 * trailing data and noncanonical numbers rather than interpreting them.
 */
internal object ReleaseMetadataParser {
    private val whitespace = Regex("[ \\t\\r\\n]*")
    private val field = Regex("\"([A-Za-z][A-Za-z0-9]*)\"[ \\t\\r\\n]*:[ \\t\\r\\n]*(?:\"([A-Za-z0-9._-]+)\"|(0|[1-9][0-9]*))")
    private val stringFields = setOf("packageName", "versionName", "apkAsset", "sha256")
    private val numberFields = setOf("schemaVersion", "versionCode", "sizeBytes")

    fun parse(text: String): ReleaseMetadata? {
        if (text.length.toLong() > ReleaseContract.MAX_METADATA_BYTES) return null
        var offset = 0
        fun space() { offset = whitespace.matchAt(text, offset)?.range?.last?.plus(1) ?: offset }
        fun consume(char: Char): Boolean {
            space()
            if (text.getOrNull(offset) != char) return false
            offset++
            return true
        }
        if (!consume('{')) return null
        val strings = mutableMapOf<String, String>()
        val numbers = mutableMapOf<String, Long>()
        while (true) {
            space()
            val match = field.matchAt(text, offset) ?: return null
            offset = match.range.last + 1
            val name = match.groupValues[1]
            when {
                name in stringFields && match.groups[2] != null && name !in strings ->
                    strings[name] = match.groupValues[2]
                name in numberFields && match.groups[3] != null && name !in numbers ->
                    numbers[name] = match.groupValues[3].toLongOrNull() ?: return null
                else -> return null
            }
            if (consume('}')) break
            if (!consume(',')) return null
        }
        space()
        if (offset != text.length || strings.keys != stringFields || numbers.keys != numberFields) return null
        val schema = numbers.getValue("schemaVersion")
        if (schema != 1L) return null
        return ReleaseMetadata(schema.toInt(), strings.getValue("packageName"),
            strings.getValue("versionName"), numbers.getValue("versionCode"),
            strings.getValue("apkAsset"), numbers.getValue("sizeBytes"), strings.getValue("sha256"))
    }
}
