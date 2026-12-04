package com.art.translator

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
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
import com.google.mlkit.nl.translate.DownloadConditions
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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Captura autorizada pelo usuário. Faz OCR e tradução do texto da tela.
 * A substituição visual dentro dos balões ainda será implementada.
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

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (projection != null) return START_NOT_STICKY
        val code = intent?.getIntExtra(EXTRA_RESULT_CODE, 0) ?: 0
        val data = intent?.let { readResultData(it) }
        if (code == 0 || data == null) {
            stopSelf()
            return START_NOT_STICKY
        }

        selectedLanguage = intent.getStringExtra(EXTRA_LANGUAGE) ?: LANG_JAPANESE
        startCaptureForeground()
        val manager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        projection = try {
            manager.getMediaProjection(code, data)
        } catch (_: Exception) {
            stopSelf()
            return START_NOT_STICKY
        }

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
            val frame = reader.acquireLatestImage() ?: return@setOnImageAvailableListener
            if (!processing.compareAndSet(false, true)) {
                frame.close()
                return@setOnImageAvailableListener
            }
            serviceScope.launch {
                try {
                    val bitmap = frame.toBitmap()
                    frame.close()
                    val recognized = recognizer?.process(InputImage.fromBitmap(bitmap, 0))?.await()
                    val text = recognized?.text.orEmpty().trim()
                    bitmap.recycle()
                    if (text.isNotBlank()) {
                        translator?.downloadModelIfNeeded(DownloadConditions.Builder().build())?.await()
                        val translated = translator?.translate(text)?.await().orEmpty()
                        if (translated.isNotBlank()) {
                            sendBroadcast(Intent(ACTION_TRANSLATION).setPackage(packageName).apply {
                                putExtra(EXTRA_ORIGINAL_TEXT, text)
                                putExtra(EXTRA_TRANSLATED_TEXT, translated)
                            })
                            updateNotification("Texto detectado e traduzido. Abra o ART Translator para visualizar.")
                        }
                    }
                } catch (_: Exception) {
                    updateNotification("Captura ativa. Não foi possível processar este quadro.")
                } finally {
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
            stopSelf()
            return START_NOT_STICKY
        }
        return START_NOT_STICKY
    }

    private fun createRecognizer(language: String): TextRecognizer = when (language) {
        LANG_KOREAN -> TextRecognition.getClient(KoreanTextRecognizerOptions.Builder().build())
        LANG_CHINESE -> TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build())
        else -> TextRecognition.getClient(JapaneseTextRecognizerOptions.Builder().build())
    }

    private fun translateCode(language: String): String = when (language) {
        LANG_KOREAN -> TranslateLanguage.KOREAN
        LANG_CHINESE -> TranslateLanguage.CHINESE
        else -> TranslateLanguage.JAPANESE
    }

    private fun Image.toBitmap(): Bitmap {
        val plane = planes[0]
        val pixelStride = plane.pixelStride
        val rowStride = plane.rowStride
        val rowPadding = rowStride - pixelStride * width
        val paddedWidth = width + rowPadding / pixelStride
        val padded = Bitmap.createBitmap(paddedWidth, height, Bitmap.Config.ARGB_8888)
        val buffer: ByteBuffer = plane.buffer
        buffer.rewind()
        padded.copyPixelsFromBuffer(buffer)
        val cropped = Bitmap.createBitmap(padded, 0, 0, width, height)
        padded.recycle()
        return cropped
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
            .setContentText("OCR e tradução serão processados após sua autorização.")
            .setOngoing(true).build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        } else startForeground(NOTIFICATION_ID, notification)
    }

    private fun updateNotification(message: String) {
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

    private fun releaseCapture() {
        virtualDisplay?.release()
        virtualDisplay = null
        imageReader?.setOnImageAvailableListener(null, null)
        imageReader?.close()
        imageReader = null
        callback?.let { projection?.unregisterCallback(it) }
        callback = null
        projection?.stop()
        projection = null
        recognizer?.close()
        recognizer = null
        translator?.close()
        translator = null
    }

    override fun onDestroy() {
        releaseCapture()
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val EXTRA_RESULT_CODE = "capture_result_code"
        const val EXTRA_RESULT_DATA = "capture_result_data"
        const val EXTRA_LANGUAGE = "capture_language"
        const val ACTION_TRANSLATION = "com.art.translator.SCREEN_TRANSLATION"
        const val EXTRA_ORIGINAL_TEXT = "original_text"
        const val EXTRA_TRANSLATED_TEXT = "translated_text"
        const val LANG_JAPANESE = "ja"
        const val LANG_KOREAN = "ko"
        const val LANG_CHINESE = "zh"
        private const val NOTIFICATION_ID = 7311
    }
}
