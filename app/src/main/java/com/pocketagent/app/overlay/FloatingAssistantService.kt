package com.pocketagent.app.overlay

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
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
import androidx.core.app.NotificationCompat
import com.pocketagent.app.MainActivity
import com.pocketagent.app.PocketAgentApp
import com.pocketagent.app.R
import com.pocketagent.app.agent.AgentState
import com.pocketagent.app.data.LogKind
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlin.math.abs

class FloatingAssistantService : Service() {

    private lateinit var windowManager: WindowManager
    private lateinit var app: PocketAgentApp
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var orbView: LinearLayout? = null
    private var orbParams: WindowManager.LayoutParams? = null
    private var statusBadge: TextView? = null
    private var actionButton: TextView? = null
    private var approveButton: TextView? = null
    private var cancelButton: TextView? = null
    private var guideOverlay: GuideBoxView? = null
    private var guideAdded = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        app = application as PocketAgentApp
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager

        createNotificationChannel()
        startForeground(NOTIFICATION_ID, buildNotification())

        if (!Settings.canDrawOverlays(this)) {
            AgentState.addLog(LogKind.ERROR, "Overlay permission required for floating orb.")
            stopSelf()
            return
        }

        attachOrbOverlay()
        AgentState.update { it.copy(overlayRunning = true) }

        serviceScope.launch {
            AgentState.state.collectLatest { ui ->
                updateOrbAppearance(
                    listening = ui.isListening,
                    busy = ui.isBusy,
                    status = ui.statusText,
                    pendingDescription = ui.pendingConfirmation?.description
                )
                updateGuideBox(ui.guideRect, ui.guideLabel)
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP_SERVICE -> stopSelf()
            ACTION_STOP_TASK -> app.orchestrator.stop()
        }
        return START_STICKY
    }

    override fun onDestroy() {
        serviceScope.cancel()
        removeOverlays()
        AgentState.update { it.copy(overlayRunning = false) }
        super.onDestroy()
    }

    private fun attachOrbOverlay() {
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), dp(7), dp(12), dp(7))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(28).toFloat()
                setColor(Color.parseColor("#E6101827"))
                setStroke(dp(1), Color.parseColor("#38BDF8"))
            }
        }

        val btn = TextView(this).apply {
            text = "MIC"
            textSize = 11f
            setTextColor(Color.parseColor("#0B1120"))
            gravity = Gravity.CENTER
            setPadding(dp(10), dp(6), dp(10), dp(6))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(20).toFloat()
                setColor(Color.parseColor("#38BDF8"))
            }
        }

        val label = TextView(this).apply {
            text = "Ready"
            textSize = 12f
            setTextColor(Color.parseColor("#F1F5F9"))
            setPadding(dp(8), 0, dp(2), 0)
            maxWidth = dp(170)
            isSingleLine = true
        }

        val okBtn = TextView(this).apply {
            text = "OK"
            textSize = 11f
            setTextColor(Color.parseColor("#052E16"))
            gravity = Gravity.CENTER
            setPadding(dp(10), dp(6), dp(10), dp(6))
            visibility = View.GONE
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(18).toFloat()
                setColor(Color.parseColor("#22C55E"))
            }
            setOnClickListener { app.orchestrator.respondToConfirmation(true) }
        }

        val noBtn = TextView(this).apply {
            text = "NO"
            textSize = 11f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(dp(10), dp(6), dp(10), dp(6))
            visibility = View.GONE
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(18).toFloat()
                setColor(Color.parseColor("#EF4444"))
            }
            setOnClickListener { app.orchestrator.respondToConfirmation(false) }
        }

        val spacer1 = View(this).apply { layoutParams = LinearLayout.LayoutParams(dp(6), 1) }
        val spacer2 = View(this).apply { layoutParams = LinearLayout.LayoutParams(dp(6), 1) }

        container.addView(btn)
        container.addView(label)
        container.addView(spacer1)
        container.addView(okBtn)
        container.addView(spacer2)
        container.addView(noBtn)

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = dp(18)
            y = dp(200)
        }

        var downX = 0f
        var downY = 0f
        var downTime = 0L
        var startX = 0
        var startY = 0
        var dragged = false

        container.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.rawX
                    downY = event.rawY
                    downTime = event.eventTime
                    startX = params.x
                    startY = params.y
                    dragged = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - downX).toInt()
                    val dy = (event.rawY - downY).toInt()
                    if (abs(dx) > dp(6) || abs(dy) > dp(6)) {
                        dragged = true
                        params.x = startX + dx
                        params.y = startY + dy
                        runCatching { windowManager.updateViewLayout(container, params) }
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    val heldMs = event.eventTime - downTime
                    if (dragged) {
                        // Snap smoothly to nearest horizontal screen edge so the orb stays out of the way.
                        val screenWidth = resources.displayMetrics.widthPixels
                        val mid = params.x + (container.width / 2)
                        params.x = if (mid < screenWidth / 2) {
                            dp(10)
                        } else {
                            (screenWidth - container.width - dp(10)).coerceAtLeast(dp(10))
                        }
                        runCatching { windowManager.updateViewLayout(container, params) }
                    } else {
                        if (heldMs >= 650L) {
                            app.orchestrator.stop()
                            app.voice.stopListening()
                            AgentState.addLog(LogKind.SYSTEM, "Force-stopped from floating orb.")
                        } else {
                            handleOrbTap()
                        }
                    }
                    true
                }
                else -> false
            }
        }

        orbView = container
        orbParams = params
        actionButton = btn
        statusBadge = label
        approveButton = okBtn
        cancelButton = noBtn
        runCatching { windowManager.addView(container, params) }
    }

    private fun handleOrbTap() {
        val current = AgentState.state.value
        when {
            current.isBusy -> {
                app.orchestrator.stop()
                AgentState.addLog(LogKind.SYSTEM, "Stopped from floating orb.")
            }
            current.isListening -> {
                app.voice.stopListening()
            }
            else -> {
                app.voice.startListening(
                    onFinalResult = { spoken -> app.orchestrator.runGoal(spoken) },
                    onErrorMessage = { msg -> AgentState.addLog(LogKind.ERROR, msg) }
                )
            }
        }
    }

    private fun updateOrbAppearance(
        listening: Boolean,
        busy: Boolean,
        status: String,
        pendingDescription: String?
    ) {
        val btn = actionButton ?: return
        val label = statusBadge ?: return
        val okBtn = approveButton
        val noBtn = cancelButton

        if (pendingDescription != null) {
            btn.text = "ASK"
            btn.setTextColor(Color.parseColor("#0B1120"))
            (btn.background as? GradientDrawable)?.setColor(Color.parseColor("#F59E0B"))
            label.text = pendingDescription.take(22)
            okBtn?.visibility = View.VISIBLE
            noBtn?.visibility = View.VISIBLE
            return
        }

        okBtn?.visibility = View.GONE
        noBtn?.visibility = View.GONE
        when {
            busy -> {
                btn.text = "STOP"
                btn.setTextColor(Color.WHITE)
                (btn.background as? GradientDrawable)?.setColor(Color.parseColor("#EF4444"))
                label.text = status.take(24)
            }
            listening -> {
                btn.text = "LIVE"
                btn.setTextColor(Color.WHITE)
                (btn.background as? GradientDrawable)?.setColor(Color.parseColor("#6366F1"))
                label.text = "Listening..."
            }
            else -> {
                btn.text = "MIC"
                btn.setTextColor(Color.parseColor("#0B1120"))
                (btn.background as? GradientDrawable)?.setColor(Color.parseColor("#38BDF8"))
                label.text = "Ready"
            }
        }
    }

    private fun updateGuideBox(rect: Rect?, label: String) {
        if (rect == null) {
            if (guideAdded && guideOverlay != null) {
                runCatching { windowManager.removeView(guideOverlay) }
                guideAdded = false
            }
            return
        }
        if (guideOverlay == null) {
            guideOverlay = GuideBoxView(this)
        }
        guideOverlay?.updateTarget(rect, label)
        if (!guideAdded) {
            val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            } else {
                @Suppress("DEPRECATION")
                WindowManager.LayoutParams.TYPE_PHONE
            }
            val lp = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                type,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT
            )
            runCatching {
                windowManager.addView(guideOverlay, lp)
                guideAdded = true
            }
        }
    }

    private fun removeOverlays() {
        orbView?.let { runCatching { windowManager.removeView(it) } }
        orbView = null
        if (guideAdded && guideOverlay != null) {
            runCatching { windowManager.removeView(guideOverlay) }
        }
        guideOverlay = null
        guideAdded = false
    }

    private fun buildNotification(): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val stopIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, FloatingAssistantService::class.java).setAction(ACTION_STOP_SERVICE),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("PocketAgent is ready")
            .setContentText("Tap the floating orb to speak a command.")
            .setContentIntent(openIntent)
            .addAction(0, "Close Orb", stopIntent)
            .setOngoing(true)
            .build()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(NotificationManager::class.java)
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.notification_channel_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.notification_channel_description)
            }
            manager.createNotificationChannel(channel)
        }
    }

    private fun dp(value: Int): Int {
        return TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value.toFloat(),
            resources.displayMetrics
        ).toInt()
    }

    private class GuideBoxView(context: Context) : View(context) {
        private var target: RectF? = null
        private var caption: String = ""

        private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 7f
            color = Color.parseColor("#38BDF8")
        }
        private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = Color.parseColor("#2638BDF8")
        }
        private val labelBg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = Color.parseColor("#E60F172A")
        }
        private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 36f
        }

        fun updateTarget(rect: Rect, text: String) {
            target = RectF(rect)
            caption = text
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val box = target ?: return
            canvas.drawRoundRect(box, 20f, 20f, fillPaint)
            canvas.drawRoundRect(box, 20f, 20f, strokePaint)
            if (caption.isNotBlank()) {
                val tw = textPaint.measureText(caption)
                val top = (box.top - 58f).coerceAtLeast(24f)
                val left = box.left.coerceAtLeast(16f)
                val pill = RectF(left, top, (left + tw + 32f).coerceAtMost(width - 16f), top + 48f)
                canvas.drawRoundRect(pill, 14f, 14f, labelBg)
                canvas.drawText(caption, pill.left + 16f, pill.top + 34f, textPaint)
            }
        }
    }

    companion object {
        const val CHANNEL_ID = "pocket_agent_overlay"
        const val NOTIFICATION_ID = 1001
        const val ACTION_STOP_SERVICE = "com.pocketagent.app.STOP_SERVICE"
        const val ACTION_STOP_TASK = "com.pocketagent.app.STOP_TASK"

        fun start(context: Context) {
            val intent = Intent(context, FloatingAssistantService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, FloatingAssistantService::class.java))
        }
    }
}
