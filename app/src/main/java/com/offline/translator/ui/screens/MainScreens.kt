package com.offline.translator.ui.screens

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.navigation.NavController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.offline.translator.ScreenCapturePermissionActivity
import com.offline.translator.data.local.AppDatabase
import com.offline.translator.data.prefs.AppPreferencesRepository
import com.offline.translator.data.prefs.TranslatorSettings
import com.offline.translator.domain.model.*
import com.offline.translator.engine.translate.OfflineTranslationEngine
import com.offline.translator.service.TranslationForegroundService
import kotlinx.coroutines.launch

@Composable
fun OfflineTranslatorApp() {
    val navController = rememberNavController()
    val context = LocalContext.current
    val prefsRepo = remember { AppPreferencesRepository(context) }
    val translationEngine = remember { OfflineTranslationEngine(context) }
    val db = remember { AppDatabase.getInstance(context) }
    val settings by prefsRepo.settingsFlow.collectAsState(initial = TranslatorSettings())

    NavHost(navController = navController, startDestination = "home") {
        composable("home") {
            HomeDashboardScreen(navController, settings, translationEngine)
        }
        composable("languages") {
            LanguageSettingsScreen(navController, settings, prefsRepo)
        }
        composable("translation_settings") {
            TranslationSettingsScreen(navController, settings, prefsRepo)
        }
        composable("floating_settings") {
            FloatingButtonSettingsScreen(navController, settings, prefsRepo)
        }
        composable("model_manager") {
            OfflineModelManagerScreen(navController, translationEngine)
        }
        composable("history") {
            TranslationHistoryScreen(navController, db)
        }
        composable("permissions") {
            AppPermissionsScreen(navController)
        }
        composable("about") {
            AboutApplicationScreen(navController)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScreenScaffold(
    title: String,
    navController: NavController,
    showBack: Boolean = true,
    content: @Composable ColumnScope.() -> Unit
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(title, fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    if (showBack) {
                        IconButton(onClick = { navController.popBackStack() }) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "ย้อนกลับ")
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface
                )
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            content = content
        )
    }
}

@Composable
fun HomeDashboardScreen(
    navController: NavController,
    settings: TranslatorSettings,
    translationEngine: OfflineTranslationEngine
) {
    val context = LocalContext.current
    val serviceStatus by TranslationForegroundService.statusFlow.collectAsState()
    val hasOverlay = Settings.canDrawOverlays(context)
    val models = remember { translationEngine.getBundledModelsStatus() }
    val readyCount = models.count { it.isReadyOffline }

    ScreenScaffold(title = "แปลภาษาหน้าจอ Offline", navController = navController, showBack = false) {
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("สถานะการทำงาน: ${if (serviceStatus.isRunning) "กำลังทำงาน (ปุ่มลอยเปิดอยู่)" else "ปิดอยู่"}",
                    fontWeight = FontWeight.Bold,
                    color = if (serviceStatus.isRunning) Color(0xFF3FB950) else Color(0xFFF85149)
                )
                Text("โหมดปัจจุบัน: ${settings.translationMode.titleTh}")
                Text("ภาษาต้นทาง: ${settings.sourceLanguage.displayNameTh} → ไทย")
                Text("โมเดล Offline พร้อมใช้: $readyCount / ${models.size} คู่ภาษา (Bundled)")
                serviceStatus.lastErrorMessage?.let {
                    Text("แจ้งเตือน: $it", color = Color(0xFFD29922), style = MaterialTheme.typography.bodySmall)
                }

                Spacer(Modifier.height(4.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            if (!Settings.canDrawOverlays(context)) {
                                navController.navigate("permissions")
                            } else {
                                context.startActivity(ScreenCapturePermissionActivity.createIntent(context))
                            }
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.PlayArrow, null)
                        Spacer(Modifier.width(6.dp))
                        Text("เปิดปุ่มลอยแปลภาษา")
                    }
                    if (serviceStatus.isRunning) {
                        OutlinedButton(onClick = { TranslationForegroundService.stopService(context) }) {
                            Text("หยุด")
                        }
                    }
                }
            }
        }

        if (!hasOverlay) {
            Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF3D2B1F))) {
                Text(
                    "⚠️ ยังไม่ได้เปิดสิทธิ์แสดงทับแอปอื่น กดที่เมนู 'สิทธิ์การใช้งานแอป' เพื่อเปิดก่อนเริ่มใช้งาน",
                    modifier = Modifier.padding(12.dp),
                    color = Color(0xFFFFA657)
                )
            }
        }

        val menuItems = listOf(
            Triple("ตั้งค่าภาษา (Language Settings)", "languages", Icons.Default.Translate),
            Triple("ตั้งค่าการแปล & กล่องข้อความ", "translation_settings", Icons.Default.Tune),
            Triple("ตั้งค่าปุ่มลอย (Floating Button)", "floating_settings", Icons.Default.RadioButtonChecked),
            Triple("จัดการโมเดล Offline (Bundled)", "model_manager", Icons.Default.Storage),
            Triple("ประวัติการแปล (History)", "history", Icons.Default.History),
            Triple("สิทธิ์การใช้งานแอป (Permissions)", "permissions", Icons.Default.Security),
            Triple("เกี่ยวกับแอปพลิเคชัน (About)", "about", Icons.Default.Info)
        )

        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(menuItems) { (label, route, icon) ->
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { navController.navigate(route) },
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(12.dp))
                        Text(label, modifier = Modifier.weight(1f), fontWeight = FontWeight.Medium)
                        Icon(Icons.Default.ChevronRight, contentDescription = null)
                    }
                }
            }
        }
    }
}

@Composable
fun LanguageSettingsScreen(
    navController: NavController,
    settings: TranslatorSettings,
    prefsRepo: AppPreferencesRepository
) {
    val scope = rememberCoroutineScope()
    ScreenScaffold("ตั้งค่าภาษา (Offline)", navController) {
        Text("ภาษาต้นทาง (รองรับ OCR Bundled ทั้ง 4 ภาษา)", fontWeight = FontWeight.Bold)
        SourceLanguage.entries.forEach { lang ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { scope.launch { prefsRepo.updateSourceLanguage(lang) } }
                    .padding(vertical = 6.dp)
            ) {
                RadioButton(
                    selected = settings.sourceLanguage == lang,
                    onClick = { scope.launch { prefsRepo.updateSourceLanguage(lang) } }
                )
                Spacer(Modifier.width(8.dp))
                Column {
                    Text(lang.displayNameTh)
                    Text("OCR Script: ${lang.scriptLabel}", style = MaterialTheme.typography.bodySmall, color = Color.Gray)
                }
            }
        }
        HorizontalDivider()
        Text("ภาษาเป้าหมาย: ไทย (Thai - th) [ล็อกค่าตามสเปก]", fontWeight = FontWeight.Bold)
    }
}

@Composable
fun TranslationSettingsScreen(
    navController: NavController,
    settings: TranslatorSettings,
    prefsRepo: AppPreferencesRepository
) {
    val scope = rememberCoroutineScope()
    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { navController.popBackStack() }) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, null)
                }
                Text("ตั้งค่าโหมดและกล่องคำแปล", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            }
        }
        item { Text("เลือกโหมดการทำงาน (ค่าเริ่มต้น: Both)", fontWeight = FontWeight.Bold) }
        items(TranslationMode.entries) { mode ->
            Card(
                modifier = Modifier.fillMaxWidth().clickable {
                    scope.launch { prefsRepo.updateTranslationMode(mode) }
                },
                colors = CardDefaults.cardColors(
                    containerColor = if (settings.translationMode == mode) Color(0xFF1F3A5F) else MaterialTheme.colorScheme.surface
                )
            ) {
                Column(Modifier.padding(12.dp)) {
                    Text(mode.titleTh, fontWeight = FontWeight.Bold)
                    Text(mode.descTh, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        item {
            Text("รอบเวลา Live Translation: ${settings.liveIntervalSeconds} วินาที", fontWeight = FontWeight.Bold)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(1, 2, 3, 5).forEach { sec ->
                    FilterChip(
                        selected = settings.liveIntervalSeconds == sec,
                        onClick = { scope.launch { prefsRepo.updateLiveInterval(sec) } },
                        label = { Text("${sec} วิ") }
                    )
                }
            }
        }
        item {
            Text("รูปแบบการแสดงคำแปลบนหน้าจอ", fontWeight = FontWeight.Bold)
            OverlayDisplayStyle.entries.forEach { style ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(
                        selected = settings.overlayDisplayStyle == style,
                        onClick = { scope.launch { prefsRepo.updateOverlayStyle(style) } }
                    )
                    Text(style.labelTh)
                }
            }
        }
        item {
            Text("ขนาดตัวอักษรคำแปล: ${settings.overlayFontSizeSp.toInt()} sp")
            Slider(
                value = settings.overlayFontSizeSp,
                onValueChange = {
                    scope.launch {
                        prefsRepo.updateOverlayAppearance(it, settings.overlayBgAlpha, settings.overlayBgColorHex, settings.overlayTextColorHex)
                    }
                },
                valueRange = 11f..24f
            )
            Text("ความทึบพื้นหลังกล่องคำแปล: ${(settings.overlayBgAlpha * 100).toInt()}%")
            Slider(
                value = settings.overlayBgAlpha,
                onValueChange = {
                    scope.launch {
                        prefsRepo.updateOverlayAppearance(settings.overlayFontSizeSp, it, settings.overlayBgColorHex, settings.overlayTextColorHex)
                    }
                },
                valueRange = 0.3f..1.0f
            )
        }
    }
}

@Composable
fun FloatingButtonSettingsScreen(
    navController: NavController,
    settings: TranslatorSettings,
    prefsRepo: AppPreferencesRepository
) {
    val scope = rememberCoroutineScope()
    ScreenScaffold("ตั้งค่าปุ่มลอย (Floating Button)", navController) {
        Text("ขนาดปุ่มลอย: ${settings.floatingButtonSizeDp.toInt()} dp")
        Slider(
            value = settings.floatingButtonSizeDp,
            onValueChange = { scope.launch { prefsRepo.updateFloatingButtonStyle(it, settings.floatingButtonAlpha) } },
            valueRange = 40f..80f
        )
        Text("ความโปร่งใสปุ่มลอย: ${(settings.floatingButtonAlpha * 100).toInt()}%")
        Slider(
            value = settings.floatingButtonAlpha,
            onValueChange = { scope.launch { prefsRepo.updateFloatingButtonStyle(settings.floatingButtonSizeDp, it) } },
            valueRange = 0.3f..1.0f
        )
        Text("ตำแหน่งล่าสุดที่บันทึก: X=${settings.floatingButtonX}, Y=${settings.floatingButtonY}")
        Button(onClick = { scope.launch { prefsRepo.updateFloatingButtonPosition(40, 360) } }) {
            Text("รีเซ็ตตำแหน่งปุ่มเริ่มต้น")
        }
    }
}

@Composable
fun OfflineModelManagerScreen(
    navController: NavController,
    translationEngine: OfflineTranslationEngine
) {
    val scope = rememberCoroutineScope()
    var models by remember { mutableStateOf(translationEngine.getBundledModelsStatus()) }
    var statusMsg by remember { mutableStateOf<String?>(null) }

    ScreenScaffold("จัดการโมเดล Offline (Bundled)", navController) {
        Text(
            "ตรวจสอบไฟล์โมเดลแปลภาษาที่ฝังมากับ APK (assets/models/) — ทำงานออฟไลน์ 100% ไม่ใช้อินเทอร์เน็ต",
            style = MaterialTheme.typography.bodySmall
        )
        Button(onClick = {
            scope.launch {
                val res = translationEngine.extractBundledModelsToInternal()
                models = translationEngine.getBundledModelsStatus()
                statusMsg = res.fold(
                    onSuccess = { "แตกไฟล์โมเดลลงพื้นที่แอปสำเร็จ ($it โมเดล)" },
                    onFailure = { "เกิดข้อผิดพลาด: ${it.localizedMessage}" }
                )
            }
        }) {
            Text("เตรียมโมเดลจาก Bundled APK ลงเครื่อง")
        }
        statusMsg?.let { Text(it, color = Color(0xFF58A6FF)) }

        models.forEach { m ->
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp)) {
                    Text("${m.sourceLang.displayNameTh} → ไทย (${m.pairCode})", fontWeight = FontWeight.Bold)
                    Text("ไฟล์: ${m.assetFileName} (~${m.expectedSizeMb} MB)", style = MaterialTheme.typography.bodySmall)
                    Text(
                        text = if (m.isReadyOffline) "✅ พร้อมใช้งานแบบ Offline"
                        else "⚠️ ยังไม่พบไฟล์ไบนารีใน assets/models/",
                        color = if (m.isReadyOffline) Color(0xFF3FB950) else Color(0xFFD29922),
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        }
    }
}

@Composable
fun TranslationHistoryScreen(navController: NavController, db: AppDatabase) {
    val history by db.historyDao().getAllHistory().collectAsState(initial = emptyList())
    val scope = rememberCoroutineScope()

    ScreenScaffold("ประวัติการแปลในเครื่อง (Room)", navController) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("ทั้งหมด ${history.size} รายการ", modifier = Modifier.weight(1f))
            TextButton(onClick = { scope.launch { db.historyDao().clearAll() } }) {
                Text("ล้างประวัติ", color = Color(0xFFF85149))
            }
        }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(history) { item ->
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(10.dp)) {
                        Text("[${item.sourceLang.uppercase()} → TH] (${item.modeUsed})",
                            style = MaterialTheme.typography.labelSmall, color = Color(0xFF58A6FF))
                        Text(item.originalText, style = MaterialTheme.typography.bodySmall)
                        Text(item.translatedText, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@Composable
fun AppPermissionsScreen(navController: NavController) {
    val context = LocalContext.current
    var overlayGranted by remember { mutableStateOf(Settings.canDrawOverlays(context)) }
    var notifGranted by remember {
        mutableStateOf(
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
            } else true
        )
    }

    val notifLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted -> notifGranted = granted }

    ScreenScaffold("สิทธิ์การใช้งานแอป (Permissions)", navController) {
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("1. สิทธิ์แสดงทับแอปอื่น (SYSTEM_ALERT_WINDOW)", fontWeight = FontWeight.Bold)
                Text(if (overlayGranted) "✅ อนุญาตแล้ว" else "❌ ยังไม่อนุญาต")
                Button(onClick = {
                    val intent = Intent(
                        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:${context.packageName}")
                    )
                    context.startActivity(intent)
                }) {
                    Text("เปิดหน้าตั้งค่า Overlay")
                }
            }
        }

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("2. สิทธิ์แจ้งเตือน Foreground Service", fontWeight = FontWeight.Bold)
                Text(if (notifGranted) "✅ อนุญาตแล้ว" else "❌ ยังไม่อนุญาต")
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !notifGranted) {
                    Button(onClick = { notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) }) {
                        Text("ขอสิทธิ์การแจ้งเตือน")
                    }
                }
            }
        }

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp)) {
                Text("3. สิทธิ์จับภาพหน้าจอ (MediaProjection)", fontWeight = FontWeight.Bold)
                Text("ระบบ Android จะขอสิทธิ์ทุกครั้งที่กด 'เปิดปุ่มลอยแปลภาษา' เพื่อความปลอดภัย")
            }
        }
    }
}

@Composable
fun AboutApplicationScreen(navController: NavController) {
    ScreenScaffold("เกี่ยวกับแอปพลิเคชัน", navController) {
        Text("Offline Screen Translator (com.offline.translator)", fontWeight = FontWeight.Bold)
        Text("เวอร์ชัน: 1.0.0-offline (APK: OfflineScreenTranslator.apk)")
        Text("สถาปัตยกรรม: Kotlin + Jetpack Compose + ML Kit Bundled OCR + ONNX Runtime On-device")
        Text("นโยบายความเป็นส่วนตัว: ตัดสิทธิ์ INTERNET ออกจาก AndroidManifest โดยสมบูรณ์ ประมวลผลภาพและข้อความภายในเครื่อง 100% ไม่ส่งข้อมูลออกภายนอก")
    }
}
