package com.hilal.applocknative

import android.Manifest
import android.app.AppOpsManager
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import java.text.Normalizer
import java.util.Locale

class MainActivity : FragmentActivity() {
    private lateinit var secureStore: SecureStore
    private lateinit var permissionStatus: TextView
    private lateinit var protectionStatus: TextView
    private lateinit var protectionButton: Button
    private lateinit var appList: LinearLayout
    private lateinit var appSearch: EditText
    private lateinit var pinField: EditText
    private lateinit var phraseField: EditText
    private lateinit var photoPreview: ImageView
    private var installedApps: List<InstalledApp> = emptyList()
    private val selectedPackages = linkedSetOf<String>()
    private var pendingUnlockPackage = ""
    private var forceLockAll = false
    private var secretPhotoUri = ""
    private var speechRecognizer: SpeechRecognizer? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        secureStore = SecureStore(this)
        try {
            selectedPackages += secureStore.getSet(AppLockService.KEY_LOCKED_PACKAGES)
            secretPhotoUri = secureStore.get(AppLockService.KEY_PHOTO_URI)
        } catch (error: IllegalStateException) {
            Toast.makeText(this, error.message, Toast.LENGTH_LONG).show()
        }
        pendingUnlockPackage = intent.getStringExtra(AppLockService.EXTRA_PACKAGE).orEmpty()
        renderDashboard()
        window.decorView.post { handleAuthenticationIntent(intent) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        pendingUnlockPackage = intent.getStringExtra(AppLockService.EXTRA_PACKAGE).orEmpty()
        window.decorView.post { handleAuthenticationIntent(intent) }
    }

    override fun onResume() {
        super.onResume()
        if (::permissionStatus.isInitialized) updatePermissionStatus()
        if (::protectionStatus.isInitialized) updateProtectionStatus()
        if (::appList.isInitialized) renderAppList()
        startGuardIfReady()
    }

    override fun onDestroy() {
        speechRecognizer?.destroy()
        speechRecognizer = null
        super.onDestroy()
    }

    @Deprecated("Use the platform document picker result callback")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == PHOTO_PICK_REQUEST && resultCode == RESULT_OK) {
            val uri = data?.data ?: return
            try {
                contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION,
                )
                secretPhotoUri = uri.toString()
                secureStore.put(AppLockService.KEY_PHOTO_URI, secretPhotoUri)
                secureStore.put(AppLockService.KEY_PHOTO_X, "")
                secureStore.put(AppLockService.KEY_PHOTO_Y, "")
                renderPhotoPreview()
                toast("المس النقطة السرية في صورتك")
            } catch (error: Exception) {
                toast("تعذّر حفظ الصورة: ${error.localizedMessage}")
            }
        }
    }

    private fun renderDashboard() {
        val scroll = ScrollView(this).apply {
            setBackgroundColor(BG)
            isFillViewport = true
        }
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(18), dp(20), dp(34))
            layoutDirection = View.LAYOUT_DIRECTION_RTL
        }
        scroll.addView(page)

        page.addView(text("◈  دِرع الهلال", 27f, CYAN, true), fullWidth())
        page.addView(text("حماية تطبيقاتك على هذا الجهاز", 14f, MUTED), fullWidth())

        val hero = card().apply { gravity = Gravity.CENTER }
        val shield = TextView(this).apply {
            text = "⬟"
            textSize = 62f
            gravity = Gravity.CENTER
            setTextColor(CYAN)
            setShadowLayer(dp(22).toFloat(), 0f, 0f, BLUE)
        }
        hero.addView(shield, fullWidth())
        hero.addView(text("01001000 01101001 01101100 01100001 01101100", 10f, "#60D8F4").apply {
            typeface = Typeface.MONOSPACE
            gravity = Gravity.CENTER
        }, fullWidth())
        page.addView(hero, verticalMargin(12))

        val permissions = card()
        permissions.addView(sectionTitle("الصلاحيات المطلوبة"))
        permissions.addView(text(
            "يستخدم الهلال إذن الوصول للاستخدام لمعرفة التطبيق المفتوح، وإذن الظهور فوق التطبيقات لعرض شاشة القفل التي طلبتها.",
            13f,
            MUTED,
        ), fullWidth())
        permissionStatus = text("", 13f, "#D5E8F4", true)
        permissions.addView(permissionStatus, verticalMargin(8))
        permissions.addView(actionButton("منح صلاحية الوصول للاستخدام") {
            startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
        }, verticalMargin(6))
        permissions.addView(actionButton("السماح بالظهور فوق التطبيقات") {
            startActivity(
                Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:$packageName"),
                ),
            )
        }, verticalMargin(6))
        protectionStatus = text("", 14f, CYAN, true)
        permissions.addView(protectionStatus, verticalMargin(10))
        protectionButton = actionButton("") { toggleProtection() }
        permissions.addView(protectionButton, verticalMargin(6))
        page.addView(permissions, verticalMargin(12))

        val appsCard = card()
        appsCard.addView(sectionTitle("التطبيقات المثبتة"))
        appsCard.addView(text("اختر التطبيقات التي تريد قفلها. يعمل القفل عند انتقالك إلى التطبيق المحدد.", 13f, MUTED), fullWidth())
        appSearch = EditText(this).apply {
            hint = "ابحث عن تطبيق"
            setSingleLine(true)
            setTextColor(Color.WHITE)
            setHintTextColor(MUTED)
            textSize = 14f
            background = rounded("#0A2031", "#244964")
            setPadding(dp(12), dp(10), dp(12), dp(10))
        }
        appsCard.addView(appSearch, verticalMargin(10))
        appList = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        appsCard.addView(appList, fullWidth())
        page.addView(appsCard, verticalMargin(12))

        val methodsCard = card()
        methodsCard.addView(sectionTitle("طرق فتح القفل"))
        methodsCard.addView(text("احفظ طريقة واحدة أو أكثر. لا تُرسل بيانات فتح القفل إلى أي خادم.", 13f, MUTED), fullWidth())
        pinField = EditText(this).apply {
            hint = "رمز سري من 4 إلى 8 أرقام"
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
            setSingleLine(true)
            setTextColor(Color.WHITE)
            setHintTextColor(MUTED)
            setPadding(dp(12), dp(9), dp(12), dp(9))
            background = rounded("#0A2031", "#244964")
            setText(secureStore.get(AppLockService.KEY_PIN))
        }
        methodsCard.addView(pinField, verticalMargin(10))
        methodsCard.addView(actionButton("حفظ الرمز السري") {
            val pin = pinField.text.toString()
            if (pin.length !in 4..8 || pin.any { !it.isDigit() }) {
                toast("أدخل رمزًا مكوّنًا من 4 إلى 8 أرقام")
            } else saveSecret(AppLockService.KEY_PIN, pin, "تم حفظ الرمز على هذا الجهاز")
        }, verticalMargin(5))
        methodsCard.addView(actionButton("اختبار بصمة الإصبع أو الوجه") {
            authenticateBiometric(saveOnSuccess = false)
        }, verticalMargin(5))

        phraseField = EditText(this).apply {
            hint = "عبارة فتح صوتية باللغة العربية"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            setSingleLine(true)
            setTextColor(Color.WHITE)
            setHintTextColor(MUTED)
            setPadding(dp(12), dp(9), dp(12), dp(9))
            background = rounded("#0A2031", "#244964")
            setText(secureStore.get(AppLockService.KEY_PHRASE))
        }
        methodsCard.addView(phraseField, verticalMargin(10))
        methodsCard.addView(actionButton("حفظ عبارة الفتح الصوتية") {
            val phrase = phraseField.text.toString().trim()
            if (phrase.length < 3) toast("اكتب عبارة من ثلاثة أحرف على الأقل")
            else saveSecret(AppLockService.KEY_PHRASE, phrase, "تم حفظ عبارة الفتح على هذا الجهاز")
        }, verticalMargin(4))
        methodsCard.addView(actionButton("اختبار عبارة الفتح بالصوت") {
            startVoiceAuthentication(saveOnSuccess = false)
        }, verticalMargin(5))
        methodsCard.addView(text(
            "ملاحظة: فتح الصوت يطابق العبارة المنطوقة باستخدام التعرّف على الكلام بالجهاز، وليس تحققًا بيومتريًا من هوية المتحدث. استخدم الرمز أو البصمة/الوجه للحماية الأقوى.",
            12f,
            "#D1AF70",
        ), verticalMargin(8))
        page.addView(methodsCard, verticalMargin(12))

        val photoCard = card()
        photoCard.addView(sectionTitle("الصورة السرية"))
        photoCard.addView(text("اختر صورة ثم المس النقطة التي ستتذكرها. ستظهر الصورة على شاشة القفل.", 13f, MUTED), fullWidth())
        photoPreview = ImageView(this).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            contentDescription = "معاينة الصورة السرية، المس لتعيين النقطة"
            background = rounded("#0A2031", "#244964")
            setOnTouchListener { view, event ->
                if (event.action == android.view.MotionEvent.ACTION_UP && view.width > 0 && view.height > 0) {
                    secureStore.put(AppLockService.KEY_PHOTO_X, (event.x / view.width).toString())
                    secureStore.put(AppLockService.KEY_PHOTO_Y, (event.y / view.height).toString())
                    toast("تم حفظ النقطة السرية")
                }
                true
            }
        }
        photoCard.addView(photoPreview, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            dp(190),
        ).apply {
            topMargin = dp(10)
        })
        renderPhotoPreview()
        photoCard.addView(actionButton("اختيار صورة سرية") {
            val pick = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "image/*"
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
            }
            startActivityForResult(pick, PHOTO_PICK_REQUEST)
        }, verticalMargin(8))
        page.addView(photoCard, verticalMargin(12))

        page.addView(text(
            "يحفظ التطبيق الرمز والعبارة ومعلومات الصورة مشفّرة بمفتاح Android Keystore. قد تختلف قيود التشغيل في الخلفية حسب الشركة المصنّعة للهاتف.",
            11f,
            MUTED,
        ), verticalMargin(10))

        setContentView(scroll)
        appSearch.addTextChangedListener(SimpleTextWatcher { renderAppList() })
        loadInstalledApps()
        updatePermissionStatus()
        updateProtectionStatus()
    }

    private fun handleAuthenticationIntent(intent: Intent?) {
        when (intent?.action) {
            AppLockService.ACTION_AUTH_BIOMETRIC -> authenticateBiometric(saveOnSuccess = false)
            AppLockService.ACTION_AUTH_VOICE -> startVoiceAuthentication(saveOnSuccess = false)
        }
    }

    private fun readPermissions(): Pair<Boolean, Boolean> {
        val appOps = getSystemService(APP_OPS_SERVICE) as AppOpsManager
        val usage = appOps.checkOpNoThrow(
            AppOpsManager.OPSTR_GET_USAGE_STATS,
            android.os.Process.myUid(),
            packageName,
        ) == AppOpsManager.MODE_ALLOWED
        val overlay = Settings.canDrawOverlays(this)
        return usage to overlay
    }

    private fun updatePermissionStatus() {
        val (usage, overlay) = readPermissions()
        permissionStatus.text = "الوصول للاستخدام: ${if (usage) "ممنوح ✓" else "غير ممنوح"}  •  الظهور فوق التطبيقات: ${if (overlay) "ممنوح ✓" else "غير ممنوح"}"
    }

    private fun updateProtectionStatus() {
        val ready = readPermissions().let { it.first && it.second }
        val enabled = secureStore.get(AppLockService.KEY_PROTECTION_ENABLED) == "true"
        protectionStatus.text = when {
            enabled && ready -> "الحالة: الحماية مفعّلة"
            enabled -> "الحالة: مفعّلة؛ أكمل منح الصلاحيتين"
            else -> "الحالة: متوقفة"
        }
        protectionButton.text = if (enabled) "إيقاف الحماية" else "تشغيل الحماية"
    }

    private fun toggleProtection() {
        val enabled = secureStore.get(AppLockService.KEY_PROTECTION_ENABLED) == "true"
        if (enabled) {
            secureStore.put(AppLockService.KEY_PROTECTION_ENABLED, "false")
            stopService(Intent(this, AppLockService::class.java))
            updateProtectionStatus()
            toast("تم إيقاف قفل التطبيقات")
            return
        }
        secureStore.put(AppLockService.KEY_PROTECTION_ENABLED, "true")
        val (usage, overlay) = readPermissions()
        if (!usage) {
            startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
        } else if (!overlay) {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        } else {
            startGuardIfReady()
            toast("تم تشغيل الحماية")
        }
        updateProtectionStatus()
    }

    private fun startGuardIfReady() {
        val (usage, overlay) = readPermissions()
        if (!usage || !overlay || secureStore.get(AppLockService.KEY_PROTECTION_ENABLED) != "true") return
        val intent = Intent(this, AppLockService::class.java)
        try {
            ContextCompat.startForegroundService(this, intent)
        } catch (error: Exception) {
            android.util.Log.e(TAG, "Cannot start app-lock service", error)
            toast("تعذّر تشغيل الحماية: ${error.localizedMessage}")
        }
    }

    private fun loadInstalledApps() {
        val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        installedApps = try {
            packageManager.queryIntentActivities(launcherIntent, PackageManager.MATCH_ALL)
                .asSequence()
                .map { it.activityInfo.applicationInfo }
                .filter { it.packageName != packageName }
                .distinctBy { it.packageName }
                .map { info ->
                    InstalledApp(
                        packageName = info.packageName,
                        title = packageManager.getApplicationLabel(info).toString(),
                        icon = packageManager.getApplicationIcon(info),
                        isSystem = info.flags and ApplicationInfo.FLAG_SYSTEM != 0,
                    )
                }
                .sortedWith(compareBy<InstalledApp>({ it.isSystem }, { it.title.lowercase(Locale.ROOT) }))
                .toList()
        } catch (error: SecurityException) {
            android.util.Log.e(TAG, "Cannot query launcher applications", error)
            toast("لم يسمح النظام بعرض قائمة التطبيقات")
            emptyList()
        }
        renderAppList()
    }

    private fun renderAppList() {
        if (!::appList.isInitialized || !::appSearch.isInitialized) return
        appList.removeAllViews()
        val filter = appSearch.text?.toString()?.trim().orEmpty().lowercase(Locale.ROOT)
        val visibleApps = installedApps.filter {
            it.title.lowercase(Locale.ROOT).contains(filter) ||
                it.packageName.lowercase(Locale.ROOT).contains(filter)
        }
        if (visibleApps.isEmpty()) {
            appList.addView(text("لا توجد تطبيقات مطابقة", 13f, MUTED), fullWidth())
            return
        }
        visibleApps.forEach { app ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                layoutDirection = View.LAYOUT_DIRECTION_RTL
                setPadding(dp(6), dp(5), dp(6), dp(5))
            }
            val icon = ImageView(this).apply {
                setImageDrawable(app.icon)
                contentDescription = null
            }
            row.addView(icon, LinearLayout.LayoutParams(dp(42), dp(42)))
            val name = TextView(this).apply {
                text = app.title
                textSize = 14f
                setTextColor(Color.WHITE)
                setPadding(dp(10), 0, dp(8), 0)
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
            }
            row.addView(name, LinearLayout.LayoutParams(0, -2, 1f))
            val toggle = CheckBox(this).apply {
                buttonTintList = android.content.res.ColorStateList.valueOf(CYAN)
                isChecked = app.packageName in selectedPackages
                contentDescription = "قفل ${app.title}"
                setOnCheckedChangeListener { _, checked ->
                    if (checked) selectedPackages.add(app.packageName)
                    else selectedPackages.remove(app.packageName)
                    persistLockedPackages()
                }
            }
            row.addView(toggle)
            appList.addView(row, fullWidth())
            val divider = View(this).apply { setBackgroundColor(Color.rgb(27, 55, 75)) }
            appList.addView(divider, LinearLayout.LayoutParams(-1, dp(1)))
        }
    }

    private fun persistLockedPackages() {
        try {
            secureStore.putSet(AppLockService.KEY_LOCKED_PACKAGES, selectedPackages)
            startGuardIfReady()
        } catch (error: IllegalStateException) {
            toast("تعذّر حفظ قائمة التطبيقات: ${error.localizedMessage}")
        }
    }

    private fun authenticateBiometric(saveOnSuccess: Boolean) {
        val availability = BiometricManager.from(this).canAuthenticate(
            BiometricManager.Authenticators.BIOMETRIC_WEAK or
                BiometricManager.Authenticators.DEVICE_CREDENTIAL,
        )
        if (availability != BiometricManager.BIOMETRIC_SUCCESS) {
            toast("لا تتوفر بصمة أو قفل شاشة آمن على هذا الجهاز")
            return
        }
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle(if (saveOnSuccess) "تأكيد الهوية" else "فتح القفل")
            .setSubtitle("استخدم بصمة الإصبع أو الوجه أو قفل الجهاز")
            .setAllowedAuthenticators(
                BiometricManager.Authenticators.BIOMETRIC_WEAK or
                    BiometricManager.Authenticators.DEVICE_CREDENTIAL,
            )
            .build()
        val prompt = BiometricPrompt(
            this,
            ContextCompat.getMainExecutor(this),
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    super.onAuthenticationSucceeded(result)
                    if (saveOnSuccess) toast("تم التحقق من البصمة")
                    else completeUnlock()
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    super.onAuthenticationError(errorCode, errString)
                    toast(errString.toString())
                }
            },
        )
        prompt.authenticate(info)
    }

    private fun startVoiceAuthentication(saveOnSuccess: Boolean) {
        if (secureStore.get(AppLockService.KEY_PHRASE).isBlank()) {
            toast("احفظ عبارة فتح صوتية أولاً")
            return
        }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), MICROPHONE_REQUEST)
            toast("اسمح باستخدام الميكروفون ثم أعد المحاولة")
            return
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            !SpeechRecognizer.isOnDeviceRecognitionAvailable(this)
        ) {
            toast("يتطلب فتح الصوت Android 12 وخدمة تعرّف محلية على الجهاز")
            return
        }
        speechRecognizer?.destroy()
        speechRecognizer = SpeechRecognizer.createOnDeviceSpeechRecognizer(this)
        val dialog = AlertDialog.Builder(this)
            .setTitle("عبارة الفتح الصوتية")
            .setMessage("قل العبارة التي حفظتها بوضوح. تتم مطابقة الكلمات على الجهاز عند توفر ذلك.")
            .setNegativeButton("إلغاء") { _, _ ->
                speechRecognizer?.cancel()
                speechRecognizer?.destroy()
                speechRecognizer = null
            }
            .create()
        dialog.show()
        speechRecognizer?.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) = Unit
            override fun onBeginningOfSpeech() = Unit
            override fun onRmsChanged(rmsdB: Float) = Unit
            override fun onBufferReceived(buffer: ByteArray?) = Unit
            override fun onEndOfSpeech() = Unit

            override fun onError(error: Int) {
                dialog.dismiss()
                speechRecognizer?.destroy()
                speechRecognizer = null
                toast("تعذّر التعرّف على العبارة الصوتية")
            }

            override fun onResults(results: Bundle?) {
                val spoken = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    .orEmpty()
                    .map(::normalizePhrase)
                val expected = normalizePhrase(secureStore.get(AppLockService.KEY_PHRASE))
                dialog.dismiss()
                speechRecognizer?.destroy()
                speechRecognizer = null
                if (expected.isNotEmpty() && spoken.any { it == expected }) {
                    if (saveOnSuccess) toast("تم التحقق من العبارة")
                    else completeUnlock()
                } else {
                    toast("العبارة المنطوقة غير مطابقة")
                }
            }

            override fun onPartialResults(partialResults: Bundle?) = Unit
            override fun onEvent(eventType: Int, params: Bundle?) = Unit
        })
        val request = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ar")
            putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)
        }
        speechRecognizer?.startListening(request)
    }

    private fun normalizePhrase(value: String): String =
        Normalizer.normalize(value, Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}"), "")
            .replace(Regex("[^\\p{L}\\p{N}]"), "")
            .lowercase(Locale.ROOT)

    private fun completeUnlock() {
        val target = pendingUnlockPackage
        if (target.isBlank()) {
            toast("تم التحقق بنجاح")
            return
        }
        try {
            val unlock = Intent(this, AppLockService::class.java).apply {
                action = AppLockService.ACTION_UNLOCK
                putExtra(AppLockService.EXTRA_PACKAGE, target)
            }
            ContextCompat.startForegroundService(this, unlock)
            moveTaskToBack(true)
        } catch (error: Exception) {
            android.util.Log.e(TAG, "Could not return to the unlocked app", error)
            toast("تم التحقق، لكن تعذّر إكمال فتح التطبيق")
        }
    }

    private fun renderPhotoPreview() {
        if (!::photoPreview.isInitialized) return
        if (secretPhotoUri.isBlank()) {
            photoPreview.setImageDrawable(null)
            photoPreview.contentDescription = "لم تختر صورة سرية بعد"
            return
        }
        try {
            photoPreview.setImageURI(Uri.parse(secretPhotoUri))
            photoPreview.contentDescription = "معاينة الصورة السرية، المس لتعيين النقطة"
        } catch (error: SecurityException) {
            toast("لم يعد بالإمكان الوصول إلى الصورة. اخترها مرة أخرى.")
        }
    }

    private fun saveSecret(key: String, value: String, message: String) {
        try {
            secureStore.put(key, value)
            toast(message)
        } catch (error: IllegalStateException) {
            toast("تعذّر الحفظ: ${error.localizedMessage}")
        }
    }

    private fun sectionTitle(title: String) = text(title, 18f, CYAN, true).apply {
        setPadding(0, 0, 0, dp(8))
    }

    private fun card() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(16), dp(16), dp(16), dp(16))
        background = rounded("#0E2234", "#1D4762")
    }

    private fun actionButton(title: String, onClick: () -> Unit) = Button(this).apply {
        text = title
        textSize = 14f
        setTextColor(Color.WHITE)
        background = rounded("#124F79", "#2AB9E7")
        setOnClickListener { onClick() }
    }

    private fun text(value: String, size: Float, color: String, bold: Boolean = false) =
        TextView(this).apply {
            text = value
            textSize = size
            setTextColor(Color.parseColor(color))
            if (bold) setTypeface(typeface, Typeface.BOLD)
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(4), 0, dp(4))
        }

    private fun text(value: String, size: Float, color: Int, bold: Boolean = false) =
        TextView(this).apply {
            text = value
            textSize = size
            setTextColor(color)
            if (bold) setTypeface(typeface, Typeface.BOLD)
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(4), 0, dp(4))
        }

    private fun rounded(fill: String, stroke: String) = GradientDrawable().apply {
        setColor(Color.parseColor(fill))
        setStroke(dp(1), Color.parseColor(stroke))
        cornerRadius = dp(15).toFloat()
    }

    private fun fullWidth() = LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT,
        ViewGroup.LayoutParams.WRAP_CONTENT,
    )

    private fun verticalMargin(top: Int) = fullWidth().apply { topMargin = dp(top) }
    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
    private fun toast(value: String) = Toast.makeText(this, value, Toast.LENGTH_LONG).show()

    private data class InstalledApp(
        val packageName: String,
        val title: String,
        val icon: android.graphics.drawable.Drawable,
        val isSystem: Boolean,
    )

    private class SimpleTextWatcher(private val changed: () -> Unit) : android.text.TextWatcher {
        override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
        override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = changed()
        override fun afterTextChanged(s: android.text.Editable?) = Unit
    }

    private companion object {
        const val TAG = "HilalAppLock"
        const val PHOTO_PICK_REQUEST = 1401
        const val MICROPHONE_REQUEST = 1402
        const val BG = 0xFF071522.toInt()
        const val BLUE = 0xFF168EF0.toInt()
        const val CYAN = 0xFF62DDF7.toInt()
        const val MUTED = 0xFF9AB0C0.toInt()
    }
}
