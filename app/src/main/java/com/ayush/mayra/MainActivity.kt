package com.ayush.mayra

import android.Manifest.permission.*
import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.media.MediaPlayer
import android.net.Uri
import android.os.*
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.provider.Settings
import android.speech.*
import android.speech.tts.TextToSpeech
import android.telecom.TelecomManager
import android.view.Gravity
import android.widget.*
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Locale

class MainActivity : Activity() {
    private lateinit var log: TextView
    private lateinit var recognizer: SpeechRecognizer
    private lateinit var backup: TextToSpeech
    private var player: MediaPlayer? = null
    private val history = JSONArray()
    private var pending: JSONObject? = null
    private val ui = Handler(Looper.getMainLooper())
    private val prefs by lazy { getSharedPreferences("mayra", MODE_PRIVATE) }
    private val checkIn = Runnable { ask("(User kuch der se chup hai. Dost ki tarah khud baat shuru karo.)") }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(40, 80, 40, 40); setBackgroundColor(Color.rgb(3, 5, 28)) }
        fun button(label: String, run: () -> Unit) = Button(this).apply { text = label; setOnClickListener { run() }; box.addView(this) }
        fun field(name: String, label: String) = EditText(this).apply {
            hint = label; setText(prefs.getString(name, "")); setSingleLine(); inputType = 129; box.addView(this)
        }
        box.addView(TextView(this).apply { text = "Mayra AI"; textSize = 38f; gravity = Gravity.CENTER; setTextColor(Color.CYAN) })
        val ai = field("ai", "Claude API key")
        val el = field("el", "ElevenLabs API key")
        val vid = field("vid", "ElevenLabs Voice ID")
        button("Save keys") { prefs.edit().putString("ai", ai.text.toString().trim()).putString("el", el.text.toString().trim()).putString("vid", vid.text.toString().trim()).apply() }
        button("Message access do") { startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }
        button("🎙 Tap to Speak") { listen() }
        log = TextView(this).apply { textSize = 17f; setTextColor(Color.WHITE) }
        box.addView(log)
        setContentView(ScrollView(this).apply { addView(box) })

        requestPermissions(arrayOf(RECORD_AUDIO, CALL_PHONE, ANSWER_PHONE_CALLS, READ_CONTACTS), 1)
        backup = TextToSpeech(this) { backup.language = Locale("hi", "IN") }
        recognizer = SpeechRecognizer.createSpeechRecognizer(this)
        recognizer.setRecognitionListener(object : RecognitionListener {
            override fun onResults(r: Bundle) { r.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.let { heard(it) } }
            override fun onError(e: Int) { log.text = "Sunai nahi diya, dobara tap karo" }
            override fun onReadyForSpeech(p: Bundle?) { log.text = "Sun rahi hoon..." }
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(v: Float) {}
            override fun onBufferReceived(d: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onPartialResults(r: Bundle?) {}
            override fun onEvent(t: Int, p: Bundle?) {}
        })
    }

    private fun listen() {
        player?.release(); player = null; backup.stop(); ui.removeCallbacks(checkIn)
        recognizer.startListening(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "hi-IN"))
    }

    private fun heard(said: String) {
        val p = pending ?: return ask(said)
        pending = null
        val yes = said.lowercase().trim() in listOf("haan", "ha", "yes", "हां", "हाँ")
        if (yes) run(p) else speak("Theek hai, cancel kar diya")
    }

    private fun ask(said: String) {
        val inbox = Inbox.messages.joinToString("\n") { "${it.app} | ${it.from}: ${it.text}" }
        history.put(JSONObject().put("role", "user").put("content", "INBOX:\n$inbox\nUSER: $said"))
        while (history.length() > 11) history.remove(0)
        log.text = "Soch rahi hoon..."
        val ai = prefs.getString("ai", "")!!
        Thread {
            try {
                val r = Net.think(ai, history)
                runOnUiThread {
                    history.put(JSONObject().put("role", "assistant").put("content", r.toString()))
                    val action = r.optString("action")
                    if (action in listOf("call", "reply")) {
                        pending = r
                        speak("${if (action == "call") "Call karun" else "Bhejun: " + r.optString("text")}, ${r.optString("target")} ko? Mic dabakar haan bolo")
                    } else { speak(r.optString("say")); run(r) }
                }
            } catch (e: Exception) {
                runOnUiThread { history.remove(history.length() - 1); log.text = "Error: ${e.message}" }
            }
        }.start()
    }

    private fun run(r: JSONObject) {
        val target = r.optString("target"); val text = r.optString("text")
        try {
            when (r.optString("action")) {
                "open_app" -> {
                    val apps = packageManager.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
                    val app = apps.firstOrNull { target.isNotBlank() && it.loadLabel(packageManager).toString().contains(target, true) }
                    if (app == null) speak("App nahi mila") else startActivity(packageManager.getLaunchIntentForPackage(app.activityInfo.packageName)!!)
                }
                "call" -> {
                    val c = contentResolver.query(Phone.CONTENT_URI, arrayOf(Phone.NUMBER), "${Phone.DISPLAY_NAME} LIKE ?", arrayOf("%$target%"), null)
                    val number = c?.use { if (it.moveToFirst()) it.getString(0) else null }
                    if (number == null) speak("Contact nahi mila") else startActivity(Intent(Intent.ACTION_CALL, Uri.parse("tel:${Uri.encode(number)}")))
                }
                "reply" -> speak(if (Inbox.reply(this, target, text)) "Bhej diya" else "Is message pe reply nahi ho paya")
                "email" -> startActivity(Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:${Uri.encode(target)}?body=${Uri.encode(text)}")))
                "answer" -> (getSystemService(TELECOM_SERVICE) as TelecomManager).acceptRingingCall()
                "reject" -> (getSystemService(TELECOM_SERVICE) as TelecomManager).endCall()
                "wifi" -> startActivity(Intent(Settings.Panel.ACTION_WIFI))
            }
        } catch (e: Exception) { speak("Ye kaam nahi ho paya, permission check karo") }
    }

    private fun speak(text: String) {
        log.text = "Mayra: $text"
        ui.removeCallbacks(checkIn); ui.postDelayed(checkIn, 5 * 60_000L)
        val key = prefs.getString("el", "")!!; val voice = prefs.getString("vid", "")!!
        Thread {
            try {
                val f = File(cacheDir, "say.mp3").apply { writeBytes(Net.voice(key, voice, text)) }
                runOnUiThread { player?.release(); player = MediaPlayer().apply { setDataSource(f.path); prepare(); start() } }
            } catch (e: Exception) { runOnUiThread { backup.speak(text, TextToSpeech.QUEUE_FLUSH, null, "m") } }
        }.start()
    }

    override fun onPause() { super.onPause(); ui.removeCallbacks(checkIn) }
    override fun onDestroy() { recognizer.destroy(); backup.shutdown(); player?.release(); super.onDestroy() }
}
