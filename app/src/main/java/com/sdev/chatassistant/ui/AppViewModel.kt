package com.sdev.chatassistant.ui

import com.sdev.chatassistant.data.loc

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.sdev.chatassistant.data.AIModel
import com.sdev.chatassistant.data.Api
import com.sdev.chatassistant.data.ApiError
import com.sdev.chatassistant.data.Catalog
import com.sdev.chatassistant.data.Chat
import com.sdev.chatassistant.data.ChatMessage
import com.sdev.chatassistant.data.ChatStore
import com.sdev.chatassistant.data.Creation
import com.sdev.chatassistant.data.InputImage
import com.sdev.chatassistant.data.Agent
import com.sdev.chatassistant.data.VideoTemplate
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class AppViewModel(app: Application) : AndroidViewModel(app) {
    private val store = ChatStore(app)

    var catalog by mutableStateOf<Catalog?>(null); private set
    var catalogError by mutableStateOf<String?>(null); private set
    var chats by mutableStateOf(store.load()); private set
    var sending by mutableStateOf(false); private set
    var sendError by mutableStateOf<ApiError?>(null)

    var balance by mutableStateOf<Int?>(null); private set
    var creations by mutableStateOf<List<Creation>>(emptyList()); private set
    var creationsLoading by mutableStateOf(false); private set
    var generating by mutableStateOf(false); private set
    var generateError by mutableStateOf<ApiError?>(null)
    private var poller: Job? = null

    /** Which tab the Create screen opens on (the home quick actions set it). */
    var createKind by mutableStateOf("video")
    var agents by mutableStateOf<List<Agent>>(emptyList()); private set

    init {
        loadCatalog()
        refreshBalance()
        viewModelScope.launch { runCatching { Api.agents() }.onSuccess { agents = it } }
        // A purchase the server accepted updates the balance chip everywhere.
        viewModelScope.launch { com.sdev.chatassistant.data.Billing.balance.collect { b -> if (b != null) { balance = b; sendError = null; generateError = null } } }
    }

    /** Signed-in email, or null for a guest. */
    var email by mutableStateOf(com.sdev.chatassistant.data.Account.email)
    var accountMessage by mutableStateOf<String?>(null)

    var signingIn by mutableStateOf(false)

    fun signInWithGoogle(activity: android.app.Activity) {
        if (signingIn) return
        signingIn = true
        accountMessage = loc("Signing in…")
        viewModelScope.launch {
            val r = kotlinx.coroutines.withTimeoutOrNull(90_000) {
                com.sdev.chatassistant.data.Account.signInWithGoogle(activity)
            } ?: com.sdev.chatassistant.data.Account.Result.Failed(loc("Google sign-in timed out (no answer from Google)."))
            signingIn = false
            email = com.sdev.chatassistant.data.Account.email
            accountMessage = when (r) {
                is com.sdev.chatassistant.data.Account.Result.Linked -> loc("Signed in. Your credits and creations are saved to %s.").format(email)
                is com.sdev.chatassistant.data.Account.Result.Switched -> loc("Signed in to your existing account %s.").format(email)
                is com.sdev.chatassistant.data.Account.Result.Canceled -> loc("Sign-in canceled")
                is com.sdev.chatassistant.data.Account.Result.Failed -> r.message
            }
            if (r is com.sdev.chatassistant.data.Account.Result.Switched) accountChanged()
        }
    }

    var codeMessage by mutableStateOf<String?>(null)
    var redeeming by mutableStateOf(false)

    fun redeemCode(code: String) {
        if (redeeming || code.isBlank()) return
        redeeming = true
        codeMessage = null
        viewModelScope.launch {
            runCatching { Api.redeemCode(code.trim()) }
                .onSuccess { balance = it; codeMessage = loc("Code accepted. Balance:") + " ⚡$it" }
                .onFailure { codeMessage = it.message ?: loc("Could not redeem the code") }
            redeeming = false
        }
    }

    fun signOut() {
        viewModelScope.launch {
            runCatching { com.sdev.chatassistant.data.Account.signOut() }
            email = null
            accountMessage = null
            accountChanged()
        }
    }

    /** Another account is active: reload what belongs to it. */
    private fun accountChanged() {
        creations = emptyList()
        balance = null
        refreshBalance()
        viewModelScope.launch { runCatching { Api.creations() }.onSuccess { creations = it } }
        com.sdev.chatassistant.data.Billing.restore()
    }

    fun template(id: String): VideoTemplate? = catalog?.templates?.firstOrNull { it.id == id }

    /** An assistant opens a chat and sends its instructions right away (as on iOS). */
    fun startAgentChat(agent: Agent): String? {
        val modelId = defaultModelId() ?: return null
        val id = newChat(modelId)
        send(id, agent.prompt)
        return id
    }

    fun runTemplate(t: VideoTemplate, images: List<InputImage>, text: String?, onStarted: () -> Unit) {
        if (generating) return
        generating = true
        generateError = null
        viewModelScope.launch {
            try {
                Api.template(t.id, images, text)
                onStarted()
                creations = Api.creations()
                refreshBalance()
                pollPending()
            } catch (e: ApiError) {
                generateError = e
            } catch (e: Exception) {
                generateError = ApiError("network", e.message ?: loc("Network error"))
            } finally {
                generating = false
            }
        }
    }

    fun refreshBalance() {
        viewModelScope.launch { runCatching { Api.balance() }.onSuccess { balance = it } }
    }

    fun loadCreations() {
        creationsLoading = true
        viewModelScope.launch {
            runCatching { Api.creations() }.onSuccess { creations = it }
            creationsLoading = false
            pollPending()
        }
    }

    /** Videos take 1–3 minutes: ask the server every 6 s while any is pending (it checks the provider). */
    private fun pollPending() {
        if (poller?.isActive == true) return
        poller = viewModelScope.launch {
            while (isActive) {
                val pending = creations.filter { it.status == "pending" && it.isVideo }
                if (pending.isEmpty()) break
                delay(6000)
                var changed = false
                for (c in pending) {
                    val status = runCatching { Api.videoStatus(c.id) }.getOrNull() ?: continue
                    if (status != "pending") changed = true
                }
                if (changed) {
                    runCatching { Api.creations() }.onSuccess { creations = it }
                    refreshBalance()
                }
            }
        }
    }

    fun creation(id: String) = creations.firstOrNull { it.id == id }

    /** Starts an image (ready in seconds) or a video (1–3 min). onStarted runs when the server accepted it. */
    fun generate(
        model: AIModel, prompt: String, images: List<InputImage>,
        duration: Int?, aspect: String?, camera: String?, light: String?, onStarted: () -> Unit,
    ) {
        if (generating) return
        generating = true
        generateError = null
        viewModelScope.launch {
            try {
                if (model.kind == "video") Api.startVideo(model.id, prompt, duration, aspect, camera, light, images)
                else Api.image(model.id, prompt, images)
                onStarted()
                creations = Api.creations()
                refreshBalance()
                pollPending()
            } catch (e: ApiError) {
                generateError = e
            } catch (e: Exception) {
                generateError = ApiError("network", e.message ?: loc("Network error"))
            } finally {
                generating = false
            }
        }
    }

    suspend fun enhance(prompt: String, kind: String): String? = runCatching { Api.enhance(prompt, kind) }.getOrNull()

    fun deleteCreation(id: String) {
        creations = creations.filterNot { it.id == id }
        viewModelScope.launch { runCatching { Api.deleteCreation(id) } }
    }

    suspend fun report(c: Creation, reason: String): Boolean = runCatching { Api.report(c, reason) }.isSuccess

    fun loadCatalog() {
        catalogError = null
        viewModelScope.launch {
            runCatching { Api.catalog() }
                .onSuccess { catalog = it }
                .onFailure { catalogError = it.message ?: loc("Network error") }
        }
    }

    fun model(id: String?): AIModel? = catalog?.models?.firstOrNull { it.id == id }

    fun defaultModelId(): String? {
        val c = catalog ?: return null
        return c.defaultChatModel?.takeIf { id -> c.chatModels.any { it.id == id } } ?: c.chatModels.firstOrNull()?.id
    }

    fun chat(id: String): Chat? = chats.firstOrNull { it.id == id }

    fun newChat(modelId: String): String {
        val chat = Chat(modelId = modelId)
        update(chat)
        return chat.id
    }

    fun setModel(chatId: String, modelId: String) {
        chat(chatId)?.let { update(it.copy(modelId = modelId)) }
    }

    fun delete(chatId: String) {
        chats = chats.filterNot { it.id == chatId }
        store.save(chats)
    }

    fun send(chatId: String, text: String) {
        val chat = chat(chatId) ?: return
        val trimmed = text.trim()
        if (trimmed.isEmpty() || sending) return
        val withUser = chat.copy(messages = chat.messages + ChatMessage("user", trimmed), updatedAt = System.currentTimeMillis())
        update(withUser)
        sending = true
        sendError = null
        viewModelScope.launch {
            try {
                val reply = Api.chat(withUser.modelId, withUser.messages)
                update(withUser.copy(messages = withUser.messages + ChatMessage("assistant", reply), updatedAt = System.currentTimeMillis()))
            } catch (e: ApiError) {
                sendError = e
            } catch (e: Exception) {
                sendError = ApiError("network", e.message ?: loc("Network error"))
            } finally {
                sending = false
            }
        }
    }

    private fun update(chat: Chat) {
        chats = (listOf(chat) + chats.filterNot { it.id == chat.id }).sortedByDescending { it.updatedAt }
        store.save(chats.filter { it.messages.isNotEmpty() })
    }
}
