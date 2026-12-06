package com.offline.translator.service

import android.app.*
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.graphics.Rect
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import androidx.core.app.NotificationCompat
import com.offline.translator.MainActivity
import com.offline.translator.data.local.AppDatabase
import com.offline.translator.data.local.TranslationHistoryEntity
import com.offline.translator.data.prefs.AppPreferencesRepository
import com.offline.translator.domain.model.TranslatedBlock
import com.offline.translator.engine.ocr.BundledOcrEngine
import com.offline.translator.engine.translate.OfflineTranslationEngine
import com.offline.translator.ui.overlay.OverlayWindowController
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first

data class ServiceRuntimeStatus(
    val isRunning: Boolean = false,
    val isLiveLoopActive: Boolean = false,
    val lastLatencyMs: Long = 0L,
    val lastDetectedCount: Int = 0,
    val lastErrorMessage: String? = null
)

class TranslationForegroundService : Service() {

    companion object {
        private const val CHANNEL_ID = "offline_screen_translator_channel"
        private const val NOTIFICATION_ID = 1001
        private const val ACTION_START = "ACTION_START_PROJECTION"
        private const val ACTION_STOP = "ACTION_STOP_SERVICE"
        private const val EXTRA_RESULT_CODE = "EXTRA_RESULT_CODE"
        private const val EXTRA_DATA_INTENT = "EXTRA_DATA_INTENT"

        private val _statusFlow = MutableStateFlow(ServiceRuntimeStatus())
        val statusFlow: StateFlow<ServiceRuntimeStatus> = _statusFlow

        fun startWithProjection(context: Context, resultCode: Int, data: Intent) {
            val intent = Intent(context, TranslationForegroundService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_RESULT_CODE, resultCode)
                putExtra(EXTRA_DATA_INTENT, data)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stopService(context: Context) {
            context.stopService(Intent(context, TranslationForegroundService::class.java))
        }

        fun notifyPermissionDenied(context: Context) {
            _statusFlow.value = _statusFlow.value.copy(
                isRunning = false,
                lastErrorMessage = "ผู้ใช้ปฏิเสธสิทธิ์จับภาพหน้าจอ (MediaProjection)"
            )
        }
    }

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var prefsRepo: AppPreferencesRepository
    private lateinit var db: AppDatabase
    private lateinit var ocrEngine: BundledOcrEngine
    private lateinit var translationEngine: OfflineTranslationEngine
    private var overlayController: OverlayWindowController? = null

    private var mediaProjection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private var liveJob: Job? = null
    private var lastFrameFingerprint: String = ""
    private var isProcessingFrame = false

    override fun onCreate() {
        super.onCreate()
        prefsRepo = AppPreferencesRepository(this)
        db = AppDatabase.getInstance(this)
        ocrEngine = BundledOcrEngine()
        translationEngine = OfflineTranslationEngine(this)
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }

        startForeground(NOTIFICATION_ID, buildNotification("พร้อมแปลภาษาหน้าจอแบบ Offline"))

        if (!Settings.canDrawOverlays(this)) {
            _statusFlow.value = ServiceRuntimeStatus(
                isRunning = false,
                lastErrorMessage = "ยังไม่ได้เปิดสิทธิ์แสดงทับแอปอื่น (Overlay Permission)"
            )
            stopSelf()
            return START_NOT_STICKY
        }

        val resultCode = intent?.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED) ?: Activity.RESULT_CANCELED
        val dataIntent: Intent? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent?.getParcelableExtra(EXTRA_DATA_INTENT, Intent::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent?.getParcelableExtra(EXTRA_DATA_INTENT)
        }

        if (resultCode == Activity.RESULT_OK && dataIntent != null) {
            setupMediaProjection(resultCode, dataIntent)
            initOverlayAndListeners()
            _statusFlow.value = ServiceRuntimeStatus(isRunning = true)
        } else {
            _statusFlow.value = ServiceRuntimeStatus(
                isRunning = false,
                lastErrorMessage = "ไม่ได้รับ Token จับภาพหน้าจอ กรุณากดเริ่มจากหน้าหลัก"
            )
            stopSelf()
        }

        return START_NOT_STICKY
    }

    private fun setupMediaProjection(resultCode: Int, data: Intent) {
        releaseProjection()
        val mgr = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        val projection = mgr.getMediaProjection(resultCode, data) ?: return
        projection.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() {
                stopSelf()
            }
        }, null)

        val metrics = resources.displayMetrics
        val width = metrics.widthPixels
        val height = metrics.heightPixels
        val density = metrics.densityDpi

        val reader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2)
        val vDisplay = projection.createVirtualDisplay(
            "OfflineTranslatorDisplay",
            width,
            height,
            density,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            reader.surface,
            null,
            null
        )

        mediaProjection = projection
        imageReader = reader
        virtualDisplay = vDisplay
    }

    private fun initOverlayAndListeners() {
        overlayController?.destroyAll()
        overlayController = OverlayWindowController(
            context = this,
            onTapTranslateFullScreen = { triggerTranslationPass(cropRect = null) },
            onTapTranslateArea = { rect -> triggerTranslationPass(cropRect = rect) },
            onToggleLiveMode = { toggleLiveLoop() },
            onStopServiceRequested = { stopSelf() },
            onButtonPositionChanged = { x, y ->
                serviceScope.launch { prefsRepo.updateFloatingButtonPosition(x, y) }
            },
            onAreaChanged = { rect ->
                serviceScope.launch {
                    prefsRepo.updateSelectArea(rect.left, rect.top, rect.right, rect.bottom)
                }
            }
        )

        serviceScope.launch {
            val initialSettings = prefsRepo.settingsFlow.first()
            overlayController?.showFloatingButton(initialSettings)
            prefsRepo.settingsFlow.collect { updated ->
                overlayController?.updateFloatingButtonAppearance(updated)
            }
        }
    }

    private fun toggleLiveLoop() {
        if (liveJob?.isActive == true) {
            liveJob?.cancel()
            liveJob = null
            _statusFlow.value = _statusFlow.value.copy(isLiveLoopActive = false)
            return
        }
        _statusFlow.value = _statusFlow.value.copy(isLiveLoopActive = true)
        liveJob = serviceScope.launch {
            while (isActive) {
                val settings = prefsRepo.settingsFlow.first()
                val activeRect = overlayController?.getActiveAreaRect()
                triggerTranslationPass(cropRect = activeRect, skipIfUnchanged = true)
                delay(settings.liveIntervalSeconds * 1000L)
            }
        }
    }

    private fun triggerTranslationPass(cropRect: Rect?, skipIfUnchanged: Boolean = false) {
        if (isProcessingFrame) return
        isProcessingFrame = true

        serviceScope.launch {
            val startTime = System.currentTimeMillis()
            var fullBitmap: Bitmap? = null
            var targetBitmap: Bitmap? = null
            try {
                val settings = prefsRepo.settingsFlow.first()
                fullBitmap = withContext(Dispatchers.Default) { acquireLatestBitmap() }
                if (fullBitmap == null) {
                    _statusFlow.value = _statusFlow.value.copy(lastErrorMessage = "ยังไม่มีเฟรมภาพใหม่จากหน้าจอ")
                    return@launch
                }

                val offsetX: Int
                val offsetY: Int
                if (cropRect != null) {
                    val safeLeft = cropRect.left.coerceIn(0, fullBitmap.width - 10)
                    val safeTop = cropRect.top.coerceIn(0, fullBitmap.height - 10)
                    val safeW = cropRect.width().coerceIn(10, fullBitmap.width - safeLeft)
                    val safeH = cropRect.height().coerceIn(10, fullBitmap.height - safeTop)
                    targetBitmap = Bitmap.createBitmap(fullBitmap, safeLeft, safeTop, safeW, safeH)
                    offsetX = safeLeft
                    offsetY = safeTop
                } else {
                    targetBitmap = fullBitmap
                    offsetX = 0
                    offsetY = 0
                }

                val ocrItems = withContext(Dispatchers.Default) {
                    ocrEngine.recognizeText(targetBitmap, settings.sourceLanguage, offsetX, offsetY)
                }

                if (ocrItems.isEmpty()) {
                    _statusFlow.value = _statusFlow.value.copy(
                        lastDetectedCount = 0,
                        lastLatencyMs = System.currentTimeMillis() - startTime,
                        lastErrorMessage = null
                    )
                    return@launch
                }

                val fingerprint = ocrItems.joinToString("|") { it.text }
                if (skipIfUnchanged && fingerprint == lastFrameFingerprint) {
                    return@launch
                }
                lastFrameFingerprint = fingerprint

                val translatedBlocks = mutableListOf<TranslatedBlock>()
                ocrItems.forEachIndexed { idx, item ->
                    val (translated, isFallback) = translationEngine.translateOffline(
                        text = item.text,
                        sourceLang = item.detectedLanguage
                    )
                    translatedBlocks.add(
                        TranslatedBlock(
                            id = idx,
                            originalText = item.text,
                            translatedText = translated,
                            detectedLang = item.detectedLanguage,
                            boundingBox = item.boundingBox,
                            isFallbackNotice = isFallback
                        )
                    )
                    withContext(Dispatchers.IO) {
                        db.historyDao().insert(
                            TranslationHistoryEntity(
                                sourceLang = item.detectedLanguage.code,
                                originalText = item.text,
                                translatedText = translated,
                                modeUsed = if (cropRect != null) "SelectArea" else settings.translationMode.id
                            )
                        )
                    }
                }

                overlayController?.showTranslations(translatedBlocks, settings)
                _statusFlow.value = _statusFlow.value.copy(
                    lastDetectedCount = translatedBlocks.size,
                    lastLatencyMs = System.currentTimeMillis() - startTime,
                    lastErrorMessage = null
                )
            } catch (e: Exception) {
                _statusFlow.value = _statusFlow.value.copy(
                    lastErrorMessage = "ข้อผิดพลาดระหว่างแปล: ${e.localizedMessage ?: "Unknown"}"
                )
            } finally {
                if (targetBitmap != null && targetBitmap !== fullBitmap) {
                    targetBitmap.recycle()
                }
                fullBitmap?.recycle()
                isProcessingFrame = false
            }
        }
    }

    private fun acquireLatestBitmap(): Bitmap? {
        val reader = imageReader ?: return null
        val image = reader.acquireLatestImage() ?: return null
        return try {
            val planes = image.planes
            val buffer = planes[0].buffer
            val pixelStride = planes[0].pixelStride
            val rowStride = planes[0].rowStride
            val rowPadding = rowStride - pixelStride * image.width

            val rawBitmap = Bitmap.createBitmap(
                image.width + rowPadding / pixelStride,
                image.height,
                Bitmap.Config.ARGB_8888
            )
            rawBitmap.copyPixelsFromBuffer(buffer)
            val cropped = Bitmap.createBitmap(rawBitmap, 0, 0, image.width, image.height)
            if (cropped !== rawBitmap) rawBitmap.recycle()
            cropped
        } finally {
            image.close()
        }
    }

    private fun releaseProjection() {
        runCatching { virtualDisplay?.release() }
        runCatching { imageReader?.close() }
        runCatching { mediaProjection?.stop() }
        virtualDisplay = null
        imageReader = null
        mediaProjection = null
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Offline Screen Translator Service",
                NotificationManager.IMPORTANCE_LOW
            )
            val mgr = getSystemService(NotificationManager::class.java)
            mgr.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(contentText: String): Notification {
        val openAppIntent = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE
        )
        val stopIntent = PendingIntent.getService(
            this, 1,
            Intent(this, TranslationForegroundService::class.java).apply { action = ACTION_STOP },
            PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_sort_alphabetically)
            .setContentTitle("แปลภาษาหน้าจอ Offline กำลังทำงาน")
            .setContentText(contentText)
            .setContentIntent(openAppIntent)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "หยุด Service", stopIntent)
            .setOngoing(true)
            .build()
    }

    override fun onDestroy() {
        liveJob?.cancel()
        overlayController?.destroyAll()
        releaseProjection()
        ocrEngine.close()
        translationEngine.releaseMemory()
        serviceScope.cancel()
        _statusFlow.value = ServiceRuntimeStatus(isRunning = false)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
