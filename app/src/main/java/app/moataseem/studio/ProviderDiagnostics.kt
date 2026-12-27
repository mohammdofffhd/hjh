package app.moataseem.studio

import android.content.Context
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object ProviderDiagnostics {
    private const val FILE_NAME = "whatsapp_sticker_diagnostics.txt"
    @Synchronized fun log(context: Context?, event: String) {
        if (context == null) return
        runCatching {
            val stamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US).format(Date())
            File(context.filesDir, FILE_NAME).appendText("$stamp | $event\n")
        }
    }
    fun read(context: Context): String =
        runCatching { File(context.filesDir, FILE_NAME).takeIf { it.isFile }?.readText().orEmpty() }
            .getOrDefault("")
    fun clear(context: Context) { runCatching { File(context.filesDir, FILE_NAME).delete() } }
}
