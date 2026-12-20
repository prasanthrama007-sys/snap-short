package com.snapshort.editor.model

import android.net.Uri
import java.util.UUID

/** Output frame shapes. ORIGINAL keeps the first clip's shape. */
enum class AspectRatioPreset(val label: String, val w: Int, val h: Int, val hint: String) {
    SHORTS_9_16("9:16", 9, 16, "Shorts · Reels · TikTok"),
    SQUARE_1_1("1:1", 1, 1, "Square feed"),
    PORTRAIT_4_5("4:5", 4, 5, "Instagram portrait"),
    PORTRAIT_3_4("3:4", 3, 4, "Portrait photo"),
    PORTRAIT_2_3("2:3", 2, 3, "Pinterest"),
    LANDSCAPE_16_9("16:9", 16, 9, "YouTube long-form"),
    LANDSCAPE_4_3("4:3", 4, 3, "Classic TV"),
    CINEMA_21_9("21:9", 21, 9, "Cinematic"),
    ORIGINAL("Original", 0, 0, "Keep source shape"),
}

/** How the source is placed into the output frame. */
enum class FitMode(val label: String) {
    FILL("Fill (crop)"),
    FIT("Fit (bars)"),
    BLUR("Fit (blur)"),
    STRETCH("Stretch"),
}

enum class FilterPreset(val label: String) {
    NONE("Original"),
    VIVID("Vivid"),
    WARM("Warm"),
    COOL("Cool"),
    VINTAGE("Vintage"),
    FADE("Fade"),
    DRAMA("Drama"),
    BW("B&W"),
    NOIR("Noir"),
    INVERT("Invert"),
}

enum class ExportQuality(val label: String, val shortSide: Int) {
    HD_720("720p", 720),
    FHD_1080("1080p", 1080),
    QHD_1440("1440p", 1440),
}

/** How a clip enters (and, for Fade, how the previous clip leaves). */
enum class TransitionType(val label: String) {
    NONE("Cut"),
    FADE("Fade"),
    FLASH("Flash"),
    ZOOM("Zoom"),
    SLIDE("Slide"),
}

/** Slow camera move across the whole clip ("Ken Burns"). */
enum class MotionPreset(val label: String) {
    NONE("None"),
    ZOOM_IN("Zoom in"),
    ZOOM_OUT("Zoom out"),
    PAN_LEFT("Pan left"),
    PAN_RIGHT("Pan right"),
}

/**
 * Speed ramp presets. Each segment is (share of the clip's source length, speed). Applying a ramp
 * splits the clip into constant-speed pieces, which keeps audio and video in sync.
 */
enum class SpeedRamp(val label: String, val segments: List<Pair<Float, Float>>) {
    HERO("Hero", listOf(0.35f to 1f, 0.30f to 0.35f, 0.35f to 1f)),
    MONTAGE("Montage", listOf(0.3f to 2.5f, 0.4f to 1f, 0.3f to 2.5f)),
    BULLET("Bullet", listOf(0.4f to 2f, 0.2f to 0.3f, 0.4f to 2f)),
    RUSH_IN("Rush in", listOf(0.5f to 3f, 0.5f to 1f)),
    SLOW_END("Slow end", listOf(0.6f to 1f, 0.4f to 0.4f)),
}

enum class KeyColor(val label: String, val r: Float, val g: Float, val b: Float) {
    GREEN("Green", 0f, 1f, 0f),
    BLUE("Blue", 0f, 0f, 1f),
}

data class ChromaKey(
    val enabled: Boolean = false,
    val key: KeyColor = KeyColor.GREEN,
    /** Distance in chroma space below which pixels are replaced, 0.05..0.5. */
    val threshold: Float = 0.18f,
    val replaceColor: Int = 0xFF000000.toInt(),
)

data class VoiceOver(
    val id: String = UUID.randomUUID().toString(),
    val path: String,
    /** Start on the output timeline. */
    val startMs: Long,
    val durationMs: Long,
    val volume: Float = 1f,
)

data class Clip(
    val id: String = UUID.randomUUID().toString(),
    val uri: Uri,
    val name: String,
    val durationMs: Long,
    /** Encoded frame size (before the container rotation is applied). */
    val width: Int,
    val height: Int,
    /** Container rotation in degrees (0, 90, 180, 270). */
    val rotation: Int,
    val trimStartMs: Long = 0,
    val trimEndMs: Long = durationMs,
    val speed: Float = 1f,
    val transition: TransitionType = TransitionType.NONE,
    val motion: MotionPreset = MotionPreset.NONE,
) {
    /** Size as it is displayed, after the container rotation. */
    val displayWidth: Int get() = if (rotation % 180 == 0) width else height
    val displayHeight: Int get() = if (rotation % 180 == 0) height else width

    val outputDurationMs: Long get() = ((trimEndMs - trimStartMs) / speed).toLong()
}

data class TextItem(
    val id: String = UUID.randomUUID().toString(),
    val text: String,
    val startMs: Long = 0,
    /** Long.MAX_VALUE means "until the end". */
    val endMs: Long = Long.MAX_VALUE,
    /** Horizontal position, 0 = left edge, 1 = right edge. */
    val x: Float = 0.5f,
    /** Vertical position, 0 = top, 1 = bottom. */
    val y: Float = 0.5f,
    val size: Float = 1f,
    val color: Int = 0xFFFFFFFF.toInt(),
    val background: Boolean = true,
    val isSticker: Boolean = false,
)

data class Adjustments(
    /** -1..1 */
    val brightness: Float = 0f,
    /** -1..1 */
    val contrast: Float = 0f,
    /** -100..100 */
    val saturation: Float = 0f,
    /** -180..180 degrees */
    val hue: Float = 0f,
) {
    val isDefault: Boolean get() = brightness == 0f && contrast == 0f && saturation == 0f && hue == 0f
}

data class Framing(
    /** Extra rotation chosen by the user, in degrees (0, 90, 180, 270). */
    val rotation: Int = 0,
    val flipHorizontal: Boolean = false,
    /** Zoom applied on top of Fill cropping, 1..3. */
    val zoom: Float = 1f,
    /** Crop window position, 0..1 (0.5 = centered). */
    val panX: Float = 0.5f,
    val panY: Float = 0.5f,
)

data class MusicTrack(
    val uri: Uri,
    val name: String,
    val volume: Float = 0.6f,
)

data class Project(
    val id: String = UUID.randomUUID().toString(),
    val name: String = "Untitled Short",
    val updatedAt: Long = System.currentTimeMillis(),
    val clips: List<Clip> = emptyList(),
    val aspect: AspectRatioPreset = AspectRatioPreset.SHORTS_9_16,
    val fitMode: FitMode = FitMode.FILL,
    val framing: Framing = Framing(),
    val filter: FilterPreset = FilterPreset.NONE,
    val adjustments: Adjustments = Adjustments(),
    val texts: List<TextItem> = emptyList(),
    val music: MusicTrack? = null,
    val originalVolume: Float = 1f,
    val quality: ExportQuality = ExportQuality.FHD_1080,
    val showSafeZone: Boolean = true,
    val chromaKey: ChromaKey = ChromaKey(),
    val voiceOvers: List<VoiceOver> = emptyList(),
    /** Lower the music while voice-overs exist. */
    val duckMusic: Boolean = true,
) {
    val totalDurationMs: Long get() = clips.sumOf { it.outputDurationMs }

    /** Where clip [index] starts on the output timeline. */
    fun clipStartMs(index: Int): Long = clips.take(index).sumOf { it.outputDurationMs }

    /** Width:height of the output frame. */
    fun outputRatio(): Pair<Int, Int> {
        if (aspect != AspectRatioPreset.ORIGINAL) return aspect.w to aspect.h
        val first = clips.firstOrNull() ?: return 9 to 16
        val swap = framing.rotation % 180 != 0
        val w = if (swap) first.displayHeight else first.displayWidth
        val h = if (swap) first.displayWidth else first.displayHeight
        return w.coerceAtLeast(1) to h.coerceAtLeast(1)
    }

    /** Output size in pixels; both sides even, as encoders require. */
    fun outputSize(): Pair<Int, Int> {
        val (rw, rh) = outputRatio()
        val short = quality.shortSide
        val (w, h) = if (rw <= rh) {
            short to (short.toLong() * rh / rw).toInt()
        } else {
            (short.toLong() * rw / rh).toInt() to short
        }
        return (w / 2 * 2) to (h / 2 * 2)
    }

    companion object {
        /** YouTube accepts Shorts up to 3 minutes. */
        const val SHORTS_MAX_MS = 180_000L
    }
}
