package com.glitchbeat

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.max

class Cand(val uri: Uri, val t: Double, val score: Float, val vdur: Double)

object VideoAnalyzer {
    /** Samples one tiny frame per second: motion + sharpness + brightness => score. */
    suspend fun analyze(ctx: Context, uris: List<Uri>, progress: (Float) -> Unit): List<Cand> = withContext(Dispatchers.Default) {
        val out = mutableListOf<Cand>()
        uris.forEachIndexed { vi, u ->
            val r = MediaMetadataRetriever().apply { setDataSource(ctx, u) }
            val dur = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)!!.toLong() / 1000.0
            val ts = ArrayList<Double>(); val mo = ArrayList<Float>(); val sh = ArrayList<Float>(); val br = ArrayList<Float>()
            var prev: FloatArray? = null
            var t = 0.0
            while (t < dur - 0.2) {
                val bmp = r.getFrameAtTime((t * 1e6).toLong(), MediaMetadataRetriever.OPTION_CLOSEST)
                if (bmp != null) {
                    val s = Bitmap.createScaledBitmap(bmp, 32, 32, true)
                    val px = IntArray(1024); s.getPixels(px, 0, 32, 0, 0, 32, 32)
                    val g = FloatArray(1024) { val c = px[it]; ((c shr 16 and 255) * 0.3f + (c shr 8 and 255) * 0.6f + (c and 255) * 0.1f) / 255f }
                    var lap = 0f; var lap2 = 0f
                    for (y in 1 until 31) for (x in 1 until 31) {
                        val l = 4 * g[y * 32 + x] - g[y * 32 + x - 1] - g[y * 32 + x + 1] - g[(y - 1) * 32 + x] - g[(y + 1) * 32 + x]
                        lap += l; lap2 += l * l
                    }
                    val m = prev?.let { p -> g.indices.sumOf { abs(g[it] - p[it]).toDouble() }.toFloat() / 1024 } ?: 0f
                    ts += t; mo += m; sh += lap2 / 900 - (lap / 900) * (lap / 900); br += g.average().toFloat()
                    prev = g
                    if (s !== bmp) bmp.recycle(); s.recycle()
                }
                t += 1.0
                progress((vi + t.toFloat() / dur.toFloat().coerceAtLeast(1f)) / uris.size)
            }
            r.release()
            val mm = max(mo.maxOrNull() ?: 1f, 1e-4f); val sm = max(sh.maxOrNull() ?: 1f, 1e-6f)
            for (i in ts.indices) {
                val bright = 1f - abs(br[i] - 0.5f) * 2f
                out += Cand(u, ts[i], 0.45f * mo[i] / mm + 0.35f * sh[i] / sm + 0.2f * bright, dur)
            }
        }
        out
    }
}
