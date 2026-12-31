package com.mochyy.mochymusic.boti

import android.content.Context
import android.content.ContentUris
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.MediaStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.ByteArrayOutputStream

/**
 * Fase 3 de la mudanza: sync de galería (carpetas, nombre/peso/tipo, borrados)
 * e importación (buena 1920/90 o original sin recomprimir) hacia Supabase.
 */
object BotiGallery {

    /** Sync: registra nuevos, backfill a incompletos, borra los que ya no existen. */
    suspend fun sync(context: Context, deviceId: String) = withContext(Dispatchers.IO) {
        SupabaseClient.addLog(deviceId, "info", "🖼 Galería: sync iniciando…")
        val resolver = context.contentResolver
        val existing = BotiGalleryApi.getGalleryMediaIds(deviceId)
        val metaMissing = BotiGalleryApi.getGalleryMetaMissing(deviceId)
        val present = mutableSetOf<Long>()
        val sources = listOf(
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI to "image",
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI to "video"
        )
        var count = 0
        for ((uri, type) in sources) {
            val c = resolver.query(uri, arrayOf(
                MediaStore.Images.Media._ID, MediaStore.Images.Media.DISPLAY_NAME,
                MediaStore.Images.Media.DATE_ADDED, MediaStore.Images.Media.BUCKET_DISPLAY_NAME,
                MediaStore.MediaColumns.SIZE), null, null,
                "${MediaStore.Images.Media.DATE_ADDED} DESC") ?: continue
            c.use { cur ->
                val idC = cur.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
                val nC = cur.getColumnIndexOrThrow(MediaStore.Images.Media.DISPLAY_NAME)
                val dC = cur.getColumnIndexOrThrow(MediaStore.Images.Media.DATE_ADDED)
                val bC = cur.getColumnIndexOrThrow(MediaStore.Images.Media.BUCKET_DISPLAY_NAME)
                val sC = cur.getColumnIndexOrThrow(MediaStore.MediaColumns.SIZE)
                while (cur.moveToNext()) {
                    val id = cur.getLong(idC)
                    present.add(id)
                    if (existing.contains(id)) {
                        if (metaMissing.contains(id))
                            BotiGalleryApi.updateGalleryItemMeta(deviceId, id, cur.getString(bC), type, cur.getLong(sC))
                        continue
                    }
                    if (BotiGalleryApi.insertGalleryItem(deviceId, id, cur.getString(nC), cur.getLong(dC), cur.getString(bC), type, cur.getLong(sC))) count++
                }
            }
        }
        val removed = existing - present
        if (removed.isNotEmpty()) BotiGalleryApi.deleteGalleryItems(deviceId, removed)
        SupabaseClient.addLog(deviceId, "info", "🖼 Galería: sync lista — ${present.size} presentes en el cel, $count nuevos, ${removed.size} borrados")
    }

    /** Importa: quality "good" (1920/90) u "original" (sin recomprimir); videos tal cual. */
    suspend fun import(context: Context, deviceId: String, ids: List<Long>, quality: String) = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val already = BotiGalleryApi.getImportedMediaIds(deviceId)
        var ok = 0
        for (id in ids) {
            if (already.contains(id)) continue
            val media = findMedia(resolver, id) ?: continue
            var bytes: ByteArray? = null
            var ext = "jpg"
            var version = "good"
            when {
                media.type == "video" -> {
                    bytes = resolver.openInputStream(media.uri)?.use { it.readBytes() }
                    ext = media.name.substringAfterLast('.', "mp4")
                }
                quality == "original" -> {
                    bytes = resolver.openInputStream(media.uri)?.use { it.readBytes() }
                    ext = media.name.substringAfterLast('.', "jpg")
                    version = "original"
                }
                else -> {
                    bytes = compressJpeg(resolver, media.uri, 1920, 90)
                    ext = "jpg"
                }
            }
            val data = bytes ?: continue
            val url = BotiGalleryApi.uploadImage(deviceId, "$id.$ext", data, "image/jpeg") ?: continue
            if (BotiGalleryApi.insertImageRecord(deviceId, url, media.type, version)) {
                BotiGalleryApi.markImported(deviceId, id)
                ok++
            }
        }
        SupabaseClient.addLog(deviceId, "info", "🖼 Importar: $ok/${ids.size} subidos")
    }

    /** Referencia de un archivo de la galería. */
    private data class MediaRef(val type: String, val uri: Uri, val name: String)

    private fun findMedia(resolver: android.content.ContentResolver, id: Long): MediaRef? {
        val sources = listOf(
            "image" to MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            "video" to MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        )
        for ((type, uri) in sources) {
            val c = resolver.query(uri, arrayOf(MediaStore.Images.Media._ID, MediaStore.Images.Media.DISPLAY_NAME),
                "${MediaStore.Images.Media._ID}=?", arrayOf(id.toString()), null)
            c?.use {
                if (it.moveToFirst())
                    return MediaRef(type, ContentUris.withAppendedId(uri, id), it.getString(1) ?: "")
            }
        }
        return null
    }

    private fun compressJpeg(resolver: android.content.ContentResolver, uri: Uri, maxDim: Int, quality: Int): ByteArray? {
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            var sample = 1
            while (bounds.outWidth / sample > maxDim || bounds.outHeight / sample > maxDim) sample *= 2
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            val bmp = resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) } ?: return null
            val out = ByteArrayOutputStream()
            bmp.compress(Bitmap.CompressFormat.JPEG, quality, out)
            bmp.recycle()
            out.toByteArray()
        } catch (_: Exception) { null }
    }
}