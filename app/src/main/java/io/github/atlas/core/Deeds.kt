package io.github.atlas.core

import org.json.JSONObject

/** What the companion can do besides talking. Nothing here starts a trip, sends anything or deletes anything. */
enum class Can { ROUTE, SHOW, NEAR, LAYER, PARK, CAR, CAMERAS, WEATHER, HOME, WORK }
data class Deed(val act: Can, val what: String = "", val on: Boolean = true)

object Deeds {
    /** Told to the model. It answers in words and may add one line for the app. */
    val RULES = "\n\nYou can also operate the app. If, and only if, the user asks for something from this list, answer with one short sentence and add ONE last line starting with DO and a JSON object. " +
        "DO {\"act\":\"route\",\"what\":\"place name\"} shows ways to a place. DO {\"act\":\"show\",\"what\":\"place name\"} shows a place. DO {\"act\":\"near\",\"what\":\"${Need.entries.joinToString("|") { it.name.lowercase() }}\"} lists the nearest ones. " +
        "DO {\"act\":\"layer\",\"what\":\"${layers().keys.joinToString("|")}\",\"on\":true} turns a map layer on or off. DO {\"act\":\"park\"} remembers where the car stands. DO {\"act\":\"car\"} leads back to it. DO {\"act\":\"cameras\"} shows live cameras. DO {\"act\":\"weather\"} opens the weather here. DO {\"act\":\"home\"} and DO {\"act\":\"work\"} show the way home or to work. " +
        "Never write a DO line for anything else, and never claim that something was done without a DO line."

    fun layers(): Map<String, Extra?> = Extra.entries.associateBy { it.name.lowercase() } + mapOf("traffic" to null, "relief" to null, "buildings" to null)

    /** Takes the line for the app out of an answer. Anything unknown is ignored. */
    fun read(answer: String): Pair<String, Deed?> {
        val m = Regex("(?m)^\\s*`{0,3}\\s*DO\\s*(\\{.*?\\})\\s*`{0,3}\\s*$").find(answer) ?: return answer to null
        val text = answer.removeRange(m.range).trim()
        val j = runCatching { JSONObject(m.groupValues[1]) }.getOrNull() ?: return text to null
        val act = Can.entries.firstOrNull { it.name.equals(j.optString("act"), true) } ?: return text to null
        val what = j.optString("what").trim().take(80)
        val good = when (act) { Can.ROUTE, Can.SHOW -> what.length > 1; Can.NEAR -> Need.entries.any { it.name.equals(what, true) }; Can.LAYER -> what.lowercase() in layers(); else -> true }
        return text to if (good) Deed(act, if (act == Can.NEAR || act == Can.LAYER) what.lowercase() else what, j.optBoolean("on", true)) else null
    }

    private val NEEDS = listOf(
        Need.FUEL to "заправ|бензин|дизел|petrol|fuel|gas station", Need.CHARGE to "зарядк|зарядить машин|charging|charger", Need.PHARMACY to "аптек|pharmac", Need.SHOP to "супермаркет|магазин|продукт|supermarket|grocer", Need.CAFE to "кафе|кофе|coffee|cafe",
        Need.FOOD to "ресторан|поесть|покушать|голод|restaurant|hungry|food", Need.CASH to "банкомат|наличн|\\batm\\b|cash", Need.WC to "туалет|toilet|restroom|\\bwc\\b", Need.WATER to "попить|питьев|drinking water", Need.VIEW to "красив\\w* вид|смотров|viewpoint",
    )
    private val LAYERS = listOf(
        "planes" to "самол[её]т|plane|aircraft|flight", "rain" to "дожд|радар|осадк|rain|radar", "rail" to "рельс|железн|трамва|railway|rails", "hike" to "пеш\\w* троп|тропы|hiking|trails", "bike" to "вело|cycl|bike", "mtb" to "\\bmtb\\b|горн\\w* вело", "snow" to "лыж|горнолыж|\\bski", "sea" to "буи|маяки|морск|sea\\b|nautical",
        "traffic" to "пробк|traffic", "relief" to "рельеф|relief", "buildings" to "дома|здани|buildings",
    )

    /** Plain wishes are understood here, without a key and without the network. */
    fun local(q: String): Deed? {
        val t = q.lowercase().trim(); if (t.length > 60) return null
        fun has(rx: String) = Regex(rx).containsMatchIn(t)
        val off = has("выключи|убери|скрой|отключи|turn off|hide|remove"); val on = has("включи|покажи|отобрази|turn on|show|enable")
        if (has("^(поехали |едем |веди |отвези )?(меня )?домой\\W*$|^(take me |go )?home\\W*$")) return Deed(Can.HOME)
        if (has("^(поехали |едем |веди |отвези )?(меня )?на работу\\W*$|^(take me |go )?to work\\W*$")) return Deed(Can.WORK)
        if (has("(запомни|сохрани|отметь).*(машин|парков)|я припарковал|(save|remember).*(car|parking)|i parked")) return Deed(Can.PARK)
        if (has("где (моя )?машина|к машине|найди машину|where.*my car|find my car")) return Deed(Can.CAR)
        if (has("камер|webcam|cameras") && !off) return Deed(Can.CAMERAS)
        if (on || off) (LAYERS.firstOrNull { it.first == "mtb" && has(it.second) } ?: LAYERS.firstOrNull { has(it.second) })?.let { return Deed(Can.LAYER, it.first, !off) }
        if (has("погод|будет дождь|нужен зонт|weather|will it rain|umbrella")) return Deed(Can.WEATHER)
        if (has("рядом|ближайш|где|найди|хочу|нуж|nearest|nearby|find|where|need|want") || t.split(' ').size <= 2) NEEDS.firstOrNull { has(it.second) }?.let { return Deed(Can.NEAR, it.first.name.lowercase()) }
        return null
    }

    /** What is said when it was understood without a model, and what stands on the small sign under an answer. */
    fun words(d: Deed): String = when (d.act) {
        Can.ROUTE -> tr("Строю маршрут: ${d.what}", "Finding the way: ${d.what}"); Can.SHOW -> tr("Показываю: ${d.what}", "Showing: ${d.what}")
        Can.NEAR -> tr("Ищу рядом: ", "Looking nearby: ") + Need.entries.first { it.name.equals(d.what, true) }.title.lowercase()
        Can.LAYER -> (if (d.on) tr("Включил слой: ", "Layer on: ") else tr("Выключил слой: ", "Layer off: ")) + (layers()[d.what]?.title ?: when (d.what) { "traffic" -> tr("Пробки", "Traffic"); "relief" -> tr("Рельеф", "Relief"); else -> tr("Дома в 3D", "3D buildings") }).lowercase()
        Can.PARK -> tr("Запомнил, где машина", "The place of the car is saved"); Can.CAR -> tr("Веду к машине", "Leading to the car"); Can.CAMERAS -> tr("Открываю камеры", "Opening the cameras"); Can.WEATHER -> tr("Открываю погоду", "Opening the weather"); Can.HOME -> tr("Едем домой", "Going home"); Can.WORK -> tr("Едем на работу", "Going to work")
    }
}
