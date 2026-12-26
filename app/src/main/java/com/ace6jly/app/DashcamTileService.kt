package com.ace6jly.app

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import androidx.annotation.RequiresApi

@RequiresApi(Build.VERSION_CODES.N)
class DashcamTileService : TileService() {

    // 每次下拉展开快捷设置面板、磁贴变为可见时触发
    override fun onStartListening() {
        super.onStartListening()
        updateTileState(isServiceRunning(HouService::class.java))
    }

    // 点击磁贴时触发
    override fun onClick() {
        super.onClick()
        val serviceIntent = Intent(this, HouService::class.java)
        val isRunning = isServiceRunning(HouService::class.java)

        if (isRunning) {
            // 正在运行 -> 停止服务
            stopService(serviceIntent)
            updateTileState(false)
        } else {
            // 未运行 -> 启动服务
            // 注意：Android 8.0+ 若 HouService 为前台服务，建议使用 startForegroundService
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                startForegroundService(serviceIntent)
            } else {
                startService(serviceIntent)
            }
            updateTileState(true)
        }
    }

    /**
     * 更新快捷磁贴的激活状态与副标题
     */
    private fun updateTileState(isActive: Boolean) {
        val tile = qsTile ?: return
        tile.state = if (isActive) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        
        // Android 10 (API 29) 及以上支持副标题显示运行状态
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.subtitle = if (isActive) "录制中" else "已停止"
        }
        
        // 刷新磁贴 UI
        tile.updateTile()
    }

    /**
     * 检查目标服务当前是否处于运行状态
     */
    @Suppress("DEPRECATION")
    private fun isServiceRunning(serviceClass: Class<*>): Boolean {
        val manager = getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        for (service in manager.getRunningServices(Int.MAX_VALUE)) {
            if (serviceClass.name == service.service.className) {
                return true
            }
        }
        return false
    }
}
