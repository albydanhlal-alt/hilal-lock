package com.hilal.applocknative

import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.text.TextUtils
import android.text.TextWatcher
import android.text.Editable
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
import androidx.fragment.app.FragmentActivity
import java.util.Locale

internal class HilalSettingsScreen(
    private val activity: FragmentActivity,
    private val settings: SecureStore,
    private val callbacks: Callbacks,
) {
    val view: ScrollView

    private lateinit var permissionStatus: TextView
    private lateinit var protectionStatus: TextView
    private lateinit var protectionButton: Button
    private lateinit var appList: LinearLayout
    private lateinit var appSearch: EditText
    private lateinit var pinField: EditText
    private lateinit var phraseField: EditText
    private lateinit var photoPreview: ImageView
    private var installedApps: List<LaunchableApp> = emptyList()
    private var selectedPackages: Set<String> = emptySet()
    private var secretPhotoUri = settings.get(AppLockService.KEY_PHOTO_URI)

    init {
        view = build()
    }

    fun updatePermissions(usageAccess: Boolean, overlay: Boolean) {
        permissionStatus.text =
            "الوصول للاستخدام: ${granted(usageAccess)}  •  الظهور فوق التطبيقات: ${granted(overlay)}"
    }

    fun updateProtection(enabled: Boolean, permissionsReady: Boolean) {
        protectionStatus.text = when {
            enabled && permissionsReady -> "الحالة: الحماية مفعّلة"
            enabled -> "الحالة: مفعّلة؛ أكمل منح الصلاحيتين"
            else -> "الحالة: متوقفة"
        }
        protectionButton.text = if (enabled) "إيقاف الحماية" else "تشغيل الحماية"
    }

    fun showApps(apps: List<LaunchableApp>, selected: Set<String>) {
        installedApps = apps
        selectedPackages = selected
        renderAppList()
    }

    fun showPhoto(uri: String) {
        secretPhotoUri = uri
        if (uri.isBlank()) {
            photoPreview.setImageDrawable(null)
            photoPreview.contentDescription = "لم تختر صورة سرية بعد"
            return
        }
        try {
            photoPreview.setImageURI(Uri.parse(uri))
            photoPreview.contentDescription = "معاينة الصورة السرية، المس لتعيين النقطة"
        } catch (error: SecurityException) {
            callbacks.showMessage("لم يعد بالإمكان الوصول إلى الصورة. اخترها مرة أخرى.")
        }
    }

    private fun build(): ScrollView {
        val scroll = ScrollView(activity).apply {
            setBackgroundColor(BG)
            isFillViewport = true
        }
        val page = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(18), dp(20), dp(34))
            layoutDirection = View.LAYOUT_DIRECTION_RTL
        }
        scroll.addView(page)

        page.addView(text("◈  دِرع الهلال", 27f, CYAN, true), fullWidth())
        page.addView(text("حماية تطبيقاتك على هذا الجهاز", 14f, MUTED), fullWidth())

        val hero = card().apply { gravity = Gravity.CENTER }
        hero.addView(TextView(activity).apply {
            text = "⬟"
            textSize = 62f
            gravity = Gravity.CENTER
            setTextColor(CYAN)
            setShadowLayer(dp(22).toFloat(), 0f, 0f, BLUE)
        }, fullWidth())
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
        permissions.addView(actionButton("منح صلاحية الوصول للاستخدام", callbacks.openUsageSettings), verticalMargin(6))
        permissions.addView(actionButton("السماح بالظهور فوق التطبيقات", callbacks.openOverlaySettings), verticalMargin(6))
        protectionStatus = text("", 14f, CYAN, true)
        permissions.addView(protectionStatus, verticalMargin(10))
        protectionButton = actionButton("", callbacks.toggleProtection)
        permissions.addView(protectionButton, verticalMargin(6))
        page.addView(permissions, verticalMargin(12))

        page.addView(buildAppsCard(), verticalMargin(12))
        page.addView(buildUnlockMethodsCard(), verticalMargin(12))
        page.addView(buildPhotoCard(), verticalMargin(12))
        page.addView(text(
            "يحفظ التطبيق الرمز والعبارة ومعلومات الصورة مشفّرة بمفتاح Android Keystore. قد تختلف قيود التشغيل في الخلفية حسب الشركة المصنّعة للهاتف.",
            11f,
            MUTED,
        ), verticalMargin(10))
        return scroll
    }

    private fun buildAppsCard() = card().apply {
        addView(sectionTitle("التطبيقات المثبتة"))
        addView(text("اختر التطبيقات التي تريد قفلها. يعمل القفل عند انتقالك إلى التطبيق المحدد.", 13f, MUTED), fullWidth())
        appSearch = EditText(activity).apply {
            hint = "ابحث عن تطبيق"
            setSingleLine(true)
            setTextColor(Color.WHITE)
            setHintTextColor(MUTED)
            textSize = 14f
            background = rounded("#0A2031", "#244964")
            setPadding(dp(12), dp(10), dp(12), dp(10))
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = renderAppList()
                override fun afterTextChanged(s: Editable?) = Unit
            })
        }
        addView(appSearch, verticalMargin(10))
        appList = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        addView(appList, fullWidth())
    }

    private fun buildUnlockMethodsCard() = card().apply {
        addView(sectionTitle("طرق فتح القفل"))
        addView(text("احفظ طريقة واحدة أو أكثر. لا تُرسل بيانات فتح القفل إلى أي خادم.", 13f, MUTED), fullWidth())

        pinField = EditText(activity).apply {
            hint = "رمز سري من 4 إلى 8 أرقام"
            inputType = android.text.InputType.TYPE_CLASS_NUMBER or
                android.text.InputType.TYPE_NUMBER_VARIATION_PASSWORD
            setSingleLine(true)
            setTextColor(Color.WHITE)
            setHintTextColor(MUTED)
            setPadding(dp(12), dp(9), dp(12), dp(9))
            background = rounded("#0A2031", "#244964")
            setText(settings.get(AppLockService.KEY_PIN))
        }
        addView(pinField, verticalMargin(10))
        addView(actionButton("حفظ الرمز السري") {
            callbacks.savePin(pinField.text.toString())
        }, verticalMargin(5))
        addView(actionButton("اختبار بصمة الإصبع أو الوجه", callbacks.testBiometric), verticalMargin(5))

        phraseField = EditText(activity).apply {
            hint = "عبارة فتح صوتية باللغة العربية"
            inputType = android.text.InputType.TYPE_CLASS_TEXT or
                android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            setSingleLine(true)
            setTextColor(Color.WHITE)
            setHintTextColor(MUTED)
            setPadding(dp(12), dp(9), dp(12), dp(9))
            background = rounded("#0A2031", "#244964")
            setText(settings.get(AppLockService.KEY_PHRASE))
        }
        addView(phraseField, verticalMargin(10))
        addView(actionButton("حفظ عبارة الفتح الصوتية") {
            callbacks.saveVoicePhrase(phraseField.text.toString())
        }, verticalMargin(4))
        addView(actionButton("اختبار عبارة الفتح بالصوت", callbacks.testVoice), verticalMargin(5))
        addView(text(
            "ملاحظة: فتح الصوت يطابق العبارة المنطوقة باستخدام التعرّف على الكلام بالجهاز، وليس تحققًا بيومتريًا من هوية المتحدث. استخدم الرمز أو البصمة/الوجه للحماية الأقوى.",
            12f,
            "#D1AF70",
        ), verticalMargin(8))
    }

    private fun buildPhotoCard() = card().apply {
        addView(sectionTitle("الصورة السرية"))
        addView(text("اختر صورة ثم المس النقطة التي ستتذكرها. ستظهر الصورة على شاشة القفل.", 13f, MUTED), fullWidth())
        photoPreview = ImageView(activity).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            contentDescription = "معاينة الصورة السرية، المس لتعيين النقطة"
            background = rounded("#0A2031", "#244964")
            setOnTouchListener { touchedView, event ->
                if (event.action == android.view.MotionEvent.ACTION_UP &&
                    touchedView.width > 0 && touchedView.height > 0
                ) {
                    callbacks.savePhotoPoint(
                        event.x / touchedView.width,
                        event.y / touchedView.height,
                    )
                }
                true
            }
        }
        addView(photoPreview, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            dp(190),
        ).apply {
            topMargin = dp(10)
        })
        showPhoto(secretPhotoUri)
        addView(actionButton("اختيار صورة سرية", callbacks.choosePhoto), verticalMargin(8))
    }

    private fun renderAppList() {
        if (!::appList.isInitialized) return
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
            val row = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                layoutDirection = View.LAYOUT_DIRECTION_RTL
                setPadding(dp(6), dp(5), dp(6), dp(5))
            }
            row.addView(ImageView(activity).apply {
                setImageDrawable(app.icon)
                contentDescription = null
            }, LinearLayout.LayoutParams(dp(42), dp(42)))
            row.addView(TextView(activity).apply {
                text = app.title
                textSize = 14f
                setTextColor(Color.WHITE)
                setPadding(dp(10), 0, dp(8), 0)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            }, LinearLayout.LayoutParams(0, -2, 1f))
            row.addView(CheckBox(activity).apply {
                buttonTintList = android.content.res.ColorStateList.valueOf(CYAN)
                isChecked = app.packageName in selectedPackages
                contentDescription = "قفل ${app.title}"
                setOnCheckedChangeListener { _, checked ->
                    val updated = selectedPackages.toMutableSet()
                    if (checked) updated.add(app.packageName) else updated.remove(app.packageName)
                    selectedPackages = updated
                    callbacks.appsChanged(updated)
                }
            })
            appList.addView(row, fullWidth())
            appList.addView(View(activity).apply {
                setBackgroundColor(Color.rgb(27, 55, 75))
            }, LinearLayout.LayoutParams(-1, dp(1)))
        }
    }

    private fun sectionTitle(title: String) = text(title, 18f, CYAN, true).apply {
        setPadding(0, 0, 0, dp(8))
    }

    private fun card() = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(16), dp(16), dp(16), dp(16))
        background = rounded("#0E2234", "#1D4762")
    }

    private fun actionButton(title: String, onClick: () -> Unit) = Button(activity).apply {
        text = title
        textSize = 14f
        setTextColor(Color.WHITE)
        background = rounded("#124F79", "#2AB9E7")
        setOnClickListener { onClick() }
    }

    private fun text(value: String, size: Float, color: String, bold: Boolean = false) =
        TextView(activity).apply {
            text = value
            textSize = size
            setTextColor(Color.parseColor(color))
            if (bold) setTypeface(typeface, Typeface.BOLD)
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(4), 0, dp(4))
        }

    private fun text(value: String, size: Float, color: Int, bold: Boolean = false) =
        TextView(activity).apply {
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
    private fun dp(value: Int) = (value * activity.resources.displayMetrics.density).toInt()
    private fun granted(value: Boolean) = if (value) "ممنوح ✓" else "غير ممنوح"

    interface Callbacks {
        val openUsageSettings: () -> Unit
        val openOverlaySettings: () -> Unit
        val toggleProtection: () -> Unit
        val testBiometric: () -> Unit
        val testVoice: () -> Unit
        val choosePhoto: () -> Unit
        fun appsChanged(selectedPackages: Set<String>)
        fun savePin(value: String)
        fun saveVoicePhrase(value: String)
        fun savePhotoPoint(x: Float, y: Float)
        fun showMessage(message: String)
    }

    private companion object {
        const val BG = 0xFF071522.toInt()
        const val BLUE = 0xFF168EF0.toInt()
        const val CYAN = 0xFF62DDF7.toInt()
        const val MUTED = 0xFF9AB0C0.toInt()
    }
}
