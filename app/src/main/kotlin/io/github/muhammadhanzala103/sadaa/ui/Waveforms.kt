package io.github.muhammadhanzala103.sadaa.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.muhammadhanzala103.sadaa.record.LevelHistory
import kotlin.math.abs

const val WAVE_BARS = 90

private fun DrawScope.bar(x: Float, width: Float, level: Float, color: Color) {
    val height = (level * size.height).coerceAtLeast(width)
    drawRoundRect(color, Offset(x, (size.height - height) / 2), Size(width, height), CornerRadius(width / 2))
}

/** The sound of the last seconds, moving to the left. [tick] is read only while drawing, so a new value draws again and does nothing else. */
@Composable
fun LiveWave(history: LevelHistory, tick: () -> Long, active: Boolean, modifier: Modifier = Modifier) {
    val signals = LocalSignals.current
    Canvas(modifier) {
        tick()
        val width = 4.dp.toPx()
        val step = 7.dp.toPx()
        val count = (size.width / step).toInt()
        for (i in 0 until count) {
            bar(size.width - (i + 1) * step, width, history.get(i), if (active) signals.record else signals.waveRest)
        }
    }
}

/** A whole recording as a picture. Touching or dragging jumps there. */
@Composable
fun SeekWave(levels: FloatArray, part: Float, marks: List<Float>, description: String, height: Dp = 120.dp, onSeek: (Float) -> Unit) {
    val signals = LocalSignals.current
    val seek by rememberUpdatedState(onSeek)
    Canvas(
        Modifier.fillMaxWidth().height(height)
            .semantics {
                contentDescription = description
                progressBarRangeInfo = ProgressBarRangeInfo(part, 0f..1f)
                setProgress {
                    seek(it)
                    true
                }
            }
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    down.consume()
                    seek((down.position.x / size.width).coerceIn(0f, 1f))
                    drag(down.id) {
                        it.consume()
                        seek((it.position.x / size.width).coerceIn(0f, 1f))
                    }
                }
            },
    ) {
        val step = size.width / levels.size
        levels.forEachIndexed { i, level -> bar(i * step + step * 0.2f, step * 0.6f, level, if ((i + 0.5f) / levels.size <= part) signals.wave else signals.waveRest) }
        marks.forEach { drawCircle(signals.record, 4.dp.toPx(), Offset(it * size.width, 4.dp.toPx())) }
        drawLine(signals.wave, Offset(part * size.width, 0f), Offset(part * size.width, size.height), 2.dp.toPx())
    }
}

/** The picture of a recording with two edges that can be moved. Values run from 0 to 1. */
@Composable
fun RangeWave(levels: FloatArray, from: Float, to: Float, position: Float?, edgeColor: Color, onChange: (Float, Float) -> Unit) {
    val signals = LocalSignals.current
    val current by rememberUpdatedState(from to to)
    val change by rememberUpdatedState(onChange)
    Canvas(
        Modifier.fillMaxWidth().height(150.dp).pointerInput(Unit) {
            awaitEachGesture {
                val down = awaitFirstDown()
                down.consume()
                val (a, b) = current
                val at = down.position.x / size.width
                // The nearer edge follows the finger. When both lie together, the side of the touch decides.
                val first = if (abs(at - a) == abs(at - b)) at < a else abs(at - a) < abs(at - b)
                val move = { x: Float ->
                    val v = (x / size.width).coerceIn(0f, 1f)
                    if (first) change(v.coerceAtMost(current.second), current.second) else change(current.first, v.coerceAtLeast(current.first))
                }
                move(down.position.x)
                drag(down.id) {
                    it.consume()
                    move(it.position.x)
                }
            }
        },
    ) {
        drawRoundRect(edgeColor.copy(alpha = 0.14f), Offset(from * size.width, 0f), Size((to - from) * size.width, size.height), CornerRadius(8.dp.toPx()))
        val step = size.width / levels.size
        levels.forEachIndexed { i, level ->
            val at = (i + 0.5f) / levels.size
            bar(i * step + step * 0.2f, step * 0.6f, level * 0.8f, if (at in from..to) signals.wave else signals.waveRest)
        }
        for (edge in listOf(from, to)) {
            val x = (edge * size.width).coerceIn(3.dp.toPx(), size.width - 3.dp.toPx())
            drawLine(edgeColor, Offset(x, 0f), Offset(x, size.height), 3.dp.toPx())
            drawCircle(edgeColor, 10.dp.toPx(), Offset(x, size.height / 2))
        }
        position?.let { drawLine(signals.record, Offset(it * size.width, 0f), Offset(it * size.width, size.height), 2.dp.toPx()) }
    }
}

/** Loudness from -60 to 0 dB: green, amber from -12, red from -3. */
@Composable
fun LevelMeter(level: () -> Float, description: String, modifier: Modifier = Modifier) {
    val signals = LocalSignals.current
    Canvas(modifier.fillMaxWidth().height(14.dp).semantics { contentDescription = description }) {
        val count = 40
        val step = size.width / count
        val db = level()
        for (i in 0 until count) {
            val mark = -60f + 60f * i / count
            val color = when {
                mark >= -3f -> signals.record
                mark >= -12f -> signals.warn
                else -> signals.good
            }
            drawRoundRect(if (db > mark) color else signals.waveRest.copy(alpha = 0.5f), Offset(i * step, 0f), Size(step * 0.72f, size.height), CornerRadius(2.dp.toPx()))
        }
    }
}
