package com.fortnitecloudsync.partysocial

import kotlinx.datetime.Clock

import com.fortnitecloudsync.eosparties.Json
import java.time.Instant
import java.time.OffsetDateTime
import java.util.Base64
import java.util.UUID

// The chat record shapes, ported from FA11y's epic_chat.py.
//
// A message travels as a base64 body that holds JSON:
//   {"mid","sid","rid","msg","tst","seq","rec","mts","cty"}
// The same JSON in the same key order, with Python's separators and its
// ensure_ascii escaping, is what the game and FA11y sign, so this file builds it
// in that order and no other.
/**
 * One conversation, with only the fields the answer carried.
 *
 * A field the answer left out stays null. It used to become a value (`dm`, `0`,
 * `true`), so a missing type was spoken as a direct message and a missing count
 * as nothing unread, which are facts the service never gave.
 */
data class Conversation(
    val id: String,
    /** The conversation's type, or null when the answer did not name one. */
    val type: String? = null,
    val members: List<String>,
    /** Unread messages, or null when the answer did not say. */
    val unread: Int? = null,
    /** Reportable, or null when the answer did not say. */
    val reportable: Boolean? = null
) {
    fun otherMember(me: String): String = members.firstOrNull { it != me }.orEmpty()
}

data class ChatMessage(
    val id: String,
    val conversationId: String,
    val senderId: String,
    val text: String,
    val sentAt: Instant? = null,
    val conversationType: String = "dm"
)

object ChatBody {

    /** One sentence for a message page with a present but malformed message. */
    const val UNREADABLE = "I could not load your messages."

    // Port of build_body: base64 of the JSON, standard alphabet, padding kept.
    fun build(
        senderId: String,
        conversationId: String,
        text: String,
        messageId: String = UUID.randomUUID().toString().replace("-", "").uppercase(),
        sentAtSeconds: Long = Clock.System.now().epochSeconds
    ): String {
        val payload = linkedMapOf<String, Any?>(
            "mid" to messageId,
            "sid" to senderId,
            "rid" to conversationId,
            "msg" to text,
            "tst" to sentAtSeconds,
            "seq" to 1,
            "rec" to true,
            "mts" to emptyList<Any?>(),
            "cty" to "Persistent"
        )
        return Base64.getEncoder().encodeToString(Json.write(payload).toByteArray(Charsets.UTF_8))
    }

    // Port of decode_body: the JSON inside a body, or an empty map when the body
    // is not one. Python pads the text first and drops trailing NUL bytes.
    fun decode(body: String): Map<String, Any?> {
        val padded = body + "=".repeat((4 - body.length % 4) % 4)
        return try {
            val raw = Base64.getMimeDecoder().decode(padded)
            var end = raw.size
            while (end > 0 && raw[end - 1].toInt() == 0) end--
            Json.mapOrNull(Json.parse(String(raw, 0, end, Charsets.UTF_8))).orEmpty()
        } catch (e: Exception) {
            emptyMap()
        }
    }

    // Port of parse_message. A true system entry has no message object, so it
    // is skipped; a present message that is malformed fails the whole page.
    fun parseMessage(
        item: Map<String, Any?>,
        conversationId: String,
        conversationType: String
    ): ChatMessage? {
        val rawMessage = item["message"] ?: return null
        // A plain system note carries no message body to parse.
        if (rawMessage is String) return null
        val message = Json.mapOrNull(rawMessage) ?: throw ChatException(null, UNREADABLE)
        val bodyText = Json.text(message["body"])?.takeIf { it.isNotEmpty() }
            ?: throw ChatException(null, UNREADABLE)
        val body = decode(bodyText)
        val text = Json.text(body["msg"]) ?: throw ChatException(null, UNREADABLE)
        return ChatMessage(
            id = Json.text(item["msgId"]) ?: Json.text(body["mid"]).orEmpty(),
            conversationId = conversationId.ifEmpty { Json.text(item["conversationId"]).orEmpty() },
            senderId = Json.text(item["senderId"]) ?: Json.text(body["sid"]).orEmpty(),
            text = text,
            sentAt = parseTime(Json.text(item["createdAt"])),
            conversationType = conversationType
        )
    }

    // Python's parse_time: an ISO 8601 string, or null.
    fun parseTime(text: String?): Instant? {
        if (text.isNullOrEmpty()) return null
        return try {
            Instant.parse(text)
        } catch (e: Exception) {
            try {
                OffsetDateTime.parse(text).toInstant()
            } catch (e2: Exception) {
                null
            }
        }
    }
}
