package com.fortnitecloudsync.partysocial

import com.fortnitecloudsync.eosparties.Json
import java.time.Instant
import java.util.Base64

// Conversations, history and sending, ported from FA11y's EpicChat (epic_chat.py).
//
// Paths, all under the chat base:
//   GET  /users/{me}/conversations
//   GET  /users/{me}/conversations/dm/{friendId}
//   GET  /conversations/{id}/messages?requestingAccountId={me}
//   POST /conversations/{id}/messages?fromAccountId={me}
//
// A read answer is kept for five seconds, because the social screen asks for it
// on every draw and the service counts requests. A 429 parks all reads until the
// service's Retry-After has passed, and the last answer is served meanwhile.
class EpicChat(
    private val api: ChatApi,
    private val keys: ChatKey,
    private val selfAccountId: String,
    private val now: () -> Long = System::currentTimeMillis,
    private val newMessageId: () -> String = {
        java.util.UUID.randomUUID().toString().replace("-", "").uppercase()
    }
) {

    private class Cached(val at: Long, val data: Map<String, Any?>)

    private val lock = Any()
    private val cache = HashMap<String, Cached>()
    private val directConversationIds = HashMap<String, String>()

    /** Friends whose direct conversation did not exist yet, with when that was read. */
    private val noDirectConversation = HashMap<String, Long>()
    private var retryAt = 0L

    fun conversations(): List<Conversation> {
        val data = read("/users/$selfAccountId/conversations", requiredListKey = "conversations")
        return Json.listOrNull(data["conversations"]).orEmpty().map { item ->
            val record = Json.mapOrNull(item) ?: throw ChatException(null, UNREADABLE)
            val id = Json.text(record["conversationId"]).orEmpty()
            if (id.isEmpty()) throw ChatException(null, UNREADABLE)
            // A field the answer left out stays null. Nothing here fills a gap
            // with a value the service did not send.
            Conversation(
                id = id,
                type = Json.text(record["type"]),
                members = readMembers(record),
                unread = unreadOf(record),
                reportable = record["isReportable"] as? Boolean
            )
        }
    }

    /** A missing unread count stays null; a present one must be a whole Int. */
    private fun unreadOf(record: Map<String, Any?>): Int? {
        if (!record.containsKey("unreadCount") || record["unreadCount"] == null) return null
        val number = record["unreadCount"] as? Number ?: throw ChatException(null, UNREADABLE)
        val value = number.toDouble()
        if (!value.isFinite() || value != Math.rint(value) ||
            value < Int.MIN_VALUE.toDouble() || value > Int.MAX_VALUE.toDouble()
        ) {
            throw ChatException(null, UNREADABLE)
        }
        return number.toInt()
    }

    /** A present member list must be a list of non-blank strings. */
    private fun readMembers(record: Map<String, Any?>): List<String> {
        if (!record.containsKey("members")) return emptyList()
        val raw = Json.listOrNull(record["members"]) ?: throw ChatException(null, UNREADABLE)
        val out = ArrayList<String>(raw.size)
        for (item in raw) {
            val text = Json.text(item)
            if (text.isNullOrBlank()) throw ChatException(null, UNREADABLE)
            out.add(text)
        }
        return out
    }

    fun directConversationId(friendId: String): String {
        return conversationIdOrNull(friendId)
            ?: throw ChatException(null, "I could not open a conversation with them.")
    }

    /**
     * The direct conversation with one friend, or null when there is none yet.
     *
     * Epic answers `{"active":false}` and no id for a friend he has never
     * messaged. That answer is kept, so the same lookup is not sent again when he
     * presses Send in a chat he just opened: the open and the send are one
     * lookup, and the first message goes on the whisper route alone. It also
     * means a first whisper opens an empty chat instead of a failure sentence.
     */
    fun conversationIdOrNull(friendId: String): String? {
        synchronized(lock) {
            directConversationIds[friendId]?.let { return it }
            val missedAt = noDirectConversation[friendId]
            if (missedAt != null && now() - missedAt < NO_DIRECT_TTL_MS) return null
            if (missedAt != null) noDirectConversation.remove(friendId)
        }
        val data = read("/users/$selfAccountId/conversations/dm/$friendId")
        val id = Json.text(data["conversationId"]).orEmpty()
        synchronized(lock) {
            if (id.isEmpty()) {
                noDirectConversation[friendId] = now()
                return null
            }
            noDirectConversation.remove(friendId)
            directConversationIds[friendId] = id
        }
        return id
    }

    /**
     * Forget that a friend had no direct conversation yet, after a whisper
     * started one. The next lookup sends a real read, so the opened chat is not
     * the cached empty answer.
     */
    fun clearDirectConversationMiss(friendId: String) {
        synchronized(lock) {
            noDirectConversation.remove(friendId)
            cache.remove("/users/$selfAccountId/conversations/dm/$friendId")
        }
    }

    // Oldest first, as FA11y sorts them.
    fun messages(conversationId: String, conversationType: String = "dm"): List<ChatMessage> {
        val data = read(
            "/conversations/$conversationId/messages?requestingAccountId=$selfAccountId",
            requiredListKey = "page"
        )
        return Json.listOrNull(data["page"]).orEmpty()
            .map { item ->
                val record = Json.mapOrNull(item) ?: throw ChatException(null, UNREADABLE)
                ChatBody.parseMessage(record, conversationId, conversationType)
            }
            .filterNotNull()
            .sortedBy { it.sentAt ?: Instant.EPOCH }
    }

    // Sends a message. The body is signed with the app's own key, because the
    // game checks the signature before it shows the message.
    fun send(conversationId: String, recipients: List<String>, text: String, party: Boolean = false) {
        val clean = text.trim()
        if (clean.isEmpty()) throw ChatException(null, "The message is empty.")

        val registered = keys.get()
        val body = ChatBody.build(
            senderId = selfAccountId,
            conversationId = conversationId,
            text = clean,
            messageId = newMessageId(),
            sentAtSeconds = now() / 1000
        )
        // The signature covers the base64 text as UTF-8 plus one NUL byte.
        val signature = Ed25519.sign(registered.privateKey, body.toByteArray(Charsets.UTF_8) + byteArrayOf(0))
        val metadata = linkedMapOf<String, Any?>(
            "TmV" to "2",
            "Pub" to registered.jwt,
            "Sig" to Base64.getEncoder().encodeToString(signature),
            "PlfNm" to "WIN",
            "PlfId" to selfAccountId
        )
        if (party) metadata["NPM"] = "1"

        val path = "/conversations/$conversationId/messages?fromAccountId=$selfAccountId"
        var reportable = true
        var response: com.fortnitecloudsync.eosparties.PartyResponse? = null
        for (attempt in 0..1) {
            val request = Json.write(
                linkedMapOf<String, Any?>(
                    "allowedRecipients" to recipients.filter { it != selfAccountId },
                    "message" to linkedMapOf("body" to body),
                    "isReportable" to reportable,
                    "metadata" to metadata
                )
            )
            response = api.call("POST", path, request)
            if (response.isSuccess) {
                forgetConversation(conversationId)
                return
            }
            // The flag has to match the conversation's. Try the other value once.
            if (response.status == 409 && response.body.contains("is_reportable_mismatch")) {
                reportable = !reportable
                continue
            }
            break
        }
        throw ChatException(response?.status, "I could not send the message.")
    }

    fun sendDirect(friendId: String, text: String) {
        send(directConversationId(friendId), listOf(friendId), text)
    }

    /** A sent message makes the read cache for that conversation stale at once. */
    private fun forgetConversation(conversationId: String) {
        synchronized(lock) {
            val stale = cache.keys.filter { key ->
                key.contains("/conversations/$conversationId/") ||
                    key == "/users/$selfAccountId/conversations"
            }
            stale.forEach { cache.remove(it) }
        }
    }

    private fun read(path: String, requiredListKey: String? = null): Map<String, Any?> {
        val (cached, parked) = synchronized(lock) { cache[path] to (now() < retryAt) }
        if (cached != null && (now() - cached.at < READ_CACHE_MILLIS || parked)) return cached.data
        if (parked) throw ChatException(null, RATE_LIMITED)

        val response = api.call("GET", path)
        if (response.status == 429) {
            synchronized(lock) { retryAt = now() + maxOf(1, waitSeconds(response)) * 1000 }
            cached?.let { return it.data }
            throw ChatException(429, RATE_LIMITED)
        }
        if (!response.isSuccess) throw ChatException(response.status, "I could not load your messages.")

        val parsed = try {
            Json.mapOrNull(Json.parse(response.body))
        } catch (e: Exception) {
            null
        }
        // A 2xx body that is not a JSON object is a failed read, not an empty chat.
        val data = parsed ?: throw ChatException(null, "I could not load your messages.")
        // A 2xx object without the expected list is unreadable, not an empty list.
        if (requiredListKey != null && Json.listOrNull(data[requiredListKey]) == null) {
            throw ChatException(null, "I could not load your messages.")
        }
        synchronized(lock) { cache[path] = Cached(now(), data) }
        return data
    }

    // Retry-After, else the retryAfter field, else a minute.
    private fun waitSeconds(response: com.fortnitecloudsync.eosparties.PartyResponse): Long {
        response.header("Retry-After")?.trim()?.toDoubleOrNull()?.let { value ->
            if (value.isFinite() && value > 0) return clampWait(value)
        }
        val field = try {
            Json.mapOrNull(Json.parse(response.body))?.get("retryAfter")
        } catch (e: Exception) {
            null
        }
        val number = field as? Number
        if (number != null) {
            val value = number.toDouble()
            if (value.isFinite() && value > 0) return clampWait(value)
        }
        return 60
    }

    private fun clampWait(value: Double): Long {
        if (value >= MAX_RETRY_AFTER_SECONDS.toDouble()) return MAX_RETRY_AFTER_SECONDS
        return value.toLong().coerceAtLeast(1L)
    }

    companion object {
        const val READ_CACHE_MILLIS = 5_000L
        const val MAX_RETRY_AFTER_SECONDS = 86_400L

        private const val UNREADABLE = "I could not load your messages."

        /** How long a "no direct conversation yet" answer is kept before re-checking. */
        const val NO_DIRECT_TTL_MS = 30_000L
        const val RATE_LIMITED = "Epic is limiting chat requests for a moment. Messages will be available shortly."
    }
}
