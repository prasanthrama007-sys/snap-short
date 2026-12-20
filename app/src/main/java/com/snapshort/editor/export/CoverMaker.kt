package com.snapshort.editor.export

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import com.snapshort.editor.model.Clip
import com.snapshort.editor.model.Project

enum class CoverStyle(val label: String) {
    CLEAN("Clean"),
    BOLD_BOTTOM("Bold bottom"),
    CENTER_BOX("Center box"),
    TOP_BANNER("Top banner"),
}

/** Builds a cover/thumbnail image from a video frame plus a styled title. */
object CoverMaker {

    fun render(context: Context, project: Project, clip: Clip, atMs: Long, title: String, style: CoverStyle): Bitmap? {
        val retriever = MediaMetadataRetriever()
        val grabbed: Bitmap?
        try {
            retriever.setDataSource(context, clip.uri)
            grabbed = retriever.getFrameAtTime(atMs * 1000, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
        } finally {
            retriever.release()
        }
        val frame = grabbed ?: return null

        val (rw, rh) = project.outputRatio()
        val outW = 1080
        val outH = (1080L * rh / rw).toInt()
        val out = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.drawColor(Color.BLACK)

        // Centre-crop the frame to the output shape.
        val scale = maxOf(outW.toFloat() / frame.width, outH.toFloat() / frame.height)
        val m = Matrix().apply {
            postScale(scale, scale)
            postTranslate((outW - frame.width * scale) / 2f, (outH - frame.height * scale) / 2f)
        }
        canvas.drawBitmap(frame, m, Paint(Paint.FILTER_BITMAP_FLAG))
        frame.recycle()

        if (title.isNotBlank() && style != CoverStyle.CLEAN) drawTitle(canvas, outW, outH, title.trim(), style)
        return out
    }

    private fun drawTitle(canvas: Canvas, w: Int, h: Int, title: String, style: CoverStyle) {
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textSize = w * 0.095f
            setShadowLayer(12f, 0f, 4f, Color.argb(200, 0, 0, 0))
        }
        val maxWidth = (w * 0.86f).toInt()
        val text = title.uppercase()
        val layout = StaticLayout.Builder.obtain(text, 0, text.length, paint, maxWidth)
            .setAlignment(Layout.Alignment.ALIGN_CENTER)
            .setLineSpacing(0f, 0.95f)
            .build()
        val textH = layout.height.toFloat()
        val left = (w - maxWidth) / 2f
        val top = when (style) {
            CoverStyle.BOLD_BOTTOM -> {
                val gradTop = h * 0.55f
                val bg = Paint().apply {
                    shader = LinearGradient(0f, gradTop, 0f, h.toFloat(), Color.TRANSPARENT, Color.argb(220, 0, 0, 0), Shader.TileMode.CLAMP)
                }
                canvas.drawRect(0f, gradTop, w.toFloat(), h.toFloat(), bg)
                h * 0.80f - textH / 2f
            }
            CoverStyle.CENTER_BOX -> {
                val pad = w * 0.04f
                val t = (h - textH) / 2f
                val box = RectF(left - pad, t - pad, left + maxWidth + pad, t + textH + pad)
                canvas.drawRoundRect(box, pad, pad, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(235, 255, 0, 80) })
                t
            }
            CoverStyle.TOP_BANNER -> {
                val pad = w * 0.04f
                val t = h * 0.10f
                canvas.drawRect(0f, t - pad, w.toFloat(), t + textH + pad, Paint().apply { color = Color.argb(230, 255, 214, 0) })
                paint.color = Color.BLACK
                paint.clearShadowLayer()
                t
            }
            CoverStyle.CLEAN -> return
        }
        canvas.save()
        canvas.translate(left, top)
        layout.draw(canvas)
        canvas.restore()
    }

    fun saveToGallery(context: Context, bitmap: Bitmap): Uri? {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, "SnapShort_cover_${System.currentTimeMillis()}.jpg")
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/SnapShort")
            }
        }
        val collection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        } else {
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        }
        val uri = resolver.insert(collection, values) ?: return null
        resolver.openOutputStream(uri)?.use { bitmap.compress(Bitmap.CompressFormat.JPEG, 92, it) }
        return uri
    }
}
