package com.glitchbeat

import android.Manifest
import android.app.Application
import android.content.ContentValues
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File

val Neon = Color(0xFFFF1744)

class Vm(app: Application) : AndroidViewModel(app) {
    var videos by mutableStateOf(listOf<Uri>()); var audio by mutableStateOf<Uri?>(null)
    var beats by mutableStateOf<Beats?>(null); var cands by mutableStateOf(listOf<Cand>())
    var clips by mutableStateOf(listOf<Clip>()); var theme by mutableStateOf(Themes.all[0]); var used by mutableStateOf(""); var seed = 1L
    var grade by mutableStateOf(Grade()); var ratio by mutableStateOf(Ratio.V916)
    var busy by mutableStateOf(false); var progress by mutableStateOf(0f); var status by mutableStateOf("")
    private var exporting = false

    fun analyze() = viewModelScope.launch {
        val a = audio ?: return@launch
        if (videos.isEmpty()) { status = "Выберите видео"; return@launch }
        busy = true
        try {
            status = "Анализ музыки…"; beats = BeatAnalyzer.analyze(getApplication(), a) { progress = it * 0.5f }
            status = "Анализ видео…"; cands = VideoAnalyzer.analyze(getApplication(), videos) { progress = 0.5f + it * 0.5f }
            build(); status = "Готово: ${"%.0f".format(beats!!.bpm)} BPM, ${clips.size} клипов, тема «$used»"
        } catch (e: Exception) { status = "Ошибка: ${e.message}" }
        busy = false
    }
    fun build() {
        val b = beats ?: return
        if (cands.isEmpty()) return
        val p = EditPlanner.plan(b, cands, theme, seed)
        clips = p.clips; used = p.theme.name; grade = p.theme.grade
    }
    fun reroll() { seed = System.nanoTime(); build() }
    fun cycleFx(i: Int) {
        val c = clips[i]; val all = FxType.values()
        clips = clips.toMutableList().also { it[i] = c.copy(fx = c.fx.copy(type = all[(c.fx.type.ordinal + 1) % all.size])) }
    }
    fun delete(i: Int) { clips = clips.toMutableList().also { it.removeAt(i) } }

    fun export() {
        val a = audio ?: return
        if (clips.isEmpty()) { status = "Сначала соберите монтаж"; return }
        val out = File(getApplication<Application>().cacheDir, "out.mp4").also { it.delete() }
        busy = true; exporting = true; progress = 0f; status = "Экспорт…"
        val t: Transformer = Exporter.start(getApplication(), clips, a, ratio, grade, out,
            onDone = { exporting = false; busy = false; save(out); status = "Сохранено в Movies/GlitchBeat" },
            onError = { exporting = false; busy = false; status = "Ошибка экспорта: ${it.message}" })
        viewModelScope.launch {
            val h = ProgressHolder()
            while (exporting) { if (t.getProgress(h) != Transformer.PROGRESS_STATE_NOT_STARTED) progress = h.progress / 100f; delay(300) }
        }
    }
    private fun save(f: File) {
        val cv = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, "glitchbeat_${System.currentTimeMillis()}.mp4")
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            if (Build.VERSION.SDK_INT >= 29) put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/GlitchBeat")
        }
        val r = getApplication<Application>().contentResolver
        val u = r.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, cv) ?: return
        r.openOutputStream(u)?.use { o -> f.inputStream().use { it.copyTo(o) } }
    }
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val perms = if (Build.VERSION.SDK_INT >= 33) arrayOf(Manifest.permission.READ_MEDIA_VIDEO, Manifest.permission.READ_MEDIA_AUDIO)
        else arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {}.launch(perms)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(primary = Neon, background = Color(0xFF0A0A0A), surface = Color(0xFF141414), onPrimary = Color.White)) {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) { App() }
            }
        }
    }
}

@Composable fun Big(text: String, enabled: Boolean = true, onClick: () -> Unit) =
    Button(onClick, Modifier.fillMaxWidth().height(56.dp), enabled = enabled) { Text(text) }

@Composable fun App(vm: Vm = viewModel()) {
    var tab by remember { mutableIntStateOf(0) }
    val tabs = listOf("Медиа" to Icons.Default.Home, "Таймлайн" to Icons.Default.Menu, "Эффекты" to Icons.Default.Star, "Экспорт" to Icons.Default.PlayArrow)
    Scaffold(bottomBar = {
        NavigationBar {
            tabs.forEachIndexed { i, (n, ic) -> NavigationBarItem(tab == i, { tab = i }, { Icon(ic, n) }, label = { Text(n) }) }
        }
    }) { pad ->
        Column(Modifier.padding(pad).padding(16.dp).fillMaxSize()) {
            if (vm.busy) { LinearProgressIndicator(progress = { vm.progress }, Modifier.fillMaxWidth()); Spacer(Modifier.height(8.dp)) }
            Text(vm.status, color = Neon); Spacer(Modifier.height(8.dp))
            when (tab) {
                0 -> MediaTab(vm); 1 -> TimelineTab(vm); 2 -> FxTab(vm); else -> ExportTab(vm)
            }
        }
    }
}

@Composable fun MediaTab(vm: Vm) {
    val pickV = rememberLauncherForActivityResult(ActivityResultContracts.GetMultipleContents()) { vm.videos = it }
    val pickA = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { if (it != null) vm.audio = it }
    Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Big("Видео из галереи (${vm.videos.size})") { pickV.launch("video/*") }
        Big(if (vm.audio == null) "Выбрать музыку" else "Музыка выбрана ✓") { pickA.launch("audio/*") }
        Text("Тема монтажа")
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Themes.all.forEach { t -> FilterChip(vm.theme === t, { vm.theme = t; vm.build() }, { Text(t.name) }) }
        }
        Big("Анализ и сборка под музыку", !vm.busy) { vm.analyze() }
        Big("Пересобрать", !vm.busy && vm.clips.isNotEmpty()) { vm.reroll() }
        vm.beats?.let { Text("BPM %.1f • битов %d • дроп на %.1f с • тема %s".format(it.bpm, it.beats.size, it.drop, vm.used)) }
    }
}

@Composable fun TimelineTab(vm: Vm) {
    val bs = vm.beats
    LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        itemsIndexed(vm.clips) { i, c ->
            Card(Modifier.fillMaxWidth()) {
                Row(Modifier.padding(8.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("#${i + 1}  ${"%.1f".format(c.lenMs / 1000f)} с  (из %.1f с)".format(c.startMs / 1000f))
                        if (bs != null) Text("≈ ${"%.1f".format(c.lenMs / 1000f / (60f / bs.bpm.toFloat()))} бит", color = Color.Gray)
                    }
                    TextButton({ vm.cycleFx(i) }) { Text(c.fx.type.name) }
                    IconButton({ vm.delete(i) }) { Icon(Icons.Default.Delete, "Удалить", tint = Neon) }
                }
            }
        }
    }
}

@Composable fun FxTab(vm: Vm) {
    val g = vm.grade
    Column(Modifier.verticalScroll(rememberScrollState())) {
        Text("Цветовые пресеты")
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Grade.presets.forEach { (n, p) -> FilterChip(g == p, { vm.grade = p }, { Text(n) }) }
        }
        Text("Экспозиция"); Slider(g.exp, { vm.grade = g.copy(exp = it) }, valueRange = -0.3f..0.3f)
        Text("Контраст"); Slider(g.con, { vm.grade = g.copy(con = it) }, valueRange = 0.6f..1.6f)
        Text("Насыщенность"); Slider(g.sat, { vm.grade = g.copy(sat = it) }, valueRange = 0f..2f)
        Text("Тип эффекта на каждый клип меняется на вкладке «Таймлайн».", color = Color.Gray)
    }
}

@Composable fun ExportTab(vm: Vm) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Ratio.values().forEach { r -> FilterChip(vm.ratio == r, { vm.ratio = r }, { Text(r.label) }) }
        }
        Big("Экспорт в MP4", !vm.busy && vm.clips.isNotEmpty()) { vm.export() }
    }
}
