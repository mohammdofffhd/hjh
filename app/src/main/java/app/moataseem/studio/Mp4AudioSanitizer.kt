package app.moataseem.studio

import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * WhatsApp rejects AAC/M4A sticker sounds whose MP4 contains an edit-list (moov/trak/edts).
 * MediaMuxer can add this box automatically. Because MediaMuxer writes mdat before moov,
 * removing edts from the trailing moov does not change any media chunk offsets.
 */
internal object Mp4AudioSanitizer {
    private data class Box(
        val start: Int,
        val size: Int,
        val headerSize: Int,
        val type: String
    ) {
        val end: Int get() = start + size
        val payloadStart: Int get() = start + headerSize
    }

    fun removeEditList(file: File) {
        require(file.isFile && file.length() > 0L) { "ملف الصوت غير موجود أو فارغ" }
        val bytes = file.readBytes()
        val topLevel = readBoxes(bytes, 0, bytes.size)
        val moov = topLevel.firstOrNull { it.type == "moov" }
            ?: error("ملف M4A غير مكتمل: لا توجد بيانات moov")
        val mdat = topLevel.firstOrNull { it.type == "mdat" }
            ?: error("ملف M4A غير مكتمل: لا توجد بيانات صوتية")

        val moovPayload = ByteArrayOutputStream()
        var removed = false

        for (child in readBoxes(bytes, moov.payloadStart, moov.end)) {
            if (child.type != "trak") {
                moovPayload.write(bytes, child.start, child.size)
                continue
            }

            val trackPayload = ByteArrayOutputStream()
            var trackChanged = false
            for (trackChild in readBoxes(bytes, child.payloadStart, child.end)) {
                if (trackChild.type == "edts") {
                    trackChanged = true
                    removed = true
                } else {
                    trackPayload.write(bytes, trackChild.start, trackChild.size)
                }
            }

            if (trackChanged) {
                moovPayload.write(makeBox("trak", trackPayload.toByteArray()))
            } else {
                moovPayload.write(bytes, child.start, child.size)
            }
        }

        if (!removed) return

        require(moov.start >= mdat.end) {
            "تعذر إصلاح ملف الصوت على هذا الجهاز؛ جرّب ملف صوت بصيغة OPUS"
        }

        val cleanedMoov = makeBox("moov", moovPayload.toByteArray())
        val result = ByteArrayOutputStream(bytes.size)
        result.write(bytes, 0, moov.start)
        result.write(cleanedMoov)
        result.write(bytes, moov.end, bytes.size - moov.end)

        val temp = File(file.parentFile, file.name + ".clean.tmp")
        try {
            temp.writeBytes(result.toByteArray())
            Files.move(temp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING)
        } finally {
            temp.delete()
        }

        require(!hasEditList(file)) { "تعذر إزالة Edit List من ملف الصوت" }
    }

    fun hasEditList(file: File): Boolean {
        if (!file.isFile || file.length() <= 0L) return true
        val bytes = file.readBytes()
        val moov = readBoxes(bytes, 0, bytes.size).firstOrNull { it.type == "moov" } ?: return true
        return readBoxes(bytes, moov.payloadStart, moov.end).any { track ->
            track.type == "trak" &&
                readBoxes(bytes, track.payloadStart, track.end).any { it.type == "edts" }
        }
    }

    private fun readBoxes(bytes: ByteArray, start: Int, end: Int): List<Box> {
        require(start >= 0 && end <= bytes.size && start <= end) { "بنية MP4 غير صالحة" }
        val boxes = mutableListOf<Box>()
        var offset = start

        while (offset < end) {
            require(end - offset >= 8) { "بنية MP4 غير مكتملة" }
            val size32 = uint32(bytes, offset)
            val type = String(bytes, offset + 4, 4, Charsets.US_ASCII)
            val headerSize: Int
            val boxSize: Long

            when (size32) {
                0L -> {
                    headerSize = 8
                    boxSize = (end - offset).toLong()
                }
                1L -> {
                    require(end - offset >= 16) { "ترويسة MP4 غير مكتملة" }
                    headerSize = 16
                    boxSize = ByteBuffer.wrap(bytes, offset + 8, 8)
                        .order(ByteOrder.BIG_ENDIAN).long
                }
                else -> {
                    headerSize = 8
                    boxSize = size32
                }
            }

            require(boxSize >= headerSize && boxSize <= Int.MAX_VALUE.toLong()) { "حجم صندوق MP4 غير صالح" }
            val size = boxSize.toInt()
            val remaining = end - offset
            if (size > remaining && type == "mdat") {
                // Some Android MediaMuxer builds leave an oversized mdat length placeholder.
                // Recover its real boundary from the trailing moov box (written after media data).
                val moovStart = findTrailingMoov(bytes, offset + headerSize, end)
                if (moovStart >= 0) {
                    val recoveredSize = moovStart - offset
                    require(recoveredSize >= headerSize) { "بنية صندوق بيانات الصوت غير صالحة" }
                    boxes.add(Box(offset, recoveredSize, headerSize, type))
                    offset = moovStart
                    continue
                }
            }
            require(size <= remaining) { "صندوق MP4 يتجاوز نهاية الملف" }
            boxes.add(Box(offset, size, headerSize, type))
            offset += size
        }

        require(offset == end) { "تعذر تحليل ملف MP4 كاملًا" }
        return boxes
    }

    private fun findTrailingMoov(bytes: ByteArray, from: Int, end: Int): Int {
        var candidate = end - 8
        while (candidate >= from) {
            if (bytes[candidate + 4] == 'm'.code.toByte() &&
                bytes[candidate + 5] == 'o'.code.toByte() &&
                bytes[candidate + 6] == 'o'.code.toByte() &&
                bytes[candidate + 7] == 'v'.code.toByte()) {
                val declared = uint32(bytes, candidate)
                if (declared >= 8L && declared == (end - candidate).toLong()) return candidate
            }
            candidate--
        }
        return -1
    }

    private fun uint32(bytes: ByteArray, offset: Int): Long =
        ((bytes[offset].toLong() and 0xff) shl 24) or
            ((bytes[offset + 1].toLong() and 0xff) shl 16) or
            ((bytes[offset + 2].toLong() and 0xff) shl 8) or
            (bytes[offset + 3].toLong() and 0xff)

    private fun makeBox(type: String, payload: ByteArray): ByteArray {
        val size = payload.size.toLong() + 8L
        require(size <= Int.MAX_VALUE) { "ملف الصوت أكبر من الحد المدعوم" }
        val output = ByteArrayOutputStream(payload.size + 8)
        DataOutputStream(output).use { data ->
            data.writeInt(size.toInt())
            data.write(type.toByteArray(Charsets.US_ASCII))
            data.write(payload)
        }
        return output.toByteArray()
    }
}
