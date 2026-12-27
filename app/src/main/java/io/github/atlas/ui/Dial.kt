package io.github.atlas.ui

import androidx.compose.animation.core.AnimationState
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateDecay
import androidx.compose.animation.core.exponentialDecay
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.atlas.core.tr
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.sin

const val MAX_TILT = 60f
/** Degrees of tilt per ridge of the wheel. */
const val RIDGE = 2.5f

/** Ridges crossed between two positions, in order; each is one click in the finger. */
fun ridges(from: Float, to: Float): List<Int> {
    val a = floor(from / RIDGE + 1e-4f).toInt(); val b = floor(to / RIDGE + 1e-4f).toInt()
    return if (b > a) (a + 1..b).toList() else (a downTo b + 1).toList()
}

/** The volume wheel of a loudspeaker, turning the map from flat to 3D. Drag it, fling it, or tap to go to the other end. */
@Composable
fun TiltDial(tilt: Float, change: (Float) -> Unit, modifier: Modifier = Modifier) {
    val feel = LocalFeel.current; val s = MaterialTheme.colorScheme; val scope = rememberCoroutineScope()
    var pos by remember { mutableFloatStateOf(tilt) }
    var held by remember { mutableStateOf(false) }
    var spin by remember { mutableStateOf<Job?>(null) }
    val now by rememberUpdatedState(change)
    fun move(to: Float) {
        val v = to.coerceIn(0f, MAX_TILT)
        if (v == pos) return
        for (r in ridges(pos, v)) if (r * RIDGE in 0.1f..MAX_TILT - 0.1f) feel.notch(r * RIDGE / MAX_TILT, r % 6 == 0)
        if (v == 0f || v == MAX_TILT) feel.wall()
        pos = v; now(v)
    }
    // The map was tilted with two fingers: the wheel follows silently
    LaunchedEffect(tilt) { if (!held && spin?.isActive != true) pos = tilt }
    fun sweep(to: Float) { spin?.cancel(); spin = scope.launch { animate(pos, to, animationSpec = tween(520)) { v, _ -> move(v) } } }
    val perPx = with(LocalDensity.current) { MAX_TILT / 190.dp.toPx() }
    Column(
        modifier.width(52.dp).clip(RoundedCornerShape(26.dp)).background(s.surfaceContainerHigh.copy(alpha = 0.96f))
            .draggable(
                rememberDraggableState { d -> move(pos - d * perPx) }, Orientation.Vertical,
                onDragStarted = { held = true; spin?.cancel() },
                onDragStopped = { v ->
                    held = false
                    spin = scope.launch {
                        AnimationState(pos, (-v * perPx).coerceIn(-260f, 260f)).animateDecay(exponentialDecay(2.4f)) { move(value); if (value !in 0f..MAX_TILT) cancelAnimation() }
                        // It never rests between two ridges
                        animate(pos, (pos / RIDGE).roundToInt() * RIDGE, animationSpec = tween(110)) { p, _ -> move(p) }
                    }
                },
            )            .pointerInput(Unit) { detectTapGestures { sweep(if (pos > MAX_TILT / 2) 0f else MAX_TILT) } }
            .semantics { contentDescription = tr("Наклон карты", "Map tilt"); progressBarRangeInfo = ProgressBarRangeInfo(pos, 0f..MAX_TILT); setProgress { v -> sweep(v.coerceIn(0f, MAX_TILT)); true } }
            .padding(vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(if (pos < 1f) "2D" else "3D", style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold), color = if (pos < 1f) s.onSurfaceVariant else s.primary)
        Spacer(Modifier.height(6.dp))
        Canvas(Modifier.size(30.dp, 92.dp)) {
            // Ridges on a cylinder seen from the side: dense and dim at its edges
            val r = size.height / 2; val gap = 15f; val k = pos / RIDGE * gap
            var a = -90f + ((-k % gap) + gap) % gap
            while (a < 90f) {
                val rad = a * PI.toFloat() / 180f; val face = cos(rad); val n = ((k + a) / gap).roundToInt()
                val wide = size.width * (if (n % 6 == 0) 1f else 0.68f); val thick = (3.4f * face).coerceAtLeast(0.6f).dp.toPx()
                val lit = n * RIDGE <= pos + 0.1f && n >= 0
                drawRoundRect((if (lit) s.primary else s.onSurfaceVariant).copy(alpha = (if (lit) 1f else 0.45f) * face * face), Offset((size.width - wide) / 2, r + sin(rad) * r - thick / 2), Size(wide, thick), CornerRadius(thick))
                a += gap
            }
        }
        Spacer(Modifier.height(6.dp))
        Text("${pos.roundToInt().coerceIn(0, 60)}°", style = MaterialTheme.typography.labelSmall, color = s.onSurfaceVariant)
    }
}