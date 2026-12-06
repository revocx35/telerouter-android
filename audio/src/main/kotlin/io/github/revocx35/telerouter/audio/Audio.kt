package io.github.revocx35.telerouter.audio

import android.annotation.SuppressLint
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.os.Build
import android.util.Log
import io.github.revocx35.telerouter.assist.AudioIn
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import kotlin.math.PI
import kotlin.math.sin

const val RATE = 16000
private const val TAG = "telerouter.audio"

/**
 * One microphone for the whole app: the wake word and the conversation both listen to it, so the words said
 * right after "Hey Jarvis" are not lost while the conversation starts (Android lets only one recorder run
 * before API 29 anyway). Recording runs while at least one listener is attached, in 10 ms chunks of 16 kHz
 * mono PCM16. Listeners run on the recording thread and must be quick.
 */
object Mic {
    fun interface Listener {
        fun onAudio(samples: ShortArray, count: Int)
    }

    private val listeners = CopyOnWriteArrayList<Listener>()
    @Volatile private var thread: Thread? = null

    @Synchronized
    fun add(l: Listener) {
        listeners.addIfAbsent(l)
        if (thread == null) {
            thread = Thread(::run, "telerouter-mic").apply { priority = Thread.MAX_PRIORITY; start() }
        }
    }

    @Synchronized
    fun remove(l: Listener) {
        listeners.remove(l)
    }

    @SuppressLint("MissingPermission")    // callers check RECORD_AUDIO first
    private fun run() {
        var rec: AudioRecord? = null
        try {
            var rate = RATE
            rec = record(RATE) ?: record(48000).also { rate = 48000 }
            if (rec == null) {
                Log.e(TAG, "no microphone")
                return
            }
            val step = rate / 100                 // 10 ms
            val buf = ShortArray(step)
            val out = ShortArray(RATE / 100)
            rec.startRecording()
            while (listeners.isNotEmpty()) {
                val n = rec.read(buf, 0, step)
                if (n <= 0) {
                    if (n < 0) Log.w(TAG, "microphone read failed: $n")
                    continue
                }
                val samples: ShortArray
                val count: Int
                if (rate == RATE) {
                    samples = buf; count = n
                } else {
                    count = downsample3(buf, n, out); samples = out
                }
                for (l in listeners) l.onAudio(samples, count)
            }
        } catch (e: Exception) {
            Log.e(TAG, "microphone failed", e)
        } finally {
            try { rec?.stop() } catch (_: Exception) {}
            rec?.release()
            synchronized(this) {
                thread = null
                if (listeners.isNotEmpty()) add(listeners.first())     // someone attached while we stopped
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun record(rate: Int): AudioRecord? {
        val min = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        if (min <= 0) return null
        val r = AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, rate, AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT, maxOf(min, rate / 5 * 2))
        if (r.state != AudioRecord.STATE_INITIALIZED) {
            r.release(); return null
        }
        return r
    }
}

/** 48 kHz -> 16 kHz by averaging each group of three samples (a crude but adequate low-pass for speech). */
fun downsample3(src: ShortArray, n: Int, dst: ShortArray): Int {
    val m = minOf(n / 3, dst.size)
    for (i in 0 until m) dst[i] = ((src[3 * i] + src[3 * i + 1] + src[3 * i + 2]) / 3).toShort()
    return m
}

fun ShortArray.toLeBytes(count: Int = size): ByteArray {
    val b = ByteArray(count * 2)
    for (i in 0 until count) {
        val v = this[i].toInt()
        b[2 * i] = v.toByte(); b[2 * i + 1] = (v shr 8).toByte()
    }
    return b
}

/**
 * Plays what telerouter sends (16 kHz mono PCM16) as the assistant's voice, by default at the media volume (the
 * volume keys control it while the sheet is open). Writes happen on one thread.
 */
class Player(usage: Int = AudioAttributes.USAGE_MEDIA) {
    private val track = AudioTrack.Builder()
        .setAudioAttributes(AudioAttributes.Builder().setUsage(usage)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
        .setAudioFormat(AudioFormat.Builder().setSampleRate(RATE).setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
        // A streaming track starts playing only once its start threshold is buffered, by default the whole buffer.
        // telerouter sends at most ~250 ms ahead, so with a 1 s buffer short answers (and the chime) never started.
        .setBufferSizeInBytes(if (Build.VERSION.SDK_INT >= 31) RATE * 2 else BUFFER_OLD)
        .setTransferMode(AudioTrack.MODE_STREAM)
        .build()
        .apply { if (Build.VERSION.SDK_INT >= 31) startThresholdInFrames = RATE / 50 }   // start after 20 ms
    private val writer = Executors.newSingleThreadExecutor { Thread(it, "telerouter-play") }
    @Volatile private var generation = 0

    init { track.play() }

    fun play(pcm: ByteArray) {
        val g = generation
        run { if (g == generation) track.write(pcm, 0, pcm.size) }
    }

    /** Drop everything queued (barge-in, a call ended). */
    fun flush() {
        generation++
        run {
            track.pause(); track.flush(); track.play()
        }
    }

    fun release() {
        generation++
        run { track.stop(); track.release() }
        writer.shutdown()
    }

    /** On the writer thread; nothing once released (audio can still arrive while a conversation ends). */
    private fun run(block: () -> Unit) {
        try { writer.execute(block) } catch (_: RejectedExecutionException) {}
    }

    companion object {
        /** Before Android 12 the buffer is the start threshold: 200 ms (the chimes are padded beyond it). */
        const val BUFFER_OLD = RATE * 2 / 5
    }
}

/** The phone's own sounds: a rising two-tone "I'm listening" and a falling "something went wrong". */
object Chime {
    // silence after the tones fills the player's start threshold on Android < 12 (Player.BUFFER_OLD)
    fun listening(): ByteArray = tones(listOf(880.0 to 0.07, 1320.0 to 0.09, 0.0 to 0.1))
    fun error(): ByteArray = tones(listOf(660.0 to 0.12, 440.0 to 0.16, 0.0 to 0.1))

    fun tones(parts: List<Pair<Double, Double>>, volume: Double = 0.35): ByteArray {
        val samples = ArrayList<Short>()
        for ((freq, secs) in parts) {
            val n = (RATE * secs).toInt()
            val fade = RATE / 200                                  // 5 ms ramps, no clicks
            for (i in 0 until n) {
                val env = minOf(1.0, i / fade.toDouble(), (n - i) / fade.toDouble())
                samples.add((sin(2 * PI * freq * i / RATE) * env * volume * Short.MAX_VALUE).toInt().toShort())
            }
        }
        return samples.toShortArray().toLeBytes()
    }
}

/** The shared microphone in 20 ms frames (telerouter's frame size), as the conversation takes it. */
class MicIn : AudioIn {
    @Volatile private var sink: ((ByteArray) -> Unit)? = null
    private val frame = ShortArray(320)
    private var have = 0
    private val listener = Mic.Listener { samples, count ->
        val s = sink ?: return@Listener
        var i = 0
        while (i < count) {
            val n = minOf(count - i, frame.size - have)
            System.arraycopy(samples, i, frame, have, n)
            have += n; i += n
            if (have == frame.size) {
                s(frame.toLeBytes()); have = 0
            }
        }
    }

    override fun attach(sink: (ByteArray) -> Unit) {
        have = 0
        this.sink = sink
        Mic.add(listener)
    }

    override fun detach() {
        Mic.remove(listener)
        sink = null
    }
}
