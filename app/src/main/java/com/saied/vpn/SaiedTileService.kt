package com.saied.vpn

import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.VpnService
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import androidx.annotation.RequiresApi

@RequiresApi(Build.VERSION_CODES.N)
class SaiedTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        updateTileState()
    }

    override fun onClick() {
        super.onClick()
        val prefs = getSharedPreferences("saied_vpn_prefs", Context.MODE_PRIVATE)
        val isRunning = prefs.getBoolean("tile_is_running", false)

        if (isRunning) {
            val stopIntent = Intent(this, SaiedVpnService::class.java).apply {
                action = SaiedVpnService.ACTION_STOP
            }
            startService(stopIntent)
            updateTileState(forceState = false)
            return
        }

        val rawConfig = prefs.getString("tile_raw_config", "").orEmpty()
        val prepareIntent = VpnService.prepare(this)

        if (prepareIntent != null || rawConfig.isBlank()) {
            val launchIntent = Intent(this, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                val pi = PendingIntent.getActivity(
                    this, 0, launchIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                startActivityAndCollapse(pi)
            } else {
                @Suppress("DEPRECATION")
                startActivityAndCollapse(launchIntent)
            }
            return
        }

        val startIntent = Intent(this, SaiedVpnService::class.java).apply {
            action = SaiedVpnService.ACTION_START
            putExtra(SaiedVpnService.EXTRA_RAW_CONFIG, rawConfig)
            putExtra(SaiedVpnService.EXTRA_SERVER_NAME, prefs.getString("tile_server_name", "Saied VPN"))
            putExtra(SaiedVpnService.EXTRA_PROTOCOL, prefs.getString("tile_protocol", ""))
            putExtra(SaiedVpnService.EXTRA_SPLIT_TUNNELING, prefs.getBoolean("tile_split_tunneling", true))
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startForegroundService(startIntent)
        } else {
            startService(startIntent)
        }
        updateTileState(forceState = true)
    }

    private fun updateTileState(forceState: Boolean? = null) {
        val tile = qsTile ?: return
        val prefs = getSharedPreferences("saied_vpn_prefs", Context.MODE_PRIVATE)
        val running = forceState ?: prefs.getBoolean("tile_is_running", false)
        tile.state = if (running) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.subtitle = if (running) {
                prefs.getString("tile_server_name", "متصل")
            } else {
                "قطع"
            }
        }
        tile.updateTile()
    }

    companion object {
        fun requestUpdate(context: Context) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                try {
                    requestListeningState(
                        context,
                        ComponentName(context, SaiedTileService::class.java)
                    )
                } catch (_: Exception) {
                }
            }
        }
    }
}
