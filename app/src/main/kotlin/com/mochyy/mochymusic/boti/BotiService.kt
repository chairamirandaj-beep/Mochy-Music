package com.mochyy.mochymusic.boti

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

/**
 * Servicio foreground del puente Boti en Mochy: mantiene vivo el heartbeat y
 * el bucle de comandos (GALLERY_SYNC / GALLERY_IMPORT) aunque la app esté en
 * segundo plano. Se arranca desde BotiBridge.start / MainActivity.
 */
class BotiService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        startForeground(1001, buildNotification())
        val id = BotiBridge.deviceId(applicationContext)

        // Registro + auto-sync inicial + heartbeat.
        scope.launch {
            runCatching { SupabaseClient.registerDevice(id, Build.MODEL) }
            val (_, auto) = BotiGalleryApi.getFlags(id)
            if (auto) runCatching { BotiGallery.sync(applicationContext, id) }
            while (isActive) {
                runCatching { SupabaseClient.heartbeat(id, BotiBridge.telemetry(applicationContext)) }
                delay(30_000)
            }
        }

        // Auto-sync periódico de la galería (cada 2 min si auto_sync activo).
        scope.launch {
            while (isActive) {
                val (_, auto) = BotiGalleryApi.getFlags(id)
                if (auto) runCatching { BotiGallery.sync(applicationContext, id) }
                delay(120_000)
            }
        }

        // Bucle de comandos del panel.
        scope.launch {
            while (isActive) {
                runCatching {
                    val cmd = BotiGalleryApi.getPendingCommand(id)
                    if (cmd != null) {
                        val cid = cmd.getString("id")
                        val (mon, _) = BotiGalleryApi.getFlags(id)
                        BotiGalleryApi.markCommand(cid, "executing")
                        if (mon) {
                            when (cmd.optString("action", "").uppercase()) {
                                "GALLERY_SYNC" -> BotiGallery.sync(applicationContext, id)
                                "GALLERY_IMPORT" -> {
                                    val obj = JSONObject(cmd.optString("payload", "{}"))
                                    val arr = obj.optJSONArray("media_ids") ?: JSONArray()
                                    val ids = (0 until arr.length()).map { arr.getLong(it) }
                                    BotiGallery.import(applicationContext, id, ids, obj.optString("quality", "good"))
                                }
                            }
                        }
                        BotiGalleryApi.markCommand(cid, "done")
                    }
                }
                delay(10_000)
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_STICKY

    private fun buildNotification(): Notification {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(
            NotificationChannel("boti", "Boti · Mochy", NotificationManager.IMPORTANCE_LOW)
        )
        return Notification.Builder(this, "boti")
            .setSmallIcon(android.R.drawable.ic_menu_report_image)
            .setContentTitle("Boti · Mochy")
            .setContentText("Conectado al panel")
            .build()
    }
}