package de.lokalplayer

import android.app.PendingIntent
import android.content.Intent
import android.os.Handler
import android.os.Looper
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture

/**
 * Hintergrund-Wiedergabe. Media3 kümmert sich automatisch um die Benachrichtigung,
 * die Steuerung auf dem Sperrbildschirm und um Bluetooth-/Kopfhörer-Tasten.
 */
class PlaybackService : MediaSessionService() {

    private var session: MediaSession? = null
    private lateinit var store: PositionStore
    private val handler = Handler(Looper.getMainLooper())

    private val periodicSave = object : Runnable {
        override fun run() {
            savePodcastPosition()
            handler.postDelayed(this, 5_000)
        }
    }

    override fun onCreate() {
        super.onCreate()
        store = PositionStore(this)

        val player = ExoPlayer.Builder(this)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .build(),
                /* handleAudioFocus = */ true
            )
            .setHandleAudioBecomingNoisy(true) // Pause, wenn Kopfhörer abgezogen werden
            .setWakeMode(C.WAKE_MODE_LOCAL)
            .setSeekBackIncrementMs(10_000)
            .setSeekForwardIncrementMs(30_000)
            .build()

        player.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (!isPlaying) savePodcastPosition()
            }

            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_ENDED) {
                    player.currentMediaItem?.takeIf { it.isPodcast }
                        ?.let { store.markFinished(it.mediaId) }
                }
            }

            override fun onPositionDiscontinuity(
                oldPosition: Player.PositionInfo,
                newPosition: Player.PositionInfo,
                reason: Int
            ) {
                if (reason == Player.DISCONTINUITY_REASON_AUTO_TRANSITION) {
                    oldPosition.mediaItem?.takeIf { it.isPodcast }
                        ?.let { store.markFinished(it.mediaId) }
                }
            }
        })

        val openApp = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        session = MediaSession.Builder(this, player)
            .setSessionActivity(openApp)
            .setCallback(SessionCallback())
            .build()

        handler.post(periodicSave)
    }

    private inner class SessionCallback : MediaSession.Callback {
        // Die Datei-URI wird aus der Media-ID neu gebaut, damit Einträge auch dann abspielbar sind,
        // wenn sie (z. B. von Bluetooth oder Android Auto) ohne URI übergeben werden.
        override fun onAddMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>
        ): ListenableFuture<MutableList<MediaItem>> {
            val resolved = mediaItems.map { item ->
                val id = item.mediaId.toLongOrNull()
                if (id != null) item.buildUpon().setUri(trackUri(id)).build() else item
            }.toMutableList()
            return Futures.immediateFuture(resolved)
        }
    }

    private fun savePodcastPosition() {
        val player = session?.player ?: return
        val item = player.currentMediaItem ?: return
        if (!item.isPodcast || player.playbackState == Player.STATE_IDLE) return
        store.save(item.mediaId, player.currentPosition, player.duration)
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = session?.player
        if (player == null || !player.playWhenReady || player.mediaItemCount == 0) {
            stopSelf()
        }
    }

    override fun onDestroy() {
        handler.removeCallbacks(periodicSave)
        savePodcastPosition()
        session?.run {
            player.release()
            release()
        }
        session = null
        super.onDestroy()
    }
}
