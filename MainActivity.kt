package com.glitchbeat

import android.Manifest
import android.app.Application
import android.content.ContentValues
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.provider.OpenableColumns
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.pow
import kotlin.random.Random

enum class Screen { HOME, EDITOR }

class Vm(app: Application) : AndroidViewModel(app) {
    val preview = Preview(app)

    var screen by mutableStateOf(Screen.HOME)

    // источники
    var videos by mutableStateOf(listOf<Uri>())
    var audio by mutableStateOf<Uri?>(null)
    var audioName by mutableStateOf("")

    // результат анализа и монтаж
    var beats by mutableStateOf<Beats?>(null)
    var cands by mutableStateOf(listOf<Cand>())
    var clips by mutableStateOf(listOf<Clip>())
    var theme by mutableStateOf(Themes.all[0])
    var used by mutableStateOf("")
    var seed = 1L
    var grade by mutableStateOf(Grade())
    var ratio by mutableStateOf(Ratio.V916)
    var maxSec by mutableIntStateOf(30)
    var selected by mutableIntStateOf(-1)

    // состояние
    var busy by mutableStateOf(false)
    var progress by mutableStateOf(0f)
    var status by mutableStateOf("")

    // экспорт: 0 — нет, 1 — идёт, 2 — готово, 3 — ошибка
    var exportPhase by mutableIntStateOf(0)
    var exportProgress by mutableStateOf(0f)
    var exportUri by mutableStateOf<Uri?>(null)
    var exportMsg by mutableStateOf("")
    private var transformer: Transformer? = null
    private var exporting = false

    // ───────────── источники ─────────────

    fun setAudio(u: Uri) { audio = u; audioName = nameOf(u) }

    private fun nameOf(u: Uri): String = try {
        getApplication<Application>().contentResolver
            .query(u, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { if (it.moveToFirst()) it.getString(0) else null } ?: ""
    } catch (_: Exception) { "" }

    // ───────────── анализ ─────────────

    /** Первый запуск: анализ музыки + видео → монтаж → открываем редактор. */
    fun create() {
        val a = audio ?: return
        if (videos.isEmpty()) { status = "Выберите видео"; return }
        viewModelScope.launch {
            busy = true; progress = 0f; preview.pause(); status = "Слушаю музыку…"
            try {
                beats = BeatAnalyzer.analyze(getApplication(), a) { progress = it * 0.5f }
                status = "Ищу лучшие моменты…"
                cands = VideoAnalyzer.analyze(getApplication(), videos) { progress = 0.5f + it * 0.5f }
                preview.setMusic(a)
                build()
                screen = Screen.EDITOR
                status = ""
            } catch (e: Exception) { status = "Ошибка: ${e.message}" }
            busy = false
        }
    }

    fun changeMusic(u: Uri) {
        viewModelScope.launch {
            busy = true; progress = 0f; preview.pause(); status = "Слушаю музыку…"
            try {
                beats = BeatAnalyzer.analyze(getApplication(), u) { progress = it }
                audio = u; audioName = nameOf(u)
                preview.setMusic(u)
                build()
                status = ""
            } catch (e: Exception) { status = "Ошибка: ${e.message}" }
            busy = false
        }
    }

    fun addVideos(add: List<Uri>) {
        if (add.isEmpty()) return
        viewModelScope.launch {
            busy = true; progress = 0f; preview.pause(); status = "Ищу лучшие моменты…"
            try {
                videos = (videos + add).distinct()
                cands = VideoAnalyzer.analyze(getApplication(), videos) { progress = it }
                build()
                status = ""
            } catch (e: Exception) { status = "Ошибка: ${e.message}" }
            busy = false
        }
    }

    // ───────────── монтаж ─────────────

    /** Полная пересборка по теме/длине/seed. Предпросмотр сразу начинает играть сначала. */
    fun build(play: Boolean = true) {
        val b = beats ?: return
        if (cands.isEmpty()) return
        val p = EditPlanner.plan(b, cands, theme, seed, maxSec.toDouble())
        clips = p.clips; used = p.theme.name; grade = p.theme.grade; selected = -1
        preview.live.grade = grade
        preview.load(clips, keepPos = false)
        if (play) preview.play()
    }

    fun pickTheme(t: Theme) { theme = t; build() }
    fun reroll() { seed = System.nanoTime(); build() }
    fun setLength(s: Int) { maxSec = s; build() }

    fun changeRatio(r: Ratio) { ratio = r; preview.setRatio(r) }

    fun setGrade(g: Grade) { grade = g; preview.live.grade = g; preview.refresh() }

    // ───────────── правка клипов ─────────────

    fun startMs(i: Int): Long = clips.take(i).sumOf { it.lenMs }

    fun select(i: Int) {
        selected = i
        preview.pause()
        preview.seek(startMs(i) + 30)   // 30 мс после склейки — эффект «удара» виден в полную силу
    }

    private fun commit(new: List<Clip>, structural: Boolean) {
        clips = new
        if (structural) preview.load(new, keepPos = true) else preview.updateClips(new)
    }

    fun setFx(i: Int, type: FxType) {
        val c = clips.getOrNull(i) ?: return
        val str = if (type != FxType.NONE && c.fx.strength < 0.3f) 0.8f else c.fx.strength
        commit(clips.toMutableList().also { it[i] = c.copy(fx = c.fx.copy(type = type, strength = str)) }, false)
    }

    fun setStrength(i: Int, s: Float) {
        val c = clips.getOrNull(i) ?: return
        commit(clips.toMutableList().also { it[i] = c.copy(fx = c.fx.copy(strength = s)) }, false)
    }

    fun delete(i: Int) {
        if (clips.size <= 1 || i !in clips.indices) return
        val at = startMs(i)
        commit(clips.toMutableList().also { it.removeAt(i) }, true)
        selected = min(i, clips.size - 1)
        preview.seek(min(at, preview.totalMs - 1))
    }

    fun move(i: Int, d: Int) {
        val j = i + d
        if (i !in clips.indices || j !in clips.indices) return
        commit(clips.toMutableList().also { val t = it[i]; it[i] = it[j]; it[j] = t }, true)
        selected = j
        preview.pause(); preview.seek(startMs(j) + 30)
    }

    /** Заменить момент клипа на другой интересный кадр из исходников. */
    fun reshoot(i: Int) {
        val c = clips.getOrNull(i) ?: return
        val len = c.lenMs / 1000.0
        val pool = cands.filter { it.vdur >= len + 0.1 && !(it.uri == c.uri && abs(it.t - c.startMs / 1000.0) < 1.0) }
        if (pool.isEmpty()) return
        val w = pool.map { it.score.toDouble().pow(2) + 0.05 }
        var r = Random.nextDouble() * w.sum(); var k = 0
        while (k < w.size - 1 && r > w[k]) { r -= w[k]; k++ }
        val n = pool[k]
        val st = n.t.coerceAtMost(n.vdur - len).coerceAtLeast(0.0)
        commit(clips.toMutableList().also { it[i] = c.copy(uri = n.uri, startMs = (st * 1000).toLong()) }, true)
        preview.pause(); preview.seek(startMs(i) + 30)
    }

    // ───────────── экспорт ─────────────

    fun export() {
        val a = audio ?: return
        if (clips.isEmpty()) return
        preview.pause()
        val out = File(getApplication<Application>().cacheDir, "out.mp4").also { it.delete() }
        exportPhase = 1; exportProgress = 0f; exportUri = null; exporting = true
        try {
            val t = Exporter.start(getApplication(), clips, a, ratio, grade, out,
                onDone = {
                    exporting = false
                    viewModelScope.launch {
                        val u = withContext(Dispatchers.IO) { save(out) }
                        exportUri = u
                        exportMsg = if (u == null) "Не удалось сохранить файл" else ""
                        exportPhase = if (u != null) 2 else 3
                    }
                },
                onError = { exporting = false; exportMsg = it.message ?: "Неизвестная ошибка"; exportPhase = 3 })
            transformer = t
            viewModelScope.launch {
                val h = ProgressHolder()
                while (exporting) {
                    if (t.getProgress(h) != Transformer.PROGRESS_STATE_NOT_STARTED) exportProgress = h.progress / 100f
                    delay(300)
                }
            }
        } catch (e: Exception) { exporting = false; exportMsg = e.message ?: "Ошибка"; exportPhase = 3 }
    }

    fun cancelExport() {
        exporting = false
        transformer?.cancel()
        exportPhase = 0
    }

    private fun save(f: File): Uri? {
        val cv = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, "glitchbeat_${System.currentTimeMillis()}.mp4")
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            if (Build.VERSION.SDK_INT >= 29) put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/GlitchBeat")
        }
        val r = getApplication<Application>().contentResolver
        val u = r.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, cv) ?: return null
        r.openOutputStream(u)?.use { o -> f.inputStream().use { it.copyTo(o) } }
        return u
    }

    override fun onCleared() { preview.release(); super.onCleared() }
}

class MainActivity : ComponentActivity() {
    private lateinit var vm: Vm

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        vm = ViewModelProvider(this)[Vm::class.java]
        val perms = if (Build.VERSION.SDK_INT >= 33) arrayOf(Manifest.permission.READ_MEDIA_VIDEO, Manifest.permission.READ_MEDIA_AUDIO)
        else arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {}.launch(perms)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(primary = Neon, background = Color(0xFF0A0A0A), surface = Color(0xFF141414), onPrimary = Color.White)) {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) { App(vm) }
            }
        }
    }

    /** Свернули приложение — ставим предпросмотр на паузу, чтобы музыка не играла в фоне. */
    override fun onStop() { super.onStop(); vm.preview.pause() }
}
