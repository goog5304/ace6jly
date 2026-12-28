package com.ace6jly.app

import android.app.*
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.PixelFormat
import android.hardware.camera2.*
import android.media.MediaRecorder
import android.os.*
import android.provider.Settings
import android.view.Gravity
import android.view.Surface
import android.view.View
import android.view.WindowManager
import androidx.core.app.NotificationCompat
import java.io.File
import java.text.SimpleDateFormat
import java.util.*

class QianService : BaseRecorderService()
class HouService : BaseRecorderService()
class GuangService : BaseRecorderService()

data class CameraOption(
    val id: String,
    val label: String,
    val type: String
)

object CameraHelper {
    fun detectCameras(context: Context): List<CameraOption> {
        val manager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
        val list = mutableListOf<CameraOption>()
        var foundBackMain = false
        var foundFront = false
        var foundWide = false

        try {
            for (id in manager.cameraIdList) {
                val chars = manager.getCameraCharacteristics(id)
                val facing = chars.get(CameraCharacteristics.LENS_FACING)
                val focalLengths = chars.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)
                val minFocal = focalLengths?.minOrNull() ?: 4.0f

                if (facing == CameraCharacteristics.LENS_FACING_FRONT && !foundFront) {
                    list.add(CameraOption(id, "前置镜头 (进程: qian)", "qian"))
                    foundFront = true
                } else if (facing == CameraCharacteristics.LENS_FACING_BACK) {
                    if (!foundBackMain) {
                        list.add(CameraOption(id, "后置主摄 (进程: hou)", "hou"))
                        foundBackMain = true
                    } else if (!foundWide && minFocal < 3.5f) {
                        list.add(CameraOption(id, "后置超广角 [ID:$id] (进程: guang)", "guang"))
                        foundWide = true
                    }
                }
            }
            if (!foundWide) {
                val fallbackId = if (manager.cameraIdList.contains("2")) "2" else "0"
                list.add(CameraOption(fallbackId, "后置广角模式 (进程: guang)", "guang"))
            }
        } catch (e: Exception) {
            list.add(CameraOption("0", "后置主摄 (进程: hou)", "hou"))
            list.add(CameraOption("1", "前置镜头 (进程: qian)", "qian"))
            list.add(CameraOption("2", "后置广角 (进程: guang)", "guang"))
        }
        return list
    }

        fun applyRootKeepAlive(packageName: String) {
        Thread {
            try {
                val cmds = arrayOf(
                    "su", "-c",
                    "pm grant $packageName android.permission.CAMERA; " +
                    "pm grant $packageName android.permission.RECORD_AUDIO; " +
                    "pm grant $packageName android.permission.POST_NOTIFICATIONS; " +
                    "cmd appops set $packageName CAMERA allow; " +
                    "cmd appops set $packageName RECORD_AUDIO allow; " +
                    "cmd appops set $packageName SYSTEM_ALERT_WINDOW allow; " +
                    "cmd appops set $packageName START_FOREGROUND allow; " +
                    "cmd appops set $packageName RUN_IN_BACKGROUND allow; " +
                    "cmd appops set $packageName RUN_ANY_IN_BACKGROUND allow; " +
                    "cmd appops set $packageName MANAGE_EXTERNAL_STORAGE allow; " +
                    "dumpsys deviceidle whitelist +$packageName; " +
                    "renice -n -10 -p \$(pgrep -f $packageName)"
                )
                Runtime.getRuntime().exec(cmds).waitFor()
            } catch (_: Exception) {
            }
        }.start()
    }
}
abstract class BaseRecorderService : Service() {

    private var cameraDevice: CameraDevice? = null
    private var captureSession: CameraCaptureSession? = null
    private var mediaRecorder: MediaRecorder? = null
    private var backgroundThread: HandlerThread? = null
    private var backgroundHandler: Handler? = null
    private var dummyOverlayView: View? = null
    private var isRecording = false

    private val segmentRunnable = object : Runnable {
        override fun run() {
            if (isRecording) {
                restartSegment()
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == "STOP_RECORD") {
            stopEverything()
            stopSelf()
            return START_NOT_STICKY
        }

        try {
            startForegroundNotification()
            attachInvisibleOverlay()
            if (!isRecording) {
                startBackgroundThread()
                startRecordingFlow()
            }
        } catch (e: Exception) {
            showToast("启动服务异常: ${e.message}")
            stopSelf()
        }
        return START_STICKY
    }

    private fun startForegroundNotification() {
        val hasCamera = androidx.core.content.ContextCompat.checkSelfPermission(
            this, android.Manifest.permission.CAMERA
        ) == android.content.pm.PackageManager.PERMISSION_GRANTED
        val hasAudio = androidx.core.content.ContextCompat.checkSelfPermission(
            this, android.Manifest.permission.RECORD_AUDIO
        ) == android.content.pm.PackageManager.PERMISSION_GRANTED

        if (!hasCamera) {
            Handler(Looper.getMainLooper()).post {
                android.widget.Toast.makeText(this, "请先打开主界面授予相机权限", android.widget.Toast.LENGTH_SHORT).show()
            }
            stopSelf()
            return
        }


        val channelId = "ai_haoyong_rec_channel"
        val manager = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                channelId,
                "后台运行服务",
                NotificationManager.IMPORTANCE_LOW
            )
            manager.createNotificationChannel(channel)
        }
        val procName = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) Application.getProcessName() else "后台服务"
        val notification = NotificationCompat.Builder(this, channelId)
            .setContentTitle("AI好用 正在运行")
            .setContentText("当前进程: $procName | 导航时可持续后台工作")
            .setSmallIcon(android.R.drawable.ic_menu_camera)
            .setOngoing(true)
            .build()

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                var serviceType = ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA
                if (hasAudio) {
                    serviceType = serviceType or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
                }
                startForeground(1001, notification, serviceType)
            } else {
                startForeground(1001, notification)
            }
        } catch (_: Exception) {
            stopSelf()
        }
    }

    private fun attachInvisibleOverlay() {
        if (dummyOverlayView != null || !Settings.canDrawOverlays(this)) return
        try {
            val wm = getSystemService(WINDOW_SERVICE) as WindowManager
            val view = View(this)
            val params = WindowManager.LayoutParams(
                1, 1,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                        WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                        WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP or Gravity.START
            }
            wm.addView(view, params)
            dummyOverlayView = view
        } catch (_: Exception) {
        }
    }

    private fun removeInvisibleOverlay() {
        dummyOverlayView?.let {
            try {
                (getSystemService(WINDOW_SERVICE) as WindowManager).removeView(it)
            } catch (_: Exception) {
            }
            dummyOverlayView = null
        }
    }

    private fun startBackgroundThread() {
        backgroundThread = HandlerThread("CamBgThread").also { it.start() }
        backgroundHandler = Handler(backgroundThread!!.looper)
    }

    private fun stopBackgroundThread() {
        backgroundThread?.quitSafely()
        try {
            backgroundThread?.join()
            backgroundThread = null
            backgroundHandler = null
        } catch (_: Exception) {
        }
    }
   private fun getPrefs() = getSharedPreferences("ace6jly_prefs", Context.MODE_PRIVATE)

    private fun getNormalizedExt(raw: String?): String {
        val cleaned = (raw ?: ".MP4").trim().replace(Regex("[\\\\/:*?\"<>|]"), "")
        return when {
            cleaned.isEmpty() -> ".MP4"
            cleaned.startsWith(".") -> cleaned
            else -> ".$cleaned"
        }
    }
    private fun createOutputFile(): File {
        val prefs = getPrefs()
        val prefix = ConfigStore.read(this, "prefix", prefs.getString("prefix", "REC_") ?: "REC_")
        val ext = getNormalizedExt(ConfigStore.read(this, "suffix", prefs.getString("suffix", ".MP4") ?: ".MP4"))
        val maxGb = prefs.getInt("max_gb", 10)

        val defaultDir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES), "AIHaoYong")
        val customPath: String = ConfigStore.read(this, "save_path", prefs.getString("save_path", defaultDir.absolutePath) ?: defaultDir.absolutePath).trim()
        var dir: File = if (customPath.isNotEmpty()) File(customPath) else defaultDir

        if (!dir.exists() && !dir.mkdirs()) {
            dir = defaultDir
            if (!dir.exists()) dir.mkdirs()
        }

        cleanOldFilesIfNeeded(dir, ext, maxGb * 1024L * 1024L * 1024L)

        val timeStamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault()).format(Date())
        val safePrefix = prefix.replace(Regex("[\\\\/:*?\"<>|]"), "_")
        currentTargetExt = ext
        val file = File(dir, "${safePrefix}${timeStamp}.mp4")
        currentRecordingFile = file
        return file
    }

    private var currentTargetExt = ".MP4"
    private var currentRecordingFile: File? = null

       private fun finalizeFileExtension() {
        val file = currentRecordingFile ?: return
        currentRecordingFile = null
        if (file.exists() && !currentTargetExt.equals(".mp4", ignoreCase = true)) {
            val newName = file.name.removeSuffix(".mp4") + currentTargetExt
            val targetFile = File(file.parentFile, newName)
            try {
                Runtime.getRuntime().exec(
                    arrayOf("su", "-c", "mv \"${file.absolutePath}\" \"${targetFile.absolutePath}\"")
                ).waitFor()
            } catch (_: Exception) {
                file.renameTo(targetFile)
            }
        }
    }



    private fun cleanOldFilesIfNeeded(dir: File, ext: String, maxBytes: Long) {
        val files = dir.listFiles()?.filter { it.isFile && it.name.endsWith(ext, ignoreCase = true) }
            ?.sortedBy { it.lastModified() }?.toMutableList() ?: return
        var totalSize = files.sumOf { it.length() }
        while (totalSize > maxBytes && files.size > 1) {
            val oldest = files.removeAt(0)
            totalSize -= oldest.length()
            oldest.delete()
        }
    }
        private fun getSupportedVideoSize(cameraId: String, prefer4K: Boolean): Pair<Int, Int> {
        return try {
            val manager = getSystemService(CAMERA_SERVICE) as CameraManager
            val chars = manager.getCameraCharacteristics(cameraId)
            val map = chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
            val sizes = map?.getOutputSizes(MediaRecorder::class.java)?.toList().orEmpty()
            val targetW = if (prefer4K) 3840 else 1920
            val targetH = if (prefer4K) 2160 else 1080

            val exact = sizes.find { it.width == targetW && it.height == targetH }
            if (exact != null) return Pair(exact.width, exact.height)

            val fallback1080 = sizes.find { it.width == 1920 && it.height == 1080 }
            if (fallback1080 != null) return Pair(fallback1080.width, fallback1080.height)

            val best16x9 = sizes.filter { it.width <= 1920 && it.width * 9 == it.height * 16 }
                .maxByOrNull { it.width * it.height }
            if (best16x9 != null) Pair(best16x9.width, best16x9.height) else Pair(1280, 720)
        } catch (_: Exception) {
            Pair(1920, 1080)
        }
    }

       private fun setupMediaRecorder(): MediaRecorder {
        val prefs = getPrefs()
        val isGuang = this is GuangService || prefs.getString("cam_type", "hou") == "guang"
        val is4K = if (isGuang) false else (prefs.getString("resolution", "1080P") == "4K")
        val fps = if (isGuang) 30 else prefs.getInt("fps", 60)
        val hasAudioPerm = androidx.core.content.ContextCompat.checkSelfPermission(
            this, android.Manifest.permission.RECORD_AUDIO
        ) == android.content.pm.PackageManager.PERMISSION_GRANTED
        val recordAudio = prefs.getBoolean("audio", true) && hasAudioPerm

        val cameraId = prefs.getString("camera_id", "0") ?: "0"
        val (width, height) = getSupportedVideoSize(cameraId, is4K)
        val bitRate = when {
            isGuang -> 8_000_000
            is4K && fps >= 60 -> 60_000_000
            is4K -> 35_000_000
            fps >= 120 -> 30_000_000
            fps >= 60 -> 20_000_000
            else -> 12_000_000
        }

        val recorder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            MediaRecorder(this)
        } else {
            @Suppress("DEPRECATION")
            MediaRecorder()
        }

        if (recordAudio) {
            recorder.setAudioSource(MediaRecorder.AudioSource.MIC)
        }
        recorder.setVideoSource(MediaRecorder.VideoSource.SURFACE)
        recorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)

        val outFile = createOutputFile()
        recorder.setOutputFile(outFile.absolutePath)

        recorder.setVideoEncodingBitRate(bitRate)
        recorder.setVideoFrameRate(fps)
        recorder.setVideoSize(width, height)
        recorder.setVideoEncoder(MediaRecorder.VideoEncoder.H264)
        if (recordAudio) {
            recorder.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            recorder.setAudioSamplingRate(48000)
            recorder.setAudioEncodingBitRate(128000)
        }
        recorder.prepare()
        return recorder
    }

    @Suppress("MissingPermission")
    private fun startRecordingFlow() {
        val prefs = getPrefs()
        val cameraId = prefs.getString("camera_id", "0") ?: "0"
        val segmentMinutes = prefs.getInt("segment_min", 3)
        val manager = getSystemService(CAMERA_SERVICE) as CameraManager

        try {
            mediaRecorder = setupMediaRecorder()
            manager.openCamera(cameraId, object : CameraDevice.StateCallback() {
                override fun onOpened(camera: CameraDevice) {
                    cameraDevice = camera
                    startCaptureSession(segmentMinutes)
                }

                override fun onDisconnected(camera: CameraDevice) {
                    camera.close()
                    cameraDevice = null
                }

                override fun onError(camera: CameraDevice, error: Int) {
                    camera.close()
                    cameraDevice = null
                    showToast("相机硬件打开失败 (错误码: $error)")
                }
            }, backgroundHandler)
        } catch (e: Exception) {
            showToast("录制初始化失败: ${e.message}")
            stopSelf()
        }
    }
    private fun getBestFpsRange(camera: CameraDevice, targetFps: Int): android.util.Range<Int>? {
        return try {
            val manager = getSystemService(CAMERA_SERVICE) as CameraManager
            val chars = manager.getCameraCharacteristics(camera.id)
            val ranges = chars.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES)?.toList().orEmpty()
            ranges.filter { it.upper == targetFps }.maxByOrNull { it.lower }
                ?: ranges.filter { it.upper <= targetFps }.maxByOrNull { it.upper * 100 + it.lower }
                ?: ranges.maxByOrNull { it.upper }
        } catch (_: Exception) {
            null
        }
    }

    private fun startCaptureSession(segmentMinutes: Int) {
        val camera = cameraDevice ?: return
        val recorder = mediaRecorder ?: return
        val surface: Surface = recorder.surface
        val isGuang = this is GuangService || getPrefs().getString("cam_type", "hou") == "guang"
        val targetFps = if (isGuang) 30 else getPrefs().getInt("fps", 60)

        try {
            val requestBuilder = camera.createCaptureRequest(CameraDevice.TEMPLATE_RECORD).apply {
                addTarget(surface)
                set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_VIDEO)
                set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON)
                getBestFpsRange(camera, targetFps)?.let { fpsRange ->
                    set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, fpsRange)
                }
            }

            camera.createCaptureSession(listOf(surface), object : CameraCaptureSession.StateCallback() {
                override fun onConfigured(session: CameraCaptureSession) {
                    captureSession = session
                    try {
                        session.setRepeatingRequest(requestBuilder.build(), null, backgroundHandler)
                        recorder.start()
                        isRecording = true
                        backgroundHandler?.removeCallbacks(segmentRunnable)
                        backgroundHandler?.postDelayed(segmentRunnable, segmentMinutes * 60 * 1000L)
                    } catch (e: Exception) {
                        showToast("启动录制流失败: ${e.message}")
                    }
                }

                override fun onConfigureFailed(session: CameraCaptureSession) {
                    showToast("相机参数配置失败，请尝试切换为1080P")
                }
            }, backgroundHandler)
        } catch (e: Exception) {
            showToast("创建会话异常: ${e.message}")
        }
    }


    private fun showToast(msg: String) {
        Handler(Looper.getMainLooper()).post {
            android.widget.Toast.makeText(applicationContext, msg, android.widget.Toast.LENGTH_LONG).show()
        }
    }

    private fun restartSegment() {
        try {
            captureSession?.stopRepeating()
            captureSession?.close()
            captureSession = null
            mediaRecorder?.stop()
            mediaRecorder?.reset()
            mediaRecorder?.release()
            mediaRecorder = null
            finalizeFileExtension()
        } catch (_: Exception) {
        }

        val segmentMinutes = getPrefs().getInt("segment_min", 3)
        try {
            mediaRecorder = setupMediaRecorder()
            startCaptureSession(segmentMinutes)
        } catch (e: Exception) {
            showToast("切片切换失败: ${e.message}")
        }
    }

    private fun stopEverything() {
        isRecording = false
        backgroundHandler?.removeCallbacks(segmentRunnable)
        try {
            captureSession?.stopRepeating()
            captureSession?.close()
        } catch (_: Exception) {}
        captureSession = null

        try {
            mediaRecorder?.stop()
            mediaRecorder?.reset()
            mediaRecorder?.release()
        } catch (_: Exception) {}
        mediaRecorder = null
        finalizeFileExtension()

        try {
            cameraDevice?.close()
        } catch (_: Exception) {}
        cameraDevice = null

        removeInvisibleOverlay()
        stopBackgroundThread()
    }

    override fun onDestroy() {
        stopEverything()
        super.onDestroy()
    }
}
