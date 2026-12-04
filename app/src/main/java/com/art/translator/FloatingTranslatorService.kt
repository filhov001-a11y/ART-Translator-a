package com.art.translator

import android.app.Service
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.os.Build
import android.content.Intent
import android.graphics.PixelFormat
import android.os.IBinder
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
    private var menu: LinearLayout? = null
    private var menuParams: WindowManager.LayoutParams? = null
    private var automatic = false
    private var languageIndex = 0
    private val languages = listOf("Japonês", "Coreano", "Chinês")

    override fun onCreate() {
        super.onCreate()
        startAsForeground()
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        showBubble()
    }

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
            .setContentText("O botão flutuante está disponível sobre o leitor.")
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
            setTextColor(0xFFFFFFFF.toInt())
            gravity = Gravity.CENTER
            setBackgroundColor(0xFF6842D9.toInt())
            elevation = 12f
            setPadding(18, 14, 18, 14)
        }
        val params = overlayParams(WRAP_CONTENT, WRAP_CONTENT)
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
                    params.x = startX + dx; params.y = startY + dy
                    windowManager.updateViewLayout(view, params); true
                }
                MotionEvent.ACTION_UP -> {
                    if (!dragged) toggleMenu()
                    true
                }
                else -> true
            }
        }
        bubble = view
        windowManager.addView(view, params)
    }

    private fun toggleMenu() {
        if (menu != null) {
            removeMenu()
            return
        }
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 20, 24, 20)
            setBackgroundColor(0xF0181723.toInt())
            elevation = 18f
        }
        val title = label("ART Translator     •     Menu")
        panel.addView(title)
        panel.addView(action("Traduzir tela") {
            val launchIntent = Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            startActivity(launchIntent)
            Toast.makeText(this, "Na tela do ART Translator, toque em Autorizar captura da tela.", Toast.LENGTH_LONG).show()
        })
        panel.addView(action(if (automatic) "Automático: ligado" else "Automático: desligado") {
            automatic = !automatic
            removeMenu()
            toggleMenu()
        })
        panel.addView(action("Idioma: ${languages[languageIndex]}") {
            languageIndex = (languageIndex + 1) % languages.size
            removeMenu()
            toggleMenu()
        })
        panel.addView(action("Configurações") {
            Toast.makeText(this, "Configurações avançadas serão adicionadas na próxima etapa.", Toast.LENGTH_SHORT).show()
        })
        panel.addView(action("Fechar menu") { removeMenu() })
        val params = overlayParams(300, WRAP_CONTENT).apply {
            x = 32; y = 340
            flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
        }
        menu = panel
        menuParams = params
        windowManager.addView(panel, params)
    }

    private fun label(value: String) = TextView(this).apply {
        text = value; textSize = 17f; setTextColor(0xFFD8CCFF.toInt())
        setPadding(8, 12, 8, 18)
    }

    private fun action(value: String, click: () -> Unit) = TextView(this).apply {
        text = value; textSize = 16f; setTextColor(0xFFFFFFFF.toInt())
        setPadding(12, 16, 12, 16)
        setOnClickListener { click() }
    }

    private fun removeMenu() {
        menu?.let { runCatching { windowManager.removeView(it) } }
        menu = null; menuParams = null
    }

    override fun onDestroy() {
        removeMenu()
        bubble?.let { runCatching { windowManager.removeView(it) } }
        bubble = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        private const val WRAP_CONTENT = WindowManager.LayoutParams.WRAP_CONTENT
    }
}
