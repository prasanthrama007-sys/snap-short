package com.snapshort.editor

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.snapshort.editor.editor.EditorViewModel
import com.snapshort.editor.ui.EditorScreen
import com.snapshort.editor.ui.HomeScreen
import com.snapshort.editor.ui.UpdateDialog
import com.snapshort.editor.ui.theme.SnapShortTheme

class MainActivity : ComponentActivity() {

    private val viewModel: EditorViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) handleShareIntent(intent)
        setContent {
            SnapShortTheme {
                val project by viewModel.project.collectAsState()
                val update by viewModel.update.collectAsState()

                LaunchedEffect(Unit) { viewModel.checkForUpdate(silent = true) }

                if (project.clips.isEmpty()) {
                    HomeScreen(viewModel)
                } else {
                    BackHandler { viewModel.newProject() }
                    EditorScreen(viewModel)
                }
                UpdateDialog(
                    state = update,
                    onDownload = viewModel::downloadUpdate,
                    onInstall = viewModel::installUpdate,
                    onDismiss = viewModel::dismissUpdate,
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleShareIntent(intent)
    }

    /** Lets other apps (Gallery, Files) "Share" a video straight into the editor. */
    private fun handleShareIntent(intent: Intent?) {
        if (intent?.action != Intent.ACTION_SEND) return
        val uri: Uri? = if (Build.VERSION.SDK_INT >= 33) {
            intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(Intent.EXTRA_STREAM)
        }
        uri?.let { viewModel.addClips(listOf(it)) }
    }
}
