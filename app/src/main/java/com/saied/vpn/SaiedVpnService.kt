package com.saied.vpn

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import android.util.Log
import androidx.core.app.NotificationCompat
import hev.htproxy.TProxyService
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.Socket
import java.net.URL
import java.util.ArrayDeque
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

class SaiedVpnService : VpnService() {

    enum class CoreType(val displayName: String, val binaryName: String, val configName: String) {
        XRAY("Xray", "libxray.so", "config.json"),
        SING_BOX("sing-box", "libsingbox.so", "singbox.json")
    }

    companion object {
        const val ACTION_START = "com.saied.vpn.action.START"
        const val ACTION_STOP = "com.saied.vpn.action.STOP"
        const val ACTION_VERIFY = "com.saied.vpn.action.VERIFY"
        const val EXTRA_RAW_CONFIG = "extra_raw_config"
        const val EXTRA_SERVER_NAME = "extra_server_name"
        const val EXTRA_PROTOCOL = "extra_protocol"
        const val EXTRA_SPLIT_TUNNELING = "extra_split_tunneling"

        private const val TAG = "SaiedVpnService"
        private const val CHANNEL_ID = "saied_vpn_tunnel"
        private const val NOTIF_ID = 1001
        private const val TUN_IPV4 = "198.18.0.1"

        fun detectCoreType(rawConfig: String): CoreType? {
            return when {
                XrayConfigBuilder.isSupportedByXray(rawConfig) -> CoreType.XRAY
                SingBoxConfigBuilder.isSupportedBySingBox(rawConfig) -> CoreType.SING_BOX
                else -> null
            }
        }
    }

    private val coreLock = Any()
    private val workerExecutor = Executors.newSingleThreadExecutor()
    private val dnsExecutor = Executors.newCachedThreadPool()
    private val isRunning = AtomicBoolean(false)
    private val shouldRun = AtomicBoolean(false)
    private val isTProxyStarted = AtomicBoolean(false)
    private val connectGeneration = AtomicInteger(0)

    @Volatile
    private var vpnInterface: ParcelFileDescriptor? = null

    @Volatile
    private var coreProcess: Process? = null

    @Volatile
    private var activeCoreName: String = ""

    private var statsExecutor: ScheduledExecutorService? = null

    private var sessionStartMs: Long = 0L
    private var prevRxBytes: Long = 0L
    private var prevTxBytes: Long = 0L
    private val coreLogTail = ArrayDeque<String>(24)

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                val gen = connectGeneration.incrementAndGet()
                shouldRun.set(false)
                try {
                    coreProcess?.destroyForcibly()
                } catch (_: Throwable) {
                }
                VpnStateManager.updateState("disconnected", "Disconnected")
                workerExecutor.execute {
                    stopCoreOnly()
                    stopForegroundCompat()
                    if (gen == connectGeneration.get()) {
                        stopSelf()
                    }
                }
                return START_NOT_STICKY
            }

            ACTION_VERIFY -> {
                if (isRunning.get()) {
                    val gen = connectGeneration.get()
                    startTunnelVerifyProbe(gen)
                }
                return START_STICKY
            }

            ACTION_START -> {
                val rawConfig = intent.getStringExtra(EXTRA_RAW_CONFIG).orEmpty()
                val serverName = intent.getStringExtra(EXTRA_SERVER_NAME).orEmpty().ifBlank { "saied vpn" }
                val protocol = intent.getStringExtra(EXTRA_PROTOCOL).orEmpty()
                val splitTunneling = intent.getBooleanExtra(EXTRA_SPLIT_TUNNELING, true)
                if (rawConfig.isNotBlank()) {
                    getSharedPreferences("saied_vpn_prefs", MODE_PRIVATE).edit()
                        .putString("tile_raw_config", rawConfig)
                        .putString("tile_server_name", serverName)
                        .putString("tile_protocol", protocol)
                        .putBoolean("tile_split_tunneling", splitTunneling)
                        .apply()
                }
                val coreLabel = detectCoreType(rawConfig)?.displayName ?: "core"

                val gen = connectGeneration.incrementAndGet()
                shouldRun.set(true)
                try {
                    coreProcess?.destroyForcibly()
                } catch (_: Throwable) {
                }

                startForegroundCompat("Connecting to $serverName ($coreLabel)...")
                VpnStateManager.currentServerName = serverName
                VpnStateManager.currentProtocol = protocol
                VpnStateManager.updateState("connecting", "Starting $coreLabel core...")

                workerExecutor.execute {
                    startVpnPipeline(gen, rawConfig, serverName, splitTunneling)
                }
                return START_STICKY
            }

            else -> return START_NOT_STICKY
        }
    }

    private fun startVpnPipeline(
        gen: Int,
        rawConfig: String,
        serverName: String,
        splitTunneling: Boolean
    ) {
        try {
            stopCoreOnly()
            if (gen != connectGeneration.get() || !shouldRun.get()) return

            if (rawConfig.isBlank()) {
                failAndStop(gen, "Empty configuration")
                return
            }

            val coreType = detectCoreType(rawConfig)
            if (coreType == null) {
                failAndStop(gen, "Unsupported protocol (SSR is not supported)")
                return
            }
            activeCoreName = coreType.displayName

            val coreBinary = File(applicationInfo.nativeLibraryDir, coreType.binaryName)
            try { if (!coreBinary.canExecute()) coreBinary.setExecutable(true, false) } catch (_: Throwable) {}
            if (!coreBinary.exists()) {
                failAndStop(gen, "${coreType.displayName} binary missing in APK (${coreType.binaryName})")
                return
            }

            val systemDnsIp = getActiveSystemIpv4Dns()
            val endpoint = when (coreType) {
                CoreType.XRAY -> XrayConfigBuilder.extractEndpoint(rawConfig)
                CoreType.SING_BOX -> SingBoxConfigBuilder.extractEndpoint(rawConfig)
            }
            val resolvedServerIps = if (endpoint != null && !XrayConfigBuilder.isIpLiteral(endpoint.host)) {
                resolveIpv4WithTimeout(endpoint.host, 2500L)
            } else {
                emptyList()
            }

            if (gen != connectGeneration.get() || !shouldRun.get()) return

            val configFile = File(filesDir, coreType.configName)
            val validationError = when (coreType) {
                CoreType.XRAY -> prepareXrayConfig(coreBinary, configFile, rawConfig, splitTunneling, resolvedServerIps, systemDnsIp)
                CoreType.SING_BOX -> prepareSingBoxConfig(coreBinary, configFile, rawConfig, splitTunneling, resolvedServerIps, systemDnsIp)
            }

            if (validationError.isNotBlank()) {
                failAndStop(gen, extractConciseError(validationError, "Invalid ${coreType.displayName} config"))
                return
            }

            if (gen != connectGeneration.get() || !shouldRun.get()) return

            clearCoreLogTail()
            val proc: Process
            synchronized(coreLock) {
                if (gen != connectGeneration.get() || !shouldRun.get()) return
                val cmd = when (coreType) {
                    CoreType.XRAY -> listOf(coreBinary.absolutePath, "run", "-c", configFile.absolutePath)
                    CoreType.SING_BOX -> listOf(coreBinary.absolutePath, "run", "-c", configFile.absolutePath)
                }
                val pb = ProcessBuilder(cmd)
                pb.directory(filesDir)
                pb.redirectErrorStream(true)
                if (coreType == CoreType.XRAY) {
                    pb.environment()["XRAY_LOCATION_ASSET"] = filesDir.absolutePath
                }
                proc = pb.start()
                coreProcess = proc
            }

            Thread {
                try {
                    BufferedReader(InputStreamReader(proc.inputStream)).use { reader ->
                        var line: String?
                        while (reader.readLine().also { line = it } != null) {
                            val msg = line?.trim() ?: continue
                            if (msg.isNotEmpty()) {
                                Log.d(TAG, "${coreType.displayName}: $msg")
                                appendCoreLog(msg)
                            }
                        }
                    }
                } catch (_: Throwable) {
                }
            }.apply {
                isDaemon = true
                start()
            }

            if (!waitForLocalPort(gen, proc, XrayConfigBuilder.SOCKS_PORT, 8000L)) {
                if (gen != connectGeneration.get() || !shouldRun.get()) return
                val reason = extractConciseError(
                    getCoreLogSummary(),
                    "${coreType.displayName} failed to listen on port ${XrayConfigBuilder.SOCKS_PORT}"
                )
                failAndStop(gen, reason)
                return
            }

            if (gen != connectGeneration.get() || !shouldRun.get()) return

            val tunLogFile = File(filesDir, "tun.log")
            try {
                if (tunLogFile.exists() && tunLogFile.length() > 64_000) {
                    tunLogFile.writeText("")
                }
            } catch (_: Throwable) {
            }

            val tunConfigFile = File(filesDir, "tun.yml")
            val safeLogPath = tunLogFile.absolutePath.replace("'", "''")
            tunConfigFile.writeText(
                """
                tunnel:
                  mtu: 1500
                  ipv4: $TUN_IPV4
                  multi-queue: false
                socks5:
                  port: ${XrayConfigBuilder.SOCKS_PORT}
                  address: 127.0.0.1
                  udp: 'udp'
                misc:
                  task-stack-size: 81920
                  tcp-buffer-size: 65536
                  connect-timeout: 5000
                  read-write-timeout: 60000
                  log-file: '$safeLogPath'
                  log-level: warn
                  limit-nofile: 65535
                """.trimIndent()
            )

            synchronized(coreLock) {
                if (gen != connectGeneration.get() || !shouldRun.get()) return

                val builder = Builder()
                    .setSession(serverName)
                    .setMtu(1500)
                    .addAddress(TUN_IPV4, 30)
                    .addRoute("0.0.0.0", 0)
                    .addDnsServer("1.1.1.1")
                    .addDnsServer("8.8.8.8")

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    builder.setMetered(false)
                }

                // Exclude our package so both libxray.so and libsingbox.so outbounds bypass TUN
                try {
                    builder.addDisallowedApplication(packageName)
                } catch (e: Throwable) {
                    Log.w(TAG, "addDisallowedApplication failed", e)
                }

                val pfd = builder.establish()
                if (pfd == null) {
                    throw IllegalStateException("Android denied VPN tunnel interface")
                }
                vpnInterface = pfd

                TProxyService.TProxyStartService(tunConfigFile.absolutePath, pfd.fd)
                isTProxyStarted.set(true)
            }

            try {
                Thread.sleep(250L)
            } catch (_: InterruptedException) {
                return
            }

            if (gen != connectGeneration.get() || !shouldRun.get()) return
            if (!proc.isAlive) {
                val reason = extractConciseError(getCoreLogSummary(), "${coreType.displayName} exited unexpectedly")
                failAndStop(gen, reason)
                return
            }

            isRunning.set(true)
        getSharedPreferences("saied_vpn_prefs", MODE_PRIVATE).edit().putBoolean("tile_is_running", true).apply()
        SaiedTileService.requestUpdate(this)
            sessionStartMs = System.currentTimeMillis()
            prevRxBytes = 0L
            prevTxBytes = 0L

            updateNotification("Connected to $serverName (${coreType.displayName})")
            VpnStateManager.updateState("connected", "Connected to $serverName (${coreType.displayName})")
            startStatsLoop()
            startTunnelVerifyProbe(gen)
        } catch (t: Throwable) {
            Log.e(TAG, "VPN startup failed", t)
            if (gen == connectGeneration.get()) {
                failAndStop(gen, t.message ?: t.javaClass.simpleName)
            }
        }
    }

    private fun prepareXrayConfig(
        xrayBinary: File,
        configFile: File,
        rawConfig: String,
        splitTunneling: Boolean,
        resolvedServerIps: List<String>,
        systemDnsIp: String?
    ): String {
        var hasGeoIp = copyAssetIfPresent("geoip.dat")
        var hasGeoSite = copyAssetIfPresent("geosite.dat")
        var stripAllowInsecure = false
        var stripPqv = false
        var lastTestError = ""

        for (attempt in 0..4) {
            val options = XrayConfigBuilder.BuildOptions(
                splitTunneling = splitTunneling,
                hasGeoIp = hasGeoIp,
                hasGeoSite = hasGeoSite,
                resolvedServerIps = resolvedServerIps,
                systemDnsIp = systemDnsIp,
                stripAllowInsecure = stripAllowInsecure,
                stripPqv = stripPqv
            )
            val configJson = XrayConfigBuilder.buildConfig(rawConfig, options)
            configFile.writeText(configJson)

            val (ok, testOut) = runCoreConfigTest(
                cmd = listOf(xrayBinary.absolutePath, "run", "-test", "-c", configFile.absolutePath),
                setXrayAssetEnv = true,
                label = "xray"
            )
            if (ok) return ""

            lastTestError = testOut
            val lowerOut = testOut.lowercase()
            var changed = false

            if (hasGeoSite && lowerOut.contains("geosite")) {
                hasGeoSite = false
                changed = true
            }
            if (hasGeoIp && lowerOut.contains("geoip")) {
                hasGeoIp = false
                changed = true
            }
            if (!stripAllowInsecure && lowerOut.contains("allowinsecure")) {
                stripAllowInsecure = true
                changed = true
            }
            if (!stripPqv && (lowerOut.contains("mldsa65") || lowerOut.contains("pqv"))) {
                stripPqv = true
                changed = true
            }
            if (!changed) break
        }
        return lastTestError
    }

    private fun prepareSingBoxConfig(
        singBoxBinary: File,
        configFile: File,
        rawConfig: String,
        splitTunneling: Boolean,
        resolvedServerIps: List<String>,
        systemDnsIp: String?
    ): String {
        val candidates = listOf(
            Pair(false, true),  // modern 1.12+ with server_ports (mport)
            Pair(false, false), // modern 1.12+ with single server_port
            Pair(true, true),   // legacy 1.10/1.11 with server_ports
            Pair(true, false)   // legacy 1.10/1.11 with single server_port
        )
        var lastTestError = ""
        for ((legacySchema, useServerPorts) in candidates) {
            val options = SingBoxConfigBuilder.BuildOptions(
                splitTunneling = splitTunneling,
                resolvedServerIps = resolvedServerIps,
                systemDnsIp = systemDnsIp,
                legacySchema = legacySchema,
                useServerPorts = useServerPorts
            )
            val configJson = SingBoxConfigBuilder.buildConfig(rawConfig, options)
            configFile.writeText(configJson)

            val (ok, testOut) = runCoreConfigTest(
                cmd = listOf(singBoxBinary.absolutePath, "check", "-c", configFile.absolutePath),
                setXrayAssetEnv = false,
                label = "sing-box"
            )
            if (ok) return ""
            lastTestError = testOut
        }
        return lastTestError
    }

    private fun runCoreConfigTest(
        cmd: List<String>,
        setXrayAssetEnv: Boolean,
        label: String
    ): Pair<Boolean, String> {
        var proc: Process? = null
        return try {
            val pb = ProcessBuilder(cmd)
            pb.directory(filesDir)
            pb.redirectErrorStream(true)
            if (setXrayAssetEnv) {
                pb.environment()["XRAY_LOCATION_ASSET"] = filesDir.absolutePath
            }
            proc = pb.start()

            val sb = StringBuilder()
            val readerThread = Thread {
                try {
                    BufferedReader(InputStreamReader(proc.inputStream)).use { reader ->
                        var line: String?
                        while (reader.readLine().also { line = it } != null) {
                            if (sb.length < 4000) {
                                sb.append(line).append('\n')
                            }
                        }
                    }
                } catch (_: Throwable) {
                }
            }
            readerThread.start()

            val finished = proc.waitFor(6, TimeUnit.SECONDS)
            if (!finished) {
                proc.destroyForcibly()
                return Pair(true, "")
            }
            readerThread.join(500)
            val exitCode = proc.exitValue()
            val output = sb.toString().trim()
            if (exitCode == 0) {
                Pair(true, output)
            } else {
                Log.w(TAG, "$label check failed ($exitCode): $output")
                Pair(false, output)
            }
        } catch (t: Throwable) {
            Log.w(TAG, "$label check could not run", t)
            Pair(true, "")
        } finally {
            try {
                proc?.destroyForcibly()
            } catch (_: Throwable) {
            }
        }
    }

    private fun startTunnelVerifyProbe(gen: Int) {
        Thread {
            if (gen != connectGeneration.get() || !isRunning.get()) return@Thread
            var lastError = ""
            // Two attempts so QUIC/UDP handshakes (Hysteria2/TUIC) have time to settle
            for (attempt in 0..1) {
                if (gen != connectGeneration.get() || !isRunning.get()) return@Thread
                var conn: HttpURLConnection? = null
                try {
                    val proxy = Proxy(Proxy.Type.HTTP, InetSocketAddress("127.0.0.1", XrayConfigBuilder.HTTP_PORT))
                    val startNs = System.nanoTime()
                    conn = (URL("https://www.gstatic.com/generate_204").openConnection(proxy) as HttpURLConnection).apply {
                        connectTimeout = 7500
                        readTimeout = 7500
                        instanceFollowRedirects = false
                        requestMethod = "GET"
                    }
                    val code = conn.responseCode
                    val latencyMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)
                    if (gen != connectGeneration.get() || !isRunning.get()) return@Thread
                    if (code == 204 || code in 200..399) {
                        val tag = if (activeCoreName.isNotBlank()) " via $activeCoreName" else ""
                        VpnStateManager.updateTunnelVerified(true, latencyMs, "Connected (${latencyMs} ms$tag)")
                        return@Thread
                    } else {
                        lastError = "Unexpected HTTP $code through tunnel"
                    }
                } catch (t: Throwable) {
                    lastError = t.message ?: "No response from server"
                } finally {
                    try {
                        conn?.disconnect()
                    } catch (_: Throwable) {
                    }
                }
                if (attempt == 0) {
                    try {
                        Thread.sleep(1000L)
                    } catch (_: InterruptedException) {
                        return@Thread
                    }
                }
            }
            if (gen == connectGeneration.get() && isRunning.get()) {
                val logHint = extractConciseError(getCoreLogSummary(), lastError.ifBlank { "No response from server" })
                VpnStateManager.updateTunnelVerified(false, -1L, logHint)
            }
        }.apply {
            isDaemon = true
            start()
        }
    }

    private fun failAndStop(gen: Int, reason: String) {
        shouldRun.set(false)
        stopCoreOnly()
        if (gen == connectGeneration.get()) {
            VpnStateManager.updateState("error", reason.take(160))
            stopForegroundCompat()
            stopSelf()
        }
    }

    private fun waitForLocalPort(gen: Int, proc: Process, port: Int, timeoutMs: Long): Boolean {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (gen != connectGeneration.get() || !shouldRun.get()) return false
            if (!proc.isAlive) return false
            try {
                Socket().use { sock ->
                    sock.connect(InetSocketAddress("127.0.0.1", port), 150)
                    return proc.isAlive
                }
            } catch (_: Exception) {
                try {
                    Thread.sleep(100)
                } catch (_: InterruptedException) {
                    return false
                }
            }
        }
        return false
    }

    private fun copyAssetIfPresent(name: String): Boolean {
        val outFile = File(filesDir, name)
        if (outFile.exists() && outFile.length() > 10_000L) return true
        return try {
            assets.open(name).use { input ->
                outFile.outputStream().use { output ->
                    input.copyTo(output)
                }
            }
            outFile.exists() && outFile.length() > 10_000L
        } catch (_: Throwable) {
            false
        }
    }

    private fun getActiveSystemIpv4Dns(): String? {
        return try {
            val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            val network = cm.activeNetwork ?: return null
            val lp = cm.getLinkProperties(network) ?: return null
            for (addr in lp.dnsServers) {
                if (addr is Inet4Address) {
                    val ip = addr.hostAddress ?: continue
                    if (!addr.isLoopbackAddress && !addr.isAnyLocalAddress && !ip.startsWith("198.18.")) {
                        return ip
                    }
                }
            }
            null
        } catch (_: Throwable) {
            null
        }
    }

    private fun resolveIpv4WithTimeout(host: String, timeoutMs: Long): List<String> {
        val future = dnsExecutor.submit<List<String>> {
            try {
                InetAddress.getAllByName(host)
                    .filterIsInstance<Inet4Address>()
                    .filter { addr ->
                        val ip = addr.hostAddress.orEmpty()
                        !addr.isLoopbackAddress &&
                            !addr.isLinkLocalAddress &&
                            !addr.isMulticastAddress &&
                            !addr.isAnyLocalAddress &&
                            !ip.startsWith("10.10.34.") &&
                            !ip.startsWith("10.10.35.") &&
                            !ip.startsWith("10.10.36.")
                    }
                    .mapNotNull { it.hostAddress }
                    .distinct()
            } catch (_: Throwable) {
                emptyList()
            }
        }
        return try {
            future.get(timeoutMs, TimeUnit.MILLISECONDS)
        } catch (_: Throwable) {
            future.cancel(true)
            emptyList()
        }
    }

    private fun appendCoreLog(line: String) {
        synchronized(coreLogTail) {
            if (coreLogTail.size >= 24) {
                coreLogTail.removeFirst()
            }
            coreLogTail.addLast(line)
        }
    }

    private fun clearCoreLogTail() {
        synchronized(coreLogTail) {
            coreLogTail.clear()
        }
    }

    private fun getCoreLogSummary(): String {
        synchronized(coreLogTail) {
            return coreLogTail.joinToString("\n")
        }
    }

    private fun extractConciseError(raw: String, fallback: String): String {
        val lines = raw.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .toList()
        val match = lines.lastOrNull { line ->
            val l = line.lowercase()
            l.contains("error") ||
                l.contains("failed") ||
                l.contains("fatal") ||
                l.contains("panic") ||
                l.contains("invalid") ||
                l.contains("not found") ||
                l.contains("unknown") ||
                l.contains("rejected") ||
                l.contains("refused") ||
                l.contains("bind:") ||
                l.contains("timeout") ||
                l.contains("x509")
        }
        return (match ?: lines.lastOrNull() ?: fallback).take(150)
    }

    private fun startStatsLoop() {
        statsExecutor?.shutdownNow()
        statsExecutor = Executors.newSingleThreadScheduledExecutor().also { exec ->
            exec.scheduleAtFixedRate({
                if (!isRunning.get()) return@scheduleAtFixedRate
                try {
                    val durationSec = (System.currentTimeMillis() - sessionStartMs) / 1000L
                    var downMbps = 0.0
                    var upMbps = 0.0
                    var totalMB = 0.0

                    if (isTProxyStarted.get()) {
                        val stats = TProxyService.TProxyGetStats()
                        if (stats != null && stats.size >= 4) {
                            val txBytes = stats[1]
                            val rxBytes = stats[3]
                            if (prevRxBytes > 0L || prevTxBytes > 0L) {
                                val deltaRx = (rxBytes - prevRxBytes).coerceAtLeast(0L)
                                val deltaTx = (txBytes - prevTxBytes).coerceAtLeast(0L)
                                downMbps = (deltaRx * 8.0) / 1_000_000.0
                                upMbps = (deltaTx * 8.0) / 1_000_000.0
                            }
                            prevRxBytes = rxBytes
                            prevTxBytes = txBytes
                            totalMB = (rxBytes + txBytes) / (1024.0 * 1024.0)
                        }
                    }

                    VpnStateManager.updateStats(downMbps, upMbps, totalMB, durationSec)
                } catch (t: Throwable) {
                    Log.w(TAG, "Stats read failed", t)
                }
            }, 1, 1, TimeUnit.SECONDS)
        }
    }

    private fun stopCoreOnly() {
        isRunning.set(false)
        getSharedPreferences("saied_vpn_prefs", MODE_PRIVATE).edit().putBoolean("tile_is_running", false).apply()
        SaiedTileService.requestUpdate(this)
        statsExecutor?.shutdownNow()
        statsExecutor = null

        val procToStop: Process?
        val pfdToClose: ParcelFileDescriptor?
        val stopTProxy: Boolean
        synchronized(coreLock) {
            stopTProxy = isTProxyStarted.getAndSet(false)
            pfdToClose = vpnInterface
            vpnInterface = null
            procToStop = coreProcess
            coreProcess = null
        }

        if (stopTProxy) {
            try {
                TProxyService.TProxyStopService()
            } catch (t: Throwable) {
                Log.w(TAG, "TProxyStopService error", t)
            }
        }

        try {
            pfdToClose?.close()
        } catch (_: Throwable) {
        }

        if (procToStop != null) {
            try {
                procToStop.destroy()
                if (!procToStop.waitFor(500, TimeUnit.MILLISECONDS)) {
                    procToStop.destroyForcibly()
                    procToStop.waitFor(500, TimeUnit.MILLISECONDS)
                }
            } catch (_: Throwable) {
            }
        }
    }

    override fun onRevoke() {
        val gen = connectGeneration.incrementAndGet()
        shouldRun.set(false)
        try {
            coreProcess?.destroyForcibly()
        } catch (_: Throwable) {
        }
        VpnStateManager.updateState("disconnected", "VPN revoked by system")
        workerExecutor.execute {
            stopCoreOnly()
            stopForegroundCompat()
            if (gen == connectGeneration.get()) {
                stopSelf()
            }
        }
        super.onRevoke()
    }

    override fun onDestroy() {
        connectGeneration.incrementAndGet()
        shouldRun.set(false)
        try {
            coreProcess?.destroyForcibly()
        } catch (_: Throwable) {
        }
        statsExecutor?.shutdownNow()
        statsExecutor = null
        val t = Thread {
            stopCoreOnly()
        }.apply {
            isDaemon = true
            start()
        }
        try {
            t.join(1200)
        } catch (_: InterruptedException) {
        }
        workerExecutor.shutdownNow()
        dnsExecutor.shutdownNow()
        super.onDestroy()
    }

    private fun createNotificationChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            "saied vpn Connection",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            setShowBadge(false)
            description = "Active VPN tunnel status"
        }
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(channel)
    }

    private fun buildNotification(text: String): Notification {
        createNotificationChannel()

        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPending = PendingIntent.getActivity(
            this,
            0,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = Intent(this, SaiedVpnService::class.java).apply {
            action = ACTION_STOP
        }
        val stopPending = PendingIntent.getService(
            this,
            1,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_vpn_key)
            .setContentTitle("saied vpn")
            .setContentText(text)
            .setOngoing(true)
            .setContentIntent(openPending)
            .addAction(0, "Disconnect", stopPending)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }

    private fun startForegroundCompat(text: String) {
        val notification = buildNotification(text)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                NOTIF_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            startForeground(NOTIF_ID, notification)
        }
    }

    private fun updateNotification(text: String) {
        val nm = getSystemService(NotificationManager::class.java)
        nm.notify(NOTIF_ID, buildNotification(text))
    }

    private fun stopForegroundCompat() {
        try {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } catch (_: Throwable) {
        }
    }
}
