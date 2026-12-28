package io.github.muhammadhanzala103.sadaa.ui

import android.media.AudioDeviceInfo
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.muhammadhanzala103.sadaa.R
import io.github.muhammadhanzala103.sadaa.SadaaApp
import io.github.muhammadhanzala103.sadaa.data.AppSettings
import io.github.muhammadhanzala103.sadaa.data.EncoderSetting
import io.github.muhammadhanzala103.sadaa.data.MicSource
import io.github.muhammadhanzala103.sadaa.data.Mode
import io.github.muhammadhanzala103.sadaa.data.RecordSettings
import io.github.muhammadhanzala103.sadaa.record.Microphone
import io.github.muhammadhanzala103.sadaa.record.RecordState
import kotlin.math.abs

/** Steps that make sense, close together where they matter for voices. */
private val Bitrates = listOf(6, 8, 10, 12, 14, 16, 20, 24, 28, 32, 40, 48, 56, 64, 80, 96, 112, 128, 160, 192, 224, 256, 320, 384, 448, 510).map { it * 1000 }

@Composable
fun StudioPage(app: SadaaApp, settings: AppSettings, recording: RecordState) {
    val current = settings.custom
    val encoder = current.encoder
    var sizeGoal by remember { mutableStateOf(false) }
    var naming by remember { mutableStateOf(false) }

    fun change(update: (RecordSettings) -> RecordSettings) = app.preferences.updateCustom(update)
    fun encoder(update: (EncoderSetting) -> EncoderSetting) = change { it.copy(encoder = update(it.encoder)) }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        PageHeader(stringResource(R.string.nav_studio))
        Text(
            stringResource(if (recording.busy) R.string.studio_while_recording else R.string.studio_text),
            style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        if (!recording.busy) {
            Text(stringResource(R.string.studio_start_from), style = MaterialTheme.typography.titleSmall)
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Mode.entries.filter { it != Mode.Auto }.forEach { mode ->
                    AssistChip({ change { mode.settings } }, { Text(stringResource(mode.label), style = MaterialTheme.typography.labelLarge) })
                }
                settings.presets.forEach { preset ->
                    AssistChip(
                        { change { preset.settings } }, { Text(preset.name, style = MaterialTheme.typography.labelLarge) },
                        trailingIcon = { IconButton({ app.preferences.deletePreset(preset.id) }, Modifier.size(32.dp)) { Icon(Icons.Close, stringResource(R.string.delete_preset), Modifier.size(16.dp)) } },
                    )
                }
            }

            SectionTitle(stringResource(R.string.quality))
            Card {
                val index = Bitrates.indices.minBy { abs(Bitrates[it] - encoder.bitrate) }
                var shown by remember(encoder.bitrate) { mutableStateOf(encoder.bitrate) }
                ValueSlider(
                    stringResource(R.string.s_bitrate), index.toFloat(), 0f..Bitrates.lastIndex.toFloat(), 1f,
                    { i -> Format.bitrate(if (i.toInt() == index) encoder.bitrate else Bitrates[i.toInt()]).also { shown = if (i.toInt() == index) encoder.bitrate else Bitrates[i.toInt()] } },
                    InfoText(R.string.s_bitrate, R.string.s_bitrate_what, R.string.s_bitrate_when),
                ) { i -> encoder { it.copy(bitrate = Bitrates[i.toInt()]) } }
                Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    Text(stringResource(R.string.size_per_hour, Format.size(encoder.copy(bitrate = shown).bytesPerHour)), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    TextButton({ sizeGoal = true }) { Text(stringResource(R.string.size_goal)) }
                }
                Choice(
                    stringResource(R.string.s_mode),
                    listOf("vbr" to stringResource(R.string.mode_vbr), "cvbr" to stringResource(R.string.mode_cvbr), "cbr" to stringResource(R.string.mode_cbr)),
                    encoder.mode, InfoText(R.string.s_mode, R.string.s_mode_what, R.string.s_mode_when),
                ) { v -> encoder { it.copy(mode = v) } }
                Choice(
                    stringResource(R.string.s_channels), listOf(1 to stringResource(R.string.mono), 2 to stringResource(R.string.stereo)),
                    encoder.channels, InfoText(R.string.s_channels, R.string.s_channels_what, R.string.s_channels_when),
                ) { v -> encoder { it.copy(channels = v) } }
                Choice(
                    stringResource(R.string.s_rate), listOf(8_000, 12_000, 16_000, 24_000, 48_000).map { it to "${it / 1000} kHz" },
                    encoder.sampleRate, InfoText(R.string.s_rate, R.string.s_rate_what, R.string.s_rate_when),
                ) { v -> encoder { it.copy(sampleRate = v) } }
                Choice(
                    stringResource(R.string.s_signal),
                    listOf("auto" to stringResource(R.string.signal_auto), "voice" to stringResource(R.string.signal_voice), "music" to stringResource(R.string.signal_music)),
                    encoder.signal, InfoText(R.string.s_signal, R.string.s_signal_what, R.string.s_signal_when),
                ) { v -> encoder { it.copy(signal = v) } }
                Choice(
                    stringResource(R.string.s_frame), listOf(20, 40, 60).map { it to "$it ms" },
                    encoder.frameMs, InfoText(R.string.s_frame, R.string.s_frame_what, R.string.s_frame_when),
                ) { v -> encoder { it.copy(frameMs = v) } }
                ValueSlider(
                    stringResource(R.string.s_complexity), encoder.complexity.toFloat(), 0f..10f, 1f, { Format.value(it, "") },
                    InfoText(R.string.s_complexity, R.string.s_complexity_what, R.string.s_complexity_when),
                ) { v -> encoder { it.copy(complexity = v.toInt()) } }
                SwitchRow(stringResource(R.string.s_dtx), encoder.dtx, { v -> encoder { it.copy(dtx = v) } }, info = InfoText(R.string.s_dtx, R.string.s_dtx_what, R.string.s_dtx_when))
            }

            SectionTitle(stringResource(R.string.microphone))
            Card {
                MicrophoneChoice(app, settings)
                Choice(
                    stringResource(R.string.s_source),
                    listOf(
                        MicSource.Standard to stringResource(R.string.source_standard), MicSource.Raw to stringResource(R.string.source_raw),
                        MicSource.Voice to stringResource(R.string.source_voice), MicSource.Camcorder to stringResource(R.string.source_camcorder),
                    ),
                    current.source, InfoText(R.string.s_source, R.string.s_source_what, R.string.s_source_when),
                ) { v -> change { it.copy(source = v) } }
                ValueSlider(
                    stringResource(R.string.s_gain), current.inputGainDb, -20f..30f, 1f, { Format.value(it, "dB") },
                    InfoText(R.string.s_gain, R.string.s_gain_what, R.string.s_gain_when),
                ) { v -> change { it.copy(inputGainDb = v) } }
                SwitchRow(
                    stringResource(R.string.s_original), current.keepOriginal, { v -> change { it.copy(keepOriginal = v) } },
                    info = InfoText(R.string.s_original, R.string.s_original_what, R.string.s_original_when),
                )
            }
        }

        SectionTitle(stringResource(R.string.filters))
        Text(stringResource(R.string.filters_text), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        FilterCards(current.allFilters) { filters ->
            change { it.copy(filters = filters) }
            if (recording.busy) app.recorder.setFilters(app.preferences.value.custom)
        }
        Spacer(Modifier.size(4.dp))
        if (!recording.busy) OutlinedButton({ naming = true }, Modifier.fillMaxWidth()) { Text(stringResource(R.string.save_preset), Modifier.padding(vertical = 8.dp)) }
    }

    if (naming) TextDialog(stringResource(R.string.save_preset), "", stringResource(R.string.save), stringResource(R.string.preset_name), onClose = { naming = false }) { app.preferences.savePreset(it) }
    if (sizeGoal) SizeGoalDialog(encoder, { sizeGoal = false }) { bitrate -> encoder { it.copy(bitrate = bitrate) } }
}

@Composable
private fun MicrophoneChoice(app: SadaaApp, settings: AppSettings) {
    val devices = remember { Microphone.devices(app) }
    val options = listOf("" to stringResource(R.string.device_auto)) + devices.map {
        Microphone.keyOf(it) to when (it.type) {
            AudioDeviceInfo.TYPE_BUILTIN_MIC -> stringResource(R.string.device_phone) + if (devices.count { d -> d.type == it.type } > 1 && android.os.Build.VERSION.SDK_INT >= 28) " (${it.address})" else ""
            AudioDeviceInfo.TYPE_WIRED_HEADSET -> stringResource(R.string.device_headset)
            AudioDeviceInfo.TYPE_USB_DEVICE, AudioDeviceInfo.TYPE_USB_HEADSET -> "${stringResource(R.string.device_usb)}: ${it.productName}"
            else -> "${stringResource(R.string.device_bluetooth)}: ${it.productName}"
        }
    }
    // A microphone that is not plugged in now counts as automatic.
    val selected = settings.microphone.takeIf { m -> options.any { it.first == m } }.orEmpty()
    Choice(stringResource(R.string.s_device), options, selected, InfoText(R.string.s_device, R.string.s_device_what, R.string.s_device_when)) { v -> app.preferences.update { it.copy(microphone = v) } }
}

@Composable
private fun SizeGoalDialog(encoder: EncoderSetting, onClose: () -> Unit, onDone: (Int) -> Unit) {
    var hours by remember { mutableFloatStateOf(3f) }
    var megabytes by remember { mutableFloatStateOf(20f) }
    val bitrate = EncoderSetting.bitrateFor(hours, megabytes, encoder.frameMs)
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(stringResource(R.string.size_goal), style = MaterialTheme.typography.headlineSmall) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(stringResource(R.string.size_goal_text), style = MaterialTheme.typography.bodyMedium)
                Text(stringResource(R.string.size_goal_hours, Format.value(hours, "")), style = MaterialTheme.typography.titleSmall)
                androidx.compose.material3.Slider(hours, { hours = (it * 2).toInt() / 2f }, valueRange = 0.5f..10f)
                Text(stringResource(R.string.size_goal_mb, megabytes.toInt()), style = MaterialTheme.typography.titleSmall)
                androidx.compose.material3.Slider(megabytes, { megabytes = it.toInt().toFloat() }, valueRange = 5f..200f)
                Text(stringResource(R.string.size_goal_result, Format.bitrate(bitrate)), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
            }
        },
        confirmButton = {
            Button({
                onDone(bitrate)
                onClose()
            }) { Text(stringResource(R.string.apply)) }
        },
        dismissButton = { TextButton(onClose) { Text(stringResource(R.string.cancel)) } },
    )
}
