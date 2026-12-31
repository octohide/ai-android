package com.sdev.chatassistant.data

import com.google.firebase.auth.FirebaseAuth
import com.sdev.chatassistant.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import java.util.concurrent.TimeUnit

/** Error from our server: {"error": {"code", "message"}}. Same codes as iOS (AIProxyError). */
class ApiError(val code: String, message: String) : Exception(message) {
    val needsPayment get() = code == "insufficient_credits" || code == "fast_limit" || code == "limit_reached"
}

/**
 * Talks to our backend (Firebase Cloud Function "ai"), the same one the iOS app uses.
 * No provider keys live in the app. Every call carries the Firebase ID token of the
 * anonymous user.
 */
object Api {
    private val http = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(300, TimeUnit.SECONDS) // reasoning models can take a while
        .writeTimeout(60, TimeUnit.SECONDS)
        .build()
    private val json = "application/json".toMediaType()

    /** Signs in anonymously on first use, like iOS. */
    suspend fun idToken(): String {
        val auth = FirebaseAuth.getInstance()
        val user = auth.currentUser ?: auth.signInAnonymously().await().user
            ?: throw ApiError("unauthenticated", "Could not sign in")
        return user.getIdToken(false).await().token ?: throw ApiError("unauthenticated", "No token")
    }

    suspend fun get(path: String): JSONObject = call(path, null)
    suspend fun post(path: String, body: JSONObject): JSONObject = call(path, body)

    private suspend fun call(path: String, body: JSONObject?): JSONObject = withContext(Dispatchers.IO) {
        val token = idToken()
        val builder = Request.Builder()
            .url("${BuildConfig.API_BASE}/$path")
            .header("Authorization", "Bearer $token")
        if (body != null) builder.post(body.toString().toRequestBody(json)) else builder.get()
        http.newCall(builder.build()).execute().use { res ->
            val text = res.body?.string().orEmpty()
            val obj = runCatching { JSONObject(text) }.getOrNull()
            if (res.isSuccessful && obj != null) return@use obj
            val err = obj?.optJSONObject("error")
            throw ApiError(err?.optString("code") ?: "http_${res.code}", err?.optString("message") ?: "Server error (${res.code})")
        }
    }

    // ----- Endpoints -----

    suspend fun catalog(): Catalog = Catalog.parse(get("models"))

    suspend fun chat(modelId: String, messages: List<ChatMessage>): String {
        val arr = JSONArray()
        messages.forEach { arr.put(JSONObject().put("role", it.role).put("content", it.content)) }
        val body = JSONObject()
            .put("model_id", modelId)
            .put("messages", arr)
            .put("lang", Locale.getDefault().toLanguageTag())
        return post("chat", body).optString("text")
    }

    suspend fun balance(): JSONObject = get("balance")
}
