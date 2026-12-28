package io.github.muhammadhanzala103.sadaa.play

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.util.Log
import androidx.core.content.ContextCompat
import io.github.muhammadhanzala103.sadaa.SadaaApp
import io.github.muhammadhanzala103.sadaa.data.Recording
import io.github.muhammadhanzala103.sadaa.engine.Native
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.io.File
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

data class PlayState(
    val recordingId: Long? = null,
    val title: String = "",
    val playing: Boolean = false,
    val positionMs: Long = 0,
    val durationMs: Long = 0,
    val speed: Float = 1f,
    val failed: Boolean = false,
)

/** Plays one recording at a time through the engine, so filters can be tried while it plays. */
class AudioPlayer(private val app: SadaaApp) {
    private val mutable = MutableStateFlow(PlayState())
    val state: StateFlow<PlayState> = mutable.asStateFlow()

    private val audio = app.getSystemService(AudioManager::class.java)
    private var session: Session? = null

    private val attributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
    private var resumeAfterFocus = false
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
        .setAudioAttributes(attributes)
        .setWillPauseWhenDucked(true)
        .setOnAudioFocusChangeListener({ change ->
            when (change) {
                AudioManager.AUDIOFOCUS_GAIN -> if (resumeAfterFocus) play()
                AudioManager.AUDIOFOCUS_LOSS -> pause()
                else -> if (state.value.playing) {
                    pause()
                    resumeAfterFocus = true
                }
            }
        }, Handler(Looper.getMainLooper()))
        .build()

    /** Headphones pulled out: nobody wants the recording on the loudspeaker then. */
    private val unplugged = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = pause()
    }
    private var listening = false

    /** Prepares a recording without starting it. Does nothing when it is already there. */
    fun open(recording: Recording) {
        if (state.value.recordingId == recording.id) return
        close()
        mutable.value = PlayState(recording.id, recording.title, durationMs = recording.durationMs, speed = app.preferences.value.playbackSpeed)
        session = Session(app.library.sound(recording), state.value.speed)
    }

    fun play() {
        val session = session ?: return
        if (audio.requestAudioFocus(focus) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) return
        resumeAfterFocus = false
        if (!listening) {
            ContextCompat.registerReceiver(app, unplugged, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY), ContextCompat.RECEIVER_NOT_EXPORTED)
            listening = true
        }
        val fromStart = state.value.durationMs - state.value.positionMs < 50
        if (fromStart) seek(0)
        mutable.update { it.copy(playing = true, failed = false) }
        session.send(Command.Play)
        PlaybackService.start(app)
    }

    fun pause() {
        resumeAfterFocus = false
        if (!state.value.playing) return
        mutable.update { it.copy(playing = false) }
        session?.send(Command.Pause)
    }

    fun toggle() = if (state.value.playing) pause() else play()

    fun seek(ms: Long) {
        val target = ms.coerceIn(0, state.value.durationMs)
        mutable.update { it.copy(positionMs = target) }
        session?.send(Command.Seek(target))
    }

    fun skip(ms: Long) = seek(state.value.positionMs + ms)

    fun setSpeed(speed: Float) {
        mutable.update { it.copy(speed = speed) }
        app.preferences.update { it.copy(playbackSpeed = speed) }
        session?.send(Command.Speed(speed))
    }

    /** Filters for trying out, as the JSON that the engine reads. */
    fun setFilters(json: String) {
        session?.send(Command.Filters(json))
    }

    fun close() {
        session?.send(Command.Close)
        session = null
        audio.abandonAudioFocusRequest(focus)
        if (listening) app.unregisterReceiver(unplugged)
        listening = false
        mutable.value = PlayState()
    }

    private sealed interface Command {
        data object Play : Command
        data object Pause : Command
        data object Close : Command
        data class Seek(val ms: Long) : Command
        data class Speed(val speed: Float) : Command
        data class Filters(val json: String) : Command
    }

    /** One opened file with its thread. Only that thread touches the engine and the loudspeaker. */
    private inner class Session(file: File, private var speed: Float) {
        private val commands = LinkedBlockingQueue<Command>()

        init {
            thread(name = "Playback") {
                Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO)
                try {
                    run(file)
                } catch (e: Exception) {
                    Log.e(TAG, "Playback failed", e)
                    report { it.copy(playing = false, failed = true) }
                }
            }
        }

        fun send(command: Command) = commands.put(command)

        /** An old session must not write into the state of the next one. */
        private fun report(change: (PlayState) -> PlayState) {
            Handler(Looper.getMainLooper()).post { if (session === this) mutable.update(change) }
        }

        private fun run(file: File) {
            val handle = Native.playerOpen(file.path)
            var track: AudioTrack? = null
            try {
                val channels = Native.playerChannels(handle)
                val length = Native.playerLengthMs(handle)
                report { it.copy(durationMs = length) }
                val output = newTrack(channels).also { track = it }
                val buffer = FloatArray(FRAMES * channels)
                var playing = false
                var ended = false
                // Position in the file where the loudspeaker started counting.
                var base = 0L
                var written = 0L

                fun heard(): Long = base + (output.playbackHeadPosition.toLong() and 0xffffffffL) * 1000 / RATE

                fun restart(at: Long) {
                    output.pause()
                    output.flush()
                    Native.playerSeek(handle, at)
                    base = at
                    written = 0
                    ended = false
                    if (playing) output.play()
                }

                while (true) {
                    val command = if (playing) commands.poll() else commands.poll(1, TimeUnit.MINUTES)
                    when (command) {
                        null -> Unit
                        Command.Close -> return
                        Command.Play -> {
                            playing = true
                            setSpeed(output)
                            output.play()
                        }
                        Command.Pause -> {
                            playing = false
                            output.pause()
                            val at = heard().coerceAtMost(length)
                            report { it.copy(positionMs = at) }
                        }
                        is Command.Seek -> restart(command.ms)
                        is Command.Speed -> {
                            speed = command.speed
                            if (playing) setSpeed(output)
                        }
                        is Command.Filters -> {
                            Native.playerSetFilters(handle, command.json)
                            // Sound that waits in the loudspeaker still has the old filters.
                            restart(heard().coerceAtMost(length))
                        }
                    }
                    if (command != null || !playing) continue

                    var count = if (ended) 0 else Native.playerRead(handle, buffer)
                    if (count == 0) {
                        // Silence pushes the last sound out of the buffer of the loudspeaker.
                        ended = true
                        buffer.fill(0f)
                        count = buffer.size
                    } else {
                        written += count / channels
                    }
                    var offset = 0
                    while (offset < count) {
                        val done = output.write(buffer, offset, count - offset, AudioTrack.WRITE_BLOCKING)
                        check(done >= 0) { "The loudspeaker refused the sound ($done)" }
                        offset += done
                    }
                    val position = heard().coerceAtMost(length)
                    if (ended && (output.playbackHeadPosition.toLong() and 0xffffffffL) >= written) {
                        playing = false
                        output.pause()
                        report { it.copy(playing = false, positionMs = length) }
                    } else {
                        report { it.copy(positionMs = position) }
                    }
                }
            } finally {
                track?.release()
                Native.playerClose(handle)
            }
        }

        private fun setSpeed(track: AudioTrack) {
            runCatching { track.playbackParams = track.playbackParams.setSpeed(speed).setPitch(1f) }
        }

        private fun newTrack(channels: Int): AudioTrack {
            val mask = if (channels == 2) AudioFormat.CHANNEL_OUT_STEREO else AudioFormat.CHANNEL_OUT_MONO
            val bytes = AudioTrack.getMinBufferSize(RATE, mask, AudioFormat.ENCODING_PCM_FLOAT)
            return AudioTrack.Builder()
                .setAudioAttributes(attributes)
                .setAudioFormat(AudioFormat.Builder().setSampleRate(RATE).setChannelMask(mask).setEncoding(AudioFormat.ENCODING_PCM_FLOAT).build())
                // Room for three times the speed.
                .setBufferSizeInBytes(maxOf(bytes * 4, RATE * channels * 4 / 4))
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
        }
    }

    private companion object {
        const val TAG = "AudioPlayer"
        const val RATE = 48_000
        const val FRAMES = 1_920
    }
}
