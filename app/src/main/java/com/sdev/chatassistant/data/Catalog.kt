package com.sdev.chatassistant.data

import org.json.JSONArray
import org.json.JSONObject

/** One model from the server catalog (GET /models), the same list iOS shows. */
data class AIModel(
    val id: String,
    val title: String,
    val description: String,
    val kind: String, // chat | image | video
    val isFree: Boolean,
    val credits: Int,
    val badge: String?,
    /** Photo roles the model takes: first_frame, last_frame, reference. */
    val inputs: List<String> = emptyList(),
    val maxReferenceImages: Int = 0,
    val durations: List<Int> = emptyList(),
    val defaultDuration: Int? = null,
    val creditsPerSecond: Int = 0,
    val aspectRatios: List<String> = emptyList(),
    val cameraControl: Boolean = true,
) {
    fun price(seconds: Int?): Int =
        if (creditsPerSecond > 0 && seconds != null) creditsPerSecond * seconds else credits
}

data class Option(val id: String, val title: String)

/** One photo slot of a template ("Your photo", "Product photo 2"…). */
data class TemplateInput(val role: String, val label: String, val optional: Boolean)

/** A short text the template asks for (e.g. what a talking photo should say). */
data class TemplateText(val label: String, val placeholder: String, val default: String, val maxLength: Int)

/** One-tap preset from the server: the prompt stays on the server, the app only sends photos and text. */
data class VideoTemplate(
    val id: String,
    val title: String,
    val subtitle: String,
    val emoji: String,
    val badge: String?,
    val modelId: String,
    val duration: Int,
    val credits: Int,
    val coverVideoUrl: String?,
    val inputs: List<TemplateInput>,
    val text: TemplateText?,
)

data class Catalog(
    val models: List<AIModel>,
    val defaultChatModel: String?,
    val cameraMoves: List<Option>,
    val lighting: List<Option>,
    val templates: List<VideoTemplate> = emptyList(),
    /** Google Play subscriptions shown on the paywall, best first. */
    val subscriptionIds: List<String> = emptyList(),
    /** What each subscription gives: product id -> credits per refill period. */
    val planCredits: Map<String, Int> = emptyMap(),
    /** One-time credit packs: product id -> credits. */
    val creditPacks: Map<String, Int> = emptyMap(),
) {
    val chatModels get() = models.filter { it.kind == "chat" }
    val imageModels get() = models.filter { it.kind == "image" }
    val videoModels get() = models.filter { it.kind == "video" }

    companion object {
        private fun JSONArray?.strings(): List<String> = (0 until (this?.length() ?: 0)).map { this!!.optString(it) }
        private fun JSONArray?.ints(): List<Int> = (0 until (this?.length() ?: 0)).map { this!!.optInt(it) }.filter { it > 0 }
        private fun JSONArray?.options(): List<Option> = (0 until (this?.length() ?: 0)).mapNotNull {
            val o = this!!.optJSONObject(it) ?: return@mapNotNull null
            Option(o.optString("id"), o.optString("title", o.optString("id")))
        }

        fun parse(o: JSONObject): Catalog {
            val arr = o.optJSONArray("models")
            val list = (0 until (arr?.length() ?: 0)).mapNotNull { i ->
                val m = arr!!.optJSONObject(i) ?: return@mapNotNull null
                AIModel(
                    id = m.optString("id"),
                    title = m.optString("title", m.optString("id")),
                    description = m.optString("description"),
                    kind = m.optString("kind"),
                    isFree = m.optBoolean("is_free"),
                    credits = m.optInt("credits"),
                    badge = m.optString("badge").takeIf { it.isNotBlank() && it != "null" },
                    inputs = m.optJSONArray("inputs").strings(),
                    maxReferenceImages = m.optInt("max_reference_images"),
                    durations = m.optJSONArray("durations").ints(),
                    defaultDuration = m.optInt("default_duration").takeIf { it > 0 },
                    creditsPerSecond = m.optInt("credits_per_second"),
                    aspectRatios = m.optJSONArray("aspect_ratios").strings(),
                    cameraControl = m.optBoolean("camera_control", true),
                )
            }
            val japanese = java.util.Locale.getDefault().language == "ja"
            val tArr = o.optJSONArray("templates")
            val templates = (0 until (tArr?.length() ?: 0)).mapNotNull { i ->
                val t = tArr!!.optJSONObject(i) ?: return@mapNotNull null
                // Japanese texts from l10n.ja when the phone is in Japanese, like iOS.
                val ja = if (japanese) t.optJSONObject("l10n")?.optJSONObject("ja") else null
                fun tr(key: String, jaKey: String = key) = ja?.optString(jaKey)?.takeIf { it.isNotBlank() } ?: t.optString(key)
                val inArr = t.optJSONArray("inputs")
                val jaLabels = ja?.optJSONArray("input_labels")
                val inputs = (0 until (inArr?.length() ?: 0)).map { j ->
                    val x = inArr!!.getJSONObject(j)
                    TemplateInput(x.optString("role"), jaLabels?.optString(j)?.takeIf { it.isNotBlank() } ?: x.optString("label"), x.optBoolean("optional"))
                }
                val ti = t.optJSONObject("text_input")
                VideoTemplate(
                    id = t.optString("id"), title = tr("title"), subtitle = tr("subtitle"), emoji = t.optString("emoji"),
                    badge = t.optString("badge").takeIf { it.isNotBlank() && it != "null" },
                    modelId = t.optString("model_id"), duration = t.optInt("duration"), credits = t.optInt("credits"),
                    coverVideoUrl = t.optString("cover_video_url").takeIf { it.startsWith("http") },
                    inputs = inputs,
                    text = ti?.let {
                        TemplateText(
                            label = ja?.optString("text_label")?.takeIf { s -> s.isNotBlank() } ?: it.optString("label"),
                            placeholder = ja?.optString("text_placeholder")?.takeIf { s -> s.isNotBlank() } ?: it.optString("placeholder"),
                            default = ja?.optString("text_default")?.takeIf { s -> s.isNotBlank() } ?: it.optString("default"),
                            maxLength = it.optInt("max_length", 120),
                        )
                    },
                )
            }
            val billing = o.optJSONObject("billing")
            val plansObj = billing?.optJSONObject("plans")
            val packsObj = billing?.optJSONObject("credit_packs")
            val planCredits = plansObj?.keys()?.asSequence()?.associateWith { plansObj.optJSONObject(it)?.optInt("credits") ?: 0 } ?: emptyMap()
            val creditPacks = packsObj?.keys()?.asSequence()?.associateWith { packsObj.optInt(it) }?.toList()?.sortedBy { it.second }?.toMap() ?: emptyMap()
            return Catalog(
                subscriptionIds = billing?.optJSONArray("google_paywall_products").strings().ifEmpty {
                    listOf("ai_chat_annually_5999", "ai_chat_semiannual_6999", "ai_chat_quarterly_4499", "ai_chat_monthly_1999", "ai_chat_weekly_899")
                },
                planCredits = planCredits,
                creditPacks = creditPacks,
                templates = templates,
                models = list,
                defaultChatModel = o.optString("default_chat_model").takeIf { it.isNotBlank() },
                cameraMoves = o.optJSONArray("camera_moves").options(),
                lighting = o.optJSONArray("lighting").options(),
            )
        }
    }
}

/** An image or video the user generated (GET /creations), kept on the server like on iOS. */
data class Creation(
    val id: String,
    val kind: String,
    val modelId: String,
    val modelTitle: String,
    val prompt: String,
    val status: String, // pending | done | failed
    val url: String?,
    val error: String?,
    val createdAt: Long,
    val credits: Int,
) {
    val isVideo get() = kind == "video"

    companion object {
        fun parse(o: JSONObject) = Creation(
            id = o.optString("id"),
            kind = o.optString("kind"),
            modelId = o.optString("model_id"),
            modelTitle = o.optString("model_title"),
            prompt = o.optString("prompt"),
            status = o.optString("status"),
            url = o.optString("url").takeIf { it.isNotBlank() && it != "null" },
            error = o.optString("error").takeIf { it.isNotBlank() && it != "null" },
            createdAt = o.optLong("created_at"),
            credits = o.optInt("credits"),
        )
    }
}

/** A ready-made assistant from the database (ai_agents): its instructions open a new chat, like on iOS. */
data class Agent(val title: String, val description: String, val iconUrl: String, val prompt: String)

/** A photo the user picked, ready to send: role + "data:image/jpeg;base64,…". */
data class InputImage(val role: String, val dataUrl: String)
