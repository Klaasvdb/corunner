package nl.corunner.media

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.service.notification.NotificationListenerService
import android.view.KeyEvent
import androidx.core.app.NotificationManagerCompat

data class NowPlaying(val title: String, val artist: String, val playing: Boolean)

class NowPlayingListener : NotificationListenerService()

/**
 * Bedient de muziek die op het horloge speelt. Zonder meldingstoegang werken de knoppen via mediatoetsen;
 * met toegang verschijnen ook titel en artiest.
 */
class MusicController(context: Context) {
    private val ctx = context.applicationContext
    private val sessions = ctx.getSystemService(MediaSessionManager::class.java)
    private val audio = ctx.getSystemService(AudioManager::class.java)
    private val listener = ComponentName(ctx, NowPlayingListener::class.java)

    fun hasAccess() = ctx.packageName in NotificationManagerCompat.getEnabledListenerPackages(ctx)

    private val MediaController.isPlaying get() = playbackState?.state == PlaybackState.STATE_PLAYING

    private fun controller(): MediaController? {
        if (!hasAccess()) return null
        val active = runCatching { sessions.getActiveSessions(listener) }.getOrDefault(emptyList())
        return active.firstOrNull { it.isPlaying } ?: active.firstOrNull()
    }

    fun nowPlaying(): NowPlaying? = controller()?.let { c ->
        fun text(key: String) = c.metadata?.getString(key)
        NowPlaying(
            title = text(MediaMetadata.METADATA_KEY_TITLE).orEmpty(),
            artist = (text(MediaMetadata.METADATA_KEY_ARTIST) ?: text(MediaMetadata.METADATA_KEY_ALBUM_ARTIST)).orEmpty(),
            playing = c.isPlaying,
        )
    }

    fun playPause() {
        val c = controller() ?: return key(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
        if (c.isPlaying) c.transportControls.pause() else c.transportControls.play()
    }

    fun next() = controller()?.transportControls?.skipToNext() ?: key(KeyEvent.KEYCODE_MEDIA_NEXT)

    fun previous() = controller()?.transportControls?.skipToPrevious() ?: key(KeyEvent.KEYCODE_MEDIA_PREVIOUS)

    fun volumeUp() = audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_RAISE, 0)

    fun volumeDown() = audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_LOWER, 0)

    fun openSpotify() {
        val intent = ctx.packageManager.getLaunchIntentForPackage("com.spotify.music") ?: return
        ctx.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    private fun key(code: Int) {
        audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
        audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
    }
}
