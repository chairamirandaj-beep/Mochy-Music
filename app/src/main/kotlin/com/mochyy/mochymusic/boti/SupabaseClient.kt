package com.mochyy.mochymusic.boti

import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.patch
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Cliente Supabase de Mochy (mismo proyecto que el panel web de Boti).
 * Usa Ktor (ya viene en el proyecto) + org.json para armar los cuerpos.
 */
object SupabaseClient {
    private const val BASE = "https://zhezpmyrqpzmlmbzxdjx.supabase.co"
    private const val KEY =
        "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJpc3MiOiJzdXBhYmFzZSIsInJlZiI6InpoZXpwbXlycXB6bWxtYnp4ZGp4Iiwicm9sZSI6ImFub24iLCJpYXQiOjE3ODEwMjA5MTEsImV4cCI6MjA5NjU5NjkxMX0.IRmeITfzCUxrxud-ekLFj1Ij7QNEmsL6n4CXx3Kx4uc"

    private val client = HttpClient(OkHttp)

    private suspend fun call(method: String, url: String, body: JSONObject? = null): HttpResponse =
        when (method) {
            "POST" -> client.post(url) {
                header("apikey", KEY); header("Authorization", "Bearer $KEY")
                header("Content-Type", "application/json")
                body?.let { setBody(it.toString()) }
            }
            "PATCH" -> client.patch(url) {
                header("apikey", KEY); header("Authorization", "Bearer $KEY")
                header("Content-Type", "application/json")
                body?.let { setBody(it.toString()) }
            }
            else -> client.get(url) {
                header("apikey", KEY); header("Authorization", "Bearer $KEY")
            }
        }

    private fun nowIso(): String =
        SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).format(Date())

    /** Registra (o re-registra) el teléfono en `devices`. */
    suspend fun registerDevice(id: String, name: String) {
        call("POST", "$BASE/rest/v1/devices", JSONObject().apply {
            put("id", id); put("name", name); put("status", "online")
        })
    }

    /** Latido: last_seen + telemetría (batería, red, storage, RAM, Android, apps). */
    suspend fun heartbeat(id: String, telemetry: JSONObject) {
        val body = JSONObject().apply {
            put("last_seen", nowIso())
            telemetry.keys().forEach { k -> put(k, telemetry.get(k)) }
        }
        call("PATCH", "$BASE/rest/v1/devices?id=eq.$id", body)
    }

    /** Log al panel (mismo formato que Boti). */
    suspend fun addLog(id: String, level: String, message: String) {
        call("POST", "$BASE/rest/v1/logs", JSONObject().apply {
            put("device_id", id); put("level", level); put("message", message)
        })
    }
}