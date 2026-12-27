package com.ace6jly.app

import android.app.ActivityManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.widget.Toast
import androidx.annotation.RequiresApi

@RequiresApi(Build.VERSION_CODES.N)
abstract class BaseCamTileService(
    private val camLabel: String,
    private val serviceClass: Class<*>,
    private val launchActivityClass: Class<*>
) : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        updateTileState(isServiceRunning(serviceClass))
    }

    override fun onClick() {
        super.onClick()
        val isRunning = isServiceRunning(serviceClass)

        if (isRunning) {
            stopService(Intent(this, serviceClass))
            updateTileState(false)
            Toast.makeText(this, "已停止${camLabel}并保存", Toast.LENGTH_SHORT).show()
        } else {
            val launchIntent = Intent(this, launchActivityClass).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                val pendingIntent = PendingIntent.getActivity(
                    this,
                    camLabel.hashCode(),
                    launchIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                startActivityAndCollapse(pendingIntent)
            } else {
                @Suppress("DEPRECATION")
                startActivityAndCollapse(launchIntent)
            }
            updateTileState(true)
        }
    }

    private fun updateTileState(isActive: Boolean) {
        val tile = qsTile ?: return
        tile.state = if (isActive) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.subtitle = if (isActive) "录制中" else "已停止"
        }
        tile.updateTile()
    }

    @Suppress("DEPRECATION")
    private fun isServiceRunning(cls: Class<*>): Boolean {
        val manager = getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        for (service in manager.getRunningServices(Int.MAX_VALUE)) {
            if (cls.name == service.service.className) {
                return true
            }
        }
        return false
    }
}

@RequiresApi(Build.VERSION_CODES.N)
class QianTileService : BaseCamTileService("前置", QianService::class.java, QianActivity::class.java)

@RequiresApi(Build.VERSION_CODES.N)
class HouTileService : BaseCamTileService("后置", HouService::class.java, HouActivity::class.java)

@RequiresApi(Build.VERSION_CODES.N)
class GuangTileService : BaseCamTileService("广角", GuangService::class.java, GuangActivity::class.java)
