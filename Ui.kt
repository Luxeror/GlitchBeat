package com.glitchbeat

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.delay
import kotlin.math.max

val Neon = Color(0xFFFF1744)
private val Ink2 = Color(0xFF141414)
private val Ink3 = Color(0xFF1E1E1E)
private val Dim = Color(0xFF9E9E9E)

// ───────────────────────── вспомогательное ─────────────────────────

fun FxType.title() = when (this) {
    FxType.NONE -> "Без эффекта"; FxType.GLITCH -> "Глитч"; FxType.PUNCH -> "Панч"
    FxType.FLASH -> "Вспышка"; FxType.INVERT -> "Инверсия"; FxType.VHS -> "VHS"
}

fun FxType.color() = when (this) {
    FxType.NONE -> Color(0xFF3A3A3A); FxType.GLITCH -> Neon; FxType.PUNCH -> Color(0xFFFF9100)
    FxType.FLASH -> Color(0xFFFFEB3B); FxType.INVERT -> Color(0xFF40C4FF); FxType.VHS -> Color(0xFF69F0AE)
}

fun fmt(ms: Long): String { val s = ms / 1000; return "%d:%02d".format(s / 60, s % 60) }

/** То же преобразование цвета, что и в шейдере (контраст/экспозиция/тон → насыщенность), для карточек. */
fun Grade.toMatrix(): ColorMatrix {
    val ct = floatArrayOf(con * r, con * g, con * b)
    val k = 0.5f - 0.5f * con + exp
    val t = floatArrayOf(k * r, k * g, k * b)
    val lr = 0.299f; val lg = 0.587f; val lb = 0.114f; val s = sat
    val sm = arrayOf(
        floatArrayOf(lr * (1 - s) + s, lg * (1 - s), lb * (1 - s)),
        floatArrayOf(lr * (1 - s), lg * (1 - s) + s, lb * (1 - s)),
        floatArrayOf(lr * (1 - s), lg * (1 - s), lb * (1 - s) + s))
    val m = FloatArray(20)
    for (i in 0..2) {
        for (j in 0..2) m[i * 5 + j] = sm[i][j] * ct[j]
        m[i * 5 + 4] = (sm[i][0] * t[0] + sm[i][1] * t[1] + sm[i][2] * t[2]) * 255f
    }
    m[18] = 1f
    return ColorMatrix(m)
}

@Composable
fun Thumb(uri: Uri, ms: Long, modifier: Modifier = Modifier, grade: Grade? = null) {
    val ctx = LocalContext.current
    val bmp by produceState<ImageBitmap?>(null, uri, ms) { value = Thumbs.get(ctx, uri, ms) }
    val cf = remember(grade) { grade?.let { ColorFilter.colorMatrix(it.toMatrix()) } }
    Box(modifier.background(Ink3)) {
        bmp?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, colorFilter = cf) }
    }
}

@Composable
fun Big(text: String, enabled: Boolean = true, onClick: () -> Unit) =
    Button(onClick, Modifier.fillMaxWidth().height(56.dp), enabled = enabled,
        colors = ButtonDefaults.buttonColors(containerColor = Neon, contentColor = Color.White,
            disabledContainerColor = Color(0xFF2A2A2A), disabledContentColor = Color(0xFF6E6E6E))) {
        Text(text, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
    }

// ───────────────────────── корень ─────────────────────────

@Composable
fun App(vm: Vm) {
    // тикер предпросмотра: подтягивает видео к музыке и обновляет таймлайн
    LaunchedEffect(Unit) {
        while (true) { vm.preview.tick(); delay(if (vm.preview.playing) 16 else 120) }
    }
    BackHandler(enabled = vm.screen == Screen.EDITOR && !vm.busy) { vm.preview.pause(); vm.screen = Screen.HOME }

    Box(Modifier.fillMaxSize()) {
        when (vm.screen) { Screen.HOME -> HomeScreen(vm); Screen.EDITOR -> EditorScreen(vm) }
        if (vm.busy) BusyOverlay(vm)
        if (vm.exportPhase != 0) ExportDialog(vm)
    }
}

@Composable
private fun BusyOverlay(vm: Vm) {
    Box(Modifier.fillMaxSize().background(Color(0xE6000000)).pointerInput(Unit) {}, contentAlignment = Alignment.Center) {
        Column(Modifier.padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
            CircularProgressIndicator(color = Neon)
            Text(vm.status, fontSize = 16.sp)
            LinearProgressIndicator(progress = { vm.progress.coerceIn(0f, 1f) }, Modifier.fillMaxWidth(), color = Neon)
        }
    }
}

// ───────────────────────── главный экран ─────────────────────────

@Composable
private fun GlitchTitle(text: String) {
    // RGB-split заголовок: три слоя с горизонтальным сдвигом, как в шейдере
    Box {
        Text(text, fontSize = 40.sp, fontWeight = FontWeight.Black, color = Color(0xFF00E5FF).copy(alpha = 0.85f), modifier = Modifier.offset(x = (-2).dp))
        Text(text, fontSize = 40.sp, fontWeight = FontWeight.Black, color = Neon.copy(alpha = 0.9f), modifier = Modifier.offset(x = 2.dp))
        Text(text, fontSize = 40.sp, fontWeight = FontWeight.Black, color = Color.White)
    }
}

@Composable
private fun SourceCard(icon: ImageVector, title: String, subtitle: String, onClick: () -> Unit, content: @Composable ColumnScope.() -> Unit = {}) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Ink2).clickable(onClick = onClick).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Box(Modifier.size(44.dp).clip(CircleShape).background(Neon.copy(alpha = 0.15f)), contentAlignment = Alignment.Center) {
                Icon(icon, null, tint = Neon)
            }
            Column(Modifier.weight(1f)) {
                Text(title, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                Text(subtitle, color = Dim, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        content()
    }
}

@Composable
private fun HomeScreen(vm: Vm) {
    val pickV = rememberLauncherForActivityResult(ActivityResultContracts.GetMultipleContents()) { if (it.isNotEmpty()) vm.videos = it }
    val pickA = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { if (it != null) vm.setAudio(it) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 28.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)) {
        GlitchTitle("GlitchBeat")
        Text("Выбери видео и трек. Монтаж под ритм соберётся сам — потом можно посмотреть и поправить.", color = Dim, fontSize = 15.sp)
        Spacer(Modifier.height(4.dp))
        SourceCard(Icons.Default.VideoLibrary, "Видео",
            if (vm.videos.isEmpty()) "Выбрать из галереи" else "Выбрано: ${vm.videos.size}. Нажми, чтобы изменить",
            onClick = { pickV.launch("video/*") }) {
            if (vm.videos.isNotEmpty()) LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(vm.videos) { Thumb(it, 0L, Modifier.size(64.dp).clip(RoundedCornerShape(10.dp))) }
            }
        }
        SourceCard(Icons.Default.MusicNote, "Музыка",
            if (vm.audio == null) "Выбрать трек" else vm.audioName.ifEmpty { "Трек выбран" },
            onClick = { pickA.launch("audio/*") })
        if (vm.status.isNotEmpty()) Text(vm.status, color = Neon)
        Spacer(Modifier.height(4.dp))
        Big("Создать монтаж", vm.videos.isNotEmpty() && vm.audio != null && !vm.busy) { vm.create() }
        Text("Анализ трека и видео занимает 10–40 секунд.", color = Dim, fontSize = 12.sp)
    }
}

// ───────────────────────── редактор ─────────────────────────

private enum class EditTab(val label: String, val icon: ImageVector) {
    THEMES("Темы", Icons.Default.AutoAwesome),
    CLIPS("Клипы", Icons.Default.Movie),
    MUSIC("Музыка", Icons.Default.MusicNote),
    FORMAT("Формат", Icons.Default.AspectRatio),
    COLOR("Цвет", Icons.Default.Palette)
}

@Composable
private fun EditorScreen(vm: Vm) {
    var tab by remember { mutableStateOf<EditTab?>(EditTab.THEMES) }
    Column(Modifier.fillMaxSize()) {
        // верхняя панель
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton({ vm.preview.pause(); vm.screen = Screen.HOME }) { Icon(Icons.Default.Close, "Закрыть") }
            Text("GlitchBeat", Modifier.weight(1f), fontWeight = FontWeight.Bold, fontSize = 18.sp)
            Button({ vm.export() }, colors = ButtonDefaults.buttonColors(containerColor = Neon, contentColor = Color.White),
                contentPadding = PaddingValues(horizontal = 16.dp)) {
                Icon(Icons.Default.FileDownload, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Экспорт")
            }
            Spacer(Modifier.width(8.dp))
        }
        if (vm.status.isNotEmpty() && !vm.busy) Text(vm.status, color = Neon, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 16.dp))

        // предпросмотр в выбранном формате
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)) {
            val ar = vm.ratio.w / vm.ratio.h.toFloat()
            val w = minOf(maxWidth, maxHeight * ar)
            Box(Modifier.align(Alignment.Center).size(w, w / ar)) { PreviewSurface(vm) }
        }

        TimelineBar(vm)

        // панель вкладки (повторный тап по вкладке сворачивает её — больше места под превью)
        tab?.let { t ->
            Box(Modifier.fillMaxWidth().height(214.dp).background(Ink2).padding(vertical = 10.dp)) {
                when (t) {
                    EditTab.THEMES -> ThemesPanel(vm)
                    EditTab.CLIPS -> ClipsPanel(vm)
                    EditTab.MUSIC -> MusicPanel(vm)
                    EditTab.FORMAT -> FormatPanel(vm)
                    EditTab.COLOR -> ColorPanel(vm)
                }
            }
        }
        Row(Modifier.fillMaxWidth().background(Color(0xFF0F0F0F))) {
            EditTab.values().forEach { t ->
                val sel = tab == t
                val c = if (sel) Neon else Dim
                Column(Modifier.weight(1f).clickable { tab = if (sel) null else t }.padding(vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(t.icon, t.label, tint = c, modifier = Modifier.size(22.dp))
                    Text(t.label, color = c, fontSize = 11.sp)
                }
            }
        }
    }
}

@Composable
private fun PreviewSurface(vm: Vm) {
    val p = vm.preview
    val accent = Color(Themes.all.firstOrNull { it.name == vm.used }?.accent ?: 0xFFFF1744)
    Box(Modifier.fillMaxSize().clip(RoundedCornerShape(14.dp)).background(Color.Black)) {
        AndroidView(
            factory = { c ->
                PlayerView(c).apply {
                    useController = false
                    resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FILL
                    player = p.video
                }
            },
            onRelease = { it.player = null },
            modifier = Modifier.fillMaxSize())
        // слой для тапа (play/pause)
        Box(Modifier.fillMaxSize().clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { p.toggle() })
        if (!p.playing) {
            Icon(Icons.Default.PlayArrow, "Играть", tint = Color.White,
                modifier = Modifier.align(Alignment.Center).size(76.dp).background(Color(0x66000000), CircleShape).padding(14.dp))
        }
        Row(Modifier.align(Alignment.TopStart).padding(10.dp).background(Color(0x99000000), RoundedCornerShape(50)).padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(8.dp).background(accent, CircleShape)); Spacer(Modifier.width(6.dp))
            Text(vm.used, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        }
        val cur = p.indexAt(p.posMs)
        if (cur >= 0) {
            Text("${cur + 1}/${vm.clips.size}  ${vm.clips.getOrNull(cur)?.fx?.type?.title() ?: ""}", fontSize = 12.sp,
                modifier = Modifier.align(Alignment.BottomStart).padding(10.dp).background(Color(0x99000000), RoundedCornerShape(50)).padding(horizontal = 10.dp, vertical = 4.dp))
        }
    }
}

@Composable
private fun TimelineBar(vm: Vm) {
    val p = vm.preview
    val total = max(1L, p.totalMs)
    val beatsSec = vm.beats?.beats ?: emptyList()
    val downs = vm.beats?.down ?: emptyList()
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton({ p.toggle() }) { Icon(if (p.playing) Icons.Default.Pause else Icons.Default.PlayArrow, "Play/Pause") }
            Text("${fmt(p.posMs)} / ${fmt(p.totalMs)}", fontSize = 13.sp, color = Dim)
            Spacer(Modifier.weight(1f))
            vm.beats?.let { Text("%.0f BPM".format(it.bpm), fontSize = 13.sp, color = Dim) }
            Spacer(Modifier.width(4.dp))
        }
        Canvas(Modifier.fillMaxWidth().height(40.dp)
            .pointerInput(total) { detectTapGestures { o -> p.seek((o.x / size.width * total).toLong()) } }
            .pointerInput(total) {
                detectHorizontalDragGestures { change, _ ->
                    change.consume()
                    p.seek(((change.position.x / size.width).coerceIn(0f, 1f) * total).toLong())
                }
            }) {
            val top = 10.dp.toPx(); val h = size.height - top - 2.dp.toPx()
            // доли и сильные доли (бит) — видно, что склейки попадают в ритм
            beatsSec.forEach { t ->
                val x = size.width * (t * 1000 / total).toFloat()
                if (x <= size.width) drawCircle(Color(0x44FFFFFF), 1.5.dp.toPx(), Offset(x, 4.dp.toPx()))
            }
            downs.forEach { t ->
                val x = size.width * (t * 1000 / total).toFloat()
                if (x <= size.width) drawCircle(Color(0xAAFFFFFF), 2.5.dp.toPx(), Offset(x, 4.dp.toPx()))
            }
            // клипы, цвет = эффект
            var x = 0f
            val cur = p.indexAt(p.posMs)
            vm.clips.forEachIndexed { i, c ->
                val w = size.width * c.lenMs / total
                val col = c.fx.type.color().copy(alpha = if (i == cur) 1f else 0.55f)
                drawRoundRect(col, Offset(x + 1f, top), Size(max(1f, w - 2f), h), CornerRadius(4.dp.toPx()))
                if (i == vm.selected) drawRoundRect(Color.White, Offset(x + 1f, top), Size(max(1f, w - 2f), h), CornerRadius(4.dp.toPx()), style = Stroke(2.dp.toPx()))
                x += w
            }
            val px = size.width * p.posMs / total
            drawRect(Color.White, Offset(px - 1.5f, 6.dp.toPx()), Size(3f, size.height - 6.dp.toPx()))
        }
    }
}

// ───────────────────────── панели ─────────────────────────

@Composable
private fun ThemesPanel(vm: Vm) {
    val cand = remember(vm.cands) { vm.cands.maxByOrNull { it.score } }
    val autoGrade = vm.beats?.let { Themes.auto(it).grade } ?: Grade()
    val header = if (vm.theme.name == "Авто") "Авто → ${vm.used}" else "${vm.theme.name} — ${vm.theme.desc}"
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(header, fontSize = 12.sp, color = Dim, modifier = Modifier.padding(horizontal = 12.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
        LazyRow(contentPadding = PaddingValues(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            items(Themes.all) { t ->
                ThemeCard(t, t === vm.theme, cand, if (t.name == "Авто") autoGrade else t.grade) { vm.pickTheme(t) }
            }
        }
        Row(Modifier.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Секунд", color = Dim, fontSize = 12.sp)
            listOf(15, 30, 45, 60).forEach { s -> FilterChip(vm.maxSec == s, { vm.setLength(s) }, { Text("$s") }) }
            Spacer(Modifier.weight(1f))
            IconButton({ vm.reroll() }) { Icon(Icons.Default.Shuffle, "Пересобрать", tint = Neon) }
        }
    }
}

@Composable
private fun ThemeCard(t: Theme, selected: Boolean, cand: Cand?, grade: Grade, onClick: () -> Unit) {
    val accent = Color(t.accent)
    Box(Modifier.size(84.dp, 118.dp).clip(RoundedCornerShape(12.dp))
        .border(if (selected) 2.dp else 0.dp, if (selected) accent else Color.Transparent, RoundedCornerShape(12.dp))
        .clickable(onClick = onClick)) {
        if (cand != null) Thumb(cand.uri, (cand.t * 1000).toLong(), Modifier.fillMaxSize(), grade)
        else Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(accent.copy(alpha = 0.5f), Ink3))))
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xCC000000)), startY = 120f)))
        Box(Modifier.align(Alignment.TopEnd).padding(6.dp).size(8.dp).background(accent, CircleShape))
        Text(t.name, Modifier.align(Alignment.BottomStart).padding(8.dp), fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 2, lineHeight = 14.sp)
    }
}

@Composable
private fun ClipsPanel(vm: Vm) {
    val cur = vm.preview.indexAt(vm.preview.posMs)
    val state = rememberLazyListState()
    LaunchedEffect(vm.selected) { if (vm.selected >= 0) state.animateScrollToItem(max(0, vm.selected - 1)) }
    Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        LazyRow(state = state, contentPadding = PaddingValues(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            itemsIndexed(vm.clips) { i, c ->
                val sel = i == vm.selected
                Box(Modifier.size(78.dp).clip(RoundedCornerShape(10.dp))
                    .border(if (sel) 2.dp else 0.dp, if (sel) Color.White else Color.Transparent, RoundedCornerShape(10.dp))
                    .clickable { vm.select(i) }) {
                    Thumb(c.uri, c.startMs, Modifier.fillMaxSize(), vm.grade)
                    Text("${i + 1}", Modifier.align(Alignment.TopStart).padding(5.dp).background(Color(0x99000000), RoundedCornerShape(6.dp)).padding(horizontal = 5.dp),
                        fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    Text("%.1f".format(c.lenMs / 1000f), Modifier.align(Alignment.TopEnd).padding(5.dp), fontSize = 10.sp, color = Color.White)
                    Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(5.dp).background(c.fx.type.color().copy(alpha = if (i == cur) 1f else 0.8f)))
                }
            }
        }
        val i = vm.selected
        val c = vm.clips.getOrNull(i)
        if (c == null) {
            Text("Нажми на клип — можно сменить эффект, момент или удалить его.", color = Dim, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 12.dp))
        } else {
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FxType.values().forEach { ft -> FilterChip(c.fx.type == ft, { vm.setFx(i, ft) }, { Text(ft.title()) }) }
            }
            if (c.fx.type != FxType.NONE) {
                Row(Modifier.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Сила", color = Dim, fontSize = 12.sp, modifier = Modifier.width(48.dp))
                    Slider(c.fx.strength, { vm.setStrength(i, it) }, Modifier.weight(1f), valueRange = 0.2f..1f,
                        colors = SliderDefaults.colors(thumbColor = Neon, activeTrackColor = Neon))
                }
            }
            Row(Modifier.padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton({ vm.move(i, -1) }, enabled = i > 0) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Левее") }
                IconButton({ vm.move(i, 1) }, enabled = i < vm.clips.size - 1) { Icon(Icons.AutoMirrored.Filled.ArrowForward, "Правее") }
                TextButton({ vm.reshoot(i) }) { Icon(Icons.Default.Shuffle, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Другой момент") }
                Spacer(Modifier.weight(1f))
                TextButton({ vm.delete(i) }, enabled = vm.clips.size > 1) {
                    Icon(Icons.Default.Delete, null, Modifier.size(18.dp), tint = Neon); Spacer(Modifier.width(6.dp)); Text("Удалить", color = Neon)
                }
            }
        }
    }
}

@Composable
private fun MusicPanel(vm: Vm) {
    val pickA = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { if (it != null) vm.changeMusic(it) }
    Column(Modifier.padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(Icons.Default.MusicNote, null, tint = Neon)
            Text(vm.audioName.ifEmpty { "Трек" }, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        vm.beats?.let { Text("%.0f BPM, %d битов, дроп на %.1f с".format(it.bpm, it.beats.size, it.drop), color = Dim, fontSize = 13.sp) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton({ pickA.launch("audio/*") }) { Text("Сменить трек") }
            OutlinedButton({ vm.beats?.let { vm.preview.seek((it.drop * 1000).toLong() - 1500); vm.preview.play() } }) { Text("К дропу") }
        }
    }
}

@Composable
private fun FormatPanel(vm: Vm) {
    val pickV = rememberLauncherForActivityResult(ActivityResultContracts.GetMultipleContents()) { vm.addVideos(it) }
    Column(Modifier.padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Ratio.values().forEach { r -> FilterChip(vm.ratio == r, { vm.changeRatio(r) }, { Text(r.label) }) }
        }
        Text("Исходников: ${vm.videos.size}", color = Dim, fontSize = 13.sp)
        OutlinedButton({ pickV.launch("video/*") }) { Icon(Icons.Default.VideoLibrary, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text("Добавить видео") }
    }
}

@Composable
private fun ColorPanel(vm: Vm) {
    val g = vm.grade
    @Composable fun row(label: String, v: Float, range: ClosedFloatingPointRange<Float>, set: (Float) -> Unit) =
        Row(Modifier.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(label, color = Dim, fontSize = 12.sp, modifier = Modifier.width(96.dp))
            Slider(v, set, Modifier.weight(1f), valueRange = range, colors = SliderDefaults.colors(thumbColor = Neon, activeTrackColor = Neon))
        }
    Column(Modifier.verticalScroll(rememberScrollState())) {
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Grade.presets.forEach { (n, p) -> FilterChip(g == p, { vm.setGrade(p) }, { Text(n) }) }
        }
        row("Экспозиция", g.exp, -0.3f..0.3f) { vm.setGrade(g.copy(exp = it)) }
        row("Контраст", g.con, 0.6f..1.6f) { vm.setGrade(g.copy(con = it)) }
        row("Насыщенность", g.sat, 0f..2f) { vm.setGrade(g.copy(sat = it)) }
    }
}

// ───────────────────────── экспорт ─────────────────────────

@Composable
private fun ExportDialog(vm: Vm) {
    val ctx = LocalContext.current
    val phase = vm.exportPhase
    AlertDialog(
        onDismissRequest = {},
        containerColor = Ink2,
        title = { Text(when (phase) { 1 -> "Рендерю видео…"; 2 -> "Готово"; else -> "Не получилось" }) },
        text = {
            when (phase) {
                1 -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    LinearProgressIndicator(progress = { vm.exportProgress.coerceIn(0f, 1f) }, Modifier.fillMaxWidth(), color = Neon)
                    Text("${(vm.exportProgress * 100).toInt()}%", color = Dim)
                }
                2 -> Text("Сохранено в Movies/GlitchBeat. Можно отправить сразу.")
                else -> Text(vm.exportMsg)
            }
        },
        confirmButton = {
            if (phase == 2) TextButton({
                vm.exportUri?.let { u ->
                    val i = Intent(Intent.ACTION_SEND).apply {
                        type = "video/mp4"; putExtra(Intent.EXTRA_STREAM, u); addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    ctx.startActivity(Intent.createChooser(i, "Поделиться"))
                }
            }) { Text("Поделиться", color = Neon) }
        },
        dismissButton = {
            if (phase == 1) TextButton({ vm.cancelExport() }) { Text("Отмена") }
            else TextButton({ vm.exportPhase = 0 }) { Text("Закрыть") }
        })
}
