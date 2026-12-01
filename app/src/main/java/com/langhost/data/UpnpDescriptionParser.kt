package com.langhost.data

import com.langhost.data.model.ProtocolEvidence
import com.langhost.data.model.ProtocolEvidenceSource
import org.xml.sax.Attributes
import org.xml.sax.InputSource
import org.xml.sax.SAXException
import org.xml.sax.helpers.DefaultHandler
import java.io.StringReader
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import javax.xml.parsers.SAXParserFactory

/**
 * Parses only the root UPnP device's descriptive fields, never embedded devices,
 * service endpoints or URLs. Input is untrusted and must already be bounded by
 * the transport. UTF-8 is deliberately the only supported wire encoding.
 */
internal object UpnpDescriptionParser {
    const val MAX_BYTES = 64 * 1024
    private const val MAX_DEPTH = 32
    private const val DEVICE_NS = "urn:schemas-upnp-org:device-1-0"
    private val fields = setOf("friendlyName", "manufacturer", "modelName", "deviceType")

    fun parse(bytes: ByteArray): ProtocolEvidence? {
        if (bytes.isEmpty() || bytes.size > MAX_BYTES) return null
        return try {
            val xml = Charsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes)).toString().removePrefix("\uFEFF")
            // Reject DTD/entity declarations before parsing the exact decoded
            // character stream. No alternate encoding or external resolver.
            if (xml.contains("<!DOCTYPE") || xml.contains("<!ENTITY")) return null
            val handler = DescriptionHandler()
            val reader = SAXParserFactory.newInstance().apply {
                isNamespaceAware = true
                isValidating = false
            }.newSAXParser().xmlReader
            reader.contentHandler = handler
            reader.errorHandler = handler
            reader.entityResolver = handler
            reader.parse(InputSource(StringReader(xml)))
            handler.result()
        } catch (_: Exception) {
            null
        }
    }

    private class DescriptionHandler : DefaultHandler() {
        private val path = mutableListOf<Pair<String, String>>()
        private val values = mutableMapOf<String, String>()
        private var rootNamespace = ""
        private var deviceSeen = false
        private var activeField: String? = null
        private val text = StringBuilder()

        override fun resolveEntity(publicId: String?, systemId: String?): InputSource =
            throw SAXException("External entity forbidden")

        override fun skippedEntity(name: String?) {
            throw SAXException("Unresolved entity")
        }

        override fun error(e: org.xml.sax.SAXParseException) { throw e }
        override fun fatalError(e: org.xml.sax.SAXParseException) { throw e }

        override fun startElement(uri: String, localName: String, qName: String, attributes: Attributes) {
            if (path.size >= MAX_DEPTH || activeField != null) throw SAXException("Invalid structure")
            if (path.isEmpty()) {
                if (localName != "root" || (uri.isNotEmpty() && uri != DEVICE_NS)) {
                    throw SAXException("Invalid UPnP root")
                }
                rootNamespace = uri
            }
            path.add(uri to localName)
            if (isRootDevice()) {
                if (deviceSeen) throw SAXException("Ambiguous root device")
                deviceSeen = true
            }
            if (path.size == 3 && isRootDevice(2) && uri == rootNamespace && localName in fields) {
                if (localName in values) throw SAXException("Duplicate device field")
                activeField = localName
                text.setLength(0)
            }
        }

        private fun isRootDevice(depth: Int = path.size): Boolean =
            depth == 2 && path.size >= 2 && path[0] == (rootNamespace to "root") &&
                path[1] == (rootNamespace to "device")

        override fun characters(ch: CharArray, start: Int, length: Int) {
            if (activeField != null) text.append(ch, start, length)
        }

        override fun endElement(uri: String, localName: String, qName: String) {
            activeField?.let { field ->
                values[field] = ProtocolEvidence.sanitize(text.toString())
                activeField = null
            }
            path.removeAt(path.lastIndex)
        }

        fun result(): ProtocolEvidence? {
            if (!deviceSeen || values.values.none { it.isNotBlank() }) return null
            return ProtocolEvidence(
                source = ProtocolEvidenceSource.SSDP,
                friendlyName = values["friendlyName"].orEmpty(),
                manufacturer = values["manufacturer"].orEmpty(),
                model = values["modelName"].orEmpty(),
                deviceType = values["deviceType"].orEmpty(),
                isUpnpDescription = true
            )
        }
    }
}
