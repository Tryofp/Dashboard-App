package com.tryo.dashboard.core.notifications

import android.content.Context
import android.os.Build
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets
import java.util.concurrent.Executors

object FcmRegistration {
    private const val ENDPOINT = "https://tryo-api-staging.yogafajar723.workers.dev"
    private val executor = Executors.newSingleThreadExecutor()

    fun register(context: Context, token: String, callback: (Boolean, String) -> Unit) {
        executor.execute {
            var connection: HttpURLConnection? = null
            try {
                val agent = "Android/" + Build.VERSION.RELEASE + " " + Build.MODEL
                val appVersion = runCatching {
                    context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "unknown"
                }.getOrDefault("unknown")
                val payload = JSONObject()
                    .put("Type", "FcmRegister")
                    .put("Token", token)
                    .put("UserAgent", agent)
                    .put("Platform", "android")
                    .put("AppVersion", appVersion)
                    .toString()

                connection = (URL(ENDPOINT).openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    connectTimeout = 15000
                    readTimeout = 20000
                    doOutput = true
                    instanceFollowRedirects = false
                    setRequestProperty("Content-Type", "application/json; charset=utf-8")
                    setRequestProperty("Accept", "application/json")
                }
                connection.outputStream.use { it.write(payload.toByteArray(StandardCharsets.UTF_8)) }
                val code = connection.responseCode
                val stream = if (code in 200..299) connection.inputStream else connection.errorStream
                val response = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
                val status = runCatching { JSONObject(response).optString("status") }.getOrNull()
                val ok = code in 200..299 && status == "success"
                callback(
                    ok,
                    if (ok) "registered"
                    else "HTTP $code: ${response.take(180)}"
                )
            } catch (error: Exception) {
                callback(false, error.localizedMessage ?: "Unknown network error")
            } finally {
                connection?.disconnect()
            }
        }
    }
}
