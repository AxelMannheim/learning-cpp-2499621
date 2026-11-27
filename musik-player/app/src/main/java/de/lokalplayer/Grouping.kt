package de.lokalplayer

import android.content.Context
import java.text.Normalizer

/** Wonach die Liste in aufklappbare Gruppen zusammengefasst wird. */
enum class Grouping(val label: String) {
    ALBUM("Album"),
    SHOW("Sendung"),
    ARTIST("Künstler"),
    FOLDER("Ordner"),
    TITLE("Titel (A–Z)"),
    FILE("Dateiname (A–Z)"),
}

/** Reihenfolge der Titel innerhalb einer Gruppe. */
enum class SortOrder(val label: String) {
    TITLE("Titel"),
    FILE("Dateiname"),
    TRACK("Track-Nummer"),
    NEWEST("Neueste zuerst"),
}

val musicGroupings = listOf(Grouping.ALBUM, Grouping.ARTIST, Grouping.FOLDER, Grouping.TITLE, Grouping.FILE)
val podcastGroupings = listOf(Grouping.SHOW, Grouping.FOLDER, Grouping.TITLE, Grouping.FILE)

data class TrackGroup(val key: String, val tracks: List<Track>)

/** Vergleicht Texte "natürlich": "Folge 2" kommt vor "Folge 10". Groß-/Kleinschreibung egal. */
object NaturalOrder : Comparator<String> {
    private val chunk = Regex("\\d+|\\D+")
    override fun compare(a: String, b: String): Int {
        val x = chunk.findAll(a.lowercase()).map { it.value }.toList()
        val y = chunk.findAll(b.lowercase()).map { it.value }.toList()
        for (i in 0 until minOf(x.size, y.size)) {
            val p = x[i]; val q = y[i]
            val r = if (p[0].isDigit() && q[0].isDigit()) {
                val n = p.trimStart('0').padStart(1, '0'); val m = q.trimStart('0').padStart(1, '0')
                if (n.length != m.length) n.length - m.length else n.compareTo(m)
            } else p.compareTo(q)
            if (r != 0) return r
        }
        return x.size - y.size
    }
}

/** Anfangsbuchstabe für die A–Z-Gruppen; Umlaute zählen zum Grundbuchstaben, Ziffern/Sonderzeichen zu "#". */
private fun initial(text: String): String {
    val c = text.trim().firstOrNull() ?: return "#"
    val base = Normalizer.normalize(c.toString(), Normalizer.Form.NFD).first().uppercaseChar()
    return if (base in 'A'..'Z') base.toString() else "#"
}

fun trackComparator(order: SortOrder): Comparator<Track> = when (order) {
    SortOrder.TITLE -> compareBy(NaturalOrder) { t: Track -> t.title }.thenBy(NaturalOrder) { it.fileName }
    SortOrder.FILE -> compareBy(NaturalOrder) { t: Track -> t.fileName }
    SortOrder.TRACK -> compareBy<Track> { if (it.trackNo == 0) Int.MAX_VALUE else it.trackNo }
        .thenBy(NaturalOrder) { it.fileName }
    SortOrder.NEWEST -> compareByDescending<Track> { it.dateAddedSec }.thenBy(NaturalOrder) { it.fileName }
}

fun groupTracks(tracks: List<Track>, grouping: Grouping, order: SortOrder): List<TrackGroup> {
    val keyOf: (Track) -> String = when (grouping) {
        Grouping.ALBUM, Grouping.SHOW -> { t -> t.album }
        Grouping.ARTIST -> { t -> t.artist }
        Grouping.FOLDER -> { t -> t.folder }
        Grouping.TITLE -> { t -> initial(t.title) }
        Grouping.FILE -> { t -> initial(t.fileName) }
    }
    val cmp = trackComparator(order)
    val groupOrder = compareBy<TrackGroup> { it.key == "#" || it.key == "Unbekannt" }
        .thenBy(NaturalOrder) { it.key }
    return tracks.groupBy(keyOf)
        .map { (key, list) -> TrackGroup(key, list.sortedWith(cmp)) }
        .sortedWith(groupOrder)
}

/** Merkt sich die gewählte Gruppierung und Sortierung pro Tab. */
class ViewSettings(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("view_settings", Context.MODE_PRIVATE)

    fun grouping(podcast: Boolean): Grouping =
        prefs.getString("grouping_$podcast", null)?.let { runCatching { Grouping.valueOf(it) }.getOrNull() }
            ?: if (podcast) Grouping.SHOW else Grouping.ALBUM

    fun order(podcast: Boolean): SortOrder =
        prefs.getString("order_$podcast", null)?.let { runCatching { SortOrder.valueOf(it) }.getOrNull() }
            ?: if (podcast) SortOrder.FILE else SortOrder.TRACK

    fun save(podcast: Boolean, grouping: Grouping, order: SortOrder) {
        prefs.edit().putString("grouping_$podcast", grouping.name).putString("order_$podcast", order.name).apply()
    }
}
