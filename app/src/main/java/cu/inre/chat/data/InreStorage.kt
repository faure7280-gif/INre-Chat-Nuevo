package cu.inre.chat.data

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import java.io.File

/** Public, user-visible storage for files downloaded by INRE. */
object InreStorage {
    fun folderFor(mimeType: String): String = when {
        mimeType.startsWith("image/", true) -> "Imagenes"
        mimeType.startsWith("video/", true) -> "Videos"
        mimeType.startsWith("audio/", true) -> "Audio"
        else -> "Documentos"
    }

    /** Copies an app-private file or content URI into /INREchat/<category> and returns its content URI. */
    fun saveToPublicFolder(context: Context, sourcePath: String, displayName: String, mimeType: String): String {
        val safeName = displayName.replace(Regex("[\\\\/\\r\\n]"), "_").take(140).ifBlank { "archivo" }
        val mime = mimeType.ifBlank { "application/octet-stream" }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val category = folderFor(mime)
            val collection = when {
                mime.startsWith("image/", true) -> MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                mime.startsWith("video/", true) -> MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                mime.startsWith("audio/", true) -> MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                else -> MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            }
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, safeName)
                put(MediaStore.MediaColumns.MIME_TYPE, mime)
                put(MediaStore.MediaColumns.RELATIVE_PATH, "INREchat/$category")
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val resolver = context.contentResolver
            val destination = resolver.insert(collection, values) ?: error("Android no permitió crear el archivo en INREchat/$category")
            try {
                resolver.openOutputStream(destination, "w")?.use { output ->
                    openSource(context, sourcePath).use { input -> input.copyTo(output) }
                } ?: error("No se pudo abrir el destino de descarga")
                val ready = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
                resolver.update(destination, ready, null, null)
                return destination.toString()
            } catch (error: Exception) {
                runCatching { resolver.delete(destination, null, null) }
                throw error
            }
        }
        // Android 6–9: keep a private, app-owned copy rather than request broad storage access.
        val root = File(context.getExternalFilesDir(null) ?: context.filesDir, "INREchat/${folderFor(mime)}").apply { mkdirs() }
        val destination = File(root, safeName)
        openSource(context, sourcePath).use { input -> destination.outputStream().use { output -> input.copyTo(output) } }
        return destination.absolutePath
    }

    fun openSource(context: Context, sourcePath: String): java.io.InputStream {
        return when {
            sourcePath.startsWith("uri:") -> context.contentResolver.openInputStream(Uri.parse(sourcePath.removePrefix("uri:")))
            sourcePath.startsWith("content://") -> context.contentResolver.openInputStream(Uri.parse(sourcePath))
            else -> File(sourcePath).inputStream()
        } ?: error("No se pudo leer el archivo original")
    }

    fun isInPublicFolder(path: String): Boolean = path.startsWith("content://") || path.contains("/INREchat/")
}
