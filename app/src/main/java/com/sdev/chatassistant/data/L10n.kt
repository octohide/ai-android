package com.sdev.chatassistant.data

import android.content.Context
import org.json.JSONObject
import java.util.Locale

/**
 * UI translations. English text is the key; assets/i18n/<lang>.json maps it to the translation.
 * Missing keys fall back to English, so new strings never break the UI.
 */
object L10n {
    @Volatile private var table: Map<String, String> = emptyMap()

    val supported = listOf("ru", "uk", "es", "pt", "fr", "de", "it", "tr", "pl", "nl", "ar", "hi", "id", "vi", "th", "ja", "ko", "zh-CN", "zh-TW")

    fun init(context: Context, locale: Locale = Locale.getDefault()) {
        val file = fileFor(locale) ?: run { table = emptyMap(); return }
        table = runCatching {
            val json = JSONObject(context.assets.open("i18n/$file.json").bufferedReader().use { it.readText() })
            json.keys().asSequence().associateWith { json.getString(it) }
        }.getOrDefault(emptyMap())
    }

    private fun fileFor(l: Locale): String? {
        val lang = l.language
        if (lang == "zh") {
            val traditional = l.script == "Hant" || l.country in setOf("TW", "HK", "MO")
            return if (traditional) "zh-TW" else "zh-CN"
        }
        val code = if (lang == "in") "id" else lang // old Java code for Indonesian
        return code.takeIf { it in supported }
    }

    fun get(en: String): String = table[en] ?: en
}

/** Translated UI text. */
fun loc(en: String): String = L10n.get(en)
