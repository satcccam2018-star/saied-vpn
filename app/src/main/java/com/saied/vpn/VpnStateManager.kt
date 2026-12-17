package com.saied.vpn

import android.os.Handler
import android.os.Looper

object VpnStateManager {
    interface Listener {
        fun onStateChanged(state: String, message: String)
        fun onStatsUpdated(downMbps: Double, upMbps: Double, totalMB: Double, durationSec: Long)
        fun onTunnelVerified(ok: Boolean, latencyMs: Long, message: String)
    }

    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile
    var currentState: String = "disconnected"
        private set

    @Volatile
    var currentMessage: String = ""
        private set

    @Volatile
    var currentServerName: String = ""

    @Volatile
    var currentProtocol: String = ""

    @Volatile
    var lastDownMbps: Double = 0.0
        private set

    @Volatile
    var lastUpMbps: Double = 0.0
        private set

    @Volatile
    var lastTotalMB: Double = 0.0
        private set

    @Volatile
    var lastDurationSec: Long = 0L
        private set

    @Volatile
    var hasVerifyResult: Boolean = false
        private set

    @Volatile
    var lastVerifyOk: Boolean = false
        private set

    @Volatile
    var lastVerifyLatencyMs: Long = -1L
        private set

    @Volatile
    var lastVerifyMessage: String = ""
        private set

    @Volatile
    private var listener: Listener? = null

    fun setListener(l: Listener?) {
        listener = l
    }

    fun updateState(state: String, message: String = "") {
        currentState = state
        currentMessage = message
        if (state == "disconnected" || state == "error" || state == "connecting") {
            lastDownMbps = 0.0
            lastUpMbps = 0.0
            lastDurationSec = 0L
            hasVerifyResult = false
            lastVerifyOk = false
            lastVerifyLatencyMs = -1L
            lastVerifyMessage = ""
        }
        mainHandler.post {
            listener?.onStateChanged(state, message)
        }
    }

    fun updateStats(downMbps: Double, upMbps: Double, totalMB: Double, durationSec: Long) {
        lastDownMbps = downMbps
        lastUpMbps = upMbps
        lastTotalMB = totalMB
        lastDurationSec = durationSec
        mainHandler.post {
            listener?.onStatsUpdated(downMbps, upMbps, totalMB, durationSec)
        }
    }

    fun updateTunnelVerified(ok: Boolean, latencyMs: Long, message: String) {
        hasVerifyResult = true
        lastVerifyOk = ok
        lastVerifyLatencyMs = latencyMs
        lastVerifyMessage = message
        mainHandler.post {
            listener?.onTunnelVerified(ok, latencyMs, message)
        }
    }
}
