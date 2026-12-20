package com.snapshort.editor.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.Crop
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.EmojiEmotions
import androidx.compose.material.icons.filled.Flip
import androidx.compose.material.icons.filled.HighQuality
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.RotateRight
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.snapshort.editor.editor.EditorViewModel
import com.snapshort.editor.model.Adjustments
import com.snapshort.editor.model.AspectRatioPreset
import com.snapshort.editor.model.Clip
import com.snapshort.editor.model.ExportQuality
import com.snapshort.editor.model.FilterPreset
import com.snapshort.editor.model.FitMode
import com.snapshort.editor.model.Framing
import com.snapshort.editor.model.Project
import com.snapshort.editor.model.TextItem
import com.snapshort.editor.ui.theme.Brand
import kotlin.math.roundToInt

enum class Tool(val label: String, val icon: ImageVector) {
    RATIO("Ratio", Icons.Default.AspectRatio),
    FRAME("Frame", Icons.Default.Crop),
    TRIM("Trim", Icons.Default.ContentCut),
    SPEED("Speed", Icons.Default.Speed),
    FILTERS("Filters", Icons.Default.AutoAwesome),
    ADJUST("Adjust", Icons.Default.Tune),
    TEXT("Text", Icons.Default.TextFields),
    STICKERS("Stickers", Icons.Default.EmojiEmotions),
    AUDIO("Audio", Icons.Default.MusicNote),
    QUALITY("Quality", Icons.Default.HighQuality),
}

@Composable
fun ToolPanel(
    tool: Tool,
    project: Project,
    selectedClip: Clip?,
    viewModel: EditorViewModel,
    onPickMusic: () -> Unit,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        when (tool) {
            Tool.RATIO -> RatioPanel(project, viewModel)
            Tool.FRAME -> FramePanel(project, viewModel)
            Tool.TRIM -> selectedClip?.let { TrimPanel(it, viewModel) }
            Tool.SPEED -> selectedClip?.let { SpeedPanel(it, viewModel) }
            Tool.FILTERS -> FiltersPanel(project, viewModel)
            Tool.ADJUST -> AdjustPanel(project, viewModel)
            Tool.TEXT -> TextPanel(project, viewModel)
            Tool.STICKERS -> StickerPanel(project, viewModel)
            Tool.AUDIO -> AudioPanel(project, viewModel, onPickMusic)
            Tool.QUALITY -> QualityPanel(project, viewModel)
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(text, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, modifier = Modifier.padding(bottom = 6.dp))
}

@Composable
private fun LabeledSlider(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    display: String,
    onChange: (Float) -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, fontSize = 13.sp, modifier = Modifier.width(84.dp))
        Slider(
            value = value,
            onValueChange = onChange,
            valueRange = range,
            modifier = Modifier.weight(1f),
            colors = SliderDefaults.colors(thumbColor = Brand, activeTrackColor = Brand),
        )
        Text(display, fontSize = 12.sp, modifier = Modifier.width(48.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

// ------------------------------------------------------------------ Ratio

@Composable
private fun RatioPanel(project: Project, vm: EditorViewModel) {
    SectionTitle("Aspect ratio")
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        AspectRatioPreset.entries.forEach { preset ->
            val selected = preset == project.aspect
            Column(
                Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (selected) MaterialTheme.colorScheme.surfaceVariant else Color.Transparent)
                    .border(1.dp, if (selected) Brand else MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(10.dp))
                    .clickable { vm.setAspect(preset) }
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                val boxW = if (preset.w == 0) 18f else 26f * preset.w / maxOf(preset.w, preset.h)
                val boxH = if (preset.h == 0) 18f else 26f * preset.h / maxOf(preset.w, preset.h)
                Box(
                    Modifier
                        .size(boxW.dp, boxH.dp)
                        .border(2.dp, if (selected) Brand else MaterialTheme.colorScheme.onSurfaceVariant, RoundedCornerShape(3.dp)),
                )
                Spacer(Modifier.height(4.dp))
                Text(preset.label, fontSize = 12.sp, fontWeight = FontWeight.Medium)
            }
        }
    }
    Spacer(Modifier.height(6.dp))
    Text(project.aspect.hint, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Spacer(Modifier.height(12.dp))
    SectionTitle("Fit")
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FitMode.entries.forEach { mode ->
            FilterChip(selected = mode == project.fitMode, onClick = { vm.setFitMode(mode) }, label = { Text(mode.label) })
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Show Shorts safe zone", modifier = Modifier.weight(1f), fontSize = 13.sp)
        Switch(checked = project.showSafeZone, onCheckedChange = { vm.toggleSafeZone() })
    }
}

// ------------------------------------------------------------------ Frame

@Composable
private fun FramePanel(project: Project, vm: EditorViewModel) {
    val f = project.framing
    SectionTitle("Reframe")
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = { vm.setFraming(f.copy(rotation = (f.rotation + 90) % 360)) }) {
            Icon(Icons.Default.RotateRight, null)
            Spacer(Modifier.width(4.dp))
            Text("Rotate ${f.rotation}°")
        }
        OutlinedButton(onClick = { vm.setFraming(f.copy(flipHorizontal = !f.flipHorizontal)) }) {
            Icon(Icons.Default.Flip, null)
            Spacer(Modifier.width(4.dp))
            Text("Mirror")
        }
        TextButton(onClick = { vm.setFraming(Framing()) }) { Text("Reset") }
    }
    if (project.fitMode != FitMode.FILL) {
        Text(
            "Zoom and pan work in Fill mode. Switch Fit to \"Fill (crop)\" in the Ratio tab.",
            fontSize = 12.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    LabeledSlider("Zoom", f.zoom, 1f..3f, "${"%.1f".format(f.zoom)}x") { vm.setFraming(f.copy(zoom = it)) }
    LabeledSlider("Left ↔ Right", f.panX, 0f..1f, "${(f.panX * 100).roundToInt()}%") { vm.setFraming(f.copy(panX = it)) }
    LabeledSlider("Up ↕ Down", f.panY, 0f..1f, "${(f.panY * 100).roundToInt()}%") { vm.setFraming(f.copy(panY = it)) }
}

// ------------------------------------------------------------------ Trim

@Composable
private fun TrimPanel(clip: Clip, vm: EditorViewModel) {
    var range by remember(clip.id, clip.trimStartMs, clip.trimEndMs) {
        mutableStateOf(clip.trimStartMs.toFloat()..clip.trimEndMs.toFloat())
    }
    SectionTitle("Trim · ${clip.name}")
    RangeSlider(
        value = range,
        onValueChange = { range = it },
        valueRange = 0f..clip.durationMs.toFloat(),
        onValueChangeFinished = { vm.setTrim(clip.id, range.start.toLong(), range.endInclusive.toLong()) },
        colors = SliderDefaults.colors(thumbColor = Brand, activeTrackColor = Brand),
    )
    Row {
        Text("Start ${formatMs(range.start.toLong())}", fontSize = 12.sp)
        Spacer(Modifier.weight(1f))
        Text("Length ${formatMs((range.endInclusive - range.start).toLong())}", fontSize = 12.sp)
        Spacer(Modifier.weight(1f))
        Text("End ${formatMs(range.endInclusive.toLong())}", fontSize = 12.sp)
    }
    Spacer(Modifier.height(10.dp))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        OutlinedButton(onClick = vm::splitAtPlayhead) {
            Icon(Icons.Default.ContentCut, null); Spacer(Modifier.width(4.dp)); Text("Split at playhead")
        }
        OutlinedButton(onClick = { vm.duplicateClip(clip.id) }) {
            Icon(Icons.Default.ContentCopy, null); Spacer(Modifier.width(4.dp)); Text("Duplicate")
        }
        OutlinedButton(onClick = { vm.moveClip(clip.id, -1) }) { Text("◀ Move") }
        OutlinedButton(onClick = { vm.moveClip(clip.id, 1) }) { Text("Move ▶") }
        OutlinedButton(onClick = { vm.removeClip(clip.id) }) {
            Icon(Icons.Default.Delete, null); Spacer(Modifier.width(4.dp)); Text("Delete")
        }
    }
}

// ------------------------------------------------------------------ Speed

private val speedPresets = listOf(0.25f, 0.5f, 0.75f, 1f, 1.5f, 2f, 3f, 4f)

@Composable
private fun SpeedPanel(clip: Clip, vm: EditorViewModel) {
    SectionTitle("Speed · ${clip.name}")
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        speedPresets.forEach { s ->
            FilterChip(selected = clip.speed == s, onClick = { vm.setSpeed(clip.id, s) }, label = { Text(formatSpeed(s)) })
        }
    }
    LabeledSlider("Custom", clip.speed, 0.25f..4f, "${"%.2f".format(clip.speed)}x") {
        vm.setSpeed(clip.id, (it * 20).roundToInt() / 20f)
    }
    Text(
        "Clip length after speed: ${formatMs(clip.outputDurationMs)}. Audio pitch is kept natural.",
        fontSize = 12.sp,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

// ------------------------------------------------------------------ Filters

private fun filterSwatch(f: FilterPreset): Color = when (f) {
    FilterPreset.NONE -> Color(0xFF808080)
    FilterPreset.VIVID -> Color(0xFFFF3D7F)
    FilterPreset.WARM -> Color(0xFFFF9A3D)
    FilterPreset.COOL -> Color(0xFF3DA9FF)
    FilterPreset.VINTAGE -> Color(0xFFB08A5A)
    FilterPreset.FADE -> Color(0xFFBFB5C9)
    FilterPreset.DRAMA -> Color(0xFF5A3D7F)
    FilterPreset.BW -> Color(0xFFDDDDDD)
    FilterPreset.NOIR -> Color(0xFF222222)
    FilterPreset.INVERT -> Color(0xFF00E5FF)
}

@Composable
private fun FiltersPanel(project: Project, vm: EditorViewModel) {
    SectionTitle("Filters")
    FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        FilterPreset.entries.forEach { f ->
            val selected = f == project.filter
            Column(
                Modifier.clickable { vm.setFilter(f) },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    Modifier
                        .size(48.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(filterSwatch(f))
                        .border(2.dp, if (selected) Brand else Color.Transparent, RoundedCornerShape(12.dp)),
                )
                Text(f.label, fontSize = 11.sp, color = if (selected) Brand else MaterialTheme.colorScheme.onSurface)
            }
        }
    }
}

// ------------------------------------------------------------------ Adjust

@Composable
private fun AdjustPanel(project: Project, vm: EditorViewModel) {
    val a = project.adjustments
    Row(verticalAlignment = Alignment.CenterVertically) {
        SectionTitle("Adjust")
        Spacer(Modifier.weight(1f))
        TextButton(onClick = { vm.setAdjustments(Adjustments()) }, enabled = !a.isDefault) { Text("Reset") }
    }
    LabeledSlider("Brightness", a.brightness, -0.5f..0.5f, "${(a.brightness * 200).roundToInt()}") {
        vm.setAdjustments(a.copy(brightness = it))
    }
    LabeledSlider("Contrast", a.contrast, -0.6f..0.6f, "${(a.contrast * 166).roundToInt()}") {
        vm.setAdjustments(a.copy(contrast = it))
    }
    LabeledSlider("Saturation", a.saturation, -100f..100f, "${a.saturation.roundToInt()}") {
        vm.setAdjustments(a.copy(saturation = it))
    }
    LabeledSlider("Hue", a.hue, -180f..180f, "${a.hue.roundToInt()}°") {
        vm.setAdjustments(a.copy(hue = it))
    }
}

// ------------------------------------------------------------------ Text & stickers

private val textColors = listOf(
    Color.White, Color.Black, Color(0xFFFFEB3B), Color(0xFFFF0050), Color(0xFF00E5FF), Color(0xFF76FF03), Color(0xFFFF7A00),
)
private val quickTexts = listOf("Wait for it…", "Part 1", "Subscribe for more!", "POV:", "Watch till the end", "Link in bio")

@Composable
private fun TextPanel(project: Project, vm: EditorViewModel) {
    var input by remember { mutableStateOf("") }
    var editingId by remember { mutableStateOf<String?>(null) }
    SectionTitle("Text")
    Row(verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(
            value = input,
            onValueChange = { input = it },
            placeholder = { Text("Type a caption") },
            singleLine = true,
            modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(8.dp))
        Button(
            onClick = {
                if (input.isNotBlank()) {
                    val item = TextItem(text = input.trim(), y = 0.3f)
                    vm.addText(item)
                    editingId = item.id
                    input = ""
                }
            },
            colors = ButtonDefaults.buttonColors(containerColor = Brand),
        ) { Text("Add") }
    }
    Spacer(Modifier.height(6.dp))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        quickTexts.forEach { q ->
            FilterChip(selected = false, onClick = {
                val item = TextItem(text = q, y = 0.25f)
                vm.addText(item)
                editingId = item.id
            }, label = { Text(q, fontSize = 12.sp) })
        }
    }
    TextItemList(project, project.texts.filterNot { it.isSticker }, editingId, { editingId = it }, vm)
}

private val stickers = listOf(
    "🔥", "😂", "😍", "🤯", "👀", "💯", "✨", "🎉", "❤️", "👍", "🙏", "😎",
    "😱", "🤔", "🥳", "💪", "👇", "👉", "⭐", "🚀", "🎵", "📌", "✅", "❌",
)

@Composable
private fun StickerPanel(project: Project, vm: EditorViewModel) {
    var editingId by remember { mutableStateOf<String?>(null) }
    SectionTitle("Stickers")
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        stickers.forEach { s ->
            Box(
                Modifier
                    .size(42.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .clickable {
                        val item = TextItem(text = s, isSticker = true, background = false, x = 0.75f, y = 0.4f)
                        vm.addText(item)
                        editingId = item.id
                    },
                contentAlignment = Alignment.Center,
            ) { Text(s, fontSize = 22.sp) }
        }
    }
    TextItemList(project, project.texts.filter { it.isSticker }, editingId, { editingId = it }, vm)
}

@Composable
private fun TextItemList(
    project: Project,
    items: List<TextItem>,
    editingId: String?,
    onEdit: (String?) -> Unit,
    vm: EditorViewModel,
) {
    if (items.isEmpty()) return
    Spacer(Modifier.height(10.dp))
    items.forEach { item ->
        val open = item.id == editingId
        Column(
            Modifier
                .fillMaxWidth()
                .padding(vertical = 4.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .padding(10.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable { onEdit(if (open) null else item.id) }) {
                Text(item.text, modifier = Modifier.weight(1f), fontWeight = FontWeight.Medium)
                Text(
                    if (item.endMs == Long.MAX_VALUE && item.startMs == 0L) "whole video"
                    else "${formatMs(item.startMs)}–${if (item.endMs == Long.MAX_VALUE) "end" else formatMs(item.endMs)}",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                TextButton(onClick = { vm.removeText(item.id) }) { Text("Remove") }
            }
            if (open) TextItemEditor(project, item, vm)
        }
    }
}

@Composable
private fun TextItemEditor(project: Project, item: TextItem, vm: EditorViewModel) {
    val total = project.totalDurationMs.toFloat().coerceAtLeast(1000f)
    LabeledSlider("Left ↔ Right", item.x, 0.05f..0.95f, "${(item.x * 100).roundToInt()}%") { vm.updateText(item.copy(x = it)) }
    LabeledSlider("Top ↕ Bottom", item.y, 0.05f..0.95f, "${(item.y * 100).roundToInt()}%") { vm.updateText(item.copy(y = it)) }
    LabeledSlider("Size", item.size, 0.4f..2.5f, "${"%.1f".format(item.size)}x") { vm.updateText(item.copy(size = it)) }
    var timing by remember(item.id) {
        mutableStateOf(item.startMs.toFloat().coerceAtMost(total)..item.endMs.coerceAtMost(total.toLong()).toFloat())
    }
    Text("Show from ${formatMs(timing.start.toLong())} to ${formatMs(timing.endInclusive.toLong())}", fontSize = 12.sp)
    RangeSlider(
        value = timing,
        onValueChange = { timing = it },
        valueRange = 0f..total,
        onValueChangeFinished = {
            val end = if (timing.endInclusive >= total - 50) Long.MAX_VALUE else timing.endInclusive.toLong()
            vm.updateText(item.copy(startMs = timing.start.toLong(), endMs = end))
        },
        colors = SliderDefaults.colors(thumbColor = Brand, activeTrackColor = Brand),
    )
    if (!item.isSticker) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            textColors.forEach { c ->
                Box(
                    Modifier
                        .size(26.dp)
                        .clip(CircleShape)
                        .background(c)
                        .border(2.dp, if (item.color == c.toArgb()) Brand else Color.Gray, CircleShape)
                        .clickable { vm.updateText(item.copy(color = c.toArgb())) },
                )
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Background box", modifier = Modifier.weight(1f), fontSize = 13.sp)
            Switch(checked = item.background, onCheckedChange = { vm.updateText(item.copy(background = it)) })
        }
    }
}

// ------------------------------------------------------------------ Audio

@Composable
private fun AudioPanel(project: Project, vm: EditorViewModel, onPickMusic: () -> Unit) {
    SectionTitle("Original sound")
    LabeledSlider(
        "Volume",
        project.originalVolume,
        0f..2f,
        if (project.originalVolume == 0f) "Muted" else "${(project.originalVolume * 100).roundToInt()}%",
    ) { vm.setOriginalVolume(if (it < 0.03f) 0f else it) }
    Spacer(Modifier.height(10.dp))
    SectionTitle("Background music")
    val music = project.music
    if (music == null) {
        OutlinedButton(onClick = onPickMusic) {
            Icon(Icons.Default.MusicNote, null); Spacer(Modifier.width(6.dp)); Text("Add music from device")
        }
    } else {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("🎵 ${music.name}", modifier = Modifier.weight(1f), maxLines = 1)
            TextButton(onClick = onPickMusic) { Text("Change") }
            TextButton(onClick = { vm.setMusic(null) }) { Text("Remove") }
        }
        LabeledSlider("Music vol.", music.volume, 0f..1.5f, "${(music.volume * 100).roundToInt()}%") { vm.setMusicVolume(it) }
        Text(
            "Music loops until the video ends. Tip: lower the original sound for a voice-over feel.",
            fontSize = 12.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

// ------------------------------------------------------------------ Quality

@Composable
private fun QualityPanel(project: Project, vm: EditorViewModel) {
    SectionTitle("Export quality")
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ExportQuality.entries.forEach { q ->
            FilterChip(selected = q == project.quality, onClick = { vm.setQuality(q) }, label = { Text(q.label) })
        }
    }
    val (w, h) = project.outputSize()
    Spacer(Modifier.height(8.dp))
    Text("Output: ${w}×$h · H.264 MP4 · AAC audio", fontSize = 13.sp)
    Text("Length: ${formatMs(project.totalDurationMs)}", fontSize = 13.sp)
    if (project.totalDurationMs > Project.SHORTS_MAX_MS) {
        Text(
            "Longer than 3 minutes: YouTube will publish this as a regular video, not a Short.",
            fontSize = 12.sp,
            color = Brand,
        )
    }
    if (project.aspect != AspectRatioPreset.SHORTS_9_16) {
        Text(
            "Tip: YouTube shows 9:16 and square videos up to 3 minutes in the Shorts feed.",
            fontSize = 12.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
