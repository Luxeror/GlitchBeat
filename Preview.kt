package com.glitchbeat

import android.content.Context
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.effect.Presentation
import androidx.media3.exoplayer.ExoPlayer
import kotlin.math.abs
import kotlin.math.max

/**
 * Живой предпросмотр монтажа.
 *
 *  - video: ExoPlayer с плейлистом из клипов (обрезка через ClippingConfiguration)
 *    и тем же шейдером GlitchEffect, что и при экспорте → превью = итоговый результат.
 *  - music: второй ExoPlayer с треком. ЭТО МАСТЕР-ЧАСЫ: видео подстраивается под музыку,
 *    а не наоборот, поэтому звук не заикается на склейках.
 *
 * Все методы вызывать на главном потоке.
 */
class Preview(ctx: Context) {
    val live = Live()
    val video: ExoPlayer = ExoPlayer.Builder(ctx).build()
    private val music: ExoPlayer = ExoPlayer.Builder(ctx).build()

    private var clips: List<Clip> = emptyList()
    private var starts = LongArray(0)
    private var lastCorrectionMs = 0L

    var ratio: Ratio = Ratio.V916
        private set
    var totalMs by mutableLongStateOf(0L)
        private set
    var posMs by mutableLongStateOf(0L)
        private set
    var playing by mutableStateOf(false)
        private set

    init {
        video.volume = 0f
        video.repeatMode = Player.REPEAT_MODE_OFF
        video.setVideoEffects(effects())
        music.setAudioAttributes(
            AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(), true)
    }

    private fun effects(): List<Effect> = listOf(
        Presentation.createForWidthAndHeight(ratio.w, ratio.h, Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP),
        GlitchEffect(Fx(FxType.NONE, 0f, 0.5f), Grade(), live))

    // ───────────── загрузка ─────────────

    fun setMusic(uri: Uri) {
        music.setMediaItem(MediaItem.fromUri(uri))
        music.prepare()
        music.seekTo(posMs)
    }

    fun setRatio(r: Ratio) {
        if (r == ratio) return
        ratio = r
        val keep = posMs
        video.setVideoEffects(effects())
        load(clips, true)
        if (clips.isNotEmpty()) seek(keep)
    }

    /** Структура монтажа изменилась (новый план, удаление, перестановка) — пересобираем плейлист. */
    fun load(c: List<Clip>, keepPos: Boolean) {
        val keep = if (keepPos) posMs else 0L
        clips = c
        var acc = 0L
        starts = LongArray(c.size) { i -> val s = acc; acc += c[i].lenMs; s }
        totalMs = acc
        video.setMediaItems(c.map {
            MediaItem.Builder().setUri(it.uri).setClippingConfiguration(
                MediaItem.ClippingConfiguration.Builder()
                    .setStartPositionMs(it.startMs).setEndPositionMs(it.startMs + it.lenMs).build()).build()
        })
        video.prepare()
        if (c.isNotEmpty()) seek(keep) else posMs = 0
    }

    /** Поменялись только эффекты (длины те же) — плейлист не трогаем. */
    fun updateClips(c: List<Clip>) {
        clips = c
        refresh()
    }

    // ───────────── управление ─────────────

    fun play() {
        if (clips.isEmpty()) return
        video.playWhenReady = true
        music.playWhenReady = true
        playing = true
    }

    fun pause() {
        video.playWhenReady = false
        music.playWhenReady = false
        playing = false
    }

    fun toggle() = if (playing) pause() else play()

    fun seek(ms: Long) {
        if (clips.isEmpty()) return
        val m = ms.coerceIn(0L, max(0L, totalMs - 1))
        val (i, off) = locate(m)
        syncLive(i, off)
        video.seekTo(i, off)
        music.seekTo(m)
        posMs = m
    }

    /** На паузе перерисовывает текущий кадр (после смены эффекта / цвета). */
    fun refresh() {
        if (clips.isEmpty()) return
        val (i, off) = locate(posMs)
        syncLive(i, off)
        if (!playing) video.seekTo(i, off)
    }

    /** Индекс клипа, который звучит в момент ms. */
    fun indexAt(ms: Long): Int = if (clips.isEmpty()) -1 else locate(ms).first

    /** Вызывать ~60 раз в секунду. */
    fun tick() {
        if (clips.isEmpty()) return
        if (!playing) { return }
        val g = music.currentPosition.coerceIn(0L, totalMs)
        // зациклили
        if (g >= totalMs - 40 || video.playbackState == Player.STATE_ENDED) { seek(0); return }
        posMs = g
        val vi = video.currentMediaItemIndex.coerceIn(0, clips.size - 1)
        val vOff = video.currentPosition.coerceAtLeast(0L)
        syncLive(vi, vOff)
        // видео отстало/убежало от музыки — подтягиваем (не чаще раза в 400 мс)
        val vg = starts[vi] + vOff
        val now = System.currentTimeMillis()
        if (video.playbackState == Player.STATE_READY && abs(vg - g) > 150 && now - lastCorrectionMs > 400) {
            val (i, off) = locate(g)
            video.seekTo(i, off)
            lastCorrectionMs = now
        }
    }

    fun release() { video.release(); music.release() }

    // ───────────── внутреннее ─────────────

    private fun locate(m: Long): Pair<Int, Long> {
        val i = starts.indexOfLast { it <= m }.coerceAtLeast(0)
        return i to (m - starts[i])
    }

    private fun syncLive(i: Int, offMs: Long) {
        if (i !in clips.indices) return
        live.fx = clips[i].fx
        live.t = offMs / 1000f
    }
}
