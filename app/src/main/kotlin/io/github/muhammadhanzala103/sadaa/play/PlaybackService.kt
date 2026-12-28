package io.github.muhammadhanzala103.sadaa.play

import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Build
import android.os.IBinder
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import io.github.muhammadhanzala103.sadaa.MainActivity
import io.github.muhammadhanzala103.sadaa.R
import io.github.muhammadhanzala103.sadaa.SadaaApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.launch

/** Lets a recording play on with the screen off, with buttons on the lock screen and on headphones. */
class PlaybackService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val player get() = SadaaApp.of(this).player
    private lateinit var session: MediaSession

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        SadaaApp.of(this).createChannels()
        session = MediaSession(this, "Sadaa").apply {
            setCallback(object : MediaSession.Callback() {
                override fun onPlay() = player.play()
                override fun onPause() = player.pause()
                override fun onSeekTo(pos: Long) = player.seek(pos)
                override fun onFastForward() = player.skip(SKIP_MS)
                override fun onRewind() = player.skip(-SKIP_MS)
                override fun onStop() = player.close()
            })
            isActive = true
        }
        scope.launch {
            // The system counts the position itself; it needs news only when something else happens.
            player.state.distinctUntilChangedBy { listOf(it.recordingId, it.playing, it.speed, it.durationMs) }.collect(::show)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == TOGGLE) player.toggle()
        show(player.state.value)
        return START_NOT_STICKY
    }

    private fun show(state: PlayState) {
        session.setMetadata(
            MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_TITLE, state.title)
                .putLong(MediaMetadata.METADATA_KEY_DURATION, state.durationMs)
                .build(),
        )
        session.setPlaybackState(
            PlaybackState.Builder()
                .setActions(
                    PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE or
                        PlaybackState.ACTION_SEEK_TO or PlaybackState.ACTION_FAST_FORWARD or PlaybackState.ACTION_REWIND or PlaybackState.ACTION_STOP,
                )
                .setState(if (state.playing) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED, state.positionMs, state.speed)
                .build(),
        )
        val type = if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK else 0
        runCatching { ServiceCompat.startForeground(this, ID, notification(state), type) }
        when {
            state.recordingId == null -> stopSelf()
            // Paused: the notification stays, but can be swiped away.
            !state.playing -> ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_DETACH)
        }
    }

    private fun notification(state: PlayState): Notification {
        val texts = SadaaApp.localized(this)
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val toggle = PendingIntent.getService(this, 1, Intent(this, PlaybackService::class.java).setAction(TOGGLE), PendingIntent.FLAG_IMMUTABLE)
        val icon = if (state.playing) R.drawable.ic_pause else R.drawable.ic_play
        val text = texts.getString(if (state.playing) R.string.pause else R.string.play)
        return Notification.Builder(this, SadaaApp.CHANNEL_PLAYBACK)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(state.title)
            .setContentIntent(open)
            .setOngoing(state.playing)
            .setShowWhen(false)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .addAction(Notification.Action.Builder(android.graphics.drawable.Icon.createWithResource(this, icon), text, toggle).build())
            .setStyle(Notification.MediaStyle().setMediaSession(session.sessionToken).setShowActionsInCompactView(0))
            .build()
    }

    /** The app was swiped away: a paused recording needs no service, a playing one plays on. */
    override fun onTaskRemoved(rootIntent: Intent?) {
        if (!player.state.value.playing) player.close()
    }

    override fun onDestroy() {
        scope.cancel()
        session.release()
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }

    companion object {
        const val SKIP_MS = 10_000L
        private const val TOGGLE = "toggle"
        private const val ID = 2

        fun start(context: Context) {
            // Refused only when the app is in the background; then the sound plays for as long as Android allows.
            runCatching { ContextCompat.startForegroundService(context, Intent(context, PlaybackService::class.java)) }
        }
    }
}
