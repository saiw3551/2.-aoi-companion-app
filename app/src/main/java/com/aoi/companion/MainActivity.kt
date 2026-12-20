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

        val wokwiBtn = Button(this).apply { text = "Wokwi Mode" }
        val realBtn = Button(this).apply { text = "Real ESP32" }
        val modeRow = LinearLayout(this).apply { gravity = Gravity.CENTER; addView(wokwiBtn); addView(realBtn) }

        statusText = TextView(this).apply { setTextColor(Color.LTGRAY); gravity = Gravity.CENTER }
        val apiInput = EditText(this).apply {
            hint = "Gemini API Key"
            setHintTextColor(Color.GRAY); setTextColor(Color.WHITE)
            setText(prefs.getString("key", ""))
        }

        chatLog = TextView(this).apply {
            text = "Aoi [SHY]: H-hello... tum aa gaye?\n\n"
            setTextColor(Color.WHITE); textSize = 16f
        }
        val scroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(-1, 0, 1f); addView(chatLog)
        }

        val msgInput = EditText(this).apply {
            hint = "Kuch bolo..."; setHintTextColor(Color.GRAY); setTextColor(Color.WHITE)
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        }
        val sendBtn = Button(this).apply { text = "Send" }
        val bottomRow = LinearLayout(this).apply { addView(msgInput); addView(sendBtn) }

        fun setMode(m: String) {
            CompanionService.currentMode = m
            wokwiBtn.setBackgroundColor(if (m == "WOKWI") Color.parseColor("#FF4081") else Color.DKGRAY)
            realBtn.setBackgroundColor(if (m == "REAL") Color.parseColor("#00E676") else Color.DKGRAY)
            statusText.text = "Mode: $m | Mood: ${CompanionService.currentEmotion}"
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
            chatLog.append("You: $msg\n")
            msgInput.text.clear()
            askAoi(k, msg) { setMode(CompanionService.currentMode) }
        }
    }

    private fun askAoi(key: String, msg: String, onDone: () -> Unit) {
        val prompt = """
            You are Aoi, a cute Hinglish desk companion (shy around strangers, but playful, expressive & confident with the user).
            Reply in natural Hinglish (max 2 short sentences, no emojis).
            ALWAYS start your reply with the EXACT matching emotion tag:
            - [HAPPY] when user shares good news, gives treats/chocolates, or is excited.
            - [POUT] when user teases you, says goodbye/leaving, ignores you, or calls you slow/silly.
            - [BLUSH] when user compliments you, flirts, or says something sweet.
            - [SHY] when talking about strangers, nervousness, or normal quiet greetings.
            Do NOT overuse [BLUSH]; vary emotions naturally based on user's tone!
        """.trimIndent()

        val json = JSONObject()
            .put("system_instruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", prompt))))
            .put("contents", JSONArray().put(JSONObject().put("role", "user").put("parts", JSONArray().put(JSONObject().put("text", msg)))))

        val domain = "generativelanguage." + "googleapis.com"
        val url = "https://$domain/v1beta/models/gemini-3.5-flash-lite:generateContent?key=$key"
        val req = Request.Builder().url(url).post(json.toString().toRequestBody("application/json".toMediaType())).build()

        client.newCall(req).enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                runOnUiThread { chatLog.append("Aoi [SHY]: Net error...\n\n") }
            }
            override fun onResponse(call: Call, res: Response) {
                val str = res.body?.string() ?: ""
                try {
                    val obj = JSONObject(str)
                    val txt = obj.getJSONArray("candidates").getJSONObject(0)
                        .getJSONObject("content").getJSONArray("parts").getJSONObject(0).getString("text").trim()
                    val m = Regex("^\\[(.*?)\\]\\s*(.*)$", RegexOption.DOT_MATCHES_ALL).find(txt)
                    val emo = m?.groupValues?.get(1)?.uppercase() ?: "SHY"
                    val rep = m?.groupValues?.get(2) ?: txt
                    CompanionService.currentEmotion = emo
                    CompanionService.currentReply = rep
                    runOnUiThread {
                        onDone()
                        chatLog.append("Aoi [$emo]: $rep\n\n")
                    }
                    speakWithLeda(key, rep)
                } catch (e: Exception) {
                    runOnUiThread { chatLog.append("Error: ${e.message}\n\n") }
                }
            }
        })
    }

    private fun speakWithLeda(key: String, textToSpeak: String) {
        val domain = "generativelanguage." + "googleapis.com"
        val url = "https://$domain/v1beta/models/gemini-2.5-flash-preview-tts:generateContent?key=$key"

        val ttsJson = JSONObject()
            .put("contents", JSONArray().put(JSONObject().put("parts", JSONArray().put(JSONObject().put("text", "Speak in a cute, soft, sweet Hinglish girl tone: $textToSpeak")))))
            .put("generationConfig", JSONObject()
                .put("responseModalities", JSONArray().put("AUDIO"))
                .put("speechConfig", JSONObject().put("voiceConfig", JSONObject().put("prebuiltVoiceConfig", JSONObject().put("voiceName", "Leda"))))
            )

        val req = Request.Builder().url(url).post(ttsJson.toString().toRequestBody("application/json".toMediaType())).build()
        client.newCall(req).enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                runOnUiThread { tts.speak(textToSpeak, TextToSpeech.QUEUE_FLUSH, null, null) }
            }
            override fun onResponse(call: Call, res: Response) {
                val str = res.body?.string() ?: ""
                try {
                    val b64 = JSONObject(str).getJSONArray("candidates").getJSONObject(0)
                        .getJSONObject("content").getJSONArray("parts").getJSONObject(0)
                        .getJSONObject("inlineData").getString("data")
                    val pcmBytes = Base64.decode(b64, Base64.DEFAULT)
                    playPcmAudio(pcmBytes)
                } catch (e: Exception) {
                    runOnUiThread { tts.speak(textToSpeak, TextToSpeech.QUEUE_FLUSH, null, null) }
                }
            }
        })
    }

    private fun playPcmAudio(pcmData: ByteArray) {
        val sampleRate = 24000
        val minBuf = AudioTrack.getMinBufferSize(sampleRate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val track = AudioTrack.Builder()
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
            .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(sampleRate).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
            .setBufferSizeInBytes(maxOf(minBuf, pcmData.size))
            .setTransferMode(AudioTrack.MODE_STATIC)
            .build()
        track.write(pcmData, 0, pcmData.size)
        track.play()
    }

    override fun onDestroy() { tts.shutdown(); super.onDestroy() }
}
