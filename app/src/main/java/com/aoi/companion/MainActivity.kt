package com.aoi.companion

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Build
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.util.Base64
import android.view.Gravity
import android.view.View
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.Locale
import java.util.concurrent.TimeUnit

class MainActivity : AppCompatActivity() {

    private lateinit var tts: TextToSpeech
    private val client = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

    private lateinit var statusText: TextView
    private lateinit var chatBox: LinearLayout
    private lateinit var scroll: ScrollView
    private var serverOn = true

    private fun pill(bg: String, r: Float = 28f) = GradientDrawable().apply {
        setColor(Color.parseColor(bg)); cornerRadius = r
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val svc = Intent(this, CompanionService::class.java)
        if (Build.VERSION.SDK_INT >= 26) startForegroundService(svc) else startService(svc)

        val prefs = getSharedPreferences("aoi", Context.MODE_PRIVATE)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#0F0F13"))
            setPadding(28, 44, 28, 28)
        }

        val wokwiBtn = TextView(this).apply { text = "Wokwi"; setPadding(28, 14, 28, 14) }
        val realBtn = TextView(this).apply { text = "Real"; setPadding(28, 14, 28, 14) }
        val srvBtn = TextView(this).apply {
            text = "Server: ON"; setPadding(28, 14, 28, 14); setTextColor(Color.WHITE); background = pill("#00C853")
        }
        val topBar = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(wokwiBtn); addView(Space(this@MainActivity).apply { minimumWidth = 14 })
            addView(realBtn); addView(Space(this@MainActivity).apply { minimumWidth = 14 }); addView(srvBtn)
        }

        statusText = TextView(this).apply { setTextColor(Color.parseColor("#9E9EA7")); textSize = 12f; setPadding(4, 14, 4, 10) }

        val apiInput = EditText(this).apply {
            hint = "🔑 Gemini API Key"; setHintTextColor(Color.GRAY); setTextColor(Color.WHITE)
            textSize = 13f; setPadding(28, 18, 28, 18); background = pill("#1A1A22", 20f)
            setText(prefs.getString("key", ""))
        }

        chatBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, 16, 0, 16) }
        scroll = ScrollView(this).apply { layoutParams = LinearLayout.LayoutParams(-1, 0, 1f); addView(chatBox) }

        val msgInput = EditText(this).apply {
            hint = "Aoi se kuch kaho..."; setHintTextColor(Color.GRAY); setTextColor(Color.WHITE)
            textSize = 15f; setPadding(28, 20, 28, 20); background = pill("#1A1A22", 40f)
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        }
        val sendBtn = TextView(this).apply {
            text = "➤"; textSize = 18f; setTextColor(Color.BLACK); setPadding(30, 18, 30, 18); background = pill("#00E5FF", 40f)
        }
        val bottomBar = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(msgInput); addView(Space(this@MainActivity).apply { minimumWidth = 14 }); addView(sendBtn)
        }

        fun setMode(m: String) {
            CompanionService.currentMode = m
            wokwiBtn.background = pill(if (m == "WOKWI") "#00E5FF" else "#1E1E26")
            wokwiBtn.setTextColor(if (m == "WOKWI") Color.BLACK else Color.WHITE)
            realBtn.background = pill(if (m == "REAL") "#00E676" else "#1E1E26")
            realBtn.setTextColor(if (m == "REAL") Color.BLACK else Color.WHITE)
            statusText.text = "Mood: ${CompanionService.currentEmotion}  •  Port 8080"
        }

        srvBtn.setOnClickListener {
            if (serverOn) {
                stopService(svc); serverOn = false; srvBtn.text = "Server: OFF"; srvBtn.background = pill("#D50000")
            } else {
                if (Build.VERSION.SDK_INT >= 26) startForegroundService(svc) else startService(svc)
                serverOn = true; srvBtn.text = "Server: ON"; srvBtn.background = pill("#00C853")
            }
        }

        wokwiBtn.setOnClickListener { setMode("WOKWI") }
        realBtn.setOnClickListener { setMode("REAL") }
        setMode("WOKWI")

        root.apply { addView(topBar); addView(statusText); addView(apiInput); addView(scroll); addView(bottomBar) }
        setContentView(root)
        addBubble("H-hello... tum aa gaye? (IDLE)", false)

        tts = TextToSpeech(this) { if (it == TextToSpeech.SUCCESS) { tts.language = Locale("hi", "IN"); tts.setPitch(1.35f) } }

        sendBtn.setOnClickListener {
            val k = apiInput.text.toString().trim()
            val msg = msgInput.text.toString().trim()
            if (k.isEmpty() || msg.isEmpty()) return@setOnClickListener
            prefs.edit().putString("key", k).apply()
            addBubble(msg, true); msgInput.text.clear()
            askAoi(k, msg) { setMode(CompanionService.currentMode) }
        }
    }
    private fun addBubble(text: String, isUser: Boolean) {
        val row = LinearLayout(this).apply {
            gravity = if (isUser) Gravity.END else Gravity.START
            setPadding(0, 8, 0, 8)
        }
        val tv = TextView(this).apply {
            this.text = text; textSize = 15f; setPadding(26, 18, 26, 18)
            setTextColor(if (isUser) Color.BLACK else Color.WHITE)
            background = pill(if (isUser) "#00E5FF" else "#1E1E28", 30f)
            maxWidth = (resources.displayMetrics.widthPixels * 0.78).toInt()
        }
        row.addView(tv); chatBox.addView(row)
        scroll.post { scroll.fullScroll(View.FOCUS_DOWN) }
    }

    private fun askAoi(key: String, msg: String, onDone: () -> Unit) {
        val prompt = "You are Aoi, a cute Hinglish desk companion. Max 2 short sentences, no emojis. Start EVERY reply with one tag: [IDLE] (normal casual talk/greetings/info), [SHY] (strangers/nervous/hesitant e-etto moments), [HAPPY] (good news/jokes/treats), [BLUSH] (compliments/sweet talk), or [POUT] (teasing/ignoring). Vary emotions naturally!"
        val json = JSONObject().put("system_instruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", prompt))))
            .put("contents", JSONArray().put(JSONObject().put("role", "user").put("parts", JSONArray().put(JSONObject().put("text", msg)))))

        val domain = "generativelanguage." + "googleapis.com"
        val url = "https://$domain/v1beta/models/gemini-3.5-flash-lite:generateContent?key=$key"
        val req = Request.Builder().url(url).post(json.toString().toRequestBody("application/json".toMediaType())).build()

        client.newCall(req).enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) { runOnUiThread { addBubble("Net slow hai shayad...", false) } }
            override fun onResponse(call: Call, res: Response) {
                try {
                    val txt = JSONObject(res.body?.string() ?: "").getJSONArray("candidates").getJSONObject(0).getJSONObject("content").getJSONArray("parts").getJSONObject(0).getString("text").trim()
                    val m = Regex("^\\[(.*?)\\]\\s*(.*)$", RegexOption.DOT_MATCHES_ALL).find(txt)
                    val emo = m?.groupValues?.get(1)?.uppercase() ?: "IDLE"
                    val rep = m?.groupValues?.get(2) ?: txt
                    CompanionService.currentEmotion = emo; CompanionService.currentReply = rep
                    runOnUiThread { onDone(); addBubble("$rep  [$emo]", false) }
                    speakLeda(key, rep, 1)
                } catch (e: Exception) { runOnUiThread { addBubble("Error: ${e.message}", false) } }
            }
        })
    }

    private fun speakLeda(key: String, text: String, attempt: Int) {
        val domain = "generativelanguage." + "googleapis.com"
        val url = "https://$domain/v1beta/models/gemini-2.5-flash-preview-tts:generateContent?key=$key"
        val body = JSONObject().put("contents", JSONArray().put(JSONObject().put("parts", JSONArray().put(JSONObject().put("text", "Cute soft Hinglish girl voice: $text")))))
            .put("generationConfig", JSONObject().put("responseModalities", JSONArray().put("AUDIO")).put("speechConfig", JSONObject().put("voiceConfig", JSONObject().put("prebuiltVoiceConfig", JSONObject().put("voiceName", "Leda")))))

        client.newCall(Request.Builder().url(url).post(body.toString().toRequestBody("application/json".toMediaType())).build()).enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (attempt < 2) speakLeda(key, text, attempt + 1)
                else runOnUiThread { tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, null) }
            }
            override fun onResponse(call: Call, res: Response) {
                try {
                    val b64 = JSONObject(res.body?.string() ?: "").getJSONArray("candidates").getJSONObject(0).getJSONObject("content").getJSONArray("parts").getJSONObject(0).getJSONObject("inlineData").getString("data")
                    val pcm = Base64.decode(b64, Base64.DEFAULT)
                    val minBuf = AudioTrack.getMinBufferSize(24000, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
                    val track = AudioTrack.Builder()
                        .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
                        .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(24000).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                        .setBufferSizeInBytes(maxOf(minBuf, pcm.size)).setTransferMode(AudioTrack.MODE_STREAM).build()
                    track.play(); track.write(pcm, 0, pcm.size)
                } catch (e: Exception) {
                    if (attempt < 2) speakLeda(key, text, attempt + 1)
                    else runOnUiThread { tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, null) }
                }
            }
        })
    }

    override fun onDestroy() { tts.shutdown(); super.onDestroy() }
}
