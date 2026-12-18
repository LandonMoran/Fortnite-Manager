package com.fortnitecloud.endpoint.auth

import com.fortnitecloud.endpoint.http.stringOrNull
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.io.IOException
import java.nio.charset.StandardCharsets
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.FileSystems
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.nio.file.attribute.FileAttribute
import java.nio.file.attribute.PosixFilePermission
import java.nio.file.attribute.PosixFilePermissions
import java.time.Instant
import java.time.OffsetDateTime

/**
 * Saves and loads the session in one JSON file.
 *
 * Security rules:
 * - The file is created with owner read and write only (`rw-------`), also on the
 *   temporary file that is renamed into place.
 * - The directory is created with owner-only access when this store creates it.
 * - The file holds live tokens. Treat it like a password and never commit it.
 *
 * Android: pass `File(context.filesDir, "session.json").toPath()` so the file lives
 * in the app's private storage.
 */
class SessionStore @JvmOverloads constructor(
    val file: Path = defaultFile(),
) {

    private val posix: Boolean =
        FileSystems.getDefault().supportedFileAttributeViews().contains("posix")

    /** Returns the saved session, or null when no file exists. */
    fun load(): EpicSession? {
        if (Files.notExists(file)) return null
        val text = try {
            Files.readString(file, StandardCharsets.UTF_8)
        } catch (e: IOException) {
            throw IOException("Cannot read the session file at $file.", e)
        }
        return parse(text)
    }

    /** Saves [session] and replaces the old file in one atomic move when possible. */
    fun save(session: EpicSession) {
        val directory = file.toAbsolutePath().parent
            ?: throw IOException("The session path has no parent directory: $file")
        ensureDirectory(directory)

        val attributes: Array<FileAttribute<*>> =
            if (posix) arrayOf(PosixFilePermissions.asFileAttribute(OWNER_ONLY_FILE)) else emptyArray()
        val temporary = Files.createTempFile(directory, ".session-", ".tmp", *attributes)
        try {
            restrict(temporary)
            Files.write(
                temporary,
                toJson(session).toString().toByteArray(StandardCharsets.UTF_8),
                StandardOpenOption.TRUNCATE_EXISTING,
                StandardOpenOption.WRITE,
            )
            try {
                Files.move(
                    temporary,
                    file,
                    StandardCopyOption.REPLACE_EXISTING,
                    StandardCopyOption.ATOMIC_MOVE,
                )
            } catch (e: AtomicMoveNotSupportedException) {
                Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING)
            }
            restrict(file)
        } finally {
            Files.deleteIfExists(temporary)
        }
    }

    /** Removes the session file, if it exists. */
    fun delete() {
        Files.deleteIfExists(file)
    }

    private fun ensureDirectory(directory: Path) {
        if (Files.exists(directory)) return
        if (posix) {
            Files.createDirectories(
                directory,
                PosixFilePermissions.asFileAttribute(OWNER_ONLY_DIRECTORY),
            )
        } else {
            Files.createDirectories(directory)
        }
    }

    private fun restrict(path: Path) {
        if (posix) {
            Files.setPosixFilePermissions(path, OWNER_ONLY_FILE)
            return
        }
        val fileHandle = path.toFile()
        fileHandle.setReadable(false, false)
        fileHandle.setWritable(false, false)
        fileHandle.setExecutable(false, false)
        fileHandle.setReadable(true, true)
        fileHandle.setWritable(true, true)
    }

    private fun toJson(session: EpicSession): JsonObject = JsonObject().apply {
        addProperty("version", FILE_VERSION)
        addProperty("account_id", session.accountId)
        addProperty("display_name", session.displayName)
        addProperty("access_token", session.accessToken)
        addProperty("refresh_token", session.refreshToken)
        addProperty("access_token_expires_at", session.accessTokenExpiresAt.toString())
        addProperty("refresh_token_expires_at", session.refreshTokenExpiresAt.toString())
    }

    private fun parse(text: String): EpicSession {
        val json = runCatching { JsonParser.parseString(text).asJsonObject }.getOrNull()
            ?: throw invalidFile()
        val accountId = json.stringOrNull("account_id")?.takeIf { it.isNotBlank() } ?: throw invalidFile()
        val accessToken = json.stringOrNull("access_token")?.takeIf { it.isNotBlank() } ?: throw invalidFile()
        val refreshToken = json.stringOrNull("refresh_token")?.takeIf { it.isNotBlank() } ?: throw invalidFile()
        val accessExpiry = parseInstant(json.stringOrNull("access_token_expires_at")) ?: throw invalidFile()
        val refreshExpiry = parseInstant(json.stringOrNull("refresh_token_expires_at")) ?: throw invalidFile()
        return EpicSession(
            accountId = accountId,
            displayName = json.stringOrNull("display_name").orEmpty(),
            accessToken = accessToken,
            refreshToken = refreshToken,
            accessTokenExpiresAt = accessExpiry,
            refreshTokenExpiresAt = refreshExpiry,
        )
    }

    private fun invalidFile(): IOException = IOException(
        "The session file at $file is not valid. Run `login <code>` again.",
    )

    companion object {
        private const val FILE_VERSION = 1

        private val OWNER_ONLY_FILE: Set<PosixFilePermission> =
            PosixFilePermissions.fromString("rw-------")

        private val OWNER_ONLY_DIRECTORY: Set<PosixFilePermission> =
            PosixFilePermissions.fromString("rwx------")

        /**
         * The default location: `~/.fortnite-endpoint/session.json`, or the path in
         * the `FORTNITE_ENDPOINT_SESSION` environment variable when it is set.
         */
        @JvmStatic
        fun defaultFile(): Path {
            val override = System.getenv("FORTNITE_ENDPOINT_SESSION")
            if (!override.isNullOrBlank()) return Paths.get(override)
            val home = System.getProperty("user.home", ".")
            return Paths.get(home, ".fortnite-endpoint", "session.json")
        }
    }
}

internal fun parseInstant(value: String?): Instant? {
    if (value.isNullOrBlank()) return null
    return runCatching { Instant.parse(value) }.getOrNull()
        ?: runCatching { OffsetDateTime.parse(value).toInstant() }.getOrNull()
}
