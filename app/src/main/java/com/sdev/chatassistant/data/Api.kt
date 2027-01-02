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

    suspend fun balance(): Int = get("balance").optInt("credits")

    /** Server checks a Google Play credit pack and adds the credits. Returns the new balance. */
    suspend fun googlePurchase(productId: String, token: String): Int =
        post("google/purchase", JSONObject().put("product_id", productId).put("purchase_token", token))
            .optJSONObject("balance")?.optInt("credits") ?: balance()

    /** Redeems an access code (e.g. for store reviewers). Returns the new balance. */
    suspend fun redeemCode(code: String): Int =
        post("promo/redeem", JSONObject().put("code", code))
            .optJSONObject("balance")?.optInt("credits") ?: balance()

    /** Server checks a Google Play subscription and turns the plan on. Returns the new balance. */
    suspend fun googleSubscription(token: String): Int =
        post("google/subscription", JSONObject().put("purchase_token", token))
            .optJSONObject("balance")?.optInt("credits") ?: balance()

    private fun imagesJson(images: List<InputImage>) = JSONArray().apply {
        images.forEach { put(JSONObject().put("role", it.role).put("data", it.dataUrl)) }
    }

    /** Images are made right away: returns the finished creation's id and url. */
    suspend fun image(modelId: String, prompt: String, images: List<InputImage>): String {
        val body = JSONObject().put("model_id", modelId).put("prompt", prompt)
        if (images.isNotEmpty()) body.put("images", imagesJson(images))
        return post("image", body).optString("id")
    }

    /** Starts a video; it is ready in 1–3 minutes. Returns the job id (= creation id). */
    suspend fun startVideo(
        modelId: String, prompt: String, duration: Int?, aspect: String?, camera: String?, light: String?, images: List<InputImage>,
    ): String {
        val body = JSONObject().put("model_id", modelId).put("prompt", prompt)
        duration?.let { body.put("duration", it) }
        aspect?.let { body.put("aspect", it) }
        camera?.let { body.put("camera", it) }
        light?.takeIf { it != "auto" }?.let { body.put("light", it) }
        if (images.isNotEmpty()) body.put("images", imagesJson(images))
        return post("video", body).optString("job_id")
    }

    /** Asks the server to check the provider; it also updates the creation. */
    suspend fun videoStatus(jobId: String): String = get("video?job_id=$jobId").optString("status")

    suspend fun creations(): List<Creation> {
        val arr = get("creations").optJSONArray("items") ?: return emptyList()
        return (0 until arr.length()).map { Creation.parse(arr.getJSONObject(it)) }
    }

    suspend fun deleteCreation(id: String) { post("creations/delete", JSONObject().put("id", id)) }

    suspend fun report(c: Creation, reason: String) {
        post("report", JSONObject().put("kind", "creation").put("id", c.id).put("reason", reason).put("model_id", c.modelId))
    }

    /** Runs a one-tap template: the server holds the prompt, model and length. Returns the video job id. */
    suspend fun template(id: String, images: List<InputImage>, text: String?): String {
        val body = JSONObject().put("template_id", id).put("images", imagesJson(images))
        if (!text.isNullOrBlank()) body.put("text", text)
        return post("template", body).optString("job_id")
    }

    /** Assistants for "Meet Experts": public, read-only in the database rules. */
    suspend fun agents(): List<Agent> = withContext(Dispatchers.IO) {
        val req = Request.Builder().url("https://nova-ai-2c830-default-rtdb.europe-west1.firebasedatabase.app/ai_agents.json").build()
        http.newCall(req).execute().use { res ->
            val arr = runCatching { JSONArray(res.body?.string().orEmpty()) }.getOrNull() ?: return@use emptyList()
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                Agent(o.optString("title"), o.optString("description"), o.optString("icon_url"), o.optString("instruction_prompt"))
                    .takeIf { it.title.isNotBlank() && it.prompt.isNotBlank() }
            }
        }
    }

    /** Free prompt helper with a daily cap: turns a short idea into a detailed prompt. */
    suspend fun enhance(prompt: String, kind: String): String =
        post("enhance", JSONObject().put("prompt", prompt).put("kind", kind).put("lang", Locale.getDefault().toLanguageTag())).optString("prompt")
}
