package com.art.translator

import android.app.Service
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

class FloatingTranslatorService : Service() {
    private lateinit var windowManager: WindowManager
    private var bubble: TextView? = null
    private var statusView: TextView? = null
    private var menu: LinearLayout? = null
    private var menuParams: WindowManager.LayoutParams? = null
    private val translationViews = mutableListOf<View>()
    private var receiverRegistered = false
    private var automatic = true
    private var languageIndex = 0
    private val languages = listOf("Japonês", "Coreano", "Chinês", "Inglês")
    private val languageCodes = listOf("ja", "ko", "zh", "en")

    private val translationReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                ScreenCaptureService.ACTION_CLEAR_TRANSLATIONS -> {
                    clearTranslations()
                    return
                }
                ScreenCaptureService.ACTION_TRANSLATION -> Unit
                ScreenCaptureService.ACTION_STATUS -> {
                    val message = intent.getStringExtra(ScreenCaptureService.EXTRA_STATUS_TEXT) ?: return
                    showStatus(message)
                    return
                }
                else -> return
            }
            val texts = intent.getStringArrayListExtra(ScreenCaptureService.EXTRA_TRANSLATED_BLOCKS) ?: return
            val bounds = readBounds(intent) ?: return
            val colors = intent.getIntegerArrayListExtra(ScreenCaptureService.EXTRA_BLOCK_COLORS) ?: return
            val frameWidth = intent.getIntExtra(ScreenCaptureService.EXTRA_FRAME_WIDTH, 0)
            val frameHeight = intent.getIntExtra(ScreenCaptureService.EXTRA_FRAME_HEIGHT, 0)
            if (frameWidth <= 0 || frameHeight <= 0) return
            showTranslations(texts, bounds, colors, frameWidth, frameHeight)
        }
    }

    override fun onCreate() {
        super.onCreate()
        startAsForeground()
        val preferences = getSharedPreferences(ScreenCaptureService.PREFERENCES_NAME, MODE_PRIVATE)
        automatic = preferences.getBoolean(ScreenCaptureService.PREFERENCE_AUTOMATIC, true)
        languageIndex = preferences.getString(ScreenCaptureService.PREFERENCE_LANGUAGE, "ja")
            ?.let { languageCodes.indexOf(it).takeIf { index -> index >= 0 } } ?: 0
        if (!Settings.canDrawOverlays(this)) {
            stopSelf()
            return
        }
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        registerTranslationReceiver()
        runCatching { showBubble() }.onFailure {
            Toast.makeText(this, "Não foi possível exibir o botão flutuante.", Toast.LENGTH_LONG).show()
            stopSelf()
        }
    }

    private fun registerTranslationReceiver() {
        val filter = IntentFilter(ScreenCaptureService.ACTION_TRANSLATION).apply {
            addAction(ScreenCaptureService.ACTION_CLEAR_TRANSLATIONS)
            addAction(ScreenCaptureService.ACTION_STATUS)
        }
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(translationReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        else @Suppress("DEPRECATION") registerReceiver(translationReceiver, filter)
        receiverRegistered = true
    }

    @Suppress("DEPRECATION")
    private fun readBounds(intent: Intent): ArrayList<Rect>? =
        if (Build.VERSION.SDK_INT >= 33) intent.getParcelableArrayListExtra(
            ScreenCaptureService.EXTRA_BLOCK_BOUNDS, Rect::class.java
        ) else intent.getParcelableArrayListExtra(ScreenCaptureService.EXTRA_BLOCK_BOUNDS)

    private fun startAsForeground() {
        val channelId = "art_translator_overlay"
        val manager = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(
                NotificationChannel(channelId, "ART Translator", NotificationManager.IMPORTANCE_LOW)
            )
        }
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, channelId)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }
        val notification = builder
            .setSmallIcon(android.R.drawable.ic_menu_search)
            .setContentTitle("ART Translator ativo")
            .setContentText("O botão flutuante e as traduções estão disponíveis.")
            .setOngoing(true)
            .build()
        startForeground(7310, notification)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_STICKY

    private fun overlayParams(width: Int, height: Int) = WindowManager.LayoutParams(
        width, height, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
        PixelFormat.TRANSLUCENT
    ).apply { gravity = Gravity.TOP or Gravity.START; x = 24; y = 260 }

    private fun showBubble() {
        if (bubble != null) return
        val view = TextView(this).apply {
            text = "文A"
            textSize = 19f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            background = roundedBackground(0xFF7657E8.toInt(), 48f)
            elevation = 12f
            setPadding(18, 14, 18, 14)
        }
        val positionPrefs = getSharedPreferences(POSITION_PREFERENCES, MODE_PRIVATE)
        val display = resources.displayMetrics
        view.measure(
            View.MeasureSpec.makeMeasureSpec(display.widthPixels, View.MeasureSpec.AT_MOST),
            View.MeasureSpec.makeMeasureSpec(display.heightPixels, View.MeasureSpec.AT_MOST)
        )
        val params = overlayParams(WRAP_CONTENT, WRAP_CONTENT).apply {
            x = positionPrefs.getInt(POSITION_X, 24).coerceIn(
                0, (display.widthPixels - view.measuredWidth).coerceAtLeast(0)
            )
            y = positionPrefs.getInt(POSITION_Y, 260).coerceIn(
                0, (display.heightPixels - view.measuredHeight).coerceAtLeast(0)
            )
        }
        var downX = 0
        var downY = 0
        var startX = 0
        var startY = 0
        var dragged = false
        view.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.rawX.toInt(); downY = event.rawY.toInt()
                    startX = params.x; startY = params.y; dragged = false; true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX.toInt() - downX
                    val dy = event.rawY.toInt() - downY
                    if (kotlin.math.abs(dx) + kotlin.math.abs(dy) > 8) dragged = true
                    val display = resources.displayMetrics
                    params.x = (startX + dx).coerceIn(0, (display.widthPixels - view.width).coerceAtLeast(0))
                    params.y = (startY + dy).coerceIn(0, (display.heightPixels - view.height).coerceAtLeast(0))
                    runCatching { windowManager.updateViewLayout(view, params) }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (dragged) {
                        positionPrefs.edit().putInt(POSITION_X, params.x).putInt(POSITION_Y, params.y).apply()
                    } else {
                        toggleMenu()
                    }
                    true
                }
                else -> true
            }
        }
        runCatching { windowManager.addView(view, params) }
            .onSuccess { bubble = view }
            .onFailure { throw it }
    }

    private fun toggleMenu() {
        if (menu != null) {
            removeMenu()
            return
        }
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 20, 24, 20)
            background = roundedBackground(0xF01B1A28.toInt(), 28f)
            elevation = 18f
        }
        panel.addView(label("ART Translator     •     Menu"))
        panel.addView(action("Traduzir tela") {
            startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            Toast.makeText(this, "Autorize a captura da tela para iniciar a tradução.", Toast.LENGTH_LONG).show()
        })
        panel.addView(action(if (automatic) "Automático: ligado" else "Automático: desligado") {
            automatic = !automatic
            getSharedPreferences(ScreenCaptureService.PREFERENCES_NAME, MODE_PRIVATE).edit()
                .putBoolean(ScreenCaptureService.PREFERENCE_AUTOMATIC, automatic).apply()
            sendBroadcast(Intent(ScreenCaptureService.ACTION_AUTO_MODE).setPackage(packageName)
                .putExtra(ScreenCaptureService.EXTRA_AUTO_ENABLED, automatic))
            if (!automatic) clearTranslations()
            removeMenu()
            toggleMenu()
        })
        panel.addView(action("Idioma: ${languages[languageIndex]}") {
            languageIndex = (languageIndex + 1) % languages.size
            getSharedPreferences(ScreenCaptureService.PREFERENCES_NAME, MODE_PRIVATE).edit()
                .putString(ScreenCaptureService.PREFERENCE_LANGUAGE, languageCodes[languageIndex]).apply()
            Toast.makeText(this, "Idioma salvo para a próxima captura: ${languages[languageIndex]}", Toast.LENGTH_SHORT).show()
            removeMenu()
            toggleMenu()
        })
        panel.addView(action("Limpar traduções") { clearTranslations() })
        panel.addView(action("Configurações") {
            removeMenu()
            startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        })
        panel.addView(action("Encerrar tradução") {
            stopService(Intent(this, ScreenCaptureService::class.java))
            clearTranslations()
            removeMenu()
            Toast.makeText(this, "Captura e tradução encerradas.", Toast.LENGTH_SHORT).show()
        })
        panel.addView(action("Fechar menu") { removeMenu() })
        val params = overlayParams(300, WRAP_CONTENT).apply {
            x = 32; y = 340
            flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
        }
        runCatching { windowManager.addView(panel, params) }
            .onSuccess {
                menu = panel
                menuParams = params
            }
            .onFailure {
                Toast.makeText(this, "Não foi possível abrir o menu flutuante.", Toast.LENGTH_SHORT).show()
            }
    }

    /**
     * Desenha caixas claras sobre as regiões OCR e texto traduzido por cima.
     * É uma primeira composição geométrica: não reconstrói texturas/desenhos do fundo.
     */
    private fun showTranslations(
        texts: ArrayList<String>,
        bounds: ArrayList<Rect>,
        colors: ArrayList<Int>,
        frameWidth: Int,
        frameHeight: Int
    ) {
        clearTranslations()
        val metrics = resources.displayMetrics
        val scaleX = metrics.widthPixels.toFloat() / frameWidth.toFloat()
        val scaleY = metrics.heightPixels.toFloat() / frameHeight.toFloat()
        val statusBarHeight = runCatching {
            val id = resources.getIdentifier("status_bar_height", "dimen", "android")
            if (id > 0) resources.getDimensionPixelSize(id) else 0
        }.getOrDefault(0)

        val count = minOf(texts.size, bounds.size, colors.size, MAX_OVERLAYS)
        for (index in 0 until count) {
            val translated = texts[index]
            val sourceRect = bounds[index]
            val baseWidth = (sourceRect.width() * scaleX).toInt().coerceAtLeast(MIN_TEXT_WIDTH)
            val baseHeight = (sourceRect.height() * scaleY).toInt().coerceAtLeast(MIN_TEXT_HEIGHT)
            val width = (baseWidth * 1.25f).toInt().coerceIn(MIN_TEXT_WIDTH, (metrics.widthPixels * 0.92f).toInt())
            val height = (baseHeight * 1.35f).toInt().coerceIn(MIN_TEXT_HEIGHT, metrics.heightPixels)
            val left = ((sourceRect.left * scaleX) - (width - baseWidth) / 2f).toInt().coerceIn(
                0, (metrics.widthPixels - width).coerceAtLeast(0)
            )
            val top = ((sourceRect.top * scaleY - statusBarHeight) - (height - baseHeight) / 2f).toInt().coerceIn(
                0, (metrics.heightPixels - height).coerceAtLeast(0)
            )
            val backgroundColor = colors[index]
            val luminance = (
                Color.red(backgroundColor) * 299 +
                    Color.green(backgroundColor) * 587 +
                    Color.blue(backgroundColor) * 114
                ) / 1000
            val foregroundColor = if (luminance < 145) Color.WHITE else 0xFF171717.toInt()
            val view = TextView(this).apply {
                text = translated
                textSize = 13f
                setTextColor(foregroundColor)
                gravity = Gravity.CENTER
                setPadding(4, 2, 4, 2)
                setBackgroundColor(backgroundColor)
                maxLines = 5
                setAutoSizeTextTypeUniformWithConfiguration(9, 14, 1, android.util.TypedValue.COMPLEX_UNIT_SP)
                elevation = 20f
            }
            val params = WindowManager.LayoutParams(
                width, height, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP or Gravity.START
                x = left.coerceAtMost((metrics.widthPixels - width).coerceAtLeast(0))
                y = top.coerceAtMost((metrics.heightPixels - height).coerceAtLeast(0))
            }
            runCatching {
                windowManager.addView(view, params)
                translationViews.add(view)
            }
        }
    }

    private fun clearTranslations() {
        translationViews.forEach { view -> runCatching { windowManager.removeView(view) } }
        translationViews.clear()
    }

    private fun roundedBackground(color: Int, radiusDp: Float): GradientDrawable =
        GradientDrawable().apply {
            setColor(color)
            cornerRadius = radiusDp * resources.displayMetrics.density
        }

    private fun showStatus(message: String) {
        if (!::windowManager.isInitialized) return
        val view = statusView ?: TextView(this).also {
            it.textSize = 12f
            it.setTextColor(Color.WHITE)
            it.setPadding(18, 10, 18, 10)
            it.background = roundedBackground(0xE91B1A28.toInt(), 22f)
            it.elevation = 24f
            val params = WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
                y = (72 * resources.displayMetrics.density).toInt()
            }
            runCatching { windowManager.addView(it, params) }
            statusView = it
        }
        view.text = message.take(100)
        view.visibility = View.VISIBLE
    }

    private fun label(value: String) = TextView(this).apply {
        text = value; textSize = 17f; setTextColor(0xFFD8CCFF.toInt())
        setPadding(8, 12, 8, 18)
    }

    private fun action(value: String, click: () -> Unit) = TextView(this).apply {
        text = value; textSize = 15f; setTextColor(Color.WHITE)
        setPadding(16, 13, 16, 13)
        background = roundedBackground(0xFF302B43.toInt(), 16f)
        val params = LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT)
        params.bottomMargin = 7
        layoutParams = params
        setOnClickListener { click() }
    }

    private fun removeMenu() {
        menu?.let { runCatching { windowManager.removeView(it) } }
        menu = null
        menuParams = null
    }

    override fun onDestroy() {
        if (receiverRegistered) runCatching { unregisterReceiver(translationReceiver) }
        clearTranslations()
        removeMenu()
        statusView?.let { runCatching { windowManager.removeView(it) } }
        statusView = null
        bubble?.let { runCatching { windowManager.removeView(it) } }
        bubble = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        private const val POSITION_PREFERENCES = "art_translator_overlay_position"
        private const val POSITION_X = "bubble_x"
        private const val POSITION_Y = "bubble_y"
        private const val WRAP_CONTENT = WindowManager.LayoutParams.WRAP_CONTENT
        private const val MAX_OVERLAYS = 35
        private const val MIN_TEXT_WIDTH = 48
        private const val MIN_TEXT_HEIGHT = 28
    }
}