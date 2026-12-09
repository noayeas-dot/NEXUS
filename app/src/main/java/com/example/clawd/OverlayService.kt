package com.example.clawd

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.ServiceInfo
import android.graphics.PixelFormat
import android.graphics.Point
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.view.Choreographer
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import java.util.Calendar
import java.util.Random
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max

class OverlayService : Service() {

    private enum class Mode { IDLE, WALK, SLEEP, ANGRY, FLEE, HIDDEN, DRAG }

    private lateinit var wm: WindowManager
    private lateinit var lp: WindowManager.LayoutParams
    private var view: BugView? = null
    private var attached = false
    private var cardView: View? = null
    private var cardLp: WindowManager.LayoutParams? = null
    private var longPressed = false
    private val longPress = Runnable { longPressed = true; cardView?.let { runCatching { wm.removeView(it) } }; cardView = null; startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }

    private val handler = Handler(Looper.getMainLooper())
    private val rnd = Random()

    private var mode = Mode.IDLE
    private var x = 0f
    private var y = 0f
    private var tx = 0f
    private var ty = 0f
    private var until = 0L
    private var last = 0L

    private var sleepAt = 0L
    private var sleepVal = false

    private var dragging = false
    private var dragMoved = false
    private var dragOffsetX = 0f
    private var dragOffsetY = 0f
    private var dragDownX = 0f
    private var dragDownY = 0f
    private var dragTargetX = 0f
    private var dragTargetY = 0f
    private var dragVelocityX = 0f
    private var dragVelocityY = 0f
    private var dragPhase = 0f
    private var dragPower = 0f

    private val prefsListener =
        SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> applySettings() }

    private val frameCallback = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            step(frameTimeNanos)
            Choreographer.getInstance().postFrameCallback(this)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int) = START_STICKY

    override fun onCreate() {
        super.onCreate()
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        startAsForeground()

        if (!Settings.canDrawOverlays(this)) {
            stopSelf()
            return
        }

        val v = BugView(this)
        v.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    dragging = true
                    dragMoved = false
                    longPressed = false
                    handler.removeCallbacks(longPress)
                    handler.postDelayed(longPress, 550L)
                    dragDownX = e.rawX
                    dragDownY = e.rawY
                    dragOffsetX = x - e.rawX
                    dragOffsetY = y - e.rawY
                    dragTargetX = x
                    dragTargetY = y
                    dragVelocityX = 0f
                    dragVelocityY = 0f
                    dragPower = 1f
                    mode = Mode.DRAG
                    v.pose = BugView.Pose.DRAG
                    v.invalidate()
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    if (dragging) {
                        val dx = e.rawX - dragDownX
                        val dy = e.rawY - dragDownY
                        if (abs(dx) > dp(7f) || abs(dy) > dp(7f)) {
                            dragMoved = true
                            handler.removeCallbacks(longPress)
                        }
                        val bounds = screen()
                        dragTargetX = (e.rawX + dragOffsetX).coerceIn(0f, max(0f, bounds.x - lp.width.toFloat()))
                        dragTargetY = (e.rawY + dragOffsetY).coerceIn(0f, max(0f, bounds.y - lp.height.toFloat()))
                    }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    handler.removeCallbacks(longPress)
                    if (dragging) {
                        dragging = false
                        mode = Mode.IDLE
                        if (!dragMoved && !longPressed) toggleNextLessonCard()
                        until = SystemClock.uptimeMillis() + 250L
                    }
                    true
                }
                else -> true
            }
        }
        view = v

        lp = WindowManager.LayoutParams(
            100, 100,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply { gravity = Gravity.TOP or Gravity.START }

        applySettings()

        val s = screen()
        x = (s.x - lp.width) / 2f
        y = s.y - lp.height - dp(72f)
        lp.x = x.toInt()
        lp.y = y.toInt()

        wm.addView(v, lp)
        attached = true

        Prefs.sp(this).registerOnSharedPreferenceChangeListener(prefsListener)
        last = SystemClock.uptimeMillis()
        until = last + 1000
        Choreographer.getInstance().postFrameCallback(frameCallback)
    }

    override fun onDestroy() {
        Choreographer.getInstance().removeFrameCallback(frameCallback)
        handler.removeCallbacksAndMessages(null)
        Prefs.sp(this).unregisterOnSharedPreferenceChangeListener(prefsListener)
        view?.let { runCatching { wm.removeView(it) } }
        cardView?.let { runCatching { wm.removeView(it) } }
        cardView = null
        view = null
        super.onDestroy()
    }

    // ---------- настройки ----------

    private fun applySettings() {
        val v = view ?: return
        val u = dp(Prefs.sizeDp(this))
        v.unit = u
        v.bodyColor = Prefs.color(this)
        lp.width = (13 * u).toInt()
        lp.height = (10 * u).toInt()
        v.invalidate()
        if (attached) wm.updateViewLayout(v, lp)
    }

    // ---------- поведение ----------

    private fun toggleNextLessonCard() {
        cardView?.let { runCatching { wm.removeView(it) }; cardView = null; return }
        val (subject, time, number, day) = nextLesson()
        val box = android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            setPadding(dp(16f).toInt(), dp(12f).toInt(), dp(16f).toInt(), dp(12f).toInt())
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(0xF01B2636.toInt()); cornerRadius = dp(18f)
                setStroke(dp(1f).toInt(), 0xFF526B8A.toInt())
            }
            addView(android.widget.TextView(this@OverlayService).apply {
                text = "СЛЕДУЮЩИЙ УРОК"; textSize = 11f; setTextColor(0xFF91BCEB.toInt())
            })
            addView(android.widget.TextView(this@OverlayService).apply {
                text = subject; textSize = 21f; setTextColor(android.graphics.Color.WHITE)
            })
            addView(android.widget.TextView(this@OverlayService).apply {
                text = "$day · $number-й урок · $time"; textSize = 13f; setTextColor(0xFFD0D9E6.toInt())
            })
            addView(android.widget.TextView(this@OverlayService).apply {
                text = "Нажми ещё раз, чтобы закрыть"; textSize = 10f; setTextColor(0xFF9EADC2.toInt())
            })
        }
        val point = screen()
        val params = WindowManager.LayoutParams(
            dp(245f).toInt(), WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = (lp.x + lp.width / 2 - dp(120f).toInt()).coerceIn(0, max(0, point.x - dp(245f).toInt()))
            y = (lp.y - dp(145f).toInt()).coerceAtLeast(dp(24f).toInt())
        }
        box.setOnClickListener { cardView?.let { runCatching { wm.removeView(it) } }; cardView = null }
        cardView = box
        cardLp = params
        runCatching { wm.addView(box, params) }.onFailure { cardView = null }
    }

    private fun nextLesson(): List<String> {
        val names = mapOf(
            Calendar.MONDAY to listOf("Классный час","Английский","История","Химия","Обществознание","Русский","Физкультура","Физкультура"),
            Calendar.TUESDAY to listOf("Английский","Химия","Математика","Математика","Информатика","Математика / статистика","Геометрия"),
            Calendar.WEDNESDAY to listOf("Алгебра","Алгебра","Физика","Физика"),
            Calendar.THURSDAY to listOf("Математика","Математика","Биология","Информатика","Английский","Русский","РМГ"),
            Calendar.FRIDAY to listOf("Информатика","Статистика","Астрономия","Физика","Программирование","Геометрия"),
            Calendar.SATURDAY to listOf("ОБЗР","География","Литература","Литература","История","Обществознание")
        )
        val start = listOf("09:00","09:55","11:00","12:05","13:10","14:05","15:00","15:55")
        val end = listOf("09:45","10:40","11:45","12:50","13:55","14:50","15:45","16:40")
        val now = Calendar.getInstance()
        for (offset in 0..7) {
            val day = (now.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, offset) }
            val dow = day.get(Calendar.DAY_OF_WEEK)
            val lessons = names[dow] ?: continue
            val currentMinutes = if (offset == 0) now.get(Calendar.HOUR_OF_DAY) * 60 + now.get(Calendar.MINUTE) else -1
            lessons.forEachIndexed { i, subject ->
                val parts = start[i].split(":")
                val minutes = parts[0].toInt() * 60 + parts[1].toInt()
                if (offset > 0 || minutes > currentMinutes) {
                    val dayName = when(dow) { Calendar.MONDAY -> "Понедельник"; Calendar.TUESDAY -> "Вторник"; Calendar.WEDNESDAY -> "Среда"; Calendar.THURSDAY -> "Четверг"; Calendar.FRIDAY -> "Пятница"; else -> "Суббота" }
                    return listOf(subject, start[i], (i + 1).toString(), dayName)
                }
            }
        }
        return listOf("Занятий нет", "—", "—", "—")
    }

    private fun onPoke() {
        if (mode == Mode.IDLE || mode == Mode.WALK || mode == Mode.SLEEP) {
            mode = Mode.ANGRY
            until = SystemClock.uptimeMillis() + Prefs.angerMs(this)
        }
    }

    private fun step(frameTimeNanos: Long) {
        val v = view ?: return
        val now = SystemClock.uptimeMillis()
        val frameNow = frameTimeNanos / 1_000_000L
        val dt = if (last == 0L) 1f / 60f else ((frameNow - last).coerceIn(1L, 40L) / 1000f)
        last = frameNow

        val s = screen()
        val sw = s.x.toFloat()
        val w = lp.width.toFloat()
        val h = lp.height.toFloat()
        val floor = s.y - h - dp(72f)
        val speed = dp(Prefs.speedDp(this))

        v.shakeX = 0f

        // Пружинная физика: жучок немного отстаёт от пальца,
        // раскачивается и плавно догоняет точку касания.
        if (mode == Mode.DRAG) {
            val stiffness = 210f
            val damping = 25f
            val ax = (dragTargetX - x) * stiffness - dragVelocityX * damping
            val ay = (dragTargetY - y) * stiffness - dragVelocityY * damping
            dragVelocityX += ax * dt
            dragVelocityY += ay * dt
            x += dragVelocityX * dt
            y += dragVelocityY * dt
            dragPhase += dt * (13f + hypot(dragVelocityX, dragVelocityY) / 45f)
            dragPower = 1f
            v.pose = BugView.Pose.DRAG
            v.dragAmount = 1f
            val horizontalSpeed = dragVelocityX / max(1f, dp(700f))
            v.dragAngle = (-horizontalSpeed * 34f + kotlin.math.sin(dragPhase) * 7f).coerceIn(-28f, 28f)
            v.dragPhase = dragPhase
        } else {
            // После отпускания сохраняем инерционную раскачку, но быстро гасим её.
            dragPower = (dragPower - dt * 1.8f).coerceAtLeast(0f)
            v.dragAmount = dragPower
            v.dragAngle *= kotlin.math.exp(-dt * 5.5f)
            v.dragPhase += dt * 10f
            v.dragPhase = dragPhase
            if (dragPower <= 0.01f) {
                v.dragAmount = 0f
                v.dragAngle = 0f
            }
            if (!dragging && (abs(dragVelocityX) > 2f || abs(dragVelocityY) > 2f)) {
                dragVelocityX *= kotlin.math.exp(-dt * 8f)
                dragVelocityY *= kotlin.math.exp(-dt * 8f)
            } else if (!dragging) {
                dragVelocityX = 0f
                dragVelocityY = 0f
            }
        }

        if (mode == Mode.IDLE || mode == Mode.SLEEP || mode == Mode.ANGRY) {
            x = x.coerceIn(0f, max(0f, sw - w))
            y = y.coerceIn(0f, max(0f, floor))
        }

        when (mode) {
            Mode.DRAG -> {
                v.pose = BugView.Pose.DRAG
            }

            Mode.HIDDEN -> {
                if (now >= until) appear(v, sw, w, floor)
            }

            Mode.ANGRY -> {
                v.pose = BugView.Pose.ANGRY
                v.shakeX = (if ((now / 45) % 2 == 0L) 1 else -1) * v.unit * 0.25f
                if (now >= until) {
                    v.shakeX = 0f
                    tx = if (x + w / 2 < sw / 2) -w * 1.5f else sw + w * 0.5f
                    ty = y
                    mode = Mode.FLEE
                }
            }

            Mode.FLEE -> {
                v.pose = BugView.Pose.WALK
                if (moveToward(speed * 3.2f * dt)) {
                    mode = Mode.HIDDEN
                    v.visibility = View.INVISIBLE
                    until = now + 6000 + rnd.nextInt(9000)
                }
            }

            Mode.SLEEP -> {
                v.pose = BugView.Pose.SLEEP
                v.phase = (now % 2400) / 2400f
                if (!sleepTime(now)) {
                    mode = Mode.IDLE
                    until = now + 1200
                }
            }

            Mode.IDLE -> {
                v.pose = BugView.Pose.STAND
                if (sleepTime(now)) {
                    if (abs(y - floor) < 4f) {
                        mode = Mode.SLEEP
                    } else {
                        tx = x
                        ty = floor
                        mode = Mode.WALK
                    }
                } else if (now >= until) {
                    if (rnd.nextInt(4) == 0) {
                        until = now + 2000 + rnd.nextInt(4000) // просто постоять
                    } else {
                        pickWander(sw, w, floor)
                    }
                }
            }

            Mode.WALK -> {
                v.pose = BugView.Pose.WALK
                if (sleepTime(now)) {
                    tx = x
                    ty = floor
                }
                if (moveToward(speed * dt)) {
                    mode = Mode.IDLE
                    until = now + 1500 + rnd.nextInt(3500)
                }
            }
        }

        v.frame = ((now / (if (mode == Mode.FLEE) 90 else 125)) % 2).toInt()

        val nx = x.toInt()
        val ny = y.toInt()
        if (nx != lp.x || ny != lp.y) {
            lp.x = nx
            lp.y = ny
            if (attached) wm.updateViewLayout(v, lp)
        }
        v.invalidate()
    }

    private fun moveToward(step: Float): Boolean {
        val dx = tx - x
        val dy = ty - y
        val d = hypot(dx, dy)
        if (d <= step) {
            x = tx
            y = ty
            return true
        }
        x += dx / d * step
        y += dy / d * step
        return false
    }

    private fun pickWander(sw: Float, w: Float, floor: Float) {
        tx = rnd.nextFloat() * max(1f, sw - w)
        ty = if (Prefs.floorOnly(this)) floor
        else dp(24f) + rnd.nextFloat() * max(1f, floor - dp(24f))
        mode = Mode.WALK
    }

    private fun appear(v: BugView, sw: Float, w: Float, floor: Float) {
        val fromLeft = rnd.nextBoolean()
        x = if (fromLeft) -w else sw
        y = if (Prefs.floorOnly(this)) floor
        else dp(24f) + rnd.nextFloat() * max(1f, floor - dp(24f))
        tx = if (fromLeft) rnd.nextFloat() * sw * 0.3f
        else sw - w - rnd.nextFloat() * sw * 0.3f
        ty = y
        v.visibility = View.VISIBLE
        mode = Mode.WALK
    }

    private fun sleepTime(now: Long): Boolean {
        if (now - sleepAt > 5000) {
            sleepAt = now
            val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
            val a = Prefs.sleepFrom(this)
            val b = Prefs.sleepTo(this)
            sleepVal = when {
                a == b -> false
                a < b -> hour in a until b
                else -> hour >= a || hour < b
            }
        }
        return sleepVal
    }

    // ---------- вспомогательное ----------

    private fun dp(v: Float) = v * resources.displayMetrics.density

    private fun screen(): Point {
        val p = Point()
        if (Build.VERSION.SDK_INT >= 30) {
            val b = wm.currentWindowMetrics.bounds
            p.set(b.width(), b.height())
        } else {
            @Suppress("DEPRECATION")
            wm.defaultDisplay.getRealSize(p)
        }
        return p
    }

    private fun startAsForeground() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel("clawd", "Жучок", NotificationManager.IMPORTANCE_LOW)
        )
        val pi = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
        )
        val n = Notification.Builder(this, "clawd")
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("Жучок бегает по экрану")
            .setContentText("Нажми, чтобы открыть настройки")
            .setContentIntent(pi)
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(1, n)
        }
    }
}
