package com.mapstrix.navigation.ui.voice

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import com.mapstrix.api.directions.v5.models.VoiceInstructions
import java.util.Locale

/**
 * Speaks voice instructions with the device's text-to-speech engine, ducking music while it talks
 * (the role of Mapbox's `MapboxSpeechApi` + `MapboxVoiceInstructionsPlayer`, on-device only).
 */
class VoiceInstructionsPlayer(context: Context, language: String = "en-GB") {
    private val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val attributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()
    private var focusRequest: AudioFocusRequest? = null
    private var ready = false
    private var pending: String? = null
    private var spokenLanguage = language

    /** Silence announcements without stopping guidance. */
    var isMuted: Boolean = false
        set(value) {
            field = value
            if (value) tts.stop()
        }

    private val tts: TextToSpeech = TextToSpeech(context.applicationContext) { status ->
        ready = status == TextToSpeech.SUCCESS
        if (ready) {
            setLanguage(language)
            pending?.let { speak(it) }
            pending = null
        }
    }.apply {
        setAudioAttributes(attributes)
        setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {}
            override fun onDone(utteranceId: String?) = abandonFocus()
            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) = abandonFocus()
        })
    }

    fun setLanguage(language: String) {
        spokenLanguage = language
        if (ready) tts.language = Locale.forLanguageTag(language)
    }

    fun play(voiceInstructions: VoiceInstructions) {
        val text = voiceInstructions.announcement() ?: return
        if (isMuted) return
        if (!ready) { pending = text; return }
        speak(text)
    }

    /** Warns of a closed road after the prompt in progress: it must not cut off "turn left". English only; the screen warns in any case. */
    fun playRoadClosure() {
        if (isMuted || !ready || !spokenLanguage.startsWith("en")) return
        speak("Road reported closed ahead.", TextToSpeech.QUEUE_ADD)
    }

    private fun speak(text: String, queue: Int = TextToSpeech.QUEUE_FLUSH) {
        requestFocus()
        tts.speak(text, queue, null, "mapstrix-${System.nanoTime()}")
    }

    private fun requestFocus() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val r = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK).setAudioAttributes(attributes).build()
            focusRequest = r
            audio.requestAudioFocus(r)
        } else {
            @Suppress("DEPRECATION")
            audio.requestAudioFocus(null, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
        }
    }

    private fun abandonFocus() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) focusRequest?.let(audio::abandonAudioFocusRequest)
        else @Suppress("DEPRECATION") audio.abandonAudioFocus(null)
    }

    fun shutdown() {
        tts.stop()
        tts.shutdown()
        abandonFocus()
    }
}
