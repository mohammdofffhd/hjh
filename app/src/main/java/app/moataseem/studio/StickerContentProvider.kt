package app.moataseem.studio

import android.content.ContentProvider
import android.content.ContentValues
import android.content.res.AssetFileDescriptor
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import java.io.File
import java.io.FileNotFoundException

private data class ExportPack(val identifier: String, val name: String, val source: Pack, val stickers: List<Sticker>)

class StickerContentProvider : ContentProvider() {
    private val metadataColumns = arrayOf(
        "sticker_pack_identifier", "sticker_pack_name", "sticker_pack_publisher", "sticker_pack_icon",
        "android_play_store_link", "ios_app_download_link", "sticker_pack_publisher_email",
        "sticker_pack_publisher_website", "sticker_pack_privacy_policy_website",
        "sticker_pack_license_agreement_website", "image_data_version",
        "whatsapp_will_not_cache_stickers", "animated_sticker_pack"
    )
    private val partPattern = Regex("^(pack_[A-Za-z0-9-]+)_part_(\\d+)$")

    override fun onCreate(): Boolean = true

    private fun splitPack(pack: Pack): List<ExportPack> {
        val count = pack.stickers.size
        if (count < 3) return emptyList()
        val partsCount = (count + 29) / 30
        if (partsCount == 1) return listOf(ExportPack(pack.id, pack.name, pack, pack.stickers.toList()))
        val baseSize = count / partsCount
        val extra = count % partsCount
        var start = 0
        return (0 until partsCount).map { index ->
            val size = baseSize + if (index < extra) 1 else 0
            val slice = pack.stickers.subList(start, start + size).toList()
            start += size
            val suffix = " (${index + 1}/$partsCount)"
            ExportPack("${pack.id}_part_${index + 1}", pack.name.take(128 - suffix.length) + suffix, pack, slice)
        }
    }

    private fun resolveExport(identifier: String): ExportPack? {
        val match = partPattern.matchEntire(identifier)
        val sourceId = match?.groupValues?.get(1) ?: identifier
        val pack = runCatching { PackStore.read(requireNotNull(context), sourceId) }.getOrNull() ?: return null
        return splitPack(pack).firstOrNull { it.identifier == identifier }
    }

    private fun validSoundName(name: String?): String? {
        if (name.isNullOrBlank() || name.length > 128 || name.contains('/') || name.contains("..")) return null
        return name.takeIf { it.endsWith(".opus") || it.endsWith(".m4a") }
    }

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor {
        val parts = uri.pathSegments
        val caller = runCatching { context?.packageManager?.getNameForUid(android.os.Binder.getCallingUid()) }.getOrNull()
        ProviderDiagnostics.log(context, "QUERY uri=$uri projection=${projection?.joinToString()} caller=$caller")
        val resolver = requireNotNull(context).contentResolver
        if (parts.size == 1 && parts[0] == "metadata") {
            val cursor = MatrixCursor(metadataColumns)
            PackStore.all(requireNotNull(context)).flatMap(::splitPack).forEach { pack ->
                cursor.addRow(arrayOf(pack.identifier, pack.name, pack.source.publisher, "tray.png", null, null, null, null, null, null, pack.source.version, 0, if (pack.source.animated) 1 else 0))
            }
            cursor.setNotificationUri(resolver, uri)
            ProviderDiagnostics.log(context, "QUERY_RESULT uri=$uri rows=${cursor.count} columns=${metadataColumns.joinToString()}")
            return cursor
        }
        if (parts.size == 2 && parts[0] == "metadata") {
            val cursor = MatrixCursor(metadataColumns)
            resolveExport(parts[1])?.let { pack ->
                cursor.addRow(arrayOf(pack.identifier, pack.name, pack.source.publisher, "tray.png", null, null, null, null, null, null, pack.source.version, 0, if (pack.source.animated) 1 else 0))
            }
            cursor.setNotificationUri(resolver, uri)
            ProviderDiagnostics.log(context, "QUERY_RESULT uri=$uri rows=${cursor.count} columns=${metadataColumns.joinToString()}")
            return cursor
        }
        if (parts.size == 2 && parts[0] == "stickers") {
            val cursor = MatrixCursor(arrayOf("sticker_file_name", "sticker_emoji", "sticker_accessibility_text", "sticker_sound_file_name"))
            resolveExport(parts[1])?.stickers?.forEach { sticker ->
                cursor.addRow(arrayOf(sticker.file, "😀", "Sticker", validSoundName(sticker.sound)))
            }
            cursor.setNotificationUri(resolver, uri)
            ProviderDiagnostics.log(context, "QUERY_RESULT uri=$uri rows=${cursor.count} columns=sticker_file_name,sticker_emoji,sticker_accessibility_text,sticker_sound_file_name")
            return cursor
        }
        throw IllegalArgumentException("Unknown URI: $uri")
    }

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        val parts = uri.pathSegments
        ProviderDiagnostics.log(context, "OPEN_FILE uri=$uri mode=$mode")
        if (parts.size != 3 || parts[0] != "stickers_asset") {
            ProviderDiagnostics.log(context, "OPEN_FILE_FAIL invalid_path uri=$uri")
            throw FileNotFoundException(uri.toString())
        }
        val export = resolveExport(parts[1]) ?: run {
            ProviderDiagnostics.log(context, "OPEN_FILE_FAIL unknown_pack id=${parts[1]}")
            throw FileNotFoundException(uri.toString())
        }
        val name = parts[2]
        val permitted = name == "tray.png" || export.stickers.any { it.file == name || validSoundName(it.sound) == name }
        if (!permitted) throw FileNotFoundException(uri.toString())
        val directory = PackStore.dir(requireNotNull(context), export.source.id).canonicalFile
        val file = File(directory, name).canonicalFile
        if (!file.isFile || file.parentFile != directory) {
            ProviderDiagnostics.log(context, "OPEN_FILE_FAIL missing_or_unsafe file=$file")
            throw FileNotFoundException(uri.toString())
        }
        ProviderDiagnostics.log(context, "OPEN_FILE_OK name=$name bytes=${file.length()} mime=${when { name.endsWith(".m4a") -> "audio/mp4"; name.endsWith(".opus") -> "audio/ogg"; name=="tray.png" -> "image/png"; else -> "image/webp" }}")
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    override fun openAssetFile(uri: Uri, mode: String): AssetFileDescriptor {
        ProviderDiagnostics.log(context, "OPEN_ASSET uri=$uri mode=$mode")
        val descriptor = openFile(uri, mode)
        val length = descriptor.statSize
        ProviderDiagnostics.log(context, "OPEN_ASSET_OK uri=$uri declaredLength=$length")
        return AssetFileDescriptor(descriptor, 0, if (length >= 0L) length else AssetFileDescriptor.UNKNOWN_LENGTH)
    }

    override fun getType(uri: Uri): String {
        val parts = uri.pathSegments
        val result = when {
            parts.size == 1 && parts[0] == "metadata" -> "vnd.android.cursor.dir/vnd.${BuildConfig.CONTENT_PROVIDER_AUTHORITY}.metadata"
            parts.size == 2 && parts[0] == "metadata" -> "vnd.android.cursor.item/vnd.${BuildConfig.CONTENT_PROVIDER_AUTHORITY}.metadata"
            parts.size == 2 && parts[0] == "stickers" -> "vnd.android.cursor.dir/vnd.${BuildConfig.CONTENT_PROVIDER_AUTHORITY}.stickers"
            parts.size == 3 && parts[0] == "stickers_asset" && resolveExport(parts[1]) != null -> when {
                parts[2] == "tray.png" -> "image/png"
                parts[2].endsWith(".m4a") -> "audio/mp4"
                parts[2].endsWith(".opus") -> "audio/ogg"
                else -> "image/webp"
            }
            else -> throw IllegalArgumentException("Unknown URI: $uri")
        }
        ProviderDiagnostics.log(context, "GET_TYPE uri=$uri type=$result")
        return result
    }

    override fun insert(uri: Uri, values: ContentValues?) = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0
}