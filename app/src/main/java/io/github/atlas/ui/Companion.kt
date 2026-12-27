package io.github.atlas.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.atlas.core.*
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

/** The colours of the companion: those of the theme and their neighbours on the colour wheel. */
@Composable
private fun aura(): List<Color> { val s = MaterialTheme.colorScheme; return listOf(s.primary, s.tertiary, androidx.compose.ui.graphics.lerp(s.tertiary, Color(0xFFFF7A9A), 0.55f), androidx.compose.ui.graphics.lerp(s.primary, Color(0xFF38D6E8), 0.5f)) }

/** Runs from 0 to 1 again and again while [run] is on, and simply stands still otherwise: a resting screen draws nothing. */
@Composable
private fun drift(ms: Int, run: Boolean): State<Float> {
    val v = remember { mutableFloatStateOf(0f) }; val pace by rememberUpdatedState(ms)
    LaunchedEffect(run) { if (run) { var last = withFrameNanos { it }; while (true) withFrameNanos { now -> v.floatValue = (v.floatValue + (now - last) / 1e6f / pace) % 1f; last = now } } }
    return v
}

/** The four-pointed star, filled with moving colours. It turns while the companion thinks. */
@Composable
fun Spark(size: androidx.compose.ui.unit.Dp, busy: Boolean = false, run: Boolean = busy) {
    val c = aura(); val a0 by drift(if (busy) 1400 else 9000, run); val a = a0 * 360f; val k by animateFloatAsState(if (busy) 1.12f else 1f, label = "grow")
    Icon(Icons.Rounded.AutoAwesome, null, Modifier.size(size).graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen; scaleX = k; scaleY = k; if (busy) rotationZ = a / 4f }.drawWithContent {
        drawContent(); val r = a * PI.toFloat() / 180f; val v = Offset(cos(r), sin(r)) * this.size.width * 0.6f; drawRect(Brush.linearGradient(listOf(c[0], c[1], c[2], c[3]), center - v, center + v), blendMode = BlendMode.SrcIn)
    }, Color.White)
}

/** Light that breathes at the lower edge of the screen; brighter while there is something to think about. */
@Composable
private fun Glow(busy: Boolean, run: Boolean) {
    val c = aura(); val a by drift(11_000, run); val k by animateFloatAsState(if (busy) 0.85f else 0.6f, tween(600), label = "power")
    Canvas(Modifier.fillMaxSize()) {
        val w = size.width; val h = size.height
        for ((i, x) in c.withIndex()) {
            val p = (a + i / 4f) * 2 * PI.toFloat(); val at = Offset(w * (0.5f + 0.42f * cos(p)), h * (0.70f + 0.09f * sin(p * 2))); val r = max(w, h * 0.5f) * 0.6f
            drawCircle(Brush.radialGradient(listOf(x.copy(alpha = k), x.copy(alpha = k * 0.35f), Color.Transparent), at, r), r, at)
        }
    }
}

/** A thin line of light that runs around the panel. */
@Composable
private fun Modifier.rim(busy: Boolean, corner: Float, run: Boolean): Modifier {
    val c = aura(); val a by drift(if (busy) 1800 else 7000, run)
    return drawWithContent {
        drawContent(); val n = c.size; val ring = List(n + 1) { c[it % n] }; val at = a * n; val i = at.toInt(); val f = at - i
        // The colours move along the ring; the brush itself cannot be turned
        val now = List(n + 1) { j -> androidx.compose.ui.graphics.lerp(ring[(j + i) % n], ring[(j + i + 1) % n], f) }
        drawRoundRect(Brush.sweepGradient(now, center), cornerRadius = CornerRadius(corner), style = Stroke((if (busy) 3.5f else 2f) * density))
    }
}

@Composable
private fun Idea(icon: ImageVector, text: String, modifier: Modifier, tap: () -> Unit) {
    val s = MaterialTheme.colorScheme
    Column(modifier.press(text, onClick = tap).clip(RoundedCornerShape(24.dp)).background(s.surfaceContainerHighest.copy(alpha = 0.75f)).padding(16.dp, 14.dp)) {
        Icon(icon, null, Modifier.size(22.dp), s.primary); Text(text, Modifier.padding(top = 10.dp), style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

/** An answer appears word by word, as if it were spoken. Older ones stand still. */
@Composable
private fun Spoken(text: String, fresh: Boolean, step: () -> Unit) {
    val words = remember(text) { Regex("\\S+\\s*").findAll(text).map { it.value }.toList() }; var n by remember(text) { mutableIntStateOf(if (fresh) 0 else words.size) }
    LaunchedEffect(text) { while (n < words.size) { kotlinx.coroutines.delay(38); n++; if (n % 6 == 0) step() } }
    Text(words.take(n).joinToString(""), Modifier.semantics { contentDescription = text }, style = MaterialTheme.typography.bodyLarge)
}

/** The companion over the map: it hears, answers and works the app. */
@Composable
fun CompanionPage(d: Deck, p: Prefs) {
    val s = MaterialTheme.colorScheme; var t by remember { mutableStateOf("") }; val list = rememberLazyListState(); val nav by d.session.nav.collectAsState(); val fresh = remember { mutableIntStateOf(d.talk.size) }
    LaunchedEffect(d.talk.size, d.thinking) { if (d.talk.isNotEmpty()) list.animateScrollToItem(d.talk.size) }
    var lively by remember { mutableStateOf(true) }; val saving = remember { d.hands.saving() }
    LaunchedEffect(d.talk.size, d.thinking) { lively = true; if (!d.thinking) { kotlinx.coroutines.delay(7_000); lively = false } }
    val run = d.thinking || (lively && !saving); val dim = s.scrim.copy(alpha = if (LocalDark.current) 0.38f else 0.12f); val corner = with(androidx.compose.ui.platform.LocalDensity.current) { 36.dp.toPx() }
    Box(Modifier.fillMaxSize().background(dim).clickable(remember { MutableInteractionSource() }, null) { d.feel.tick(); d.back() }) {
        Glow(d.thinking, run)
        Column(
            Modifier.align(Alignment.BottomCenter).statusBarsPadding().navigationBarsPadding().imePadding().padding(10.dp).widthIn(max = 640.dp).fillMaxWidth().heightIn(max = 620.dp)
                .clip(RoundedCornerShape(36.dp)).background(s.surfaceContainerLow).rim(d.thinking, corner, run).clickable(remember { MutableInteractionSource() }, null) {}.padding(16.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Spark(26.dp, d.thinking, run); Spacer(Modifier.width(10.dp))
                Text(if (d.thinking) tr("Думаю…", "Thinking…") else tr("Помощник", "Companion"), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                val has = p.brain in p.keys
                Text(if (has) p.brain.title else tr("Подключить ИИ", "Connect AI"), Modifier.clip(CircleShape).background(if (has) s.surfaceContainerHighest else s.primary).clickable { d.feel.tap(); if (has) d.page = Page.SETTINGS else { d.trouble = tr("Скопируй ключ и вставь его прямо сюда, он бесплатный", "Copy the key and paste it right here, it is free"); d.hands.open(p.brain.keyPage) } }.padding(12.dp, 6.dp), if (has) s.onSurfaceVariant else s.onPrimary, style = MaterialTheme.typography.labelMedium)
                IconButton({ d.feel.tick(); d.back() }) { Icon(Icons.Rounded.KeyboardArrowDown, tr("Назад", "Back")) }
            }
            LazyColumn(Modifier.weight(1f, false).fillMaxWidth(), list, contentPadding = PaddingValues(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (d.talk.isEmpty()) item {
                    val c = aura(); Column {
                        Text(if (nav != null) tr("Я рядом. Что нужно в пути?", "I am here. What do you need on the way?") else tr("Куда отправимся?", "Where shall we go?"), style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.SemiBold, brush = Brush.linearGradient(listOf(c[0], c[1], c[2]))))
                        d.now?.let { Text("${it.sky}. ${it.rain}", Modifier.padding(top = 6.dp), s.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium) }
                        val ideas = if (nav != null) listOf(Icons.Rounded.Navigation to tr("Куда дальше?", "Where next?"), Icons.Rounded.Schedule to tr("Сколько осталось?", "How long left?"), Icons.Rounded.LocalGasStation to tr("Найди заправку", "Find fuel"), Icons.Rounded.LocalCafe to tr("Хочу кофе", "I want coffee"))
                            else listOf(Icons.Rounded.Flight to tr("Покажи самолёты", "Show the aircraft"), Icons.Rounded.WaterDrop to tr("Будет дождь?", "Will it rain?"), Icons.Rounded.LocalCafe to tr("Найди кафе рядом", "Find a cafe nearby"), if (p.parked != null) Icons.Rounded.DirectionsCar to tr("Где моя машина?", "Where is my car?") else Icons.Rounded.LocalParking to tr("Запомни парковку", "Remember the parking"))
                        Column(Modifier.padding(top = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) { for (two in ideas.chunked(2)) Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { for ((i, q) in two) Idea(i, q, Modifier.weight(1f)) { d.feel.tap(); d.ask(q, false) } } }
                    }
                }
                itemsIndexed(d.talk) { i, l ->
                    if (l.mine) Box(Modifier.fillMaxWidth(), Alignment.CenterEnd) { Text(l.text, Modifier.widthIn(max = 300.dp).clip(RoundedCornerShape(24.dp, 24.dp, 6.dp, 24.dp)).background(s.primaryContainer).padding(16.dp, 11.dp), s.onPrimaryContainer) }
                    else Row { Spark(20.dp); Column(Modifier.padding(start = 10.dp)) {
                        Spoken(l.text, i >= fresh.intValue && i == d.talk.lastIndex) { d.feel.tick() }
                        AnimatedVisibility(l.done.isNotEmpty(), enter = fadeIn() + expandVertically()) { Row(Modifier.padding(top = 8.dp).clip(CircleShape).background(s.tertiaryContainer).padding(12.dp, 6.dp), verticalAlignment = Alignment.CenterVertically) { Icon(Icons.Rounded.Check, null, Modifier.size(16.dp), s.onTertiaryContainer); Text(l.done, Modifier.padding(start = 6.dp), s.onTertiaryContainer, style = MaterialTheme.typography.labelMedium) } }
                    } }
                }
                item { if (d.thinking) Dots() }
            }
            Row(Modifier.padding(top = 4.dp).clip(CircleShape).background(s.surfaceContainerHighest).heightIn(min = 58.dp).padding(start = 22.dp, end = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                fun send() { d.feel.tap(); val q = t; t = ""; d.ask(q, false) }
                Box(Modifier.weight(1f)) {
                    if (t.isEmpty()) Text(tr("Спроси или попроси", "Ask or tell me"), color = s.onSurfaceVariant)
                    BasicTextField(t, { t = it }, Modifier.fillMaxWidth().semantics { contentDescription = tr("Вопрос", "Question") }, textStyle = MaterialTheme.typography.bodyLarge.copy(color = s.onSurface), cursorBrush = SolidColor(s.primary), maxLines = 4, keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send), keyboardActions = KeyboardActions(onSend = { send() }))
                }
                val c = aura(); val go = t.isNotBlank()
                Box(Modifier.press(if (go) tr("Отправить", "Send") else tr("Сказать", "Speak"), sink = 0.86f) { if (go) send() else { d.feel.tick(); d.hands.listen { d.ask(it, true) } } }.size(48.dp).clip(CircleShape).background(Brush.linearGradient(listOf(c[0], c[1]))), Alignment.Center) { Icon(if (go) Icons.AutoMirrored.Rounded.Send else Icons.Rounded.Mic, null, Modifier.size(22.dp), s.onPrimary) }
            }
        }
    }
}

@Composable
private fun Dots() {
    val c = aura(); val t = rememberInfiniteTransition(label = "dots"); val a by t.animateFloat(0f, 1f, infiniteRepeatable(tween(1100, easing = LinearEasing)), label = "wave")
    Row(Modifier.padding(start = 30.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) { for (i in 0..2) Box(Modifier.size(9.dp).drawBehind { val k = 0.5f + 0.5f * sin((a - i * 0.16f) * 2 * PI.toFloat()); drawCircle(c[i], size.width / 2 * (0.55f + 0.45f * k), alpha = 0.4f + 0.6f * k) }) }
}
