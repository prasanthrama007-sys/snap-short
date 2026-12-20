package com.snapshort.editor.ui

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import com.snapshort.editor.editor.TaskState
import android.content.Context
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Upload
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.FileProvider
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.snapshort.editor.editor.EditorViewModel
import com.snapshort.editor.editor.ExportState
import com.snapshort.editor.model.AspectRatioPreset
import com.snapshort.editor.model.Project
import com.snapshort.editor.ui.theme.Brand
import java.io.File

@Composable
fun EditorScreen(viewModel: EditorViewModel) {
    val project by viewModel.project.collectAsState()
    val selectedId by viewModel.selectedClipId.collectAsState()
    val playback by viewModel.playback.collectAsState()
    val export by viewModel.export.collectAsState()
    var tool by remember { mutableStateOf(Tool.RATIO) }

    val addPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia(maxItems = 20),
    ) { uris -> viewModel.addClips(uris) }
    val musicPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { viewModel.setMusic(it) }
    }
    val task by viewModel.task.collectAsState()
    val micPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) viewModel.startRecording()
    }
    val context = LocalContext.current

    Column(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .systemBarsPadding(),
    ) {
        TopBar(
            project = project,
            onClose = viewModel::newProject,
            onExport = viewModel::startExport,
        )

        Box(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .background(Color.Black)
                .padding(8.dp),
            contentAlignment = Alignment.Center,
        ) {
            val (rw, rh) = project.outputRatio()
            val ratio = rw.toFloat() / rh
            Box(
                Modifier
                    .aspectRatio(ratio, matchHeightConstraintsFirst = ratio < 1.2f)
                    .clickable { viewModel.togglePlay() },
            ) {
                AndroidView(
                    factory = { ctx ->
                        PlayerView(ctx).apply {
                            useController = false
                            resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                            player = viewModel.player
                        }
                    },
                    modifier = Modifier.fillMaxSize(),
                )
                if (project.showSafeZone && project.aspect == AspectRatioPreset.SHORTS_9_16) {
                    SafeZoneOverlay(Modifier.fillMaxSize())
                }
                if (!playback.isPlaying) {
                    Icon(
                        Icons.Default.PlayArrow, null,
                        tint = Color.White.copy(alpha = 0.85f),
                        modifier = Modifier.align(Alignment.Center).size(64.dp),
                    )
                }
            }
        }

        PlayRow(project, playback.isPlaying, playback.clipIndex, playback.positionMs, viewModel::togglePlay)

        ClipStrip(
            project = project,
            selectedId = selectedId,
            playingIndex = playback.clipIndex,
            onSelect = viewModel::selectClip,
            onAdd = { addPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)) },
        )

        ToolTabs(selected = tool, onSelect = { tool = it })

        Surface(
            color = MaterialTheme.colorScheme.surface,
            modifier = Modifier.fillMaxWidth().height(250.dp),
        ) {
            ToolPanel(
                tool = tool,
                project = project,
                selectedClip = project.clips.firstOrNull { it.id == selectedId } ?: project.clips.firstOrNull(),
                viewModel = viewModel,
                onPickMusic = { musicPicker.launch(arrayOf("audio/*")) },
                onRecord = {
                    if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                        viewModel.startRecording()
                    } else {
                        micPermission.launch(Manifest.permission.RECORD_AUDIO)
                    }
                },
            )
        }
    }

    ExportDialog(
        state = export,
        onCancel = viewModel::cancelExport,
        onDismiss = viewModel::dismissExport,
    )
    TaskDialog(task, onCancel = viewModel::cancelTask, onDismiss = viewModel::dismissTask)
}

@Composable
private fun TaskDialog(state: TaskState, onCancel: () -> Unit, onDismiss: () -> Unit) {
    when (state) {
        is TaskState.Running -> AlertDialog(
            onDismissRequest = {},
            title = { Text(state.label) },
            text = {
                if (state.percent >= 0) {
                    LinearProgressIndicator(progress = { state.percent / 100f }, modifier = Modifier.fillMaxWidth(), color = Brand)
                } else {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = Brand)
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = onCancel) { Text("Cancel") } },
        )
        is TaskState.Done -> AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text("Done") },
            text = { Text(state.message) },
            confirmButton = { TextButton(onClick = onDismiss) { Text("OK") } },
        )
        is TaskState.Failed -> AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text("Couldn't finish") },
            text = { Text(state.message) },
            confirmButton = { TextButton(onClick = onDismiss) { Text("OK") } },
        )
        TaskState.Idle -> Unit
    }
}

@Composable
private fun TopBar(project: Project, onClose: () -> Unit, onExport: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onClose) { Icon(Icons.Default.Close, "Close project") }
        Column(Modifier.weight(1f)) {
            Text(project.name, fontWeight = FontWeight.Bold, fontSize = 18.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val total = project.totalDurationMs
            val over = total > Project.SHORTS_MAX_MS
            Text(
                "${formatMs(total)} · ${project.aspect.label}" + if (over) " · over 3:00 Shorts limit" else " · auto-saved",
                color = if (over) Brand else MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 12.sp,
            )
        }
        Button(
            onClick = onExport,
            colors = ButtonDefaults.buttonColors(containerColor = Brand),
            contentPadding = PaddingValues(horizontal = 16.dp),
        ) {
            Icon(Icons.Default.Upload, null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text("Export")
        }
    }
}

@Composable
private fun PlayRow(project: Project, isPlaying: Boolean, clipIndex: Int, positionMs: Long, onToggle: () -> Unit) {
    val before = project.clips.take(clipIndex).sumOf { it.outputDurationMs }
    val speed = project.clips.getOrNull(clipIndex)?.speed ?: 1f
    val global = before + (positionMs / speed).toLong()
    val total = project.totalDurationMs.coerceAtLeast(1)
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onToggle) {
                Icon(if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow, "Play or pause")
            }
            Text("${formatMs(global)} / ${formatMs(total)}", fontSize = 13.sp)
            Spacer(Modifier.weight(1f))
            Text(
                "Clip ${clipIndex + 1} of ${project.clips.size}",
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        LinearProgressIndicator(
            progress = { (global.toFloat() / total).coerceIn(0f, 1f) },
            modifier = Modifier.fillMaxWidth().height(3.dp),
            color = Brand,
        )
    }
}

@Composable
private fun ClipStrip(
    project: Project,
    selectedId: String?,
    playingIndex: Int,
    onSelect: (String) -> Unit,
    onAdd: () -> Unit,
) {
    LazyRow(
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        itemsIndexed(project.clips, key = { _, c -> c.id }) { index, clip ->
            val selected = clip.id == selectedId
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = if (index == playingIndex) MaterialTheme.colorScheme.surfaceVariant else MaterialTheme.colorScheme.surface,
                border = if (selected) BorderStroke(2.dp, Brand) else null,
                modifier = Modifier.width(110.dp).clickable { onSelect(clip.id) },
            ) {
                Column(Modifier.padding(8.dp)) {
                    Text("${index + 1}. ${clip.name}", maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 12.sp)
                    Text(
                        formatMs(clip.outputDurationMs) + if (clip.speed != 1f) " · ${formatSpeed(clip.speed)}" else "",
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        item {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
                modifier = Modifier.size(width = 52.dp, height = 46.dp).clickable(onClick = onAdd),
            ) {
                Box(contentAlignment = Alignment.Center) { Icon(Icons.Default.Add, "Add clips") }
            }
        }
    }
}

@Composable
private fun ToolTabs(selected: Tool, onSelect: (Tool) -> Unit) {
    LazyRow(
        contentPadding = PaddingValues(horizontal = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        itemsIndexed(Tool.entries) { _, t ->
            val active = t == selected
            Column(
                Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (active) MaterialTheme.colorScheme.surfaceVariant else Color.Transparent)
                    .clickable { onSelect(t) }
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(t.icon, null, tint = if (active) Brand else MaterialTheme.colorScheme.onSurfaceVariant)
                Text(t.label, fontSize = 11.sp, color = if (active) Brand else MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** Shades the areas YouTube's own buttons and captions cover on a Short. */
@Composable
private fun SafeZoneOverlay(modifier: Modifier) {
    Canvas(modifier) {
        val shade = Color(0x55FF0050)
        val w = size.width
        val h = size.height
        drawRect(shade, topLeft = Offset(0f, 0f), size = Size(w, h * 0.08f))
        drawRect(shade, topLeft = Offset(w * 0.84f, h * 0.38f), size = Size(w * 0.16f, h * 0.50f))
        drawRect(shade, topLeft = Offset(0f, h * 0.80f), size = Size(w * 0.84f, h * 0.20f))
        drawRect(
            Color(0x88FFFFFF),
            topLeft = Offset(w * 0.04f, h * 0.08f),
            size = Size(w * 0.80f, h * 0.72f),
            style = Stroke(width = 2f),
        )
    }
}

@Composable
private fun ExportDialog(state: ExportState, onCancel: () -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    when (state) {
        is ExportState.Running -> AlertDialog(
            onDismissRequest = {},
            title = { Text(if (state.parts > 1) "Exporting Short ${state.part} of ${state.parts}…" else "Exporting…") },
            text = {
                Column {
                    LinearProgressIndicator(progress = { state.percent / 100f }, modifier = Modifier.fillMaxWidth(), color = Brand)
                    Spacer(Modifier.height(8.dp))
                    Text("${state.percent}%  ·  keep the app open")
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = onCancel) { Text("Cancel") } },
        )
        is ExportState.Done -> AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text(if (state.count > 1) "${state.count} Shorts are ready" else "Your Short is ready") },
            text = {
                Text(
                    when {
                        state.count > 1 -> "All parts are saved to Movies/SnapShort. Share sends the last part."
                        state.savedUri != null -> "Saved to Movies/SnapShort in your gallery."
                        else -> "Export finished. Use Share to save or send it."
                    },
                )
            },
            confirmButton = {
                Row {
                    TextButton(onClick = { shareVideo(context, state.file, youtube = true) }) { Text("Upload to YouTube") }
                    TextButton(onClick = { shareVideo(context, state.file, youtube = false) }) { Text("Share") }
                }
            },
            dismissButton = { TextButton(onClick = onDismiss) { Text("Done") } },
        )
        is ExportState.Failed -> AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text("Export failed") },
            text = { Text(state.message) },
            confirmButton = { TextButton(onClick = onDismiss) { Text("OK") } },
        )
        ExportState.Idle -> Unit
    }
}

private fun shareVideo(context: Context, file: File, youtube: Boolean) {
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "video/mp4"
        putExtra(Intent.EXTRA_STREAM, uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    if (youtube) {
        try {
            context.startActivity(Intent(send).setPackage("com.google.android.youtube"))
            return
        } catch (_: ActivityNotFoundException) {
            // YouTube isn't installed; fall back to the share sheet.
        }
    }
    context.startActivity(Intent.createChooser(send, "Share your Short"))
}
