package com.ace6jly.app

import android.Manifest
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                Surface(modifier = Modifier.fillMaxSize()) {
                    DashCamScreen()
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DashCamScreen() {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("ace6jly_prefs", Context.MODE_MULTI_PROCESS) }
    val cameras = remember { CameraHelper.detectCameras(context) }

    var selectedCamType by remember { mutableStateOf(prefs.getString("cam_type", "hou") ?: "hou") }
    var resolution by remember { mutableStateOf(prefs.getString("resolution", "1080P") ?: "1080P") }
    var fps by remember { mutableIntStateOf(prefs.getInt("fps", 30)) }
    var prefix by remember { mutableStateOf(prefs.getString("prefix", "ACE_") ?: "ACE_") }
    val defaultDir = remember {
    java.io.File(android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_MOVIES), "AIHaoYong").absolutePath
}
var savePath by remember { mutableStateOf(prefs.getString("save_path", defaultDir) ?: defaultDir) }
var suffix by remember { mutableStateOf(prefs.getString("suffix", ".MP4") ?: ".MP4") }

    var segmentMin by remember { mutableIntStateOf(prefs.getInt("segment_min", 3)) }
    var maxGb by remember { mutableIntStateOf(prefs.getInt("max_gb", 10)) }
    var recordAudio by remember { mutableStateOf(prefs.getBoolean("audio", true)) }
    var isRunning by remember { mutableStateOf(false) }

    val permLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        if (result.values.all { it }) {
            Toast.makeText(context, "基础权限已授予", Toast.LENGTH_SHORT).show()
        }
    }

        LaunchedEffect(Unit) {
        CameraHelper.applyRootKeepAlive(context.packageName)
        val perms = mutableListOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            perms.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        permLauncher.launch(perms.toTypedArray())
    }

    fun saveSettings() {
        val targetCam = cameras.find { it.type == selectedCamType } ?: cameras.first()
        prefs.edit()
            .putString("cam_type", selectedCamType)
            .putString("camera_id", targetCam.id)
            .putString("resolution", resolution)
            .putInt("fps", fps)
            .putString("prefix", prefix)
            .putString("suffix", suffix)
            .putString("save_path", savePath.trim().ifEmpty { defaultDir })
            .putInt("segment_min", segmentMin)
            .putInt("max_gb", maxGb)
            .putBoolean("audio", recordAudio)
            .commit()
    }

    fun stopAllServices() {
        listOf(QianService::class.java, HouService::class.java, GuangService::class.java).forEach { cls ->
            context.stopService(Intent(context, cls))
        }
    }

    fun startSelectedService() {
        if (!Settings.canDrawOverlays(context)) {
            Toast.makeText(context, "请先授予悬浮窗权限以保障切导航不断录", Toast.LENGTH_LONG).show()
            val intent = Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:${context.packageName}")
            )
            context.startActivity(intent)
            return
        }

        saveSettings()
        stopAllServices()

        val targetService = when (selectedCamType) {
            "qian" -> QianService::class.java
            "guang" -> GuangService::class.java
            else -> HouService::class.java
        }

        val intent = Intent(context, targetService)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.startForegroundService(intent)
        } else {
            context.startService(intent)
        }
        isRunning = true
        Toast.makeText(context, "已启动后台录制 [进程: :$selectedCamType]", Toast.LENGTH_SHORT).show()
    }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text("AI好用 · 后台记录仪", fontSize = 22.sp, fontWeight = FontWeight.Bold)
        Text(
            "视频保存目录: /Movies/AIHaoYong/  |  切导航后台持续录制",
            fontSize = 12.sp,
            color = MaterialTheme.colorScheme.secondary
        )

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("1. 镜头选择（自动匹配独立进程名）", fontWeight = FontWeight.SemiBold)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(
                        Triple("qian", "前置 (:qian)", true),
                        Triple("hou", "后置 (:hou)", true),
                        Triple("guang", "广角 (:guang)", true)
                    ).forEach { (type, label, _) ->
                        FilterChip(
                            selected = selectedCamType == type,
                            onClick = { selectedCamType = type },
                            label = { Text(label) }
                        )
                    }
                }
            }
        }

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("2. 分辨率与帧率", fontWeight = FontWeight.SemiBold)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("1080P", "4K").forEach { res ->
                        FilterChip(
                            selected = resolution == res,
                            onClick = { resolution = res },
                            label = { Text(res) }
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(30, 60, 120).forEach { f ->
                        FilterChip(
                            selected = fps == f,
                            onClick = { fps = f },
                            label = { Text("${f} FPS") }
                        )
                    }
                }
            }
        }
Card(modifier = Modifier.fillMaxWidth()) {
    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
              Text("3. 自定义保存路径与后缀", fontWeight = FontWeight.SemiBold)
        OutlinedTextField(
            value = savePath,
            onValueChange = {
                savePath = it
                prefs.edit().putString("save_path", it.trim()).commit()
                ConfigStore.save(context, "save_path", it.trim())
            },
            label = { Text("保存文件夹路径（不存在自动创建）") },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = prefix,
                onValueChange = {
                    prefix = it
                    prefs.edit().putString("prefix", it).commit()
                    ConfigStore.save(context, "prefix", it)
                },
                label = { Text("前缀") },
                modifier = Modifier.weight(1f),
                singleLine = true
            )
            OutlinedTextField(
                value = suffix,
                onValueChange = {
                    suffix = it
                    prefs.edit().putString("suffix", it).commit()
                    ConfigStore.save(context, "suffix", it)
                },
                label = { Text("文件后缀 (如 .MP4)") },
                modifier = Modifier.weight(1f),
                singleLine = true
            )
        }

        val previewExt = if (suffix.trim().startsWith(".")) suffix.trim() else ".${suffix.trim().ifEmpty { "MP4" }}"
        Text(
            "预览: ${savePath.trim()}/${prefix}20261224_120000${previewExt}",
            fontSize = 11.sp,
            color = MaterialTheme.colorScheme.primary
        )
    }
}


        Card(modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("4. 循环录制与录音", fontWeight = FontWeight.SemiBold)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(1, 3, 5, 10).forEach { min ->
                        FilterChip(
                            selected = segmentMin == min,
                            onClick = { segmentMin = min },
                            label = { Text("每${min}分钟切片") }
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(10, 20, 50).forEach { gb ->
                        FilterChip(
                            selected = maxGb == gb,
                            onClick = { maxGb = gb },
                            label = { Text("上限${gb}GB") }
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("同步录制车内声音（麦克风）")
                    Switch(checked = recordAudio, onCheckedChange = { recordAudio = it })
                }
            }
        }

        Spacer(Modifier.height(4.dp))

        if (!isRunning) {
            Button(
                onClick = { startSelectedService() },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp)
            ) {
                Text("开始后台录制（可直接切去导航）", fontSize = 16.sp, fontWeight = FontWeight.Bold)
            }
        } else {
            Button(
                onClick = {
                    stopAllServices()
                    isRunning = false
                    Toast.makeText(context, "已停止录制并保存视频", Toast.LENGTH_SHORT).show()
                },
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp)
            ) 
                        {
                Text("停止后台录制", fontSize = 16.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

object ConfigStore {
    fun save(context: Context, key: String, value: String) {
        try {
            val file = java.io.File(context.filesDir, "cfg_$key.txt")
            file.writeText(value)
        } catch (_: Exception) {}
    }

    fun read(context: Context, key: String, defaultVal: String): String {
        return try {
            val file = java.io.File(context.filesDir, "cfg_$key.txt")
            if (file.exists()) file.readText() else defaultVal
        } catch (_: Exception) {
            defaultVal
        }
    }
}
