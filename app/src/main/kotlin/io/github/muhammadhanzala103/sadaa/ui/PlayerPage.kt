package io.github.muhammadhanzala103.sadaa.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.muhammadhanzala103.sadaa.R
import io.github.muhammadhanzala103.sadaa.SadaaApp
import io.github.muhammadhanzala103.sadaa.data.Bookmark
import io.github.muhammadhanzala103.sadaa.data.Library
import io.github.muhammadhanzala103.sadaa.data.Recording
import io.github.muhammadhanzala103.sadaa.play.PlayState
import io.github.muhammadhanzala103.sadaa.play.PlaybackService
import kotlinx.coroutines.launch

/** The recording behind a page; the page closes when it is gone. */
@Composable
fun rememberRecording(app: SadaaApp, navigator: Navigator, id: Long): Recording? {
    val recording by produceState<Recording?>(null, id) { app.library.watch(id).collect { if (it == null || it.trashedAt != null) navigator.back() else value = it } }
    return recording
}

@Composable
fun rememberWaveform(app: SadaaApp, recording: Recording?): FloatArray {
    val levels by produceState(FloatArray(WAVE_BARS), recording?.file) { if (recording != null) value = app.library.waveform(recording, WAVE_BARS) }
    return levels
}

@Composable
fun PlayerControls(app: SadaaApp, state: PlayState) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
        SkipButton(Icons.Replay, stringResource(R.string.rewind_10)) { app.player.skip(-PlaybackService.SKIP_MS) }
        RoundButton(if (state.playing) Icons.Pause else Icons.Play, stringResource(if (state.playing) R.string.pause else R.string.play), large = true) { app.player.toggle() }
        SkipButton(Icons.Forward, stringResource(R.string.forward_10)) { app.player.skip(PlaybackService.SKIP_MS) }
    }
}

/** An arrow with the number of seconds below it. */
@Composable
private fun SkipButton(icon: ImageVector, label: String, onClick: () -> Unit) {
    Surface(onClick, Modifier.semantics { contentDescription = label }, shape = MaterialTheme.shapes.medium, color = Color.Transparent, contentColor = MaterialTheme.colorScheme.primary) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(icon, null, Modifier.size(30.dp))
            Text("${PlaybackService.SKIP_MS / 1000} s", style = MaterialTheme.typography.labelMedium, modifier = Modifier.clearAndSetSemantics {})
        }
    }
}

@Composable
fun PlayerPage(app: SadaaApp, navigator: Navigator, id: Long, say: (String) -> Unit) {
    val recording = rememberRecording(app, navigator, id) ?: return
    val context = LocalContext.current
    val levels = rememberWaveform(app, recording)
    val state by app.player.state.collectAsStateWithLifecycle()
    val busy by app.recorder.state.collectAsStateWithLifecycle()
    LaunchedEffect(recording.id, busy.busy) { if (!busy.busy) app.player.open(recording) }

    var renaming by remember { mutableStateOf(false) }
    var moving by remember { mutableStateOf(false) }
    var naming by remember { mutableStateOf<Bookmark?>(null) }
    val duration = state.durationMs.coerceAtLeast(1)

    val saved = stringResource(R.string.copy_saved)
    val notSaved = stringResource(R.string.copy_failed)
    val saveCopy = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        if (uri != null) app.scope.launch { say(if (runCatching { app.library.saveCopy(recording, uri) }.isSuccess) saved else notSaved) }
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        PageHeader(recording.title, navigator::back) {
            IconButton({ renaming = true }) { Icon(Icons.Pencil, stringResource(R.string.rename)) }
            IconButton({ context.startActivity(app.library.shareIntent(listOf(recording))) }) { Icon(Icons.Share, stringResource(R.string.share)) }
        }
        Card {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SeekWave(levels, state.positionMs.toFloat() / duration, recording.bookmarks.map { it.ms.toFloat() / duration }, recording.title) { app.player.seek((it * duration).toLong()) }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(Format.time(state.positionMs), style = MaterialTheme.typography.titleMedium)
                    Text(Format.time(recording.durationMs), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                PlayerControls(app, state)
                if (state.failed) Text(stringResource(R.string.play_failed), color = LocalSignals.current.record)
            }
            Choice(stringResource(R.string.speed), listOf(0.75f, 1f, 1.25f, 1.5f, 2f).map { it to "${Format.value(it, "")}×" }, state.speed, compact = true) { app.player.setSpeed(it) }
        }

        SectionTitle(stringResource(R.string.bookmarks))
        Card {
            if (recording.bookmarks.isEmpty()) {
                Text(stringResource(R.string.bookmarks_hint), Modifier.padding(horizontal = 16.dp, vertical = 6.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            recording.bookmarks.forEach { mark ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Surface({ app.player.seek(mark.ms) }, Modifier.weight(1f), color = Color.Transparent) {
                        Row(Modifier.padding(horizontal = 16.dp, vertical = 14.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                            Text(Format.time(mark.ms), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
                            Text(mark.text, style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                    IconButton({ naming = mark }) { Icon(Icons.Pencil, stringResource(R.string.bookmark_name)) }
                    IconButton({ app.scope.launch { app.library.setBookmarks(id, recording.bookmarks - mark) } }) { Icon(Icons.Close, stringResource(R.string.bookmark_delete)) }
                }
            }
            ActionRow(Icons.Flag, stringResource(R.string.bookmark_add)) { app.scope.launch { app.library.setBookmarks(id, (recording.bookmarks + Bookmark(state.positionMs)).distinct()) } }
        }

        Card {
            ActionRow(Icons.Scissors, stringResource(R.string.edit)) { navigator.open(Page.Editor, id) }
            ActionRow(Icons.Wand, stringResource(R.string.clean)) { navigator.open(Page.Clean, id) }
            ActionRow(Icons.Upload, stringResource(R.string.save_copy)) { runCatching { saveCopy.launch(Library.fileName(recording.title)) } }
            ActionRow(Icons.Folder, stringResource(R.string.folder_move), recording.folder.ifEmpty { null }) { moving = true }
            ActionRow(if (recording.favorite) Icons.StarFilled else Icons.Star, stringResource(if (recording.favorite) R.string.favorite_remove else R.string.favorite_add)) {
                app.scope.launch { app.library.setFavorite(id, !recording.favorite) }
            }
            val moved = stringResource(R.string.moved_to_trash)
            ActionRow(Icons.Trash, stringResource(R.string.delete), color = LocalSignals.current.record) {
                app.player.close()
                app.scope.launch { app.library.trash(listOf(id)) }
                say(moved)
            }
        }

        SectionTitle(stringResource(R.string.details))
        Card {
            Detail(stringResource(R.string.detail_length), Format.time(recording.durationMs))
            Detail(stringResource(R.string.detail_size), Format.size(recording.bytes))
            Detail(stringResource(R.string.detail_bitrate), Format.bitrate((recording.bytes * 8000 / recording.durationMs.coerceAtLeast(1)).toInt() / 100 * 100))
            Detail(stringResource(R.string.detail_date), Format.date(recording.createdAt))
        }
    }

    if (renaming) TextDialog(stringResource(R.string.rename), recording.title, stringResource(R.string.save), stringResource(R.string.title), onClose = { renaming = false }) { app.scope.launch { app.library.rename(id, it) } }
    naming?.let { mark ->
        TextDialog(stringResource(R.string.bookmark_name), mark.text, stringResource(R.string.save), allowEmpty = true, onClose = { naming = null }) { text ->
            app.scope.launch { app.library.setBookmarks(id, recording.bookmarks.map { if (it == mark) it.copy(text = text) else it }) }
        }
    }
    if (moving) {
        val all by app.library.recordings.collectAsStateWithLifecycle(emptyList())
        FolderDialog(all.map { it.folder }.filter { it.isNotEmpty() }.distinct().sorted(), { moving = false }) { app.scope.launch { app.library.move(listOf(id), it) } }
    }
}

@Composable
private fun Detail(name: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(name, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.titleMedium)
    }
}
