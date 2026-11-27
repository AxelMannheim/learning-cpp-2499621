package de.lokalplayer

import android.content.Context

/** Merkt sich Hörposition und "gehört"-Status von Podcast-Folgen sowie die Podcast-Geschwindigkeit. */
class PositionStore(context: Context) {
    private val prefs = context.applicationContext
        .getSharedPreferences("podcast_positions", Context.MODE_PRIVATE)

    fun position(id: String): Long = prefs.getLong("pos_$id", 0L)

    fun isFinished(id: String): Boolean = prefs.getBoolean("done_$id", false)

    /** Startposition für eine Folge: gespeicherte Stelle, oder Anfang wenn schon fertig gehört. */
    fun startPosition(id: String): Long = if (isFinished(id)) 0L else position(id)

    fun save(id: String, positionMs: Long, durationMs: Long) {
        if (durationMs <= 0) return
        if (positionMs >= durationMs * 0.97) {
            markFinished(id)
        } else {
            prefs.edit().putLong("pos_$id", positionMs).putBoolean("done_$id", false).apply()
        }
    }

    fun markFinished(id: String) {
        prefs.edit().putLong("pos_$id", 0L).putBoolean("done_$id", true).apply()
    }

    fun markUnplayed(id: String) {
        prefs.edit().remove("pos_$id").remove("done_$id").apply()
    }

    var podcastSpeed: Float
        get() = prefs.getFloat("podcast_speed", 1f)
        set(value) = prefs.edit().putFloat("podcast_speed", value).apply()
}
