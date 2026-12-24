package com.hilal.applocknative

import android.app.Service
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.view.Gravity
import android.view.WindowManager
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

internal class LockScreenOverlay(
    private val service: Service,
    private val settings: SecureStore,
    private val onUnlocked: (String) -> Unit,
    private val onAuthenticationRequested: (String, String) -> Unit,
) {
    private val windowManager = service.getSystemService(Service.WINDOW_SERVICE) as WindowManager
    private var view: LinearLayout? = null
    private var pinEntry = ""
    var packageName: String? = null
        private set

    val isShowing: Boolean
        get() = view != null

    fun isShowingFor(targetPackage: String): Boolean = packageName == targetPackage && isShowing

    fun show(targetPackage: String) {
        dismiss()
        packageName = targetPackage
        pinEntry = ""

        val root = LinearLayout(service).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(24), dp(28), dp(24), dp(28))
            background = rounded("#071522", "#163E5B", 2)
        }
        root.addView(TextView(service).apply {
            text = "◈"
            textSize = 48f
            gravity = Gravity.CENTER
            setTextColor(Color.rgb(83, 218, 255))
            setShadowLayer(dp(20).toFloat(), 0f, 0f, Color.rgb(0, 149, 255))
        }, matchWrap())
        root.addView(label("درع الهلال", 27f, "#F1FAFF", bold = true), matchWrap())
        root.addView(label("هذا التطبيق مقفل. اختر طريقة تحقق واحدة.", 15f, "#AFC7D8"), matchWrap())

        addSecretPhoto(root)
        addPinPad(root)
        addUnlockMethods(root)
        root.addView(label("01001000 01101001 01101100 01100001 01101100", 10f, "#377F9E").apply {
            typeface = Typeface.MONOSPACE
        }, matchWrap().apply { topMargin = dp(20) })

        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            type,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            android.graphics.PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN
        }
        try {
            windowManager.addView(root, params)
            view = root
        } catch (error: WindowManager.BadTokenException) {
            packageName = null
            android.util.Log.e(TAG, "Cannot display app lock overlay", error)
        } catch (error: SecurityException) {
            packageName = null
            android.util.Log.e(TAG, "Overlay permission is missing", error)
        }
    }

    fun dismiss() {
        view?.let { attachedView ->
            try {
                windowManager.removeView(attachedView)
            } catch (error: IllegalArgumentException) {
                android.util.Log.w(TAG, "Lock screen was already removed", error)
            }
        }
        view = null
        packageName = null
        pinEntry = ""
    }

    private fun addSecretPhoto(root: LinearLayout) {
        val imageUri = settings.get(AppLockService.KEY_PHOTO_URI)
        if (imageUri.isBlank()) return

        val image = ImageView(service).apply {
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
        image.setOnTouchListener { touchedView, event ->
            if (event.action == android.view.MotionEvent.ACTION_UP) {
                val expectedX = settings.get(AppLockService.KEY_PHOTO_X).toFloatOrNull()
                val expectedY = settings.get(AppLockService.KEY_PHOTO_Y).toFloatOrNull()
                val x = event.x / touchedView.width
                val y = event.y / touchedView.height
                if (expectedX != null && expectedY != null &&
                    kotlin.math.abs(x - expectedX) < PHOTO_TOLERANCE &&
                    kotlin.math.abs(y - expectedY) < PHOTO_TOLERANCE
                ) {
                    unlock()
                } else {
                    Toast.makeText(service, "النقطة غير صحيحة", Toast.LENGTH_SHORT).show()
                }
            }
            true
        }
    }

    private fun addPinPad(root: LinearLayout) {
        root.addView(label("", 24f, "#58D6FA", bold = true).apply {
            tag = PIN_DISPLAY_TAG
        }, matchWrap().apply { topMargin = dp(14) })
        val keypad = LinearLayout(service).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(0, dp(8), 0, dp(8))
        }
        listOf(
            listOf("1", "2", "3"),
            listOf("4", "5", "6"),
            listOf("7", "8", "9"),
            listOf("⌫", "0", "✓"),
        ).forEach { keys ->
            val row = LinearLayout(service).apply { gravity = Gravity.CENTER }
            keys.forEach { key ->
                row.addView(pinKey(key), LinearLayout.LayoutParams(dp(72), dp(52)).apply {
                    setMargins(dp(4), dp(3), dp(4), dp(3))
                })
            }
            keypad.addView(row, matchWrap())
        }
        root.addView(keypad)
    }

    private fun addUnlockMethods(root: LinearLayout) {
        val methods = LinearLayout(service).apply { gravity = Gravity.CENTER }
        if (settings.get(AppLockService.KEY_PIN).isNotBlank()) {
            methods.addView(methodButton("رمز سري") { updatePin("") })
        }
        if (settings.get(AppLockService.KEY_PHRASE).isNotBlank()) {
            methods.addView(methodButton("الصوت فقط") {
                requestAuthentication(AppLockService.ACTION_AUTH_VOICE)
            })
        }
        if (settings.get(AppLockService.KEY_PHOTO_URI).isNotBlank()) {
            methods.addView(methodButton("نقطة الصورة") {
                Toast.makeText(service, "هذه صورة بنقطة سرية وليست تحققًا بالوجه", Toast.LENGTH_SHORT).show()
            })
        }
        methods.addView(methodButton("الوجه / البصمة") {
            requestAuthentication(AppLockService.ACTION_AUTH_BIOMETRIC)
        })
        root.addView(methods, matchWrap().apply { topMargin = dp(10) })
    }

    private fun pinKey(key: String) = Button(service).apply {
        text = key
        textSize = 19f
        setTextColor(Color.WHITE)
        background = rounded("#102B40", "#245779", 1)
        setOnClickListener {
            when (key) {
                "✓" -> submitPin()
                "⌫" -> updatePin(pinEntry.dropLast(1))
                else -> if (settings.get(AppLockService.KEY_PIN).isNotBlank() && pinEntry.length < 8) {
                    updatePin(pinEntry + key)
                }
            }
        }
    }

    private fun submitPin() {
        val now = System.currentTimeMillis()
        val blockedUntil = settings.get(AppLockService.KEY_PIN_LOCKOUT_UNTIL).toLongOrNull() ?: 0L
        if (now < blockedUntil) {
            val seconds = (blockedUntil - now + 999) / 1000
            Toast.makeText(service, "انتظر $seconds ثانية ثم أعد المحاولة", Toast.LENGTH_SHORT).show()
            updatePin("")
            return
        }

        val expected = settings.get(AppLockService.KEY_PIN)
        if (expected.isNotBlank() && pinEntry == expected) {
            settings.put(AppLockService.KEY_PIN_FAILURES, "0")
            settings.put(AppLockService.KEY_PIN_LOCKOUT_UNTIL, "0")
            unlock()
            return
        }

        val failures = (settings.get(AppLockService.KEY_PIN_FAILURES).toIntOrNull() ?: 0) + 1
        settings.put(AppLockService.KEY_PIN_FAILURES, failures.toString())
        if (failures >= 5) {
            val lockoutSeconds = (30L * (failures - 4)).coerceAtMost(600L)
            settings.put(AppLockService.KEY_PIN_LOCKOUT_UNTIL, (now + lockoutSeconds * 1000).toString())
            Toast.makeText(service, "تجاوزت المحاولات. أوقفنا الإدخال مؤقتًا.", Toast.LENGTH_LONG).show()
        } else {
            Toast.makeText(service, "الرمز غير صحيح", Toast.LENGTH_SHORT).show()
        }
        updatePin("")
    }

    private fun updatePin(value: String) {
        pinEntry = value
        view?.findViewWithTag<TextView>(PIN_DISPLAY_TAG)?.text = "●".repeat(value.length)
    }

    private fun requestAuthentication(action: String) {
        val target = packageName ?: return
        onAuthenticationRequested(action, target)
    }

    private fun unlock() {
        val target = packageName ?: return
        dismiss()
        onUnlocked(target)
        Toast.makeText(service, "تم التنفيذ", Toast.LENGTH_SHORT).show()
    }

    private fun methodButton(text: String, onClick: () -> Unit) = Button(service).apply {
        this.text = text
        textSize = 11f
        setTextColor(Color.rgb(159, 227, 250))
        background = rounded("#102B40", "#245779", 1)
        setOnClickListener { onClick() }
    }

    private fun label(text: String, size: Float, color: String, bold: Boolean = false) =
        TextView(service).apply {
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
    private fun matchParent() = WindowManager.LayoutParams.MATCH_PARENT
    private fun dp(value: Int) = (value * service.resources.displayMetrics.density).toInt()

    private companion object {
        const val TAG = "HilalLockOverlay"
        const val PIN_DISPLAY_TAG = "hilal_pin_display"
        const val PHOTO_TOLERANCE = 0.1f
    }
}
