package com.aoi.companion

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.speech.tts.TextToSpeech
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
        val prompt = "You are Aoi, a cute shy Hinglish desk companion (shy with others, warm & playful with user only). Max 2 short sentences. Start with [SHY], [HAPPY], [BLUSH], or [POUT]."
        val json = JSONObject()
            .put("system_instruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", prompt))))
            .put("contents", JSONArray().put(JSONObject().put("role", "user").put("parts", JSONArray().put(JSONObject().put("text", msg)))))

        val domain = "generativelanguage." + "googleapis.com"
        val url = "https://$domain/v1beta/models/gemini-3.5-flash-lite:generateContent?key=$key"
        val req = Request.Builder().url(url).post(json.toString().toRequestBody("application/json".toMediaType())).build()

        client.newCall(req).enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                runOnUiThread { chatLog.append("Aoi [SHY]: Net error: ${e.message}\n\n") }
            }
            override fun onResponse(call: Call, res: Response) {
                val str = res.body?.string() ?: ""
                try {
                    val obj = JSONObject(str)
                    if (obj.has("error")) {
                        val errMsg = obj.getJSONObject("error").getString("message")
                        runOnUiThread { chatLog.append("API Error: $errMsg\n\n") }
                        return
                    }
                    val txt = obj.getJSONArray("candidates").getJSONObject(0)
                        .getJSONObject("content").getJSONArray("parts").getJSONObject(0).getString("text").trim()
                    val m = Regex("^\\[(.*?)\\]\\s*(.*)$", RegexOption.DOT_MATCHES_ALL).find(txt)
                    val emo = m?.groupValues?.get(1) ?: "SHY"
                    val rep = m?.groupValues?.get(2) ?: txt
                    CompanionService.currentEmotion = emo
                    CompanionService.currentReply = rep
                    runOnUiThread {
                        onDone()
                        chatLog.append("Aoi [$emo]: $rep\n\n")
                        tts.speak(rep, TextToSpeech.QUEUE_FLUSH, null, null)
                    }
                } catch (e: Exception) {
                    runOnUiThread { chatLog.append("Error: ${e.message} | Raw: ${str.take(120)}\n\n") }
                }
            }
        })
    }

    override fun onDestroy() { tts.shutdown(); super.onDestroy() }
}
