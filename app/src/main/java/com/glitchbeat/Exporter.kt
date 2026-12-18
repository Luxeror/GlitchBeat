package com.glitchbeat

import android.content.Context
import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.effect.Presentation
import androidx.media3.transformer.*
import java.io.File

enum class Ratio(val label: String, val w: Int, val h: Int) {
    V916("9:16", 720, 1280), H169("16:9", 1280, 720), SQ("1:1", 720, 720)
}

object Exporter {
    /** Call on the main thread. Returns the Transformer so the caller can poll getProgress(). */
    fun start(ctx: Context, clips: List<Clip>, music: Uri, ratio: Ratio, grade: Grade, out: File,
              onDone: () -> Unit, onError: (Exception) -> Unit): Transformer {
        val video = clips.map { c ->
            val mi = MediaItem.Builder().setUri(c.uri).setClippingConfiguration(
                MediaItem.ClippingConfiguration.Builder()
                    .setStartPositionMs(c.startMs).setEndPositionMs(c.startMs + c.lenMs).build()).build()
            EditedMediaItem.Builder(mi).setRemoveAudio(true).setEffects(Effects(emptyList(), listOf(
                Presentation.createForWidthAndHeight(ratio.w, ratio.h, Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP),
                GlitchEffect(c.fx, grade)))).build()
        }
        val total = clips.sumOf { it.lenMs }
        val audio = EditedMediaItem.Builder(MediaItem.Builder().setUri(music).setClippingConfiguration(
            MediaItem.ClippingConfiguration.Builder().setEndPositionMs(total).build()).build()).build()
        val comp = Composition.Builder(listOf(EditedMediaItemSequence(video), EditedMediaItemSequence(listOf(audio)))).build()
        val t = Transformer.Builder(ctx).setVideoMimeType(MimeTypes.VIDEO_H264).setAudioMimeType(MimeTypes.AUDIO_AAC)
            .addListener(object : Transformer.Listener {
                override fun onCompleted(composition: Composition, r: ExportResult) = onDone()
                override fun onError(composition: Composition, r: ExportResult, e: ExportException) = onError(e)
            }).build()
        t.start(comp, out.absolutePath)
        return t
    }
}
