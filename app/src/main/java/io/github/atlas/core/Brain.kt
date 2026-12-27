package io.github.atlas.core

import org.json.JSONArray
import org.json.JSONObject

/** Companies whose model can answer on the way. All of them speak the same protocol; the key is the owner's own. */
enum class Maker(val title: String, val base: String, val keyPage: String, val free: Boolean) {
    GEMINI("Gemini", "https://generativelanguage.googleapis.com/v1beta/openai", "https://aistudio.google.com/apikey", true),
    GROQ("Groq", "https://api.groq.com/openai/v1", "https://console.groq.com/keys", true),
    OPENROUTER("OpenRouter", "https://openrouter.ai/api/v1", "https://openrouter.ai/settings/keys", true),
    MISTRAL("Mistral", "https://api.mistral.ai/v1", "https://console.mistral.ai/api-keys", true),
    XAI("Grok (xAI)", "https://api.x.ai/v1", "https://console.x.ai", false),
}

/** [done]: what the companion did in the app along with this answer. */
data class Line(val mine: Boolean, val text: String, val done: String = "")

class Brain(private val wire: Wire) {
    /** The list comes from the company itself, so it cannot go out of date here. */
    suspend fun models(m: Maker, key: String): List<String> {
        val a = JSONObject(wire.get("${m.base}/models", key)).getJSONArray("data")
        return (0 until a.length()).map { a.getJSONObject(it).getString("id").removePrefix("models/") }.filter { talks(m, it) }.sorted()
    }

    suspend fun answer(m: Maker, key: String, model: String, talk: List<Line>, facts: String): String {
        val ms = JSONArray().put(JSONObject().put("role", "system").put("content", RULES + Deeds.RULES + "\n\n" + facts))
        for (l in talk.takeLast(8)) ms.put(JSONObject().put("role", if (l.mine) "user" else "assistant").put("content", l.text))
        val r = JSONObject(wire.post("${m.base}/chat/completions", JSONObject().put("model", model).put("messages", ms).toString(), key))
        return r.getJSONArray("choices").getJSONObject(0).getJSONObject("message").optString("content").replace(Regex("(?s)<think>.*?</think>"), "").replace("**", "").trim().ifEmpty { throw Trouble(Why.BROKEN, "empty") }
    }

    companion object {
        private const val RULES = "You are the voice companion inside a navigation app. Answer in the language of the question, in one to three short spoken sentences, without lists or markup. " +
            "For anything about the route rely only on the facts below; if they do not contain the answer, say so and never invent roads, turns, prices or times."

        private val DEAF = Regex("embed|whisper|tts|image|imagen|veo|audio|live|guard|moderation|ocr|vision-only|aqa|robotics|computer-use|transcri|video|lyria|nano-banana", RegexOption.IGNORE_CASE)
        fun talks(m: Maker, id: String) = !DEAF.containsMatchIn(id) && (m != Maker.OPENROUTER || id.endsWith(":free"))

        /** A fast model with the highest version number. */
        fun pick(m: Maker, ids: List<String>): String? {
            fun ver(s: String) = Regex("""\d+(\.\d+)?""").find(s)?.value?.toDouble() ?: 0.0
            val like = when (m) { Maker.GEMINI -> "flash"; Maker.GROQ -> "versatile"; Maker.MISTRAL -> "small-latest"; Maker.XAI -> "grok"; Maker.OPENROUTER -> "" }
            val steady = ids.filter { "preview" !in it && "exp" !in it && "lite" !in it }.ifEmpty { ids }
            if (m == Maker.GEMINI && "gemini-flash-latest" in ids) return "gemini-flash-latest"
            return steady.filter { like in it }.ifEmpty { steady }.maxByOrNull(::ver)
        }

        /** Facts for the model: names and distances, never coordinates. */
        fun facts(n: Nav?, to: Spot?, steps: List<Step>, clock: String): String = if (n == null) "The user is not navigating now. Local time $clock." else buildString {
            append("Local time $clock. Destination: ${to?.name}. Left: ${Say.metres(n.left)}, ${Say.time(n.seconds)}.\nNext in ${Say.metres(n.toNext)}: ${n.next.text}\n")
            steps.dropWhile { it !== n.next }.drop(1).take(6).forEach { append("Then after ${Say.metres(it.metres)}: ${it.text}\n") }
        }

        /** The questions asked most are answered here at once, without a network or a key. */
        fun local(q: String, n: Nav?, to: Spot?): String? {
            val t = q.lowercase()
            if (n == null) return null
            return when {
                Regex("куда|что дальше|дальше|поворот|where|next|turn").containsMatchIn(t) && t.length < 40 -> Guide.ahead(n.toNext, n.next.text)
                Regex("сколько|когда|долго|осталось|how long|how far|eta|when").containsMatchIn(t) && t.length < 45 ->
                    tr("Осталось ${Say.metres(n.left)}, это ${Say.time(n.seconds)}", "${Say.metres(n.left)} left, ${Say.time(n.seconds)}") + (to?.let { tr(" до «${it.name}».", " to ${it.name}.") } ?: ".")
                else -> null
            }
        }

        /** "Поехали в Hallstatt" and the like. */
        fun wish(q: String): String? = Regex("""^\s*(?:поехали|едем|маршрут|веди(?: меня)?|навигация|отвези(?: меня)?|navigate|route|take me|drive)\s+(?:до|в|во|на|к|to)\s+(.{2,80}?)[.!?]*\s*$""", RegexOption.IGNORE_CASE).find(q)?.groupValues?.get(1)
    }
}