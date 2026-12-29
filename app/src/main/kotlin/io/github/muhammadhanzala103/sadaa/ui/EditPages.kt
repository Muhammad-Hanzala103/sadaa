package io.github.muhammadhanzala103.sadaa.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.muhammadhanzala103.sadaa.R
import io.github.muhammadhanzala103.sadaa.SadaaApp
import io.github.muhammadhanzala103.sadaa.data.AppJson
import io.github.muhammadhanzala103.sadaa.data.Library
import io.github.muhammadhanzala103.sadaa.data.Mode
import io.github.muhammadhanzala103.sadaa.data.RecordSettings
import io.github.muhammadhanzala103.sadaa.data.Recording
import io.github.muhammadhanzala103.sadaa.engine.Native
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString
import java.util.concurrent.atomic.AtomicBoolean

/** One long job at a time, with its progress and a way to stop it. */
private class JobState(private val app: SadaaApp, private val navigator: Navigator, private val failed: () -> Unit) {
    var progress by mutableStateOf<Float?>(null)
        private set
    private val stopped = AtomicBoolean()

    fun run(work: suspend (Native.Progress) -> Long) {
        if (progress != null) return
        stopped.set(false)
        progress = 0f
        app.player.pause()
        app.scope.launch {
            val result = runCatching { work { part -> progress = part; !stopped.get() } }
            progress = null
            result.onSuccess { navigator.showRecording(it) }.onFailure { if (!stopped.get()) failed() }
        }
    }

    fun stop() = stopped.set(true)
}

@Composable
private fun rememberJob(app: SadaaApp, navigator: Navigator, say: (String) -> Unit): JobState {
    val text = stringResource(R.string.editor_failed)
    val job = remember { JobState(app, navigator) { say(text) } }
    job.progress?.let { part ->
        AlertDialog(
            onDismissRequest = {},
            title = { Text(stringResource(R.string.editor_working), style = MaterialTheme.typography.headlineSmall) },
            text = { LinearProgressIndicator({ part }, Modifier.fillMaxWidth()) },
            confirmButton = { TextButton(job::stop) { Text(stringResource(R.string.cancel)) } },
        )
    }
    return job
}

@Composable
fun EditorPage(app: SadaaApp, navigator: Navigator, id: Long, say: (String) -> Unit) {
    val recording = rememberRecording(app, navigator, id) ?: return
    val levels = rememberWaveform(app, recording)
    val state by app.player.state.collectAsStateWithLifecycle()
    val job = rememberJob(app, navigator, say)
    var from by rememberSaveable { mutableFloatStateOf(0f) }
    var to by rememberSaveable { mutableFloatStateOf(1f) }
    var joining by remember { mutableStateOf(false) }
    val length = recording.durationMs
    val fromMs = (from * length).toLong()
    val toMs = (to * length).toLong()
    LaunchedEffect(recording.id) { app.player.open(recording) }
    // Listening to the chosen part ends where the part ends.
    LaunchedEffect(state.positionMs >= toMs && state.playing) { if (state.playing && state.positionMs >= toMs && toMs < length) app.player.pause() }

    val path = app.library.sound(recording).path
    fun title(suffix: String) = "${recording.title} ($suffix)"
    fun render(suffix: String, make: suspend () -> Library.Job) = job.run { progress ->
        app.library.render(make().copy(encoder = app.library.encoderFor(recording)), title(suffix), recording.folder, progress)
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        PageHeader(stringResource(R.string.edit), navigator::back)
        Text(stringResource(R.string.editor_hint), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Card {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                RangeWave(levels, from, to, if (length > 0) state.positionMs.toFloat() / length else null, MaterialTheme.colorScheme.primary) { a, b ->
                    from = a
                    to = b
                }
                val step = 100f / length.coerceAtLeast(1)
                Edge(stringResource(R.string.editor_from), fromMs) { from = (from + it * step).coerceIn(0f, to) }
                Edge(stringResource(R.string.editor_to), toMs) { to = (to + it * step).coerceIn(from, 1f) }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                    RoundButton(if (state.playing) Icons.Pause else Icons.Play, stringResource(if (state.playing) R.string.pause else R.string.play), large = true) {
                        if (!state.playing && (state.positionMs < fromMs || state.positionMs >= toMs - 50)) app.player.seek(fromMs)
                        app.player.toggle()
                    }
                }
            }
        }
        val part = stringResource(R.string.suffix_part)
        val cut = stringResource(R.string.suffix_cut)
        val fade = stringResource(R.string.suffix_fade)
        val loud = stringResource(R.string.suffix_loud)
        val chosen = toMs - fromMs >= 100
        val whole = fromMs == 0L && toMs >= length
        Card {
            ActionRow(Icons.Check, stringResource(R.string.editor_keep), stringResource(R.string.editor_keep_text), enabled = chosen && !whole) {
                job.run { app.library.keepPart(recording, fromMs, toMs, title(part)) }
            }
            ActionRow(Icons.Scissors, stringResource(R.string.editor_remove), stringResource(R.string.editor_remove_text), enabled = chosen && !whole) {
                render(cut) { Library.Job(listOf(Library.Part(path, 0, fromMs), Library.Part(path, toMs))) }
            }
            ActionRow(Icons.Join, stringResource(R.string.editor_join), stringResource(R.string.editor_join_text)) { joining = true }
            ActionRow(Icons.Fade, stringResource(R.string.editor_fades), stringResource(R.string.editor_fades_text)) {
                render(fade) { Library.Job(listOf(Library.Part(path)), fadeInMs = 1000, fadeOutMs = 1000) }
            }
            ActionRow(Icons.Volume, stringResource(R.string.editor_loudness), stringResource(R.string.editor_loudness_text)) {
                render(loud) { Library.Job(listOf(Library.Part(path)), normalize = true) }
            }
        }
        Text(stringResource(R.string.editor_new), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }

    if (joining) {
        val joined = stringResource(R.string.suffix_joined)
        ChooseRecording(app, id, { joining = false }) { other ->
            render(joined) { Library.Job(listOf(Library.Part(path), Library.Part(app.library.sound(other).path))) }
        }
    }
}

/** The time of one edge with buttons for a tenth of a second. */
@Composable
private fun Edge(name: String, ms: Long, onMove: (Int) -> Unit) {
    // With large letters the buttons go to a line of their own.
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, itemVerticalAlignment = Alignment.CenterVertically) {
        Text(name, style = MaterialTheme.typography.titleMedium)
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton({ onMove(-1) }) { Text("−0.1 s") }
            Text(Format.exactTime(ms), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
            TextButton({ onMove(1) }) { Text("+0.1 s") }
        }
    }
}

@Composable
private fun ChooseRecording(app: SadaaApp, except: Long, onClose: () -> Unit, onChosen: (Recording) -> Unit) {
    val all by app.library.recordings.collectAsStateWithLifecycle(emptyList())
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(stringResource(R.string.choose_recording), style = MaterialTheme.typography.headlineSmall) },
        text = {
            val others = all.filter { it.id != except }
            if (others.isEmpty()) Text(stringResource(R.string.library_empty))
            LazyColumn(Modifier.heightIn(max = 380.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                items(others, key = { it.id }) { r ->
                    RecordingRow(r, false, onClick = {
                        onClose()
                        onChosen(r)
                    })
                }
            }
        },
        confirmButton = { TextButton(onClose) { Text(stringResource(R.string.cancel)) } },
    )
}

/** Tries filters on a finished recording while it plays, and saves the result as a new one. */
@Composable
fun CleanPage(app: SadaaApp, navigator: Navigator, id: Long, say: (String) -> Unit) {
    val recording = rememberRecording(app, navigator, id) ?: return
    val levels = rememberWaveform(app, recording)
    val state by app.player.state.collectAsStateWithLifecycle()
    val job = rememberJob(app, navigator, say)
    var text by rememberSaveable { mutableStateOf(AppJson.encodeToString(Mode.Lecture.settings)) }
    val settings = remember(text) { AppJson.decodeFromString<RecordSettings>(text) }
    var listening by rememberSaveable { mutableStateOf(true) }
    val filters = settings.engineFilters()

    LaunchedEffect(recording.id) { app.player.open(recording) }
    LaunchedEffect(recording.id, text, listening) { app.player.setFilters(if (listening) settings.filtersJson() else "[]") }
    DisposableEffect(Unit) { onDispose { app.player.setFilters("[]") } }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        PageHeader(stringResource(R.string.clean), navigator::back)
        Text(stringResource(R.string.clean_text), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Card {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                val duration = state.durationMs.coerceAtLeast(1)
                SeekWave(levels, state.positionMs.toFloat() / duration, emptyList(), recording.title, 80.dp) { app.player.seek((it * duration).toLong()) }
                PlayerControls(app, state)
            }
            SwitchRow(stringResource(R.string.clean_compare), listening, { listening = it })
        }
        val clean = stringResource(R.string.suffix_clean)
        Button(
            {
                job.run { progress ->
                    val job = Library.Job(listOf(Library.Part(app.library.sound(recording).path)), filters = filters, encoder = app.library.encoderFor(recording))
                    app.library.render(job, "${recording.title} ($clean)", recording.folder, progress)
                }
            },
            Modifier.fillMaxWidth().heightIn(min = 60.dp), enabled = filters.isNotEmpty(), shape = MaterialTheme.shapes.large,
        ) { Text(stringResource(if (filters.isEmpty()) R.string.clean_none else R.string.clean_save), style = MaterialTheme.typography.titleMedium) }
        FilterCards(settings.allFilters) { text = AppJson.encodeToString(settings.copy(filters = it)) }
    }
}
