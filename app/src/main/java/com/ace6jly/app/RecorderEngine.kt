    private fun getPrefs() = getSharedPreferences("ace6jly_prefs", MODE_MULTI_PROCESS)

    private fun createOutputFile(): File {
        val prefs = getPrefs()
        val prefix = prefs.getString("prefix", "REC_") ?: "REC_"
        val suffix = prefs.getString("suffix", "") ?: ""
        val maxGb = prefs.getInt("max_gb", 10)

        val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES), "AIHaoYong")
        if (!dir.exists()) dir.mkdirs()

        cleanOldFilesIfNeeded(dir, maxGb * 1024L * 1024L * 1024L)

        val timeStamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault()).format(Date())
        val safePrefix = prefix.replace(Regex("[\\\\/:*?\"<>|]"), "_")
        val safeSuffix = suffix.replace(Regex("[\\\\/:*?\"<>|]"), "_")
        return File(dir, "${safePrefix}${timeStamp}${safeSuffix}.mp4")
    }

    private fun cleanOldFilesIfNeeded(dir: File, maxBytes: Long) {
        val files = dir.listFiles()?.filter { it.isFile && it.name.endsWith(".mp4") }
            ?.sortedBy { it.lastModified() }?.toMutableList() ?: return
        var totalSize = files.sumOf { it.length() }
        while (totalSize > maxBytes && files.size > 1) {
            val oldest = files.removeAt(0)
            totalSize -= oldest.length()
            oldest.delete()
        }
    }

    private fun setupMediaRecorder(): MediaRecorder {
        val prefs = getPrefs()
        val is4K = prefs.getString("resolution", "1080P") == "4K"
        val fps = prefs.getInt("fps", 30)
        val recordAudio = prefs.getBoolean("audio", true)

        val width = if (is4K) 3840 else 1920
        val height = if (is4K) 2160 else 1080
        val bitRate = when {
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
        recorder.setOutputFile(createOutputFile().absolutePath)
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
                }
            }, backgroundHandler)
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    private fun startCaptureSession(segmentMinutes: Int) {
        val camera = cameraDevice ?: return
        val recorder = mediaRecorder ?: return
        val surface: Surface = recorder.surface
        val fps = getPrefs().getInt("fps", 30)

        try {
            val requestBuilder = camera.createCaptureRequest(CameraDevice.TEMPLATE_RECORD).apply {
                addTarget(surface)
                set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_VIDEO)
                set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON)
                set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, android.util.Range(fps, fps))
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
                        e.printStackTrace()
                    }
                }

                override fun onConfigureFailed(session: CameraCaptureSession) {}
            }, backgroundHandler)
        } catch (e: Exception) {
            e.printStackTrace()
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
        } catch (_: Exception) {
        }

        val segmentMinutes = getPrefs().getInt("segment_min", 3)
        try {
            mediaRecorder = setupMediaRecorder()
            startCaptureSession(segmentMinutes)
        } catch (e: Exception) {
            e.printStackTrace()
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
