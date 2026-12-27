package io.github.atlas.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import io.github.atlas.core.*

@Composable
private fun <T> Choice(all: List<Pair<T, String>>, now: T, pick: (T) -> Unit) {
    val feel = LocalFeel.current; val s = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp)).background(s.surfaceContainer).horizontalScroll(rememberScrollState()).padding(12.dp, 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for ((v, name) in all) FilterChip(v == now, { feel.tap(); pick(v) }, { Text(name) }, Modifier.semantics { contentDescription = name }, shape = CircleShape)
    }
}

@Composable
fun SettingsPage(d: Deck, p: Prefs) {
    val s = MaterialTheme.colorScheme; val set = d.book::set
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton({ d.feel.tick(); d.page = Page.HOME }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, tr("Назад", "Back")) }
            Text(tr("Настройки", "Settings"), style = MaterialTheme.typography.headlineSmall)
        }
        Column(Modifier.verticalScroll(rememberScrollState()).imePadding().padding(horizontal = 14.dp)) {
            Group(tr("Вид", "Look")) {
                Choice(listOf(ThemeMode.SYSTEM to tr("Как в системе", "System"), ThemeMode.LIGHT to tr("Светлая", "Light"), ThemeMode.DARK to tr("Тёмная", "Dark"), ThemeMode.AMOLED to "AMOLED"), p.theme) { v -> set { it.copy(theme = v) } }
                Choice(listOf(-1 to "Material You", 258 to tr("Синий", "Blue"), 172 to tr("Море", "Sea"), 142 to tr("Лес", "Forest"), 82 to tr("Солнце", "Sun"), 38 to tr("Коралл", "Coral"), 300 to tr("Фиалка", "Violet")), p.hue) { v -> set { it.copy(hue = v) } }
                Choice(listOf(60 to "60 " + tr("Гц", "Hz"), 90 to "90 " + tr("Гц", "Hz"), 120 to "120 " + tr("Гц", "Hz")), p.hz) { v -> set { it.copy(hz = v) } }
            }
            Group(tr("Карта", "Map")) {
                Item(Icons.Rounded.Layers, tr("Карта и слои", "Map and layers"), mapChoices(p).firstOrNull { it.first == p.map }?.second, onClick = { d.feel.tap(); d.page = Page.LAYERS })
            }
            val packs by d.hands.packs.collectAsState()
            Group(tr("Карта без интернета", "Map without internet")) {
                val busy = packs.any { it.busy }
                for (km in listOf(10.0, 25.0)) Item(Icons.Rounded.DownloadForOffline, tr("Сохранить ${(km * 2).toInt()} × ${(km * 2).toInt()} км", "Save ${(km * 2).toInt()} × ${(km * 2).toInt()} km"), tr("Вокруг места, которое сейчас на карте", "Around the place now on the map"), onClick = if (d.middle != null && !busy) ({ d.save(km) }) else null)
                for (x in packs) Item(Icons.Rounded.Map, x.name, "${x.bytes / 1_048_576} " + tr("МБ", "MB") + when { x.busy -> " · ${(x.part * 100).toInt()}%"; x.cut -> tr(" · остановлено на пределе 50 МБ", " · stopped at the 50 MB limit"); x.part < 1f -> tr(" · не докачано, нажми", " · unfinished, tap"); else -> "" }, onClick = if (!x.busy && !x.cut && x.part < 1f) ({ d.hands.resumePack(x.id) }) else null) {
                    IconButton({ d.feel.tap(); d.hands.dropPack(x.id) }) { Icon(Icons.Rounded.Delete, tr("Удалить ", "Delete ") + x.name) }
                }
            }
            Group(tr("Маршруты", "Routes")) {
                val can = Service.TOMTOM in p.tokens || Service.GOOGLE in p.tokens
                Flip(Icons.Rounded.Traffic, tr("Пробки на карте", "Traffic on the map"), if (can) null else tr("Нужен ключ TomTom или Google, ниже. Помехи на автобанах Германии видны и так.", "Needs a TomTom or Google key, below. German motorway warnings show anyway."), p.jams && can) { v -> if (can) set { it.copy(jams = v) } else d.feel.fail() }
                Flip(Icons.Rounded.Toll, tr("Избегать платных дорог", "Avoid tolls"), null, p.noTolls) { v -> set { it.copy(noTolls = v) } }
                Flip(Icons.Rounded.AddRoad, tr("Избегать автобанов", "Avoid motorways"), null, p.noMotorways) { v -> set { it.copy(noMotorways = v) } }
            }
            val voices by d.hands.speakers.collectAsState()
            Group(tr("Голос", "Voice")) {
                Flip(Icons.AutoMirrored.Rounded.VolumeUp, tr("Подсказки голосом", "Spoken directions"), null, p.speak) { v -> set { it.copy(speak = v) } }
                fun hear() = d.hands.say(tr("Через 300 метров поверните направо", "In 300 metres, turn right"))
                if (voices.isEmpty()) Item(Icons.Rounded.RecordVoiceOver, tr("Голоса не найдены", "No voices found"), tr("Установи голос для своего языка в синтезе речи Android", "Install a voice for your language in Android's text‑to‑speech"))
                else Choice(voices.map { it.id to it.title + if (it.online) tr(" (сеть)", " (online)") else "" }, p.voice) { v -> set { it.copy(voice = v) }; hear() }
                Choice(listOf(0.85f to tr("Медленно", "Slow"), 1f to tr("Обычно", "Normal"), 1.2f to tr("Быстро", "Fast")), p.rate) { v -> set { it.copy(rate = v) }; hear() }
            }
            Group(tr("Ключи", "Keys")) {
                Item(Icons.Rounded.ContentPaste, tr("Вставить все ключи сразу", "Paste all keys at once"), tr("Скопируй текст с ключами и нажми. Можно и просто вставить его в поиск или отправить в Atlas через «Поделиться». Atlas сам разберёт, проверит и зашифрует их на этом телефоне, потом очистит буфер.", "Copy the text with your keys and tap. Pasting it into the search or sharing it to Atlas works too. Atlas sorts, checks and encrypts them on this phone, then clears the clipboard."), onClick = { d.pasteKeys(d.hands.clipboard()) { d.hands.clearClipboard() } })
                for (x in d.pasted) Item(null, x)
                val vault by d.hands.vault.collectAsState()
                if (vault.isNotEmpty()) {
                    Flip(Icons.Rounded.Devices, tr("Одни ключи на всех моих телефонах", "The same keys on all my phones"), tr("Введи ключ на одном, на другом он появится сам. Удаление тоже действует везде.", "Enter a key on one, it appears on the other. Removing works everywhere too."), p.together) { v -> set { it.copy(together = v) } }
                    Item(Icons.Rounded.Sync, tr("Обновить сейчас", "Update now"), vault, onClick = if (p.together) ({ d.feel.tap(); d.hands.meet() }) else null)
                }
            }
            Group(tr("Помощник", "Companion")) {
                Choice(Maker.entries.map { it to it.title }, p.brain) { v -> d.brainChanged(); set { it.copy(brain = v) } }
                val m = p.brain; var k by remember(m) { mutableStateOf("") }; val has = m in p.keys
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp)).background(s.surfaceContainer).padding(16.dp, 12.dp)) {
                    OutlinedTextField(k, { k = it }, Modifier.fillMaxWidth(), label = { Text(tr("Ключ ", "Key for ") + m.title) }, placeholder = { Text(if (has) tr("Сохранён", "Saved") else tr("Вставь сюда", "Paste here")) }, singleLine = true, shape = RoundedCornerShape(18.dp), visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Password))
                    Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        FilledTonalButton({ d.key(m, k); k = "" }, enabled = k.isNotBlank()) { Text(tr("Сохранить", "Save")) }
                        if (has) TextButton({ d.feel.tap(); d.key(m, "") }) { Text(tr("Удалить", "Remove")) }
                    }
                    if (d.keyState.isNotEmpty()) Text(d.keyState, color = s.primary, style = MaterialTheme.typography.bodyMedium)
                    Text(tr("Ключ хранится зашифрованным на этом телефоне. Вопрос, время, цель и ближайшие повороты уходят ${m.title}, координаты нет.", "The key is stored encrypted on this phone. Your question, the time, the destination and next turns go to ${m.title}; coordinates do not."), style = MaterialTheme.typography.bodySmall, color = s.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp))
                }
                Item(Icons.Rounded.Key, tr("Где взять ключ", "Where to get a key"), if (m.free) tr("Есть бесплатный лимит", "Has a free allowance") else tr("Обычно платный", "Usually paid"), onClick = { d.hands.open(m.keyPage) }) { Icon(Icons.AutoMirrored.Rounded.OpenInNew, null) }
                if (d.models.isNotEmpty()) Choice(d.models.take(40).map { it to it.substringAfter('/') }, p.models[m] ?: "") { v -> set { it.copy(models = it.models + (m to v)) } }
            }
            Group(tr("Ключи карт", "Map keys")) {
                for (x in Service.entries) {
                    var k by remember(x) { mutableStateOf("") }; val has = x in p.tokens
                    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp)).background(s.surfaceContainer).padding(16.dp, 12.dp)) {
                        Text(when (x) { Service.GOOGLE -> tr("Карта, пробки и Street View. Включи Map Tiles API и Maps Embed API.", "Map, traffic and Street View. Enable the Map Tiles API and Maps Embed API."); Service.TOMTOM -> tr("Пробки, аварии и три карты TomTom. Бесплатно, банковская карта не нужна.", "Traffic, accidents and three TomTom maps. Free, no bank card."); Service.MAPBOX -> tr("Карты и спутник Mapbox", "Mapbox maps and satellite"); Service.APPLE -> tr("Карта Apple и Look Around. Нужен платный аккаунт разработчика Apple.", "Apple map and Look Around. Needs a paid Apple developer account."); Service.CHARGE -> tr("Зарядки: мощность, разъёмы, исправность. Бесплатно.", "Charging: power, plugs, condition. Free."); Service.TANKER -> tr("Живые цены на топливо в Германии. Бесплатно. Для Австрии ключ не нужен.", "Live fuel prices in Germany. Free. Austria needs no key."); Service.MAPILLARY -> tr("Ещё больше уличных фото. Бесплатно.", "Many more street photos. Free."); Service.WINDY -> tr("Живые камеры: города, горы, дороги. Бесплатно.", "Live cameras: towns, mountains, roads. Free."); Service.MAPTILER -> tr("Карты, спутник, тропы и лыжные трассы. Бесплатно для себя.", "Maps, satellite, trails and ski runs. Free for personal use.") }, style = MaterialTheme.typography.bodySmall, color = s.onSurfaceVariant)
                        OutlinedTextField(k, { k = it }, Modifier.fillMaxWidth().padding(top = 6.dp), label = { Text(x.title) }, placeholder = { Text(if (has) tr("Сохранён", "Saved") else tr("Вставь сюда", "Paste here")) }, singleLine = true, shape = RoundedCornerShape(18.dp), visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Password))
                        Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            FilledTonalButton({ d.token(x, k); k = "" }, enabled = k.isNotBlank()) { Text(tr("Сохранить", "Save")) }
                            if (has) TextButton({ d.feel.tap(); d.token(x, "") }) { Text(tr("Удалить", "Remove")) }
                            TextButton({ d.hands.open(x.page) }) { Text(tr("Где взять", "Where to get")) }
                        }
                        d.tokenState?.takeIf { it.first == x }?.let { Text(it.second, color = s.primary, style = MaterialTheme.typography.bodyMedium) } ?: if (has) Text(tr("Ключ сохранён", "Key saved"), color = s.primary, style = MaterialTheme.typography.bodyMedium) else Unit
                    }
                }
            }
            val trips by d.hands.diary.collectAsState()
            Group(tr("Поездки", "Trips")) { Item(Icons.Rounded.AutoStories, tr("Дневник поездок", "Trip diary"), if (trips.isEmpty()) tr("Пока пусто", "Empty so far") else "${trips.size} · " + Say.metres(trips.sumOf { it.metres }), onClick = { d.feel.tap(); d.page = Page.DIARY }) }
            Group(tr("Уведомления и остров", "Notifications and island")) {
                Item(Icons.Rounded.SmartDisplay, tr("Динамический остров", "Dynamic island"), d.hands.island())
                Item(Icons.Rounded.PlayCircle, tr("Показать пример", "Show an example"), tr("Поворот на 20 секунд, чтобы увидеть, как это выглядит", "A turn for 20 seconds, to see how it looks"), onClick = { d.feel.tap(); d.hands.islandSample() })
                Item(Icons.Rounded.NotificationsActive, tr("Разрешить живые уведомления", "Allow live notifications"), null, onClick = { d.hands.liveSettings() }) { Icon(Icons.AutoMirrored.Rounded.OpenInNew, null) }
            }
            Group(tr("Отклик", "Feedback")) {
                Flip(Icons.Rounded.Vibration, tr("Вибрация", "Haptics"), when (d.feel.motor) { 3 -> tr("Мотор умеет тонкие щелчки", "This motor can do fine clicks"); 2 -> tr("Мотор с управлением силой", "Motor with strength control"); 1 -> tr("Простой мотор", "Simple motor"); else -> null }, p.haptics) { v -> set { it.copy(haptics = v) } }
                Flip(Icons.Rounded.MusicNote, tr("Звуки", "Sounds"), null, p.sounds) { v -> set { it.copy(sounds = v) } }
            }
            val sky by d.hands.sky.collectAsState(); val here by d.hands.here.collectAsState()
            Group(tr("Спутники", "Satellites")) {
                Item(Icons.Rounded.SatelliteAlt, here?.let { tr("Точность ", "Accuracy ") + "±${it.acc.toInt()} " + tr("м", "m") } ?: tr("Место пока неизвестно", "Position not known yet"), if (sky.isEmpty()) tr("Сигнала нет: в помещении это нормально", "No signal: normal indoors") else null)
                Item(Icons.Rounded.Bolt, tr("Быстрее поймать спутники", "Find satellites faster"), tr("Загрузит точное время и орбиты", "Loads the exact time and orbits"), onClick = { if (d.hands.hurryGps()) d.feel.go() else d.feel.fail() })
                for (x in sky) Item(null, x.name, tr("используется ${x.used} из ${x.heard}", "${x.used} of ${x.heard} in use")) { Text("${x.strong.toInt()} dB", color = s.onSurfaceVariant) }
            }
            Group(tr("Ссылки", "Links")) { Item(Icons.Rounded.Link, tr("Открывать ссылки Google и Apple карт", "Open Google and Apple Maps links"), tr("Включи адреса в списке Android. «Поделиться» работает и так.", "Enable the addresses in Android's list. Share works anyway."), onClick = { d.hands.linkSettings() }) }
            Group(tr("Данные", "Data")) {
                Item(Icons.Rounded.Public, "OpenStreetMap", tr("Карты OpenFreeMap, дороги Valhalla (FOSSGIS), поиск Photon (Komoot) и Nominatim", "Maps by OpenFreeMap, roads by Valhalla (FOSSGIS), search by Photon (Komoot) and Nominatim"), onClick = { d.hands.open("https://www.openstreetmap.org/copyright") })
                Item(Icons.Rounded.Streetview, "Panoramax", tr("Открытые фото улиц, лицензия указана на каждом", "Open street photos, licence shown on each"), onClick = { d.hands.open("https://panoramax.fr") })
                Item(Icons.Rounded.LocalGasStation, tr("Цены на топливо", "Fuel prices"), "E-Control (spritpreisrechner.at), Tankerkönig CC BY 4.0", onClick = { d.hands.open("https://www.spritpreisrechner.at") })
                Item(Icons.Rounded.EvStation, "Open Charge Map", tr("Источник и лицензия указаны у каждой зарядки", "Source and licence shown at each place"), onClick = { d.hands.open("https://openchargemap.org") })
                Item(Icons.Rounded.WbSunny, "Open-Meteo, Wikipedia", tr("Погода CC BY 4.0, статьи CC BY-SA 4.0", "Weather CC BY 4.0, articles CC BY-SA 4.0"), onClick = { d.hands.open("https://open-meteo.com") })
                Item(Icons.Rounded.WaterDrop, "RainViewer", tr("Радар осадков", "Rain radar"), onClick = { d.hands.open("https://www.rainviewer.com/") })
                Item(Icons.Rounded.Flight, "adsb.lol", tr("Самолёты от приёмников добровольцев, ODbL", "Aircraft from receivers of volunteers, ODbL"), onClick = { d.hands.open("https://adsb.lol") })
                Item(Icons.Rounded.Hiking, "Waymarked Trails, OpenSnowMap, OpenSeaMap, CyclOSM", tr("Слои энтузиастов OpenStreetMap, CC BY-SA", "Layers by OpenStreetMap enthusiasts, CC BY-SA"), onClick = { d.hands.open("https://waymarkedtrails.org") })
                Item(Icons.Rounded.Warning, "Autobahn GmbH", tr("Помехи на автобанах Германии", "German motorway warnings"), onClick = { d.hands.open("https://autobahn.api.bund.dev") })
                Item(Icons.Rounded.Image, tr("Логотипы", "Logos"), tr("Знаки принадлежат перевозчикам. Файлы: Wikimedia Commons, логотип GKB по CC BY-SA 4.0", "Marks belong to the operators. Files: Wikimedia Commons, GKB logo under CC BY-SA 4.0"), onClick = { d.hands.open("https://commons.wikimedia.org") })
                Item(Icons.Rounded.DirectionsTransit, "Transitous", tr("Открытые расписания транспорта и их источники", "Open public transport timetables and their sources"), onClick = { d.hands.open("https://transitous.org/sources/") })
            }
            Spacer(Modifier.navigationBarsPadding().height(32.dp))
        }
    }
}