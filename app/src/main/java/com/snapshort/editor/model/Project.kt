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
) {
    val totalDurationMs: Long get() = clips.sumOf { it.outputDurationMs }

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
