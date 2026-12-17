package com.yogacoach.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.ToneGenerator
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong

/**
 * On-device voice coach wrapping Android [TextToSpeech], transient ducking
 * [AudioFocusRequest] (API 26+), and a soft alignment chime.
 *
 * All native audio operations are safely guarded so headless/Robolectric test
 * environments and devices without TTS voices never throw.
 */
class VoiceCoachController(
    context: Context,
    private val onAudioInterruption: () -> Unit = {},
) {
    private val appContext: Context = context.applicationContext
    private val audioManager: AudioManager? = runCatching {
        appContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    }.getOrNull()

    private val utteranceCounter = AtomicLong(0L)
    private val lock = Any()

    @Volatile
    private var isReady: Boolean = false

    @Volatile
    private var isReleased: Boolean = false

    private var pendingText: String? = null
    private var pendingFlush: Boolean = true
    private var tts: TextToSpeech? = null
    private var toneGenerator: ToneGenerator? = null

    private val audioAttributes: AudioAttributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ASSISTANT)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()

    private val focusChangeListener = AudioManager.OnAudioFocusChangeListener { focusChange ->
        when (focusChange) {
            AudioManager.AUDIOFOCUS_LOSS,
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                stop()
                onAudioInterruption()
            }
        }
    }

    private val audioFocusRequest: AudioFocusRequest = AudioFocusRequest.Builder(
        AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK,
    )
        .setAudioAttributes(audioAttributes)
        .setAcceptsDelayedFocusGain(false)
        .setOnAudioFocusChangeListener(focusChangeListener)
        .build()

    init {
        tts = runCatching {
            TextToSpeech(appContext) { status ->
                onTtsInitialized(status)
            }
        }.getOrNull()
    }

    private fun onTtsInitialized(status: Int) {
        if (isReleased || status != TextToSpeech.SUCCESS) return
        val engine = tts ?: return

        runCatching {
            val langResult = engine.setLanguage(Locale.US)
            if (langResult == TextToSpeech.LANG_MISSING_DATA ||
                langResult == TextToSpeech.LANG_NOT_SUPPORTED
            ) {
                engine.setLanguage(Locale.getDefault())
            }
            engine.setSpeechRate(CALM_SPEECH_RATE)
            engine.setPitch(1.0f)
            engine.setAudioAttributes(audioAttributes)
            engine.setOnUtteranceProgressListener(
                object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) = Unit

                    override fun onDone(utteranceId: String?) {
                        abandonAudioFocus()
                    }

                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) {
                        abandonAudioFocus()
                    }

                    override fun onError(utteranceId: String?, errorCode: Int) {
                        abandonAudioFocus()
                    }
                },
            )
        }

        val queuedText: String?
        val queuedFlush: Boolean
        synchronized(lock) {
            if (isReleased) return
            isReady = true
            queuedText = pendingText
            queuedFlush = pendingFlush
            pendingText = null
        }

        if (!queuedText.isNullOrBlank()) {
            speakInternal(queuedText, queuedFlush)
        }
    }

    fun speak(text: String, flush: Boolean = true) {
        val trimmed = text.trim()
        if (trimmed.isEmpty() || isReleased) return

        synchronized(lock) {
            if (isReleased) return
            if (!isReady) {
                pendingText = trimmed
                pendingFlush = flush
                return
            }
        }

        speakInternal(trimmed, flush)
    }

    private fun speakInternal(text: String, flush: Boolean) {
        val engine = tts ?: return
        if (isReleased) return

        requestAudioFocus()
        val queueMode = if (flush) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
        val utteranceId = "yoga_coach_${utteranceCounter.incrementAndGet()}"
        runCatching {
            engine.speak(text, queueMode, null, utteranceId)
        }
    }

    fun playAlignedChime() {
        if (isReleased) return
        runCatching {
            val generator = synchronized(lock) {
                if (isReleased) return
                toneGenerator ?: ToneGenerator(AudioManager.STREAM_NOTIFICATION, CHIME_VOLUME).also {
                    toneGenerator = it
                }
            }
            generator.startTone(ToneGenerator.TONE_PROP_ACK, CHIME_DURATION_MS)
        }
    }

    fun stop() {
        synchronized(lock) {
            pendingText = null
        }
        runCatching { tts?.stop() }
        abandonAudioFocus()
    }

    fun release() {
        val engineToRelease: TextToSpeech?
        val toneToRelease: ToneGenerator?
        synchronized(lock) {
            if (isReleased) return
            isReleased = true
            isReady = false
            pendingText = null
            engineToRelease = tts
            tts = null
            toneToRelease = toneGenerator
            toneGenerator = null
        }

        runCatching { engineToRelease?.stop() }
        runCatching { engineToRelease?.shutdown() }
        runCatching { toneToRelease?.release() }
        abandonAudioFocus()
    }

    private fun requestAudioFocus() {
        runCatching {
            audioManager?.requestAudioFocus(audioFocusRequest)
        }
    }

    private fun abandonAudioFocus() {
        runCatching {
            audioManager?.abandonAudioFocusRequest(audioFocusRequest)
        }
    }

    companion object {
        private const val CALM_SPEECH_RATE = 0.95f
        private const val CHIME_VOLUME = 45
        private const val CHIME_DURATION_MS = 140
    }
}
