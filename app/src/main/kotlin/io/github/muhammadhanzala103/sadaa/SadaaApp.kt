package io.github.muhammadhanzala103.sadaa

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.res.Configuration
import io.github.muhammadhanzala103.sadaa.data.AppDatabase
import io.github.muhammadhanzala103.sadaa.data.Library
import io.github.muhammadhanzala103.sadaa.data.Preferences
import io.github.muhammadhanzala103.sadaa.play.AudioPlayer
import io.github.muhammadhanzala103.sadaa.record.Recorder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import java.util.Locale

class SadaaApp : Application() {
    /** For work that must be finished even when the screen is closed. */
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    val preferences by lazy { Preferences(this) }
    val library by lazy { Library(this, AppDatabase.open(this).recordings(), preferences) }
    val recorder by lazy { Recorder(this) }
    val player by lazy { AudioPlayer(this) }

    /** Rescues what a crash left behind. Nothing may be recorded before it is done. */
    lateinit var ready: Deferred<Int>
        private set

    override fun onCreate() {
        super.onCreate()
        ready = scope.async { runCatching { library.tidyUp() }.getOrDefault(0) }
    }

    /** Names of the notification channels follow the language of the app. */
    fun createChannels() {
        val texts = localized(this)
        getSystemService(NotificationManager::class.java).createNotificationChannels(
            listOf(
                NotificationChannel(CHANNEL_RECORDING, texts.getString(R.string.channel_recording), NotificationManager.IMPORTANCE_LOW),
                NotificationChannel(CHANNEL_PLAYBACK, texts.getString(R.string.channel_playback), NotificationManager.IMPORTANCE_LOW),
            ),
        )
    }

    companion object {
        const val CHANNEL_RECORDING = "recording"
        const val CHANNEL_PLAYBACK = "playback"

        fun of(context: Context) = context.applicationContext as SadaaApp

        /** A context whose texts are in the language chosen in the app, not in that of the phone. */
        fun localized(context: Context): Context {
            val locale = Locale.forLanguageTag(Preferences(context).value.language.tag)
            val configuration = Configuration(context.resources.configuration).apply {
                setLocale(locale)
                // Urdu in Latin letters runs from left to right, whatever the phone thinks of Urdu.
                setLayoutDirection(Locale.ENGLISH)
            }
            return context.createConfigurationContext(configuration)
        }
    }
}
