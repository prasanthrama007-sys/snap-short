package com.snapshort.editor.editor

import android.app.Application
import android.content.Intent
import android.graphics.Bitmap
import android.media.MediaRecorder
import android.os.Build
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.snapshort.editor.audio.AudioDecoder
import com.snapshort.editor.audio.BeatDetector
import com.snapshort.editor.audio.CaptionGenerator
import com.snapshort.editor.drafts.DraftStore
import com.snapshort.editor.drafts.DraftSummary
import com.snapshort.editor.export.CoverMaker
import com.snapshort.editor.export.CoverStyle
import com.snapshort.editor.export.VideoExporter
import com.snapshort.editor.model.ChromaKey
import com.snapshort.editor.model.MotionPreset
import com.snapshort.editor.model.SpeedRamp
import com.snapshort.editor.model.TransitionType
import com.snapshort.editor.model.VoiceOver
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
    data class Running(val percent: Int, val part: Int = 1, val parts: Int = 1) : ExportState
    data class Done(val file: File, val savedUri: Uri?, val count: Int = 1) : ExportState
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

/** Progress of a long-running helper task (captions, beat detection). */
sealed interface TaskState {
    data object Idle : TaskState
    data class Running(val label: String, val percent: Int = -1) : TaskState
    data class Done(val message: String) : TaskState
    data class Failed(val message: String) : TaskState
}

data class RecordingState(val active: Boolean = false, val startMs: Long = 0, val elapsedMs: Long = 0)

data class PlaybackState(
    val isPlaying: Boolean = false,
    val clipIndex: Int = 0,
    val positionMs: Long = 0,
)

class EditorViewModel(app: Application) : AndroidViewModel(app) {

    private companion object {
        const val CAPTION_PREFIX = "cap_"
    }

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

    private val _drafts = MutableStateFlow<List<DraftSummary>>(emptyList())
    val drafts: StateFlow<List<DraftSummary>> = _drafts.asStateFlow()

    private val _task = MutableStateFlow<TaskState>(TaskState.Idle)
    val task: StateFlow<TaskState> = _task.asStateFlow()

    private val _recording = MutableStateFlow(RecordingState())
    val recording: StateFlow<RecordingState> = _recording.asStateFlow()

    private val _cover = MutableStateFlow<Bitmap?>(null)
    val cover: StateFlow<Bitmap?> = _cover.asStateFlow()

    /** Detected beat times (ms) of the current music track. */
    private val _beats = MutableStateFlow<List<Long>>(emptyList())
    val beats: StateFlow<List<Long>> = _beats.asStateFlow()

    private val exporter = VideoExporter(app)
    private val updater = UpdateManager(app)
    private val draftStore = DraftStore(app)
    private val captionGenerator = CaptionGenerator(app)
    private var effectsJob: Job? = null
    private var saveJob: Job? = null
    private var taskJob: Job? = null
    private var recorder: MediaRecorder? = null
    private var recordingFile: File? = null
    private val voicePlayer: ExoPlayer = ExoPlayer.Builder(app).build()
    private var voicePlayingId: String? = null

    val captionsSupported: Boolean get() = captionGenerator.isSupported

    init {
        refreshDrafts()
        viewModelScope.launch {
            _project.collect { p ->
                saveJob?.cancel()
                if (p.clips.isEmpty()) return@collect
                saveJob = launch {
                    delay(800)
                    withContext(Dispatchers.IO) { runCatching { draftStore.save(p.copy(updatedAt = System.currentTimeMillis())) } }
                }
            }
        }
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
                syncVoicePreview()
                if (_recording.value.active) {
                    _recording.update { it.copy(elapsedMs = globalPositionMs() - it.startMs) }
                }
                delay(150)
            }
        }
    }

    // ---------------------------------------------------------------- clips

    fun addClips(uris: List<Uri>) {
        if (uris.isEmpty()) return
        uris.forEach { persistPermission(it) }
        viewModelScope.launch {
            val clips = withContext(Dispatchers.IO) { uris.mapNotNull { readClip(it) } }
            if (clips.isEmpty()) return@launch
            _project.update {
                val named = if (it.clips.isEmpty() && it.name == "Untitled Short") {
                    clips.first().name.substringBeforeLast('.').take(40)
                } else it.name
                it.copy(clips = it.clips + clips, name = named)
            }
            if (_selectedClipId.value == null) _selectedClipId.value = clips.first().id
            rebuildPlaylist()
        }
    }

    fun newProject() {
        stopRecording()
        player.stop()
        player.clearMediaItems()
        musicPlayer.stop()
        voicePlayer.stop()
        _project.value = Project()
        _selectedClipId.value = null
        _export.value = ExportState.Idle
        _cover.value = null
        _beats.value = emptyList()
        _task.value = TaskState.Idle
        refreshDrafts()
    }

    // ---------------------------------------------------------------- drafts

    fun refreshDrafts() {
        viewModelScope.launch {
            _drafts.value = withContext(Dispatchers.IO) { draftStore.list() }
        }
    }

    fun openDraft(id: String) {
        viewModelScope.launch {
            val p = withContext(Dispatchers.IO) { draftStore.load(id) } ?: return@launch
            _project.value = p
            _selectedClipId.value = p.clips.firstOrNull()?.id
            rebuildPlaylist()
            p.music?.let { m ->
                musicPlayer.setMediaItem(MediaItem.fromUri(m.uri))
                musicPlayer.volume = m.volume
                musicPlayer.prepare()
            }
        }
    }

    fun deleteDraft(id: String) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { draftStore.delete(id) }
            refreshDrafts()
        }
    }

    fun rename(name: String) = _project.update { it.copy(name = name.ifBlank { "Untitled Short" }) }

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

    fun setTransition(id: String, transition: TransitionType) {
        updateClip(id) { it.copy(transition = transition) }
        applyPreviewEffects()
    }

    fun setTransitionForAll(transition: TransitionType) {
        _project.update { p -> p.copy(clips = p.clips.map { it.copy(transition = transition) }) }
        applyPreviewEffects()
    }

    fun setMotion(id: String, motion: MotionPreset) {
        updateClip(id) { it.copy(motion = motion) }
        applyPreviewEffects()
    }

    /** Replaces the clip with constant-speed pieces that follow the ramp's shape. */
    fun applySpeedRamp(id: String, ramp: SpeedRamp) {
        val p = _project.value
        val index = p.clips.indexOfFirst { it.id == id }
        if (index < 0) return
        val clip = p.clips[index]
        val length = clip.trimEndMs - clip.trimStartMs
        if (length < 1000) return
        var cursor = clip.trimStartMs
        val pieces = ramp.segments.mapIndexed { i, (share, speed) ->
            val end = if (i == ramp.segments.lastIndex) clip.trimEndMs else cursor + (length * share).toLong()
            val piece = clip.copy(
                id = if (i == 0) clip.id else java.util.UUID.randomUUID().toString(),
                trimStartMs = cursor,
                trimEndMs = end,
                speed = speed,
                transition = if (i == 0) clip.transition else TransitionType.NONE,
                motion = clip.motion,
            )
            cursor = end
            piece
        }
        _project.value = p.copy(clips = p.clips.toMutableList().apply {
            removeAt(index)
            addAll(index, pieces)
        })
        rebuildPlaylist(seekIndex = index)
    }

    /** Cuts the selected clip into equal parts of [partMs], for turning a long video into Shorts. */
    fun splitIntoParts(id: String, partMs: Long) {
        val p = _project.value
        val index = p.clips.indexOfFirst { it.id == id }
        if (index < 0) return
        val clip = p.clips[index]
        val sourcePart = (partMs * clip.speed).toLong()
        if (clip.trimEndMs - clip.trimStartMs <= sourcePart) return
        val parts = mutableListOf<Clip>()
        var start = clip.trimStartMs
        while (start < clip.trimEndMs - 500) {
            val end = minOf(start + sourcePart, clip.trimEndMs)
            parts += clip.copy(
                id = if (parts.isEmpty()) clip.id else java.util.UUID.randomUUID().toString(),
                trimStartMs = start,
                trimEndMs = end,
            )
            start = end
        }
        _project.value = p.copy(clips = p.clips.toMutableList().apply {
            removeAt(index)
            addAll(index, parts)
        })
        rebuildPlaylist(seekIndex = index)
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
    fun setChromaKey(chromaKey: ChromaKey) = edit { it.copy(chromaKey = chromaKey) }
    fun setDuckMusic(duck: Boolean) {
        _project.update { it.copy(duckMusic = duck) }
        updateMusicVolume()
    }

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
        persistPermission(uri)
        val track = MusicTrack(uri = uri, name = name, volume = _project.value.music?.volume ?: 0.6f)
        _project.update { it.copy(music = track) }
        _beats.value = emptyList()
        musicPlayer.setMediaItem(MediaItem.fromUri(uri))
        updateMusicVolume()
        musicPlayer.prepare()
        if (player.isPlaying) musicPlayer.play()
    }

    fun setMusicVolume(volume: Float) {
        _project.update { p -> p.copy(music = p.music?.copy(volume = volume)) }
        updateMusicVolume()
    }

    private fun updateMusicVolume() {
        val p = _project.value
        val duck = if (p.duckMusic && p.voiceOvers.isNotEmpty()) 0.35f else 1f
        musicPlayer.volume = ((p.music?.volume ?: 0f) * duck).coerceIn(0f, 1f)
    }

    // ---------------------------------------------------------------- beat sync

    fun detectBeats() {
        val music = _project.value.music ?: return
        runTask("Finding beats…") {
            val audio = withContext(Dispatchers.Default) {
                AudioDecoder.decode(getApplication(), music.uri, 0, 180_000, targetRate = 11_025)
            } ?: throw IllegalStateException("Could not read this music file.")
            val beats = withContext(Dispatchers.Default) { BeatDetector.detect(audio) }
            _beats.value = beats
            if (beats.size < 2) throw IllegalStateException("No clear beat found in this track.")
            "Found ${beats.size} beats"
        }
    }

    /** Re-trims clips so every cut lands on a beat, [beatsPerClip] beats per clip. */
    fun syncClipsToBeats(beatsPerClip: Int) {
        val beats = _beats.value
        if (beats.size < 2) return
        val p = _project.value
        var beatIndex = 0
        val clips = p.clips.map { clip ->
            val from = beats.getOrNull(beatIndex)
            val to = beats.getOrNull(beatIndex + beatsPerClip)
            if (from == null || to == null) return@map clip
            beatIndex += beatsPerClip
            val wantedSource = ((to - from) * clip.speed).toLong()
            val end = (clip.trimStartMs + wantedSource).coerceAtMost(clip.durationMs)
            clip.copy(trimEndMs = end.coerceAtLeast(clip.trimStartMs + 200))
        }
        _project.value = p.copy(clips = clips)
        rebuildPlaylist()
        musicPlayer.seekTo(0)
        _task.value = TaskState.Done("Cuts now follow the beat")
    }

    // ---------------------------------------------------------------- captions

    fun generateCaptions(languageTag: String) {
        val p = _project.value
        runTask("Listening to your video…", ) {
            val segments = mutableListOf<TextItem>()
            p.clips.forEachIndexed { index, clip ->
                val audio = withContext(Dispatchers.Default) {
                    AudioDecoder.decode(getApplication(), clip.uri, clip.trimStartMs, clip.trimEndMs, 16_000)
                } ?: return@forEachIndexed
                val clipStart = p.clipStartMs(index)
                val found = captionGenerator.transcribe(audio, languageTag) { pct ->
                    _task.value = TaskState.Running("Captioning clip ${index + 1} of ${p.clips.size}", pct)
                }
                found.forEach { seg ->
                    segments += TextItem(
                        text = seg.text,
                        startMs = clipStart + (seg.startMs / clip.speed).toLong(),
                        endMs = clipStart + (seg.endMs / clip.speed).toLong(),
                        x = 0.5f,
                        y = 0.68f,
                        size = 1.1f,
                        color = 0xFFFFEB3B.toInt(),
                        background = true,
                    )
                }
            }
            if (segments.isEmpty()) throw IllegalStateException("No speech was recognised.")
            edit { it.copy(texts = it.texts.filterNot { t -> t.id.startsWith(CAPTION_PREFIX) } + segments.map { s -> s.copy(id = CAPTION_PREFIX + s.id) }) }
            "Added ${segments.size} captions. Edit them in the Text tab."
        }
    }

    fun removeAutoCaptions() = edit { p -> p.copy(texts = p.texts.filterNot { it.id.startsWith(CAPTION_PREFIX) }) }

    // ---------------------------------------------------------------- voice-over

    fun globalPositionMs(): Long {
        val p = _project.value
        val index = player.currentMediaItemIndex
        val clip = p.clips.getOrNull(index) ?: return 0
        return p.clipStartMs(index) + (player.currentPosition / clip.speed).toLong()
    }

    fun startRecording() {
        if (_recording.value.active) return
        val dir = File(getApplication<Application>().filesDir, "voice").apply { mkdirs() }
        val file = File(dir, "vo_${System.currentTimeMillis()}.m4a")
        val r = if (Build.VERSION.SDK_INT >= 31) MediaRecorder(getApplication()) else @Suppress("DEPRECATION") MediaRecorder()
        try {
            r.setAudioSource(MediaRecorder.AudioSource.MIC)
            r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            r.setAudioEncodingBitRate(128_000)
            r.setAudioSamplingRate(44_100)
            r.setOutputFile(file.absolutePath)
            r.prepare()
            r.start()
        } catch (e: Exception) {
            r.release()
            _task.value = TaskState.Failed("Could not start the microphone: ${e.message}")
            return
        }
        recorder = r
        recordingFile = file
        _recording.value = RecordingState(active = true, startMs = globalPositionMs())
        // Play the video silently so you can talk over it without echo.
        player.volume = 0f
        musicPlayer.volume = 0f
        player.play()
    }

    fun stopRecording() {
        val r = recorder ?: return
        val file = recordingFile
        val state = _recording.value
        recorder = null
        recordingFile = null
        runCatching { r.stop() }
        r.release()
        player.pause()
        player.volume = _project.value.originalVolume
        _recording.value = RecordingState()
        if (file != null && file.length() > 0) {
            val duration = runCatching {
                MediaMetadataRetriever().run {
                    setDataSource(file.absolutePath)
                    val d = extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
                    release()
                    d
                }
            }.getOrNull() ?: state.elapsedMs
            _project.update { it.copy(voiceOvers = it.voiceOvers + VoiceOver(path = file.absolutePath, startMs = state.startMs, durationMs = duration)) }
        }
        updateMusicVolume()
    }

    fun setVoiceOverVolume(id: String, volume: Float) =
        _project.update { p -> p.copy(voiceOvers = p.voiceOvers.map { if (it.id == id) it.copy(volume = volume) else it }) }

    fun removeVoiceOver(id: String) {
        _project.update { p -> p.copy(voiceOvers = p.voiceOvers.filterNot { it.id == id }) }
        if (voicePlayingId == id) { voicePlayer.stop(); voicePlayingId = null }
        updateMusicVolume()
    }

    /** Plays the voice-over that covers the current playhead, in step with the video preview. */
    private fun syncVoicePreview() {
        val p = _project.value
        if (p.voiceOvers.isEmpty() || _recording.value.active) return
        if (!player.isPlaying) {
            if (voicePlayer.isPlaying) voicePlayer.pause()
            return
        }
        val pos = globalPositionMs()
        val vo = p.voiceOvers.firstOrNull { pos >= it.startMs && pos < it.startMs + it.durationMs }
        if (vo == null) {
            if (voicePlayer.isPlaying) voicePlayer.pause()
            voicePlayingId = null
            return
        }
        voicePlayer.volume = vo.volume.coerceIn(0f, 1f)
        if (voicePlayingId != vo.id) {
            voicePlayingId = vo.id
            voicePlayer.setMediaItem(MediaItem.fromUri(Uri.fromFile(File(vo.path))))
            voicePlayer.prepare()
            voicePlayer.seekTo(pos - vo.startMs)
            voicePlayer.play()
        } else if (!voicePlayer.isPlaying) {
            voicePlayer.seekTo(pos - vo.startMs)
            voicePlayer.play()
        }
    }

    // ---------------------------------------------------------------- cover

    fun makeCover(clipId: String, atMs: Long, title: String, style: CoverStyle) {
        val p = _project.value
        val clip = p.clips.firstOrNull { it.id == clipId } ?: return
        viewModelScope.launch {
            _cover.value = withContext(Dispatchers.IO) {
                runCatching { CoverMaker.render(getApplication(), p, clip, atMs, title, style) }.getOrNull()
            }
        }
    }

    fun saveCover() {
        val bmp = _cover.value ?: return
        viewModelScope.launch {
            val ok = withContext(Dispatchers.IO) { runCatching { CoverMaker.saveToGallery(getApplication(), bmp) }.getOrNull() != null }
            _task.value = if (ok) TaskState.Done("Cover saved to Pictures/SnapShort") else TaskState.Failed("Could not save the cover")
        }
    }

    // ---------------------------------------------------------------- tasks

    private fun runTask(label: String, block: suspend () -> String) {
        if (_task.value is TaskState.Running) return
        _task.value = TaskState.Running(label)
        taskJob = viewModelScope.launch {
            _task.value = try {
                TaskState.Done(block())
            } catch (e: kotlinx.coroutines.CancellationException) {
                TaskState.Idle
            } catch (e: Exception) {
                TaskState.Failed(e.message ?: "Something went wrong")
            }
        }
    }

    fun cancelTask() {
        taskJob?.cancel()
        _task.value = TaskState.Idle
    }

    fun dismissTask() {
        if (_task.value !is TaskState.Running) _task.value = TaskState.Idle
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
                player.setVideoEffects(EffectsBuilder.videoEffects(p, player.currentMediaItemIndex, includeSpeed = false))
            } catch (_: Exception) {
                // Preview effects are best-effort; export uses the same chain through Transformer.
            }
        }
    }

    // ---------------------------------------------------------------- export

    fun startExport() = exportParts(listOf(_project.value))

    /**
     * Exports every clip as its own Short (long video to Shorts). Text placed on the whole video
     * is kept, and each part gets a "Part N" label when [labelParts] is on.
     */
    fun startBatchExport(labelParts: Boolean) {
        val p = _project.value
        val parts = p.clips.mapIndexed { i, clip ->
            val start = p.clipStartMs(i)
            val end = start + clip.outputDurationMs
            val texts = p.texts.filter { it.startMs == 0L && it.endMs == Long.MAX_VALUE } +
                p.texts.filter { !(it.startMs == 0L && it.endMs == Long.MAX_VALUE) && it.startMs < end && it.endMs > start }
                    .map { it.copy(startMs = (it.startMs - start).coerceAtLeast(0), endMs = if (it.endMs == Long.MAX_VALUE) it.endMs else it.endMs - start) }
            val label = if (labelParts) listOf(TextItem(text = "Part ${i + 1}", x = 0.5f, y = 0.14f, size = 1.2f)) else emptyList()
            p.copy(clips = listOf(clip.copy(transition = TransitionType.NONE)), texts = texts + label, voiceOvers = emptyList())
        }
        exportParts(parts)
    }

    private fun exportParts(parts: List<Project>) {
        if (parts.isEmpty() || parts.first().clips.isEmpty()) return
        player.pause()
        exportPart(parts, 0, null)
    }

    private fun exportPart(parts: List<Project>, index: Int, lastUri: Uri?) {
        _export.value = ExportState.Running(0, index + 1, parts.size)
        exporter.start(parts[index], object : VideoExporter.Callback {
            override fun onProgress(percent: Int) {
                if (_export.value is ExportState.Running) _export.value = ExportState.Running(percent, index + 1, parts.size)
            }

            override fun onDone(file: File) {
                viewModelScope.launch {
                    val uri = withContext(Dispatchers.IO) {
                        runCatching { VideoExporter.saveToGallery(getApplication(), file) }.getOrNull()
                    }
                    if (index + 1 < parts.size) {
                        exportPart(parts, index + 1, uri)
                    } else {
                        _export.value = ExportState.Done(file, uri ?: lastUri, parts.size)
                    }
                }
            }

            override fun onError(message: String) {
                _export.value = ExportState.Failed(if (parts.size > 1) "Part ${index + 1}: $message" else message)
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

    private fun persistPermission(uri: Uri) {
        runCatching {
            getApplication<Application>().contentResolver
                .takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    private fun displayName(uri: Uri): String? = runCatching {
        getApplication<Application>().contentResolver
            .query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
    }.getOrNull()

    override fun onCleared() {
        exporter.cancel()
        stopRecording()
        player.release()
        musicPlayer.release()
        voicePlayer.release()
        super.onCleared()
    }
}
