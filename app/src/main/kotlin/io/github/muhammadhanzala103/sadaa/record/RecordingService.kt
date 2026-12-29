package io.github.muhammadhanzala103.sadaa.record

import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import io.github.muhammadhanzala103.sadaa.MainActivity
import io.github.muhammadhanzala103.sadaa.R
import io.github.muhammadhanzala103.sadaa.SadaaApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** Keeps the recording alive while the screen is off or another app is open, with buttons in the notification. */
class RecordingService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val recorder get() = SadaaApp.of(this).recorder
    private var wakeLock: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            PAUSE -> recorder.pause()
            RESUME -> recorder.resume()
            STOP -> recorder.stop()
            else -> begin(intent?.getStringExtra(MODE).orEmpty())
        }
        return START_NOT_STICKY
    }

    private fun begin(mode: String) {
        SadaaApp.of(this).createChannels()
        val type = if (Build.VERSION.SDK_INT >= 30) ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE else 0
        try {
            ServiceCompat.startForeground(this, ID, notification(recorder.state.value), type)
        } catch (e: Exception) {
            // Android refuses this when the app is not visible or lacks the permission.
            recorder.fail(RecordNote.NoMicrophone)
            stopSelf()
            return
        }
        wakeLock = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "sadaa:recording").apply { acquire(MAX_HOURS * 3_600_000L) }
        scope.launch {
            // The clock in the notification runs by itself, so a new one is only needed for a new state.
            recorder.state.map { it.phase }.distinctUntilChanged().collect { phase ->
                if (phase != Phase.Idle) runCatching { NotificationManagerCompat.from(this@RecordingService).notify(ID, notification(recorder.state.value)) }
            }
        }
        recorder.run(mode) { stopSelf() }
    }

    override fun onDestroy() {
        scope.cancel()
        wakeLock?.takeIf { it.isHeld }?.release()
        super.onDestroy()
    }

    private fun notification(state: RecordState): Notification {
        val texts = SadaaApp.localized(this)
        val paused = state.phase == Phase.Paused
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        return NotificationCompat.Builder(this, SadaaApp.CHANNEL_RECORDING)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(
                texts.getString(
                    when (state.phase) {
                        Phase.Paused -> R.string.paused
                        Phase.Saving -> R.string.saving
                        else -> R.string.recording_now
                    },
                ),
            )
            .setContentIntent(open)
            .setOngoing(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setColor(0xFFD93A2B.toInt())
            .apply {
                if (state.phase == Phase.Recording || state.phase == Phase.Starting) {
                    setUsesChronometer(true)
                    setShowWhen(true)
                    setWhen(System.currentTimeMillis() - recorder.live.value.elapsedMs)
                } else {
                    setShowWhen(false)
                }
                if (state.phase == Phase.Recording || paused) {
                    if (paused) addAction(R.drawable.ic_play, texts.getString(R.string.resume), action(RESUME))
                    else addAction(R.drawable.ic_pause, texts.getString(R.string.pause), action(PAUSE))
                    addAction(R.drawable.ic_stop, texts.getString(R.string.save), action(STOP))
                }
            }
            .build()
    }

    private fun action(name: String): PendingIntent =
        PendingIntent.getService(this, name.hashCode(), Intent(this, RecordingService::class.java).setAction(name), PendingIntent.FLAG_IMMUTABLE)

    companion object {
        const val MODE = "mode"
        private const val PAUSE = "pause"
        private const val RESUME = "resume"
        private const val STOP = "stop"
        private const val ID = 1

        /** Only a safety net, should the service ever forget to let go. */
        private const val MAX_HOURS = 48
    }
}
