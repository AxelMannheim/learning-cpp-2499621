package de.lokalplayer

import android.content.ComponentName
import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture

/** Verbindung zwischen Oberfläche und Wiedergabe-Service; stellt den Player-Zustand für Compose bereit. */
class PlayerConnection(private val context: Context) {

    var controller by mutableStateOf<MediaController?>(null); private set
    var isPlaying by mutableStateOf(false); private set
    var currentItem by mutableStateOf<MediaItem?>(null); private set
    var positionMs by mutableLongStateOf(0L); private set
    var durationMs by mutableLongStateOf(0L); private set
    var speed by mutableFloatStateOf(1f); private set
    var shuffle by mutableStateOf(false); private set
    var repeatMode by mutableIntStateOf(Player.REPEAT_MODE_OFF); private set
    var hasNext by mutableStateOf(false); private set
    var hasPrevious by mutableStateOf(false); private set

    private var future: ListenableFuture<MediaController>? = null

    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) = sync(player)
    }

    fun connect() {
        if (future != null) return
        val token = SessionToken(context, ComponentName(context, PlaybackService::class.java))
        val f = MediaController.Builder(context, token).buildAsync()
        future = f
        f.addListener({
            val c = runCatching { f.get() }.getOrNull() ?: return@addListener
            c.addListener(listener)
            controller = c
            sync(c)
        }, ContextCompat.getMainExecutor(context))
    }

    fun release() {
        future?.let { MediaController.releaseFuture(it) }
        future = null
        controller = null
    }

    private fun sync(p: Player) {
        isPlaying = p.isPlaying
        currentItem = p.currentMediaItem
        speed = p.playbackParameters.speed
        shuffle = p.shuffleModeEnabled
        repeatMode = p.repeatMode
        hasNext = p.hasNextMediaItem()
        hasPrevious = p.hasPreviousMediaItem()
        tick()
    }

    /** Aktualisiert die Abspielposition (wird regelmäßig von der Oberfläche aufgerufen). */
    fun tick() {
        val c = controller ?: return
        positionMs = c.currentPosition
        durationMs = c.duration.coerceAtLeast(0L)
    }

    fun playMusic(list: List<Track>, startIndex: Int, shuffled: Boolean = false) {
        val c = controller ?: return
        c.setMediaItems(list.map { it.toMediaItem() }, startIndex, 0L)
        c.shuffleModeEnabled = shuffled
        c.setPlaybackSpeed(1f)
        c.prepare()
        c.play()
    }

    fun playPodcast(track: Track, store: PositionStore) {
        val c = controller ?: return
        c.setMediaItem(track.toMediaItem(), store.startPosition(track.mediaId))
        c.shuffleModeEnabled = false
        c.repeatMode = Player.REPEAT_MODE_OFF
        c.setPlaybackSpeed(store.podcastSpeed)
        c.prepare()
        c.play()
    }

    fun togglePlay() {
        val c = controller ?: return
        if (c.isPlaying) c.pause() else {
            if (c.playbackState == Player.STATE_ENDED) c.seekToDefaultPosition()
            c.play()
        }
    }

    fun next() { controller?.seekToNext() }
    fun previous() { controller?.seekToPrevious() }
    fun seekBack() { controller?.seekBack() }
    fun seekForward() { controller?.seekForward() }
    fun seekTo(ms: Long) { controller?.seekTo(ms); positionMs = ms }
    fun changeSpeed(value: Float) { controller?.setPlaybackSpeed(value) }
    fun toggleShuffle() { controller?.let { it.shuffleModeEnabled = !it.shuffleModeEnabled } }
    fun cycleRepeat() {
        val c = controller ?: return
        c.repeatMode = when (c.repeatMode) {
            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_OFF
        }
    }
}
