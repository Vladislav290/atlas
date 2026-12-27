package io.github.atlas.core

/** Keys found in a pasted text, told apart by their shape and, where two companies share one, by the words next to them. */
data class Keys(val makers: Map<Maker, String>, val services: Map<Service, String>) {
    val none get() = makers.isEmpty() && services.isEmpty()

    companion object {
        private fun first(t: String, rx: String) = Regex("(?<![\\w.-])$rx(?![\\w-])").find(t)?.value
        private const val GOOGLE = "AIza[\\w-]{30,}"

        private const val NAMES = "maptiler|маптайлер|маптилер|windy|винди|tomtom|томтом|charge|чардж|чарж|заряд|ocm|tanker|танкер|заправ|топлив|gemini|джемини|гемини|google|гугл|maps|карт|groq|грок|mapbox|мап|openrouter|mistral|apple|эпл|mapillary"

        /** The name that belongs to a key. People write all names before their keys or all of them after; the start of the text tells which. */
        private fun near(t: String, r: IntRange, words: String): String? {
            val first = Regex("[\\w.|-]{20,}").find(t)?.range?.first ?: 0; val ahead = Regex(NAMES, RegexOption.IGNORE_CASE).containsMatchIn(t.substring(0, first)); val rx = Regex(words, RegexOption.IGNORE_CASE)
            val before = rx.findAll(t.substring((r.first - 40).coerceAtLeast(0), r.first)).lastOrNull()?.value; val after = rx.find(t.substring(r.last + 1, (r.last + 41).coerceAtMost(t.length)))?.value
            return (if (ahead) before ?: after else after ?: before)?.lowercase()
        }
        fun find(t: String): Keys {
            val makers = HashMap<Maker, String>(); val services = HashMap<Service, String>()
            fun put(m: Maker, k: String?) { if (k != null) makers.putIfAbsent(m, k) }
            fun put(s: Service, k: String?) { if (k != null) services.putIfAbsent(s, k) }
            put(Maker.GROQ, first(t, "gsk_\\w{20,}")); put(Maker.OPENROUTER, first(t, "sk-or-[\\w-]{20,}")); put(Maker.XAI, first(t, "xai-[\\w-]{20,}")); put(Maker.GEMINI, first(t, "AQ\\.[\\w-]{20,}"))
            put(Service.MAPBOX, first(t, "pk\\.eyJ[\\w-]+\\.[\\w-]+")); put(Service.APPLE, first(t, "eyJ[\\w-]+\\.[\\w-]+\\.[\\w-]+"))
            put(Service.MAPILLARY, first(t, "MLY\\|\\d+\\|[0-9a-fA-F]{16,}"))
            // Three services hand out keys of the same shape: the nearest name decides, without one it is TomTom
            for (m in Regex("(?<![\\w-])[0-9a-fA-F]{8}(?:-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}(?![\\w-])").findAll(t)) when (near(t, m.range, "tomtom|томтом|charge|чардж|чарж|заряд|ocm|tanker|танкер|заправ|топлив")) {
                null, "tomtom", "томтом" -> put(Service.TOMTOM, m.value); "tanker", "танкер", "заправ", "топлив" -> put(Service.TANKER, m.value); else -> put(Service.CHARGE, m.value)
            }
            // Gemini and Google Maps keys can look the same: the nearest name decides, without one it is a map key
            for (m in Regex("(?<![\\w-])$GOOGLE").findAll(t)) when (near(t, m.range, "gemini|джемини|гемини|google|гугл|maps|карт")) { "gemini", "джемини", "гемини" -> put(Maker.GEMINI, m.value); else -> put(Service.GOOGLE, m.value) }
            // Plain letters and digits say nothing by themselves: only a name next to them makes them a key
            for (m in Regex("(?<![\\w.|-])(?=[A-Za-z]*\\d)[A-Za-z0-9]{20,40}(?![\\w.|-])").findAll(t)) when (near(t, m.range, NAMES)) { "windy", "винди" -> put(Service.WINDY, m.value); "maptiler", "маптайлер", "маптилер" -> put(Service.MAPTILER, m.value); "tomtom", "томтом" -> put(Service.TOMTOM, m.value) }
            return Keys(makers, services)
        }
    }
}