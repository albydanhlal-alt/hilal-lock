package com.hilal.applocknative

import android.app.AppOpsManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import androidx.core.app.NotificationCompat

class AppLockService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private val unlockSession = UnlockSession()
    private lateinit var settings: SecureStore
    private lateinit var foregroundApps: ForegroundAppTracker
    private lateinit var lockOverlay: LockScreenOverlay
    private var monitoring = false

    private val monitor = object : Runnable {
        override fun run() {
            monitorForegroundApp()
            handler.postDelayed(this, POLL_INTERVAL_MS)
        }
    }

    override fun onCreate() {
        super.onCreate()
        settings = SecureStore(this)
        foregroundApps = ForegroundAppTracker(this)
        lockOverlay = LockScreenOverlay(
            service = this,
            settings = settings,
            onUnlocked = { packageName -> unlockSession.allow(packageName, alreadyForeground = true) },
            onAuthenticationRequested = ::launchAuthentication,
        )
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForeground(NOTIFICATION_ID, buildNotification())
        when (intent?.action) {
            ACTION_UNLOCK -> {
                val target = intent.getStringExtra(EXTRA_PACKAGE).orEmpty()
                if (target.isNotBlank()) {
                    unlockSession.allow(target)
                    if (lockOverlay.isShowingFor(target)) lockOverlay.dismiss()
                }
            }
            ACTION_STOP -> {
                lockOverlay.dismiss()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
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
        if (::lockOverlay.isInitialized) lockOverlay.dismiss()
        super.onDestroy()
    }

    private fun monitorForegroundApp() {
        if (!hasUsageAccess()) return
        val protectionEnabled = try {
            settings.get(KEY_PROTECTION_ENABLED) == "true"
        } catch (error: IllegalStateException) {
            android.util.Log.e(TAG, "Cannot read protection state", error)
            false
        }
        if (!protectionEnabled) {
            unlockSession.reset()
            lockOverlay.dismiss()
            return
        }

        val currentPackage = foregroundApps.latestPackage() ?: return
        unlockSession.onForegroundChanged(currentPackage)
        if (currentPackage == packageName) {
            lockOverlay.dismiss()
            return
        }

        val lockedPackages = try {
            settings.getSet(KEY_LOCKED_PACKAGES)
        } catch (error: IllegalStateException) {
            android.util.Log.e(TAG, "Cannot read protected app list", error)
            return
        }

        if (currentPackage in lockedPackages &&
            !unlockSession.isAllowed(currentPackage) &&
            Settings.canDrawOverlays(this)
        ) {
            if (!lockOverlay.isShowingFor(currentPackage)) lockOverlay.show(currentPackage)
        } else if (lockOverlay.isShowing && currentPackage != lockOverlay.packageName) {
            lockOverlay.dismiss()
        }
    }

    private fun hasUsageAccess(): Boolean {
        val appOps = getSystemService(APP_OPS_SERVICE) as AppOpsManager
        return appOps.checkOpNoThrow(
            AppOpsManager.OPSTR_GET_USAGE_STATS,
            android.os.Process.myUid(),
            packageName,
        ) == AppOpsManager.MODE_ALLOWED
    }

    private fun launchAuthentication(action: String, targetPackage: String) {
        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_CLEAR_TOP or
                Intent.FLAG_ACTIVITY_SINGLE_TOP
            this.action = action
            putExtra(EXTRA_PACKAGE, targetPackage)
        }
        try {
            startActivity(intent)
        } catch (error: SecurityException) {
            android.util.Log.e(TAG, "Unable to open authentication screen", error)
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val channel = NotificationChannel(
            NOTIFICATION_CHANNEL_ID,
            getString(R.string.notification_channel),
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = "إشعار دائم لتشغيل قفل التطبيقات الذي فعّلته"
        }
        (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).createNotificationChannel(channel)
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
        private const val NOTIFICATION_CHANNEL_ID = "hilal_app_lock"
        private const val NOTIFICATION_ID = 2301
    }
}
