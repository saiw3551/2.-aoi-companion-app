package com.aoi.companion

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.os.Build
import android.os.IBinder
import fi.iki.elonen.NanoHTTPD
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

class CompanionService : Service() {

    private var server: AoiServer? = null
    private var isRunning = false
    private var lastPushedState = ""

    companion object {
        var currentEmotion = "IDLE"
        var currentReply = "H-hello... tum aa gaye?"
        var currentMode = "WOKWI"
    }

    override fun onCreate() {
        super.onCreate()
        startForegroundNotification()
        server = AoiServer(8080)
        server?.start()
        isRunning = true
        startWokwiBridgeWatcher()
    }

    private fun startWokwiBridgeWatcher() {
        Thread {
            var ticks = 3
            while (isRunning) {
                try {
                    if (currentMode.equals("WOKWI", ignoreCase = true)) {
                        val json = JSONObject().apply {
                            put("status", "ONLINE")
                            put("emotion", currentEmotion)
                            put("reply", currentReply)
                            put("mode", currentMode)
                        }.toString()

                        if (json != lastPushedState || ticks >= 3) {
                            pushToWokwiBridge(json)
                            lastPushedState = json
                            ticks = 0
                        }
                    }
                    ticks++
                    Thread.sleep(1000)
                } catch (e: Exception) {
                    e.printStackTrace()
                }
            }
        }.start()
    }

    private fun pushToWokwiBridge(jsonPayload: String) {
        try {
            val url = URL("https://ntfy.sh" + "/aoi-companion-saiw3551-live")
            val conn = url.openConnection() as HttpURLConnection
            conn.requestMethod = "POST"
            conn.doOutput = true
            conn.connectTimeout = 3000
            conn.readTimeout = 3000
            conn.outputStream.use { os ->
                os.write(jsonPayload.toByteArray(Charsets.UTF_8))
            }
            conn.responseCode
            conn.disconnect()
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    private fun startForegroundNotification() {
        val channelId = "aoi_server_channel"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                channelId,
                "Aoi Companion Server",
                NotificationManager.IMPORTANCE_LOW
            )
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }

        val notification = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, channelId)
                .setContentTitle("Aoi Companion Active")
                .setContentText("Server running on Port 8080 ($currentMode Mode)")
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .build()
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
                .setContentTitle("Aoi Companion Active")
                .setContentText("Server running on Port 8080")
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .build()
        }
        startForeground(1, notification)
    }

    inner class AoiServer(port: Int) : NanoHTTPD(port) {
        override fun serve(session: IHTTPSession): Response {
            val json = JSONObject().apply {
                put("status", "ONLINE")
                put("emotion", currentEmotion)
                put("reply", currentReply)
                put("mode", currentMode)
            }
            val res = newFixedLengthResponse(Response.Status.OK, "application/json", json.toString())
            res.addHeader("Access-Control-Allow-Origin", "*")
            return res
        }
    }

    override fun onDestroy() {
        isRunning = false
        if (currentMode.equals("WOKWI", ignoreCase = true)) {
            Thread { pushToWokwiBridge("""{"status":"OFFLINE"}""") }.start()
        }
        server?.stop()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
