package uniremote.core.protocol

import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.InputStream

class ProtoFormatException(message: String) : Exception(message)

/** Scrittore protobuf minimale (wire format: varint, fixed, length-delimited). */
class ProtoWriter {
    private val out = ByteArrayOutputStream()

    fun varint(field: Int, value: Int): ProtoWriter = varint(field, value.toLong() and 0xFFFFFFFFL)

    fun varint(field: Int, value: Long): ProtoWriter {
        tag(field, 0)
        writeVarint(value)
        return this
    }

    fun bool(field: Int, value: Boolean): ProtoWriter = varint(field, if (value) 1L else 0L)

    fun bytes(field: Int, value: ByteArray): ProtoWriter {
        tag(field, 2)
        writeVarint(value.size.toLong())
        out.write(value)
        return this
    }

    fun string(field: Int, value: String): ProtoWriter = bytes(field, value.toByteArray(Charsets.UTF_8))

    fun message(field: Int, payload: ByteArray): ProtoWriter = bytes(field, payload)

    fun toByteArray(): ByteArray = out.toByteArray()

    private fun tag(field: Int, wireType: Int) = writeVarint(((field shl 3) or wireType).toLong())

    private fun writeVarint(value: Long) {
        var v = value
        while (true) {
            if ((v and 0x7FL.inv()) == 0L) {
                out.write(v.toInt())
                return
            }
            out.write(((v and 0x7F) or 0x80).toInt())
            v = v ushr 7
        }
    }
}

/** Campo protobuf decodificato. */
class ProtoField(val number: Int, val wireType: Int, val varint: Long?, val bytes: ByteArray?) {
    fun asString(): String? = bytes?.toString(Charsets.UTF_8)
    fun asInt(): Int = varint?.toInt() ?: 0
}

object ProtoReader {
    fun parse(data: ByteArray): List<ProtoField> {
        val fields = ArrayList<ProtoField>()
        var pos = 0
        while (pos < data.size) {
            val tagResult = readVarint(data, pos)
            val tag = tagResult.first
            pos = tagResult.second
            val number = (tag ushr 3).toInt()
            when ((tag and 7L).toInt()) {
                0 -> {
                    val r = readVarint(data, pos)
                    pos = r.second
                    fields.add(ProtoField(number, 0, r.first, null))
                }
                1 -> {
                    if (pos + 8 > data.size) throw ProtoFormatException("campo fixed64 troncato")
                    fields.add(ProtoField(number, 1, null, data.copyOfRange(pos, pos + 8)))
                    pos += 8
                }
                2 -> {
                    val r = readVarint(data, pos)
                    pos = r.second
                    val length = r.first.toInt()
                    if (length < 0 || pos + length > data.size) throw ProtoFormatException("lunghezza non valida")
                    fields.add(ProtoField(number, 2, null, data.copyOfRange(pos, pos + length)))
                    pos += length
                }
                5 -> {
                    if (pos + 4 > data.size) throw ProtoFormatException("campo fixed32 troncato")
                    fields.add(ProtoField(number, 5, null, data.copyOfRange(pos, pos + 4)))
                    pos += 4
                }
                else -> throw ProtoFormatException("wire type non supportato")
            }
        }
        return fields
    }

    fun readVarint(data: ByteArray, start: Int): Pair<Long, Int> {
        var result = 0L
        var shift = 0
        var pos = start
        while (true) {
            if (pos >= data.size) throw ProtoFormatException("varint troncato")
            val b = data[pos].toInt() and 0xFF
            pos++
            result = result or ((b and 0x7F).toLong() shl shift)
            if ((b and 0x80) == 0) return result to pos
            shift += 7
            if (shift > 63) throw ProtoFormatException("varint troppo lungo")
        }
    }
}

/** Stream protobuf con lunghezza prefissata da varint (formato usato da Android TV Remote v2). */
class ProtoStream(private val input: InputStream) {
    fun readMessage(): ByteArray? {
        val first = input.read()
        if (first < 0) return null
        var length = (first and 0x7F).toLong()
        var shift = 7
        var b = first
        while ((b and 0x80) != 0) {
            b = input.read()
            if (b < 0) throw EOFException("lunghezza del messaggio troncata")
            length = length or ((b and 0x7F).toLong() shl shift)
            shift += 7
            if (shift > 35) throw ProtoFormatException("lunghezza del messaggio non valida")
        }
        if (length < 0 || length > 1_048_576) throw ProtoFormatException("messaggio troppo grande ($length byte)")
        val buffer = ByteArray(length.toInt())
        var offset = 0
        while (offset < buffer.size) {
            val read = input.read(buffer, offset, buffer.size - offset)
            if (read < 0) throw EOFException("messaggio troncato")
            offset += read
        }
        return buffer
    }

    companion object {
        fun frame(payload: ByteArray): ByteArray {
            val lengthBytes = ByteArrayOutputStream()
            var v = payload.size.toLong()
            while (true) {
                if ((v and 0x7FL.inv()) == 0L) {
                    lengthBytes.write(v.toInt())
                    break
                }
                lengthBytes.write(((v and 0x7F) or 0x80).toInt())
                v = v ushr 7
            }
            return lengthBytes.toByteArray() + payload
        }
    }
}
