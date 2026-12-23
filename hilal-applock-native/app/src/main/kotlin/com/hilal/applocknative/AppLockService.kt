package com.hilal.applocknative

import android.app.AppOpsManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.WindowManager
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import java.util.Locale

class AppLockService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var secureStore: SecureStore
    private var windowManager: WindowManager? = null
    private var lockView: LinearLayout? = null
    private var lockedPackage = ""
    private var bypassPackage = ""
    private var activePackage = ""
    private var pinEntry = ""
    private var lastEventAt = 0L
    private var monitoring = false

    private val monitor = object : Runnable {
        override fun run() {
            monitorForegroundApp()
            handler.postDelayed(this, POLL_INTERVAL_MS)
        }
    }

    override fun onCreate() {
        super.onCreate()
        secureStore = SecureStore(this)
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForeground(NOTIFICATION_ID, buildNotification())
        if (intent?.action == ACTION_UNLOCK) {
            val packageName = intent.getStringExtra(EXTRA_PACKAGE).orEmpty()
            if (packageName.isNotBlank()) {
                bypassPackage = packageName
                if (packageName == lockedPackage) removeLockScreen()
            }
        }
        if (intent?.action == ACTION_STOP) {
            removeLockScreen()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }
        if (!monitoring) {
            monitoring = true
            handler.post(monitor)
        }
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        handler.removeCallbacks(monitor)
        monitoring = false
        removeLockScreen()
        super.onDestroy()
    }

    private fun monitorForegroundApp() {
        if (!hasUsageAccess()) return
        val protectionEnabled = try {
            secureStore.get(KEY_PROTECTION_ENABLED) == "true"
        } catch (error: IllegalStateException) {
            android.util.Log.e(TAG, "Cannot read protection state", error)
            false
        }
        if (!protectionEnabled) {
            removeLockScreen()
            return
        }
        val current = findForegroundPackage() ?: return
        activePackage = current
        if (current != bypassPackage && bypassPackage.isNotEmpty()) bypassPackage = ""

        if (current == packageName) {
            removeLockScreen()
            return
        }

        val lockedApps = try {
            secureStore.getSet(KEY_LOCKED_PACKAGES)
        } catch (error: IllegalStateException) {
            android.util.Log.e(TAG, "Cannot read protected app list", error)
            return
        }

        if (current in lockedApps && current != bypassPackage && Settings.canDrawOverlays(this)) {
            if (lockedPackage != current || lockView == null) showLockScreen(current)
        } else if (lockView != null && current != lockedPackage) {
            removeLockScreen()
        }
    }

    private fun findForegroundPackage(): String? {
        val usage = getSystemService(USAGE_STATS_SERVICE) as UsageStatsManager
        val end = System.currentTimeMillis()
        val events = usage.queryEvents((end - QUERY_WINDOW_MS).coerceAtLeast(0L), end)
        val event = UsageEvents.Event()
        var foreground: String? = null
        var foregroundTime = lastEventAt
        while (events.hasNextEvent()) {
            events.getNextEvent(event)
            val isResume = event.eventType == UsageEvents.Event.ACTIVITY_RESUMED ||
                (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q &&
                    event.eventType == UsageEvents.Event.MOVE_TO_FOREGROUND)
            if (isResume && event.timeStamp >= foregroundTime) {
                foreground = event.packageName
                foregroundTime = event.timeStamp
            }
        }
        if (foreground != null) lastEventAt = foregroundTime
        return foreground
    }

    private fun hasUsageAccess(): Boolean {
        val appOps = getSystemService(APP_OPS_SERVICE) as AppOpsManager
        val result = appOps.checkOpNoThrow(
            AppOpsManager.OPSTR_GET_USAGE_STATS,
            android.os.Process.myUid(),
            packageName,
        )
        return result == AppOpsManager.MODE_ALLOWED
    }

    private fun showLockScreen(target: String) {
        removeLockScreen()
        lockedPackage = target
        pinEntry = ""
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(24), dp(28), dp(24), dp(28))
            background = rounded("#071522", "#163E5B", 2)
        }

        val logo = TextView(this).apply {
            text = "◈"
            textSize = 48f
            gravity = Gravity.CENTER
            setTextColor(Color.rgb(83, 218, 255))
            setShadowLayer(dp(20).toFloat(), 0f, 0f, Color.rgb(0, 149, 255))
        }
        root.addView(logo, matchWrap())
        root.addView(label("درع الهلال", 27f, "#F1FAFF", true), matchWrap())
        root.addView(label("هذا التطبيق مقفل. اختر طريقة الفتح.", 15f, "#AFC7D8"), matchWrap())

        val imageUri = secureStore.get(KEY_PHOTO_URI)
        if (imageUri.isNotEmpty()) {
            val image = ImageView(this).apply {
                scaleType = ImageView.ScaleType.FIT_CENTER
                try {
                    setImageURI(Uri.parse(imageUri))
                } catch (error: SecurityException) {
                    android.util.Log.e(TAG, "Saved secret photo is unavailable", error)
                }
                contentDescription = "اضغط على النقطة السرية في الصورة"
            }
            root.addView(image, LinearLayout.LayoutParams(matchParent(), dp(190)).apply {
                topMargin = dp(18)
                bottomMargin = dp(10)
            })
            image.setOnTouchListener { view, event ->
                if (event.action == android.view.MotionEvent.ACTION_UP) {
                    val expectedX = secureStore.get(KEY_PHOTO_X).toFloatOrNull()
                    val expectedY = secureStore.get(KEY_PHOTO_Y).toFloatOrNull()
                    val x = event.x / view.width
                    val y = event.y / view.height
                    if (expectedX != null && expectedY != null &&
                        kotlin.math.abs(x - expectedX) < PHOTO_TOLERANCE &&
                        kotlin.math.abs(y - expectedY) < PHOTO_TOLERANCE
                    ) unlock()
                    else Toast.makeText(this, "النقطة غير صحيحة", Toast.LENGTH_SHORT).show()
                }
                true
            }
        }

        val pinDisplay = label("", 24f, "#58D6FA", true).apply { tag = PIN_DISPLAY_TAG }
        root.addView(pinDisplay, matchWrap().apply { topMargin = dp(14) })
        val keypad = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(0, dp(8), 0, dp(8))
        }
        listOf(listOf("1", "2", "3"), listOf("4", "5", "6"), listOf("7", "8", "9"), listOf("⌫", "0", "✓"))
            .forEach { row ->
                val rowLayout = LinearLayout(this).apply { gravity = Gravity.CENTER }
                row.forEach { key -> rowLayout.addView(keyButton(key), LinearLayout.LayoutParams(dp(72), dp(52)).apply {
                    setMargins(dp(4), dp(3), dp(4), dp(3))
                }) }
                keypad.addView(rowLayout, matchWrap())
            }
        root.addView(keypad)
        val methods = LinearLayout(this).apply { gravity = Gravity.CENTER }
        if (secureStore.get(KEY_PIN).isNotBlank()) methods.addView(methodButton("رمز سري") { updatePin("") })
        if (secureStore.get(KEY_PHRASE).isNotBlank()) methods.addView(methodButton("عبارة صوتية") { launchAuth(ACTION_AUTH_VOICE) })
        if (secureStore.get(KEY_PHOTO_URI).isNotBlank()) methods.addView(methodButton("صورة سرية") { Toast.makeText(this, "اضغط على النقطة السرية في الصورة", Toast.LENGTH_SHORT).show() })
        methods.addView(methodButton("بصمة / وجه") { launchAuth(ACTION_AUTH_BIOMETRIC) })
        root.addView(methods, matchWrap().apply { topMargin = dp(10) })
        root.addView(label("01001000 01101001 01101100 01100001 01101100", 10f, "#377F9E").apply {
            typeface = Typeface.MONOSPACE
        }, matchWrap().apply { topMargin = dp(20) })

        val layoutType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }
        val params = WindowManager.LayoutParams(
            matchParent(),
            matchParent(),
            layoutType,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            android.graphics.PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN
        }
        try {
            windowManager?.addView(root, params)
            lockView = root
        } catch (error: WindowManager.BadTokenException) {
            android.util.Log.e(TAG, "Cannot display app lock overlay", error)
        } catch (error: SecurityException) {
            android.util.Log.e(TAG, "Overlay permission is missing", error)
        }
    }

    private fun keyButton(key: String): Button = Button(this).apply {
        text = key
        textSize = 19f
        setTextColor(Color.WHITE)
        background = rounded("#102B40", "#245779", 1)
        setOnClickListener {
            when (key) {
                "✓" -> submitPin()
                "⌫" -> updatePin(pinEntry.dropLast(1))
                else -> if (secureStore.get(KEY_PIN).isNotBlank() && pinEntry.length < 8) updatePin(pinEntry + key)
            }
        }
    }

    private fun updatePin(value: String) {
        pinEntry = value
        lockView?.findViewWithTag<TextView>(PIN_DISPLAY_TAG)?.text = "●".repeat(value.length)
    }

    private fun submitPin() {
        val now = System.currentTimeMillis()
        val blockedUntil = secureStore.get(KEY_PIN_LOCKOUT_UNTIL).toLongOrNull() ?: 0L
        if (now < blockedUntil) {
            val seconds = ((blockedUntil - now + 999) / 1000)
            Toast.makeText(this, "انتظر $seconds ثانية ثم أعد المحاولة", Toast.LENGTH_SHORT).show()
            updatePin("")
            return
        }
        val expected = secureStore.get(KEY_PIN)
        if (expected.isNotBlank() && pinEntry == expected) {
            secureStore.put(KEY_PIN_FAILURES, "0")
            secureStore.put(KEY_PIN_LOCKOUT_UNTIL, "0")
            unlock()
            return
        }
        val failures = (secureStore.get(KEY_PIN_FAILURES).toIntOrNull() ?: 0) + 1
        secureStore.put(KEY_PIN_FAILURES, failures.toString())
        if (failures >= 5) {
            val lockoutSeconds = (30L * (failures - 4)).coerceAtMost(600L)
            secureStore.put(KEY_PIN_LOCKOUT_UNTIL, (now + lockoutSeconds * 1000).toString())
            Toast.makeText(this, "تجاوزت المحاولات. أوقفنا الإدخال مؤقتًا.", Toast.LENGTH_LONG).show()
        } else {
            Toast.makeText(this, "الرمز غير صحيح", Toast.LENGTH_SHORT).show()
        }
        updatePin("")
    }

    private fun launchAuth(action: String) {
        val authIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            this.action = action
            putExtra(EXTRA_PACKAGE, lockedPackage)
        }
        try {
            startActivity(authIntent)
        } catch (error: SecurityException) {
            android.util.Log.e(TAG, "Unable to open authentication screen", error)
        }
    }

    private fun unlock() {
        val target = lockedPackage
        if (target.isBlank()) return
        bypassPackage = target
        removeLockScreen()
        Toast.makeText(this, "تم فتح القفل مؤقتًا", Toast.LENGTH_SHORT).show()
    }

    private fun removeLockScreen() {
        lockView?.let { view ->
            try {
                windowManager?.removeView(view)
            } catch (error: IllegalArgumentException) {
                android.util.Log.w(TAG, "Lock screen was already removed", error)
            }
        }
        lockView = null
        lockedPackage = ""
        pinEntry = ""
    }

    private fun methodButton(text: String, action: () -> Unit) = Button(this).apply {
        this.text = text
        textSize = 11f
        setTextColor(Color.rgb(159, 227, 250))
        background = rounded("#102B40", "#245779", 1)
        setOnClickListener { action() }
    }

    private fun label(text: String, size: Float, color: String, bold: Boolean = false) =
        TextView(this).apply {
            this.text = text
            textSize = size
            setTextColor(Color.parseColor(color))
            gravity = Gravity.CENTER
            if (bold) setTypeface(typeface, Typeface.BOLD)
            setPadding(dp(5), dp(6), dp(5), dp(6))
        }

    private fun rounded(fill: String, stroke: String, strokeWidth: Int) =
        GradientDrawable().apply {
            setColor(Color.parseColor(fill))
            setStroke(dp(strokeWidth), Color.parseColor(stroke))
            cornerRadius = dp(16).toFloat()
        }

    private fun matchWrap() = LinearLayout.LayoutParams(matchParent(), -2)

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                NOTIFICATION_CHANNEL_ID,
                getString(R.string.notification_channel),
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = "إشعار دائم لتشغيل قفل التطبيقات الذي فعّلته"
            }
            (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).createNotificationChannel(channel)
        }
    }

    private fun buildNotification(): Notification {
        val openApp = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, NOTIFICATION_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_hilal_shield)
            .setContentTitle(getString(R.string.notification_title))
            .setContentText(getString(R.string.notification_text))
            .setContentIntent(openApp)
            .setOngoing(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
    private fun matchParent() = WindowManager.LayoutParams.MATCH_PARENT

    companion object {
        const val ACTION_UNLOCK = "com.hilal.applocknative.UNLOCK"
        const val ACTION_STOP = "com.hilal.applocknative.STOP"
        const val EXTRA_PACKAGE = "com.hilal.applocknative.LOCKED_PACKAGE"
        const val ACTION_AUTH_BIOMETRIC = "com.hilal.applocknative.AUTH_BIOMETRIC"
        const val ACTION_AUTH_VOICE = "com.hilal.applocknative.AUTH_VOICE"
        const val KEY_LOCKED_PACKAGES = "locked_packages"
        const val KEY_PROTECTION_ENABLED = "protection_enabled"
        const val KEY_PIN = "unlock_pin"
        const val KEY_PIN_FAILURES = "pin_failures"
        const val KEY_PIN_LOCKOUT_UNTIL = "pin_lockout_until"
        const val KEY_PHRASE = "voice_phrase"
        const val KEY_PHOTO_URI = "secret_photo_uri"
        const val KEY_PHOTO_X = "secret_photo_x"
        const val KEY_PHOTO_Y = "secret_photo_y"

        private const val TAG = "HilalAppLock"
        private const val POLL_INTERVAL_MS = 500L
        private const val QUERY_WINDOW_MS = 10_000L
        private const val PHOTO_TOLERANCE = 0.1f
        private const val PIN_DISPLAY_TAG = "hilal_pin_display"
        private const val NOTIFICATION_CHANNEL_ID = "hilal_app_lock"
        private const val NOTIFICATION_ID = 2301
    }
}
