/**
 * Read and write Fortnite's synced settings file (ClientSettings.Sav).
 *
 * This is the file the game's settings menu saves. Epic keeps it in the player's cloud storage; the
 * game also caches it at `%LOCALAPPDATA%\FortniteGame\Saved\Cloud\<account id>\ClientSettings.Sav`.
 *
 * Layout:
 *
 * - A 16-byte `ECFD` header (magic, a constant 0xF619, 1, the uncompressed size), then the save
 *   compressed with zlib at level 9. Compressing again at level 9 gives back the same bytes.
 * - The save: magic `e9 9d 18 a2`, file versions, engine version and branch, a custom-version
 *   table, then Unreal 5.6 tagged properties ending with `None`. Each tag holds its full type
 *   tree (name, then that many type parameters, recursively), the value's size and flag bits.
 * - Fortnite saves only values that differ from its defaults, so a setting at its default is
 *   simply missing. Adding a tag sets it; removing the tag puts it back to the game's default.
 * - `SettingRecordPartitionSchemas` holds one entry per game mode partition; each entry's
 *   `PartitionContents` byte array is itself a whole nested save.
 *
 * Values of types this module does not decode keep their raw bytes, so parsing and writing a file
 * gives back exactly the same bytes (the tests check this).
 *
 * This is a line-for-line port of `fa11y_settings/client_settings.py`. The tests run both on the
 * same files and compare the result.
 */
package com.fortnitecloud.settings

import java.io.ByteArrayOutputStream
import java.util.zip.DataFormatException
import java.util.zip.Deflater
import java.util.zip.Inflater

/** The file is not a settings save this module understands. */
class SettingsFileError(message: String) : Exception(message)

val SAVE_MAGIC: ByteArray = byteArrayOf(0xE9.toByte(), 0x9D.toByte(), 0x18, 0xA2.toByte())
val CLOUD_MAGIC: ByteArray = byteArrayOf(0x45, 0x43, 0x46, 0x44) // "ECFD"

// EPropertyTagFlags
const val HAS_ARRAY_INDEX = 0x01
const val HAS_GUID = 0x02
const val HAS_EXTENSIONS = 0x04
const val NATIVE_SERIALIZE = 0x08
const val BOOL_TRUE = 0x10

/** The property types that carry one number, by the Kotlin type the number reads back as. */
val SCALARS: Set<String> = setOf(
    "Int8Property", "Int16Property", "IntProperty", "Int64Property",
    "UInt16Property", "UInt32Property", "UInt64Property",
    "FloatProperty", "DoubleProperty",
)

val STRINGS: Set<String> = setOf(
    "StrProperty", "NameProperty", "EnumProperty", "SoftObjectProperty", "ObjectProperty",
    "ClassProperty", "SoftClassProperty",
)

/** Structs written in binary wherever they appear, with their size in bytes. */
val NATIVE_STRUCTS: Map<String, Int> = mapOf(
    "Guid" to 16, "LinearColor" to 16, "Color" to 4, "Vector" to 24, "Vector2D" to 16,
    "Vector4" to 32, "Rotator" to 24, "Quat" to 32, "IntPoint" to 8, "IntVector" to 12,
    "DateTime" to 8, "Timespan" to 8, "FrameNumber" to 4,
)

/**
 * A string that remembers how it was stored: UTF-16 or not, and an empty one as length 0.
 *
 * `wide` is null when the writer must pick: a plain string is stored as UTF-16 when it holds a
 * character above 255. The Python module's `FStr` keeps the same three fields.
 */
class FStr(val text: String, val wide: Boolean? = null, val emptyZero: Boolean = false) {
    override fun toString(): String = text

    override fun equals(other: Any?): Boolean = when (other) {
        is FStr -> other.text == text
        is String -> other == text
        else -> false
    }

    override fun hashCode(): Int = text.hashCode()
}

/** A property type: a name and its type parameters, which are type names too. */
data class TypeName(val name: String, val params: List<TypeName> = emptyList()) {
    override fun toString(): String =
        if (params.isEmpty()) name else name + "(" + params.joinToString(",") + ")"
}

/** One tagged property: its name, full type, flag bits and value. */
class Prop(
    var name: FStr,
    var type: TypeName,
    var flags: Int,
    var value: Any?,
    var arrayIndex: Int = 0,
    var guid: ByteArray = ByteArray(0),
    var ext: ByteArray = ByteArray(0),
)

/** A struct value: a list of [Prop], or [Raw] for a struct stored in binary. */
class Struct(val name: String, var props: Any)

/** Bytes this module does not decode, kept as they were read. */
class Raw(val data: ByteArray)

/** An array, or a set when [removed] is not null (the elements to remove, kept as read). */
class Array(val items: List<Any?>, val removed: List<Any?>? = null)

/** A map: its entries in order, and the keys to remove. */
class MapValue(val items: List<Pair<Any?, Any?>>, val removed: List<Any?>)

/** A whole save: its header bytes, every top-level property, and the bytes after the last one. */
class Save(val header: ByteArray, var props: MutableList<Prop>, val tail: ByteArray) {
    /** The top-level setting with this name, or null when the file does not have it. */
    fun get(name: String): Prop? =
        props.firstOrNull { it.name.text == name && it.arrayIndex == 0 }

    /** Set a top-level setting, adding its tag when the file doesn't have it yet. */
    fun set(name: String, typeName: TypeName, value: Any?): Prop {
        val prop = get(name)
        if (prop != null) {
            prop.value = value
            return prop
        }
        val added = Prop(FStr(name, false), typeName, 0, value)
        props.add(added)
        return added
    }

    /** Remove a top-level setting so the game uses its default. True if it was there. */
    fun remove(name: String): Boolean {
        val before = props.size
        props = props.filterNot { it.name.text == name && it.arrayIndex == 0 }.toMutableList()
        return props.size != before
    }
}

// Reading -----------------------------------------------------------------------------------------

/** Little-endian reader over the file's bytes, with the module's bounds checking. */
internal class Reader(internal val data: ByteArray, internal var pos: Int = 0) {
    fun take(n: Int): ByteArray = takeLong(n.toLong())

    internal fun takeLong(n: Long): ByteArray {
        if (n < 0 || pos.toLong() + n > data.size) {
            throw SettingsFileError("read past the end at 0x" + pos.toString(16))
        }
        val value = data.copyOfRange(pos, (pos + n).toInt())
        pos += n.toInt()
        return value
    }

    fun i8(): Byte = take(1)[0]

    fun u8(): Int = take(1)[0].toInt() and 0xFF

    fun i16(): Short = le(take(2), 2).toShort()

    fun u16(): Long = le(take(2), 2)

    fun i32(): Int = le(take(4), 4).toInt()

    fun u32(): Long = le(take(4), 4)

    fun i64(): Long = le(take(8), 8)

    fun u64(): ULong = le(take(8), 8).toULong()

    fun f32(): Double = Float.fromBits(u32().toInt()).toDouble()

    fun f64(): Double = Double.fromBits(i64())

    private fun le(bytes: ByteArray, size: Int): Long {
        var value = 0L
        for (i in size - 1 downTo 0) value = (value shl 8) or (bytes[i].toLong() and 0xFF)
        return value
    }

    fun fstring(): FStr {
        val n = i32()
        if (n == 0) return FStr("", false, true)
        if (n < 0) {
            val raw = takeLong(-n.toLong() * 2)
            return FStr(utf16le(raw, raw.size - 2), true)
        }
        val raw = take(n)
        return FStr(latin1(raw, raw.size - 1), false)
    }
}

private const val MAX_SETTINGS_DEPTH = 64
private const val TOO_DEEP_MESSAGE = "the settings nesting is too deep"

internal fun readTypeName(r: Reader, depth: Int = 0): TypeName {
    if (depth > MAX_SETTINGS_DEPTH) throw SettingsFileError(TOO_DEEP_MESSAGE)
    val name = r.fstring()
    val count = r.i32()
    if (count !in 0..8) throw SettingsFileError("bad type name")
    return TypeName(name.text, List(count) { readTypeName(r, depth + 1) })
}

internal fun enumParam(t: TypeName): Boolean =
    t.params.isNotEmpty() && t.params[0].name != "None" && t.params[0].name != ""

internal fun readHeader(r: Reader): ByteArray {
    val start = r.pos
    if (!r.take(4).contentEquals(SAVE_MAGIC)) throw SettingsFileError("not a Fortnite settings save")
    r.take(18) // file versions, engine version, changelist
    r.fstring() // branch
    r.take(6) // custom version format
    val count = r.i32()
    r.takeLong(count.toLong() * 20) // custom versions: GUID + version
    r.take(1)
    return r.data.copyOfRange(start, r.pos)
}

internal fun readProps(r: Reader, depth: Int = 0): MutableList<Prop> {
    val props = mutableListOf<Prop>()
    while (true) {
        val prop = readOneProp(r, depth) ?: return props
        props.add(prop)
    }
}

/**
 * Read one property, or null at the `None` that ends the list.
 *
 * Kept separate from [readProps] so a read that stops partway can keep every property it
 * already read (see [parseSaveRecovering]).
 */
internal fun readOneProp(r: Reader, depth: Int = 0): Prop? {
    val name = r.fstring()
    if (name.text == "None") return null
    val type = readTypeName(r)
    val size = r.i32()
    val flags = r.u8()
    val prop = Prop(name, type, flags, null)
    if (flags and HAS_ARRAY_INDEX != 0) prop.arrayIndex = r.i32()
    if (flags and HAS_GUID != 0) prop.guid = r.take(16)
    if (flags and HAS_EXTENSIONS != 0) {
        val ext = r.u8()
        prop.ext = byteArrayOf(ext.toByte()) + if (ext and 0x02 != 0) r.take(2) else ByteArray(0)
    }
    val body = r.take(size)
    prop.value = try {
        val inner = Reader(body)
        val value = readValue(inner, type, flags, size, top = true, depth = depth)
        if (inner.pos != size) Raw(body) else value
    } catch (e: SettingsFileError) {
        if (e.message == TOO_DEEP_MESSAGE) throw e
        Raw(body)
    }
    return prop
}

internal fun readValue(
    r: Reader,
    t: TypeName,
    flags: Int = 0,
    size: Int = 0,
    top: Boolean = false,
    depth: Int = 0,
): Any? {
    if (depth > MAX_SETTINGS_DEPTH) throw SettingsFileError(TOO_DEEP_MESSAGE)
    val kind = t.name
    if (kind == "BoolProperty") return if (top) flags and BOOL_TRUE != 0 else r.u8() != 0
    if (kind in SCALARS) return readScalar(r, kind)
    if (kind in STRINGS) return r.fstring()
    if (kind == "ByteProperty") return if (enumParam(t)) r.fstring() else r.u8()
    if (kind == "StructProperty") {
        val structName = t.params.firstOrNull()?.name ?: ""
        if (top && flags and NATIVE_SERIALIZE != 0) return Raw(r.take(size))
        NATIVE_STRUCTS[structName]?.let { return Struct(structName, Raw(r.take(it))) }
        return Struct(structName, readProps(r, depth + 1))
    }
    if (kind == "ArrayProperty") {
        val count = r.i32()
        val item = t.params.firstOrNull() ?: throw SettingsFileError("cannot read $t inside a container")
        if (item.name == "ByteProperty" && !enumParam(item)) {
            val data = r.take(count)
            if (data.size >= 4 && data.copyOfRange(0, 4).contentEquals(SAVE_MAGIC)) {
                try {
                    return parseSave(data)
                } catch (e: SettingsFileError) {
                    // Not a save after all: keep the bytes.
                }
            }
            return data
        }
        val items = mutableListOf<Any?>()
        repeat(if (count < 0) 0 else count) { items.add(readValue(r, item, depth = depth + 1)) }
        return Array(items)
    }
    if (kind == "SetProperty") {
        val item = t.params.firstOrNull() ?: throw SettingsFileError("cannot read $t inside a container")
        val removed = mutableListOf<Any?>()
        repeat(r.i32().coerceAtLeast(0)) { removed.add(readValue(r, item, depth = depth + 1)) }
        val items = mutableListOf<Any?>()
        repeat(r.i32().coerceAtLeast(0)) { items.add(readValue(r, item, depth = depth + 1)) }
        return Array(items, removed)
    }
    if (kind == "MapProperty") {
        val keyType = t.params.getOrNull(0) ?: throw SettingsFileError("cannot read $t inside a container")
        val valueType = t.params.getOrNull(1) ?: throw SettingsFileError("cannot read $t inside a container")
        val removed = mutableListOf<Any?>()
        repeat(r.i32().coerceAtLeast(0)) { removed.add(readValue(r, keyType, depth = depth + 1)) }
        val items = mutableListOf<Pair<Any?, Any?>>()
        repeat(r.i32().coerceAtLeast(0)) {
            val key = readValue(r, keyType, depth = depth + 1)
            items.add(key to readValue(r, valueType, depth = depth + 1))
        }
        return MapValue(items, removed)
    }
    if (top) return Raw(r.take(size))
    throw SettingsFileError("cannot read $t inside a container")
}

/**
 * Read one number. Every integer type reads back as [Long] (or [ULong] for UInt64) and both float
 * types as [Double], so a 32-bit float keeps its exact value.
 */
internal fun readScalar(r: Reader, kind: String): Any = when (kind) {
    "Int8Property" -> r.i8().toLong()
    "Int16Property" -> r.i16().toLong()
    "IntProperty" -> r.i32().toLong()
    "Int64Property" -> r.i64()
    "UInt16Property" -> r.u16()
    "UInt32Property" -> r.u32()
    "UInt64Property" -> r.u64()
    "FloatProperty" -> r.f32()
    "DoubleProperty" -> r.f64()
    else -> throw SettingsFileError("cannot read $kind")
}

fun parseSave(data: ByteArray): Save {
    val r = Reader(data)
    val header = readHeader(r)
    val props = readProps(r)
    return Save(header, props, data.copyOfRange(r.pos, data.size))
}

/**
 * A save that may have stopped before its end.
 *
 * [stoppedAtByte] is the offset of the property that could not be read, or null when the
 * whole list was read. [kept] counts the properties that came before it, and those are all in
 * [save]. A file that stops early is never written back, because the rest of the list is gone.
 */
class RecoveredSave(
    val save: Save,
    val stoppedAtByte: Int?,
    val kept: Int
) {
    val complete: Boolean get() = stoppedAtByte == null
}

/**
 * Read a save and keep every property before the one that cannot be read.
 *
 * This is [parseSave] with one difference: a property list that stops early gives back the
 * properties already read, plus the offset where it stopped, instead of nothing at all. A
 * header that is not a save still throws, because then no property can be trusted.
 */
fun parseSaveRecovering(data: ByteArray): RecoveredSave {
    val r = Reader(data)
    val header = readHeader(r)
    val props = mutableListOf<Prop>()
    while (true) {
        val before = r.pos
        val prop = try {
            readOneProp(r)
        } catch (e: Exception) {
            return RecoveredSave(Save(header, props, ByteArray(0)), before, props.size)
        }
        if (prop == null) {
            return RecoveredSave(
                Save(header, props, data.copyOfRange(r.pos, data.size)),
                null,
                props.size
            )
        }
        props.add(prop)
    }
}

// Writing -----------------------------------------------------------------------------------------

/** Little-endian writer. */
internal class Writer {
    private val out = ByteArrayOutputStream()

    fun byte(v: Int) {
        out.write(v and 0xFF)
    }

    fun bytes(v: ByteArray) {
        out.write(v)
    }

    fun i32(v: Int) = i64(v.toLong(), 4)

    fun u32(v: Long) = i64(v, 4)

    fun i64(v: Long, size: Int = 8) {
        for (i in 0 until size) out.write((v ushr (8 * i)).toInt() and 0xFF)
    }

    fun f32(v: Float) = i64(v.toRawBits().toLong(), 4)

    fun f64(v: Double) = i64(v.toRawBits(), 8)

    fun size(): Int = out.size()

    fun toByteArray(): ByteArray = out.toByteArray()
}

internal fun writeFString(out: Writer, value: Any?) {
    val text = when (value) {
        is FStr -> value
        is String -> FStr(value, value.any { it.code > 255 }, value.isEmpty())
        else -> throw SettingsFileError("cannot write text")
    }
    if (text.text.isEmpty() && text.emptyZero) {
        out.i32(0)
        return
    }
    if (text.wide == true) {
        val raw = utf16leBytes(text.text + "\u0000")
        out.i32(-(raw.size / 2))
        out.bytes(raw)
    } else {
        val raw = latin1Bytes(text.text)
        out.i32(raw.size + 1)
        out.bytes(raw)
        out.byte(0)
    }
}

internal fun writeTypeName(out: Writer, t: TypeName) {
    writeFString(out, t.name)
    out.i32(t.params.size)
    for (param in t.params) writeTypeName(out, param)
}

internal fun writeProps(out: Writer, props: List<Prop>) {
    for (prop in props) {
        writeFString(out, prop.name)
        writeTypeName(out, prop.type)
        val body = Writer()
        writeValue(body, prop.type, prop.value, top = true)
        var flags = prop.flags
        if (prop.type.name == "BoolProperty" && prop.value !is Raw) {
            flags = if (truthy(prop.value)) flags or BOOL_TRUE else flags and BOOL_TRUE.inv()
        }
        out.i32(body.size())
        out.byte(flags)
        if (flags and HAS_ARRAY_INDEX != 0) out.i32(prop.arrayIndex)
        if (flags and HAS_GUID != 0) out.bytes(prop.guid)
        if (flags and HAS_EXTENSIONS != 0) out.bytes(prop.ext)
        out.bytes(body.toByteArray())
    }
    writeFString(out, FStr("None", false))
}

internal fun writeValue(out: Writer, t: TypeName, value: Any?, top: Boolean = false) {
    val kind = t.name
    when {
        value is Raw -> out.bytes(value.data)
        kind == "BoolProperty" -> if (!top) out.byte(if (truthy(value)) 1 else 0)
        kind in SCALARS -> writeScalar(out, kind, value)
        kind in STRINGS -> writeFString(out, value)
        kind == "ByteProperty" -> if (enumParam(t)) writeFString(out, value) else out.byte(byteValue(value))
        kind == "StructProperty" -> {
            val struct = value as? Struct ?: throw SettingsFileError("cannot write $t")
            when (val props = struct.props) {
                is Raw -> out.bytes(props.data)
                is List<*> -> writeProps(out, props.map { it as Prop })
                else -> throw SettingsFileError("cannot write $t")
            }
        }
        kind == "ArrayProperty" -> {
            when (value) {
                is Save -> {
                    val data = dumpSave(value)
                    out.i32(data.size)
                    out.bytes(data)
                }
                is ByteArray -> {
                    out.i32(value.size)
                    out.bytes(value)
                }
                is Array -> {
                    out.i32(value.items.size)
                    val item = t.params.firstOrNull() ?: throw SettingsFileError("cannot write $t")
                    for (entry in value.items) writeValue(out, item, entry)
                }
                else -> throw SettingsFileError("cannot write $t")
            }
        }
        kind == "SetProperty" -> {
            val array = value as? Array ?: throw SettingsFileError("cannot write $t")
            val item = t.params.firstOrNull() ?: throw SettingsFileError("cannot write $t")
            for (group in listOf(array.removed ?: emptyList<Any?>(), array.items)) {
                out.i32(group.size)
                for (entry in group) writeValue(out, item, entry)
            }
        }
        kind == "MapProperty" -> {
            val map = value as? MapValue ?: throw SettingsFileError("cannot write $t")
            val keyType = t.params.getOrNull(0) ?: throw SettingsFileError("cannot write $t")
            val valueType = t.params.getOrNull(1) ?: throw SettingsFileError("cannot write $t")
            out.i32(map.removed.size)
            for (key in map.removed) writeValue(out, keyType, key)
            out.i32(map.items.size)
            for ((key, entry) in map.items) {
                writeValue(out, keyType, key)
                writeValue(out, valueType, entry)
            }
        }
        else -> throw SettingsFileError("cannot write $t")
    }
}

internal fun writeScalar(out: Writer, kind: String, value: Any?) {
    when (kind) {
        "Int8Property" -> out.byte(range(value, kind, -128, 127).toInt())
        "Int16Property" -> out.i64(range(value, kind, -32768, 32767), 2)
        "IntProperty" -> out.i32(range(value, kind, Int.MIN_VALUE.toLong(), Int.MAX_VALUE.toLong()).toInt())
        "Int64Property" -> out.i64(integer(value))
        "UInt16Property" -> out.i64(range(value, kind, 0, 65535), 2)
        "UInt32Property" -> out.i64(range(value, kind, 0, 4294967295L), 4)
        "UInt64Property" -> out.i64(integer(value))
        "FloatProperty" -> out.f32(number(value).toFloat())
        "DoubleProperty" -> out.f64(number(value))
        else -> throw SettingsFileError("cannot write $kind")
    }
}

private fun number(value: Any?): Double =
    (value as? Number)?.toDouble() ?: throw SettingsFileError("cannot write a number")

/** The exact integer a value holds. Kept as [Long] so an Int64 setting keeps every bit. */
private fun integer(value: Any?): Long = when (value) {
    is ULong -> value.toLong()
    is Long -> value
    is Int -> value.toLong()
    is Short -> value.toLong()
    is Byte -> value.toLong()
    is Boolean -> if (value) 1L else 0L
    is Double -> value.toLong()
    else -> throw SettingsFileError("cannot write a number")
}

/** An integer inside its type's range, as Python's `struct.pack` demands. */
private fun range(value: Any?, kind: String, low: Long, high: Long): Long {
    val number = integer(value)
    if (number < low || number > high) {
        throw IllegalArgumentException("$kind value $number is out of range")
    }
    return number
}

private fun byteValue(value: Any?): Int {
    val number = integer(value)
    if (number !in 0..255) throw IllegalArgumentException("byte value $number is out of range")
    return number.toInt()
}

/** Python truthiness for the bool tags. */
private fun truthy(value: Any?): Boolean = when (value) {
    is Boolean -> value
    is Number -> value.toDouble() != 0.0
    is FStr -> value.text.isNotEmpty()
    is String -> value.isNotEmpty()
    is Raw -> true
    else -> value != null
}

fun dumpSave(save: Save): ByteArray {
    val out = Writer()
    out.bytes(save.header)
    writeProps(out, save.props)
    out.bytes(save.tail)
    return out.toByteArray()
}

// The cloud file ----------------------------------------------------------------------------------

/** A ClientSettings.Sav: the save plus the cloud wrapper it came in (null if unwrapped). */
class SettingsFile(val save: Save, val wrapper: Pair<Long, Long>?) {
    fun toBytes(): ByteArray {
        val raw = dumpSave(save)
        val (tag, version) = wrapper ?: return raw
        val out = Writer()
        out.bytes(CLOUD_MAGIC)
        out.u32(tag)
        out.u32(version)
        out.u32(raw.size.toLong())
        out.bytes(zlib(raw, 9))
        return out.toByteArray()
    }
}

/**
 * Read a cloud file and keep every setting before the one that cannot be read.
 *
 * The wrapper is read exactly as [parseFile] does, so a file whose wrapper is unknown or cut
 * short still fails as a whole. Only the property list may stop early.
 */
fun parseFileRecovering(data: ByteArray): RecoveredFile {
    if (data.size >= 4 && data.copyOfRange(0, 4).contentEquals(CLOUD_MAGIC)) {
        if (data.size < 16) throw SettingsFileError("the settings file is cut short")
        val header = Reader(data.copyOfRange(0, 16))
        header.take(4)
        val tag = header.u32()
        val version = header.u32()
        if (version != CLOUD_VERSION) {
            throw SettingsFileError("The settings file is a version this app does not know, so it was not opened.")
        }
        val size = header.u32()
        checkDeclaredSize(size)
        val raw = try {
            inflate(data.copyOfRange(16, data.size), size)
        } catch (e: DataFormatException) {
            throw SettingsFileError("the settings file could not be decompressed")
        } catch (e: IllegalArgumentException) {
            throw SettingsFileError("the settings file could not be decompressed")
        }
        if (raw.size.toLong() != size) {
            throw SettingsFileError("the settings file size does not match its header")
        }
        val recovered = parseSaveRecovering(raw)
        return RecoveredFile(SettingsFile(recovered.save, tag to version), recovered)
    }
    val recovered = parseSaveRecovering(data)
    return RecoveredFile(SettingsFile(recovered.save, null), recovered)
}

/** A [SettingsFile] plus the offset where its property list stopped, if it did. */
class RecoveredFile(val file: SettingsFile, val recovered: RecoveredSave)

fun parseFile(data: ByteArray): SettingsFile {
    if (data.size >= 4 && data.copyOfRange(0, 4).contentEquals(CLOUD_MAGIC)) {
        if (data.size < 16) throw SettingsFileError("the settings file is cut short")
        val header = Reader(data.copyOfRange(0, 16))
        header.take(4)
        val tag = header.u32()
        val version = header.u32()
        if (version != CLOUD_VERSION) {
            throw SettingsFileError("The settings file is a version this app does not know, so it was not opened.")
        }
        val size = header.u32()
        checkDeclaredSize(size)
        val raw = try {
            inflate(data.copyOfRange(16, data.size), size)
        } catch (e: DataFormatException) {
            throw SettingsFileError("the settings file could not be decompressed")
        } catch (e: IllegalArgumentException) {
            throw SettingsFileError("the settings file could not be decompressed")
        }
        if (raw.size.toLong() != size) {
            throw SettingsFileError("the settings file size does not match its header")
        }
        return SettingsFile(parseSave(raw), tag to version)
    }
    return SettingsFile(parseSave(data), null)
}

/**
 * Every leaf setting as (path, prop). Paths look like `Name`, `Name/Inner` or `Name[3]/Inner`.
 */
fun walk(props: List<Prop>, prefix: String = ""): Sequence<Pair<String, Prop>> = sequence {
    for (prop in props) {
        val path = prefix + prop.name.text + if (prop.arrayIndex != 0) "#${prop.arrayIndex}" else ""
        yieldAll(walkValue(path, prop, prop.value))
    }
}

private fun walkValue(path: String, prop: Prop, value: Any?): Sequence<Pair<String, Prop>> = sequence {
    when {
        value is Save -> yieldAll(walk(value.props, "$path/"))
        value is Struct && value.props is List<*> ->
            yieldAll(walk((value.props as List<*>).map { it as Prop }, "$path/"))
        value is Array && value.items.isNotEmpty() && value.items[0] is Struct ->
            for ((i, item) in value.items.withIndex()) yieldAll(walkValue("$path[$i]", prop, item))
        else -> yield(path to prop)
    }
}

// Bytes and text ----------------------------------------------------------------------------------

internal fun utf16le(bytes: ByteArray, length: Int): String {
    val chars = CharArray(length / 2)
    for (i in chars.indices) {
        chars[i] = (((bytes[2 * i].toInt() and 0xFF) or ((bytes[2 * i + 1].toInt() and 0xFF) shl 8))).toChar()
    }
    return String(chars)
}

internal fun utf16leBytes(text: String): ByteArray {
    val out = ByteArray(text.length * 2)
    for (i in text.indices) {
        val code = text[i].code
        out[2 * i] = (code and 0xFF).toByte()
        out[2 * i + 1] = (code ushr 8 and 0xFF).toByte()
    }
    return out
}

internal fun latin1(bytes: ByteArray, length: Int): String {
    val chars = CharArray(length)
    for (i in 0 until length) chars[i] = (bytes[i].toInt() and 0xFF).toChar()
    return String(chars)
}

internal fun latin1Bytes(text: String): ByteArray {
    val out = ByteArray(text.length)
    for (i in text.indices) {
        val code = text[i].code
        if (code > 0xFF) throw IllegalArgumentException("text is not latin-1 at $i")
        out[i] = code.toByte()
    }
    return out
}

internal fun zlib(bytes: ByteArray, level: Int): ByteArray {
    val deflater = Deflater(level)
    try {
        deflater.setInput(bytes)
        deflater.finish()
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(64 * 1024)
        while (!deflater.finished()) {
            val n = deflater.deflate(buffer)
            if (n == 0 && deflater.needsInput()) break
            out.write(buffer, 0, n)
        }
        return out.toByteArray()
    } finally {
        deflater.end()
    }
}

/** Largest save this app will decompress. A real settings file is far smaller. */
internal const val MAX_INFLATED_SIZE: Long = 64L * 1024 * 1024

private fun checkDeclaredSize(size: Long) {
    if (size < 0 || size > MAX_INFLATED_SIZE) {
        throw SettingsFileError("the settings file could not be decompressed")
    }
}

@Throws(DataFormatException::class)
internal fun inflate(bytes: ByteArray, limit: Long = MAX_INFLATED_SIZE): ByteArray {
    val inflater = Inflater()
    try {
        inflater.setInput(bytes)
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(64 * 1024)
        val cap = minOf(limit, MAX_INFLATED_SIZE)
        while (!inflater.finished()) {
            val n = inflater.inflate(buffer)
            if (n == 0) {
                if (inflater.needsInput() || inflater.needsDictionary()) throw DataFormatException("truncated")
                break
            }
            // Stop as soon as the output passes the declared size, before the
            // whole corrupt stream is expanded in memory.
            if (out.size().toLong() + n > cap) throw DataFormatException("output exceeds its declared size")
            out.write(buffer, 0, n)
        }
        return out.toByteArray()
    } finally {
        inflater.end()
    }
}
