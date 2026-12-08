package com.example.util

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import androidx.compose.runtime.staticCompositionLocalOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

enum class WayStoneSfx(
    val fileName: String,
    val volume: Float
) {
    PEBBLE_TAP("ws_pebble_tap.wav", 0.34f),
    MENU_OPEN("ws_menu_open.wav", 0.35f),
    MENU_CLOSE("ws_menu_close.wav", 0.30f),
    NAV_SELECT("ws_nav_select.wav", 0.34f),
    SWITCH_FLIP("ws_switch_flip.wav", 0.32f),
    ROUTE_SPARK("ws_route_spark.wav", 0.36f),
    SCAN_SHUTTER("ws_scan_shutter.wav", 0.34f),
    DELIVERY_DING("ws_delivery_ding.wav", 0.40f),
    DESTINATION_REACHED("ws_destination_reached.wav", 0.45f),
    SOFT_POP("ws_soft_pop.wav", 0.34f)
}

val LocalWayStoneSound = staticCompositionLocalOf<WayStoneSoundController?> { null }

fun WayStoneSoundController?.playSfx(sfx: WayStoneSfx) {
    this?.play(sfx)
}

class WayStoneSoundController(context: Context) {

    @Volatile
    var enabled: Boolean = true

    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val soundIds = ConcurrentHashMap<WayStoneSfx, Int>()
    private val loadedSet = ConcurrentHashMap.newKeySet<Int>()

    private val soundPool: SoundPool? = try {
        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        SoundPool.Builder()
            .setMaxStreams(4)
            .setAudioAttributes(attrs)
            .build()
            .apply {
                setOnLoadCompleteListener { _, sampleId, status ->
                    if (status == 0) {
                        loadedSet.add(sampleId)
                    }
                }
            }
    } catch (_: Throwable) {
        null
    }

    init {
        scope.launch {
            prepareSounds()
        }
    }

    private fun prepareSounds() {
        val pool = soundPool ?: return
        try {
            val sfxDir = File(appContext.cacheDir, "ws_sfx_v2")
            if (!sfxDir.exists()) {
                sfxDir.mkdirs()
            }

            WayStoneSfx.entries.forEach { sfx ->
                val wavFile = File(sfxDir, sfx.fileName)
                if (!wavFile.exists() || wavFile.length() < 44L) {
                    val samples = synthesizeSamples(sfx)
                    writeWavFile(wavFile, samples, SAMPLE_RATE)
                }
                val id = pool.load(wavFile.absolutePath, 1)
                if (id > 0) {
                    soundIds[sfx] = id
                }
            }
        } catch (_: Throwable) {
            // Safe fallback if audio subsystem is unavailable (e.g. unit tests)
        }
    }

    fun play(sfx: WayStoneSfx) {
        if (!enabled) return
        val pool = soundPool ?: return
        val id = soundIds[sfx] ?: return
        if (id !in loadedSet) return
        try {
            pool.play(id, sfx.volume, sfx.volume, 1, 0, 1.0f)
        } catch (_: Throwable) {
        }
    }

    fun release() {
        scope.cancel()
        try {
            soundPool?.release()
        } catch (_: Throwable) {
        }
        soundIds.clear()
        loadedSet.clear()
    }

    companion object {
        private const val SAMPLE_RATE = 22050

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

        private fun writeWavFile(file: File, samples: ShortArray, sampleRate: Int) {
            val dataByteLen = samples.size * 2
            val header = ByteArray(44 + dataByteLen)

            // RIFF header
            header[0] = 'R'.code.toByte(); header[1] = 'I'.code.toByte()
            header[2] = 'F'.code.toByte(); header[3] = 'F'.code.toByte()
            writeIntLE(header, 4, 36 + dataByteLen)
            header[8] = 'W'.code.toByte(); header[9] = 'A'.code.toByte()
            header[10] = 'V'.code.toByte(); header[11] = 'E'.code.toByte()

            // fmt chunk
            header[12] = 'f'.code.toByte(); header[13] = 'm'.code.toByte()
            header[14] = 't'.code.toByte(); header[15] = ' '.code.toByte()
            writeIntLE(header, 16, 16)
            writeShortLE(header, 20, 1) // PCM
            writeShortLE(header, 22, 1) // Mono
            writeIntLE(header, 24, sampleRate)
            writeIntLE(header, 28, sampleRate * 2)
            writeShortLE(header, 32, 2)
            writeShortLE(header, 34, 16)

            // data chunk
            header[36] = 'd'.code.toByte(); header[37] = 'a'.code.toByte()
            header[38] = 't'.code.toByte(); header[39] = 'a'.code.toByte()
            writeIntLE(header, 40, dataByteLen)

            var offset = 44
            for (s in samples) {
                val v = s.toInt()
                header[offset++] = (v and 0xFF).toByte()
                header[offset++] = ((v ushr 8) and 0xFF).toByte()
            }

            FileOutputStream(file).use { it.write(header) }
        }

        private fun writeIntLE(buf: ByteArray, offset: Int, value: Int) {
            buf[offset] = (value and 0xFF).toByte()
            buf[offset + 1] = ((value ushr 8) and 0xFF).toByte()
            buf[offset + 2] = ((value ushr 16) and 0xFF).toByte()
            buf[offset + 3] = ((value ushr 24) and 0xFF).toByte()
        }

        private fun writeShortLE(buf: ByteArray, offset: Int, value: Int) {
            buf[offset] = (value and 0xFF).toByte()
            buf[offset + 1] = ((value ushr 8) and 0xFF).toByte()
        }
    }
}
