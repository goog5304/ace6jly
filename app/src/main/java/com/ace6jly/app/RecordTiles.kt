package com.ace6jly.app

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.widget.Toast
import androidx.annotation.RequiresApi

@RequiresApi(Build.VERSION_CODES.N)
abstract class BaseCamTileService(
    private val camType: String,
    private val camLabel: String,
    private val serviceClass: Class<*>
) : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        updateTileState(isServiceRunning(serviceClass))
    }

    override fun onClick() {
        super.onClick()
        val isRunning = isServiceRunning(serviceClass)
        val targetIntent = Intent(this, serviceClass)

        if (isRunning) {
            stopService(targetIntent)
            updateTileState(false)
            Toast.makeText(this, "已停止${camLabel}并保存文件", Toast.LENGTH_SHORT).show()
        } else {
            val prefs = getSharedPreferences("ace6jly_prefs", Context.MODE_PRIVATE)
            val cameras = CameraHelper.detectCameras(this)
            val targetCam = cameras.find { it.type == camType } ?: cameras.first()

            prefs.edit()
                .putString("cam_type", camType)
                .putString("camera_id", targetCam.id)
                .commit()

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                startForegroundService(targetIntent)
            } else {
                startService(targetIntent)
            }
            updateTileState(true)
            Toast.makeText(this, "已开启${camLabel}后台录制", Toast.LENGTH_SHORT).show()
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
class QianTileService : BaseCamTileService("qian", "前置", QianService::class.java)

@RequiresApi(Build.VERSION_CODES.N)
class HouTileService : BaseCamTileService("hou", "后置", HouService::class.java)

@RequiresApi(Build.VERSION_CODES.N)
class GuangTileService : BaseCamTileService("guang", "广角", GuangService::class.java)
