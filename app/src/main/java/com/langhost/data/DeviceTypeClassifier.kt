package com.langhost.data.model

/**
 * Conservative, explainable device fingerprinting.
 *
 * Signals are weighted rather than treated as definitive. A type is emitted only
 * when the leading candidate has enough evidence and a useful margin over the runner-up.
 */
internal object DeviceTypeClassifier {
    data class Result(
        val type: DeviceType,
        val confidence: Int,
        val signals: List<String>
    )

    fun classify(
        hostname: String,
        vendor: String,
        ports: List<Int>,
        isGateway: Boolean,
        httpFingerprint: String = "",
        protocolEvidence: List<ProtocolEvidence> = emptyList()
    ): Result {
        if (isGateway) return Result(DeviceType.ROUTER, 100, listOf("gateway"))

        val host = hostname.lowercase()
        val maker = vendor.lowercase()
        val http = httpFingerprint.lowercase()
        val open = ports.toSet()
        val scores = DeviceType.values().associateWith { 0 }.toMutableMap()
        val evidence = DeviceType.values().associateWith { mutableListOf<String>() }
        val strong = mutableSetOf<DeviceType>()
        val portScores = mutableMapOf<DeviceType, Int>()

        fun add(type: DeviceType, points: Int, signal: String) {
            val isPort = signal.startsWith("port:")
            val contribution = if (isPort) {
                minOf(points, (35 - (portScores[type] ?: 0)).coerceAtLeast(0))
            } else points
            if (contribution == 0) return
            if (isPort) portScores[type] = (portScores[type] ?: 0) + contribution
            if (!isPort && contribution >= 40) strong += type
            scores[type] = (scores[type] ?: 0) + contribution
            evidence.getValue(type).add(signal)
        }

        fun hostMatch(type: DeviceType, points: Int, signal: String, vararg tokens: String) {
            // Short generic tokens such as "nas" or "phone" require token boundaries.
            if (tokens.any { token ->
                if (token in setOf("nas", "phone", "camera", "tablet", "printer", "desktop", "laptop", "notebook", "workstation", "nvr"))
                    Regex("(^|[^a-z0-9])" + Regex.escape(token) + "([^a-z0-9]|$)").containsMatchIn(host)
                else host.contains(token)
            }) add(type, points, signal)
        }

        val hostProducts = productLabelTypes(host)
        if (DeviceType.PHONE in hostProducts) add(DeviceType.PHONE, 52, "hostname:phone")
        if (DeviceType.TABLET in hostProducts) add(DeviceType.TABLET, 55, "hostname:tablet")
        hostMatch(DeviceType.TV, 55, "hostname:tv",
            "smart-tv", "smarttv", "webos", "bravia", "chromecast", "firetv", "roku", "apple-tv", "shield-tv", "android-tv", "android tv", "google-tv", "google tv")
        hostMatch(DeviceType.LAPTOP, 52, "hostname:laptop",
            "laptop", "notebook", "macbook", "thinkpad")
        hostMatch(DeviceType.PC, 48, "hostname:computer",
            "desktop", "workstation", "windows-pc", "gaming-pc")
        hostMatch(DeviceType.NAS, 58, "hostname:nas",
            "synology", "diskstation", "qnap", "terramaster", "nas")
        hostMatch(DeviceType.PRINTER, 58, "hostname:printer",
            "printer", "print-server", "laserjet", "officejet", "mfc-")
        hostMatch(DeviceType.CAMERA, 55, "hostname:camera",
            "ipcam", "camera", "webcam", "nvr", "hikvision", "dahua", "reolink")
        hostMatch(DeviceType.SERVER, 52, "hostname:server",
            "proxmox", "truenas-server", "homeserver", "hypervisor", "docker-host")
        hostMatch(DeviceType.IOT, 48, "hostname:iot",
            "tuya", "tasmota", "shelly", "smart-plug", "smartbulb", "esp32", "esp8266")

        when {
            "synology" in maker || "qnap" in maker || "terramaster" in maker ->
                add(DeviceType.NAS, 32, "vendor:nas")
            listOf("hikvision", "dahua", "reolink", "axis communications").any { it in maker } ->
                add(DeviceType.CAMERA, 32, "vendor:camera")
            listOf("brother", "epson", "canon").any { it in maker } ->
                add(DeviceType.PRINTER, 38, "vendor:printer")
            listOf("mikrotik", "ubiquiti", "tp-link", "netgear", "asus", "cisco", "linksys", "d-link").any { it in maker } ->
                add(DeviceType.ROUTER, 24, "vendor:network")
        }

        if (9100 in open) add(DeviceType.PRINTER, 32, "port:9100")
        if (631 in open) add(DeviceType.PRINTER, 28, "port:631")
        if (515 in open) add(DeviceType.PRINTER, 30, "port:515")

        if (8008 in open || 8009 in open) add(DeviceType.TV, 24, "port:cast")
        if (7000 in open) add(DeviceType.TV, 22, "port:7000")

        if (5000 in open || 5001 in open) add(DeviceType.NAS, 34, "port:nas-web")
        if (2049 in open || 548 in open) add(DeviceType.NAS, 24, "port:file-sharing")

        if (554 in open || 8554 in open) add(DeviceType.CAMERA, 25, "port:rtsp")
        if (37777 in open || 8000 in open) add(DeviceType.CAMERA, 22, "port:camera-control")

        if (3389 in open) add(DeviceType.PC, 38, "port:rdp")
        if (5985 in open || 5986 in open) add(DeviceType.PC, 32, "port:winrm")
        if (445 in open || 139 in open) add(DeviceType.PC, 18, "port:smb")

        if (22 in open && (80 in open || 443 in open)) add(DeviceType.SERVER, 20, "port:ssh-web")
        if ("raspberry pi" in maker) add(DeviceType.SERVER, 28, "vendor:raspberry-pi")

        when {
            "proxmox virtual environment" in http || "proxmox ve" in http ->
                add(DeviceType.SERVER, 58, "http:hypervisor")
            "routeros" in http || "openwrt" in http ->
                add(DeviceType.ROUTER, 52, "http:router-platform")
            listOf("synology", "diskstation").any { it in http } ->
                add(DeviceType.NAS, 52, "http:synology")
            "qnap" in http ->
                add(DeviceType.NAS, 52, "http:qnap")
            listOf("hikvision", "dahua", "reolink").any { it in http } ->
                add(DeviceType.CAMERA, 48, "http:camera")
            listOf("webos", "samsung smart tv", "roku", "chromecast").any { it in http } ->
                add(DeviceType.TV, 42, "http:tv")
        }

        // Protocol metadata is self-reported, not authenticated. At most one
        // strongest contribution per source/type prevents duplicate-service inflation.
        val protocolScores = mutableMapOf<Pair<ProtocolEvidenceSource, DeviceType>, Pair<Int, String>>()
        fun protocol(source: ProtocolEvidenceSource, type: DeviceType, points: Int, signal: String) {
            val key = source to type
            if (points > (protocolScores[key]?.first ?: 0)) protocolScores[key] = points to signal
        }
        protocolEvidence.take(32).forEach { item ->
            when (item.source) {
                ProtocolEvidenceSource.DNS_SD -> {
                    val service = item.serviceType.trim().lowercase().trimEnd('.').removeSuffix(".local")
                    when (service) {
                        "_ipp._tcp", "_ipps._tcp", "_printer._tcp", "_pdl-datastream._tcp" ->
                            protocol(item.source, DeviceType.PRINTER, 55, "dns-sd:print")
                        "_googlecast._tcp" -> protocol(item.source, DeviceType.TV, 44, "dns-sd:cast")
                        "_airplay._tcp", "_raop._tcp" -> protocol(item.source, DeviceType.TV, 24, "dns-sd:airplay")
                        "_workstation._tcp" -> protocol(item.source, DeviceType.PC, 20, "dns-sd:workstation")
                        "_smb._tcp", "_afpovertcp._tcp", "_nfs._tcp" ->
                            protocol(item.source, DeviceType.NAS, 18, "dns-sd:files")
                        "_rtsp._tcp" -> protocol(item.source, DeviceType.CAMERA, 24, "dns-sd:rtsp")
                        "_ssh._tcp" -> protocol(item.source, DeviceType.SERVER, 18, "dns-sd:ssh")
                        "_hap._tcp", "_matter._tcp", "_matterc._udp" ->
                            protocol(item.source, DeviceType.IOT, 45, "dns-sd:home")
                    }
                    productLabelTypes(item.serviceName).forEach { type ->
                        protocol(item.source, type, 50, "dns-sd:device-name")
                    }
                }
                ProtocolEvidenceSource.SSDP -> {
                    val type = item.deviceType.trim().lowercase()
                    when {
                        Regex("urn:schemas-upnp-org:device:internetgatewaydevice:[0-9]+").matches(type) ->
                            protocol(item.source, DeviceType.ROUTER, 52, "ssdp:gateway")
                        Regex("urn:schemas-upnp-org:device:mediarenderer:[0-9]+").matches(type) ->
                            protocol(item.source, DeviceType.TV, 28, "ssdp:renderer")
                        Regex("urn:schemas-upnp-org:device:mediaserver:[0-9]+").matches(type) ->
                            protocol(item.source, DeviceType.NAS, 20, "ssdp:media-server")
                        Regex("urn:schemas-upnp-org:device:printer:[0-9]+").matches(type) ->
                            protocol(item.source, DeviceType.PRINTER, 50, "ssdp:printer")
                        Regex("urn:schemas-upnp-org:device:digitalsecuritycamera:[0-9]+").matches(type) ->
                            protocol(item.source, DeviceType.CAMERA, 52, "ssdp:camera")
                    }
                    // Only description records carry actual UPnP names/models;
                    // protocol headers and generic manufacturer names are not product identities.
                    if (item.isUpnpDescription) {
                        productLabelTypes(item.friendlyName).forEach { kind ->
                            protocol(item.source, kind, 48, "ssdp:device-name")
                        }
                        productLabelTypes(item.model).forEach { kind ->
                            protocol(item.source, kind, 58, "ssdp:product-model")
                        }
                    }
                    // Manufacturer/model are hints only, not a verified MAC assignment.
                    val model = (item.manufacturer + " " + item.model).lowercase()
                    when {
                        listOf("synology", "diskstation", "qnap", "terramaster").any { it in model } ->
                            protocol(item.source, DeviceType.NAS, 48, "ssdp:nas-model")
                        listOf("hikvision", "dahua", "reolink").any { it in model } ->
                            protocol(item.source, DeviceType.CAMERA, 45, "ssdp:camera-model")
                    }
                }
            }
        }
        protocolScores.forEach { (key, value) -> add(key.second, value.first, value.second) }

        val ranked = scores.entries
            .filter { it.key != DeviceType.UNKNOWN && it.value > 0 }
            .sortedByDescending { it.value }
        val best = ranked.firstOrNull() ?: return Result(DeviceType.UNKNOWN, 0, emptyList())
        val runnerUp = ranked.getOrNull(1)?.value ?: 0
        val margin = best.value - runnerUp

        // Generic port/service combinations must not establish a hardware type.
        // A narrow manufacturer + matching service pair is a lower-confidence exception.
        val vendorAndService = best.key in setOf(DeviceType.PRINTER, DeviceType.NAS, DeviceType.CAMERA) &&
            evidence.getValue(best.key).any { it.startsWith("vendor:") } &&
            (portScores[best.key] ?: 0) >= 24
        if (best.value < MINIMUM_SCORE || margin < MINIMUM_MARGIN ||
            (best.key !in strong && !vendorAndService)) {
            return Result(DeviceType.UNKNOWN, 0, emptyList())
        }

        val signals = evidence.getValue(best.key).distinct()
        val families = signals.map { it.substringBefore(':') }.toSet()
        // A single family is not independent corroboration, even with many ports.
        val maxConfidence = when {
            families.size == 1 -> 72
            best.key !in strong -> 72
            families.all { it in setOf("hostname", "dns-sd", "ssdp", "http") } -> 82
            else -> 90
        }
        val confidence = (42 + best.value / 2 + margin / 4).coerceIn(45, maxConfidence)
        return Result(best.key, confidence, signals)
    }

    /**
     * Product/form-factor hints from self-reported labels. Generic OS names,
     * brands, ADB, AirPlay and workstation services do not establish hardware type.
     * Token boundaries avoid matches inside unrelated words.
     */
    private fun productLabelTypes(raw: String): Set<DeviceType> {
        val label = raw.take(256).lowercase(java.util.Locale.ROOT)
            .replace(Regex("[_\\s-]+"), " ").trim()
        fun has(pattern: String): Boolean =
            Regex("(?<![a-z0-9])(?:$pattern)(?![a-z0-9])").containsMatchIn(label)
        val types = linkedSetOf<DeviceType>()
        val tablet = has("ipad(?:[0-9]+)?|tablet|galaxy tab|lenovo tab|fire tablet|pixel tablet|redmi pad|xiaomi pad|oneplus pad|sm [xt][0-9]{3,4}[a-z0-9]*")
        if (tablet) types += DeviceType.TABLET
        if (has("iphone(?:[0-9]+)?|phone|smartphone|galaxy [saz][0-9]+[a-z0-9]*|galaxy (fold|flip)|sm [sagf][0-9]{3,4}[a-z0-9]*") ||
            (!tablet && has("pixel [0-9]+[a-z0-9]*|pixel fold|oneplus [0-9]+[a-z0-9]*|oneplus nord|redmi note|redmi [0-9]+[a-z0-9]*"))) {
            types += DeviceType.PHONE
        }
        if (has("smart ?tv|android tv|google tv|apple tv|fire ?tv|bravia|webos|chromecast|shield tv|roku tv|tv")) types += DeviceType.TV
        if (has("macbook(?:air|pro)?|thinkpad|laptop|notebook")) types += DeviceType.LAPTOP
        if (has("desktop|windows pc|gaming pc|imac|mac mini")) types += DeviceType.PC
        if (has("diskstation|synology|qnap|terramaster|nas")) types += DeviceType.NAS
        if (has("printer|laserjet|officejet|print server")) types += DeviceType.PRINTER
        if (has("ipcam|ip camera|camera|nvr|hikvision|dahua|reolink")) types += DeviceType.CAMERA
        if (has("proxmox|homeserver|home server|hypervisor|docker host|truenas server")) types += DeviceType.SERVER
        if (has("smart plug|smart bulb|smartbulb|shelly|tasmota|esp32|esp8266")) types += DeviceType.IOT
        return types
    }

    private const val MINIMUM_SCORE = 40
    private const val MINIMUM_MARGIN = 12
}
