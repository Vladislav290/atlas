package io.github.atlas.core

import java.time.Instant

enum class Act { LEAVE, WALK, WAIT, RIDE }

/** What to do at this moment of a trip by train or bus. */
data class Stage(val act: Act, val title: String, val text: String, val until: Instant, val leg: Leg, val part: Float) {
    fun minutes(now: Instant) = ((until.epochSecond - now.epochSecond + 30) / 60).coerceAtLeast(0)
}

/** Walks along with a trip. Knows only the clock and the timetable, nothing about Android. */
object Follow {
    fun stage(t: Trip, now: Instant): Stage? {
        if (now >= t.end) return null
        val whole = (t.end.epochSecond - t.start.epochSecond).coerceAtLeast(1)
        val part = ((now.epochSecond - t.start.epochSecond).toFloat() / whole).coerceIn(0f, 1f)
        fun place(s: Stop) = s.name + if (s.track.isNotEmpty()) tr(", платформа ", ", platform ") + s.track else ""
        val i = t.legs.indexOfFirst { (it.to.time ?: Instant.MAX) > now }.let { if (it < 0) t.legs.lastIndex else it }; val l = t.legs[i]
        val ride = t.legs.drop(i).firstOrNull { !it.walk }
        return when {
            i == 0 && now < t.start && ride != null -> Stage(Act.LEAVE, tr("Выходи из дома", "Time to leave"), "${ride.line} · ${place(ride.from)}", t.start, ride, 0f)
            l.walk && ride != null -> Stage(Act.WALK, tr("Иди к остановке", "Walk to the stop"), "${ride.line} · ${place(ride.from)}", ride.from.time ?: t.end, ride, part)
            l.walk -> Stage(Act.WALK, tr("Осталось дойти", "Walk to the end"), tr("Прибытие ", "Arrival ") + "", t.end, l, part)
            now < (l.from.time ?: now) -> Stage(Act.WAIT, "${l.line} → ${l.towards}", place(l.from), l.from.time!!, l, part)
            else -> Stage(Act.RIDE, tr("Выйти: ", "Get off: ") + l.to.name, "${l.line} → ${l.towards}", l.to.time ?: t.end, l, part)
        }
    }

    /** What has to be said out loud now; every key only once. */
    fun calls(t: Trip, now: Instant): List<Pair<String, String>> {
        val s = stage(t, now) ?: return listOf("end" to tr("Поездка окончена", "The trip is over")); val m = s.minutes(now)
        return when {
            s.act == Act.LEAVE && m <= 5 -> listOf("leave" to tr("Пора выходить: ", "Time to leave: ") + s.text)
            s.act == Act.WAIT && m <= 2 -> listOf("board" + s.leg.trip to "${s.title}: " + tr("отправление через $m мин", "leaves in $m min"))
            s.act == Act.RIDE && m <= 3 -> listOf("off" + s.leg.trip to s.title + tr(", через $m мин", ", in $m min"))
            else -> emptyList()
        }
    }

    /** News since the last look: cancelled, late, another platform, a change that will be missed. */
    fun news(old: Trip, new: Trip): List<Pair<String, String>> {
        val out = ArrayList<Pair<String, String>>()
        for ((a, b) in old.legs.zip(new.legs)) if (!b.walk) {
            if (b.cancelled && !a.cancelled) out += "gone" + b.trip to tr("${b.line} отменён", "${b.line} is cancelled")
            if (!b.cancelled && b.from.late >= 3 && b.from.late - a.from.late >= 2) out += "late" + b.trip + b.from.late to tr("${b.line} опаздывает на ${b.from.late} мин", "${b.line} is ${b.from.late} min late")
            if (b.from.track.isNotEmpty() && a.from.track.isNotEmpty() && a.from.track != b.from.track) out += "track" + b.trip + b.from.track to tr("${b.line}: теперь платформа ${b.from.track}", "${b.line}: now platform ${b.from.track}")
        }
        val was = slack(old)
        for ((k, s) in slack(new)) if (s.second < -90 && s.second < (was[k]?.second ?: 0)) out += "miss$k" to tr("Пересадка на ${s.first} не успевается", "You will miss the change to ${s.first}")
        return out
    }

    /** Seconds to spare at every change, by the trip one changes to. */
    private fun slack(t: Trip): Map<String, Pair<String, Long>> = t.legs.withIndex().filter { !it.value.walk }.zipWithNext().mapNotNull { (x, y) ->
        val walk = t.legs.subList(x.index + 1, y.index).sumOf { it.minutes } * 60; val off = x.value.to.time?.epochSecond ?: return@mapNotNull null; val on = y.value.from.time?.epochSecond ?: return@mapNotNull null
        y.value.trip to (y.value.line to on - off - walk)
    }.toMap()
}