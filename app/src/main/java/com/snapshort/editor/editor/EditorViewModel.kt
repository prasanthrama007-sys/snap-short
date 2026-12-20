package com.snapshort.editor.editor

import android.app.Application
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.snapshort.editor.export.VideoExporter
import com.snapshort.editor.model.Adjustments
import com.snapshort.editor.model.AspectRatioPreset
import com.snapshort.editor.model.Clip
import com.snapshort.editor.model.ExportQuality
import com.snapshort.editor.model.FilterPreset
import com.snapshort.editor.model.FitMode
import com.snapshort.editor.model.Framing
import com.snapshort.editor.model.MusicTrack
import com.snapshort.editor.model.Project
import com.snapshort.editor.model.TextItem
import com.snapshort.editor.update.ReleaseInfo
import com.snapshort.editor.update.UpdateManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

sealed interface ExportState {
    data object Idle : ExportState
    data class Running(val percent: Int) : ExportState
    data class Done(val file: File, val savedUri: Uri?) : ExportState
    data class Failed(val message: String) : ExportState
}

sealed interface UpdateState {
    data object Idle : UpdateState
    data object Checking : UpdateState
    data object UpToDate : UpdateState
    data class Available(val release: ReleaseInfo) : UpdateState
    data class Downloading(val release: ReleaseInfo, val percent: Int) : UpdateState
    data class ReadyToInstall(val release: ReleaseInfo, val apk: File) : UpdateState
    data class Failed(val message: String) : UpdateState
}

data class PlaybackState(
    val isPlaying: Boolean = false,
    val clipIndex: Int = 0,
    val positionMs: Long = 0,
)

class EditorViewModel(app: Application) : AndroidViewModel(app) {

    private val _project = MutableStateFlow(Project())
    val project: StateFlow<Project> = _project.asStateFlow()

    private val _selectedClipId = MutableStateFlow<String?>(null)
    val selectedClipId: StateFlow<String?> = _selectedClipId.asStateFlow()

    private val _playback = MutableStateFlow(PlaybackState())
    val playback: StateFlow<PlaybackState> = _playback.asStateFlow()

    private val _export = MutableStateFlow<ExportState>(ExportState.Idle)
    val export: StateFlow<ExportState> = _export.asStateFlow()

    private val _update = MutableStateFlow<UpdateState>(UpdateState.Idle)
    val update: StateFlow<UpdateState> = _update.asStateFlow()

    val player: ExoPlayer = ExoPlayer.Builder(app).build().apply {
        repeatMode = Player.REPEAT_MODE_ALL
    }
    private val musicPlayer: ExoPlayer = ExoPlayer.Builder(app).build().apply {
        repeatMode = Player.REPEAT_MODE_ONE
    }

    private val exporter = VideoExporter(app)
    private val updater = UpdateManager(app)
    private var effectsJob: Job? = null

    init {
        player.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                _playback.update { it.copy(isPlaying = isPlaying) }
                if (isPlaying && _project.value.music != null) musicPlayer.play() else musicPlayer.pause()
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                _playback.update { it.copy(clipIndex = player.currentMediaItemIndex) }
                applyPreviewEffects()
            }
        })
        viewModelScope.launch {
            while (isActive) {
                _playback.update {
                    it.copy(positionMs = player.currentPosition, clipIndex = player.currentMediaItemIndex)
                }
                delay(200)
            }
        }
    }

    // ---------------------------------------------------------------- clips

    fun addClips(uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            val clips = withContext(Dispatchers.IO) { uris.mapNotNull { readClip(it) } }
            if (clips.isEmpty()) return@launch
            _project.update { it.copy(clips = it.clips + clips) }
            if (_selectedClipId.value == null) _selectedClipId.value = clips.first().id
            rebuildPlaylist()
        }
    }

    fun newProject() {
        player.stop()
        player.clearMediaItems()
        musicPlayer.stop()
        _project.value = Project()
        _selectedClipId.value = null
        _export.value = ExportState.Idle
    }

    fun selectClip(id: String) {
        _selectedClipId.value = id
        val index = _project.value.clips.indexOfFirst { it.id == id }
        if (index >= 0) player.seekTo(index, 0)
    }

    fun removeClip(id: String) {
        _project.update { p -> p.copy(clips = p.clips.filterNot { it.id == id }) }
        if (_selectedClipId.value == id) _selectedClipId.value = _project.value.clips.firstOrNull()?.id
        rebuildPlaylist()
    }

    fun duplicateClip(id: String) {
        _project.update { p ->
            val i = p.clips.indexOfFirst { it.id == id }
            if (i < 0) p else p.copy(clips = p.clips.toMutableList().apply {
                add(i + 1, p.clips[i].copy(id = java.util.UUID.randomUUID().toString()))
            })
        }
        rebuildPlaylist()
    }

    fun moveClip(id: String, delta: Int) {
        _project.update { p ->
            val i = p.clips.indexOfFirst { it.id == id }
            val j = i + delta
            if (i < 0 || j !in p.clips.indices) p else p.copy(clips = p.clips.toMutableList().apply {
                add(j, removeAt(i))
            })
        }
        rebuildPlaylist()
    }

    /** Splits the selected clip at the current playhead into two clips. */
    fun splitAtPlayhead() {
        val p = _project.value
        val index = player.currentMediaItemIndex
        val clip = p.clips.getOrNull(index) ?: return
        val at = clip.trimStartMs + player.currentPosition
        if (at <= clip.trimStartMs + 300 || at >= clip.trimEndMs - 300) return
        val first = clip.copy(trimEndMs = at)
        val second = clip.copy(id = java.util.UUID.randomUUID().toString(), trimStartMs = at)
        _project.value = p.copy(clips = p.clips.toMutableList().apply {
            set(index, first)
            add(index + 1, second)
        })
        _selectedClipId.value = second.id
        rebuildPlaylist(seekIndex = index + 1)
    }

    fun setTrim(id: String, startMs: Long, endMs: Long) {
        updateClip(id) { it.copy(trimStartMs = startMs, trimEndMs = endMs.coerceAtLeast(startMs + 100)) }
        rebuildPlaylist(seekIndex = _project.value.clips.indexOfFirst { it.id == id })
    }

    fun setSpeed(id: String, speed: Float) {
        updateClip(id) { it.copy(speed = speed) }
        applyPreviewEffects()
    }

    private fun updateClip(id: String, change: (Clip) -> Clip) {
        _project.update { p -> p.copy(clips = p.clips.map { if (it.id == id) change(it) else it }) }
    }

    // ---------------------------------------------------------------- look

    fun setAspect(aspect: AspectRatioPreset) = edit { it.copy(aspect = aspect) }
    fun setFitMode(mode: FitMode) = edit { it.copy(fitMode = mode) }
    fun setFraming(framing: Framing) = edit { it.copy(framing = framing) }
    fun setFilter(filter: FilterPreset) = edit { it.copy(filter = filter) }
    fun setAdjustments(adjustments: Adjustments) = edit { it.copy(adjustments = adjustments) }
    fun setQuality(quality: ExportQuality) = edit { it.copy(quality = quality) }
    fun toggleSafeZone() = _project.update { it.copy(showSafeZone = !it.showSafeZone) }

    fun addText(item: TextItem) = edit { it.copy(texts = it.texts + item) }
    fun updateText(item: TextItem) = edit { p -> p.copy(texts = p.texts.map { if (it.id == item.id) item else it }) }
    fun removeText(id: String) = edit { p -> p.copy(texts = p.texts.filterNot { it.id == id }) }

    private fun edit(change: (Project) -> Project) {
        _project.update(change)
        applyPreviewEffects()
    }

    // ---------------------------------------------------------------- audio

    fun setOriginalVolume(volume: Float) {
        _project.update { it.copy(originalVolume = volume) }
        player.volume = volume
    }

    fun setMusic(uri: Uri?) {
        if (uri == null) {
            _project.update { it.copy(music = null) }
            musicPlayer.stop()
            musicPlayer.clearMediaItems()
            return
        }
        val name = displayName(uri) ?: "Music"
        val track = MusicTrack(uri = uri, name = name, volume = _project.value.music?.volume ?: 0.6f)
        _project.update { it.copy(music = track) }
        musicPlayer.setMediaItem(MediaItem.fromUri(uri))
        musicPlayer.volume = track.volume
        musicPlayer.prepare()
        if (player.isPlaying) musicPlayer.play()
    }

    fun setMusicVolume(volume: Float) {
        _project.update { p -> p.copy(music = p.music?.copy(volume = volume)) }
        musicPlayer.volume = volume
    }

    // ---------------------------------------------------------------- playback

    fun togglePlay() {
        if (player.isPlaying) player.pause() else {
            if (player.playbackState == Player.STATE_ENDED) player.seekTo(0, 0)
            player.play()
        }
    }

    private fun rebuildPlaylist(seekIndex: Int = 0) {
        val clips = _project.value.clips
        val items = clips.map { clip ->
            MediaItem.Builder()
                .setUri(clip.uri)
                .setMediaId(clip.id)
                .setClippingConfiguration(
                    MediaItem.ClippingConfiguration.Builder()
                        .setStartPositionMs(clip.trimStartMs)
                        .setEndPositionMs(clip.trimEndMs)
                        .build(),
                )
                .build()
        }
        player.setMediaItems(items, seekIndex.coerceIn(0, (items.size - 1).coerceAtLeast(0)), 0)
        player.volume = _project.value.originalVolume
        player.prepare()
        applyPreviewEffects()
    }

    /** Re-applies the effect chain for the clip that is currently playing (debounced). */
    private fun applyPreviewEffects() {
        effectsJob?.cancel()
        effectsJob = viewModelScope.launch {
            delay(60)
            val p = _project.value
            val clip = p.clips.getOrNull(player.currentMediaItemIndex) ?: return@launch
            player.playbackParameters = PlaybackParameters(clip.speed)
            try {
                player.setVideoEffects(EffectsBuilder.videoEffects(p, clip, includeSpeed = false))
            } catch (_: Exception) {
                // Preview effects are best-effort; export uses the same chain through Transformer.
            }
        }
    }

    // ---------------------------------------------------------------- export

    fun startExport() {
        val p = _project.value
        if (p.clips.isEmpty()) return
        player.pause()
        _export.value = ExportState.Running(0)
        exporter.start(p, object : VideoExporter.Callback {
            override fun onProgress(percent: Int) {
                if (_export.value is ExportState.Running) _export.value = ExportState.Running(percent)
            }

            override fun onDone(file: File) {
                viewModelScope.launch {
                    val uri = withContext(Dispatchers.IO) {
                        runCatching { VideoExporter.saveToGallery(getApplication(), file) }.getOrNull()
                    }
                    _export.value = ExportState.Done(file, uri)
                }
            }

            override fun onError(message: String) {
                _export.value = ExportState.Failed(message)
            }
        })
    }

    fun cancelExport() {
        exporter.cancel()
        _export.value = ExportState.Idle
    }

    fun dismissExport() {
        _export.value = ExportState.Idle
    }

    // ---------------------------------------------------------------- updates

    fun checkForUpdate(silent: Boolean) {
        if (_update.value is UpdateState.Checking || _update.value is UpdateState.Downloading) return
        _update.value = UpdateState.Checking
        viewModelScope.launch {
            _update.value = try {
                updater.checkForUpdate()?.let { UpdateState.Available(it) } ?: UpdateState.UpToDate
            } catch (e: Exception) {
                if (silent) UpdateState.Idle else UpdateState.Failed(e.message ?: "Could not reach GitHub")
            }
            if (silent && _update.value == UpdateState.UpToDate) _update.value = UpdateState.Idle
        }
    }

    fun downloadUpdate(release: ReleaseInfo) {
        _update.value = UpdateState.Downloading(release, 0)
        viewModelScope.launch {
            try {
                val apk = updater.download(release) { percent ->
                    _update.value = UpdateState.Downloading(release, percent)
                }
                _update.value = UpdateState.ReadyToInstall(release, apk)
                installUpdate()
            } catch (e: Exception) {
                _update.value = UpdateState.Failed(e.message ?: "Download failed")
            }
        }
    }

    fun installUpdate() {
        val state = _update.value as? UpdateState.ReadyToInstall ?: return
        if (!updater.canInstallPackages()) {
            updater.openInstallPermissionSettings()
            return
        }
        updater.install(state.apk)
    }

    fun dismissUpdate() {
        _update.value = UpdateState.Idle
    }

    // ---------------------------------------------------------------- helpers

    private fun readClip(uri: Uri): Clip? = runCatching {
        val r = MediaMetadataRetriever()
        try {
            r.setDataSource(getApplication(), uri)
            val duration = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            val width = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 1080
            val height = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 1920
            val rotation = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
            if (duration <= 0) return null
            Clip(
                uri = uri,
                name = displayName(uri) ?: "Clip",
                durationMs = duration,
                width = width,
                height = height,
                rotation = rotation,
            )
        } finally {
            r.release()
        }
    }.getOrNull()

    private fun displayName(uri: Uri): String? = runCatching {
        getApplication<Application>().contentResolver
            .query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
    }.getOrNull()

    override fun onCleared() {
        exporter.cancel()
        player.release()
        musicPlayer.release()
        super.onCleared()
    }
}
