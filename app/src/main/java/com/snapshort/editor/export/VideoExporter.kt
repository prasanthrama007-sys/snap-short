package com.snapshort.editor.export

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import com.snapshort.editor.editor.EffectsBuilder
import com.snapshort.editor.model.Project
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Renders a [Project] to an H.264/AAC MP4 with Media3 Transformer. */
class VideoExporter(private val context: Context) {

    interface Callback {
        fun onProgress(percent: Int)
        fun onDone(file: File)
        fun onError(message: String)
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private var transformer: Transformer? = null
    private var progressPoller: Runnable? = null

    fun buildComposition(project: Project): Composition {
        val videoItems = project.clips.mapIndexed { index, clip ->
            val mediaItem = MediaItem.Builder()
                .setUri(clip.uri)
                .setClippingConfiguration(
                    MediaItem.ClippingConfiguration.Builder()
                        .setStartPositionMs(clip.trimStartMs)
                        .setEndPositionMs(clip.trimEndMs)
                        .build(),
                )
                .build()
            EditedMediaItem.Builder(mediaItem)
                .setRemoveAudio(project.originalVolume <= 0f)
                .setEffects(
                    Effects(
                        EffectsBuilder.audioProcessors(project, clip),
                        EffectsBuilder.videoEffects(project, index, includeSpeed = true),
                    ),
                )
                .build()
        }
        val sequences = mutableListOf(EditedMediaItemSequence(videoItems))

        project.music?.let { music ->
            val duck = if (project.duckMusic && project.voiceOvers.isNotEmpty()) 0.35f else 1f
            val musicItem = EditedMediaItem.Builder(MediaItem.fromUri(music.uri))
                .setRemoveVideo(true)
                .setEffects(Effects(listOf(EffectsBuilder.volumeProcessor(music.volume * duck)), emptyList()))
                .build()
            // Looping sequences repeat until the main (video) sequence ends.
            sequences += EditedMediaItemSequence(listOf(musicItem), /* isLooping= */ true)
        }

        // Each voice-over is its own audio sequence, delayed with a silent gap to its start time.
        val totalMs = project.totalDurationMs
        project.voiceOvers.filter { it.startMs < totalMs && File(it.path).exists() }.forEach { vo ->
            val endMs = minOf(vo.durationMs, totalMs - vo.startMs)
            val voiceItem = EditedMediaItem.Builder(
                MediaItem.Builder()
                    .setUri(Uri.fromFile(File(vo.path)))
                    .setClippingConfiguration(
                        MediaItem.ClippingConfiguration.Builder().setEndPositionMs(endMs).build(),
                    )
                    .build(),
            )
                .setRemoveVideo(true)
                .setEffects(Effects(listOf(EffectsBuilder.volumeProcessor(vo.volume)), emptyList()))
                .build()
            val builder = EditedMediaItemSequence.Builder()
            if (vo.startMs > 0) builder.addGap(vo.startMs * 1000)
            builder.addItem(voiceItem)
            sequences += builder.build()
        }

        return Composition.Builder(sequences)
            .experimentalSetForceAudioTrack(
                project.music != null || project.originalVolume > 0f || project.voiceOvers.isNotEmpty(),
            )
            .build()
    }

    fun start(project: Project, callback: Callback) {
        val outDir = File(context.cacheDir, "exports").apply { mkdirs() }
        outDir.listFiles()?.forEach { it.delete() }
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val outFile = File(outDir, "SnapShort_$stamp.mp4")

        val t = Transformer.Builder(context)
            .setVideoMimeType(MimeTypes.VIDEO_H264)
            .setAudioMimeType(MimeTypes.AUDIO_AAC)
            .addListener(object : Transformer.Listener {
                override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                    stopPolling()
                    callback.onProgress(100)
                    callback.onDone(outFile)
                }

                override fun onError(
                    composition: Composition,
                    exportResult: ExportResult,
                    exportException: ExportException,
                ) {
                    stopPolling()
                    callback.onError(exportException.message ?: "Export failed")
                }
            })
            .build()
        transformer = t
        try {
            t.start(buildComposition(project), outFile.absolutePath)
        } catch (e: Exception) {
            callback.onError(e.message ?: "Could not start export")
            return
        }

        val holder = ProgressHolder()
        progressPoller = object : Runnable {
            override fun run() {
                val tr = transformer ?: return
                if (tr.getProgress(holder) == Transformer.PROGRESS_STATE_AVAILABLE) {
                    callback.onProgress(holder.progress)
                }
                mainHandler.postDelayed(this, 300)
            }
        }.also { mainHandler.post(it) }
    }

    fun cancel() {
        stopPolling()
        transformer?.cancel()
        transformer = null
    }

    private fun stopPolling() {
        progressPoller?.let { mainHandler.removeCallbacks(it) }
        progressPoller = null
    }

    companion object {
        /** Copies the exported file into the shared Movies/SnapShort folder. */
        fun saveToGallery(context: Context, file: File): Uri? {
            val resolver = context.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, file.name)
                put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/SnapShort")
                    put(MediaStore.Video.Media.IS_PENDING, 1)
                }
            }
            val collection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            } else {
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI
            }
            val uri = resolver.insert(collection, values) ?: return null
            resolver.openOutputStream(uri)?.use { out -> file.inputStream().use { it.copyTo(out) } }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                values.clear()
                values.put(MediaStore.Video.Media.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
            }
            return uri
        }
    }
}
