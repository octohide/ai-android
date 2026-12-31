package com.sdev.chatassistant.data

import org.json.JSONObject

/** One model from the server catalog (GET /models), the same list iOS shows. */
data class AIModel(
    val id: String,
    val title: String,
    val description: String,
    val kind: String,
    val isFree: Boolean,
    val credits: Int,
    val badge: String?,
)

data class Catalog(val models: List<AIModel>, val defaultChatModel: String?) {
    val chatModels get() = models.filter { it.kind == "chat" }

    companion object {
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
                )
            }
            return Catalog(list, o.optString("default_chat_model").takeIf { it.isNotBlank() })
        }
    }
}
