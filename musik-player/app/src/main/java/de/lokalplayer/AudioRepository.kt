package de.lokalplayer

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata

/** Eine lokal gespeicherte Audiodatei (Musikstück oder Podcast-Folge). */
data class Track(
    val id: Long,
    val title: String,
    val artist: String,
    val album: String,
    val durationMs: Long,
    val isPodcast: Boolean,
    val dateAddedSec: Long,
    /** Dateiname auf dem Speicher, z. B. "01 - Intro.mp3". */
    val fileName: String,
    /** Ordner relativ zum internen Speicher, z. B. "Music/Pink Floyd". */
    val folder: String,
    /** Track-Nummer innerhalb des Albums (0 = unbekannt). */
    val trackNo: Int,
) {
    val mediaId: String get() = id.toString()
    val uri: Uri get() = trackUri(id)

    fun toMediaItem(): MediaItem = MediaItem.Builder()
        .setMediaId(mediaId)
        .setUri(uri)
        .setMediaMetadata(
            MediaMetadata.Builder()
                .setTitle(title)
                .setArtist(artist)
                .setAlbumTitle(album)
                .setIsPlayable(true)
                .setIsBrowsable(false)
                .setMediaType(
                    if (isPodcast) MediaMetadata.MEDIA_TYPE_PODCAST_EPISODE
                    else MediaMetadata.MEDIA_TYPE_MUSIC
                )
                .build()
        )
        .build()
}

fun trackUri(id: Long): Uri =
    ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id)

val MediaItem.isPodcast: Boolean
    get() = mediaMetadata.mediaType == MediaMetadata.MEDIA_TYPE_PODCAST_EPISODE

object AudioRepository {

    /** Liest alle Audiodateien aus der Android-Mediathek (MediaStore). */
    fun load(context: Context): List<Track> {
        val pathColumn =
            if (Build.VERSION.SDK_INT >= 29) MediaStore.Audio.Media.RELATIVE_PATH
            else @Suppress("DEPRECATION") MediaStore.Audio.Media.DATA
        val audiobookColumn =
            if (Build.VERSION.SDK_INT >= 29) MediaStore.Audio.Media.IS_AUDIOBOOK else null

        val projection = listOfNotNull(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.DISPLAY_NAME,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.ALBUM,
            MediaStore.Audio.Media.DURATION,
            MediaStore.Audio.Media.IS_PODCAST,
            MediaStore.Audio.Media.DATE_ADDED,
            MediaStore.Audio.Media.TRACK,
            pathColumn,
            audiobookColumn,
        ).toTypedArray()

        // Klingeltöne, Benachrichtigungstöne und Wecker sowie sehr kurze Dateien ausblenden.
        val selection = "${MediaStore.Audio.Media.IS_NOTIFICATION} = 0 AND " +
            "${MediaStore.Audio.Media.IS_RINGTONE} = 0 AND " +
            "${MediaStore.Audio.Media.IS_ALARM} = 0 AND " +
            "${MediaStore.Audio.Media.DURATION} >= 5000"

        val result = mutableListOf<Track>()
        context.contentResolver.query(
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
            projection, selection, null, null
        )?.use { c ->
            val idCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
            val titleCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
            val nameCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DISPLAY_NAME)
            val artistCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
            val albumCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
            val durCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
            val podCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.IS_PODCAST)
            val dateCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DATE_ADDED)
            val trackCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.TRACK)
            val pathCol = c.getColumnIndexOrThrow(pathColumn)
            val bookCol = audiobookColumn?.let { c.getColumnIndexOrThrow(it) }

            while (c.moveToNext()) {
                val rawPath = c.getString(pathCol).orEmpty()
                val path = rawPath.lowercase()
                // Sprachnachrichten aus Messengern sind keine Musik.
                if ("whatsapp" in path || "telegram" in path || "signal" in path) continue

                val isPodcast = c.getInt(podCol) != 0 ||
                    (bookCol != null && c.getInt(bookCol) != 0) ||
                    "podcast" in path || "hörbuch" in path || "audiobook" in path

                val fileName = c.getString(nameCol).orEmpty()
                result += Track(
                    id = c.getLong(idCol),
                    title = c.getString(titleCol)?.takeIf { it.isNotBlank() } ?: fileName.substringBeforeLast('.'),
                    artist = c.getString(artistCol)
                        ?.takeIf { it.isNotBlank() && it != "<unknown>" } ?: "Unbekannt",
                    album = c.getString(albumCol)?.takeIf { it.isNotBlank() } ?: "Unbekannt",
                    durationMs = c.getLong(durCol),
                    isPodcast = isPodcast,
                    dateAddedSec = c.getLong(dateCol),
                    fileName = fileName,
                    folder = folderOf(rawPath),
                    trackNo = c.getInt(trackCol) % 1000, // 1003 = CD 1, Track 3
                )
            }
        }
        return result
    }

    /** Macht aus RELATIVE_PATH ("Music/Album/") bzw. dem vollen Pfad (ältere Android-Versionen) einen lesbaren Ordnernamen. */
    private fun folderOf(raw: String): String {
        var p = raw
        if (Build.VERSION.SDK_INT < 29) {
            p = p.substringBeforeLast('/')
            p = p.removePrefix("/storage/emulated/0").removePrefix("/sdcard")
        }
        p = p.trim('/')
        return p.ifEmpty { "Hauptverzeichnis" }
    }
}
