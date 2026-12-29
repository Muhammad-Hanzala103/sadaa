package io.github.muhammadhanzala103.sadaa.ui

import android.view.WindowManager
import androidx.annotation.StringRes
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.muhammadhanzala103.sadaa.R
import io.github.muhammadhanzala103.sadaa.SadaaApp
import io.github.muhammadhanzala103.sadaa.data.AppLanguage
import io.github.muhammadhanzala103.sadaa.data.AppSettings
import io.github.muhammadhanzala103.sadaa.data.AppTheme
import io.github.muhammadhanzala103.sadaa.data.Mode
import io.github.muhammadhanzala103.sadaa.record.LiveState
import io.github.muhammadhanzala103.sadaa.record.Phase
import io.github.muhammadhanzala103.sadaa.record.RecordNote
import io.github.muhammadhanzala103.sadaa.record.RecordState

@Composable
fun RecordPage(app: SadaaApp, settings: AppSettings, state: RecordState, onLanguage: (AppLanguage) -> Unit, onRecord: () -> Unit, onStudio: () -> Unit) {
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        PageHeader(stringResource(R.string.app_name)) {
            val other = if (settings.language == AppLanguage.English) AppLanguage.RomanUrdu else AppLanguage.English
            val otherName = stringResource(if (other == AppLanguage.English) R.string.language_english else R.string.language_roman)
            TextButton({ onLanguage(other) }) {
                Icon(Icons.Globe, stringResource(R.string.language), Modifier.size(20.dp))
                Text(otherName, Modifier.padding(start = 6.dp), style = MaterialTheme.typography.labelLarge)
            }
            val dark = isDark(settings.theme)
            IconButton({ app.preferences.update { it.copy(theme = if (dark) AppTheme.Light else AppTheme.Dark) } }) {
                Icon(if (dark) Icons.Sun else Icons.Moon, stringResource(if (dark) R.string.theme_light else R.string.theme_dark))
            }
        }
        NoteBanner(state.note) { app.recorder.acknowledge() }
        if (state.busy) RunningRecording(app, settings, state, onStudio) else ReadyToRecord(app, settings, onRecord)
    }
}

@Composable
private fun NoteBanner(note: RecordNote, onClose: () -> Unit) {
    val text = when (note) {
        RecordNote.None -> return
        RecordNote.NoMicrophone -> R.string.note_no_mic
        RecordNote.StorageFull -> R.string.note_storage
        RecordNote.Failed -> R.string.note_failed
        RecordNote.Silenced -> R.string.note_silenced
        RecordNote.PausedForCall -> R.string.note_call
    }
    Surface(Modifier.fillMaxWidth().padding(bottom = 8.dp).semantics { liveRegion = LiveRegionMode.Polite }, shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.primaryContainer) {
        Row(Modifier.padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(text), Modifier.weight(1f).padding(vertical = 12.dp), style = MaterialTheme.typography.bodyMedium)
            IconButton(onClose) { Icon(Icons.Close, stringResource(R.string.close)) }
        }
    }
}

private val Mode.icon: ImageVector
    get() = when (this) {
        Mode.Auto -> Icons.Wand
        Mode.Voice -> Icons.Message
        Mode.Lecture -> Icons.Lecture
        Mode.Music -> Icons.Music
        Mode.Small -> Icons.Compress
    }

@Composable
private fun ReadyToRecord(app: SadaaApp, settings: AppSettings, onRecord: () -> Unit) {
    val select = { id: String -> app.preferences.update { it.copy(selected = id) } }
    Column(Modifier.fillMaxSize()) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.choose_mode), style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(start = 4.dp, bottom = 2.dp))
            Mode.entries.forEach { mode ->
                ModeRow(mode.icon, stringResource(mode.label), stringResource(mode.short), InfoText(mode.label, mode.what, mode.whenToUse), settings.selected == mode.id) { select(mode.id) }
            }
            val own = InfoText(R.string.my_settings, R.string.my_settings_what, R.string.my_settings_when)
            ModeRow(Icons.Sliders, stringResource(R.string.my_settings), stringResource(R.string.my_settings_short), own, settings.selected == AppSettings.CUSTOM) { select(AppSettings.CUSTOM) }
            settings.presets.forEach { preset ->
                ModeRow(Icons.Star, preset.name, stringResource(R.string.preset_short), own, settings.selected == preset.id) { select(preset.id) }
            }
        }
        Column(Modifier.fillMaxWidth().padding(vertical = 12.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            val signals = LocalSignals.current
            Button(
                onRecord, Modifier.fillMaxWidth().heightIn(min = 68.dp), shape = MaterialTheme.shapes.extraLarge,
                colors = ButtonDefaults.buttonColors(containerColor = signals.record, contentColor = signals.onRecord),
            ) {
                Box(Modifier.size(18.dp).background(signals.onRecord, CircleShape))
                Text(stringResource(R.string.start_recording), Modifier.padding(start = 14.dp), style = MaterialTheme.typography.titleLarge)
            }
            Text(
                stringResource(R.string.size_per_hour, Format.size(settings.recordSettings().encoder.bytesPerHour)),
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun ModeRow(icon: ImageVector, title: String, text: String, info: InfoText, selected: Boolean, onSelect: () -> Unit) {
    Surface(
        Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large,
        color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer,
        border = if (selected) BorderStroke(2.dp, MaterialTheme.colorScheme.primary) else null,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Row(
                Modifier.weight(1f).clip(MaterialTheme.shapes.large).selectable(selected, role = Role.RadioButton, onClick = onSelect).heightIn(min = 68.dp).padding(start = 16.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Icon(icon, null, Modifier.size(28.dp), tint = MaterialTheme.colorScheme.primary)
                Column {
                    Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            InfoButton(info, Modifier.padding(end = 4.dp))
        }
    }
}

@Composable
private fun RunningRecording(app: SadaaApp, settings: AppSettings, state: RecordState, onStudio: () -> Unit) {
    val signals = LocalSignals.current
    val recorder = app.recorder
    val live = recorder.live.collectAsStateWithLifecycle()
    val paused = state.phase == Phase.Paused
    var discard by remember { mutableStateOf(false) }

    if (settings.keepScreenOn) {
        val window = LocalActivity.current?.window
        DisposableEffect(window) {
            window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            onDispose { window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
        }
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Card {
            Column(Modifier.fillMaxWidth().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(Modifier.size(12.dp).background(if (paused) signals.waveRest else signals.record, CircleShape))
                    Text(
                        stringResource(
                            when (state.phase) {
                                Phase.Paused -> R.string.paused
                                Phase.Saving -> R.string.saving
                                else -> R.string.recording_now
                            },
                        ),
                        style = MaterialTheme.typography.titleMedium,
                    )
                }
                Clock(live)
                LiveWave(recorder.history, { live.value.elapsedMs }, !paused, Modifier.fillMaxWidth().height(120.dp))
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    LevelMeter({ live.value.inputDb }, stringResource(R.string.level_input))
                    LevelText(live, paused)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    SizeText(live)
                    if (state.bookmarks.isNotEmpty()) {
                        Text(stringResource(R.string.marks_count, state.bookmarks.size), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
        val active = state.phase == Phase.Recording || paused
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
            RoundButton(Icons.Trash, stringResource(R.string.discard), active) { discard = true }
            RoundButton(if (paused) Icons.Play else Icons.Pause, stringResource(if (paused) R.string.resume else R.string.pause), active) { if (paused) recorder.resume() else recorder.pause() }
            RoundButton(Icons.Flag, stringResource(R.string.mark), active) { recorder.addBookmark() }
        }
        Button(
            { recorder.stop() }, Modifier.fillMaxWidth().heightIn(min = 68.dp), enabled = active, shape = MaterialTheme.shapes.extraLarge,
            colors = ButtonDefaults.buttonColors(containerColor = signals.record, contentColor = signals.onRecord),
        ) {
            Box(Modifier.size(18.dp).background(signals.onRecord, MaterialTheme.shapes.extraSmall))
            Text(stringResource(R.string.stop_and_save), Modifier.padding(start = 14.dp), style = MaterialTheme.typography.titleLarge)
        }
        if (!state.settings.auto) TextButton(onStudio) { Text(stringResource(R.string.filters)) }
    }

    if (discard) {
        ConfirmDialog(stringResource(R.string.discard_question), stringResource(R.string.discard_text), stringResource(R.string.discard), stringResource(R.string.keep_recording), onClose = { discard = false }) { recorder.discard() }
    }
}

// Each of these follows only what it shows: the clock is made anew once a second, the others when their text changes.

@Composable
private fun Clock(live: State<LiveState>) {
    val time by remember(live) { derivedStateOf { Format.time(live.value.elapsedMs) } }
    Text(time, style = MaterialTheme.typography.displayLarge)
}

@Composable
private fun SizeText(live: State<LiveState>) {
    val size by remember(live) { derivedStateOf { Format.size(live.value.bytes) } }
    Text(stringResource(R.string.size_now, size), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

private enum class Level(@StringRes val text: Int) { TooLoud(R.string.too_loud), Music(R.string.music_detected), Low(R.string.level_low), Good(R.string.level_good) }

@Composable
private fun LevelText(live: State<LiveState>, paused: Boolean) {
    val signals = LocalSignals.current
    val level by remember(live) {
        derivedStateOf {
            val now = live.value
            when {
                now.clipping -> Level.TooLoud
                now.music -> Level.Music
                now.inputDb < -45f -> Level.Low
                else -> Level.Good
            }
        }
    }
    val color = when (level) {
        Level.TooLoud -> signals.record
        Level.Low -> signals.warn
        else -> signals.good
    }
    Text(if (paused) "" else stringResource(level.text), Modifier.fillMaxWidth(), color = color, textAlign = TextAlign.Center, style = MaterialTheme.typography.titleSmall)
}

@Composable
fun RoundButton(icon: ImageVector, label: String, enabled: Boolean = true, large: Boolean = false, onClick: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Surface(
            onClick, Modifier.size(if (large) 76.dp else 60.dp).semantics { contentDescription = label }, enabled = enabled, shape = CircleShape,
            color = if (large) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondaryContainer,
        ) {
            Box(contentAlignment = Alignment.Center) { Icon(icon, null, Modifier.size(if (large) 34.dp else 26.dp)) }
        }
        // The button already says its name to screen readers.
        if (!large) Text(label, Modifier.clearAndSetSemantics {}, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
