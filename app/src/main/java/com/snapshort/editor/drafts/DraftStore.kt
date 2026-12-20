package com.snapshort.editor.drafts

import android.content.Context
import android.net.Uri
import com.snapshort.editor.model.Adjustments
import com.snapshort.editor.model.AspectRatioPreset
import com.snapshort.editor.model.ChromaKey
import com.snapshort.editor.model.Clip
import com.snapshort.editor.model.ExportQuality
import com.snapshort.editor.model.FilterPreset
import com.snapshort.editor.model.FitMode
import com.snapshort.editor.model.Framing
import com.snapshort.editor.model.KeyColor
import com.snapshort.editor.model.MotionPreset
import com.snapshort.editor.model.MusicTrack
import com.snapshort.editor.model.Project
import com.snapshort.editor.model.TextItem
import com.snapshort.editor.model.TransitionType
import com.snapshort.editor.model.VoiceOver
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class DraftSummary(
    val id: String,
    val name: String,
    val updatedAt: Long,
    val clipCount: Int,
    val durationMs: Long,
)

/** Saves projects as JSON files in app storage so edits survive closing the app. */
class DraftStore(context: Context) {

    private val dir = File(context.filesDir, "drafts").apply { mkdirs() }

    fun save(project: Project) {
        if (project.clips.isEmpty()) return
        val file = File(dir, "${project.id}.json")
        val tmp = File(dir, "${project.id}.json.tmp")
        tmp.writeText(toJson(project).toString())
        tmp.renameTo(file)
    }

    fun load(id: String): Project? = runCatching {
        fromJson(JSONObject(File(dir, "$id.json").readText()))
    }.getOrNull()

    fun delete(id: String) {
        File(dir, "$id.json").delete()
    }

    fun list(): List<DraftSummary> = dir.listFiles { f -> f.name.endsWith(".json") }
        .orEmpty()
        .mapNotNull { f ->
            runCatching {
                val p = fromJson(JSONObject(f.readText()))
                DraftSummary(p.id, p.name, p.updatedAt, p.clips.size, p.totalDurationMs)
            }.getOrNull()
        }
        .sortedByDescending { it.updatedAt }

    companion object {
        fun toJson(p: Project): JSONObject = JSONObject().apply {
            put("version", 1)
            put("id", p.id)
            put("name", p.name)
            put("updatedAt", p.updatedAt)
            put("aspect", p.aspect.name)
            put("fitMode", p.fitMode.name)
            put("filter", p.filter.name)
            put("quality", p.quality.name)
            put("originalVolume", p.originalVolume.toDouble())
            put("showSafeZone", p.showSafeZone)
            put("duckMusic", p.duckMusic)
            put("framing", JSONObject().apply {
                put("rotation", p.framing.rotation)
                put("flip", p.framing.flipHorizontal)
                put("zoom", p.framing.zoom.toDouble())
                put("panX", p.framing.panX.toDouble())
                put("panY", p.framing.panY.toDouble())
            })
            put("adjust", JSONObject().apply {
                put("brightness", p.adjustments.brightness.toDouble())
                put("contrast", p.adjustments.contrast.toDouble())
                put("saturation", p.adjustments.saturation.toDouble())
                put("hue", p.adjustments.hue.toDouble())
            })
            put("chroma", JSONObject().apply {
                put("enabled", p.chromaKey.enabled)
                put("key", p.chromaKey.key.name)
                put("threshold", p.chromaKey.threshold.toDouble())
                put("replace", p.chromaKey.replaceColor)
            })
            p.music?.let { m ->
                put("music", JSONObject().apply {
                    put("uri", m.uri.toString())
                    put("name", m.name)
                    put("volume", m.volume.toDouble())
                })
            }
            put("clips", JSONArray().apply {
                p.clips.forEach { c ->
                    put(JSONObject().apply {
                        put("id", c.id)
                        put("uri", c.uri.toString())
                        put("name", c.name)
                        put("durationMs", c.durationMs)
                        put("width", c.width)
                        put("height", c.height)
                        put("rotation", c.rotation)
                        put("trimStartMs", c.trimStartMs)
                        put("trimEndMs", c.trimEndMs)
                        put("speed", c.speed.toDouble())
                        put("transition", c.transition.name)
                        put("motion", c.motion.name)
                    })
                }
            })
            put("texts", JSONArray().apply {
                p.texts.forEach { t ->
                    put(JSONObject().apply {
                        put("id", t.id)
                        put("text", t.text)
                        put("startMs", t.startMs)
                        put("endMs", t.endMs)
                        put("x", t.x.toDouble())
                        put("y", t.y.toDouble())
                        put("size", t.size.toDouble())
                        put("color", t.color)
                        put("background", t.background)
                        put("sticker", t.isSticker)
                    })
                }
            })
            put("voiceOvers", JSONArray().apply {
                p.voiceOvers.forEach { v ->
                    put(JSONObject().apply {
                        put("id", v.id)
                        put("path", v.path)
                        put("startMs", v.startMs)
                        put("durationMs", v.durationMs)
                        put("volume", v.volume.toDouble())
                    })
                }
            })
        }

        private inline fun <reified E : Enum<E>> JSONObject.enumOr(key: String, default: E): E =
            runCatching { enumValueOf<E>(optString(key)) }.getOrDefault(default)

        private fun JSONObject.float(key: String, default: Float): Float = optDouble(key, default.toDouble()).toFloat()

        fun fromJson(o: JSONObject): Project {
            val fr = o.optJSONObject("framing") ?: JSONObject()
            val ad = o.optJSONObject("adjust") ?: JSONObject()
            val ch = o.optJSONObject("chroma") ?: JSONObject()
            val clips = o.optJSONArray("clips") ?: JSONArray()
            val texts = o.optJSONArray("texts") ?: JSONArray()
            val voices = o.optJSONArray("voiceOvers") ?: JSONArray()
            return Project(
                id = o.getString("id"),
                name = o.optString("name", "Untitled Short"),
                updatedAt = o.optLong("updatedAt"),
                aspect = o.enumOr("aspect", AspectRatioPreset.SHORTS_9_16),
                fitMode = o.enumOr("fitMode", FitMode.FILL),
                filter = o.enumOr("filter", FilterPreset.NONE),
                quality = o.enumOr("quality", ExportQuality.FHD_1080),
                originalVolume = o.float("originalVolume", 1f),
                showSafeZone = o.optBoolean("showSafeZone", true),
                duckMusic = o.optBoolean("duckMusic", true),
                framing = Framing(
                    rotation = fr.optInt("rotation"),
                    flipHorizontal = fr.optBoolean("flip"),
                    zoom = fr.float("zoom", 1f),
                    panX = fr.float("panX", 0.5f),
                    panY = fr.float("panY", 0.5f),
                ),
                adjustments = Adjustments(
                    brightness = ad.float("brightness", 0f),
                    contrast = ad.float("contrast", 0f),
                    saturation = ad.float("saturation", 0f),
                    hue = ad.float("hue", 0f),
                ),
                chromaKey = ChromaKey(
                    enabled = ch.optBoolean("enabled"),
                    key = ch.enumOr("key", KeyColor.GREEN),
                    threshold = ch.float("threshold", 0.18f),
                    replaceColor = ch.optInt("replace", 0xFF000000.toInt()),
                ),
                music = o.optJSONObject("music")?.let {
                    MusicTrack(Uri.parse(it.getString("uri")), it.optString("name", "Music"), it.float("volume", 0.6f))
                },
                clips = (0 until clips.length()).map { i ->
                    val c = clips.getJSONObject(i)
                    Clip(
                        id = c.getString("id"),
                        uri = Uri.parse(c.getString("uri")),
                        name = c.optString("name", "Clip"),
                        durationMs = c.getLong("durationMs"),
                        width = c.optInt("width", 1080),
                        height = c.optInt("height", 1920),
                        rotation = c.optInt("rotation"),
                        trimStartMs = c.optLong("trimStartMs"),
                        trimEndMs = c.optLong("trimEndMs", c.getLong("durationMs")),
                        speed = c.float("speed", 1f),
                        transition = c.enumOr("transition", TransitionType.NONE),
                        motion = c.enumOr("motion", MotionPreset.NONE),
                    )
                },
                texts = (0 until texts.length()).map { i ->
                    val t = texts.getJSONObject(i)
                    TextItem(
                        id = t.getString("id"),
                        text = t.optString("text"),
                        startMs = t.optLong("startMs"),
                        endMs = t.optLong("endMs", Long.MAX_VALUE),
                        x = t.float("x", 0.5f),
                        y = t.float("y", 0.5f),
                        size = t.float("size", 1f),
                        color = t.optInt("color", 0xFFFFFFFF.toInt()),
                        background = t.optBoolean("background", true),
                        isSticker = t.optBoolean("sticker"),
                    )
                },
                voiceOvers = (0 until voices.length()).map { i ->
                    val v = voices.getJSONObject(i)
                    VoiceOver(
                        id = v.getString("id"),
                        path = v.getString("path"),
                        startMs = v.optLong("startMs"),
                        durationMs = v.optLong("durationMs"),
                        volume = v.float("volume", 1f),
                    )
                }.filter { File(it.path).exists() },
            )
        }
    }
}
