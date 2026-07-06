package com.unshoo.vyona.service

import android.app.PendingIntent
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.os.Binder
import android.os.IBinder
import android.util.Log
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import coil.ImageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import com.unshoo.vyona.data.YouTubeSearchClient
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.*
import java.io.ByteArrayOutputStream

@androidx.annotation.OptIn(UnstableApi::class)
@AndroidEntryPoint
class AudioPlaybackService : MediaSessionService() {

    companion object {
        private const val TAG = "AudioPlaybackService"
        const val NOTIFICATION_ID = 1001
        const val NOTIFICATION_CHANNEL_ID = "vyona_playback"
    }

    internal lateinit var player: ExoPlayer
    private var mediaSession: MediaSession? = null
    private val serviceScope = CoroutineScope(Dispatchers.Main + SupervisorJob())

    /** Track artwork fetch to avoid re-fetching the same URI repeatedly. */
    private var lastArtworkUri: String? = null

    inner class LocalBinder : Binder() {
        fun getService(): AudioPlaybackService = this@AudioPlaybackService
    }

    private val binder = LocalBinder()

    override fun onBind(intent: Intent?): IBinder {
        super.onBind(intent)
        return binder
    }

    override fun onCreate() {
        super.onCreate()

        // Build player with audio focus handling so notification controls work correctly
        val audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .build()

        player = ExoPlayer.Builder(this)
            .setAudioAttributes(audioAttributes, /* handleAudioFocus= */ true)
            .setHandleAudioBecomingNoisy(true)
            .build()

        // Build the MediaSession — this powers the notification player automatically
        mediaSession = MediaSession.Builder(this, player)
            .setSessionActivity(
                PendingIntent.getActivity(
                    this,
                    0,
                    packageManager.getLaunchIntentForPackage(packageName)
                        ?: Intent().apply { setPackage(packageName) },
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
            )
            .build()

        setMediaNotificationProvider(
            DefaultMediaNotificationProvider.Builder(this)
                .setNotificationId(NOTIFICATION_ID)
                .setChannelId(NOTIFICATION_CHANNEL_ID)
                .setChannelName(com.unshoo.vyona.R.string.app_name)
                .build()
        )

        // When a new media item starts, asynchronously fetch the artwork bitmap and
        // embed it as raw bytes in MediaMetadata so the notification can display it.
        // HTTP URLs in artworkUri are NOT resolved by DefaultMediaNotificationProvider
        // automatically — we must embed the bitmap ourselves.
        player.addListener(object : Player.Listener {
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                val artUri = mediaItem?.mediaMetadata?.artworkUri?.toString() ?: return
                if (artUri == lastArtworkUri) return // Already fetched, skip
                lastArtworkUri = artUri
                serviceScope.launch { embedArtworkForNotification(artUri) }
            }

            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_ENDED) Log.d(TAG, "Playback ended")
            }
        })

        Log.d(TAG, "AudioPlaybackService created with MediaSession")
    }

    /**
     * Fetches artwork from the given HTTP URL via Coil and re-sets the MediaItem
     * with the bitmap embedded as JPEG bytes in MediaMetadata.artworkData.
     *
     * DefaultMediaNotificationProvider reads artworkData (raw bytes) directly —
     * this is the correct stable API path that works without @UnstableApi BitmapLoader.
     */
    private suspend fun embedArtworkForNotification(artUri: String) {
        val currentItemIndex = player.currentMediaItemIndex
        val currentItem = player.currentMediaItem ?: return

        val bitmap = loadBitmapFromUrl(artUri) ?: return

        // Bail if the track changed while we were loading
        if (player.currentMediaItem?.mediaMetadata?.artworkUri?.toString() != artUri) return

        val jpegBytes = ByteArrayOutputStream().also {
            bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it)
        }.toByteArray()

        val updatedMetadata = currentItem.mediaMetadata.buildUpon()
            .setArtworkData(jpegBytes, MediaMetadata.PICTURE_TYPE_FRONT_COVER)
            .build()

        val updatedItem = currentItem.buildUpon()
            .setMediaMetadata(updatedMetadata)
            .build()

        // replaceMediaItem does NOT stop or restart playback — safe to call mid-stream
        withContext(Dispatchers.Main) {
            if (player.currentMediaItemIndex == currentItemIndex &&
                player.currentMediaItem?.mediaMetadata?.artworkUri?.toString() == artUri
            ) {
                player.replaceMediaItem(currentItemIndex, updatedItem)
            }
        }
    }

    /** Downloads a bitmap from an HTTP URL using Coil's coroutine API. */
    private suspend fun loadBitmapFromUrl(url: String): Bitmap? {
        return try {
            val loader = ImageLoader(this)
            val request = ImageRequest.Builder(this)
                .data(url)
                .allowHardware(false) // Software bitmap needed for notification
                .size(512, 512)
                .build()
            val result = withContext(Dispatchers.IO) { loader.execute(request) }
            (result as? SuccessResult)?.drawable?.let { (it as? BitmapDrawable)?.bitmap }
        } catch (e: Exception) {
            Log.w(TAG, "Artwork fetch failed: ${e.message}")
            null
        }
    }

    fun playUrl(url: String) {
        val mediaItem = MediaItem.fromUri(url)
        player.setMediaItem(mediaItem)
        player.prepare()
        player.play()
    }

    fun play() = player.play()
    fun pause() = player.pause()
    fun seekTo(pos: Long) = player.seekTo(pos)
    fun isPlaying(): Boolean = player.isPlaying

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? {
        return mediaSession
    }

    override fun onDestroy() {
        serviceScope.cancel()
        mediaSession?.run {
            player.release()
            release()
        }
        mediaSession = null
        super.onDestroy()
    }
}
