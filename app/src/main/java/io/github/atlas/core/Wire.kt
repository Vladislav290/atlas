package io.github.atlas.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Dns
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.net.InetAddress
import java.net.SocketTimeoutException
import java.net.URL
import java.net.URLEncoder
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLException

/** What went wrong. The first four of the line tell a dead network, a hidden address, a silent service and a broken seal apart. */
enum class Why { OFFLINE, HIDDEN, SLOW, UNSAFE, BUSY, KEY, NONE, BROKEN }
class Trouble(val why: Why, detail: String = "") : Exception("$why $detail")

fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")

/** The only door to the network; tests put their own one here. */
interface Wire {
    suspend fun get(url: String, key: String? = null): String
    suspend fun post(url: String, body: String, key: String? = null): String
    suspend fun bytes(url: String): ByteArray
    /** For services that want the key in a header of their own. */
    suspend fun signed(url: String, header: String, key: String): String = get(url, key)
    /** Where a short link leads, one step at a time. */
    suspend fun hop(url: String): String?
}

object Web : Wire {
    private const val NAME = "Atlas/0.2 (Android)"
    private val JSON = "application/json".toMediaType()

    /** One client for everything, the map included: open lines are used again, which saves the radio, and a filtered or silent DNS is gone around. */
    val client: OkHttpClient by lazy {
        OkHttpClient.Builder().dns(object : Dns { override fun lookup(hostname: String): List<InetAddress> = Names.find(hostname) })
            .connectTimeout(8, TimeUnit.SECONDS).readTimeout(20, TimeUnit.SECONDS).writeTimeout(20, TimeUnit.SECONDS).build()
    }
    /** With a key nothing is followed elsewhere, and a model may think for a while. */
    private val careful by lazy { client.newBuilder().followRedirects(false).followSslRedirects(false).readTimeout(40, TimeUnit.SECONDS).build() }

    override suspend fun get(url: String, key: String?) = String(raw(url, null, key))
    override suspend fun post(url: String, body: String, key: String?) = String(raw(url, body, key))
    override suspend fun signed(url: String, header: String, key: String) = String(raw(url, null, key, header))
    override suspend fun bytes(url: String) = raw(url, null, null)

    private suspend fun raw(url: String, body: String?, key: String?, header: String? = null): ByteArray = withContext(Dispatchers.IO) {
        val q = Request.Builder().url(url).header("User-Agent", NAME)
        if (key != null) { if (header != null) q.header(header, key) else q.header("Authorization", "Bearer $key") }
        if (body != null) q.post(body.toByteArray().toRequestBody(JSON))
        try {
            (if (key != null) careful else client).newCall(q.build()).execute().use { r ->
                if (r.isSuccessful) return@withContext r.body!!.bytes()
                val code = r.code; val said = runCatching { r.body?.string().orEmpty().take(300) }.getOrDefault("")
                throw Trouble(when { code == 429 || code == 503 -> Why.BUSY; key != null && (code == 401 || code == 403 || "API key" in said) -> Why.KEY; code == 400 || code == 404 -> Why.NONE; else -> Why.BROKEN }, "$code $said")
            }
        } catch (e: IOException) { throw Trouble(why(e), e.javaClass.simpleName) } catch (e: SecurityException) { throw Trouble(Why.OFFLINE, "not permitted") }
    }

    fun why(e: IOException): Why = when (e) { is UnknownHostException -> Why.HIDDEN; is SocketTimeoutException -> Why.SLOW; is SSLException -> Why.UNSAFE; else -> Why.OFFLINE }

    override suspend fun hop(url: String): String? = withContext(Dispatchers.IO) {
        val u = URL(url)
        if (u.protocol != "https" || !Links.shortHost(u.host)) return@withContext null
        try { careful.newCall(Request.Builder().url(url).header("User-Agent", NAME).build()).execute().use { it.header("Location") } }
        catch (e: IOException) { throw Trouble(why(e), e.javaClass.simpleName) }
    }
}