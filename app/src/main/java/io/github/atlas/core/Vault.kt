package io.github.atlas.core

import org.json.JSONArray
import org.json.JSONObject
import java.io.DataInputStream
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/** One key with the moment it was last changed; an empty [v] means it was removed. */
data class Held(val v: String, val t: Long)

/**
 * The same keys on all phones of the owner. They travel through the owner's own relay inside Tailscale as one sealed
 * block; the relay cannot read it, because the [secret] is only inside this app. The later change of each key wins.
 */
class Vault(secret: String, private val host: String, private val port: Int = 8810) {
    private val root = secret.toByteArray()
    private fun derive(what: String) = Mac.getInstance("HmacSHA256").run { init(SecretKeySpec(root, "HmacSHA256")); doFinal(what.toByteArray()) }
    private val key = SecretKeySpec(derive("atlas vault key"), "AES")
    private val box = derive("atlas vault place").joinToString("") { "%02x".format(it) }.let { "mk1/${it.take(32)}" to "mk1/${it.take(32)}/${it.substring(32, 48)}/${it.substring(48, 64)}" }

    fun seal(all: Map<String, Held>, now: Long): ByteArray {
        val iv = ByteArray(12).also { SecureRandom().nextBytes(it) }; val j = JSONObject(); for ((k, h) in all) j.put(k, JSONArray().put(h.v).put(h.t))
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(128, iv)); updateAAD(MARK) }
        return iv + c.doFinal(JSONObject().put("at", now).put("e", j).toString().toByteArray())
    }

    /** Null for anything this app did not seal. */
    fun open(b: ByteArray): Pair<Map<String, Held>, Long>? = runCatching {
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, b, 0, 12)); updateAAD(MARK) }
        val j = JSONObject(String(c.doFinal(b, 12, b.size - 12))); val e = j.getJSONObject("e")
        e.keys().asSequence().associateWith { k -> e.getJSONArray(k).let { Held(it.getString(0), it.getLong(1)) } } to j.getLong("at")
    }.getOrNull()

    /** Reads what the other phones left, leaves the sum of both there, and returns it. Blocks; for a background thread. */
    fun meet(mine: Map<String, Held>, now: Long): Map<String, Held> {
        var all = mine
        exchange { kept ->
            val there = kept?.let(::open); all = join(there?.first ?: emptyMap(), mine)
            // The relay forgets after a day: renewed before that even without a change
            if (all.isEmpty() || (there != null && all == there.first && now - there.second < RENEW)) null else seal(all, now).also { if (it.size > 8000) throw IOException("too big") }
        }
        return all
    }

    /** Empties the place on the relay. */
    fun clear() = exchange { ByteArray(0) }

    /** Plain MQTT 3.1.1, just the five packets that are needed. */
    private fun exchange(answer: (ByteArray?) -> ByteArray?) = Socket().use { s ->
        s.connect(InetSocketAddress(host, port), 6_000); s.soTimeout = 8_000
        val out = s.getOutputStream(); val inp = DataInputStream(s.getInputStream().buffered())
        fun text(t: String) = t.toByteArray().let { byteArrayOf((it.size shr 8).toByte(), it.size.toByte()) + it }
        fun send(head: Int, body: ByteArray) { var n = body.size; var p = byteArrayOf(head.toByte()); do { val b = n and 127; n = n shr 7; p += (if (n > 0) b or 128 else b).toByte() } while (n > 0); out.write(p + body); out.flush() }
        fun read(): Pair<Int, ByteArray> { val h = inp.readUnsignedByte(); var n = 0; var sh = 0; while (true) { val b = inp.readUnsignedByte(); n = n or ((b and 127) shl sh); if (b < 128) break; sh += 7; if (sh > 21) throw IOException("bad size") }; if (n > 20_000) throw IOException("bad size"); return h to ByteArray(n).also(inp::readFully) }
        fun until(kind: Int, other: (Int, ByteArray) -> Unit = { _, _ -> }): ByteArray { repeat(200) { val (h, b) = read(); if (h shr 4 == kind) return b; other(h, b) }; throw IOException("no answer") }

        send(0x10, text("MQTT") + byteArrayOf(4, 2, 0, 60) + text("atlas"))
        if (until(2).getOrNull(1) != 0.toByte()) throw IOException("refused")
        send(0x82, byteArrayOf(0, 1) + text("${box.first}/#") + byteArrayOf(1)); send(0xC0, ByteArray(0))
        // The answer to the ping comes after everything that was kept
        var kept: ByteArray? = null
        until(13) { h, b -> if (h shr 4 == 3) { val n = (b[0].toInt() and 255 shl 8) or (b[1].toInt() and 255); if (String(b, 2, n) == box.second) kept = b.copyOfRange(2 + n + if (h and 6 != 0) 2 else 0, b.size) } }
        answer(kept)?.let { send(0x33, text(box.second) + byteArrayOf(0, 2) + it); until(4) }
        send(0xE0, ByteArray(0))
    }

    companion object {
        private val MARK = "atlas-vault-1".toByteArray()
        const val RENEW = 6 * 3600_000L

        fun join(a: Map<String, Held>, b: Map<String, Held>): Map<String, Held> = (a.keys + b.keys).associateWith { k -> listOfNotNull(a[k], b[k]).maxWith(compareBy({ it.t }, { it.v })) }

        private fun values(p: Prefs): Map<String, String> = p.keys.mapKeys { "k:" + it.key.name } + p.models.mapKeys { "m:" + it.key.name } + p.tokens.mapKeys { "s:" + it.key.name }
        /** What this phone knows. Keys from before this feature count as the oldest. */
        fun mine(p: Prefs): Map<String, Held> { val v = values(p); return (v.keys + p.stamps.keys).associateWith { Held(v[it].orEmpty(), p.stamps[it] ?: 1L) } }

        /** Notes the moment of every key that differs between [a] and [b]. */
        fun stamp(a: Prefs, b: Prefs, now: Long): Prefs {
            val x = values(a); val y = values(b); if (x == y) return b
            return b.copy(stamps = b.stamps + (x.keys + y.keys).filter { x[it] != y[it] }.associateWith { maxOf(now, (a.stamps[it] ?: 0L) + 1) })
        }

        /** [p] with everything newer out of [all]. */
        fun take(p: Prefs, all: Map<String, Held>): Prefs {
            val j = join(mine(p), all)
            fun <T : Enum<T>> pick(mark: String, of: List<T>) = of.mapNotNull { e -> j[mark + e.name]?.v?.ifEmpty { null }?.let { e to it } }.toMap()
            val keys = pick("k:", Maker.entries); val tokens = pick("s:", Service.entries)
            val known = Maker.entries.flatMap { listOf("k:${it.name}", "m:${it.name}") } + Service.entries.map { "s:${it.name}" }
            return p.copy(
                keys = keys, models = pick("m:", Maker.entries), tokens = tokens, stamps = j.filterKeys { it in known }.mapValues { it.value.t },
                brain = if (p.brain in keys || keys.isEmpty()) p.brain else keys.keys.first(), jams = p.jams || (Service.TOMTOM in tokens && Service.TOMTOM !in p.tokens),
            )
        }
    }
}
