package io.github.muhammadhanzala103.sadaa.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.muhammadhanzala103.sadaa.R
import io.github.muhammadhanzala103.sadaa.SadaaApp
import io.github.muhammadhanzala103.sadaa.data.Library
import io.github.muhammadhanzala103.sadaa.data.Recording
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit

private const val FAVORITES = "*"

@Composable
fun LibraryPage(app: SadaaApp, navigator: Navigator, snackbar: SnackbarHostState) {
    val context = LocalContext.current
    val recordings by app.library.recordings.collectAsStateWithLifecycle(null)
    var query by rememberSaveable { mutableStateOf("") }
    var folder by rememberSaveable { mutableStateOf("") }
    var chosen by rememberSaveable { mutableStateOf(listOf<Long>()) }
    var moving by remember { mutableStateOf(false) }

    val list = recordings.orEmpty()
    val folders = list.map { it.folder }.filter { it.isNotEmpty() }.distinct().sorted()
    val place = folder.takeIf { it == FAVORITES || it in folders }.orEmpty()
    val shown = list.filter {
        (place.isEmpty() || (place == FAVORITES && it.favorite) || it.folder == place) &&
            (query.isBlank() || it.title.contains(query.trim(), ignoreCase = true) || it.folder.contains(query.trim(), ignoreCase = true))
    }
    BackHandler(chosen.isNotEmpty()) { chosen = emptyList() }

    val importFailed = stringResource(R.string.import_failed)
    val import = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        app.scope.launch {
            var failed = false
            uris.forEach { uri -> runCatching { app.library.import(uri) }.onFailure { failed = true } }
            if (failed) snackbar.showSnackbar(importFailed)
        }
    }

    val movedText = stringResource(R.string.moved_to_trash)
    val undo = stringResource(R.string.undo)
    val delete = {
        val ids = chosen
        chosen = emptyList()
        app.scope.launch {
            if (app.player.state.value.recordingId in ids) app.player.close()
            app.library.trash(ids)
            if (snackbar.showSnackbar(movedText, undo, duration = SnackbarDuration.Long) == SnackbarResult.ActionPerformed) app.library.restore(ids)
        }
    }

    Column(Modifier.fillMaxSize()) {
        Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (chosen.isEmpty()) {
                PageHeader(stringResource(R.string.nav_library)) {
                    IconButton({ runCatching { import.launch(arrayOf("audio/*", "application/ogg", "application/octet-stream")) } }) { Icon(Icons.Download, stringResource(R.string.import_file)) }
                    IconButton({ navigator.open(Page.Trash) }) { Icon(Icons.Trash, stringResource(R.string.trash)) }
                }
            } else {
                Row(Modifier.fillMaxWidth().heightIn(min = 60.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton({ chosen = emptyList() }) { Icon(Icons.Close, stringResource(R.string.cancel)) }
                    Text(stringResource(R.string.selected_count, chosen.size), Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                    IconButton({ context.startActivity(app.library.shareIntent(list.filter { it.id in chosen })) }) { Icon(Icons.Share, stringResource(R.string.share)) }
                    IconButton({ moving = true }) { Icon(Icons.Folder, stringResource(R.string.folder_move)) }
                    IconButton({ delete() }) { Icon(Icons.Trash, stringResource(R.string.delete)) }
                }
            }
            if (list.isNotEmpty()) {
                OutlinedTextField(
                    query, { query = it }, Modifier.fillMaxWidth(), singleLine = true, shape = MaterialTheme.shapes.large,
                    placeholder = { Text(stringResource(R.string.search)) }, leadingIcon = { Icon(Icons.Search, null) },
                    trailingIcon = if (query.isNotEmpty()) ({ IconButton({ query = "" }) { Icon(Icons.Close, stringResource(R.string.reset)) } }) else null,
                )
                if (folders.isNotEmpty() || list.any { it.favorite }) {
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        (listOf("" to stringResource(R.string.all), FAVORITES to stringResource(R.string.favorites)) + folders.map { it to it }).forEach { (id, name) ->
                            FilterChip(place == id, { folder = id }, { Text(name, style = MaterialTheme.typography.labelLarge) })
                        }
                    }
                }
            }
        }
        when {
            recordings == null -> Unit
            list.isEmpty() -> EmptyPage(Icons.Mic, stringResource(R.string.library_empty), stringResource(R.string.library_empty_text))
            shown.isEmpty() -> EmptyPage(Icons.Search, stringResource(R.string.nothing_found))
            else -> LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp, 10.dp, 16.dp, 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(shown, key = { it.id }) { recording ->
                    val toggle = { chosen = if (recording.id in chosen) chosen - recording.id else chosen + recording.id }
                    RecordingRow(recording, recording.id in chosen, onClick = { if (chosen.isEmpty()) navigator.open(Page.Player, recording.id) else toggle() }, onLongClick = toggle) {
                        IconButton({ app.scope.launch { app.library.setFavorite(recording.id, !recording.favorite) } }) {
                            Icon(
                                if (recording.favorite) Icons.StarFilled else Icons.Star,
                                stringResource(if (recording.favorite) R.string.favorite_remove else R.string.favorite_add),
                                tint = if (recording.favorite) LocalSignals.current.warn else MaterialTheme.colorScheme.outline,
                            )
                        }
                    }
                }
            }
        }
    }
    if (moving) {
        FolderDialog(folders, { moving = false }) { name ->
            val ids = chosen
            chosen = emptyList()
            app.scope.launch { app.library.move(ids, name) }
        }
    }
}

@Composable
fun RecordingRow(recording: Recording, chosen: Boolean, onClick: () -> Unit, onLongClick: () -> Unit = {}, extra: String? = null, trailing: @Composable () -> Unit = {}) {
    Surface(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).combinedClickable(onLongClick = onLongClick, onClick = onClick).semantics { selected = chosen },
        shape = MaterialTheme.shapes.large, color = if (chosen) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Row(Modifier.padding(start = 16.dp, top = 10.dp, bottom = 10.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            if (chosen) Icon(Icons.Check, null, Modifier.padding(end = 12.dp).size(24.dp), tint = MaterialTheme.colorScheme.primary)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(recording.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(
                    listOfNotNull(Format.time(recording.durationMs), Format.size(recording.bytes), Format.date(recording.createdAt).substringBeforeLast(','), recording.folder.ifEmpty { null }).joinToString("  ·  "),
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (extra != null) Text(extra, style = MaterialTheme.typography.labelMedium, color = LocalSignals.current.warn)
            }
            trailing()
        }
    }
}

@Composable
fun FolderDialog(folders: List<String>, onClose: () -> Unit, onDone: (String) -> Unit) {
    var name by remember { mutableStateOf("") }
    val choose = { folder: String ->
        onDone(folder)
        onClose()
    }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(stringResource(R.string.folder_move), style = MaterialTheme.typography.headlineSmall) },
        text = {
            Column {
                ActionRow(Icons.Close, stringResource(R.string.folder_none)) { choose("") }
                folders.take(8).forEach { ActionRow(Icons.Folder, it) { choose(it) } }
                OutlinedTextField(name, { name = it.take(40) }, Modifier.fillMaxWidth().padding(top = 8.dp), singleLine = true, label = { Text(stringResource(R.string.folder_new)) })
            }
        },
        confirmButton = { TextButton({ choose(name) }, enabled = name.isNotBlank()) { Text(stringResource(R.string.add)) } },
        dismissButton = { TextButton(onClose) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
fun TrashPage(app: SadaaApp, navigator: Navigator) {
    val trash by app.library.trash.collectAsStateWithLifecycle(null)
    var deleting by remember { mutableStateOf<List<Long>?>(null) }
    val list = trash.orEmpty()
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp, 0.dp, 16.dp, 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item { PageHeader(stringResource(R.string.trash), navigator::back) }
        item { Text(stringResource(R.string.trash_text), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        if (trash != null && list.isEmpty()) item { EmptyPage(Icons.Trash, stringResource(R.string.trash_empty)) }
        items(list, key = { it.id }) { recording ->
            val gone = TimeUnit.MILLISECONDS.toDays(System.currentTimeMillis() - (recording.trashedAt ?: 0))
            RecordingRow(recording, false, onClick = {}, extra = stringResource(R.string.days_left, (Library.TRASH_DAYS - gone).coerceAtLeast(0))) {
                IconButton({ app.scope.launch { app.library.restore(listOf(recording.id)) } }) { Icon(Icons.Restore, stringResource(R.string.restore), tint = MaterialTheme.colorScheme.primary) }
                IconButton({ deleting = listOf(recording.id) }) { Icon(Icons.Trash, stringResource(R.string.delete_forever)) }
            }
        }
        if (list.size > 1) item { TextButton({ deleting = list.map { it.id } }, Modifier.fillMaxWidth()) { Text(stringResource(R.string.empty_trash), color = LocalSignals.current.record) } }
    }
    deleting?.let { ids ->
        ConfirmDialog(stringResource(R.string.delete_forever), stringResource(R.string.delete_forever_text), stringResource(R.string.delete_forever), onClose = { deleting = null }) {
            app.scope.launch { app.library.deleteForever(ids) }
        }
    }
}
