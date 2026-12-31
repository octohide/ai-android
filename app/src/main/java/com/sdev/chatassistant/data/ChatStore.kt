package com.sdev.chatassistant.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

data class ChatMessage(val role: String, val content: String)

data class Chat(
    val id: String = UUID.randomUUID().toString(),
    val modelId: String,
    val messages: List<ChatMessage> = emptyList(),
    val updatedAt: Long = System.currentTimeMillis(),
) {
    val title: String get() = messages.firstOrNull { it.role == "user" }?.content?.take(60) ?: "New chat"
}

/** Chat history kept on the phone (one JSON file). */
class ChatStore(context: Context) {
    private val file = File(context.filesDir, "chats.json")

    fun load(): List<Chat> = runCatching {
        val arr = JSONArray(file.readText())
        (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            val msgs = o.getJSONArray("messages")
            Chat(
                id = o.getString("id"),
                modelId = o.getString("modelId"),
                messages = (0 until msgs.length()).map { j ->
                    val m = msgs.getJSONObject(j); ChatMessage(m.getString("role"), m.getString("content"))
                },
                updatedAt = o.optLong("updatedAt"),
            )
        }.sortedByDescending { it.updatedAt }
    }.getOrDefault(emptyList())

    fun save(chats: List<Chat>) {
        val arr = JSONArray()
        chats.forEach { c ->
            val msgs = JSONArray()
            c.messages.forEach { msgs.put(JSONObject().put("role", it.role).put("content", it.content)) }
            arr.put(JSONObject().put("id", c.id).put("modelId", c.modelId).put("updatedAt", c.updatedAt).put("messages", msgs))
        }
        file.writeText(arr.toString())
    }
}
