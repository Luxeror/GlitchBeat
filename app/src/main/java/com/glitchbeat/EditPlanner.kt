package com.glitchbeat

import android.net.Uri
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.pow
import kotlin.random.Random

enum class FxType { NONE, GLITCH, PUNCH, FLASH, INVERT, VHS }
data class Fx(val type: FxType, val strength: Float, val beatSec: Float)
data class Clip(val uri: Uri, val startMs: Long, val lenMs: Long, val fx: Fx)

/** Тема = ритм (бит до дропа / после дропа) + набор эффектов + цветокор. */
class Theme(val name: String, val grade: Grade, val pre: Double, val post: Double, val pool: List<FxType>, val maxStr: Float)
class Plan(val clips: List<Clip>, val theme: Theme)

object Themes {
    private fun g(n: String) = Grade.presets[n]!!
    private val F = FxType.values().filter { it != FxType.NONE }
    val all = listOf(
        Theme("Авто", Grade(), 4.0, 1.0, emptyList(), 1f),
        Theme("Cinematic", g("Cold cinematic"), 4.0, 2.0, listOf(FxType.PUNCH, FxType.FLASH, FxType.NONE), 0.6f),
        Theme("Dark Fantasy", g("Dark fantasy"), 4.0, 1.0, listOf(FxType.GLITCH, FxType.FLASH, FxType.NONE, FxType.VHS), 0.8f),
        Theme("Neon Party", g("Neon"), 2.0, 1.0, listOf(FxType.PUNCH, FxType.FLASH, FxType.GLITCH, FxType.INVERT), 1f),
        Theme("VHS Retro", g("VHS"), 2.0, 1.0, listOf(FxType.VHS, FxType.GLITCH, FxType.NONE), 0.9f),
        Theme("Hype", Grade(0f, 1.25f, 1.3f), 4.0, 0.5, listOf(FxType.PUNCH, FxType.GLITCH, FxType.FLASH, FxType.INVERT), 1f),
        Theme("Chaos", Grade(), 0.5, 0.5, F, 1f))

    /** Авто-выбор темы по темпу и средней энергии трека. */
    fun auto(b: Beats): Theme {
        val e = if (b.energy.isEmpty()) 0.5 else b.energy.average()
        val n = when {
            b.bpm < 95 && e < 0.5 -> "Cinematic"
            b.bpm < 110 -> "Dark Fantasy"
            b.bpm < 130 -> "Neon Party"
            else -> "Hype"
        }
        return all.first { it.name == n }
    }
}

object EditPlanner {
    fun plan(b: Beats, cands: List<Cand>, chosen: Theme, seed: Long, maxSec: Double = 60.0): Plan {
        val th = if (chosen.name == "Авто") Themes.auto(b) else chosen
        val rnd = Random(seed); val bs = 60.0 / b.bpm; val limit = min(b.duration, maxSec)
        fun at(x: Double): Double { val i = x.toInt().coerceAtMost(b.beats.size - 1); return b.beats[i] + (x - i) * bs }

        // Ритм: медленнее до дропа, быстрее после; на дроп всегда ставится склейка.
        val cuts = arrayListOf(0.0); var x = 0.0
        while (true) {
            val cur = at(x)
            x += if (cur < b.drop - 0.01) th.pre else th.post
            var t = if (x.toInt() >= b.beats.size) limit else at(x)
            if (cur < b.drop - 0.01 && t > b.drop + 0.01) {
                t = b.drop; x = b.beats.indexOfFirst { it >= b.drop - 0.01 }.toDouble().coerceAtLeast(0.0)
            }
            if (t >= limit - 0.1) break
            if (t > cuts.last() + 0.15) cuts += t
        }
        cuts += limit

        val nVideos = cands.map { it.uri }.distinct().size
        val used = ArrayList<Cand>(); var last: Uri? = null; val clips = ArrayList<Clip>()
        for (i in 0 until cuts.size - 1) {
            val s = cuts[i]; val len = cuts[i + 1] - s
            val en = b.energyAt((s + cuts[i + 1]) / 2)
            val isDrop = b.drop >= s && b.drop < cuts[i + 1]
            val ok = cands.filter { it.vdur >= len + 0.1 }.ifEmpty { cands }
            val c = if (isDrop) ok.maxByOrNull { it.score }!! else {
                // громкие места трека <-> самые «активные» кадры; без повторов и перекрытий
                val w = ok.map { c ->
                    var v = c.score.toDouble().pow(2) + 0.05
                    v *= (1.2 - abs(c.score - en)).coerceAtLeast(0.2)
                    if (used.any { it.uri == c.uri && abs(it.t - c.t) < len + 1.5 }) v *= 0.05
                    if (nVideos > 1 && c.uri == last) v *= 0.3
                    v
                }
                var r = rnd.nextDouble() * w.sum(); var k = 0
                while (k < w.size - 1 && r > w[k]) { r -= w[k]; k++ }
                ok[k]
            }
            used += c; last = c.uri
            val l = min(len, c.vdur)
            val st = c.t.coerceAtMost(c.vdur - l).coerceAtLeast(0.0)
            val type = when {
                isDrop -> FxType.GLITCH
                th.pool.isEmpty() -> FxType.NONE
                en < 0.25f && rnd.nextBoolean() -> FxType.NONE
                else -> th.pool.random(rnd)
            }
            val str = if (isDrop) 1f else (0.4f + 0.6f * en) * th.maxStr * (0.8f + 0.2f * rnd.nextFloat())
            clips += Clip(c.uri, (st * 1000).toLong(), (l * 1000).toLong(), Fx(type, str, bs.toFloat()))
        }
        return Plan(clips, th)
    }
}
