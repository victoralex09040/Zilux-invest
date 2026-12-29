package com.example.ui.face

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.speech.tts.TextToSpeech
import java.util.Locale

/**
 * Pure-Kotlin speech script definitions and repeat interval helper (unit-testable).
 */
object FaceVoiceScript {
    const val REPEAT_INTERVAL_MS = 4_000L
    const val TARGET_VOLUME_FRACTION = 0.85f

    fun spokenPromptFor(command: LivenessCommand): String = when (command) {
        LivenessCommand.LOOK_LEFT -> "Turn left"
        LivenessCommand.LOOK_RIGHT -> "Turn right"
        LivenessCommand.LOOK_UP -> "Look up"
        LivenessCommand.LOOK_DOWN -> "Look down"
        LivenessCommand.BLINK -> "Blink your eyes"
        LivenessCommand.OPEN_MOUTH -> "Open your mouth"
    }

    const val CAPTURING_PROMPT = "Great! Look straight ahead and hold still."
    const val ENROLL_CHECKING_PROMPT = "Checking your face profile. Please wait."
    const val VERIFY_SUCCESS_PROMPT = "Verification complete."
    const val FAILED_PROMPT = "Verification failed. Please try again."
}

/**
 * Manages on-device Text-to-Speech for loud, automatic voice prompts during face verification.
 *
 * - Uses guidance audio attributes + max utterance volume (1.0f).
 * - Requests transient audio focus so background audio ducks while speaking.
 * - Temporarily boosts media volume to at least ~85% while the scanner is active
 *   (unless muted by the user via the in-screen toggle) and ALWAYS restores the user's
 *   exact original volume on release().
 */
class FaceVoiceGuide(context: Context) {
    private val appContext = context.applicationContext
    private val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    private var originalMusicVolume: Int? = null
    private var isVolumeBoosted = false
    private var focusRequest: AudioFocusRequest? = null
    private var isReady = false
    private var pendingUtterance: String? = null
    private var utteranceCounter = 0

    private val speechAttributes: AudioAttributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()

    private var tts: TextToSpeech? = null

    init {
        tts = TextToSpeech(appContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                val engine = tts ?: return@TextToSpeech
                runCatching {
                    val langRes = engine.setLanguage(Locale.US)
                    if (langRes == TextToSpeech.LANG_MISSING_DATA || langRes == TextToSpeech.LANG_NOT_SUPPORTED) {
                        engine.language = Locale.getDefault()
                    }
                    engine.setAudioAttributes(speechAttributes)
                    engine.setSpeechRate(0.95f)
                    engine.setPitch(1.0f)
                }
                isReady = true
                pendingUtterance?.let { queued ->
                    pendingUtterance = null
                    speakInternal(queued)
                }
            }
        }
    }

    fun applyBoostedVolume(enabled: Boolean) {
        val am = audioManager ?: return
        if (!enabled) {
            restoreVolume()
            return
        }
        runCatching {
            val maxVol = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
            val currentVol = am.getStreamVolume(AudioManager.STREAM_MUSIC)
            val targetVol = (maxVol * FaceVoiceScript.TARGET_VOLUME_FRACTION).toInt().coerceIn(1, maxVol)
            if (originalMusicVolume == null) {
                originalMusicVolume = currentVol
            }
            if (currentVol < targetVol) {
                am.setStreamVolume(AudioManager.STREAM_MUSIC, targetVol, 0)
                isVolumeBoosted = true
            }
            requestTransientFocus(am)
        }
    }

    private fun restoreVolume() {
        val am = audioManager ?: return
        val saved = originalMusicVolume
        if (isVolumeBoosted && saved != null) {
            runCatching {
                am.setStreamVolume(AudioManager.STREAM_MUSIC, saved, 0)
            }
        }
        isVolumeBoosted = false
        abandonFocus(am)
    }

    @Suppress("DEPRECATION")
    private fun requestTransientFocus(am: AudioManager) {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val req = focusRequest ?: AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                    .setAudioAttributes(speechAttributes)
                    .build()
                    .also { focusRequest = it }
                am.requestAudioFocus(req)
            } else {
                am.requestAudioFocus(null, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun abandonFocus(am: AudioManager) {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                focusRequest?.let { am.abandonAudioFocusRequest(it) }
            } else {
                am.abandonAudioFocus(null)
            }
        }
    }

    fun speak(text: String) {
        if (text.isBlank()) return
        if (!isReady) {
            pendingUtterance = text
            return
        }
        speakInternal(text)
    }

    private fun speakInternal(text: String) {
        val engine = tts ?: return
        runCatching {
            val params = Bundle().apply {
                putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, 1.0f)
            }
            utteranceCounter += 1
            engine.speak(text, TextToSpeech.QUEUE_FLUSH, params, "zelox_face_cmd_$utteranceCounter")
        }
    }

    fun stop() {
        pendingUtterance = null
        runCatching { tts?.stop() }
    }

    fun release() {
        pendingUtterance = null
        runCatching { tts?.stop() }
        runCatching { tts?.shutdown() }
        tts = null
        restoreVolume()
    }
}
