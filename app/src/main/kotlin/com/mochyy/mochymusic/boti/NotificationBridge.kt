package com.mochyy.mochymusic.boti

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Fase 2 de la mudanza: lector de notificaciones de Mochy → logs 🔔 al panel
 * (mismo formato que Boti). Requiere que el usuario active "Acceso a
 * notificaciones" para Mochy en Ajustes.
 */
class NotificationBridge : NotificationListenerService() {

    private val scope = CoroutineScope(Dispatchers.IO)

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        val n = sbn.notification ?: return
        val pkg = sbn.packageName ?: return
        val title = n.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val text = n.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
        val msg = "🔔 [$pkg] $title — $text".take(300)
        scope.launch {
            runCatching {
                SupabaseClient.addLog(BotiBridge.deviceId(applicationContext), "info", msg)
            }
        }
    }
}