package com.ace6jly.app

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.widget.Toast

abstract class BaseShortcutActivity(
    private val targetType: String
) : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val prefs = getSharedPreferences("ace6jly_prefs", Context.MODE_MULTI_PROCESS)

        listOf(QianService::class.java, HouService::class.java, GuangService::class.java).forEach { cls ->
            stopService(Intent(this, cls))
        }

        if (targetType == "stop") {
            Toast.makeText(this, "已停止录制并保存文件", Toast.LENGTH_SHORT).show()
            finish()
            return
        }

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

        Toast.makeText(this, "已切换后台进程: :$targetType", Toast.LENGTH_SHORT).show()
        finish()
    }
}

class QianActivity : BaseShortcutActivity("qian")
class HouActivity : BaseShortcutActivity("hou")
class GuangActivity : BaseShortcutActivity("guang")
class StopActivity : BaseShortcutActivity("stop")
