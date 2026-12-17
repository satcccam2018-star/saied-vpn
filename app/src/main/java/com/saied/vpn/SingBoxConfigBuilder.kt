package com.saied.vpn

import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject

object SingBoxConfigBuilder {

    const val SOCKS_PORT = XrayConfigBuilder.SOCKS_PORT
    const val HTTP_PORT = XrayConfigBuilder.HTTP_PORT

    data class BuildOptions(
        val splitTunneling: Boolean = true,
        val resolvedServerIps: List<String> = emptyList(),
        val systemDnsIp: String? = null,
        val legacySchema: Boolean = false,
        val useServerPorts: Boolean = true
    )

    fun isSupportedBySingBox(raw: String): Boolean {
        val lower = raw.trim().lowercase()
        return lower.startsWith("hy2://") ||
            lower.startsWith("hysteria2://") ||
            lower.startsWith("hysteria://") ||
            lower.startsWith("tuic://")
    }

    fun extractEndpoint(raw: String): XrayConfigBuilder.Endpoint? {
        return try {
            val trimmed = raw.trim()
            val schemeEnd = trimmed.indexOf("://")
            if (schemeEnd <= 0) return null
            val scheme = trimmed.substring(0, schemeEnd).lowercase()
            if (scheme !in setOf("hy2", "hysteria2", "hysteria", "tuic")) return null

            val noScheme = trimmed.substring(schemeEnd + 3).substringBefore('#')
            val mainPart = noScheme.substringBefore('?')
            val queryPart = if (noScheme.contains('?')) noScheme.substringAfter('?') else ""
            val params = parseQueryParams(queryPart)

            val authority = mainPart.substringBefore('/')
            val hostPort = if (authority.contains('@')) authority.substringAfterLast('@') else authority
            val mportRaw = params["mport"] ?: params["ports"] ?: ""
            val fallbackPort = firstPortFromMport(mportRaw) ?: 443
            val (host, port) = splitHostPortOrDefault(hostPort, fallbackPort) ?: return null
            XrayConfigBuilder.Endpoint(host, port, scheme)
        } catch (_: Exception) {
            null
        }
    }

    fun buildConfig(rawConfig: String, options: BuildOptions): String {
        val trimmed = rawConfig.trim()
        val lower = trimmed.lowercase()
        val proxyOutbound = when {
            lower.startsWith("hy2://") || lower.startsWith("hysteria2://") ->
                buildHysteria2Outbound(trimmed, options)
            lower.startsWith("hysteria://") ->
                buildHysteriaV1Outbound(trimmed, options)
            lower.startsWith("tuic://") ->
                buildTuicOutbound(trimmed, options)
            else -> throw IllegalArgumentException(
                "Unsupported protocol for sing-box core. Supported: Hysteria2, Hysteria, TUIC."
            )
        }

        val root = JSONObject()
        root.put(
            "log",
            JSONObject()
                .put("level", "warn")
                .put("timestamp", false)
        )

        val validSysDns = options.systemDnsIp
            ?.trim()
            ?.takeIf { it.isNotEmpty() && XrayConfigBuilder.isIpLiteral(it) && !it.contains(':') }
            ?: "8.8.8.8"

        if (options.legacySchema) {
            // Legacy sing-box 1.10 / 1.11 schema fallback
            val dnsServers = JSONArray()
                .put(
                    JSONObject()
                        .put("tag", "remote")
                        .put("address", "https://1.1.1.1/dns-query")
                        .put("detour", "proxy")
                        .put("strategy", "ipv4_only")
                )
                .put(
                    JSONObject()
                        .put("tag", "direct-dns")
                        .put("address", validSysDns)
                        .put("detour", "direct")
                        .put("strategy", "ipv4_only")
                )

            val dnsRules = JSONArray()
            if (options.splitTunneling) {
                dnsRules.put(
                    JSONObject()
                        .put("domain_suffix", JSONArray().put(".ir"))
                        .put("server", "direct-dns")
                )
            }
            dnsRules.put(
                JSONObject()
                    .put("outbound", JSONArray().put("any"))
                    .put("server", "direct-dns")
            )

            root.put(
                "dns",
                JSONObject()
                    .put("servers", dnsServers)
                    .put("rules", dnsRules)
                    .put("final", "remote")
                    .put("strategy", "ipv4_only")
            )

            root.put(
                "inbounds",
                JSONArray()
                    .put(
                        JSONObject()
                            .put("type", "socks")
                            .put("tag", "socks-in")
                            .put("listen", "127.0.0.1")
                            .put("listen_port", SOCKS_PORT)
                            .put("sniff", true)
                            .put("sniff_override_destination", false)
                    )
                    .put(
                        JSONObject()
                            .put("type", "http")
                            .put("tag", "http-in")
                            .put("listen", "127.0.0.1")
                            .put("listen_port", HTTP_PORT)
                            .put("sniff", true)
                            .put("sniff_override_destination", false)
                    )
            )

            root.put(
                "outbounds",
                JSONArray()
                    .put(proxyOutbound)
                    .put(JSONObject().put("type", "direct").put("tag", "direct"))
                    .put(JSONObject().put("type", "block").put("tag", "block"))
                    .put(JSONObject().put("type", "dns").put("tag", "dns-out"))
            )

            val routeRules = JSONArray()
                .put(
                    JSONObject()
                        .put("inbound", JSONArray().put("socks-in"))
                        .put("protocol", "dns")
                        .put("outbound", "dns-out")
                )
                .put(
                    JSONObject()
                        .put("inbound", JSONArray().put("socks-in"))
                        .put("port", JSONArray().put(53))
                        .put("outbound", "dns-out")
                )
                .put(
                    JSONObject()
                        .put("ip_is_private", true)
                        .put("outbound", "direct")
                )

            if (options.splitTunneling) {
                routeRules.put(
                    JSONObject()
                        .put("domain_suffix", JSONArray().put(".ir"))
                        .put("outbound", "direct")
                )
            }

            root.put(
                "route",
                JSONObject()
                    .put("rules", routeRules)
                    .put("final", "proxy")
            )
        } else {
            // Modern sing-box 1.12+ schema (typed DNS servers + route actions + default_domain_resolver)
            val dnsServers = JSONArray()
                .put(
                    JSONObject()
                        .put("tag", "remote")
                        .put("type", "https")
                        .put("server", "1.1.1.1")
                        .put("detour", "proxy")
                )
                .put(
                    JSONObject()
                        .put("tag", "direct-dns")
                        .put("type", "udp")
                        .put("server", validSysDns)
                        .put("server_port", 53)
                )

            val dnsRules = JSONArray()
            if (options.splitTunneling) {
                dnsRules.put(
                    JSONObject()
                        .put("domain_suffix", JSONArray().put(".ir"))
                        .put("server", "direct-dns")
                )
            }

            root.put(
                "dns",
                JSONObject()
                    .put("servers", dnsServers)
                    .put("rules", dnsRules)
                    .put("final", "remote")
                    .put("strategy", "ipv4_only")
            )

            root.put(
                "inbounds",
                JSONArray()
                    .put(
                        JSONObject()
                            .put("type", "socks")
                            .put("tag", "socks-in")
                            .put("listen", "127.0.0.1")
                            .put("listen_port", SOCKS_PORT)
                    )
                    .put(
                        JSONObject()
                            .put("type", "http")
                            .put("tag", "http-in")
                            .put("listen", "127.0.0.1")
                            .put("listen_port", HTTP_PORT)
                    )
            )

            root.put(
                "outbounds",
                JSONArray()
                    .put(proxyOutbound)
                    .put(JSONObject().put("type", "direct").put("tag", "direct"))
            )

            val routeRules = JSONArray()
                .put(JSONObject().put("action", "sniff"))
                .put(
                    JSONObject()
                        .put("inbound", JSONArray().put("socks-in"))
                        .put("protocol", "dns")
                        .put("action", "hijack-dns")
                )
                .put(
                    JSONObject()
                        .put("inbound", JSONArray().put("socks-in"))
                        .put("port", JSONArray().put(53))
                        .put("action", "hijack-dns")
                )
                .put(
                    JSONObject()
                        .put("ip_is_private", true)
                        .put("action", "route")
                        .put("outbound", "direct")
                )

            if (options.splitTunneling) {
                routeRules.put(
                    JSONObject()
                        .put("domain_suffix", JSONArray().put(".ir"))
                        .put("action", "route")
                        .put("outbound", "direct")
                )
            }

            root.put(
                "route",
                JSONObject()
                    .put("rules", routeRules)
                    .put("final", "proxy")
                    .put("default_domain_resolver", "direct-dns")
            )
        }

        return root.toString(2)
    }

    private fun buildHysteria2Outbound(link: String, options: BuildOptions): JSONObject {
        val noScheme = link.substring(link.indexOf("://") + 3).substringBefore('#')
        val mainPart = noScheme.substringBefore('?')
        val queryPart = if (noScheme.contains('?')) noScheme.substringAfter('?') else ""
        val params = parseQueryParams(queryPart)

        val authority = mainPart.substringBefore('/')
        val atIdx = authority.lastIndexOf('@')
        val password = if (atIdx > 0) {
            decodeUriComponent(authority.substring(0, atIdx))
        } else {
            params["password"] ?: params["auth"] ?: ""
        }
        val hostPort = if (atIdx >= 0) authority.substring(atIdx + 1) else authority

        val mportRaw = params["mport"] ?: params["ports"] ?: ""
        val serverPorts = parseServerPorts(mportRaw)
        val fallbackPort = firstPortFromMport(mportRaw) ?: 443
        val (host, port) = splitHostPortOrDefault(hostPort, fallbackPort)
            ?: throw IllegalArgumentException("Invalid Hysteria2 host/port")

        val dialServer = resolveDialServer(host, options.resolvedServerIps)
        val out = JSONObject()
            .put("type", "hysteria2")
            .put("tag", "proxy")
            .put("server", dialServer)

        if (options.useServerPorts && serverPorts.isNotEmpty()) {
            val arr = JSONArray()
            serverPorts.forEach { arr.put(it) }
            out.put("server_ports", arr)
            val hopRaw = params["hopinterval"] ?: params["hop_interval"] ?: params["mporthopint"] ?: ""
            val hop = normalizeDuration(hopRaw)
            if (hop.isNotEmpty()) {
                out.put("hop_interval", hop)
            }
        } else {
            out.put("server_port", port)
        }

        if (password.isNotEmpty()) {
            out.put("password", password)
        }

        val upMbps = parseBandwidthMbps(params["upmbps"] ?: params["up"])
        val downMbps = parseBandwidthMbps(params["downmbps"] ?: params["down"])
        if (upMbps != null && upMbps > 0) out.put("up_mbps", upMbps)
        if (downMbps != null && downMbps > 0) out.put("down_mbps", downMbps)

        val obfsType = (params["obfs"] ?: "").trim().lowercase()
        val obfsPassword = params["obfs-password"] ?: params["obfs_password"] ?: params["obfspassword"] ?: ""
        if (obfsType == "salamander" && obfsPassword.isNotEmpty()) {
            out.put(
                "obfs",
                JSONObject()
                    .put("type", "salamander")
                    .put("password", obfsPassword)
            )
        }

        val sni = (params["sni"] ?: params["peer"] ?: params["servername"] ?: "")
            .trim()
            .ifBlank { if (!XrayConfigBuilder.isIpLiteral(host)) host else "" }

        val pinSha256 = (params["pinsha256"] ?: "").trim()
        val explicitInsecure = params["insecure"] ?: params["allowinsecure"] ?: params["allow_insecure"]
        val insecure = isTruthy(explicitInsecure) || (pinSha256.isNotEmpty() && explicitInsecure == null)

        val tls = JSONObject()
            .put("enabled", true)
            .put("insecure", insecure)
        if (sni.isNotBlank()) tls.put("server_name", sni)

        val alpnRaw = (params["alpn"] ?: "").trim()
        if (alpnRaw.isNotEmpty()) {
            val arr = JSONArray()
            alpnRaw.split(',').map { it.trim() }.filter { it.isNotEmpty() }.forEach { arr.put(it) }
            if (arr.length() > 0) tls.put("alpn", arr)
        }
        out.put("tls", tls)

        return out
    }

    private fun buildHysteriaV1Outbound(link: String, options: BuildOptions): JSONObject {
        val noScheme = link.substring(link.indexOf("://") + 3).substringBefore('#')
        val mainPart = noScheme.substringBefore('?')
        val queryPart = if (noScheme.contains('?')) noScheme.substringAfter('?') else ""
        val params = parseQueryParams(queryPart)

        val protocol = (params["protocol"] ?: "udp").trim().lowercase()
        if (protocol.isNotEmpty() && protocol != "udp") {
            throw IllegalArgumentException(
                "Hysteria v1 protocol '$protocol' is not supported by sing-box (only udp)."
            )
        }

        val authority = mainPart.substringBefore('/')
        val hostPort = if (authority.contains('@')) authority.substringAfterLast('@') else authority
        val mportRaw = params["mport"] ?: params["ports"] ?: ""
        val fallbackPort = firstPortFromMport(mportRaw) ?: 443
        val (host, port) = splitHostPortOrDefault(hostPort, fallbackPort)
            ?: throw IllegalArgumentException("Invalid Hysteria host/port")

        val dialServer = resolveDialServer(host, options.resolvedServerIps)
        val upMbps = parseBandwidthMbps(params["upmbps"] ?: params["up"])?.takeIf { it > 0 } ?: 50
        val downMbps = parseBandwidthMbps(params["downmbps"] ?: params["down"])?.takeIf { it > 0 } ?: 100

        val out = JSONObject()
            .put("type", "hysteria")
            .put("tag", "proxy")
            .put("server", dialServer)
            .put("server_port", port)
            .put("up_mbps", upMbps)
            .put("down_mbps", downMbps)

        val authStr = params["auth"] ?: params["auth_str"] ?: ""
        if (authStr.isNotEmpty()) {
            out.put("auth_str", authStr)
        }

        val obfsParam = params["obfsparam"] ?: params["obfs_param"] ?: ""
        val obfsLegacy = params["obfs"] ?: ""
        when {
            obfsParam.isNotEmpty() -> out.put("obfs", obfsParam)
            obfsLegacy.isNotEmpty() && !obfsLegacy.equals("none", true) && !obfsLegacy.equals("xplus", true) ->
                out.put("obfs", obfsLegacy)
        }

        val sni = (params["peer"] ?: params["sni"] ?: params["servername"] ?: "")
            .trim()
            .ifBlank { if (!XrayConfigBuilder.isIpLiteral(host)) host else "" }

        val insecure = isTruthy(params["insecure"] ?: params["allowinsecure"] ?: params["allow_insecure"])
        val tls = JSONObject()
            .put("enabled", true)
            .put("insecure", insecure)
        if (sni.isNotBlank()) tls.put("server_name", sni)

        val alpnRaw = (params["alpn"] ?: "").trim()
        if (alpnRaw.isNotEmpty()) {
            val arr = JSONArray()
            alpnRaw.split(',').map { it.trim() }.filter { it.isNotEmpty() }.forEach { arr.put(it) }
            if (arr.length() > 0) tls.put("alpn", arr)
        }
        out.put("tls", tls)

        return out
    }

    private fun buildTuicOutbound(link: String, options: BuildOptions): JSONObject {
        val noScheme = link.substring(link.indexOf("://") + 3).substringBefore('#')
        val mainPart = noScheme.substringBefore('?')
        val queryPart = if (noScheme.contains('?')) noScheme.substringAfter('?') else ""
        val params = parseQueryParams(queryPart)

        val authority = mainPart.substringBefore('/')
        val atIdx = authority.lastIndexOf('@')
        if (atIdx <= 0) throw IllegalArgumentException("Invalid TUIC link: missing UUID")

        val userInfo = decodeUriComponent(authority.substring(0, atIdx))
        val colonIdx = userInfo.indexOf(':')
        val uuid: String
        val password: String
        if (colonIdx >= 0) {
            uuid = userInfo.substring(0, colonIdx).trim()
            password = userInfo.substring(colonIdx + 1)
        } else {
            uuid = userInfo.trim()
            password = params["password"] ?: ""
        }
        if (uuid.isEmpty()) throw IllegalArgumentException("Invalid TUIC link: empty UUID")

        val hostPort = authority.substring(atIdx + 1)
        val (host, port) = splitHostPortOrDefault(hostPort, 443)
            ?: throw IllegalArgumentException("Invalid TUIC host/port")

        val dialServer = resolveDialServer(host, options.resolvedServerIps)
        val ccRaw = (params["congestion_control"] ?: params["congestion"] ?: "bbr").trim().lowercase()
        val cc = if (ccRaw in setOf("bbr", "cubic", "new_reno")) ccRaw else "bbr"

        val relayRaw = (params["udp_relay_mode"] ?: "native").trim().lowercase()
        val relayMode = if (relayRaw in setOf("native", "quic")) relayRaw else "native"

        val zeroRtt = isTruthy(params["reduce_rtt"] ?: params["zero_rtt_handshake"])

        val out = JSONObject()
            .put("type", "tuic")
            .put("tag", "proxy")
            .put("server", dialServer)
            .put("server_port", port)
            .put("uuid", uuid)
            .put("password", password)
            .put("congestion_control", cc)
            .put("udp_relay_mode", relayMode)
            .put("zero_rtt_handshake", zeroRtt)
            .put("heartbeat", "10s")

        val sni = (params["sni"] ?: params["peer"] ?: params["servername"] ?: "")
            .trim()
            .ifBlank { if (!XrayConfigBuilder.isIpLiteral(host)) host else "" }
        val insecure = isTruthy(params["allow_insecure"] ?: params["allowinsecure"] ?: params["insecure"])
        val disableSni = isTruthy(params["disable_sni"])

        val tls = JSONObject()
            .put("enabled", true)
            .put("insecure", insecure)
        if (sni.isNotBlank()) tls.put("server_name", sni)
        if (disableSni) tls.put("disable_sni", true)

        val alpnRaw = (params["alpn"] ?: "h3").trim()
        val alpnArr = JSONArray()
        alpnRaw.split(',').map { it.trim() }.filter { it.isNotEmpty() }.forEach { alpnArr.put(it) }
        if (alpnArr.length() > 0) tls.put("alpn", alpnArr)

        out.put("tls", tls)
        return out
    }

    private fun resolveDialServer(host: String, resolvedIps: List<String>): String {
        return if (!XrayConfigBuilder.isIpLiteral(host) && resolvedIps.isNotEmpty()) {
            resolvedIps[0]
        } else {
            host
        }
    }

    private fun parseServerPorts(mportRaw: String): List<String> {
        if (mportRaw.isBlank()) return emptyList()
        val result = ArrayList<String>()
        for (token in mportRaw.split(',', ';')) {
            val t = token.trim()
            if (t.isEmpty()) continue
            val sepIdx = when {
                t.contains('-') -> t.indexOf('-')
                t.contains(':') -> t.indexOf(':')
                else -> -1
            }
            if (sepIdx > 0) {
                val start = t.substring(0, sepIdx).trim().toIntOrNull() ?: continue
                val end = t.substring(sepIdx + 1).trim().toIntOrNull() ?: continue
                if (start in 1..65535 && end in start..65535) {
                    result.add("$start:$end")
                }
            } else {
                val p = t.toIntOrNull() ?: continue
                if (p in 1..65535) {
                    result.add("$p:$p")
                }
            }
        }
        return result
    }

    private fun firstPortFromMport(mportRaw: String): Int? {
        if (mportRaw.isBlank()) return null
        val match = Regex("\\d+").find(mportRaw) ?: return null
        val p = match.value.toIntOrNull() ?: return null
        return if (p in 1..65535) p else null
    }

    private fun parseBandwidthMbps(raw: String?): Int? {
        if (raw.isNullOrBlank()) return null
        val match = Regex("\\d+").find(raw) ?: return null
        return match.value.toIntOrNull()
    }

    private fun normalizeDuration(raw: String): String {
        val t = raw.trim().lowercase()
        if (t.isEmpty()) return ""
        if (Regex("^\\d+$").matches(t)) return "${t}s"
        if (Regex("^\\d+(ms|s|m|h)$").matches(t)) return t
        return ""
    }

    private fun splitHostPortOrDefault(hostPort: String, defaultPort: Int): Pair<String, Int>? {
        val cleaned = hostPort.trim().substringBefore('/')
        if (cleaned.isEmpty()) return null
        return if (cleaned.startsWith("[")) {
            val closeBracket = cleaned.indexOf(']')
            if (closeBracket <= 1) return null
            val host = cleaned.substring(1, closeBracket).trim()
            val rest = cleaned.substring(closeBracket + 1)
            val port = if (rest.startsWith(':')) {
                rest.substring(1).trim().toIntOrNull() ?: return null
            } else {
                defaultPort
            }
            if (host.isEmpty() || port !in 1..65535) null else Pair(host, port)
        } else {
            val colonIdx = cleaned.lastIndexOf(':')
            if (colonIdx > 0) {
                val host = cleaned.substring(0, colonIdx).trim()
                val port = cleaned.substring(colonIdx + 1).trim().toIntOrNull() ?: return null
                if (host.isEmpty() || port !in 1..65535) null else Pair(host, port)
            } else {
                Pair(cleaned, defaultPort)
            }
        }
    }

    private fun parseQueryParams(query: String): Map<String, String> {
        val map = LinkedHashMap<String, String>()
        if (query.isBlank()) return map
        for (pair in query.split('&')) {
            val eqIdx = pair.indexOf('=')
            if (eqIdx <= 0) continue
            val key = decodeUriComponent(pair.substring(0, eqIdx)).trim().lowercase()
            val value = decodeUriComponent(pair.substring(eqIdx + 1))
            map[key] = value
        }
        return map
    }

    private fun decodeUriComponent(value: String): String {
        return Uri.decode(value) ?: value
    }

    private fun isTruthy(value: String?): Boolean {
        val v = value?.trim()?.lowercase() ?: return false
        return v == "1" || v == "true" || v == "yes"
    }
}
