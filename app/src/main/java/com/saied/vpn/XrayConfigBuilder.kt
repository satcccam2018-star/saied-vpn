package com.saied.vpn

import android.net.Uri
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.nio.charset.StandardCharsets

object XrayConfigBuilder {

    const val SOCKS_PORT = 10808
    const val HTTP_PORT = 10809

    data class Endpoint(val host: String, val port: Int, val protocol: String)

    data class BuildOptions(
        val splitTunneling: Boolean = true,
        val hasGeoIp: Boolean = false,
        val hasGeoSite: Boolean = false,
        val resolvedServerIps: List<String> = emptyList(),
        val systemDnsIp: String? = null,
        val stripAllowInsecure: Boolean = false,
        val stripPqv: Boolean = false
    )

    private val IPV4_REGEX = Regex("^\\d{1,3}(\\.\\d{1,3}){3}$")

    fun isSupportedByXray(raw: String): Boolean {
        val lower = raw.trim().lowercase()
        return lower.startsWith("vless://") ||
            lower.startsWith("vmess://") ||
            lower.startsWith("trojan://") ||
            lower.startsWith("ss://")
    }

    fun isIpLiteral(host: String): Boolean {
        val h = host.trim().removePrefix("[").removeSuffix("]")
        if (h.contains(':')) return true
        return IPV4_REGEX.matches(h)
    }

    fun extractEndpoint(raw: String): Endpoint? {
        return try {
            val trimmed = raw.trim()
            val schemeEnd = trimmed.indexOf("://")
            if (schemeEnd <= 0) return null
            val scheme = trimmed.substring(0, schemeEnd).lowercase()
            val bodyNoHash = trimmed.substring(schemeEnd + 3).substringBefore('#')

            when (scheme) {
                "vmess" -> {
                    val jsonStr = safeBase64Decode(bodyNoHash) ?: return null
                    val obj = JSONObject(jsonStr)
                    val host = obj.optString("add").trim()
                    val port = parseJsonInt(obj, "port")
                    if (host.isEmpty() || port <= 0) null else Endpoint(host, port, "vmess")
                }
                "vless", "trojan" -> {
                    val authority = bodyNoHash.substringBefore('?').substringBefore('/')
                    val hostPort = authority.substringAfterLast('@')
                    val (host, port) = splitHostPort(hostPort) ?: return null
                    Endpoint(host, port, scheme)
                }
                "ss" -> {
                    val parsed = parseShadowsocks(trimmed) ?: return null
                    Endpoint(parsed.host, parsed.port, "ss")
                }
                else -> null
            }
        } catch (_: Exception) {
            null
        }
    }

    fun buildConfig(rawConfig: String, options: BuildOptions): String {
        val trimmed = rawConfig.trim()
        val lower = trimmed.lowercase()
        val endpoint = extractEndpoint(trimmed)
        val proxyOutbound = when {
            lower.startsWith("vless://") -> buildVlessOutbound(trimmed, options)
            lower.startsWith("vmess://") -> buildVmessOutbound(trimmed, options)
            lower.startsWith("trojan://") -> buildTrojanOutbound(trimmed, options)
            lower.startsWith("ss://") -> buildShadowsocksOutbound(trimmed)
            else -> throw IllegalArgumentException(
                "Unsupported protocol for Xray core. Supported: VLESS, VMess, Trojan, Shadowsocks."
            )
        }

        val root = JSONObject()

        root.put(
            "log",
            JSONObject().put("loglevel", "warning")
        )

        // Internal DNS engine:
        // - Pre-resolved server IP in "hosts" avoids bootstrap deadlock on Android (no /etc/resolv.conf).
        // - Remote DNS uses DoH (TCP 443) and TCP DNS (TCP 53) routed via proxy, so DNS works even on
        //   WS / gRPC / HTTPUpgrade / XHTTP / CDN servers that drop raw UDP 53.
        // - Local .ir DNS uses the phone's active IPv4 DNS over UDP 53 direct when Split Tunneling is on.
        val dnsObj = JSONObject().put("queryStrategy", "UseIPv4")
        val serverHost = endpoint?.host?.trim().orEmpty()
        val serverNeedsDns = serverHost.isNotEmpty() && !isIpLiteral(serverHost)
        val hasServerHostOverride = serverNeedsDns && options.resolvedServerIps.isNotEmpty()

        if (hasServerHostOverride) {
            val hostsArr = JSONArray()
            options.resolvedServerIps.forEach { hostsArr.put(it) }
            dnsObj.put("hosts", JSONObject().put(serverHost, hostsArr))
        }

        val dnsServers = JSONArray()
        val validSysDns = options.systemDnsIp?.trim()?.takeIf { it.isNotEmpty() && isIpLiteral(it) && !it.contains(':') }

        if (validSysDns != null) {
            val directDomains = JSONArray()
            if (options.splitTunneling) {
                directDomains.put("domain:ir")
                if (options.hasGeoSite) {
                    directDomains.put("geosite:category-ir")
                }
            }
            if (serverNeedsDns && !hasServerHostOverride) {
                directDomains.put("full:$serverHost")
            }
            if (directDomains.length() > 0) {
                dnsServers.put(
                    JSONObject()
                        .put("address", validSysDns)
                        .put("port", 53)
                        .put("domains", directDomains)
                        .put("skipFallback", true)
                )
            }
        }

        dnsServers.put("https://1.1.1.1/dns-query")
        dnsServers.put("tcp://8.8.8.8")
        dnsObj.put("servers", dnsServers)
        root.put("dns", dnsObj)

        val sniffing = JSONObject()
            .put("enabled", true)
            .put("destOverride", JSONArray().put("http").put("tls").put("quic"))
            .put("routeOnly", true)

        val socksInbound = JSONObject()
            .put("tag", "socks-in")
            .put("listen", "127.0.0.1")
            .put("port", SOCKS_PORT)
            .put("protocol", "socks")
            .put(
                "settings",
                JSONObject()
                    .put("auth", "noauth")
                    .put("udp", true)
            )
            .put("sniffing", sniffing)

        val httpInbound = JSONObject()
            .put("tag", "http-in")
            .put("listen", "127.0.0.1")
            .put("port", HTTP_PORT)
            .put("protocol", "http")
            .put("sniffing", JSONObject(sniffing.toString()))

        root.put("inbounds", JSONArray().put(socksInbound).put(httpInbound))

        val directOutbound = JSONObject()
            .put("tag", "direct")
            .put("protocol", "freedom")
            .put("settings", JSONObject())

        val blockOutbound = JSONObject()
            .put("tag", "block")
            .put("protocol", "blackhole")
            .put("settings", JSONObject())

        val dnsOutbound = JSONObject()
            .put("tag", "dns-out")
            .put("protocol", "dns")
            .put("settings", JSONObject())

        // First outbound is default -> proxy MUST be first
        root.put(
            "outbounds",
            JSONArray()
                .put(proxyOutbound)
                .put(directOutbound)
                .put(blockOutbound)
                .put(dnsOutbound)
        )

        val rules = JSONArray()

        // 1. Intercept DNS queries coming from phone apps through TUN -> Xray internal DNS engine
        rules.put(
            JSONObject()
                .put("type", "field")
                .put("inboundTag", JSONArray().put("socks-in"))
                .put("port", "53")
                .put("outboundTag", "dns-out")
        )

        // 2. Xray internal UDP 53 queries to the phone's system DNS go direct (never loops into dns-out;
        //    remote DoH 1.1.1.1:443 & TCP 8.8.8.8:53 are TCP so they still go through proxy!)
        if (validSysDns != null) {
            rules.put(
                JSONObject()
                    .put("type", "field")
                    .put("ip", JSONArray().put(validSysDns))
                    .put("port", "53")
                    .put("network", "udp")
                    .put("outboundTag", "direct")
            )
        }

        // 3. Private LAN bypass
        val privateIps = if (options.hasGeoIp) {
            JSONArray().put("geoip:private")
        } else {
            JSONArray()
                .put("10.0.0.0/8")
                .put("100.64.0.0/10")
                .put("127.0.0.0/8")
                .put("169.254.0.0/16")
                .put("172.16.0.0/12")
                .put("192.168.0.0/16")
                .put("224.0.0.0/4")
                .put("fc00::/7")
                .put("fe80::/10")
        }
        rules.put(
            JSONObject()
                .put("type", "field")
                .put("ip", privateIps)
                .put("outboundTag", "direct")
        )

        // 4. Split tunneling (Iran bypass): domain:ir always + geosite:category-ir / geoip:ir if valid
        if (options.splitTunneling) {
            val irDomains = JSONArray().put("domain:ir")
            if (options.hasGeoSite) {
                irDomains.put("geosite:category-ir")
            }
            rules.put(
                JSONObject()
                    .put("type", "field")
                    .put("domain", irDomains)
                    .put("outboundTag", "direct")
            )
            if (options.hasGeoIp) {
                rules.put(
                    JSONObject()
                        .put("type", "field")
                        .put("ip", JSONArray().put("geoip:ir"))
                        .put("outboundTag", "direct")
                )
            }
        }

        val domainStrategy = if (options.splitTunneling && options.hasGeoIp) "IPIfNonMatch" else "AsIs"
        root.put(
            "routing",
            JSONObject()
                .put("domainStrategy", domainStrategy)
                .put("rules", rules)
        )

        return root.toString(2)
    }

    private fun buildVlessOutbound(link: String, options: BuildOptions): JSONObject {
        val noScheme = link.substring(link.indexOf("://") + 3).substringBefore('#')
        val mainPart = noScheme.substringBefore('?')
        val queryPart = if (noScheme.contains('?')) noScheme.substringAfter('?') else ""
        val params = parseQueryParams(queryPart)

        val authority = mainPart.substringBefore('/')
        val atIdx = authority.lastIndexOf('@')
        if (atIdx <= 0) throw IllegalArgumentException("Invalid VLESS link: missing UUID")

        val uuid = decodeUriComponent(authority.substring(0, atIdx)).trim()
        val (host, port) = splitHostPort(authority.substring(atIdx + 1))
            ?: throw IllegalArgumentException("Invalid VLESS host/port")

        val network = normalizeNetwork(params["type"] ?: params["net"] ?: "tcp")
        val security = (params["security"] ?: "none").trim().lowercase()

        val user = JSONObject()
            .put("id", uuid)
            .put("encryption", params["encryption"].takeUnless { it.isNullOrBlank() } ?: "none")

        val flow = params["flow"]?.trim().orEmpty()
        if (flow.isNotEmpty() && network == "tcp" && (security == "tls" || security == "reality")) {
            user.put("flow", flow)
        }

        val settings = JSONObject().put(
            "vnext",
            JSONArray().put(
                JSONObject()
                    .put("address", host)
                    .put("port", port)
                    .put("users", JSONArray().put(user))
            )
        )

        val allowInsecure = !options.stripAllowInsecure && isTruthy(params["allowinsecure"] ?: params["insecure"])
        val streamSettings = buildStreamSettings(
            network = network,
            security = security,
            sni = (params["sni"] ?: params["peer"] ?: params["servername"] ?: "").trim(),
            host = (params["host"] ?: "").trim(),
            path = params["path"] ?: "",
            serviceName = params["servicename"] ?: "",
            authority = params["authority"] ?: "",
            headerType = (params["headertype"] ?: "none").trim(),
            mode = (params["mode"] ?: "").trim(),
            seed = params["seed"] ?: "",
            extra = params["extra"] ?: "",
            fp = (params["fp"] ?: "").trim(),
            alpn = (params["alpn"] ?: "").trim(),
            allowInsecure = allowInsecure,
            pbk = (params["pbk"] ?: params["publickey"] ?: "").trim(),
            sid = (params["sid"] ?: params["shortid"] ?: "").trim(),
            spx = (params["spx"] ?: params["spiderx"] ?: "").trim(),
            pqv = if (options.stripPqv) "" else (params["pqv"] ?: "").trim()
        )

        return JSONObject()
            .put("tag", "proxy")
            .put("protocol", "vless")
            .put("settings", settings)
            .put("streamSettings", streamSettings)
    }

    private fun buildTrojanOutbound(link: String, options: BuildOptions): JSONObject {
        val noScheme = link.substring(link.indexOf("://") + 3).substringBefore('#')
        val mainPart = noScheme.substringBefore('?')
        val queryPart = if (noScheme.contains('?')) noScheme.substringAfter('?') else ""
        val params = parseQueryParams(queryPart)

        val authority = mainPart.substringBefore('/')
        val atIdx = authority.lastIndexOf('@')
        if (atIdx <= 0) throw IllegalArgumentException("Invalid Trojan link: missing password")

        val password = decodeUriComponent(authority.substring(0, atIdx))
        val (host, port) = splitHostPort(authority.substring(atIdx + 1))
            ?: throw IllegalArgumentException("Invalid Trojan host/port")

        val server = JSONObject()
            .put("address", host)
            .put("port", port)
            .put("password", password)

        val settings = JSONObject().put("servers", JSONArray().put(server))
        val network = normalizeNetwork(params["type"] ?: params["net"] ?: "tcp")
        val security = (params["security"] ?: "tls").trim().lowercase()
        val allowInsecure = !options.stripAllowInsecure && isTruthy(params["allowinsecure"] ?: params["insecure"])
        val resolvedSni = (params["sni"] ?: params["peer"] ?: params["servername"] ?: "")
            .trim()
            .ifBlank { (params["host"] ?: "").trim() }
            .ifBlank { host }

        val streamSettings = buildStreamSettings(
            network = network,
            security = security,
            sni = resolvedSni,
            host = (params["host"] ?: "").trim(),
            path = params["path"] ?: "",
            serviceName = params["servicename"] ?: "",
            authority = params["authority"] ?: "",
            headerType = (params["headertype"] ?: "none").trim(),
            mode = (params["mode"] ?: "").trim(),
            seed = params["seed"] ?: "",
            extra = params["extra"] ?: "",
            fp = (params["fp"] ?: "").trim(),
            alpn = (params["alpn"] ?: "").trim(),
            allowInsecure = allowInsecure,
            pbk = (params["pbk"] ?: params["publickey"] ?: "").trim(),
            sid = (params["sid"] ?: params["shortid"] ?: "").trim(),
            spx = (params["spx"] ?: params["spiderx"] ?: "").trim(),
            pqv = if (options.stripPqv) "" else (params["pqv"] ?: "").trim()
        )

        return JSONObject()
            .put("tag", "proxy")
            .put("protocol", "trojan")
            .put("settings", settings)
            .put("streamSettings", streamSettings)
    }

    private fun buildVmessOutbound(link: String, options: BuildOptions): JSONObject {
        val encoded = link.substring(link.indexOf("://") + 3).substringBefore('#').trim()
        val jsonStr = safeBase64Decode(encoded)
            ?: throw IllegalArgumentException("Invalid VMess Base64 payload")
        val obj = JSONObject(jsonStr)

        val host = obj.optString("add").trim()
        val port = parseJsonInt(obj, "port")
        val uuid = obj.optString("id").trim()
        val alterId = parseJsonInt(obj, "aid")
        val cipher = obj.optString("scy").trim().takeUnless { it.isBlank() } ?: "auto"

        if (host.isEmpty() || port <= 0 || uuid.isEmpty()) {
            throw IllegalArgumentException("Invalid VMess config fields")
        }

        val user = JSONObject()
            .put("id", uuid)
            .put("alterId", alterId.coerceAtLeast(0))
            .put("security", cipher)

        val settings = JSONObject().put(
            "vnext",
            JSONArray().put(
                JSONObject()
                    .put("address", host)
                    .put("port", port)
                    .put("users", JSONArray().put(user))
            )
        )

        val network = normalizeNetwork(obj.optString("net", "tcp"))
        val tlsField = obj.optString("tls", "").trim().lowercase()
        val security = if (tlsField == "tls" || tlsField == "reality") tlsField else "none"
        val path = obj.optString("path", "")
        val reqHost = obj.optString("host", "").trim()
        val rawSni = obj.optString("sni", "").trim()
        val resolvedSni = rawSni.ifBlank { reqHost }.ifBlank { if (!isIpLiteral(host)) host else "" }
        val serviceName = if (network == "grpc") path else ""
        val authority = if (network == "grpc") obj.optString("authority", "").trim() else ""
        val allowInsecure = !options.stripAllowInsecure && (
            isTruthy(obj.optString("allowInsecure", "")) ||
                isTruthy(obj.optString("insecure", "")) ||
                obj.optBoolean("allowInsecure", false) ||
                obj.optBoolean("insecure", false)
            )

        val streamSettings = buildStreamSettings(
            network = network,
            security = security,
            sni = resolvedSni,
            host = reqHost,
            path = path,
            serviceName = serviceName,
            authority = authority,
            headerType = obj.optString("type", "none").trim(),
            mode = obj.optString("mode", "").trim(),
            seed = if (network == "kcp") path else "",
            extra = obj.optString("extra", ""),
            fp = obj.optString("fp", "").trim(),
            alpn = obj.optString("alpn", "").trim(),
            allowInsecure = allowInsecure,
            pbk = "",
            sid = "",
            spx = "",
            pqv = ""
        )

        return JSONObject()
            .put("tag", "proxy")
            .put("protocol", "vmess")
            .put("settings", settings)
            .put("streamSettings", streamSettings)
    }

    private data class SsConfig(
        val host: String,
        val port: Int,
        val method: String,
        val password: String
    )

    private fun parseShadowsocks(link: String): SsConfig? {
        val noScheme = link.substring(link.indexOf("://") + 3)
            .substringBefore('#')
            .substringBefore('?')
            .trim()

        return if (noScheme.contains('@')) {
            val userInfoRaw = noScheme.substringBeforeLast('@')
            val hostPort = noScheme.substringAfterLast('@').substringBefore('/')
            val userInfoDecodedUri = decodeUriComponent(userInfoRaw)
            val decoded = if (userInfoDecodedUri.contains(':')) {
                userInfoDecodedUri
            } else {
                safeBase64Decode(userInfoDecodedUri) ?: userInfoDecodedUri
            }
            val colonIdx = decoded.indexOf(':')
            if (colonIdx <= 0) return null
            val method = decoded.substring(0, colonIdx).trim()
            val password = decoded.substring(colonIdx + 1)
            val (host, port) = splitHostPort(hostPort) ?: return null
            SsConfig(host, port, method, password)
        } else {
            val decoded = safeBase64Decode(decodeUriComponent(noScheme)) ?: return null
            val atIdx = decoded.lastIndexOf('@')
            if (atIdx <= 0) return null
            val userInfo = decoded.substring(0, atIdx)
            val hostPort = decoded.substring(atIdx + 1).substringBefore('/')
            val colonIdx = userInfo.indexOf(':')
            if (colonIdx <= 0) return null
            val method = userInfo.substring(0, colonIdx).trim()
            val password = userInfo.substring(colonIdx + 1)
            val (host, port) = splitHostPort(hostPort) ?: return null
            SsConfig(host, port, method, password)
        }
    }

    private fun buildShadowsocksOutbound(link: String): JSONObject {
        val ss = parseShadowsocks(link)
            ?: throw IllegalArgumentException("Invalid Shadowsocks (ss://) link")

        val server = JSONObject()
            .put("address", ss.host)
            .put("port", ss.port)
            .put("method", ss.method)
            .put("password", ss.password)

        return JSONObject()
            .put("tag", "proxy")
            .put("protocol", "shadowsocks")
            .put("settings", JSONObject().put("servers", JSONArray().put(server)))
            .put("streamSettings", JSONObject().put("network", "tcp"))
    }

    private fun buildStreamSettings(
        network: String,
        security: String,
        sni: String,
        host: String,
        path: String,
        serviceName: String,
        authority: String,
        headerType: String,
        mode: String,
        seed: String,
        extra: String,
        fp: String,
        alpn: String,
        allowInsecure: Boolean,
        pbk: String,
        sid: String,
        spx: String,
        pqv: String
    ): JSONObject {
        val ss = JSONObject()
            .put("network", network)
            .put("security", security)

        when (security) {
            "tls" -> {
                val tls = JSONObject()
                if (allowInsecure) {
                    tls.put("allowInsecure", true)
                }
                val resolvedSni = sni.ifBlank { host }
                if (resolvedSni.isNotBlank()) tls.put("serverName", resolvedSni)
                if (fp.isNotBlank()) tls.put("fingerprint", fp)
                if (alpn.isNotBlank()) {
                    val arr = JSONArray()
                    alpn.split(',').map { it.trim() }.filter { it.isNotEmpty() }.forEach { arr.put(it) }
                    if (arr.length() > 0) tls.put("alpn", arr)
                }
                ss.put("tlsSettings", tls)
            }
            "reality" -> {
                if (pbk.isBlank()) {
                    throw IllegalArgumentException("Invalid REALITY link: missing public key (pbk)")
                }
                val reality = JSONObject()
                    .put("show", false)
                    .put("fingerprint", fp.ifBlank { "chrome" })
                    .put("serverName", sni.ifBlank { host })
                    .put("publicKey", pbk)
                    .put("shortId", sid)
                    .put("spiderX", spx.ifBlank { "/" })
                if (pqv.isNotBlank()) {
                    reality.put("mldsa65Verify", pqv)
                }
                ss.put("realitySettings", reality)
            }
        }

        when (network) {
            "ws" -> {
                val ws = JSONObject().put("path", path.ifBlank { "/" })
                if (host.isNotBlank()) {
                    ws.put("host", host)
                }
                ss.put("wsSettings", ws)
            }
            "httpupgrade" -> {
                val hu = JSONObject().put("path", path.ifBlank { "/" })
                if (host.isNotBlank()) hu.put("host", host)
                ss.put("httpupgradeSettings", hu)
            }
            "xhttp" -> {
                val xh = JSONObject()
                    .put("path", path.ifBlank { "/" })
                    .put("mode", mode.ifBlank { "auto" })
                if (host.isNotBlank()) xh.put("host", host)
                if (extra.isNotBlank()) {
                    try {
                        xh.put("extra", JSONObject(extra))
                    } catch (_: Exception) {
                    }
                }
                ss.put("xhttpSettings", xh)
            }
            "grpc" -> {
                val grpc = JSONObject()
                    .put("serviceName", serviceName.ifBlank { path })
                    .put("multiMode", mode.equals("multi", true))
                if (authority.isNotBlank()) {
                    grpc.put("authority", authority)
                }
                ss.put("grpcSettings", grpc)
            }
            "http" -> {
                val http = JSONObject().put("path", path.ifBlank { "/" })
                if (host.isNotBlank()) {
                    http.put("host", JSONArray().put(host))
                }
                ss.put("httpSettings", http)
            }
            "kcp" -> {
                val kcp = JSONObject()
                    .put("mtu", 1350)
                    .put("tti", 50)
                    .put("uplinkCapacity", 12)
                    .put("downlinkCapacity", 100)
                    .put("congestion", false)
                    .put("readBufferSize", 2)
                    .put("writeBufferSize", 2)
                    .put("header", JSONObject().put("type", headerType.ifBlank { "none" }))
                if (seed.isNotBlank()) kcp.put("seed", seed)
                ss.put("kcpSettings", kcp)
            }
            "tcp" -> {
                if (headerType.equals("http", true)) {
                    val req = JSONObject()
                        .put("version", "1.1")
                        .put("method", "GET")
                        .put("path", JSONArray().put(path.ifBlank { "/" }))
                    if (host.isNotBlank()) {
                        req.put("headers", JSONObject().put("Host", JSONArray().put(host)))
                    }
                    ss.put(
                        "tcpSettings",
                        JSONObject().put(
                            "header",
                            JSONObject()
                                .put("type", "http")
                                .put("request", req)
                        )
                    )
                }
            }
        }

        return ss
    }

    private fun parseJsonInt(obj: JSONObject, key: String): Int {
        val raw = obj.opt(key) ?: return 0
        return when (raw) {
            is Number -> raw.toInt()
            is String -> raw.trim().toIntOrNull() ?: 0
            else -> 0
        }
    }

    private fun isTruthy(value: String?): Boolean {
        val v = value?.trim()?.lowercase() ?: return false
        return v == "1" || v == "true" || v == "yes"
    }

    private fun normalizeNetwork(net: String): String {
        return when (net.trim().lowercase()) {
            "h2" -> "http"
            "splithttp" -> "xhttp"
            "mkcp" -> "kcp"
            "raw", "" -> "tcp"
            else -> net.trim().lowercase()
        }
    }

    private fun splitHostPort(hostPort: String): Pair<String, Int>? {
        val cleaned = hostPort.trim().substringBefore('/')
        return if (cleaned.startsWith("[")) {
            val closeBracket = cleaned.indexOf(']')
            if (closeBracket <= 1) return null
            val host = cleaned.substring(1, closeBracket).trim()
            val rest = cleaned.substring(closeBracket + 1)
            if (!rest.startsWith(':')) return null
            val port = rest.substring(1).trim().toIntOrNull() ?: return null
            if (host.isEmpty() || port !in 1..65535) null else Pair(host, port)
        } else {
            val colonIdx = cleaned.lastIndexOf(':')
            if (colonIdx <= 0) return null
            val host = cleaned.substring(0, colonIdx).trim()
            val port = cleaned.substring(colonIdx + 1).trim().toIntOrNull() ?: return null
            if (host.isEmpty() || port !in 1..65535) null else Pair(host, port)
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

    fun safeBase64Decode(input: String): String? {
        return try {
            var cleaned = input
                .replace("\uFEFF", "")
                .replace(Regex("\\s+"), "")
                .replace('-', '+')
                .replace('_', '/')
            val mod = cleaned.length % 4
            if (mod > 0) {
                cleaned += "=".repeat(4 - mod)
            }
            val bytes = Base64.decode(cleaned, Base64.DEFAULT)
            String(bytes, StandardCharsets.UTF_8)
        } catch (_: Exception) {
            null
        }
    }
}
