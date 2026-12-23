package com.hilal.applocknative

import android.app.AlertDialog
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.fragment.app.FragmentActivity
import java.text.Normalizer
import java.util.Locale

internal class VoicePhraseAuthenticator(private val activity: FragmentActivity) {
    private var recognizer: SpeechRecognizer? = null
    private var dialog: AlertDialog? = null

    fun isAvailable(): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            SpeechRecognizer.isOnDeviceRecognitionAvailable(activity)

    fun listen(
        expectedPhrase: String,
        onMatch: () -> Unit,
        onFailure: (String) -> Unit,
    ) {
        if (!isAvailable()) {
            onFailure("يتطلب فتح الصوت Android 12 وخدمة تعرّف محلية على الجهاز")
            return
        }
        cancel()
        recognizer = SpeechRecognizer.createOnDeviceSpeechRecognizer(activity)
        dialog = AlertDialog.Builder(activity)
            .setTitle("عبارة الفتح الصوتية")
            .setMessage("قل العبارة التي حفظتها بوضوح. تتم مطابقة الكلمات على الجهاز عند توفر ذلك.")
            .setNegativeButton("إلغاء") { _, _ -> cancel() }
            .create()
            .also(AlertDialog::show)

        recognizer?.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) = Unit
            override fun onBeginningOfSpeech() = Unit
            override fun onRmsChanged(rmsdB: Float) = Unit
            override fun onBufferReceived(buffer: ByteArray?) = Unit
            override fun onEndOfSpeech() = Unit

            override fun onError(error: Int) {
                finish()
                onFailure("تعذّر التعرّف على العبارة الصوتية")
            }

            override fun onResults(results: Bundle?) {
                val spokenPhrases = results
                    ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    .orEmpty()
                    .map(::normalize)
                finish()
                if (normalize(expectedPhrase).let { expected ->
                        expected.isNotEmpty() && spokenPhrases.any { it == expected }
                    }
                ) {
                    onMatch()
                } else {
                    onFailure("العبارة المنطوقة غير مطابقة")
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
        recognizer?.startListening(request)
    }

    fun cancel() {
        recognizer?.cancel()
        finish()
    }

    private fun finish() {
        dialog?.dismiss()
        dialog = null
        recognizer?.destroy()
        recognizer = null
    }

    private fun normalize(value: String): String =
        Normalizer.normalize(value, Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}"), "")
            .replace(Regex("[^\\p{L}\\p{N}]"), "")
            .lowercase(Locale.ROOT)
}
