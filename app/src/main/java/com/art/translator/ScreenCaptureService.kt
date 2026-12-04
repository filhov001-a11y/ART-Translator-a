package com.art.translator

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.BroadcastReceiver
import android.content.IntentFilter
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.Rect
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.Translator
import com.google.mlkit.nl.translate.TranslatorOptions
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import com.google.mlkit.vision.text.japanese.JapaneseTextRecognizerOptions
import com.google.mlkit.vision.text.korean.KoreanTextRecognizerOptions
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Captura autorizada pelo usuário. Reconhece e traduz blocos de texto da tela.
 * A camada flutuante apresenta os blocos traduzidos sobre as regiões detectadas.
 */
class ScreenCaptureService : Service() {
    private var projection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private var callback: MediaProjection.Callback? = null
    private var recognizer: TextRecognizer? = null
    private var translator: Translator? = null
    private var selectedLanguage = LANG_JAPANESE
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val processing = AtomicBoolean(false)
    @Volatile private var destroyed = false
    @Volatile private var lastFrameProcessedAt = 0L
    @Volatile private var lastTextSignature = ""
    @Volatile private var automaticProcessing = true
    private var controlReceiverRegistered = false

    private val controlReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action != ACTION_AUTO_MODE) return
            automaticProcessing = intent.getBooleanExtra(EXTRA_AUTO_ENABLED, true)
            if (!automaticProcessing) {
                lastTextSignature = ""
                sendClearTranslations()
            }
        }
    }

    private fun registerControlReceiver() {
        if (controlReceiverRegistered) return
        val filter = IntentFilter(ACTION_AUTO_MODE)
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(controlReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        else @Suppress("DEPRECATION") registerReceiver(controlReceiver, filter)
        controlReceiverRegistered = true
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (projection != null) return START_NOT_STICKY
        val code = intent?.getIntExtra(EXTRA_RESULT_CODE, 0) ?: 0
        val data = intent?.let { readResultData(it) }
        if (code == 0 || data == null) {
            stopSelf(startId)
            return START_NOT_STICKY
        }

        selectedLanguage = intent.getStringExtra(EXTRA_LANGUAGE) ?: LANG_JAPANESE
        automaticProcessing = getSharedPreferences(PREFERENCES_NAME, MODE_PRIVATE)
            .getBoolean(PREFERENCE_AUTOMATIC, true)
        registerControlReceiver()
        startCaptureForeground()
        val manager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        projection = try {
            manager.getMediaProjection(code, data)
        } catch (_: Exception) {
            stopSelf(startId)
            return START_NOT_STICKY
        }

        sendStatus("Captura autorizada. Preparando reconhecimento de texto.")
        recognizer = createRecognizer(selectedLanguage)
        translator = Translation.getClient(
            TranslatorOptions.Builder()
                .setSourceLanguage(translateCode(selectedLanguage))
                .setTargetLanguage(TranslateLanguage.PORTUGUESE)
                .build()
        )

        val metrics = resources.displayMetrics
        val width = metrics.widthPixels.coerceAtLeast(1)
        val height = metrics.heightPixels.coerceAtLeast(1)
        imageReader = ImageReader.newInstance(width, height, android.graphics.PixelFormat.RGBA_8888, 2)
        imageReader?.setOnImageAvailableListener({ reader ->
            val frame = try { reader.acquireLatestImage() } catch (_: Exception) { null }
                ?: return@setOnImageAvailableListener
            val now = SystemClock.elapsedRealtime()
            if (destroyed || !automaticProcessing || now - lastFrameProcessedAt < MIN_FRAME_INTERVAL_MS ||
                !processing.compareAndSet(false, true)) {
                frame.close()
                return@setOnImageAvailableListener
            }
            lastFrameProcessedAt = now
            sendStatus("Analisando a tela…")
            serviceScope.launch {
                var bitmap: Bitmap? = null
                try {
                    bitmap = frame.toBitmap()
                    val recognized = recognizer?.process(InputImage.fromBitmap(bitmap, 0))?.await()
                    val activeTranslator = translator ?: return@launch
                    val blocks = recognized?.textBlocks.orEmpty()
                    val signature = blocks.joinToString("|") { "${it.text.trim()}@${it.boundingBox}" }
                    if (blocks.isEmpty()) {
                        if (lastTextSignature.isNotEmpty()) sendClearTranslations()
                        lastTextSignature = ""
                        sendStatus("Captura ativa. Nenhum texto detectado nesta tela.")
                    } else if (signature != lastTextSignature) {
                        sendStatus("Texto detectado. Preparando o modelo de tradução…")
                        activeTranslator.downloadModelIfNeeded(DownloadConditions.Builder().build()).await()
                        sendStatus("Traduzindo texto para português…")
                        val translatedLines = ArrayList<String>()
                        val bounds = ArrayList<Rect>()
                        val backgroundColors = ArrayList<Int>()
                        for (block in blocks) {
                            if (destroyed) break
                            val original = block.text.trim()
                            val box = block.boundingBox
                            if (original.isBlank() || box == null || isLikelySoundEffect(original)) continue
                            val translated = runCatching { activeTranslator.translate(original).await() }
                                .getOrNull().orEmpty().trim()
                            if (translated.isNotBlank()) {
                                translatedLines.add(translated)
                                bounds.add(Rect(box))
                                backgroundColors.add(sampleBackgroundColor(bitmap, box))
                            }
                        }
                        if (!destroyed && translatedLines.isNotEmpty()) {
                            lastTextSignature = signature
                            sendBroadcast(Intent(ACTION_TRANSLATION).setPackage(packageName).apply {
                                putStringArrayListExtra(EXTRA_TRANSLATED_BLOCKS, translatedLines)
                                putParcelableArrayListExtra(EXTRA_BLOCK_BOUNDS, bounds)
                                putIntegerArrayListExtra(EXTRA_BLOCK_COLORS, backgroundColors)
                                putExtra(EXTRA_FRAME_WIDTH, bitmap.width)
                                putExtra(EXTRA_FRAME_HEIGHT, bitmap.height)
                            })
                            val message = translatedLines.size.toString() + " região(ões) traduzida(s) na tela"
                            updateNotification(message)
                            sendStatus(message)
                        } else if (!destroyed) {
                            lastTextSignature = signature
                            sendClearTranslations()
                        }
                    }
                } catch (error: Exception) {
                    if (!destroyed) {
                        val detail = error.localizedMessage?.take(90) ?: "falha ao processar"
                        updateNotification("Falha na tradução: " + detail)
                        sendStatus("Falha na tradução: " + detail)
                    }
                } finally {
                    bitmap?.recycle()
                    frame.close()
                    processing.set(false)
                }
            }
        }, null)

        callback = object : MediaProjection.Callback() {
            override fun onStop() {
                releaseCapture()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }
        projection?.registerCallback(callback!!, null)
        virtualDisplay = projection?.createVirtualDisplay(
            "ARTTranslatorScreen", width, height, metrics.densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, imageReader?.surface, null, null
        )
        if (virtualDisplay == null) {
            releaseCapture()
            stopSelf(startId)
            return START_NOT_STICKY
        }
        return START_NOT_STICKY
    }

    private fun createRecognizer(language: String): TextRecognizer = when (language) {
        LANG_KOREAN -> TextRecognition.getClient(KoreanTextRecognizerOptions.Builder().build())
        LANG_CHINESE -> TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build())
        LANG_ENGLISH -> TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        else -> TextRecognition.getClient(JapaneseTextRecognizerOptions.Builder().build())
    }

    /**
     * Conserva onomatopeias curtas e estilizadas. É uma heurística conservadora,
     * não um classificador semântico: algumas exclamações curtas também podem ser mantidas.
     */
    private fun isLikelySoundEffect(text: String): Boolean {
        val compact = text.replace(" ", "")
        if (compact.length <= 1) return true
        return when (selectedLanguage) {
            LANG_JAPANESE ->
                compact.length <= 7 && compact.matches(Regex("^[ァ-ヺぁ-ゖーッ・…！？!?]+$"))
            LANG_KOREAN ->
                compact.length <= 3 && compact.matches(Regex("^[가-힣]+$"))
            LANG_CHINESE ->
                compact.length <= 2 && compact.matches(Regex("^[一-鿿]+$"))
            else -> compact.length <= 5 && compact.matches(Regex("^[A-Z!?]+$"))
        }
    }

    private fun translateCode(language: String): String = when (language) {
        LANG_KOREAN -> TranslateLanguage.KOREAN
        LANG_CHINESE -> TranslateLanguage.CHINESE
        LANG_ENGLISH -> TranslateLanguage.ENGLISH
        else -> TranslateLanguage.JAPANESE
    }

    /**
     * Estima a cor do balão amostrando pixels ao redor da caixa OCR.
     * Não reconstrói arte: é uma aproximação para evitar um fundo branco fixo.
     */
    private fun sampleBackgroundColor(bitmap: Bitmap, rect: Rect): Int {
        val offset = 4
        val left = rect.left.coerceIn(0, bitmap.width - 1)
        val right = rect.right.coerceIn(0, bitmap.width - 1)
        val top = rect.top.coerceIn(0, bitmap.height - 1)
        val bottom = rect.bottom.coerceIn(0, bitmap.height - 1)
        val samples = 6
        val points = ArrayList<Pair<Int, Int>>(samples * 4)
        for (step in 0 until samples) {
            val fraction = step.toFloat() / (samples - 1)
            val x = (left + (right - left) * fraction).toInt()
            val y = (top + (bottom - top) * fraction).toInt()
            points += x to (top - offset)
            points += x to (bottom + offset)
            points += (left - offset) to y
            points += (right + offset) to y
        }
        val candidates = points.distinct().mapNotNull { (x, y) ->
            if (x in 0 until bitmap.width && y in 0 until bitmap.height) bitmap.getPixel(x, y) else null
        }
        if (candidates.isEmpty()) return android.graphics.Color.WHITE
        fun median(channel: (Int) -> Int): Int {
            val values = candidates.map(channel).sorted()
            return values[values.size / 2]
        }
        return android.graphics.Color.rgb(
            median { android.graphics.Color.red(it) },
            median { android.graphics.Color.green(it) },
            median { android.graphics.Color.blue(it) }
        )
    }

    private fun Image.toBitmap(): Bitmap {
        val plane = planes.firstOrNull() ?: error("Quadro sem plano de pixels")
        require(width > 0 && height > 0) { "Dimensões inválidas da captura" }
        val pixelStride = plane.pixelStride
        val rowStride = plane.rowStride
        require(pixelStride >= 4 && rowStride > 0) { "Formato de pixels não suportado" }
        val buffer: ByteBuffer = plane.buffer
        val pixels = IntArray(width * height)
        val base = buffer.position()
        for (y in 0 until height) {
            val rowStart = base + y * rowStride
            for (x in 0 until width) {
                val offset = rowStart + x * pixelStride
                if (offset + 3 >= buffer.limit()) continue
                val red = buffer.get(offset).toInt() and 0xFF
                val green = buffer.get(offset + 1).toInt() and 0xFF
                val blue = buffer.get(offset + 2).toInt() and 0xFF
                val alpha = buffer.get(offset + 3).toInt() and 0xFF
                pixels[y * width + x] = android.graphics.Color.argb(alpha, red, green, blue)
            }
        }
        return Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)
    }

    private fun startCaptureForeground() {
        val channelId = "art_translator_capture"
        val manager = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(NotificationChannel(
                channelId, "Captura do ART Translator", NotificationManager.IMPORTANCE_LOW
            ))
        }
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) Notification.Builder(this, channelId)
            else @Suppress("DEPRECATION") Notification.Builder(this)
        val notification = builder.setSmallIcon(android.R.drawable.ic_menu_camera)
            .setContentTitle("ART Translator capturando a tela")
            .setContentText("OCR e tradução são processados após sua autorização.")
            .setOngoing(true).build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        } else startForeground(NOTIFICATION_ID, notification)
    }

    private fun updateNotification(message: String) {
        if (destroyed) return
        val manager = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
            Notification.Builder(this, "art_translator_capture")
        else @Suppress("DEPRECATION") Notification.Builder(this)
        manager.notify(NOTIFICATION_ID, builder.setSmallIcon(android.R.drawable.ic_menu_camera)
            .setContentTitle("ART Translator").setContentText(message).setOngoing(true).build())
    }

    @Suppress("DEPRECATION")
    private fun readResultData(intent: Intent): Intent? =
        if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(EXTRA_RESULT_DATA, Intent::class.java)
        else intent.getParcelableExtra(EXTRA_RESULT_DATA)

    private fun sendClearTranslations() {
        sendBroadcast(Intent(ACTION_CLEAR_TRANSLATIONS).setPackage(packageName))
    }

    private fun sendStatus(message: String) {
        if (destroyed) return
        sendBroadcast(Intent(ACTION_STATUS).setPackage(packageName).putExtra(EXTRA_STATUS_TEXT, message))
        updateNotification(message)
    }

    private fun releaseCapture() {
        sendClearTranslations()
        imageReader?.setOnImageAvailableListener(null, null)
        virtualDisplay?.release()
        virtualDisplay = null
        imageReader?.close()
        imageReader = null
        callback?.let { runCatching { projection?.unregisterCallback(it) } }
        callback = null
        val oldProjection = projection
        projection = null
        runCatching { oldProjection?.stop() }
        recognizer?.close()
        recognizer = null
        translator?.close()
        translator = null
    }

    override fun onDestroy() {
        destroyed = true
        if (controlReceiverRegistered) runCatching { unregisterReceiver(controlReceiver) }
        controlReceiverRegistered = false
        serviceScope.cancel()
        releaseCapture()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val EXTRA_RESULT_CODE = "capture_result_code"
        const val EXTRA_RESULT_DATA = "capture_result_data"
        const val EXTRA_LANGUAGE = "capture_language"
        const val ACTION_TRANSLATION = "com.art.translator.SCREEN_TRANSLATION"
        const val ACTION_STATUS = "com.art.translator.SCREEN_STATUS"
        const val EXTRA_STATUS_TEXT = "status_text"
        const val ACTION_CLEAR_TRANSLATIONS = "com.art.translator.CLEAR_SCREEN_TRANSLATIONS"
        const val ACTION_AUTO_MODE = "com.art.translator.SET_AUTOMATIC_MODE"
        const val EXTRA_AUTO_ENABLED = "automatic_enabled"
        const val PREFERENCES_NAME = "art_translator_settings"
        const val PREFERENCE_AUTOMATIC = "automatic_mode"
        const val PREFERENCE_LANGUAGE = "source_language"
        const val EXTRA_TRANSLATED_BLOCKS = "translated_blocks"
        const val EXTRA_BLOCK_BOUNDS = "block_bounds"
        const val EXTRA_BLOCK_COLORS = "block_background_colors"
        const val EXTRA_FRAME_WIDTH = "frame_width"
        const val EXTRA_FRAME_HEIGHT = "frame_height"
        const val LANG_JAPANESE = "ja"
        const val LANG_KOREAN = "ko"
        const val LANG_CHINESE = "zh"
        const val LANG_ENGLISH = "en"
        private const val NOTIFICATION_ID = 7311
        private const val MIN_FRAME_INTERVAL_MS = 900L
    }
}