package com.hilal.applocknative

import android.Manifest
import android.app.AppOpsManager
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.widget.Toast
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity

class MainActivity : FragmentActivity() {
    private lateinit var settings: SecureStore
    private lateinit var settingsScreen: HilalSettingsScreen
    private lateinit var voiceAuthenticator: VoicePhraseAuthenticator
    private val selectedPackages = linkedSetOf<String>()
    private var pendingUnlockPackage = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        settings = SecureStore(this)
        voiceAuthenticator = VoicePhraseAuthenticator(this)
        try {
            selectedPackages += settings.getSet(AppLockService.KEY_LOCKED_PACKAGES)
        } catch (error: IllegalStateException) {
            toast(error.message ?: "تعذّرت قراءة الإعدادات المحمية")
        }
        pendingUnlockPackage = intent.getStringExtra(AppLockService.EXTRA_PACKAGE).orEmpty()
        showSettings()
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
        if (::settingsScreen.isInitialized) {
            refreshScreen()
            loadInstalledApps()
        }
        startGuardIfReady()
    }

    override fun onDestroy() {
        if (::voiceAuthenticator.isInitialized) voiceAuthenticator.cancel()
        super.onDestroy()
    }

    @Suppress("DEPRECATION")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != PHOTO_PICK_REQUEST || resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        try {
            contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            settings.put(AppLockService.KEY_PHOTO_URI, uri.toString())
            settings.put(AppLockService.KEY_PHOTO_X, "")
            settings.put(AppLockService.KEY_PHOTO_Y, "")
            settingsScreen.showPhoto(uri.toString())
            toast("المس النقطة السرية في صورتك")
        } catch (error: Exception) {
            toast("تعذّر حفظ الصورة: ${error.localizedMessage}")
        }
    }

    private fun showSettings() {
        settingsScreen = HilalSettingsScreen(
            activity = this,
            settings = settings,
            callbacks = object : HilalSettingsScreen.Callbacks {
                override val openUsageSettings = {
                    startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
                }
                override val openOverlaySettings = {
                    startActivity(
                        Intent(
                            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                            Uri.parse("package:$packageName"),
                        ),
                    )
                }
                override val toggleProtection = { this@MainActivity.toggleProtection() }
                override val testBiometric = { authenticateBiometric(saveOnSuccess = false) }
                override val testVoice = { startVoiceAuthentication(saveOnSuccess = false) }
                override val choosePhoto: () -> Unit = { this@MainActivity.choosePhoto() }

                override fun appsChanged(selected: Set<String>) = persistLockedPackages(selected)

                override fun savePin(value: String) = this@MainActivity.savePin(value)

                override fun saveVoicePhrase(value: String) = this@MainActivity.saveVoicePhrase(value)

                override fun savePhotoPoint(x: Float, y: Float) = savePhotoPointInSettings(x, y)

                override fun showMessage(message: String) = toast(message)
            },
        )
        setContentView(settingsScreen.view)
        refreshScreen()
        loadInstalledApps()
    }

    private fun refreshScreen() {
        val (usage, overlay) = readPermissions()
        val enabled = settings.get(AppLockService.KEY_PROTECTION_ENABLED) == "true"
        settingsScreen.updatePermissions(usage, overlay)
        settingsScreen.updateProtection(enabled, usage && overlay)
    }

    private fun readPermissions(): Pair<Boolean, Boolean> {
        val appOps = getSystemService(APP_OPS_SERVICE) as AppOpsManager
        val usage = appOps.checkOpNoThrow(
            AppOpsManager.OPSTR_GET_USAGE_STATS,
            android.os.Process.myUid(),
            packageName,
        ) == AppOpsManager.MODE_ALLOWED
        return usage to Settings.canDrawOverlays(this)
    }

    private fun toggleProtection() {
        val enabled = settings.get(AppLockService.KEY_PROTECTION_ENABLED) == "true"
        if (enabled) {
            settings.put(AppLockService.KEY_PROTECTION_ENABLED, "false")
            stopService(Intent(this, AppLockService::class.java))
            refreshScreen()
            toast("تم إيقاف قفل التطبيقات")
            return
        }

        settings.put(AppLockService.KEY_PROTECTION_ENABLED, "true")
        val (usage, overlay) = readPermissions()
        when {
            !usage -> startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
            !overlay -> startActivity(
                Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")),
            )
            else -> {
                startGuardIfReady()
                toast("تم تشغيل الحماية")
            }
        }
        refreshScreen()
    }

    private fun startGuardIfReady() {
        val (usage, overlay) = readPermissions()
        if (!usage || !overlay || settings.get(AppLockService.KEY_PROTECTION_ENABLED) != "true") return
        try {
            ContextCompat.startForegroundService(this, Intent(this, AppLockService::class.java))
        } catch (error: Exception) {
            android.util.Log.e(TAG, "Cannot start app-lock service", error)
            toast("تعذّر تشغيل الحماية: ${error.localizedMessage}")
        }
    }

    private fun loadInstalledApps() {
        val apps = try {
            LaunchableAppRepository(this).load()
        } catch (error: SecurityException) {
            android.util.Log.e(TAG, "Cannot query launcher applications", error)
            toast("لم يسمح النظام بعرض قائمة التطبيقات")
            emptyList()
        }
        settingsScreen.showApps(apps, selectedPackages)
    }

    private fun persistLockedPackages(selected: Set<String>) {
        try {
            settings.putSet(AppLockService.KEY_LOCKED_PACKAGES, selected)
            selectedPackages.clear()
            selectedPackages.addAll(selected)
            startGuardIfReady()
        } catch (error: IllegalStateException) {
            toast("تعذّر حفظ قائمة التطبيقات: ${error.localizedMessage}")
        }
    }

    private fun savePin(value: String) {
        if (value.length !in 4..8 || value.any { !it.isDigit() }) {
            toast("أدخل رمزًا مكوّنًا من 4 إلى 8 أرقام")
            return
        }
        saveSecret(AppLockService.KEY_PIN, value, "تم حفظ الرمز على هذا الجهاز")
    }

    private fun saveVoicePhrase(value: String) {
        val phrase = value.trim()
        if (phrase.length < 3) {
            toast("اكتب عبارة من ثلاثة أحرف على الأقل")
            return
        }
        saveSecret(AppLockService.KEY_PHRASE, phrase, "تم حفظ عبارة الفتح على هذا الجهاز")
    }

    private fun savePhotoPointInSettings(x: Float, y: Float) {
        try {
            settings.put(AppLockService.KEY_PHOTO_X, x.toString())
            settings.put(AppLockService.KEY_PHOTO_Y, y.toString())
            toast("تم حفظ النقطة السرية")
        } catch (error: IllegalStateException) {
            toast("تعذّر حفظ النقطة: ${error.localizedMessage}")
        }
    }

    private fun choosePhoto() {
        val picker = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "image/*"
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        }
        startActivityForResult(picker, PHOTO_PICK_REQUEST)
    }

    private fun handleAuthenticationIntent(intent: Intent?) {
        when (intent?.action) {
            AppLockService.ACTION_AUTH_BIOMETRIC -> authenticateBiometric(saveOnSuccess = false)
            AppLockService.ACTION_AUTH_VOICE -> startVoiceAuthentication(saveOnSuccess = false)
        }
    }

    private fun authenticateBiometric(saveOnSuccess: Boolean) {
        val authenticators = BiometricManager.Authenticators.BIOMETRIC_WEAK or
            BiometricManager.Authenticators.DEVICE_CREDENTIAL
        if (BiometricManager.from(this).canAuthenticate(authenticators) != BiometricManager.BIOMETRIC_SUCCESS) {
            toast("لا تتوفر بصمة أو قفل شاشة آمن على هذا الجهاز")
            return
        }

        val prompt = BiometricPrompt.PromptInfo.Builder()
            .setTitle(if (saveOnSuccess) "تأكيد الهوية" else "فتح القفل")
            .setSubtitle("تحقق بوجه أو بصمة مسجلين على الهاتف")
            .setAllowedAuthenticators(authenticators)
            .build()
        BiometricPrompt(
            this,
            ContextCompat.getMainExecutor(this),
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    super.onAuthenticationSucceeded(result)
                    if (saveOnSuccess) toast("تم التحقق من البصمة") else completeUnlock()
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    super.onAuthenticationError(errorCode, errString)
                    toast(errString.toString())
                }
            },
        ).authenticate(prompt)
    }

    private fun startVoiceAuthentication(saveOnSuccess: Boolean) {
        val phrase = settings.get(AppLockService.KEY_PHRASE)
        if (phrase.isBlank()) {
            toast("احفظ عبارة فتح صوتية أولاً")
            return
        }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), MICROPHONE_REQUEST)
            toast("اسمح باستخدام الميكروفون ثم أعد المحاولة")
            return
        }
        voiceAuthenticator.listen(
            expectedPhrase = phrase,
            onMatch = {
                if (saveOnSuccess) toast("تم التحقق من العبارة") else completeUnlock()
            },
            onFailure = ::toast,
        )
    }

    private fun completeUnlock() {
        val target = pendingUnlockPackage
        if (target.isBlank()) {
            toast("تم التحقق بنجاح")
            return
        }
        toast("تم التنفيذ")
        try {
            val intent = Intent(this, AppLockService::class.java).apply {
                action = AppLockService.ACTION_UNLOCK
                putExtra(AppLockService.EXTRA_PACKAGE, target)
            }
            ContextCompat.startForegroundService(this, intent)
            moveTaskToBack(true)
        } catch (error: Exception) {
            android.util.Log.e(TAG, "Could not return to the unlocked app", error)
            toast("تعذّر إكمال فتح التطبيق: ${error.localizedMessage}")
        }
    }

    private fun saveSecret(key: String, value: String, message: String) {
        try {
            settings.put(key, value)
            toast(message)
        } catch (error: IllegalStateException) {
            toast("تعذّر الحفظ: ${error.localizedMessage}")
        }
    }

    private fun toast(value: String) = Toast.makeText(this, value, Toast.LENGTH_LONG).show()

    private companion object {
        const val TAG = "HilalAppLock"
        const val PHOTO_PICK_REQUEST = 1401
        const val MICROPHONE_REQUEST = 1402
    }
}
