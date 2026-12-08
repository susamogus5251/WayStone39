package com.example.util

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import androidx.compose.runtime.staticCompositionLocalOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

enum class WayStoneSfx(
    val volume: Float
) {
    PEBBLE_TAP(0.34f),
    MENU_OPEN(0.35f),
    MENU_CLOSE(0.30f),
    NAV_SELECT(0.34f),
    SWITCH_FLIP(0.32f),
    ROUTE_SPARK(0.36f),
    SCAN_SHUTTER(0.34f),
    DELIVERY_DING(0.40f),
    DESTINATION_REACHED(0.45f),
    SOFT_POP(0.34f)
}

val LocalWayStoneSound = staticCompositionLocalOf<WayStoneSoundController?> { null }

fun WayStoneSoundController?.playSfx(sfx: WayStoneSfx) {
    this?.play(sfx)
}

/**
 * Plays synthesized short PCM UI sound effects directly through [AudioTrack] in memory
 * so no temporary WAV files or MediaCodec/Codec2 decoder queries are triggered.
 */
class WayStoneSoundController(context: Context) {

    @Volatile
    var enabled: Boolean = true

    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val pcmCache = ConcurrentHashMap<WayStoneSfx, PcmClip>()
    private val activeTracks = ConcurrentHashMap.newKeySet<AudioTrack>()
    private val activeStreams = AtomicInteger(0)
    private val released = AtomicBoolean(false)

    private val minBufferBytes: Int = try {
        AudioTrack.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).takeIf { it > 0 } ?: 0
    } catch (_: Throwable) {
        0
    }

    private data class PcmClip(
        val samples: ShortArray,
        val durationMs: Long
    )

    init {
        scope.launch {
            prepareSounds()
        }
    }

    private fun prepareSounds() {
        try {
            // Remove legacy WAV cache folder if present from earlier app versions
            val legacyDir = File(appContext.cacheDir, "ws_sfx_v2")
            if (legacyDir.exists()) {
                legacyDir.deleteRecursively()
            }
            val minSamples = ((minBufferBytes + 1) / 2).coerceAtLeast(1)
            WayStoneSfx.entries.forEach { sfx ->
                val raw = synthesizeSamples(sfx)
                val durationMs = ((raw.size * 1000L) / SAMPLE_RATE).coerceAtLeast(30L)
                val padded = if (raw.size >= minSamples) {
                    raw
                } else {
                    raw.copyOf(minSamples)
                }
                pcmCache[sfx] = PcmClip(samples = padded, durationMs = durationMs)
            }
        } catch (_: Throwable) {
            // Safe fallback if audio synthesis is unavailable
        }
    }

    fun play(sfx: WayStoneSfx) {
        if (!enabled || released.get() || minBufferBytes <= 0) return
        val clip = pcmCache[sfx] ?: return
        if (activeStreams.get() >= MAX_CONCURRENT_STREAMS) return

        activeStreams.incrementAndGet()
        scope.launch {
            var track: AudioTrack? = null
            try {
                if (released.get() || !enabled) return@launch
                val bufferBytes = clip.samples.size * 2
                val attrs = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
                val format = AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(SAMPLE_RATE)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()

                val created = AudioTrack.Builder()
                    .setAudioAttributes(attrs)
                    .setAudioFormat(format)
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .setBufferSizeInBytes(bufferBytes)
                    .build()

                if (created.state != AudioTrack.STATE_INITIALIZED) {
                    created.release()
                    return@launch
                }

                track = created
                activeTracks.add(created)
                created.setVolume(sfx.volume.coerceIn(0f, 1f))
                val written = created.write(clip.samples, 0, clip.samples.size)
                if (written > 0 && !released.get()) {
                    created.play()
                    delay(clip.durationMs + 60L)
                }
            } catch (_: Throwable) {
                // Safe fallback if audio subsystem is unavailable
            } finally {
                track?.let { t ->
                    activeTracks.remove(t)
                    try {
                        if (t.playState == AudioTrack.PLAYSTATE_PLAYING) {
                            t.stop()
                        }
                    } catch (_: Throwable) {
                    }
                    try {
                        t.release()
                    } catch (_: Throwable) {
                    }
                }
                activeStreams.decrementAndGet()
            }
        }
    }

    fun release() {
        if (!released.compareAndSet(false, true)) return
        scope.cancel()
        activeTracks.toList().forEach { track ->
            activeTracks.remove(track)
            try {
                if (track.playState == AudioTrack.PLAYSTATE_PLAYING) {
                    track.stop()
                }
            } catch (_: Throwable) {
            }
            try {
                track.release()
            } catch (_: Throwable) {
            }
        }
        pcmCache.clear()
    }

    companion object {
        private const val SAMPLE_RATE = 22050
        private const val MAX_CONCURRENT_STREAMS = 4

        private fun synthesizeSamples(sfx: WayStoneSfx): ShortArray {
            return when (sfx) {
                // Short warm marimba pebble tap (34 ms)
                WayStoneSfx.PEBBLE_TAP -> generateToneSequence(
                    notes = listOf(
                        NoteSpec(startMs = 0f, durationMs = 34f, startHz = 760f, endHz = 910f, decay = 85f, harmonicAmp = 0.16f)
                    ),
                    totalMs = 36f
                )
                // Soft airy upward whoosh-chime for opening a drawer/menu (72 ms)
                WayStoneSfx.MENU_OPEN -> generateToneSequence(
                    notes = listOf(
                        NoteSpec(startMs = 0f, durationMs = 40f, startHz = 440f, endHz = 620f, decay = 55f, harmonicAmp = 0.12f),
                        NoteSpec(startMs = 24f, durationMs = 46f, startHz = 660f, endHz = 880f, decay = 50f, harmonicAmp = 0.16f)
                    ),
                    totalMs = 74f
                )
                // Gentle downward wooden pluck for closing a menu or sheet (50 ms)
                WayStoneSfx.MENU_CLOSE -> generateToneSequence(
                    notes = listOf(
                        NoteSpec(startMs = 0f, durationMs = 48f, startHz = 680f, endHz = 410f, decay = 70f, harmonicAmp = 0.10f)
                    ),
                    totalMs = 52f
                )
                // Crisp crystal stone tile tap when picking an item inside a menu (44 ms)
                WayStoneSfx.NAV_SELECT -> generateToneSequence(
                    notes = listOf(
                        NoteSpec(startMs = 0f, durationMs = 42f, startHz = 988f, endHz = 1175f, decay = 72f, harmonicAmp = 0.20f)
                    ),
                    totalMs = 45f
                )
                // Snappy double-tone toggle click for switches (38 ms)
                WayStoneSfx.SWITCH_FLIP -> generateToneSequence(
                    notes = listOf(
                        NoteSpec(startMs = 0f, durationMs = 16f, startHz = 560f, endHz = 640f, decay = 115f, harmonicAmp = 0.10f),
                        NoteSpec(startMs = 14f, durationMs = 22f, startHz = 780f, endHz = 860f, decay = 95f, harmonicAmp = 0.14f)
                    ),
                    totalMs = 38f
                )
                // Two quick ascending emerald chimes (85 ms)
                WayStoneSfx.ROUTE_SPARK -> generateToneSequence(
                    notes = listOf(
                        NoteSpec(startMs = 0f, durationMs = 38f, startHz = 784f, endHz = 784f, decay = 55f, harmonicAmp = 0.18f),
                        NoteSpec(startMs = 30f, durationMs = 55f, startHz = 1175f, endHz = 1175f, decay = 48f, harmonicAmp = 0.15f)
                    ),
                    totalMs = 88f
                )
                // Crisp lightweight optical scanner blip (42 ms)
                WayStoneSfx.SCAN_SHUTTER -> generateToneSequence(
                    notes = listOf(
                        NoteSpec(startMs = 0f, durationMs = 15f, startHz = 1180f, endHz = 1040f, decay = 130f, harmonicAmp = 0.10f),
                        NoteSpec(startMs = 18f, durationMs = 24f, startHz = 1568f, endHz = 1620f, decay = 95f, harmonicAmp = 0.12f)
                    ),
                    totalMs = 44f
                )
                // Friendly warm two-note completion chime (105 ms)
                WayStoneSfx.DELIVERY_DING -> generateToneSequence(
                    notes = listOf(
                        NoteSpec(startMs = 0f, durationMs = 42f, startHz = 659.25f, endHz = 659.25f, decay = 46f, harmonicAmp = 0.18f),
                        NoteSpec(startMs = 36f, durationMs = 68f, startHz = 987.77f, endHz = 1046.5f, decay = 38f, harmonicAmp = 0.20f)
                    ),
                    totalMs = 108f
                )
                // Warm three-note crystalline arrival chime when destination is reached (185 ms)
                WayStoneSfx.DESTINATION_REACHED -> generateToneSequence(
                    notes = listOf(
                        NoteSpec(startMs = 0f, durationMs = 52f, startHz = 783.99f, endHz = 783.99f, decay = 40f, harmonicAmp = 0.18f),
                        NoteSpec(startMs = 45f, durationMs = 58f, startHz = 987.77f, endHz = 987.77f, decay = 36f, harmonicAmp = 0.20f),
                        NoteSpec(startMs = 95f, durationMs = 88f, startHz = 1318.51f, endHz = 1318.51f, decay = 28f, harmonicAmp = 0.22f)
                    ),
                    totalMs = 188f
                )
                // Cute soft upward bubble pop (46 ms)
                WayStoneSfx.SOFT_POP -> generateToneSequence(
                    notes = listOf(
                        NoteSpec(startMs = 0f, durationMs = 46f, startHz = 480f, endHz = 740f, decay = 65f, harmonicAmp = 0.10f)
                    ),
                    totalMs = 48f
                )
            }
        }

        private data class NoteSpec(
            val startMs: Float,
            val durationMs: Float,
            val startHz: Float,
            val endHz: Float,
            val decay: Float,
            val harmonicAmp: Float
        )

        private fun generateToneSequence(notes: List<NoteSpec>, totalMs: Float): ShortArray {
            val totalSamples = ((totalMs / 1000f) * SAMPLE_RATE).toInt().coerceAtLeast(1)
            val buffer = FloatArray(totalSamples)

            for (note in notes) {
                val startIdx = ((note.startMs / 1000f) * SAMPLE_RATE).toInt().coerceAtLeast(0)
                val noteSamples = ((note.durationMs / 1000f) * SAMPLE_RATE).toInt().coerceAtLeast(1)
                var phase = 0.0
                var phase2 = 0.0

                for (i in 0 until noteSamples) {
                    val idx = startIdx + i
                    if (idx >= totalSamples) break

                    val tSec = i.toFloat() / SAMPLE_RATE
                    val progress = i.toFloat() / noteSamples.toFloat()
                    val freq = note.startHz + (note.endHz - note.startHz) * progress
                    phase += (2.0 * PI * freq) / SAMPLE_RATE
                    phase2 += (2.0 * PI * freq * 2.0) / SAMPLE_RATE

                    // Soft 4ms attack and tail-safe fadeout to guarantee zero clicks
                    val attack = (i.toFloat() / (0.004f * SAMPLE_RATE)).coerceIn(0f, 1f)
                    val tailFade = ((noteSamples - i).toFloat() / (0.005f * SAMPLE_RATE)).coerceIn(0f, 1f)
                    val env = attack * tailFade * exp((-note.decay * tSec).toDouble()).toFloat()

                    val wave = (sin(phase) + note.harmonicAmp * sin(phase2)).toFloat()
                    buffer[idx] += wave * env * 0.72f
                }
            }

            return ShortArray(totalSamples) { idx ->
                (buffer[idx].coerceIn(-0.95f, 0.95f) * Short.MAX_VALUE).toInt().toShort()
            }
        }
    }
}
