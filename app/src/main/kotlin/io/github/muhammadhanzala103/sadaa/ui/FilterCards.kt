package io.github.muhammadhanzala103.sadaa.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import io.github.muhammadhanzala103.sadaa.R
import io.github.muhammadhanzala103.sadaa.data.FilterSetting
import io.github.muhammadhanzala103.sadaa.data.FilterType

/** All filters below each other in the order in which the sound passes them. */
@Composable
fun FilterCards(filters: List<FilterSetting>, onChange: (List<FilterSetting>) -> Unit) {
    fun replace(index: Int, filter: FilterSetting) = onChange(filters.toMutableList().also { it[index] = filter })
    fun swap(a: Int, b: Int) = onChange(filters.toMutableList().also { it[a] = filters[b]; it[b] = filters[a] })

    filters.forEachIndexed { index, filter ->
        val type = FilterType.of(filter.type) ?: return@forEachIndexed
        key(filter.type) {
            Card {
                Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Row(
                        Modifier.weight(1f).toggleable(filter.enabled, role = Role.Switch) { replace(index, filter.copy(enabled = it)) }.heightIn(min = 52.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(stringResource(type.label), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                        Switch(filter.enabled, null, Modifier.padding(horizontal = 8.dp))
                    }
                    InfoButton(InfoText(type.label, type.what, type.whenToUse))
                }
                AnimatedVisibility(filter.enabled) {
                    Column {
                        type.params.forEach { p ->
                            ValueSlider(stringResource(p.label), filter.value(p), p.min..p.max, p.step, { Format.value(it, p.unit) }) { v ->
                                replace(index, filter.copy(params = filter.params + (p.key to v)))
                            }
                        }
                        HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outlineVariant)
                        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            IconButton({ swap(index, index - 1) }, enabled = index > 0) { Icon(Icons.Up, stringResource(R.string.move_up)) }
                            IconButton({ swap(index, index + 1) }, enabled = index < filters.lastIndex) { Icon(Icons.Down, stringResource(R.string.move_down)) }
                            Column(Modifier.weight(1f)) {}
                            if (filter.params.isNotEmpty()) TextButton({ replace(index, filter.copy(params = emptyMap())) }) { Text(stringResource(R.string.reset)) }
                        }
                    }
                }
            }
        }
    }
}
