package com.ace6jly.app

import android.app.ActivityManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.widget.Toast

abstract class BaseRecordTileService(
    private val targetType: String,
    private val labelName: String
) : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        refreshState()
    }

    override fun onClick() {
        super.onClick()
        val running = isProcessRunning()

        // 先停止所有正在运行的录制进程，确保文件安全封包保存
        listOf(QianService::class.java, HouService::class.java, GuangService::class.java).forEach { cls ->
            stopService(Intent(this, cls))
        }

        if (running) {
            Toast.makeText(this, "已停止 $labelName 并保存", Toast.LENGTH_SHORT).show()
            updateTileUI(false)
        } else {
            val prefs = getSharedPreferences("ace6jly_prefs", Context.MODE_MULTI_PROCESS)
            val cameras = CameraHelper.detectCameras(this)
            val targetCam = cameras.find { it.type == targetType } ?: cameras.first()

            prefs.edit()
                .putString("cam_type", targetType)
                .putString("camera_id", targetCam.id)
                .commit()

            val targetService = when (targetType) {
                "qian" -> QianService::class.java
                "guang" -> GuangService::class.java
                else -> HouService::class.java
            }

            val intent = Intent(this, targetService)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                startForegroundService(intent)
            } else {
                startService(intent)
            }
            Toast.makeText(this, "已开启 $labelName", Toast.LENGTH_SHORT).show()
            updateTileUI(true)
        }

        // 同步刷新另外两个磁贴的亮灭状态
        syncAllTiles(this)
    }

    private fun isProcessRunning(): Boolean {
        val am = getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val targetProcess = "${packageName}:$targetType"
        @Suppress("DEPRECATION")
        return am.runningAppProcesses?.any { it.processName == targetProcess } == true
    }

    private fun refreshState() {
        updateTileUI(isProcessRunning())
    }

    private fun updateTileUI(active: Boolean) {
        val tile = qsTile ?: return
        tile.state = if (active) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.subtitle = if (active) "录制中" else "点击开启"
        }
        tile.updateTile()
    }

    companion object {
        fun syncAllTiles(context: Context) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                listOf(
                    QianTileService::class.java,
                    HouTileService::class.java,
                    GuangTileService::class.java
                ).forEach { cls ->
                    try {
                        requestListeningState(context, ComponentName(context, cls))
                    } catch (_: Exception) {
                    }
                }
            }
        }
    }
}

class QianTileService : BaseRecordTileService("qian", "前置录制")
class HouTileService : BaseRecordTileService("hou", "后置录制")
class GuangTileService : BaseRecordTileService("guang", "广角录制")
