package com.ace6jly.app

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import androidx.annotation.RequiresApi

@RequiresApi(Build.VERSION_CODES.N)
abstract class BaseCamTileService(
    private val targetType: String,
    private val serviceClass: Class<*>
) : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        updateTileState(isServiceRunning(serviceClass))
    }

    override fun onClick() {
        super.onClick()
        val isRunning = isServiceRunning(serviceClass)
        val serviceIntent = Intent(this, serviceClass)

        if (isRunning) {
            stopService(serviceIntent)
            updateTileState(false)
        } else {
            listOf(QianService::class.java, HouService::class.java, GuangService::class.java).forEach { cls ->
                if (cls != serviceClass) stopService(Intent(this, cls))
            }

            val cameras = CameraHelper.detectCameras(this)
            val targetCam = cameras.find { it.type == targetType } ?: cameras.first()
            getSharedPreferences("ace6jly_prefs", Context.MODE_MULTI_PROCESS).edit()
                .putString("cam_type", targetType)
                .putString("camera_id", targetCam.id)
                .commit()

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                startForegroundService(serviceIntent)
            } else {
                startService(serviceIntent)
            }
            updateTileState(true)
        }
    }

    private fun updateTileState(isActive: Boolean) {
        val tile = qsTile ?: return
        tile.state = if (isActive) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.subtitle = if (isActive) "录制中" else "点击开始"
        }
        tile.updateTile()
    }

    @Suppress("DEPRECATION")
    private fun isServiceRunning(targetClass: Class<*>): Boolean {
        val manager = getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        for (service in manager.getRunningServices(Int.MAX_VALUE)) {
            if (targetClass.name == service.service.className) {
                return true
            }
        }
        return false
    }
}

@RequiresApi(Build.VERSION_CODES.N)
class QianTileService : BaseCamTileService("qian", QianService::class.java)

@RequiresApi(Build.VERSION_CODES.N)
class HouTileService : BaseCamTileService("hou", HouService::class.java)

@RequiresApi(Build.VERSION_CODES.N)
class GuangTileService : BaseCamTileService("guang", GuangService::class.java)
