package com.rewardautomator.reward_automator

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.abs

class FloatingOverlayService : Service() {

    private var windowManager: WindowManager? = null
    private var rootView: LinearLayout? = null
    private var layoutParams: WindowManager.LayoutParams? = null

    private var statusDot: View? = null
    private var titleText: TextView? = null
    private var actionRow: LinearLayout? = null
    private var playPauseBtn: TextView? = null
    private var modeBtn: TextView? = null

    private var isExpanded = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        startForegroundWithNotification()
        AutomationBus.overlayUpdater = { updateUi() }
        if (Settings.canDrawOverlays(this)) {
            createOverlayView()
            AutomationBus.overlayVisible = true
            AutomationBus.emitState()
        } else {
            stopSelf()
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_HIDE -> {
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_TOGGLE_RUN -> {
                if (!AutomationBus.isRunning) {
                    AutomationBus.start()
                } else if (AutomationBus.isPaused) {
                    AutomationBus.resume()
                } else {
                    AutomationBus.pause()
                }
            }
            ACTION_STOP -> {
                AutomationBus.stop()
            }
        }
        updateUi()
        return START_STICKY
    }

    override fun onDestroy() {
        super.onDestroy()
        AutomationBus.overlayUpdater = null
        AutomationBus.overlayVisible = false
        removeOverlayView()
        AutomationBus.emitState()
    }

    private fun startForegroundWithNotification() {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Kontrol Reward Assist",
                NotificationManager.IMPORTANCE_LOW,
            )
            manager.createNotificationChannel(channel)
        }

        val openAppIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE,
        )

        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }

        val notif = builder
            .setContentTitle("Reward Assist aktif")
            .setContentText("Ketuk untuk membuka panel kontrol")
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentIntent(openAppIntent)
            .setOngoing(true)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(NOTIF_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIF_ID, notif)
        }
    }

    private fun createOverlayView() {
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = roundedBg(Color.parseColor("#E6161B26"), 18f, Color.parseColor("#4DFFFFFF"))
            setPadding(dp(10), dp(7), dp(10), dp(7))
            elevation = dp(8).toFloat()
        }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val dot = View(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(9), dp(9)).apply {
                marginEnd = dp(6)
            }
            background = roundedBg(Color.parseColor("#94A3B8"), 99f, null)
        }
        statusDot = dot

        val title = TextView(this).apply {
            text = "RWD • Siap"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
            typeface = Typeface.DEFAULT_BOLD
            maxLines = 1
        }
        titleText = title

        header.addView(dot)
        header.addView(title)
        container.addView(header)

        val actions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            visibility = View.GONE
            setPadding(0, dp(6), 0, 0)
        }
        actionRow = actions

        val playBtn = makeChipButton("Mulai", "#10B981") {
            if (!AutomationBus.isRunning) {
                AutomationBus.start()
            } else if (AutomationBus.isPaused) {
                AutomationBus.resume()
            } else {
                AutomationBus.pause()
            }
        }
        playPauseBtn = playBtn

        val mBtn = makeChipButton("Mode", "#3B82F6") {
            val modes = AutomationMode.entries
            val next = modes[(modes.indexOf(AutomationBus.config.mode) + 1) % modes.size]
            AutomationBus.setMode(next)
            AutomationBus.config.save(this)
        }
        modeBtn = mBtn

        val stopBtn = makeChipButton("Stop", "#EF4444") {
            AutomationBus.stop()
        }

        val hideBtn = makeChipButton("Tutup", "#475569") {
            stopSelf()
        }

        actions.addView(playBtn)
        actions.addView(mBtn)
        actions.addView(stopBtn)
        actions.addView(hideBtn)
        container.addView(actions)

        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = dp(12)
            y = dp(120)
        }

        attachDragListener(header, params)

        rootView = container
        layoutParams = params
        windowManager?.addView(container, params)
        updateUi()
    }

    private fun makeChipButton(label: String, colorHex: String, onClick: () -> Unit): TextView {
        return TextView(this).apply {
            text = label
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
            typeface = Typeface.DEFAULT_BOLD
            background = roundedBg(Color.parseColor(colorHex), 10f, null)
            setPadding(dp(8), dp(4), dp(8), dp(4))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply {
                marginEnd = dp(4)
            }
            setOnClickListener { onClick() }
        }
    }

    private fun attachDragListener(target: View, params: WindowManager.LayoutParams) {
        var initX = 0
        var initY = 0
        var touchX = 0f
        var touchY = 0f
        var moved = false

        target.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initX = params.x
                    initY = params.y
                    touchX = event.rawX
                    touchY = event.rawY
                    moved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - touchX).toInt()
                    val dy = (event.rawY - touchY).toInt()
                    if (abs(dx) > 6 || abs(dy) > 6) moved = true
                    params.x = (initX + dx).coerceAtLeast(0)
                    params.y = (initY + dy).coerceAtLeast(0)
                    rootView?.let { windowManager?.updateViewLayout(it, params) }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!moved) {
                        isExpanded = !isExpanded
                        actionRow?.visibility = if (isExpanded) View.VISIBLE else View.GONE
                    }
                    true
                }
                else -> false
            }
        }
    }

    private fun updateUi() {
        val dotColor = when {
            AutomationBus.isRunning && !AutomationBus.isPaused -> "#10B981"
            AutomationBus.isRunning && AutomationBus.isPaused -> "#F59E0B"
            else -> "#94A3B8"
        }
        statusDot?.background = roundedBg(Color.parseColor(dotColor), 99f, null)

        val cfg = AutomationBus.config
        val label = when {
            AutomationBus.isRunning && AutomationBus.isPaused -> "${cfg.mode.shortLabel} • JEDA"
            !AutomationBus.isRunning -> "${cfg.mode.shortLabel} • SIAP"
            cfg.mode == AutomationMode.TIKTOK_SEARCH ->
                "SRC ${AutomationBus.searchCount}/${cfg.searchTargetCount}"
            cfg.mode == AutomationMode.REWARD_AD ->
                "RWD T:${shortStatus(AutomationBus.tiktokStatus)} | P:${shortStatus(AutomationBus.pineStatus)}"
            else ->
                "DRM T:${shortStatus(AutomationBus.tiktokStatus)} | P:${shortStatus(AutomationBus.pineStatus)}"
        }
        titleText?.text = label

        playPauseBtn?.apply {
            text = when {
                !AutomationBus.isRunning -> "Mulai"
                AutomationBus.isPaused -> "Lanjut"
                else -> "Jeda"
            }
            val bg = when {
                AutomationBus.isRunning && !AutomationBus.isPaused -> "#F59E0B"
                else -> "#10B981"
            }
            background = roundedBg(Color.parseColor(bg), 10f, null)
        }
        modeBtn?.text = cfg.mode.shortLabel
    }

    private fun shortStatus(raw: String): String {
        return raw.replace("Iklan ", "")
            .replace("Menunggu iklan", "…")
            .replace("Tidak terdeteksi", "-")
            .replace("Drama berjalan", "OK")
            .replace("App tidak terlihat", "-")
            .replace("Muat iklan ", "Muat ")
            .replace("Mulai tak terlihat", "Tdk ada")
            .replace("Cek tombol Mulai", "Cek")
            .replace("Selesai ", "")
            .take(14)
    }

    private fun removeOverlayView() {
        val v = rootView ?: return
        try {
            windowManager?.removeView(v)
        } catch (_: Throwable) {
        }
        rootView = null
    }

    private fun roundedBg(fillColor: Int, radiusDp: Float, strokeColor: Int?): GradientDrawable {
        return GradientDrawable().apply {
            setColor(fillColor)
            cornerRadius = dp(radiusDp.toInt()).toFloat()
            if (strokeColor != null) {
                setStroke(dp(1), strokeColor)
            }
        }
    }

    private fun dp(v: Int): Int {
        return TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            v.toFloat(),
            resources.displayMetrics,
        ).toInt()
    }

    companion object {
        const val CHANNEL_ID = "reward_automator_overlay"
        const val NOTIF_ID = 4401
        const val ACTION_HIDE = "com.rewardautomator.HIDE_OVERLAY"
        const val ACTION_TOGGLE_RUN = "com.rewardautomator.TOGGLE_RUN"
        const val ACTION_STOP = "com.rewardautomator.STOP"

        fun show(context: Context) {
            val intent = Intent(context, FloatingOverlayService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun hide(context: Context) {
            val intent = Intent(context, FloatingOverlayService::class.java)
            context.stopService(intent)
        }
    }
}
