package com.langhost.data

import com.langhost.data.model.ProtocolEvidenceSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class UpnpDescriptionParserTest {
    private fun parse(xml: String) = UpnpDescriptionParser.parse(xml.toByteArray(Charsets.UTF_8))

    @Test
    fun extractsOnlyRootDeviceMetadataWithNamespacesAndEscapedText() {
        val result = parse("""
            <u:root xmlns:u="urn:schemas-upnp-org:device-1-0">
              <u:device>
                <u:friendlyName>Living room &amp; TV</u:friendlyName>
                <u:manufacturer>Samsung</u:manufacturer>
                <u:modelName>Smart TV</u:modelName>
                <u:deviceType>urn:schemas-upnp-org:device:MediaRenderer:1</u:deviceType>
                <u:manufacturerURL>http://example.org/private</u:manufacturerURL>
                <u:deviceList><u:device><u:friendlyName>Other</u:friendlyName></u:device></u:deviceList>
              </u:device>
            </u:root>
        """.trimIndent())
        assertNotNull(result)
        requireNotNull(result)
        assertEquals(ProtocolEvidenceSource.SSDP, result.source)
        org.junit.Assert.assertTrue(result.isUpnpDescription)
        assertEquals("Living room & TV", result.friendlyName)
        assertEquals("Samsung", result.manufacturer)
        assertEquals("Smart TV", result.model)
        assertEquals("urn:schemas-upnp-org:device:MediaRenderer:1", result.deviceType)
        assertEquals("", result.serviceName)
        assertEquals("", result.server)
    }

    @Test
    fun acceptsUnqualifiedRootAndBoundsMetadata() {
        val result = parse("<root><device><friendlyName>  " + "a".repeat(200) +
            "  </friendlyName></device></root>")
        assertEquals("a".repeat(96), result?.friendlyName)
    }

    @Test
    fun ignoresForeignNamespaceAndEmbeddedDeviceFields() {
        assertNull(parse("""
            <root xmlns:x="urn:foreign"><device><x:friendlyName>Fake</x:friendlyName>
            <deviceList><device><friendlyName>Embedded</friendlyName></device></deviceList>
            </device></root>
        """.trimIndent()))
    }

    @Test
    fun rejectsDoctypeExternalEntitiesAndExpansion() {
        assertNull(parse("""<!DOCTYPE root SYSTEM "https://example.org/test"><root><device><friendlyName>TV</friendlyName></device></root>"""))
        assertNull(parse("""<!DOCTYPE root [<!ENTITY x SYSTEM "file:///etc/passwd">]><root><device><friendlyName>&x;</friendlyName></device></root>"""))
        assertNull(parse("""<!DOCTYPE root [<!ENTITY x "expansion">]><root><device><friendlyName>&x;</friendlyName></device></root>"""))
    }

    @Test
    fun rejectsMalformedAmbiguousAndExcessiveDescriptions() {
        listOf(
            "<root><device>",
            "<root><device><friendlyName>A</friendlyName><friendlyName>B</friendlyName></device></root>",
            "<root><device><friendlyName>A<b>B</b></friendlyName></device></root>",
            "<root><device/><device><friendlyName>B</friendlyName></device></root>",
            "<root xmlns='urn:foreign'><device><friendlyName>A</friendlyName></device></root>",
            "<root>" + "<x>".repeat(40) + "</x>".repeat(40) + "</root>"
        ).forEach { assertNull(parse(it)) }
        assertNull(UpnpDescriptionParser.parse(ByteArray(UpnpDescriptionParser.MAX_BYTES + 1)))
        assertNull(UpnpDescriptionParser.parse(byteArrayOf(0xC3.toByte(), 0x28)))
    }
}
