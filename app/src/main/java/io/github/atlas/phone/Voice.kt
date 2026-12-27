package io.github.atlas.phone

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import io.github.atlas.core.Prefs
import io.github.atlas.core.russian
import kotlinx.coroutines.flow.MutableStateFlow
import java.util.Locale

data class Speaker(val id: String, val title: String, val online: Boolean)

/** The spoken directions, through the speech engine the phone has. Music gets quieter meanwhile. */
class Voice(c: Context, private val prefs: () -> Prefs) {
    private val audio = c.getSystemService(AudioManager::class.java)
    private val how = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK).setAudioAttributes(how).build()
    private val tongue = if (russian) Locale("ru", "RU") else Locale.US
    /** Empty until the engine is ready, or when it has no voice for this language. */
    val speakers = MutableStateFlow<List<Speaker>>(emptyList())
    private var ready = false
    private var waiting: String? = null
    private var count = 0

    private val tts: TextToSpeech = TextToSpeech(c) { ok -> if (ok == TextToSpeech.SUCCESS) begin() }

    private fun begin() {
        tts.setAudioAttributes(how)
        tts.language = tongue
        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(id: String?) = Unit
            override fun onDone(id: String?) = over(id)
            @Deprecated("Deprecated in Java") override fun onError(id: String?) = over(id)
            override fun onStop(id: String?, interrupted: Boolean) = over(id)
        })
        speakers.value = runCatching { tts.voices.orEmpty() }.getOrDefault(emptySet())
            .filter { it.locale.language == tongue.language && "notInstalled" !in it.features.orEmpty() }.sortedWith(compareBy({ it.isNetworkConnectionRequired }, { -it.quality }, { it.name }))
            .mapIndexed { i, v -> Speaker(v.name, (if (russian) "Голос " else "Voice ") + (i + 1), v.isNetworkConnectionRequired) }
        ready = true
        waiting?.let { say(it) }; waiting = null
    }

    private fun over(id: String?) { if (id == "u$count") audio.abandonAudioFocusRequest(focus) }

    fun say(text: String, force: Boolean = false) {
        if (!prefs().speak && !force) return
        if (!ready) { waiting = text; return }
        val p = prefs()
        tts.voices?.firstOrNull { it.name == p.voice }?.let { tts.voice = it } ?: run { tts.language = tongue }
        tts.setSpeechRate(p.rate)
        audio.requestAudioFocus(focus)
        tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "u${++count}")
    }

    fun hush() { waiting = null; if (ready) tts.stop(); audio.abandonAudioFocusRequest(focus) }
}