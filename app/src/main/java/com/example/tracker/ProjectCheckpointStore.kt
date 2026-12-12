package com.example.tracker

import android.content.Context
import android.net.Uri
import androidx.compose.ui.graphics.Color
import com.example.models.AttachedLayer
import com.example.models.EngineSettings
import com.example.models.FramingAspect
import com.example.models.FramingSettings
import com.example.models.KeyframeData
import com.example.models.LayerType
import com.example.models.PlanarCorners
import com.example.models.SmoothingMethod
import com.example.models.TrackerInstance
import com.example.models.TrackingMode
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Persists tracking progress, keyframes, layers, framing settings, and trim points locally
 * so work resumes seamlessly across backgrounding.
 */
class ProjectCheckpointStore(private val context: Context) {

    data class SavedSession(
        val videoUri: Uri,
        val currentFrame: Int,
        val inFrame: Int,
        val outFrame: Int,
        val selectedTrackerId: String?,
        val trackers: List<TrackerInstance>,
        val layers: List<AttachedLayer>,
        val settings: EngineSettings,
        val framing: FramingSettings
    )

    private val sessionFile: File
        get() {
            val dir = File(context.filesDir, "projects")
            if (!dir.exists()) dir.mkdirs()
            return File(dir, "last_session.json")
        }

    fun saveSession(
        videoUri: Uri,
        currentFrame: Int,
        inFrame: Int,
        outFrame: Int,
        selectedTrackerId: String?,
        trackers: List<TrackerInstance>,
        layers: List<AttachedLayer>,
        settings: EngineSettings,
        framing: FramingSettings = FramingSettings()
    ) {
        runCatching {
            val root = JSONObject().apply {
                put("videoUri", videoUri.toString())
                put("currentFrame", currentFrame)
                put("inFrame", inFrame)
                put("outFrame", outFrame)
                put("selectedTrackerId", selectedTrackerId ?: "")
                put("settings", JSONObject().apply {
                    put("autoUpdateIntervalFrames", settings.autoUpdateIntervalFrames)
                    put("confidenceThreshold", settings.confidenceThreshold.toDouble())
                    put("downscaleWidth", settings.downscaleWidth)
                    put("thermalThrottleEnabled", settings.thermalThrottleEnabled)
                    put("showMotionTrail", settings.showMotionTrail)
                    put("showSearchBoxes", settings.showSearchBoxes)
                    put("showHudMetrics", settings.showHudMetrics)
                    put("previewStabilized", settings.previewStabilized)
                })
                put("framing", JSONObject().apply {
                    put("aspect", framing.aspect.name)
                    put("zoom", framing.zoom.toDouble())
                    put("panOffsetX", framing.panOffsetX.toDouble())
                    put("panOffsetY", framing.panOffsetY.toDouble())
                    put("autoFrameFollow", framing.autoFrameFollow)
                    put("autoFrameDamping", framing.autoFrameDamping.toDouble())
                    put("autoFrameHeadroomY", framing.autoFrameHeadroomY.toDouble())
                    put("stabilizeStrength", framing.stabilizeStrength.toDouble())
                    put("stabilizeAutoZoom", framing.stabilizeAutoZoom)
                })
                put("trackers", JSONArray().apply {
                    trackers.forEach { t ->
                        put(JSONObject().apply {
                            put("id", t.id)
                            put("name", t.name)
                            put("colorArgb", colorToArgb(t.color))
                            put("mode", t.mode.name)
                            put("anchorFrame", t.anchorFrame)
                            put("patternRadiusNorm", t.patternRadiusNorm.toDouble())
                            put("searchRadiusNorm", t.searchRadiusNorm.toDouble())
                            put("smoothingMethod", t.smoothingMethod.name)
                            put("smoothingStrength", t.smoothingStrength.toDouble())
                            put("isEnabled", t.isEnabled)
                            put("keyframes", JSONArray().apply {
                                t.keyframes.values.sortedBy { it.frameIndex }.forEach { kf ->
                                    put(JSONObject().apply {
                                        put("f", kf.frameIndex)
                                        put("x", kf.x.toDouble())
                                        put("y", kf.y.toDouble())
                                        put("s", kf.scale.toDouble())
                                        put("r", kf.rotationDeg.toDouble())
                                        put("c", kf.confidence.toDouble())
                                        put("m", kf.isManualKeyframe)
                                        put("lc", kf.isLowConfidence)
                                        kf.planarCorners?.let { pc ->
                                            put("pc", JSONArray().apply {
                                                put(pc.topLeftX.toDouble()); put(pc.topLeftY.toDouble())
                                                put(pc.topRightX.toDouble()); put(pc.topRightY.toDouble())
                                                put(pc.bottomRightX.toDouble()); put(pc.bottomRightY.toDouble())
                                                put(pc.bottomLeftX.toDouble()); put(pc.bottomLeftY.toDouble())
                                            })
                                        }
                                    })
                                }
                            })
                        })
                    }
                })
                put("layers", JSONArray().apply {
                    layers.forEach { l ->
                        put(JSONObject().apply {
                            put("id", l.id)
                            put("name", l.name)
                            put("type", l.type.name)
                            put("trackerId", l.trackerId)
                            put("offsetX", l.offsetX.toDouble())
                            put("offsetY", l.offsetY.toDouble())
                            put("scale", l.scale.toDouble())
                            put("rotationDeg", l.rotationDeg.toDouble())
                            put("opacity", l.opacity.toDouble())
                            put("textContent", l.textContent)
                            put("textColorArgb", l.textColorArgb)
                            put("textBgEnabled", l.textBgEnabled)
                            put("textBgColorArgb", l.textBgColorArgb)
                            put("textSizeSp", l.textSizeSp.toDouble())
                            put("imageUri", l.imageUri?.toString() ?: "")
                            put("effectWidthNorm", l.effectWidthNorm.toDouble())
                            put("effectHeightNorm", l.effectHeightNorm.toDouble())
                            put("effectIntensity", l.effectIntensity.toDouble())
                            put("isVisible", l.isVisible)
                        })
                    }
                })
            }
            sessionFile.writeText(root.toString())
        }
    }

    fun loadSession(): SavedSession? {
        return runCatching {
            val file = sessionFile
            if (!file.exists()) return null
            val root = JSONObject(file.readText())
            val uriStr = root.optString("videoUri", "")
            if (uriStr.isBlank()) return null

            val sObj = root.optJSONObject("settings")
            val settings = if (sObj != null) {
                EngineSettings(
                    autoUpdateIntervalFrames = sObj.optInt("autoUpdateIntervalFrames", 5),
                    confidenceThreshold = sObj.optDouble("confidenceThreshold", 0.58).toFloat(),
                    downscaleWidth = sObj.optInt("downscaleWidth", 480),
                    thermalThrottleEnabled = sObj.optBoolean("thermalThrottleEnabled", true),
                    showMotionTrail = sObj.optBoolean("showMotionTrail", true),
                    showSearchBoxes = sObj.optBoolean("showSearchBoxes", true),
                    showHudMetrics = sObj.optBoolean("showHudMetrics", true),
                    previewStabilized = sObj.optBoolean("previewStabilized", true)
                )
            } else EngineSettings()

            val fObj = root.optJSONObject("framing")
            val framing = if (fObj != null) {
                FramingSettings(
                    aspect = runCatching { FramingAspect.valueOf(fObj.optString("aspect", "ORIGINAL")) }
                        .getOrDefault(FramingAspect.ORIGINAL),
                    zoom = fObj.optDouble("zoom", 1.0).toFloat(),
                    panOffsetX = fObj.optDouble("panOffsetX", 0.0).toFloat(),
                    panOffsetY = fObj.optDouble("panOffsetY", 0.0).toFloat(),
                    autoFrameFollow = fObj.optBoolean("autoFrameFollow", false),
                    autoFrameDamping = fObj.optDouble("autoFrameDamping", 0.65).toFloat(),
                    autoFrameHeadroomY = fObj.optDouble("autoFrameHeadroomY", -0.04).toFloat(),
                    stabilizeStrength = fObj.optDouble("stabilizeStrength", 0.85).toFloat(),
                    stabilizeAutoZoom = fObj.optBoolean("stabilizeAutoZoom", true)
                )
            } else FramingSettings()

            val trackers = mutableListOf<TrackerInstance>()
            val tArr = root.optJSONArray("trackers") ?: JSONArray()
            for (i in 0 until tArr.length()) {
                val tObj = tArr.getJSONObject(i)
                val kfArr = tObj.optJSONArray("keyframes") ?: JSONArray()
                val kfMap = mutableMapOf<Int, KeyframeData>()
                for (k in 0 until kfArr.length()) {
                    val ko = kfArr.getJSONObject(k)
                    val pcArr = ko.optJSONArray("pc")
                    val pc = if (pcArr != null && pcArr.length() == 8) {
                        PlanarCorners(
                            pcArr.getDouble(0).toFloat(), pcArr.getDouble(1).toFloat(),
                            pcArr.getDouble(2).toFloat(), pcArr.getDouble(3).toFloat(),
                            pcArr.getDouble(4).toFloat(), pcArr.getDouble(5).toFloat(),
                            pcArr.getDouble(6).toFloat(), pcArr.getDouble(7).toFloat()
                        )
                    } else null
                    val fIdx = ko.getInt("f")
                    kfMap[fIdx] = KeyframeData(
                        frameIndex = fIdx,
                        x = ko.getDouble("x").toFloat(),
                        y = ko.getDouble("y").toFloat(),
                        scale = ko.optDouble("s", 1.0).toFloat(),
                        rotationDeg = ko.optDouble("r", 0.0).toFloat(),
                        confidence = ko.optDouble("c", 1.0).toFloat(),
                        isManualKeyframe = ko.optBoolean("m", false),
                        isLowConfidence = ko.optBoolean("lc", false),
                        planarCorners = pc
                    )
                }
                val rawTracker = TrackerInstance(
                    id = tObj.getString("id"),
                    name = tObj.getString("name"),
                    color = Color(tObj.getInt("colorArgb")),
                    mode = runCatching { TrackingMode.valueOf(tObj.getString("mode")) }
                        .getOrDefault(TrackingMode.POSITION),
                    anchorFrame = tObj.optInt("anchorFrame", 0),
                    patternRadiusNorm = tObj.optDouble("patternRadiusNorm", 0.05).toFloat(),
                    searchRadiusNorm = tObj.optDouble("searchRadiusNorm", 0.13).toFloat(),
                    smoothingMethod = runCatching { SmoothingMethod.valueOf(tObj.getString("smoothingMethod")) }
                        .getOrDefault(SmoothingMethod.KALMAN),
                    smoothingStrength = tObj.optDouble("smoothingStrength", 0.40).toFloat(),
                    keyframes = kfMap,
                    isEnabled = tObj.optBoolean("isEnabled", true)
                )
                trackers.add(PathProcessor.applySmoothing(rawTracker))
            }

            val layers = mutableListOf<AttachedLayer>()
            val lArr = root.optJSONArray("layers") ?: JSONArray()
            for (i in 0 until lArr.length()) {
                val lo = lArr.getJSONObject(i)
                val imgStr = lo.optString("imageUri", "")
                layers.add(
                    AttachedLayer(
                        id = lo.getString("id"),
                        name = lo.getString("name"),
                        type = runCatching { LayerType.valueOf(lo.getString("type")) }
                            .getOrDefault(LayerType.TEXT),
                        trackerId = lo.getString("trackerId"),
                        offsetX = lo.optDouble("offsetX", 0.0).toFloat(),
                        offsetY = lo.optDouble("offsetY", -0.08).toFloat(),
                        scale = lo.optDouble("scale", 1.0).toFloat(),
                        rotationDeg = lo.optDouble("rotationDeg", 0.0).toFloat(),
                        opacity = lo.optDouble("opacity", 1.0).toFloat(),
                        textContent = lo.optString("textContent", "TRACKED LABEL"),
                        textColorArgb = lo.optInt("textColorArgb", 0xFFF59E0B.toInt()),
                        textBgEnabled = lo.optBoolean("textBgEnabled", true),
                        textBgColorArgb = lo.optInt("textBgColorArgb", 0xCC111113.toInt()),
                        textSizeSp = lo.optDouble("textSizeSp", 28.0).toFloat(),
                        imageUri = if (imgStr.isNotBlank()) Uri.parse(imgStr) else null,
                        effectWidthNorm = lo.optDouble("effectWidthNorm", 0.14).toFloat(),
                        effectHeightNorm = lo.optDouble("effectHeightNorm", 0.10).toFloat(),
                        effectIntensity = lo.optDouble("effectIntensity", 0.65).toFloat(),
                        isVisible = lo.optBoolean("isVisible", true)
                    )
                )
            }

            SavedSession(
                videoUri = Uri.parse(uriStr),
                currentFrame = root.optInt("currentFrame", 0),
                inFrame = root.optInt("inFrame", 0),
                outFrame = root.optInt("outFrame", 0),
                selectedTrackerId = root.optString("selectedTrackerId", "").ifBlank { null },
                trackers = trackers,
                layers = layers,
                settings = settings,
                framing = framing
            )
        }.getOrNull()
    }

    private fun colorToArgb(c: Color): Int {
        val a = (c.alpha * 255).toInt().coerceIn(0, 255)
        val r = (c.red * 255).toInt().coerceIn(0, 255)
        val g = (c.green * 255).toInt().coerceIn(0, 255)
        val b = (c.blue * 255).toInt().coerceIn(0, 255)
        return (a shl 24) or (r shl 16) or (g shl 8) or b
    }
}
