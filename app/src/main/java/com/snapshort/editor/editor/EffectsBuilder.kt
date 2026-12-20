package com.snapshort.editor.editor

import android.graphics.Color
import android.graphics.Matrix
import android.text.SpannableString
import android.text.Spanned
import android.text.style.AbsoluteSizeSpan
import android.text.style.BackgroundColorSpan
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import androidx.media3.common.Effect
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.ChannelMixingAudioProcessor
import androidx.media3.common.audio.ChannelMixingMatrix
import androidx.media3.common.audio.SonicAudioProcessor
import androidx.media3.effect.Brightness
import androidx.media3.effect.Contrast
import androidx.media3.effect.Crop
import androidx.media3.effect.GaussianBlurWithFrameOverlaid
import androidx.media3.effect.HslAdjustment
import androidx.media3.effect.MatrixTransformation
import androidx.media3.effect.OverlayEffect
import androidx.media3.effect.OverlaySettings
import androidx.media3.effect.Presentation
import androidx.media3.effect.RgbAdjustment
import androidx.media3.effect.RgbFilter
import androidx.media3.effect.RgbMatrix
import androidx.media3.effect.ScaleAndRotateTransformation
import androidx.media3.effect.SpeedChangeEffect
import androidx.media3.effect.TextOverlay
import androidx.media3.effect.TextureOverlay
import com.google.common.collect.ImmutableList
import com.snapshort.editor.model.Clip
import com.snapshort.editor.model.FilterPreset
import com.snapshort.editor.model.FitMode
import com.snapshort.editor.model.MotionPreset
import com.snapshort.editor.model.TransitionType
import com.snapshort.editor.model.Project
import com.snapshort.editor.model.TextItem

/**
 * Turns a [Project] into Media3 effects. The same chain drives the live preview (ExoPlayer) and
 * the export (Transformer), so what you see is what you get.
 */
object EffectsBuilder {

    private const val TRANSITION_US = 450_000L

    fun videoEffects(project: Project, clipIndex: Int, includeSpeed: Boolean): List<Effect> {
        val clip = project.clips[clipIndex]
        val nextClip = project.clips.getOrNull(clipIndex + 1)
        val effects = mutableListOf<Effect>()
        if (includeSpeed && clip.speed != 1f) effects += SpeedChangeEffect(clip.speed)

        val framing = project.framing
        if (framing.rotation != 0 || framing.flipHorizontal) {
            effects += ScaleAndRotateTransformation.Builder()
                .setRotationDegrees(framing.rotation.toFloat())
                .setScale(if (framing.flipHorizontal) -1f else 1f, 1f)
                .build()
        }

        val ck = project.chromaKey
        if (ck.enabled) {
            effects += ChromaKeyEffect(ck.key.r, ck.key.g, ck.key.b, ck.threshold, ck.replaceColor)
        }

        val swap = framing.rotation % 180 != 0
        val srcW = (if (swap) clip.displayHeight else clip.displayWidth).coerceAtLeast(1)
        val srcH = (if (swap) clip.displayWidth else clip.displayHeight).coerceAtLeast(1)
        val (outW, outH) = project.outputSize()

        when (project.fitMode) {
            FitMode.FILL -> {
                cropFor(srcW, srcH, outW.toFloat() / outH, framing.zoom, framing.panX, framing.panY)
                    ?.let { effects += it }
                effects += Presentation.createForWidthAndHeight(
                    outW, outH, Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP,
                )
            }
            FitMode.FIT -> effects += Presentation.createForWidthAndHeight(
                outW, outH, Presentation.LAYOUT_SCALE_TO_FIT,
            )
            FitMode.STRETCH -> effects += Presentation.createForWidthAndHeight(
                outW, outH, Presentation.LAYOUT_STRETCH_TO_FIT,
            )
            FitMode.BLUR -> {
                // Stretch the whole frame to the output, blur it, and draw the sharp frame on top at
                // its true shape: the classic "blurred bars" look.
                effects += Presentation.createForWidthAndHeight(outW, outH, Presentation.LAYOUT_STRETCH_TO_FIT)
                val srcRatio = srcW.toFloat() / srcH
                val outRatio = outW.toFloat() / outH
                val (sx, sy) = if (srcRatio > outRatio) 1f to (outRatio / srcRatio) else (srcRatio / outRatio) to 1f
                effects += GaussianBlurWithFrameOverlaid(outW / 36f, sx, sy)
            }
        }

        // Clip timing: export timestamps are already sped up; preview plays at source speed.
        val clipDurationUs = if (includeSpeed) clip.outputDurationMs * 1000 else (clip.trimEndMs - clip.trimStartMs) * 1000
        val transitionIn = if (clipIndex > 0) clip.transition else TransitionType.NONE
        if (clip.motion != MotionPreset.NONE || transitionIn == TransitionType.ZOOM || transitionIn == TransitionType.SLIDE) {
            effects += ClipMotion(clip.motion, transitionIn, clipDurationUs)
        }
        val fadeOut = nextClip?.transition == TransitionType.FADE
        if (transitionIn == TransitionType.FADE || transitionIn == TransitionType.FLASH || fadeOut) {
            effects += ClipFade(transitionIn, fadeOut, clipDurationUs)
        }

        effects += filterEffects(project.filter)

        val adj = project.adjustments
        if (adj.brightness != 0f) effects += Brightness(adj.brightness.coerceIn(-1f, 1f))
        if (adj.contrast != 0f) effects += Contrast(adj.contrast.coerceIn(-1f, 1f))
        if (adj.saturation != 0f || adj.hue != 0f) {
            effects += HslAdjustment.Builder()
                .adjustSaturation(adj.saturation.coerceIn(-100f, 100f))
                .adjustHue(adj.hue)
                .build()
        }

        if (project.texts.isNotEmpty()) {
            val overlays: List<TextureOverlay> = project.texts.map { TimedTextOverlay(it, outW) }
            effects += OverlayEffect(ImmutableList.copyOf(overlays))
        }
        return effects
    }

    /** Pan/zoom over the clip plus zoom or slide entrances, in normalized device coordinates. */
    private class ClipMotion(
        private val motion: MotionPreset,
        private val transitionIn: TransitionType,
        private val durationUs: Long,
    ) : MatrixTransformation {
        private var baseUs = Long.MIN_VALUE

        override fun getMatrix(presentationTimeUs: Long): Matrix {
            if (baseUs == Long.MIN_VALUE || presentationTimeUs < baseUs) baseUs = presentationTimeUs
            val local = presentationTimeUs - baseUs
            val p = (local.toFloat() / durationUs.coerceAtLeast(1)).coerceIn(0f, 1f)
            var scale = 1f
            var tx = 0f
            when (motion) {
                MotionPreset.ZOOM_IN -> scale = 1f + 0.25f * p
                MotionPreset.ZOOM_OUT -> scale = 1.25f - 0.25f * p
                MotionPreset.PAN_LEFT -> { scale = 1.2f; tx = 0.15f - 0.3f * p }
                MotionPreset.PAN_RIGHT -> { scale = 1.2f; tx = -0.15f + 0.3f * p }
                MotionPreset.NONE -> Unit
            }
            val t = (local.toFloat() / TRANSITION_US).coerceIn(0f, 1f)
            val ease = 1f - (1f - t) * (1f - t)
            when (transitionIn) {
                TransitionType.ZOOM -> scale *= 1f + 0.35f * (1f - ease)
                TransitionType.SLIDE -> tx += 2f * (1f - ease)
                else -> Unit
            }
            return Matrix().apply {
                postScale(scale, scale)
                postTranslate(tx, 0f)
            }
        }
    }

    /** Fade from black / flash from white at the start, fade to black at the end. */
    private class ClipFade(
        private val transitionIn: TransitionType,
        private val fadeOut: Boolean,
        private val durationUs: Long,
    ) : RgbMatrix {
        private var baseUs = Long.MIN_VALUE

        override fun getMatrix(presentationTimeUs: Long, useHdr: Boolean): FloatArray {
            if (baseUs == Long.MIN_VALUE || presentationTimeUs < baseUs) baseUs = presentationTimeUs
            val local = presentationTimeUs - baseUs
            val inK = if (transitionIn == TransitionType.FADE || transitionIn == TransitionType.FLASH) {
                (local.toFloat() / TRANSITION_US).coerceIn(0f, 1f)
            } else 1f
            val outK = if (fadeOut) ((durationUs - local).toFloat() / TRANSITION_US).coerceIn(0f, 1f) else 1f
            val m = FloatArray(16)
            if (transitionIn == TransitionType.FLASH && inK < 1f) {
                val k = inK
                m[0] = k; m[5] = k; m[10] = k; m[15] = 1f
                m[12] = 1f - k; m[13] = 1f - k; m[14] = 1f - k
            } else {
                val k = inK * outK
                m[0] = k; m[5] = k; m[10] = k; m[15] = 1f
            }
            return m
        }
    }

    fun audioProcessors(project: Project, clip: Clip): List<AudioProcessor> {
        val processors = mutableListOf<AudioProcessor>()
        if (clip.speed != 1f) {
            processors += SonicAudioProcessor().apply {
                setSpeed(clip.speed)
                setPitch(1f)
            }
        }
        if (project.originalVolume != 1f) processors += volumeProcessor(project.originalVolume)
        return processors
    }

    fun volumeProcessor(volume: Float): AudioProcessor =
        ChannelMixingAudioProcessor().apply {
            putChannelMixingMatrix(ChannelMixingMatrix.create(1, 1).scaleBy(volume))
            putChannelMixingMatrix(ChannelMixingMatrix.create(2, 2).scaleBy(volume))
        }

    /**
     * Builds the crop window (in normalized device coordinates) that matches [targetRatio],
     * shrunk by [zoom] and moved by the pan values.
     */
    private fun cropFor(
        srcW: Int, srcH: Int, targetRatio: Float, zoom: Float, panX: Float, panY: Float,
    ): Crop? {
        val srcRatio = srcW.toFloat() / srcH
        var fw = 1f
        var fh = 1f
        if (srcRatio > targetRatio) fw = targetRatio / srcRatio else fh = srcRatio / targetRatio
        val z = zoom.coerceIn(1f, 3f)
        fw /= z
        fh /= z
        if (fw >= 0.999f && fh >= 0.999f) return null
        val left = -1f + 2f * panX.coerceIn(0f, 1f) * (1f - fw)
        val top = 1f - 2f * panY.coerceIn(0f, 1f) * (1f - fh)
        return Crop(left, left + 2f * fw, top - 2f * fh, top)
    }

    private fun filterEffects(filter: FilterPreset): List<Effect> = when (filter) {
        FilterPreset.NONE -> emptyList()
        FilterPreset.VIVID -> listOf(
            HslAdjustment.Builder().adjustSaturation(35f).build(),
            Contrast(0.12f),
        )
        FilterPreset.WARM -> listOf(
            RgbAdjustment.Builder().setRedScale(1.12f).setGreenScale(1.03f).setBlueScale(0.85f).build(),
        )
        FilterPreset.COOL -> listOf(
            RgbAdjustment.Builder().setRedScale(0.88f).setGreenScale(1.0f).setBlueScale(1.15f).build(),
        )
        FilterPreset.VINTAGE -> listOf(SepiaMatrix, Contrast(-0.1f))
        FilterPreset.FADE -> listOf(
            Contrast(-0.25f),
            Brightness(0.06f),
            HslAdjustment.Builder().adjustSaturation(-30f).build(),
        )
        FilterPreset.DRAMA -> listOf(
            Contrast(0.3f),
            HslAdjustment.Builder().adjustSaturation(-15f).build(),
        )
        FilterPreset.BW -> listOf(RgbFilter.createGrayscaleFilter())
        FilterPreset.NOIR -> listOf(RgbFilter.createGrayscaleFilter(), Contrast(0.4f))
        FilterPreset.INVERT -> listOf(RgbFilter.createInvertedFilter())
    }

    /** Classic sepia tone, as a column-major 4x4 matrix. */
    private object SepiaMatrix : RgbMatrix {
        private val matrix = floatArrayOf(
            0.393f, 0.349f, 0.272f, 0f,
            0.769f, 0.686f, 0.534f, 0f,
            0.189f, 0.168f, 0.131f, 0f,
            0f, 0f, 0f, 1f,
        )

        override fun getMatrix(presentationTimeUs: Long, useHdr: Boolean): FloatArray = matrix
    }

    /** Text or emoji sticker that is only visible between its start and end time. */
    private class TimedTextOverlay(private val item: TextItem, outputWidth: Int) : TextOverlay() {
        private val text: SpannableString = SpannableString(item.text.ifBlank { " " }).apply {
            val end = length
            val base = if (item.isSticker) 0.16f else 0.065f
            val px = (outputWidth * base * item.size).toInt().coerceAtLeast(12)
            setSpan(AbsoluteSizeSpan(px), 0, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            setSpan(ForegroundColorSpan(item.color), 0, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            if (!item.isSticker) {
                setSpan(StyleSpan(android.graphics.Typeface.BOLD), 0, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
            if (item.background && !item.isSticker) {
                setSpan(BackgroundColorSpan(Color.argb(150, 0, 0, 0)), 0, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
        }

        private fun settings(alpha: Float): OverlaySettings = OverlaySettings.Builder()
            .setBackgroundFrameAnchor(
                (item.x * 2f - 1f).coerceIn(-1f, 1f),
                (1f - item.y * 2f).coerceIn(-1f, 1f),
            )
            .setAlphaScale(alpha)
            .build()

        private val visible = settings(1f)
        private val hidden = settings(0f)

        override fun getText(presentationTimeUs: Long): SpannableString = text

        override fun getOverlaySettings(presentationTimeUs: Long): OverlaySettings {
            val ms = presentationTimeUs / 1000
            return if (ms >= item.startMs && ms <= item.endMs) visible else hidden
        }
    }
}
