package com.aoi.companion

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Build
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.util.Base64
import android.view.Gravity
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.Locale

class MainActivity : AppCompatActivity() {

    private lateinit var tts: TextToSpeech
    private val client = OkHttpClient()
    private lateinit var statusText: TextView
    private lateinit var chatLog: TextView
    private var serverOn = true

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val svc = Intent(this, CompanionService::class.java)
        if (Build.VERSION.SDK_INT >= 26) startForegroundService(svc) else startService(svc)

        val prefs = getSharedPreferences("aoi", Context.MODE_PRIVATE)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#121212"))
            setPadding(32, 48, 32, 32)
        }

        val wokwiBtn = Button(this).apply { text = "Wokwi" }
        val realBtn = Button(this).apply { text = "Real ESP32" }
        val srvBtn = Button(this).apply {
            text = "Stop Server"; setBackgroundColor(Color.parseColor("#D50000")); setTextColor(Color.WHITE)
        }
        val modeRow = LinearLayout(this).apply { gravity = Gravity.CENTER; addView(wokwiBtn); addView(realBtn); addView(srvBtn) }

        statusText = TextView(this).apply { setTextColor(Color.LTGRAY); gravity = Gravity.CENTER }
        val apiInput = EditText(this).apply {
            hint = "Gemini API Key"; setHintTextColor(Color.GRAY); setTextColor(Color.WHITE)
            setText(prefs.getString("key", ""))
        }

        chatLog = TextView(this).apply { text = "Aoi [SHY]: H-hello... tum aa gaye?\n\n"; setTextColor(Color.WHITE); textSize = 16f }
        val scroll = ScrollView(this).apply { layoutParams = LinearLayout.LayoutParams(-1, 0, 1f); addView(chatLog) }

        val msgInput = EditText(this).apply {
            hint = "Kuch bolo..."; setHintTextColor(Color.GRAY); setTextColor(Color.WHITE)
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        }
        val sendBtn = Button(this).apply { text = "Send" }
        val bottomRow = LinearLayout(this).apply { addView(msgInput); addView(sendBtn) }

        fun setMode(m: String) {
            CompanionService.currentMode = m
            wokwiBtn.setBackgroundColor(if (m == "WOKWI") Color.parseColor("#00E5FF") else Color.DKGRAY)
            realBtn.setBackgroundColor(if (m == "REAL") Color.parseColor("#00E676") else Color.DKGRAY)
            statusText.text = "Server: ${if (serverOn) "ON" else "OFF"} | Mode: $m | Mood: ${CompanionService.currentEmotion}"
        }

        srvBtn.setOnClickListener {
            if (serverOn) {
                stopService(svc); serverOn = false; srvBtn.text = "Start Server"; srvBtn.setBackgroundColor(Color.parseColor("#00C853"))
            } else {
                if (Build.VERSION.SDK_INT >= 26) startForegroundService(svc) else startService(svc)
                serverOn = true; srvBtn.text = "Stop Server"; srvBtn.setBackgroundColor(Color.parseColor("#D50000"))
            }
            setMode(CompanionService.currentMode)
        }

        wokwiBtn.setOnClickListener { setMode("WOKWI") }
        realBtn.setOnClickListener { setMode("REAL") }
        setMode("WOKWI")

        root.apply { addView(modeRow); addView(statusText); addView(apiInput); addView(scroll); addView(bottomRow) }
        setContentView(root)

        tts = TextToSpeech(this) { if (it == TextToSpeech.SUCCESS) { tts.language = Locale("hi", "IN"); tts.setPitch(1.35f) } }

        sendBtn.setOnClickListener {
            val k = apiInput.text.toString().trim()
            val msg = msgInput.text.toString().trim()
            if (k.isEmpty() || msg.isEmpty()) return@setOnClickListener
            prefs.edit().putString("key", k).apply()
            chatLog.append("You: $msg\n"); msgInput.text.clear()
            askAoi(k, msg) { setMode(CompanionService.currentMode) }
        }
    }

    private fun askAoi(key: String, msg: String, onDone: () -> Unit) {
        val prompt = "You are Aoi, a cute Hinglish desk companion. Max 2 short sentences, no emojis. Start with [HAPPY] (good news/treats), [POUT] (teasing/leaving), [BLUSH] (compliments/flirt), or [SHY] (greetings/strangers). Vary emotions!"
        val json = JSONObject().put("system_instruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", prompt))))
            .put("contents", JSONArray().put(JSONObject().put("role", "user").put("parts", JSONArray().put(JSONObject().put("text", msg)))))

        val domain = "generativelanguage." + "googleapis.com"
        val url = "https://$domain/v1beta/models/gemini-3.5-flash-lite:generateContent?key=$key"
        val req = Request.Builder().url(url).post(json.toString().toRequestBody("application/json".toMediaType())).build()

        client.newCall(req).enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) { runOnUiThread { chatLog.append("Aoi [SHY]: Net error...\n\n") } }
            override fun onResponse(call: Call, res: Response) {
                val str = res.body?.string() ?: ""
                try {
                    val txt = JSONObject(str).getJSONArray("candidates").getJSONObject(0).getJSONObject("content").getJSONArray("parts").getJSONObject(0).getString("text").trim()
                    val m = Regex("^\\[(.*?)\\]\\s*(.*)$", RegexOption.DOT_MATCHES_ALL).find(txt)
                    val emo = m?.groupValues?.get(1)?.uppercase() ?: "SHY"
                    val rep = m?.groupValues?.get(2) ?: txt
                    CompanionService.currentEmotion = emo; CompanionService.currentReply = rep
                    runOnUiThread { onDone(); chatLog.append("Aoi [$emo]: $rep\n\n") }
                    speakLeda(key, rep)
                } catch (e: Exception) { runOnUiThread { chatLog.append("Error: ${e.message}\n\n") } }
            }
        })
    }

        private fun speakLeda(key: String, text: String) {
        val domain = "generativelanguage." + "googleapis.com"
        val url = "https://$domain/v1beta/models/gemini-2.5-flash-preview-tts:generateContent?key=$key"
        val body = JSONObject().put("contents", JSONArray().put(JSONObject().put("parts", JSONArray().put(JSONObject().put("text", "Cute soft Hinglish girl voice: $text")))))
            .put("generationConfig", JSONObject().put("responseModalities", JSONArray().put("AUDIO")).put("speechConfig", JSONObject().put("voiceConfig", JSONObject().put("prebuiltVoiceConfig", JSONObject().put("voiceName", "Leda")))))

        client.newCall(Request.Builder().url(url).post(body.toString().toRequestBody("application/json".toMediaType())).build()).enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) { runOnUiThread { tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, null) } }
            override fun onResponse(call: Call, res: Response) {
                try {
                    val b64 = JSONObject(res.body?.string() ?: "").getJSONArray("candidates").getJSONObject(0).getJSONObject("content").getJSONArray("parts").getJSONObject(0).getJSONObject("inlineData").getString("data")
                    val pcm = Base64.decode(b64, Base64.DEFAULT)
                    val track = AudioTrack.Builder()
                        .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
                        .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(24000).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                        .setBufferSizeInBytes(maxOf(4096, pcm.size)).setTransferMode(AudioTrack.MODE_STATIC).build()
                    track.write(pcm, 0, pcm.size); track.play()
                } catch (e: Exception) { runOnUiThread { tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, null) } }
            }
        })
    }

    override fun onDestroy() { tts.shutdown(); super.onDestroy() }
}
