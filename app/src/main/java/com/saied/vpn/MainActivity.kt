package com.saied.vpn

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import android.os.Looper
import android.provider.Settings
import android.webkit.JavascriptInterface
import android.webkit.PermissionRequest
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.webkit.WebViewAssetLoader
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URL
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class MainActivity : AppCompatActivity(), VpnStateManager.Listener {

    private lateinit var webView: WebView
    private val prefs by lazy { getSharedPreferences("saied_vpn_prefs", Context.MODE_PRIVATE) }
    private val ioExecutor = Executors.newCachedThreadPool()
    private val pingExecutor = Executors.newFixedThreadPool(6)

    private var pendingRawConfig: String = ""
    private var pendingServerName: String = ""
    private var pendingProtocol: String = ""

    private var pendingWebPermission: PermissionRequest? = null
    private var filePathCallback: ValueCallback<Array<Uri>>? = null

    private val vpnPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            if (pendingRawConfig.isNotBlank()) {
                startVpnServiceNow(pendingRawConfig, pendingServerName, pendingProtocol)
            } else {
                runJs("window.onVpnStateChanged && window.onVpnStateChanged('error', 'Missing config after permission');")
            }
        } else {
            runJs("window.onVpnStateChanged && window.onVpnStateChanged('error', 'VPN permission denied');")
        }
    }

    private val cameraPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        val req = pendingWebPermission
        pendingWebPermission = null
        if (req != null) {
            if (granted) req.grant(req.resources) else req.deny()
        }
    }

    private val notifPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { _ ->
    }

    private val fileChooserLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val cb = filePathCallback
        filePathCallback = null
        if (cb == null) return@registerForActivityResult

        if (result.resultCode == Activity.RESULT_OK) {
            val data = result.data
            val singleUri = data?.data
            val clipUri = if (data?.clipData != null && data.clipData!!.itemCount > 0) {
                data.clipData!!.getItemAt(0).uri
            } else {
                null
            }
            val chosen = singleUri ?: clipUri
            if (chosen != null) {
                cb.onReceiveValue(arrayOf(chosen))
            } else {
                cb.onReceiveValue(null)
            }
        } else {
            cb.onReceiveValue(null)
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (savedInstanceState != null) {
            pendingRawConfig = savedInstanceState.getString("pending_raw", "")
            pendingServerName = savedInstanceState.getString("pending_name", "")
            pendingProtocol = savedInstanceState.getString("pending_proto", "")
        }

        requestNotificationPermissionIfNeeded()

        if ((applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0) {
            WebView.setWebContentsDebuggingEnabled(true)
        }

        webView = WebView(this)
        setContentView(webView)

        val assetLoader = WebViewAssetLoader.Builder()
            .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(this))
            .build()

        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            mediaPlaybackRequiresUserGesture = false
            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            allowFileAccess = false
            allowContentAccess = true
        }

        webView.addJavascriptInterface(AndroidBridge(), "AndroidBridge")

        webView.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(
                view: WebView,
                request: WebResourceRequest
            ): WebResourceResponse? {
                return assetLoader.shouldInterceptRequest(request.url)
            }

            override fun shouldOverrideUrlLoading(
                view: WebView,
                request: WebResourceRequest
            ): Boolean {
                val url = request.url.toString()
                if (url.startsWith("https://appassets.androidplatform.net/")) {
                    return false
                }
                return try {
                    startActivity(Intent(Intent.ACTION_VIEW, request.url))
                    true
                } catch (_: Exception) {
                    true
                }
            }
        }

        webView.webChromeClient = object : WebChromeClient() {
            override fun onPermissionRequest(request: PermissionRequest) {
                runOnUiThread {
                    val needsCamera = request.resources.contains(PermissionRequest.RESOURCE_VIDEO_CAPTURE)
                    if (!needsCamera) {
                        request.grant(request.resources)
                        return@runOnUiThread
                    }
                    if (ContextCompat.checkSelfPermission(
                            this@MainActivity,
                            Manifest.permission.CAMERA
                        ) == PackageManager.PERMISSION_GRANTED
                    ) {
                        request.grant(request.resources)
                    } else {
                        pendingWebPermission = request
                        cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                    }
                }
            }

            override fun onShowFileChooser(
                webView: WebView,
                filePathCallback: ValueCallback<Array<Uri>>,
                fileChooserParams: FileChooserParams
            ): Boolean {
                this@MainActivity.filePathCallback?.onReceiveValue(null)
                this@MainActivity.filePathCallback = filePathCallback
                val intent = Intent(Intent.ACTION_GET_CONTENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = "image/*"
                }
                return try {
                    fileChooserLauncher.launch(Intent.createChooser(intent, "Select QR Image"))
                    true
                } catch (_: Exception) {
                    this@MainActivity.filePathCallback = null
                    false
                }
            }
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                webView.evaluateJavascript(
                    "(function(){ if(window.handleAndroidBack){ return window.handleAndroidBack(); } return false; })()"
                ) { result ->
                    if (result != "true") {
                        isEnabled = false
                        onBackPressedDispatcher.onBackPressed()
                        isEnabled = true
                    }
                }
            }
        })

        webView.loadUrl("https://appassets.androidplatform.net/assets/index.html")
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString("pending_raw", pendingRawConfig)
        outState.putString("pending_name", pendingServerName)
        outState.putString("pending_proto", pendingProtocol)
    }

    override fun onStart() {
        super.onStart()
        VpnStateManager.setListener(this)
    }

    override fun onResume() {
        super.onResume()
        VpnStateManager.setListener(this)
        pushCurrentStateToJs()
    }

    override fun onStop() {
        VpnStateManager.setListener(null)
        super.onStop()
    }

    override fun onDestroy() {
        VpnStateManager.setListener(null)
        ioExecutor.shutdownNow()
        pingExecutor.shutdownNow()
        try {
            webView.destroy()
        } catch (_: Exception) {
        }
        super.onDestroy()
    }

    override fun onStateChanged(state: String, message: String) {
        runJs(
            "window.onVpnStateChanged && window.onVpnStateChanged(${JSONObject.quote(state)}, ${JSONObject.quote(message)});"
        )
    }

    override fun onStatsUpdated(downMbps: Double, upMbps: Double, totalMB: Double, durationSec: Long) {
        runJs(
            "window.onVpnStats && window.onVpnStats($downMbps, $upMbps, $totalMB, $durationSec);"
        )
    }

    override fun onTunnelVerified(ok: Boolean, latencyMs: Long, message: String) {
        runJs(
            "window.onTunnelVerified && window.onTunnelVerified($ok, $latencyMs, ${JSONObject.quote(message)});"
        )
    }

    private fun pushCurrentStateToJs() {
        val state = VpnStateManager.currentState
        val msg = VpnStateManager.currentMessage
        runJs(
            "window.onVpnStateChanged && window.onVpnStateChanged(${JSONObject.quote(state)}, ${JSONObject.quote(msg)});"
        )
        if (state == "connected") {
            runJs(
                "window.onVpnStats && window.onVpnStats(${VpnStateManager.lastDownMbps}, ${VpnStateManager.lastUpMbps}, ${VpnStateManager.lastTotalMB}, ${VpnStateManager.lastDurationSec});"
            )
            if (VpnStateManager.hasVerifyResult) {
                runJs(
                    "window.onTunnelVerified && window.onTunnelVerified(${VpnStateManager.lastVerifyOk}, ${VpnStateManager.lastVerifyLatencyMs}, ${JSONObject.quote(VpnStateManager.lastVerifyMessage)});"
                )
            }
        }
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED
            ) {
                notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    private fun startVpnServiceNow(rawConfig: String, serverName: String, protocol: String) {
        val splitTunneling = prefs.getBoolean("split_tunneling", true)
        val intent = Intent(this, SaiedVpnService::class.java).apply {
            action = SaiedVpnService.ACTION_START
            putExtra(SaiedVpnService.EXTRA_RAW_CONFIG, rawConfig)
            putExtra(SaiedVpnService.EXTRA_SERVER_NAME, serverName)
            putExtra(SaiedVpnService.EXTRA_PROTOCOL, protocol)
            putExtra(SaiedVpnService.EXTRA_SPLIT_TUNNELING, splitTunneling)
        }
        ContextCompat.startForegroundService(this, intent)
    }

    private fun fetchUrlWithRedirects(initialUrl: String): Pair<String, String> {
        var currentUrl = initialUrl
        for (hop in 0..5) {
            var conn: HttpURLConnection? = null
            try {
                val url = URL(currentUrl)
                conn = (url.openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 10000
                    readTimeout = 15000
                    instanceFollowRedirects = false
                    setRequestProperty("User-Agent", "v2rayNG/1.8.23")
                }
                val code = conn.responseCode
                if (code in listOf(301, 302, 303, 307, 308)) {
                    val location = conn.getHeaderField("Location")
                        ?: return Pair("", "HTTP $code redirect missing Location")
                    currentUrl = URL(url, location).toString()
                    continue
                }
                if (code in 200..299) {
                    val body = BufferedReader(InputStreamReader(conn.inputStream, Charsets.UTF_8))
                        .use { it.readText() }
                        .removePrefix("\uFEFF")
                    return Pair(body, "")
                }
                val errBody = try {
                    conn.errorStream?.let { s ->
                        BufferedReader(InputStreamReader(s, Charsets.UTF_8)).use { it.readText() }.take(80)
                    }.orEmpty()
                } catch (_: Exception) {
                    ""
                }
                return Pair("", if (errBody.isNotBlank()) "HTTP $code: $errBody" else "HTTP $code")
            } finally {
                conn?.disconnect()
            }
        }
        return Pair("", "Too many redirects")
    }

    private fun runJs(script: String) {
        runOnUiThread {
            if (!isFinishing && !isDestroyed) {
                webView.evaluateJavascript(script, null)
            }
        }
    }

    inner class AndroidBridge {

        @JavascriptInterface
        fun connectVpn(rawConfig: String, serverName: String, protocol: String) {
            runOnUiThread {
                pendingRawConfig = rawConfig
                pendingServerName = serverName
                pendingProtocol = protocol
                val prepareIntent = VpnService.prepare(this@MainActivity)
                if (prepareIntent != null) {
                    vpnPermissionLauncher.launch(prepareIntent)
                } else {
                    startVpnServiceNow(rawConfig, serverName, protocol)
                }
            }
        }

        @JavascriptInterface
        fun disconnectVpn() {
            runOnUiThread {
                val intent = Intent(this@MainActivity, SaiedVpnService::class.java).apply {
                    action = SaiedVpnService.ACTION_STOP
                }
                try {
                    startService(intent)
                } catch (_: Exception) {
                }
            }
        }

        @JavascriptInterface
        fun testActiveTunnel() {
            runOnUiThread {
                if (VpnStateManager.currentState == "connected") {
                    val intent = Intent(this@MainActivity, SaiedVpnService::class.java).apply {
                        action = SaiedVpnService.ACTION_VERIFY
                    }
                    try {
                        startService(intent)
                    } catch (_: Exception) {
                    }
                }
            }
        }

        @JavascriptInterface
        fun syncState() {
            val autoConnect = prefs.getBoolean("auto_connect", false)
            val splitTunneling = prefs.getBoolean("split_tunneling", true)
            runJs(
                "window.onNativeSettingsLoaded && window.onNativeSettingsLoaded($autoConnect, $splitTunneling);"
            )
            pushCurrentStateToJs()
        }

        @JavascriptInterface
        fun saveSetting(key: String, value: Boolean) {
            prefs.edit().putBoolean(key, value).apply()
        }

        @JavascriptInterface
        fun openVpnSettings() {
            runOnUiThread {
                try {
                    startActivity(Intent(Settings.ACTION_VPN_SETTINGS))
                } catch (_: Exception) {
                }
            }
        }

        @JavascriptInterface
        fun readClipboard(): String {
            fun readNow(): String {
                return try {
                    val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    val clip = cm.primaryClip
                    if (clip != null && clip.itemCount > 0) {
                        clip.getItemAt(0).coerceToText(this@MainActivity)?.toString().orEmpty()
                    } else {
                        ""
                    }
                } catch (_: Exception) {
                    ""
                }
            }

            if (Looper.myLooper() == Looper.getMainLooper()) {
                return readNow()
            }
            var result = ""
            val latch = CountDownLatch(1)
            runOnUiThread {
                result = readNow()
                latch.countDown()
            }
            try {
                latch.await(600, TimeUnit.MILLISECONDS)
            } catch (_: InterruptedException) {
            }
            return result
        }

        @JavascriptInterface
        fun fetchSublink(urlStr: String) {
            ioExecutor.execute {
                try {
                    val (body, err) = fetchUrlWithRedirects(urlStr)
                    runJs(
                        "window.onSublinkResult && window.onSublinkResult(${JSONObject.quote(urlStr)}, ${JSONObject.quote(body)}, ${JSONObject.quote(err)});"
                    )
                } catch (e: Exception) {
                    runJs(
                        "window.onSublinkResult && window.onSublinkResult(${JSONObject.quote(urlStr)}, '', ${JSONObject.quote(e.message ?: "Network error")});"
                    )
                }
            }
        }

        @JavascriptInterface
        fun pingServer(id: String, rawConfig: String) {
            pingExecutor.execute {
                if (SingBoxConfigBuilder.isSupportedBySingBox(rawConfig)) {
                    // Hysteria / Hysteria2 / TUIC use UDP/QUIC; TCP connect would falsely time out.
                    // Return -2 so the UI shows "UDP" and real latency is measured on connect.
                    runJs("window.onServerPing && window.onServerPing(${JSONObject.quote(id)}, -2);")
                    return@execute
                }
                val endpoint = XrayConfigBuilder.extractEndpoint(rawConfig)
                if (endpoint == null) {
                    runJs("window.onServerPing && window.onServerPing(${JSONObject.quote(id)}, -1);")
                    return@execute
                }
                val startNs = System.nanoTime()
                val ms = try {
                    Socket().use { socket ->
                        socket.connect(InetSocketAddress(endpoint.host, endpoint.port), 3000)
                        ((System.nanoTime() - startNs) / 1_000_000L).toInt().coerceAtLeast(1)
                    }
                } catch (_: Exception) {
                    -1
                }
                runJs("window.onServerPing && window.onServerPing(${JSONObject.quote(id)}, $ms);")
            }
        }
    }
}
