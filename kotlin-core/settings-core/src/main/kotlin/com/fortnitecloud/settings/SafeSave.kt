/**
 * The safe path between the bytes Epic keeps and the editor on the phone.
 *
 * Three rules live here, and each has a test:
 *
 * * a read never throws. A part this module cannot decode is logged in one line, and the
 *   rest of the file is kept exactly as it arrived, so a save writes back what was read;
 * * a save is all or nothing. A file with an unreadable part, or a cloud wrapper of a
 *   version this app does not know, answers one plain sentence and gives no bytes;
 * * the upload request is the Python one: same method, same URL, the same two headers in
 *   the same order and casing, and the same body bytes.
 */
package com.fortnitecloud.settings

/** Where the settings editor puts one line per thing it could not read. */
object SettingsLog {
    /** Set by the app so a line reaches the Log screen. Tests set their own. */
    @Volatile
    var sink: (String) -> Unit = {}

    internal fun add(line: String) {
        val write = sink
        runCatching { write(line) }
    }
}

/**
 * One settings file as the editor sees it.
 *
 * [file] is null when the bytes could not be read at all. [original] is always the bytes that
 * arrived, so nothing is lost: a save of an unreadable file gives those bytes back unchanged,
 * and [buildBytes] refuses instead of writing a partial file.
 */
class LoadedSettings(
    val file: SettingsFile?,
    val original: ByteArray,
    val problems: List<String>,
    /** The byte offset of the setting that stopped the read, or null when it did not stop. */
    val stoppedAtByte: Int? = null
) {
    /** True when every part of the file was read. */
    val readable: Boolean get() = file != null && problems.isEmpty()

    /**
     * True when some settings were read and the list stopped before its end. Those settings
     * are in [file] and can be shown; the file itself must never be written back.
     */
    val partial: Boolean get() = file != null && problems.isNotEmpty()

    /** The bytes a save would write. An unread or partial file gives its own bytes back. */
    fun toBytes(): ByteArray = if (problems.isEmpty()) file?.toBytes() ?: original else original

    /**
     * The bytes to upload, or one plain sentence.
     *
     * Nothing is written when the file has a part this app cannot read, when the cloud
     * wrapper is a version it does not know, or when the file is cut short. A partial file
     * would lose the rest of his settings, so the editor changes nothing on disk.
     */
    fun buildBytes(): ByteArray {
        if (file == null) throw SettingsFileError(CANNOT_SAVE)
        if (problems.isNotEmpty()) throw SettingsFileError(CANNOT_SAVE)
        return file.buildBytes()
    }

    companion object {
        const val CANNOT_SAVE =
            "This settings file has a part this app cannot read, so nothing was saved."
    }
}

/**
 * Said when not one setting could be read. The internal reason stays in [LoadedSettings.problems]
 * for the log; it is never spoken, because it is a code.
 */
const val UNREADABLE_SENTENCE =
    "A part of the settings file could not be read, so no setting was shown and nothing was changed."

/** One plain sentence for a file that stopped at setting [number]. */
fun stoppedAtSentence(number: Int): String =
    "The file stopped at setting $number, so the settings before it are kept and the rest are not shown."

/**
 * Read a settings file without ever throwing.
 *
 * The one sentence per problem goes to [log]. Every problem is also kept in
 * [LoadedSettings.problems], so a caller can stop a save before it starts.
 */
fun loadSettings(data: ByteArray, log: (String) -> Unit = SettingsLog.sink): LoadedSettings {
    fun say(line: String) {
        log(line)
    }
    if (data.isEmpty()) {
        say("The settings file is empty, so no setting could be read.")
        return LoadedSettings(null, data, listOf("empty file"))
    }
    return try {
        val recovered = parseFileRecovering(data)
        if (recovered.recovered.complete) {
            LoadedSettings(recovered.file, data, emptyList())
        } else {
            val sentence = stoppedAtSentence(recovered.recovered.kept + 1)
            say(sentence)
            LoadedSettings(
                recovered.file,
                data,
                listOf(sentence),
                recovered.recovered.stoppedAtByte
            )
        }
    } catch (e: SettingsFileError) {
        say(UNREADABLE_SENTENCE)
        LoadedSettings(null, data, listOf(e.message ?: "unreadable"))
    } catch (e: Exception) {
        say(UNREADABLE_SENTENCE)
        LoadedSettings(null, data, listOf(e.message ?: e.javaClass.simpleName))
    }
}

/**
 * The bytes to upload for this file, or one plain sentence.
 *
 * The cloud wrapper carries a tag and a version. This app knows version 1; anything else is
 * a file it must not write, because the next game update would not read it back.
 */
fun SettingsFile.buildBytes(): ByteArray {
    val wrapper = wrapper ?: return toBytes()
    if (wrapper.second != CLOUD_VERSION) {
        throw SettingsFileError(
            "The settings file is a version this app does not know, so nothing was saved."
        )
    }
    return toBytes()
}

/** The one cloud wrapper version this app writes. */
const val CLOUD_VERSION = 1L

/**
 * The editor's upload request for one settings file, in the shape Python builds.
 *
 * Python:
 *
 * ```
 * encoded_filename = quote(unique_filename, safe="")
 * url = f"{base_url}/fortnite/api/cloudstorage/user/{account_id}/{encoded_filename}"
 * headers = {"Authorization": f"bearer {token}", "Content-Type": "application/octet-stream"}
 * requests.put(url, headers=headers, data=file_data)
 * ```
 *
 * The order of the two headers is the order Python's `requests` sends them.
 */
data class SettingsUpload(
    val method: String,
    val url: String,
    val headers: List<Pair<String, String>>,
    val body: ByteArray
) {
    /** The request as text, so a test can compare it byte for byte with Python's answer. */
    fun render(): String {
        val lines = mutableListOf("$method $url")
        headers.forEach { (name, value) -> lines.add("$name: " + value) }
        return lines.joinToString("\n") + "\n\n" + String(body, Charsets.ISO_8859_1)
    }
}

object SettingsUploadRequest {

    const val BASE_URL = "https://fortnite-public-service-prod11.ol.epicgames.com"

    /** The one file the Python editor reads and writes. */
    const val FILE = "ClientSettings.Sav"

    fun url(accountId: String, uniqueFilename: String): String =
        BASE_URL + "/fortnite/api/cloudstorage/user/" + percentEncode(accountId) + "/" +
            percentEncode(uniqueFilename)

    fun of(accountId: String, uniqueFilename: String, token: String, body: ByteArray): SettingsUpload =
        SettingsUpload(
            method = "PUT",
            url = url(accountId, uniqueFilename),
            headers = listOf(
                "Authorization" to "bearer " + token,
                "Content-Type" to "application/octet-stream"
            ),
            body = body
        )

    /**
     * Python's `urllib.parse.quote(value, safe="")`: every byte outside the unreserved set
     * becomes `%XX` with upper-case hex. A space is `%20`, never a plus.
     */
    fun percentEncode(value: String): String {
        val out = StringBuilder()
        for (byte in value.toByteArray(Charsets.UTF_8)) {
            val b = byte.toInt() and 0xFF
            val unreserved = (b in 'A'.code..'Z'.code) || (b in 'a'.code..'z'.code) ||
                (b in '0'.code..'9'.code) || b == '-'.code || b == '_'.code ||
                b == '.'.code || b == '~'.code
            if (unreserved) {
                out.append(b.toChar())
            } else {
                out.append('%')
                out.append(HEX[b shr 4])
                out.append(HEX[b and 0x0F])
            }
        }
        return out.toString()
    }

    private val HEX = "0123456789ABCDEF".toCharArray()
}
