package com.example.ui.components

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Build
import com.example.data.ReceiptStampStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.tanh

/**
 * Synthesizes and plays low-latency, status-matched punch tunes synced to the
 * receipt status stamp impact animation.
 *
 * Uses cached 16-bit 44.1 kHz PCM buffers played through a pre-armed [AudioTrack]
 * in [AudioTrack.MODE_STATIC] so the audio fires immediately on impact with no
 * extra permissions, no bundled audio bloat, and no audio-focus interruption.
 */
object ReceiptStampSoundPlayer {

    const val SAMPLE_RATE: Int = 44_100
    const val PREF_NAME: String = "zelox_prefs"
    const val PREF_KEY_SOUND_ENABLED: String = "receipt_stamp_sound_enabled"
    private const val TWO_PI: Double = 2.0 * PI
    private const val TARGET_PEAK_RATIO: Double = 0.88
    private const val RELEASE_PADDING_MS: Long = 160L
    private const val FADE_OUT_MS: Double = 6.0

    fun isSoundEnabled(context: Context): Boolean {
        return runCatching {
            context.applicationContext
                .getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
                .getBoolean(PREF_KEY_SOUND_ENABLED, true)
        }.getOrDefault(true)
    }

    fun setSoundEnabled(context: Context, enabled: Boolean) {
        runCatching {
            context.applicationContext
                .getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
                .edit()
                .putBoolean(PREF_KEY_SOUND_ENABLED, enabled)
                .apply()
        }
    }

    enum class StampSoundProfile(val durationMs: Int) {
        /** Upbeat punch + bright F-major sparkle chime (Approved / Successful). */
        POSITIVE(durationMs = 540),

        /** Crisp rubber-stamp tap + warm neutral two-note knock (Pending / Processing). */
        PENDING(durationMs = 380),

        /** Firm low stamp thud + descending two-note tone (Rejected / Failed). */
        NEGATIVE(durationMs = 400);

        companion object {
            fun fromStatus(status: ReceiptStampStatus): StampSoundProfile = when (status) {
                ReceiptStampStatus.APPROVED,
                ReceiptStampStatus.SUCCESSFUL -> POSITIVE
                ReceiptStampStatus.PENDING,
                ReceiptStampStatus.PROCESSING,
                ReceiptStampStatus.EXPIRED -> PENDING
                ReceiptStampStatus.REJECTED,
                ReceiptStampStatus.FAILED,
                ReceiptStampStatus.CANCELLED -> NEGATIVE
            }
        }
    }

    private data class PluckNote(
        val startSec: Double,
        val freqHz: Double,
        val amplitude: Double,
        val decayRate: Double,
        val harmonic2: Double = 0.26,
        val harmonic3: Double = 0.09,
        val harmonic2Decay: Double = 22.0,
        val harmonic3Decay: Double = 40.0
    )

    private val pcmCache = ConcurrentHashMap<StampSoundProfile, ShortArray>()
    private val audioScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    class PreparedClip internal constructor(
        private val track: AudioTrack,
        val durationMs: Int
    ) {
        private val lock = Any()
        private val hasPlayed = AtomicBoolean(false)
        private val isReleased = AtomicBoolean(false)

        /** Triggers playback at most once if this clip has not already been released. */
        fun playOnce(): Boolean {
            if (!hasPlayed.compareAndSet(false, true)) return false
            val started = synchronized(lock) {
                if (isReleased.get()) return false
                runCatching {
                    track.play()
                    true
                }.getOrDefault(false)
            }
            if (started) {
                audioScope.launch {
                    delay(durationMs.toLong() + RELEASE_PADDING_MS)
                    stopAndRelease()
                }
            } else {
                stopAndRelease()
            }
            return started
        }

        /** Safely stops and releases the underlying [AudioTrack]; safe to call repeatedly. */
        fun stopAndRelease() {
            if (!isReleased.compareAndSet(false, true)) return
            synchronized(lock) {
                runCatching {
                    if (track.playState == AudioTrack.PLAYSTATE_PLAYING) {
                        track.stop()
                    }
                }
                runCatching { track.release() }
            }
        }
    }

    /**
     * Pre-builds and buffers a static [AudioTrack] on a background thread so playback can
     * trigger with minimal latency the instant the stamp hits the receipt.
     */
    fun prepareAsync(
        context: Context,
        status: ReceiptStampStatus,
        onReady: (PreparedClip) -> Unit
    ): Job {
        val appContext = context.applicationContext
        if (!isSoundEnabled(appContext)) {
            return audioScope.launch { }
        }
        val profile = StampSoundProfile.fromStatus(status)
        return audioScope.launch {
            val clip = prepareSync(appContext, profile) ?: return@launch
            onReady(clip)
        }
    }

    private fun prepareSync(context: Context, profile: StampSoundProfile): PreparedClip? {
        return runCatching {
            if (!isSoundEnabled(context)) {
                return null
            }
            val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            if (audioManager?.ringerMode == AudioManager.RINGER_MODE_SILENT) {
                return null
            }

            val samples = getOrSynthesizePcm(profile)
            val bufferBytes = samples.size * Short.SIZE_BYTES
            val attributes = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
            val format = AudioFormat.Builder()
                .setSampleRate(SAMPLE_RATE)
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                .build()

            val builder = AudioTrack.Builder()
                .setAudioAttributes(attributes)
                .setAudioFormat(format)
                .setBufferSizeInBytes(bufferBytes)
                .setTransferMode(AudioTrack.MODE_STATIC)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                builder.setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
            }

            val track = builder.build()
            if (track.state != AudioTrack.STATE_INITIALIZED) {
                runCatching { track.release() }
                return null
            }

            val written = track.write(samples, 0, samples.size)
            if (written <= 0) {
                runCatching { track.release() }
                return null
            }

            PreparedClip(track = track, durationMs = profile.durationMs)
        }.getOrNull()
    }

    fun getOrSynthesizePcm(profile: StampSoundProfile): ShortArray {
        return pcmCache.getOrPut(profile) { synthesizePcm(profile) }
    }

    /**
     * Generates a deterministic, normalized 16-bit mono PCM buffer combining a physical
     * rubber-stamp impact (sub-bass thump + wooden handle knock + crisp paper smack) with
     * a short status-matched melodic cue.
     */
    fun synthesizePcm(profile: StampSoundProfile): ShortArray {
        val sampleCount = ((SAMPLE_RATE.toLong() * profile.durationMs) / 1_000L).toInt()
        val mix = DoubleArray(sampleCount)

        when (profile) {
            StampSoundProfile.POSITIVE -> {
                addStampImpact(
                    mix = mix,
                    subStartHz = 178.0,
                    subEndHz = 52.0,
                    subAmp = 0.80,
                    subDecay = 24.0,
                    knockStartHz = 365.0,
                    knockEndHz = 132.0,
                    knockAmp = 0.56,
                    knockDecay = 58.0,
                    smackAmp = 0.44,
                    smackDecay = 135.0
                )
                addPluckNote(mix, PluckNote(startSec = 0.000, freqHz = 698.46, amplitude = 0.38, decayRate = 12.5)) // F5
                addPluckNote(mix, PluckNote(startSec = 0.072, freqHz = 880.00, amplitude = 0.36, decayRate = 13.5)) // A5
                addPluckNote(mix, PluckNote(startSec = 0.140, freqHz = 1046.50, amplitude = 0.42, decayRate = 7.0)) // C6
                addPluckNote(
                    mix,
                    PluckNote(
                        startSec = 0.146,
                        freqHz = 1396.91, // F6 shimmer
                        amplitude = 0.22,
                        decayRate = 8.4,
                        harmonic2 = 0.14,
                        harmonic3 = 0.04
                    )
                )
            }

            StampSoundProfile.PENDING -> {
                addStampImpact(
                    mix = mix,
                    subStartHz = 165.0,
                    subEndHz = 56.0,
                    subAmp = 0.64,
                    subDecay = 28.0,
                    knockStartHz = 340.0,
                    knockEndHz = 138.0,
                    knockAmp = 0.50,
                    knockDecay = 62.0,
                    smackAmp = 0.38,
                    smackDecay = 145.0
                )
                addPluckNote(mix, PluckNote(startSec = 0.000, freqHz = 698.46, amplitude = 0.30, decayRate = 15.0)) // F5
                addPluckNote(mix, PluckNote(startSec = 0.095, freqHz = 783.99, amplitude = 0.28, decayRate = 11.2)) // G5
            }

            StampSoundProfile.NEGATIVE -> {
                addStampImpact(
                    mix = mix,
                    subStartHz = 140.0,
                    subEndHz = 42.0,
                    subAmp = 0.78,
                    subDecay = 21.0,
                    knockStartHz = 280.0,
                    knockEndHz = 104.0,
                    knockAmp = 0.48,
                    knockDecay = 50.0,
                    smackAmp = 0.34,
                    smackDecay = 120.0
                )
                addPluckNote(
                    mix,
                    PluckNote(
                        startSec = 0.000,
                        freqHz = 311.13, // Eb4
                        amplitude = 0.34,
                        decayRate = 14.0,
                        harmonic2 = 0.18,
                        harmonic3 = 0.08
                    )
                )
                addPluckNote(
                    mix,
                    PluckNote(
                        startSec = 0.105,
                        freqHz = 261.63, // C4
                        amplitude = 0.35,
                        decayRate = 10.2,
                        harmonic2 = 0.16,
                        harmonic3 = 0.06
                    )
                )
            }
        }

        // Warm soft-clip, smooth end fade-out, and peak normalization for clean phone-speaker punch.
        val fadeOutSamples = ((SAMPLE_RATE * FADE_OUT_MS) / 1_000.0).roundToInt().coerceAtMost(sampleCount)
        var peak = 0.0
        for (i in 0 until sampleCount) {
            var shaped = tanh(mix[i] * 1.15)
            val remaining = sampleCount - 1 - i
            if (fadeOutSamples > 0 && remaining < fadeOutSamples) {
                shaped *= remaining.toDouble() / fadeOutSamples.toDouble()
            }
            mix[i] = shaped
            val magnitude = abs(shaped)
            if (magnitude > peak) peak = magnitude
        }

        val scale = if (peak > 1e-6) (Short.MAX_VALUE * TARGET_PEAK_RATIO) / peak else 0.0
        return ShortArray(sampleCount) { i ->
            (mix[i] * scale).roundToInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
        }
    }

    private fun addStampImpact(
        mix: DoubleArray,
        subStartHz: Double,
        subEndHz: Double,
        subAmp: Double,
        subDecay: Double,
        knockStartHz: Double,
        knockEndHz: Double,
        knockAmp: Double,
        knockDecay: Double,
        smackAmp: Double,
        smackDecay: Double
    ) {
        val impactSamples = minOf(mix.size, (SAMPLE_RATE * 0.18).toInt())
        val attackSamples = (SAMPLE_RATE * 0.0012).coerceAtLeast(1.0)
        var subPhase = 0.0
        var knockPhase = 0.0
        var prngState = 0x5A3C9E17
        var prevNoise = 0.0

        for (i in 0 until impactSamples) {
            val t = i.toDouble() / SAMPLE_RATE.toDouble()
            val attack = if (i < attackSamples) i / attackSamples else 1.0

            val subFreq = subEndHz + (subStartHz - subEndHz) * exp(-t * 48.0)
            subPhase += TWO_PI * subFreq / SAMPLE_RATE
            val sub = sin(subPhase) * exp(-t * subDecay) * subAmp

            val knockFreq = knockEndHz + (knockStartHz - knockEndHz) * exp(-t * 78.0)
            knockPhase += TWO_PI * knockFreq / SAMPLE_RATE
            val knock = sin(knockPhase) * exp(-t * knockDecay) * knockAmp

            // Deterministic XORShift32 noise shaped with a simple 1-pole high-pass for papery snap.
            prngState = prngState xor (prngState shl 13)
            prngState = prngState xor (prngState ushr 17)
            prngState = prngState xor (prngState shl 5)
            val white = (prngState.toDouble() / Int.MAX_VALUE.toDouble()).coerceIn(-1.0, 1.0)
            val highPassed = white - prevNoise * 0.72
            prevNoise = white
            val smack = highPassed * exp(-t * smackDecay) * smackAmp

            mix[i] += (sub + knock + smack) * attack
        }
    }

    private fun addPluckNote(mix: DoubleArray, note: PluckNote) {
        val startIdx = (note.startSec * SAMPLE_RATE).roundToInt().coerceAtLeast(0)
        if (startIdx >= mix.size) return
        val attackSamples = (SAMPLE_RATE * 0.0025).coerceAtLeast(1.0)
        val omega = TWO_PI * note.freqHz

        for (i in startIdx until mix.size) {
            val offset = i - startIdx
            val nt = offset.toDouble() / SAMPLE_RATE.toDouble()
            val env = exp(-nt * note.decayRate)
            if (env < 1e-4) break
            val attack = if (offset < attackSamples) offset / attackSamples else 1.0
            val phase = omega * nt
            val tone = sin(phase) +
                note.harmonic2 * sin(2.0 * phase) * exp(-nt * note.harmonic2Decay) +
                note.harmonic3 * sin(3.0 * phase) * exp(-nt * note.harmonic3Decay)
            mix[i] += tone * env * attack * note.amplitude
        }
    }
}
