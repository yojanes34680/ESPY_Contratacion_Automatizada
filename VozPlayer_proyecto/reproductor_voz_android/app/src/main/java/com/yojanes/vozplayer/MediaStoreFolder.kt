package com.yojanes.vozplayer

import android.content.ContentResolver
import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.provider.MediaStore

/**
 * Carga una carpeta elegida por el usuario desde el ÍNDICE de música de Android (MediaStore):
 * una sola consulta, con duración y artista ya incluidos y direcciones que se abren rápido.
 * Mucho más rápido que recorrer la carpeta archivo por archivo con el selector de Android.
 */
object MediaStoreFolder {

    data class Location(val volume: String, val relativePrefix: String)

    /** "primary:Music/Pistas" → volumen "external_primary", ruta "Music/Pistas/". */
    fun locate(treeUri: Uri): Location? {
        if (treeUri.authority != "com.android.externalstorage.documents") return null
        val docId = runCatching { DocumentsContract.getTreeDocumentId(treeUri) }.getOrNull() ?: return null
        val vol = docId.substringBefore(':')
        val path = docId.substringAfter(':', "").trim('/')
        val volume = if (vol.equals("primary", ignoreCase = true)) "external_primary" else vol.lowercase()
        return Location(volume, if (path.isEmpty()) "" else "$path/")
    }

    /** Escapa % y _ para usar la ruta en un LIKE de SQL. */
    fun likePattern(prefix: String): String =
        prefix.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%"

    fun isUsable(context: Context, loc: Location): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
            runCatching { loc.volume in MediaStore.getExternalVolumeNames(context) }.getOrDefault(false)

    fun load(resolver: ContentResolver, loc: Location): List<MediaEntry> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return emptyList()
        return (
            query(resolver, MediaStore.Audio.Media.getContentUri(loc.volume), loc, isVideo = false) +
                query(resolver, MediaStore.Video.Media.getContentUri(loc.volume), loc, isVideo = true)
            ).sortedBy { it.title.lowercase() }
    }

    private fun query(resolver: ContentResolver, collection: Uri, loc: Location, isVideo: Boolean): List<MediaEntry> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return emptyList()
        val projection = arrayOf(
            MediaStore.MediaColumns._ID,
            MediaStore.MediaColumns.DISPLAY_NAME,
            MediaStore.MediaColumns.TITLE,
            MediaStore.MediaColumns.ARTIST,
            MediaStore.MediaColumns.ALBUM,
            MediaStore.MediaColumns.DURATION,
            MediaStore.MediaColumns.DATE_MODIFIED,
        )
        val selection = if (loc.relativePrefix.isEmpty()) null else "${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ? ESCAPE '\\'"
        val args = if (loc.relativePrefix.isEmpty()) null else arrayOf(likePattern(loc.relativePrefix))
        val out = mutableListOf<MediaEntry>()
        try {
            resolver.query(collection, projection, selection, args, null)?.use { c ->
                while (c.moveToNext()) {
                    val name = c.getString(1).orEmpty()
                    if (name.startsWith(".")) continue
                    val parsed = TrackNameParser.parse(name)
                    val tagTitle = c.getString(2).clean()
                    val tagArtist = c.getString(3).clean()
                    val tagAlbum = c.getString(4).clean()
                    val title = parsed.title.ifBlank { name }
                    out += MediaEntry(
                        uri = ContentUris.withAppendedId(collection, c.getLong(0)).toString(),
                        title = title,
                        artist = parsed.artist.ifBlank { tagArtist },
                        album = listOfNotNull(
                            tagTitle.takeIf { it.isNotBlank() && !it.equals(title, ignoreCase = true) && it != name.substringBeforeLast('.') },
                            tagAlbum.takeIf { it.isNotBlank() },
                        ).joinToString(" · "),
                        displayName = name,
                        durationMs = c.getLong(5),
                        isVideo = isVideo,
                        modified = c.getLong(6) * 1000,
                    )
                }
            }
        } catch (_: Exception) {
            // Sin permiso o volumen no disponible: quien llama usa el método lento.
        }
        return out
    }

    private fun String?.clean(): String =
        this?.takeUnless { it == MediaStore.UNKNOWN_STRING || it.equals("<unknown>", true) }?.trim().orEmpty()

    /**
     * Completa la lista del índice con lo que solo ve el recorrido lento de la carpeta:
     * archivos de letra (.lrc/.txt) y pistas que Android no indexó (p. ej. carpetas con .nomedia).
     */
    fun mergeWithScan(indexed: List<MediaEntry>, scanned: List<MediaEntry>): List<MediaEntry> {
        val byName = scanned.groupBy { it.displayName.lowercase() }
        val withLyrics = indexed.map { e ->
            if (e.lyricsUri != null) e
            else byName[e.displayName.lowercase()]?.firstOrNull { it.lyricsUri != null }?.let { e.copy(lyricsUri = it.lyricsUri) } ?: e
        }
        val known = indexed.map { it.displayName.lowercase() }.toSet()
        val missing = scanned.filter { it.displayName.lowercase() !in known }
        return (withLyrics + missing).sortedBy { it.title.lowercase() }
    }
}
