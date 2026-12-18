package com.glitchbeat

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.nio.ByteOrder
import kotlin.math.*

class Beats(val beats: List<Double>, val down: List<Double>, val bpm: Double, val drop: Double, val duration: Double,
            val energy: FloatArray = FloatArray(0), val fps: Double = 1.0) {
    /** Энергия трека 0..1 в момент t (секунды). */
    fun energyAt(t: Double): Float = if (energy.isEmpty()) 0.5f else energy[(t * fps).toInt().coerceIn(0, energy.size - 1)]
}

object BeatAnalyzer {
    private const val N = 1024
    private const val HOP = 512

    suspend fun analyze(ctx: Context, uri: Uri, progress: (Float) -> Unit): Beats = withContext(Dispatchers.Default) {
        val ex = MediaExtractor().apply { setDataSource(ctx, uri, null) }
        val ti = (0 until ex.trackCount).first { ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME)!!.startsWith("audio/") }
        ex.selectTrack(ti)
        val fmt = ex.getTrackFormat(ti)
        val durUs = fmt.getLong(MediaFormat.KEY_DURATION)
        val dec = MediaCodec.createDecoderByType(fmt.getString(MediaFormat.KEY_MIME)!!)
        dec.configure(fmt, null, null, 0); dec.start()
        val sr0 = fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
        var ch = fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
        val d = max(1, sr0 / 11025)
        val rate = sr0.toDouble() / d
        var pcm = FloatArray((durUs / 1e6 * rate).toInt() + 44100)
        var n = 0; var acc = 0f; var cnt = 0
        val info = MediaCodec.BufferInfo(); var inDone = false; var outDone = false
        while (!outDone) {
            if (!inDone) {
                val i = dec.dequeueInputBuffer(5000)
                if (i >= 0) {
                    val b = dec.getInputBuffer(i)!!
                    val sz = ex.readSampleData(b, 0)
                    if (sz < 0) { dec.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); inDone = true }
                    else { dec.queueInputBuffer(i, 0, sz, ex.sampleTime, 0); ex.advance() }
                }
            }
            val o = dec.dequeueOutputBuffer(info, 5000)
            if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) ch = dec.outputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            else if (o >= 0) {
                val sb = dec.getOutputBuffer(o)!!.order(ByteOrder.nativeOrder()).asShortBuffer()
                while (sb.remaining() >= ch) {
                    var m = 0f; repeat(ch) { m += sb.get() }
                    acc += m / ch / 32768f
                    if (++cnt == d) { if (n == pcm.size) pcm = pcm.copyOf(n * 2); pcm[n++] = acc / d; acc = 0f; cnt = 0 }
                }
                dec.releaseOutputBuffer(o, false)
                if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outDone = true
                progress(min(0.6f, info.presentationTimeUs.toFloat() / durUs * 0.6f))
            }
        }
        dec.stop(); dec.release(); ex.release()

        // STFT + spectral flux
        val frames = (n - N) / HOP
        require(frames > 100) { "Трек слишком короткий" }
        val flux = FloatArray(frames); val en = FloatArray(frames)
        val re = FloatArray(N); val im = FloatArray(N); val prev = FloatArray(N / 2)
        val win = FloatArray(N) { (0.5 - 0.5 * cos(2 * PI * it / N)).toFloat() }
        for (f in 0 until frames) {
            for (k in 0 until N) { re[k] = pcm[f * HOP + k] * win[k]; im[k] = 0f }
            fft(re, im)
            var s = 0f; var e = 0f
            for (k in 1 until N / 2) {
                val m = ln(1f + 100f * hypot(re[k], im[k]))
                s += max(0f, m - prev[k]); prev[k] = m; e += m
            }
            flux[f] = s; en[f] = e
            if (f % 256 == 0) progress(0.6f + 0.35f * f / frames)
        }
        // onset envelope: flux minus local mean
        val env = FloatArray(frames)
        val pre = FloatArray(frames + 1).also { for (i in 0 until frames) it[i + 1] = it[i] + flux[i] }
        for (i in 0 until frames) {
            val a = max(0, i - 20); val b = min(frames, i + 20)
            env[i] = max(0f, flux[i] - (pre[b] - pre[a]) / (b - a))
        }
        val fps = rate / HOP
        // tempo via autocorrelation (70..180 BPM)
        val lo = (fps * 60 / 180).toInt(); val hi = (fps * 60 / 70).toInt()
        var bestLag = lo; var bestAc = -1f
        for (lag in lo..hi) {
            var s = 0f
            for (i in 0 until frames - lag) s += env[i] * env[i + lag]
            if (s > bestAc) { bestAc = s; bestLag = lag }
        }
        // refine period + phase by comb scoring
        var bp = bestLag.toDouble(); var bph = 0.0; var bs = -1f
        var p = bestLag - 1.0
        while (p <= bestLag + 1.0) {
            var ph = 0.0
            while (ph < p) {
                var s = 0f; var x = ph
                while (x < frames - 1) { s += env[x.roundToInt()]; x += p }
                if (s > bs) { bs = s; bp = p; bph = ph }
                ph += 1.0
            }
            p += 0.05
        }
        val beatIdx = generateSequence(bph) { it + bp }.takeWhile { it < frames - 1 }.toList()
        val beats = beatIdx.map { it / fps }
        var bo = 0; var bsum = -1f
        for (o in 0..3) {
            var s = 0f
            beatIdx.forEachIndexed { k, x -> if (k % 4 == o) s += env[x.roundToInt()] }
            if (s > bsum) { bsum = s; bo = o }
        }
        val down = beats.filterIndexed { k, _ -> k % 4 == bo }
        // drop: biggest jump of mean energy
        val w = min((fps * 4).toInt(), frames / 4)
        val ep = FloatArray(frames + 1).also { for (i in 0 until frames) it[i + 1] = it[i] + en[i] }
        var di = frames / 2; var ds = -Float.MAX_VALUE
        for (i in w until frames - w) {
            val sc = (ep[i + w] - ep[i]) - (ep[i] - ep[i - w])
            if (sc > ds) { ds = sc; di = i }
        }
        val dt = di / fps
        val drop = down.minByOrNull { abs(it - dt) } ?: dt
        val ew = max(1, (fps * 0.5).toInt())
        val energy = FloatArray(frames) { i -> val a = max(0, i - ew); val c = min(frames, i + ew); (ep[c] - ep[a]) / (c - a) }
        val emax = energy.max().coerceAtLeast(1e-6f)
        for (i in energy.indices) energy[i] /= emax
        progress(1f)
        Beats(beats, down, 60 * fps / bp, drop, frames * HOP / rate, energy, fps)
    }

    private fun fft(re: FloatArray, im: FloatArray) {
        val n = re.size
        var j = 0
        for (i in 1 until n) {
            var bit = n shr 1
            while (j and bit != 0) { j = j xor bit; bit = bit shr 1 }
            j = j xor bit
            if (i < j) { var t = re[i]; re[i] = re[j]; re[j] = t; t = im[i]; im[i] = im[j]; im[j] = t }
        }
        var len = 2
        while (len <= n) {
            val ang = -2 * PI / len
            val wr = cos(ang).toFloat(); val wi = sin(ang).toFloat()
            for (i in 0 until n step len) {
                var cr = 1f; var ci = 0f
                for (k in 0 until len / 2) {
                    val a = i + k; val b = a + len / 2
                    val tr = re[b] * cr - im[b] * ci; val ti = re[b] * ci + im[b] * cr
                    re[b] = re[a] - tr; im[b] = im[a] - ti; re[a] += tr; im[a] += ti
                    val nr = cr * wr - ci * wi; ci = cr * wi + ci * wr; cr = nr
                }
            }
            len = len shl 1
        }
    }
}
