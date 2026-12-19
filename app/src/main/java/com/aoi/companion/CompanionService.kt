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

class CompanionService : Service() {

    private var server: AoiServer? = null

    companion object {
        var currentEmotion = "SHY"
        var currentReply = "H-hello... tum aa gaye?"
        var currentMode = "WOKWI"
    }

    override fun onCreate() {
        super.onCreate()
        startForegroundNotification()
        server = AoiServer(8080)
        server?.start()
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
            Notification.Builder(this)
                .setContentTitle("Aoi Companion Active")
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .build()
        }
        startForeground(1, notification)
    }

    inner class AoiServer(port: Int) : NanoHTTPD(port) {
        override fun serve(session: IHTTPSession): Response {
            val json = JSONObject().apply {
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
        server?.stop()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
