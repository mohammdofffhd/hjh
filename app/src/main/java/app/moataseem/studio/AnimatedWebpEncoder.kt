package app.moataseem.studio

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Movie
import android.media.MediaMetadataRetriever
import android.os.Build
import android.net.Uri
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

object AnimatedWebpEncoder {
    private const val SIZE = 512
    private const val MAX_BYTES = 500 * 1024L
    private const val MAX_DURATION_MS = 10_000L
    private const val FRAME_MS = 500L

    fun isVideo(context: Context, uri: Uri): Boolean {
        val mime = context.contentResolver.getType(uri).orEmpty()
        val name = displayName(context, uri).lowercase()
        return mime.startsWith("video/") || listOf(".mp4", ".mkv", ".mov", ".3gp", ".webm").any { name.endsWith(it) }
    }

    fun isGif(context: Context, uri: Uri): Boolean {
        return context.contentResolver.getType(uri).equals("image/gif", true) ||
            displayName(context, uri).lowercase().endsWith(".gif")
    }

    fun isAnimatedWebp(context: Context, uri: Uri): Boolean {
        if (!displayName(context, uri).lowercase().endsWith(".webp")) return false
        val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return false
        return isAnimatedWebpBytes(bytes)
    }

    fun fromVideo(context: Context, uri: Uri, output: File) {
        val retriever = MediaMetadataRetriever()
        val frames = mutableListOf<Bitmap>()
        try {
            retriever.setDataSource(context, uri)
            val duration = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            require(duration > 0) { "تعذر قراءة مدة الفيديو" }
            val trimmed = min(duration, MAX_DURATION_MS)
            val count = ceil(trimmed.toDouble() / FRAME_MS).toInt().coerceIn(2, 20)
            val frameDuration = (trimmed / count).toInt().coerceAtLeast(50)
            repeat(count) { i ->
                val timeMs = min(i * frameDuration.toLong(), max(0L, trimmed - 1L))
                val frame = if (Build.VERSION.SDK_INT >= 27) {
                    retriever.getScaledFrameAtTime(
                        timeMs * 1000L,
                        MediaMetadataRetriever.OPTION_CLOSEST,
                        SIZE,
                        SIZE
                    )
                } else {
                    retriever.getFrameAtTime(timeMs * 1000L, MediaMetadataRetriever.OPTION_CLOSEST)
                }
                if (frame != null) frames.add(square(frame).also { frame.recycle() })
            }
            require(frames.size >= 2) { "تعذر استخراج إطارات كافية من الفيديو" }
            writeAnimation(frames, frameDuration, output)
        } finally {
            frames.forEach { if (!it.isRecycled) it.recycle() }
            runCatching { retriever.release() }
        }
    }

    fun fromGif(context: Context, uri: Uri, output: File) {
        val movie = context.contentResolver.openInputStream(uri)?.use { Movie.decodeStream(it) }
            ?: error("تعذر فتح ملف GIF")
        val duration = movie.duration().takeIf { it > 0 }?.toLong() ?: 1000L
        val trimmed = min(duration, MAX_DURATION_MS)
        val count = ceil(trimmed.toDouble() / FRAME_MS).toInt().coerceIn(2, 20)
        val frameDuration = (trimmed / count).toInt().coerceAtLeast(50)
        val frames = mutableListOf<Bitmap>()
        try {
            repeat(count) { i ->
                movie.setTime(min(i * frameDuration, (trimmed - 1L).toInt().coerceAtLeast(0)))
                val frame = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888)
                val canvas = Canvas(frame)
                canvas.drawColor(Color.TRANSPARENT, android.graphics.PorterDuff.Mode.CLEAR)
                val scale = min(SIZE.toFloat() / movie.width().coerceAtLeast(1), SIZE.toFloat() / movie.height().coerceAtLeast(1))
                val w = movie.width() * scale
                val h = movie.height() * scale
                canvas.save()
                canvas.translate((SIZE - w) / 2f, (SIZE - h) / 2f)
                canvas.scale(scale, scale)
                movie.draw(canvas, 0f, 0f)
                canvas.restore()
                frames.add(frame)
            }
            writeAnimation(frames, frameDuration, output)
        } finally {
            frames.forEach { if (!it.isRecycled) it.recycle() }
        }
    }

    fun fromStillFile(input: File, output: File) {
        val decoded = BitmapFactory.decodeFile(input.absolutePath) ?: error("تعذر قراءة الصورة")
        val first = square(decoded)
        decoded.recycle()
        val second = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(second)
        canvas.drawColor(Color.TRANSPARENT, android.graphics.PorterDuff.Mode.CLEAR)
        val matrix = Matrix().apply { setScale(1.035f, 1.035f, SIZE / 2f, SIZE / 2f) }
        canvas.drawBitmap(first, matrix, android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG or android.graphics.Paint.FILTER_BITMAP_FLAG))
        try { writeAnimation(listOf(first, second), 600, output) }
        finally { first.recycle(); second.recycle() }
    }

    fun isAnimatedWebpFile(file: File): Boolean =
        file.isFile && file.length() >= 30 && runCatching { isAnimatedWebpBytes(file.readBytes()) }.getOrDefault(false)

    private fun isAnimatedWebpBytes(bytes: ByteArray): Boolean {
        if (bytes.size < 30 || ascii(bytes, 0, 4) != "RIFF" || ascii(bytes, 8, 4) != "WEBP") return false
        var offset = 12
        var flag = false
        var anim = false
        var frame = false
        while (offset + 8 <= bytes.size) {
            val kind = ascii(bytes, offset, 4)
            val size = readU32(bytes, offset + 4).toInt()
            if (size < 0 || offset + 8L + size > bytes.size) return false
            when (kind) {
                "VP8X" -> if (size >= 1) flag = (bytes[offset + 8].toInt() and 0x02) != 0
                "ANIM" -> anim = true
                "ANMF" -> frame = true
            }
            offset += 8 + size + (size and 1)
        }
        return flag && anim && frame
    }

    private fun square(source: Bitmap): Bitmap {
        val scale = max(SIZE.toFloat() / source.width, SIZE.toFloat() / source.height)
        val w = (source.width * scale).toInt().coerceAtLeast(SIZE)
        val h = (source.height * scale).toInt().coerceAtLeast(SIZE)
        val scaled = Bitmap.createScaledBitmap(source, w, h, true)
        val result = Bitmap.createBitmap(scaled, (w - SIZE) / 2, (h - SIZE) / 2, SIZE, SIZE)
        if (scaled !== source && !scaled.isRecycled) scaled.recycle()
        return result
    }

    private fun writeAnimation(frames: List<Bitmap>, frameMs: Int, output: File) {
        require(frames.size >= 2) { "الملف يحتاج إطارين على الأقل ليصبح متحركًا" }
        var selected = frames
        var selectedDuration = frameMs.coerceIn(50, 10_000)
        var result: ByteArray? = null
        for (quality in listOf(65, 55, 45, 35)) {
            result = buildWebp(selected, selectedDuration, quality)
            if (result.size <= MAX_BYTES) break
        }
        if (result == null || result.size > MAX_BYTES) {
            selected = frames.filterIndexed { i, _ -> i % 2 == 0 }.let { if (it.size >= 2) it else listOf(frames.first(), frames.last()) }
            selectedDuration = (selectedDuration * 2).coerceAtMost(10_000)
            for (quality in listOf(55, 45, 35)) {
                result = buildWebp(selected, selectedDuration, quality)
                if (result.size <= MAX_BYTES) break
            }
        }
        requireNotNull(result)
        require(result.size <= MAX_BYTES) { "حجم الملصق المتحرك أكبر من 500KB؛ اختر فيديو أقصر" }
        output.parentFile?.mkdirs()
        FileOutputStream(output).use { it.write(result) }
    }

    private fun buildWebp(frames: List<Bitmap>, frameMs: Int, quality: Int): ByteArray {
        val body = ByteArrayOutputStream()
        val vp8x = ByteArray(10)
        vp8x[0] = 0x02
        putU24(vp8x, 4, SIZE - 1)
        putU24(vp8x, 7, SIZE - 1)
        chunk(body, "VP8X", vp8x)
        chunk(body, "ANIM", ByteArray(6))
        frames.forEach { bitmap ->
            val still = ByteArrayOutputStream()
            @Suppress("DEPRECATION")
            bitmap.compress(Bitmap.CompressFormat.WEBP, quality, still)
            val imageData = extractImageChunks(still.toByteArray())
            val header = ByteArray(16)
            putU24(header, 6, SIZE - 1)
            putU24(header, 9, SIZE - 1)
            putU24(header, 12, frameMs.coerceIn(50, 10_000))
            header[15] = 0x02
            val frame = ByteArrayOutputStream()
            frame.write(header)
            frame.write(imageData)
            chunk(body, "ANMF", frame.toByteArray())
        }
        val payload = body.toByteArray()
        val out = ByteArrayOutputStream(payload.size + 12)
        out.write("RIFF".toByteArray(Charsets.US_ASCII))
        u32(out, payload.size + 4)
        out.write("WEBP".toByteArray(Charsets.US_ASCII))
        out.write(payload)
        return out.toByteArray()
    }

    private fun extractImageChunks(webp: ByteArray): ByteArray {
        require(webp.size >= 20 && ascii(webp, 0, 4) == "RIFF" && ascii(webp, 8, 4) == "WEBP") { "تعذر إنشاء إطار WebP" }
        val out = ByteArrayOutputStream()
        var offset = 12
        while (offset + 8 <= webp.size) {
            val kind = ascii(webp, offset, 4)
            val size = readU32(webp, offset + 4).toInt()
            require(size >= 0 && offset + 8L + size <= webp.size) { "بيانات إطار WebP غير مكتملة" }
            if (kind == "VP8 " || kind == "VP8L" || kind == "ALPH") out.write(webp, offset, 8 + size + (size and 1))
            offset += 8 + size + (size and 1)
        }
        require(out.size() > 0) { "لم يتم العثور على بيانات صورة WebP" }
        return out.toByteArray()
    }

    private fun chunk(out: ByteArrayOutputStream, name: String, data: ByteArray) {
        out.write(name.toByteArray(Charsets.US_ASCII))
        u32(out, data.size)
        out.write(data)
        if ((data.size and 1) != 0) out.write(0)
    }

    private fun u32(out: ByteArrayOutputStream, value: Int) {
        out.write(value and 255); out.write((value ushr 8) and 255)
        out.write((value ushr 16) and 255); out.write((value ushr 24) and 255)
    }

    private fun readU32(bytes: ByteArray, at: Int): Long =
        (bytes[at].toLong() and 255) or ((bytes[at + 1].toLong() and 255) shl 8) or
            ((bytes[at + 2].toLong() and 255) shl 16) or ((bytes[at + 3].toLong() and 255) shl 24)

    private fun putU24(bytes: ByteArray, at: Int, value: Int) {
        bytes[at] = (value and 255).toByte()
        bytes[at + 1] = ((value ushr 8) and 255).toByte()
        bytes[at + 2] = ((value ushr 16) and 255).toByte()
    }

    private fun ascii(bytes: ByteArray, at: Int, count: Int) = String(bytes, at, count, Charsets.US_ASCII)

    private fun displayName(context: Context, uri: Uri): String {
        var name = uri.lastPathSegment.orEmpty()
        context.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) name = it.getString(0) ?: name
        }
        return name
    }
}