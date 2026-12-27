package io.github.atlas.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.atlas.core.Cam
import io.github.atlas.core.Say
import io.github.atlas.core.tr

/** The words Windy asks for wherever its cameras are shown. */
@Composable
private fun WindyCredit(d: Deck, color: Color, modifier: Modifier = Modifier) = Row(modifier, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
    val t = MaterialTheme.typography.labelSmall
    Text("Webcams provided by windy.com", Modifier.clickable { d.hands.open("https://www.windy.com/") }, color, style = t); Text("—", color = color, style = t)
    Text("add a webcam", Modifier.clickable { d.hands.open("https://www.windy.com/webcams/add") }, color, style = t)
}

/** The small picture, never drawn larger than it is. */
@Composable
private fun CamPicture(d: Deck, c: Cam, modifier: Modifier) {
    val s = MaterialTheme.colorScheme; var pic by remember(c.picture) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(c.picture) { if (c.picture.isNotEmpty()) pic = d.picture(c.picture) }
    Box(modifier.clip(RoundedCornerShape(16.dp)).background(s.surfaceContainerHighest), Alignment.Center) {
        pic?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Inside) } ?: Icon(Icons.Rounded.Videocam, null, tint = s.onSurfaceVariant)
        if (c.live) Text("LIVE", Modifier.align(Alignment.TopStart).padding(6.dp).clip(CircleShape).background(Color(0xFFD40F14)).padding(7.dp, 1.dp), Color.White, style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold))
    }
}

/** Cameras close to the open place, in its card. */
@Composable
fun CamStrip(d: Deck) {
    val s = MaterialTheme.colorScheme; if (d.placeCams.isEmpty()) return
    Column(Modifier.padding(top = 14.dp)) {
        Text(tr("Камеры рядом", "Cameras nearby"), Modifier.padding(start = 4.dp, bottom = 8.dp), style = MaterialTheme.typography.titleMedium)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) { items(d.placeCams, key = { it.id }) { c ->
            Column(Modifier.width(136.dp).clip(RoundedCornerShape(16.dp)).clickable { d.camera(c.id) }) {
                CamPicture(d, c, Modifier.size(136.dp, 76.dp)); Text(c.title, Modifier.padding(4.dp), style = MaterialTheme.typography.labelMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        } }
        WindyCredit(d, s.onSurfaceVariant, Modifier.padding(4.dp))
    }
}

@Composable
fun CamsSheet(d: Deck) {
    val s = MaterialTheme.colorScheme
    Column(Modifier.navigationBarsPadding().padding(16.dp, 0.dp, 16.dp, 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(tr("Камеры", "Cameras"), Modifier.weight(1f).padding(start = 6.dp), style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.SemiBold))
            IconButton({ d.feel.tick(); d.back() }) { Icon(Icons.Rounded.Close, tr("Закрыть", "Close")) }
        }
        if (d.busy) LinearProgressIndicator(Modifier.fillMaxWidth().padding(8.dp))
        LazyColumn(Modifier.weight(1f, false), verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(vertical = 8.dp)) {
            items(d.cams, key = { it.id }) { c ->
                Row(Modifier.animateItem().fillMaxWidth().clip(MaterialTheme.shapes.medium).background(s.surfaceContainer).clickable { d.camera(c.id) }.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    CamPicture(d, c, Modifier.size(128.dp, 72.dp)); Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text("${d.cams.indexOf(c) + 1}. ${c.title}", style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(listOf(d.away(c.at)?.let(Say::metres).orEmpty(), c.place).filter { it.isNotEmpty() }.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = s.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
        WindyCredit(d, s.onSurfaceVariant, Modifier.padding(8.dp, 4.dp))
    }
}

/** One camera on the whole screen, in Windy's own player. */
@Composable
fun CamPage(d: Deck) {
    val c = d.cam ?: return
    Column(Modifier.fillMaxSize().background(Color.Black).systemBarsPadding()) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            RoundButton(Icons.AutoMirrored.Rounded.ArrowBack, tr("Назад", "Back")) { d.feel.tick(); d.back() }
            Column(Modifier.padding(start = 14.dp)) {
                Text(c.title, color = Color.White, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text((if (c.live) tr("Прямой эфир", "Live") else tr("Последние сутки", "The last day")) + if (c.place.isNotEmpty()) " · ${c.place}" else "", color = Color.White.copy(alpha = 0.7f), style = MaterialTheme.typography.bodySmall, maxLines = 1)
            }
        }
        Box(Modifier.weight(1f).fillMaxWidth(), Alignment.Center) { if (c.player.isNotEmpty()) Page3(player(c.player), "https://atlas.app/") else Text(tr("У этой камеры нет плеера", "This camera has no player"), color = Color.White) }
        Column(Modifier.fillMaxWidth().padding(16.dp, 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            FilledTonalButton({ d.feel.tap(); d.hands.open(c.page) }) { Text(tr("Открыть на Windy", "Open at Windy")) }; WindyCredit(d, Color.White.copy(alpha = 0.7f), Modifier.padding(top = 6.dp))
        }
    }
}

fun player(url: String) = """<!doctype html><meta name="viewport" content="width=device-width"><style>html,body,iframe{margin:0;border:0;width:100%;height:100%;background:#000}</style><iframe allowfullscreen allow="autoplay; fullscreen" src="${url.replace("&", "&amp;").replace("\"", "%22").replace("<", "%3C")}"></iframe>"""
