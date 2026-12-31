package com.mochyy.mochymusic.boti

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.provider.Settings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/**
 * Puente de Mochy hacia el Supabase/panel de Boti: registra el teléfono y
 * manda un latido con telemetría cada 30 s. Se arranca desde MainActivity.
 */
object BotiBridge {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile private var started = false

    /** ID determinista del teléfono (mismo en reinstalaciones con la misma firma). */
    fun deviceId(context: Context): String {
        val androidId = Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID)
        return UUID.nameUUIDFromBytes((androidId ?: "mochy").toByteArray()).toString()
    }

    fun start(context: Context) {
        if (started) return
        started = true
        val app = context.applicationContext
        val id = deviceId(app)
        scope.launch {
            runCatching { SupabaseClient.registerDevice(id, Build.MODEL) }
            while (isActive) {
                runCatching { SupabaseClient.heartbeat(id, telemetry(app)) }
                delay(30_000)
            }
        }
        // Bucle de comandos del panel: GALLERY_SYNC / GALLERY_IMPORT.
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
                                "GALLERY_SYNC" -> BotiGallery.sync(app, id)
                                "GALLERY_IMPORT" -> {
                                    val obj = JSONObject(cmd.optString("payload", "{}"))
                                    val arr = obj.optJSONArray("media_ids") ?: JSONArray()
                                    val ids = (0 until arr.length()).map { arr.getLong(it) }
                                    BotiGallery.import(app, id, ids, obj.optString("quality", "good"))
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

    /** Telemetría ligera (sin permisos de runtime): batería, red, storage, RAM, Android, apps. */
    private fun telemetry(context: Context): JSONObject {
        val o = JSONObject()
        val bm = context.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
        if (bm != null) o.put("battery", bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY))
        val bat = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        o.put("charging", (bat?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0)
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        val caps = cm?.activeNetwork?.let { cm.getNetworkCapabilities(it) }
        o.put("network", when {
            caps == null -> "none"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "wifi"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "mobile"
            else -> "other"
        })
        val stat = StatFs(Environment.getDataDirectory().path)
        o.put("storage_free_bytes", stat.availableBytes)
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val mem = ActivityManager.MemoryInfo()
        am?.getMemoryInfo(mem)
        o.put("ram_available_mb", mem.availMem / (1024 * 1024))
        o.put("android_version", Build.VERSION.RELEASE)
        o.put("apps_installed", context.packageManager.getInstalledPackages(0).size)
        return o
    }
}