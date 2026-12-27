package app.moataseem.studio

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import java.io.File
import java.io.FileOutputStream

/** Installs a tiny original test pack so the user can exercise WhatsApp's sound import path. */
object DemoPackInstaller {
    private const val PACK_ID = "pack_audio_import_test"

    fun install(context: Context) {
        val root = PackStore.dir(context, PACK_ID)
        if (File(root, "pack.json").isFile) return
        root.mkdirs()
        context.resources.openRawResource(R.raw.demo_sound).use { input ->
            File(root, "demo_sound.m4a").outputStream().use { input.copyTo(it) }
        }
        val colors = intArrayOf(0xff6d28d9.toInt(), 0xff0f766e.toInt(), 0xffbe123c.toInt())
        val symbols = arrayOf("♪", "♫", "★")
        val stickers = mutableListOf<Sticker>()
        for (i in 0..2) {
            val bitmap = Bitmap.createBitmap(512, 512, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            canvas.drawColor(android.graphics.Color.TRANSPARENT, android.graphics.PorterDuff.Mode.CLEAR)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG)
            paint.color = colors[i]
            canvas.drawRoundRect(RectF(34f, 34f, 478f, 478f), 110f, 110f, paint)
            paint.color = android.graphics.Color.WHITE
            paint.textAlign = Paint.Align.CENTER
            paint.typeface = android.graphics.Typeface.create("sans-serif-rounded", android.graphics.Typeface.BOLD)
            paint.textSize = 230f
            canvas.drawText(symbols[i], 256f, 330f, paint)
            val fileName = "demo_sticker_${i + 1}.webp"
            FileOutputStream(File(root, fileName)).use { out ->
                @Suppress("DEPRECATION")
                bitmap.compress(Bitmap.CompressFormat.WEBP, 82, out)
            }
            bitmap.recycle()
            stickers.add(Sticker(fileName, "demo_sound.m4a"))
        }
        val cover = Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(cover)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xff302348.toInt() }
        canvas.drawRoundRect(RectF(0f, 0f, 96f, 96f), 20f, 20f, paint)
        paint.color = android.graphics.Color.WHITE
        paint.textAlign = Paint.Align.CENTER
        paint.textSize = 48f
        canvas.drawText("♫", 48f, 66f, paint)
        FileOutputStream(File(root, "tray.png")).use { cover.compress(Bitmap.CompressFormat.PNG, 100, it) }
        cover.recycle()
        PackStore.save(context, Pack(PACK_ID, "اختبار الملصقات الصوتية", "MOATASEEM Test", false,
            System.currentTimeMillis().toString(), stickers))
    }
}
