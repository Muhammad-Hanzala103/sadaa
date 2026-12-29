package io.github.muhammadhanzala103.sadaa.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.muhammadhanzala103.sadaa.R
import kotlin.math.roundToInt

/** An explanation in simple words, opened by the "i" next to everything. */
data class InfoText(@StringRes val title: Int, @StringRes val what: Int, @StringRes val whenToUse: Int)

val LocalInfo = staticCompositionLocalOf<(InfoText) -> Unit> { {} }

@Composable
fun InfoButton(info: InfoText, modifier: Modifier = Modifier) {
    val open = LocalInfo.current
    IconButton(onClick = { open(info) }, modifier = modifier) {
        Icon(Icons.Info, stringResource(R.string.info_about, stringResource(info.title)), tint = MaterialTheme.colorScheme.primary)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InfoSheet(info: InfoText, onClose: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).padding(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(stringResource(info.title), style = MaterialTheme.typography.headlineMedium, modifier = Modifier.semantics { heading() })
            Text(stringResource(R.string.info_what), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 8.dp))
            Text(stringResource(info.what), style = MaterialTheme.typography.bodyLarge)
            Text(stringResource(R.string.info_when), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 8.dp))
            Text(stringResource(info.whenToUse), style = MaterialTheme.typography.bodyLarge)
        }
    }
}

@Composable
fun Card(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Surface(modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.padding(vertical = 8.dp), content = content)
    }
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(text, style = MaterialTheme.typography.headlineSmall, modifier = modifier.padding(top = 12.dp).semantics { heading() })
}

/** Top of every page below the first level. */
@Composable
fun PageHeader(title: String, onBack: (() -> Unit)? = null, actions: @Composable RowScope.() -> Unit = {}) {
    Row(Modifier.fillMaxWidth().heightIn(min = 60.dp), verticalAlignment = Alignment.CenterVertically) {
        if (onBack != null) IconButton(onBack) { Icon(Icons.Back, stringResource(R.string.back)) }
        Text(
            title, style = if (title.length <= 14) MaterialTheme.typography.headlineMedium else MaterialTheme.typography.headlineSmall, maxLines = 2, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).padding(start = if (onBack == null) 4.dp else 0.dp).semantics { heading() },
        )
        actions()
    }
}

@Composable
fun SwitchRow(title: String, checked: Boolean, onChange: (Boolean) -> Unit, text: String? = null, info: InfoText? = null) {
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(
            Modifier.weight(1f).toggleable(checked, role = Role.Switch, onValueChange = onChange).heightIn(min = 56.dp).padding(vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                if (text != null) Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Switch(checked, null, Modifier.padding(start = 12.dp))
        }
        if (info != null) InfoButton(info)
    }
}

/** A line that opens or does something. */
@Composable
fun ActionRow(icon: ImageVector, title: String, text: String? = null, color: Color = LocalContentColor.current, enabled: Boolean = true, onClick: () -> Unit) {
    Surface(onClick = onClick, enabled = enabled, color = Color.Transparent, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.heightIn(min = 56.dp).padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Icon(icon, null, tint = if (color == LocalContentColor.current) MaterialTheme.colorScheme.primary else color)
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium, color = color)
                if (text != null) Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** A few choices next to each other; exactly one is chosen. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun <T> Choice(title: String?, options: List<Pair<T, String>>, selected: T, info: InfoText? = null, compact: Boolean = false, onSelect: (T) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 12.dp, bottom = 4.dp)) {
        if (title != null) {
            Row(Modifier.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                if (info != null) InfoButton(info)
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(if (compact) 5.dp else 8.dp)) {
            options.forEach { (value, name) ->
                FilterChip(
                    selected = value == selected, onClick = { onSelect(value) },
                    label = { Text(name, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(vertical = 8.dp)) },
                    leadingIcon = if (value == selected && !compact) ({ Icon(Icons.Check, null, Modifier.size(18.dp)) }) else null,
                )
            }
        }
    }
}

/** A slider with its name and value. Only letting go is reported to [onDone]; moving shows the value at once. */
@Composable
fun ValueSlider(
    title: String, value: Float, range: ClosedFloatingPointRange<Float>, step: Float, format: (Float) -> String,
    info: InfoText? = null, onDone: (Float) -> Unit,
) {
    var moving by remember(value) { mutableStateOf(value) }
    val snap = { v: Float -> ((v - range.start) / step).roundToInt() * step + range.start }
    Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 12.dp)) {
        Row(Modifier.heightIn(min = if (info == null) 32.dp else 48.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(title, style = if (info == null) MaterialTheme.typography.titleSmall else MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            Text(format(moving), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            if (info != null) InfoButton(info)
        }
        Slider(
            value = moving.coerceIn(range), onValueChange = { moving = snap(it).coerceIn(range) }, onValueChangeFinished = { onDone(moving) }, valueRange = range,
            modifier = Modifier.semantics {
                contentDescription = title
                stateDescription = format(moving)
            },
        )
    }
}

@Composable
fun TextDialog(title: String, initial: String, confirm: String, label: String? = null, allowEmpty: Boolean = false, onClose: () -> Unit, onDone: (String) -> Unit) {
    var text by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(title, style = MaterialTheme.typography.headlineSmall) },
        text = { OutlinedTextField(text, { text = it.take(120) }, singleLine = true, label = label?.let { { Text(it) } }, modifier = Modifier.fillMaxWidth()) },
        confirmButton = {
            Button({
                onDone(text.trim())
                onClose()
            }, enabled = allowEmpty || text.isNotBlank()) { Text(confirm) }
        },
        dismissButton = { TextButton(onClose) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
fun ConfirmDialog(title: String, text: String, confirm: String, dismiss: String = stringResource(R.string.cancel), onClose: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(title, style = MaterialTheme.typography.headlineSmall) },
        text = { Text(text, style = MaterialTheme.typography.bodyLarge) },
        confirmButton = {
            TextButton({
                onClose()
                onConfirm()
            }) { Text(confirm, color = LocalSignals.current.record) }
        },
        dismissButton = { TextButton(onClose) { Text(dismiss) } },
    )
}

@Composable
fun EmptyPage(icon: ImageVector, title: String, text: String? = null) {
    Box(Modifier.fillMaxWidth().padding(top = 80.dp, bottom = 40.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(icon, null, Modifier.size(44.dp), tint = MaterialTheme.colorScheme.outline)
            Text(title, style = MaterialTheme.typography.titleLarge)
            if (text != null) Text(text, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
