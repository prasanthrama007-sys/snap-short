package com.snapshort.editor.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.snapshort.editor.BuildConfig
import com.snapshort.editor.editor.EditorViewModel
import com.snapshort.editor.editor.UpdateState
import com.snapshort.editor.ui.theme.Brand
import com.snapshort.editor.ui.theme.BrandOrange

@Composable
fun HomeScreen(viewModel: EditorViewModel) {
    val update by viewModel.update.collectAsState()
    val picker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia(maxItems = 20),
    ) { uris -> viewModel.addClips(uris) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Brush.linearGradient(listOf(Brand, BrandOrange))),
                contentAlignment = Alignment.Center,
            ) { Text("▶", color = MaterialTheme.colorScheme.onPrimary, fontSize = 20.sp) }
            Spacer(Modifier.width(12.dp))
            Column {
                Text("SnapShort", fontSize = 26.sp, fontWeight = FontWeight.Bold)
                Text("Shorts editor · v${BuildConfig.VERSION_NAME}", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
            }
        }
        Spacer(Modifier.height(28.dp))

        Surface(
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surface,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(Modifier.padding(20.dp)) {
                Text("Start a new Short", fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(6.dp))
                Text(
                    "Pick one or more videos. They are joined in order and framed for 9:16 by default.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(16.dp))
                Button(
                    onClick = {
                        picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
                    },
                    modifier = Modifier.fillMaxWidth().height(52.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Brand),
                ) {
                    Icon(Icons.Default.Add, null)
                    Spacer(Modifier.width(8.dp))
                    Text("Choose videos", fontSize = 16.sp)
                }
            }
        }

        Spacer(Modifier.height(24.dp))
        Text("What you can do", fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
        Spacer(Modifier.height(10.dp))
        Feature(Icons.Default.AspectRatio, "9 aspect ratios", "9:16, 1:1, 4:5, 16:9 and more, with fill, fit and reframe")
        Feature(Icons.Default.ContentCut, "Trim, split and join", "Multi-clip timeline with reorder and duplicate")
        Feature(Icons.Default.Speed, "Speed control", "0.25x slow motion up to 4x fast forward")
        Feature(Icons.Default.AutoAwesome, "Filters and adjust", "10 looks plus brightness, contrast, saturation, hue")
        Feature(Icons.Default.TextFields, "Text and stickers", "Timed captions and emoji stickers anywhere on screen")
        Feature(Icons.Default.MusicNote, "Music", "Background track with separate volume for the original sound")

        Spacer(Modifier.height(20.dp))
        val updateLabel = when (val u = update) {
            UpdateState.Checking -> "Checking for updates…"
            UpdateState.UpToDate -> "You have the latest version"
            is UpdateState.Available -> "Update ${u.release.tag} available"
            is UpdateState.Failed -> "Update check failed: ${u.message}"
            else -> "Check for updates"
        }
        OutlinedButton(
            onClick = { viewModel.checkForUpdate(silent = false) },
            modifier = Modifier.fillMaxWidth(),
        ) {
            Icon(Icons.Default.SystemUpdate, null)
            Spacer(Modifier.width(8.dp))
            Text(updateLabel)
        }
    }
}

@Composable
private fun Feature(icon: ImageVector, title: String, subtitle: String) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Start,
    ) {
        Box(
            Modifier.size(40.dp).clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center,
        ) { Icon(icon, null, tint = BrandOrange) }
        Spacer(Modifier.width(12.dp))
        Column {
            Text(title, fontWeight = FontWeight.Medium)
            Text(subtitle, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
        }
    }
}
