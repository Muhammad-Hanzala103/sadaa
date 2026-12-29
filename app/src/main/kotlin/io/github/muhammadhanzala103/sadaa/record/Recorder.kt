package io.github.muhammadhanzala103.sadaa.record


import android.content.Intent
import android.media.AudioManager
import android.os.Process
import android.os.SystemClock
import android.util.Log
import androidx.core.content.ContextCompat
import io.github.muhammadhanzala103.sadaa.R
import io.github.muhammadhanzala103.sadaa.SadaaApp
import io.github.muhammadhanzala103.sadaa.data.Bookmark
import io.github.muhammadhanzala103.sadaa.data.Library
import io.github.muhammadhanzala103.sadaa.data.Mode
import io.github.muhammadhanzala103.sadaa.data.RecordSettings
import io.github.muhammadhanzala103.sadaa.engine.Native
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.thread
import kotlin.concurrent.withLock

enum class Phase { Idle, Starting, Recording, Paused, Saving }

/** What went wrong, or what the user should know; each has its text in the user interface. */
enum class RecordNote { None, NoMicrophone, StorageFull, Failed, Silenced, PausedForCall }

data class RecordState(
    val phase: Phase = Phase.Idle,
    val bookmarks: List<Bookmark> = emptyList(),
    val note: RecordNote = RecordNote.None,
    /** The recording that was just saved, for the user interface to open. */
    val savedId: Long? = null,
    val settings: RecordSettings = RecordSettings(),
) {
    val busy: Boolean get() = phase != Phase.Idle
}

/** What changes all the time while recording. Kept apart, so that only the parts of the screen that show it are drawn again. */
data class LiveState(
    val elapsedMs: Long = 0,
    /** Level of the microphone in dB, from -120 to 0. */
    val inputDb: Float = -120f,
    /** The microphone was overdriven within the last two seconds. */
    val clipping: Boolean = false,
    val music: Boolean = false,
    val bytes: Long = 0,
)

/** The one recording that can run at a time. It works on a thread of its own; [RecordingService] keeps the app alive. */
class Recorder(private val app: SadaaApp) {
    private val mutable = MutableStateFlow(RecordState())
    val state: StateFlow<RecordState> = mutable.asStateFlow()

    private val mutableLive = MutableStateFlow(LiveState())
    val live: StateFlow<LiveState> = mutableLive.asStateFlow()

    /** The last loudness values, ten per second, from 0 to 1, for the moving picture. Read only from the main thread. */
    val history = LevelHistory()

    private val lock = ReentrantLock()
    private val changed = lock.newCondition()
    private var pauseWanted = false
    private var stopWanted = false
    private var discardWanted = false
    private var newFilters: String? = null

    /** Starts the service, which then calls [run]. Must be called while the app is visible. */
    fun start(settings: RecordSettings, modeId: String) {
        if (state.value.busy) return
        app.player.close()
        lock.withLock {
            pauseWanted = false
            stopWanted = false
            discardWanted = false
            newFilters = null
        }
        history.clear()
        mutableLive.value = LiveState()
        mutable.value = RecordState(phase = Phase.Starting, settings = settings)
        val intent = Intent(app, RecordingService::class.java).putExtra(RecordingService.MODE, modeId)
        runCatching { ContextCompat.startForegroundService(app, intent) }.onFailure {
            Log.w(TAG, "No service", it)
            fail(RecordNote.Failed)
        }
    }

    fun pause() = signal { pauseWanted = true }
    fun resume() = signal { pauseWanted = false }
    fun stop() = signal { stopWanted = true }

    fun discard() = signal {
        discardWanted = true
        stopWanted = true
    }

    /** Other filters while the recording goes on. */
    fun setFilters(settings: RecordSettings) {
        signal { newFilters = settings.filtersJson() }
        mutable.update { it.copy(settings = settings) }
    }

    fun addBookmark() = mutable.update { if (it.phase == Phase.Recording || it.phase == Phase.Paused) it.copy(bookmarks = it.bookmarks + Bookmark(live.value.elapsedMs)) else it }

    /** The user interface has dealt with the saved recording or the message. */
    fun acknowledge() = mutable.update { if (it.phase == Phase.Idle) RecordState() else it.copy(note = RecordNote.None) }

    fun fail(note: RecordNote) {
        mutable.value = RecordState(note = note)
    }

    private fun signal(change: () -> Unit) = lock.withLock {
        change()
        changed.signalAll()
    }

    /** Called by the service. [finished] runs on the main thread when everything is saved. */
    fun run(modeId: String, finished: () -> Unit) {
        if (state.value.phase != Phase.Starting) return finished()
        app.scope.launch {
            app.ready.await()
            val settings = state.value.settings
            thread(name = "Recording") {
                Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
                val outcome = runCatching { record(settings, modeId) }
                app.scope.launch {
                    outcome.onSuccess { mutable.value = it }.onFailure {
                        Log.e(TAG, "Recording failed", it)
                        fail(if (it is MicrophoneException) RecordNote.NoMicrophone else RecordNote.Failed)
                    }
                    finished()
                }
            }
        }
    }

    private class MicrophoneException(cause: Throwable) : Exception(cause)

    private fun record(settings: RecordSettings, modeId: String): RecordState {
        val texts = SadaaApp.localized(app)
        val mode = Mode.of(modeId)?.label?.let(texts::getString) ?: texts.getString(R.string.recording)
        val now = System.currentTimeMillis()
        val time = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT, Locale.ENGLISH).format(Date(now))
        val draft = app.library.Draft(Library.Note(title = "$mode, $time", createdAt = now))

        val microphone = try {
            Microphone(app, settings.source, settings.encoder.channels, app.preferences.value.microphone).also { it.start() }
        } catch (e: Exception) {
            throw MicrophoneException(e)
        }
        // A phone with a single microphone delivers mono, whatever was asked for.
        val actual = settings.copy(encoder = settings.encoder.copy(channels = microphone.channels))
        var note = RecordNote.None
        var bookmarks = emptyList<Bookmark>()
        val handle: Long
        try {
            draft.save(bookmarks)
            handle = Native.recorderCreate(actual.toEngineJson(draft.note.title), draft.sound.path, if (settings.keepOriginal) draft.original.path else null)
        } catch (e: Exception) {
            microphone.close()
            draft.discard()
            throw e
        }

        try {
            note = capture(microphone, handle) { new ->
                if (new != bookmarks) {
                    bookmarks = new
                    draft.save(new)
                }
            }
        } catch (e: Exception) {
            // Storage full or microphone gone: what was recorded until now is still good.
            Log.e(TAG, "Recording ended early", e)
            note = if (app.filesDir.usableSpace < MINIMUM_SPACE) RecordNote.StorageFull else RecordNote.Failed
        } finally {
            microphone.close()
        }
        mutable.update { it.copy(phase = Phase.Saving) }

        val length = runCatching { Native.recorderFinish(handle, draft.wave.path) }.getOrElse {
            Log.e(TAG, "Not closed cleanly", it)
            Native.repair(draft.sound.path).also { Native.analyze(draft.sound.path, draft.wave.path) }
        }
        if (discardWanted || length <= 0) {
            draft.discard()
            return RecordState(note = note)
        }
        val marks = state.value.bookmarks
        val id = kotlinx.coroutines.runBlocking { draft.keep(length, marks, "${draft.note.title} (${texts.getString(R.string.original)})") }
        return RecordState(note = note, savedId = id)
    }

    /** Runs until somebody stops it. Returns a note when it had to end by itself. */
    private fun capture(microphone: Microphone, handle: Long, saveBookmarks: (List<Bookmark>) -> Unit): RecordNote {
        val audio = app.getSystemService(AudioManager::class.java)
        val buffer = FloatArray(Microphone.FRAMES * microphone.channels)
        val status = FloatArray(Native.STATUS_SIZE)
        var clippedAt = Long.MIN_VALUE / 2
        var checkAt = 0L
        var shownAt = 0L
        var pausedForCall = false
        var running = true
        var frames = 0L
        mutable.update { it.copy(phase = Phase.Recording) }
        while (true) {
            val now = SystemClock.elapsedRealtime()
            if (now >= checkAt) {
                checkAt = now + 500
                if (app.filesDir.usableSpace < MINIMUM_SPACE) return RecordNote.StorageFull
                val inCall = app.preferences.value.pauseForCalls && audio.mode in listOf(AudioManager.MODE_RINGTONE, AudioManager.MODE_IN_CALL)
                if (inCall != pausedForCall) {
                    pausedForCall = inCall
                    mutable.update { it.copy(note = if (inCall) RecordNote.PausedForCall else RecordNote.None) }
                }
                if (running) {
                    val silenced = microphone.silenced
                    mutable.update {
                        if (silenced && it.note == RecordNote.None) it.copy(note = RecordNote.Silenced)
                        else if (!silenced && it.note == RecordNote.Silenced) it.copy(note = RecordNote.None)
                        else it
                    }
                }
                saveBookmarks(state.value.bookmarks)
            }

            var filters: String? = null
            val pause = lock.withLock {
                if (stopWanted) return RecordNote.None
                filters = newFilters
                newFilters = null
                pauseWanted || pausedForCall
            }
            filters?.let { Native.recorderSetFilters(handle, it) }
            if (pause == running) {
                // While paused the microphone is really off; Android then also hides its green dot.
                if (pause) microphone.stop() else microphone.start()
                running = !pause
                mutable.update { it.copy(phase = if (pause) Phase.Paused else Phase.Recording) }
                mutableLive.update { it.copy(inputDb = -120f, clipping = false) }
            }
            if (!running) {
                lock.withLock { if (!stopWanted) changed.awaitNanos(300_000_000) }
                continue
            }

            val count = microphone.read(buffer)
            frames = Native.recorderWrite(handle, buffer, count, status)
            if (status[4] > 0) clippedAt = now
            history.offer(status[2], frames)
            if (now - shownAt >= SHOW_EVERY_MS) {
                shownAt = now
                mutableLive.value = LiveState(
                    elapsedMs = frames * 1000 / Microphone.RATE, inputDb = status[0],
                    clipping = now - clippedAt < 2000, music = status[6] > 0, bytes = Native.recorderBytes(handle),
                )
            }
        }
    }

    private companion object {
        const val TAG = "Recorder"

        /** As often as the moving picture gets a new line. */
        const val SHOW_EVERY_MS = 100

        /** Recording ends while there is still room to close the file properly. */
        const val MINIMUM_SPACE = 20L * 1024 * 1024
    }
}

/** A ring with the last loudness values. Written by the recording thread, drawn by the main thread. */
class LevelHistory {
    private val values = FloatArray(SIZE)
    private var current = 0f

    @Volatile
    var count = 0L
        private set

    @Synchronized
    fun offer(db: Float, frames: Long) {
        current = maxOf(current, ((db + 60f) / 60f).coerceIn(0f, 1f))
        if (frames / FRAMES_PER_VALUE > count) {
            values[(count % SIZE).toInt()] = current
            current = 0f
            count++
        }
    }

    /** The value [back] steps before the newest one. */
    @Synchronized
    fun get(back: Int): Float = if (back >= count || back >= SIZE) 0f else values[((count - 1 - back) % SIZE).toInt()]

    @Synchronized
    fun clear() {
        count = 0
        current = 0f
    }

    companion object {
        private const val SIZE = 600
        private const val FRAMES_PER_VALUE = Microphone.RATE / 10
    }
}
