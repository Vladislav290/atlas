package io.github.atlas.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.DirectionsBike
import androidx.compose.material.icons.automirrored.rounded.DirectionsWalk
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.atlas.core.*
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Composable
fun DiaryPage(d: Deck) {
    val s = MaterialTheme.colorScheme; val all by d.hands.diary.collectAsState(); val zone = ZoneId.systemDefault(); var ask by remember { mutableStateOf(false) }
    val month = LocalDate.now(zone).withDayOfMonth(1).atStartOfDay(zone).toInstant().toEpochMilli(); val now = all.filter { it.from >= month }
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton({ d.feel.tick(); d.back() }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, tr("Назад", "Back")) }
            Text(tr("Дневник поездок", "Trip diary"), Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall)
            if (all.isNotEmpty()) IconButton({ d.feel.tap(); ask = true }) { Icon(Icons.Rounded.DeleteSweep, tr("Стереть дневник", "Clear the diary")) }
        }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp, 4.dp, 16.dp, 40.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                Column(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).background(s.primaryContainer).padding(20.dp)) {
                    Text(tr("В этом месяце", "This month"), style = MaterialTheme.typography.titleSmall, color = s.onPrimaryContainer)
                    Text(if (now.isEmpty()) tr("Поездок ещё не было", "No trips yet") else Say.metres(now.sumOf { it.metres }), style = MaterialTheme.typography.displaySmall.copy(fontWeight = FontWeight.Bold), color = s.onPrimaryContainer)
                    if (now.isNotEmpty()) Text(listOf("${now.size} " + tr(Say.plural(now.size.toLong(), "поездка", "поездки", "поездок"), "trips"), Say.time(now.sumOf { it.seconds })).joinToString(" · "), style = MaterialTheme.typography.bodyMedium, color = s.onPrimaryContainer)
                }
            }
            items(all, key = { it.from }) { x ->
                Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).background(s.surfaceContainer).padding(16.dp, 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(42.dp).clip(CircleShape).background(s.secondaryContainer), Alignment.Center) { Icon(when (x.ride) { Ride.WALK -> Icons.AutoMirrored.Rounded.DirectionsWalk; Ride.BIKE -> Icons.AutoMirrored.Rounded.DirectionsBike; else -> Icons.Rounded.DirectionsCar }, null, Modifier.size(22.dp), s.onSecondaryContainer) }
                    Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                        Text(x.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        val t = Instant.ofEpochMilli(x.from).atZone(zone); Text(DateTimeFormatter.ofPattern("dd.MM, HH:mm").format(t) + " – " + Instant.ofEpochMilli(x.to).hm() + if (x.top > 0) tr(" · до ${x.top} км/ч", " · up to ${x.top} km/h") else "", style = MaterialTheme.typography.bodySmall, color = s.onSurfaceVariant)
                    }
                    Column(horizontalAlignment = Alignment.End) { Text(Say.metres(x.metres), style = MaterialTheme.typography.titleMedium, color = s.primary); Text(Say.time(x.seconds), style = MaterialTheme.typography.labelMedium, color = s.onSurfaceVariant) }
                }
            }
            item { Text(tr("Записываются поездки с навигацией: время, расстояние и цель, без следа на карте. Дневник зашифрован и остаётся на этом телефоне.", "Trips with navigation are kept: time, distance and goal, no track. The diary is encrypted and stays on this phone."), style = MaterialTheme.typography.bodySmall, color = s.onSurfaceVariant, modifier = Modifier.padding(8.dp)) }
        }
    }
    if (ask) AlertDialog({ ask = false }, title = { Text(tr("Стереть дневник?", "Clear the diary?")) }, text = { Text(tr("Вернуть его нельзя.", "It cannot be brought back.")) }, confirmButton = { TextButton({ ask = false; d.feel.tap(); d.hands.clearDiary() }) { Text(tr("Стереть", "Clear")) } }, dismissButton = { TextButton({ ask = false }) { Text(tr("Оставить", "Keep")) } })
}