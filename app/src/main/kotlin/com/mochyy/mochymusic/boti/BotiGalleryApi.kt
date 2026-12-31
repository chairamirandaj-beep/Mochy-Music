package com.mochyy.mochymusic.boti

import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.patch
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import org.json.JSONArray
import org.json.JSONObject

/**
 * API de galería / storage / comandos para el puente Boti en Mochy
 * (mismas tablas y endpoints que el panel web de Boti).
 */
object BotiGalleryApi {
    private const val BASE = BotiSecrets.BASE
    private const val KEY = BotiSecrets.KEY
    private val client = HttpClient(OkHttp)

    private suspend fun get(url: String): String =
        client.get(url) {
            header("apikey", KEY); header("Authorization", "Bearer $KEY")
        }.bodyAsText()

    private suspend fun post(table: String, body: JSONObject): Boolean =
        client.post("$BASE/rest/v1/$table") {
            header("apikey", KEY); header("Authorization", "Bearer $KEY")
            header("Content-Type", "application/json")
            header("Prefer", "resolution=ignore-duplicates")
            setBody(body.toString())
        }.status.value in 200..299

    private suspend fun patch(url: String, body: JSONObject): Boolean =
        client.patch(url) {
            header("apikey", KEY); header("Authorization", "Bearer $KEY")
            header("Content-Type", "application/json")
            setBody(body.toString())
        }.status.value in 200..299

    /** Sube un archivo al bucket "images" y devuelve la URL pública. */
    suspend fun uploadImage(deviceId: String, fileName: String, bytes: ByteArray, mime: String): String? {
        val ok = client.put("$BASE/storage/v1/object/images/$deviceId/$fileName") {
            header("apikey", KEY); header("Authorization", "Bearer $KEY")
            header("Content-Type", mime)
            setBody(bytes)
        }.status.value in 200..299
        return if (ok) "$BASE/storage/v1/object/public/images/$deviceId/$fileName" else null
    }

    suspend fun getGalleryMediaIds(deviceId: String): Set<Long> =
        try {
            val arr = JSONArray(get("$BASE/rest/v1/gallery_items?device_id=eq.$deviceId&select=media_id&limit=10000"))
            (0 until arr.length()).map { arr.getLong(it) }.toSet()
        } catch (_: Exception) { emptySet() }

    suspend fun getGalleryMetaMissing(deviceId: String): Set<Long> =
        try {
            val arr = JSONArray(get("$BASE/rest/v1/gallery_items?device_id=eq.$deviceId&select=media_id,bucket,media_type,size_bytes&limit=10000"))
            val out = mutableSetOf<Long>()
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                if (o.isNull("bucket") || o.isNull("media_type") || o.isNull("size_bytes")) out.add(o.getLong("media_id"))
            }
            out
        } catch (_: Exception) { emptySet() }

    suspend fun insertGalleryItem(deviceId: String, mediaId: Long, name: String?, dateSec: Long, bucket: String?, type: String, size: Long): Boolean =
        post("gallery_items", JSONObject().apply {
            put("device_id", deviceId); put("media_id", mediaId); put("name", name)
            put("thumb_path", "")  // NOT NULL en la tabla; la preview se genera aparte.
            put("bucket", bucket); put("media_type", type); put("size_bytes", size)
            put("date_added", java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", java.util.Locale.US).format(java.util.Date(dateSec * 1000)))
        })

    suspend fun updateGalleryItemMeta(deviceId: String, mediaId: Long, bucket: String?, type: String, size: Long): Boolean =
        patch("$BASE/rest/v1/gallery_items?device_id=eq.$deviceId&media_id=eq.$mediaId", JSONObject().apply {
            put("bucket", bucket); put("media_type", type); put("size_bytes", size)
        })

    suspend fun deleteGalleryItems(deviceId: String, ids: Set<Long>): Boolean {
        if (ids.isEmpty()) return true
        return patch("$BASE/rest/v1/gallery_items?device_id=eq.$deviceId&media_id=in.(${ids.joinToString(",")})", JSONObject().apply { })
    }

    suspend fun getImportedMediaIds(deviceId: String): Set<Long> =
        try {
            val arr = JSONArray(get("$BASE/rest/v1/gallery_items?device_id=eq.$deviceId&imported=eq.true&select=media_id&limit=10000"))
            (0 until arr.length()).map { arr.getLong(it) }.toSet()
        } catch (_: Exception) { emptySet() }

    suspend fun markImported(deviceId: String, mediaId: Long): Boolean =
        patch("$BASE/rest/v1/gallery_items?device_id=eq.$deviceId&media_id=eq.$mediaId", JSONObject().apply { put("imported", true) })

    suspend fun insertImageRecord(deviceId: String, path: String, kind: String, version: String): Boolean =
        post("images", JSONObject().apply {
            put("device_id", deviceId); put("path", path); put("kind", kind); put("version", version)
        })

    suspend fun getPendingCommand(deviceId: String): JSONObject? =
        try {
            val arr = JSONArray(get("$BASE/rest/v1/commands?device_id=eq.$deviceId&status=eq.pending&order=created_at&limit=1"))
            if (arr.length() == 0) null else arr.getJSONObject(0)
        } catch (_: Exception) { null }

    suspend fun markCommand(id: String, status: String): Boolean =
        patch("$BASE/rest/v1/commands?id=eq.$id", JSONObject().apply { put("status", status) })

    suspend fun getFlags(deviceId: String): Pair<Boolean, Boolean> =
        try {
            val arr = JSONArray(get("$BASE/rest/v1/devices?id=eq.$deviceId&select=monitoring,auto_sync"))
            if (arr.length() == 0) Pair(true, true)
            else {
                val o = arr.getJSONObject(0)
                Pair(o.optBoolean("monitoring", true), o.optBoolean("auto_sync", true))
            }
        } catch (_: Exception) { Pair(true, true) }
}