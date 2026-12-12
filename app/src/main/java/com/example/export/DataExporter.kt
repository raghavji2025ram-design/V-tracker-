package com.example.export

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import com.example.models.AttachedLayer
import com.example.models.EngineSettings
import com.example.models.FramingSettings
import com.example.models.TrackerInstance
import com.example.models.VideoMetadata
import com.example.models.formatTimecode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Exports full tracking telemetry (raw + smoothed + confidence + planar corners) as JSON or CSV,
 * and builds shareable config/summary text for clipboard copy or sharing.
 */
object DataExporter {

    data class DataExportResult(
        val uri: Uri,
        val displayLocation: String,
        val mimeType: String
    )

    fun buildShareableConfigText(
        metadata: VideoMetadata?,
        trackers: List<TrackerInstance>,
        layers: List<AttachedLayer>,
        framing: FramingSettings,
        settings: EngineSettings,
        inFrame: Int,
        outFrame: Int
    ): String {
        val sb = StringBuilder()
        sb.appendLine("TrackLab Project Config")
        if (metadata != null) {
            sb.appendLine("Clip: ${metadata.displayName} (${metadata.width}x${metadata.height} @ ${String.format(Locale.US, "%.1f", metadata.fps)}fps)")
            sb.appendLine("Trim Range: F ${inFrame + 1}..${outFrame + 1} (${(outFrame - inFrame + 1).coerceAtLeast(1)} frames)")
        }
        sb.appendLine(
            "Framing: ${framing.aspect.label} | Zoom ${String.format(Locale.US, "%.2fx", framing.zoom)} | Auto-Follow: ${if (framing.autoFrameFollow) "ON" else "OFF"} | Stab Strength: ${(framing.stabilizeStrength * 100).toInt()}%"
        )
        sb.appendLine(
            "Engine: Auto-Update=${if (settings.autoUpdateIntervalFrames == 0) "Off" else "${settings.autoUpdateIntervalFrames}F"} | Conf Threshold=${(settings.confidenceThreshold * 100).toInt()}% | Pyramid=${settings.downscaleWidth}px"
        )
        trackers.forEach { t ->
            sb.appendLine(
                "- Tracker ${t.name}: mode=${t.mode.shortLabel}, smooth=${t.smoothingMethod.label} (${(t.smoothingStrength * 100).toInt()}%), keyframes=${t.keyframes.size}"
            )
        }
        layers.filter { it.isVisible }.forEach { l ->
            sb.appendLine("- Layer ${l.name} (${l.type.label}): scale=${String.format(Locale.US, "%.2f", l.scale)}, opacity=${(l.opacity * 100).toInt()}%")
        }
        return sb.toString().trim()
    }

    suspend fun exportJson(
        context: Context,
        metadata: VideoMetadata,
        trackers: List<TrackerInstance>
    ): Result<DataExportResult> = withContext(Dispatchers.IO) {
        runCatching {
            val root = JSONObject().apply {
                put("app", "TrackLab")
                put("clipName", metadata.displayName)
                put("width", metadata.width)
                put("height", metadata.height)
                put("fps", metadata.fps.toDouble())
                put("totalFrames", metadata.totalFrames)
                put("exportedAt", SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US).format(Date()))
                put("trackers", JSONArray().apply {
                    trackers.forEach { t ->
                        put(JSONObject().apply {
                            put("id", t.id)
                            put("name", t.name)
                            put("color", t.colorHex())
                            put("mode", t.mode.name)
                            put("smoothingMethod", t.smoothingMethod.name)
                            put("smoothingStrength", t.smoothingStrength.toDouble())
                            put("keyframes", JSONArray().apply {
                                t.keyframes.values.sortedBy { it.frameIndex }.forEach { kf ->
                                    put(JSONObject().apply {
                                        put("frame", kf.frameIndex)
                                        put("timecode", formatTimecode(kf.frameIndex, metadata.fps))
                                        put("rawX", kf.x.toDouble())
                                        put("rawY", kf.y.toDouble())
                                        put("rawPxX", (kf.x * metadata.width).toDouble())
                                        put("rawPxY", (kf.y * metadata.height).toDouble())
                                        put("smoothX", kf.smoothX.toDouble())
                                        put("smoothY", kf.smoothY.toDouble())
                                        put("smoothPxX", (kf.smoothX * metadata.width).toDouble())
                                        put("smoothPxY", (kf.smoothY * metadata.height).toDouble())
                                        put("scale", kf.smoothScale.toDouble())
                                        put("rotationDeg", kf.smoothRotationDeg.toDouble())
                                        put("confidence", kf.confidence.toDouble())
                                        put("isManualKeyframe", kf.isManualKeyframe)
                                        put("isLowConfidence", kf.isLowConfidence)
                                        kf.smoothPlanarCorners?.let { pc ->
                                            put("planarCorners", JSONObject().apply {
                                                put("tl", JSONArray(listOf(pc.topLeftX, pc.topLeftY)))
                                                put("tr", JSONArray(listOf(pc.topRightX, pc.topRightY)))
                                                put("br", JSONArray(listOf(pc.bottomRightX, pc.bottomRightY)))
                                                put("bl", JSONArray(listOf(pc.bottomLeftX, pc.bottomLeftY)))
                                            })
                                        }
                                    })
                                }
                            })
                        })
                    }
                })
            }

            val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
            val fileName = "tracklab_${stamp}.json"
            saveTextFile(context, fileName, "application/json", root.toString(2))
        }
    }

    suspend fun exportCsv(
        context: Context,
        metadata: VideoMetadata,
        trackers: List<TrackerInstance>
    ): Result<DataExportResult> = withContext(Dispatchers.IO) {
        runCatching {
            val sb = StringBuilder()
            sb.appendLine(
                "tracker_name,mode,frame,timecode,raw_x,raw_y,raw_px_x,raw_px_y,smooth_x,smooth_y,smooth_px_x,smooth_px_y,scale,rotation_deg,confidence,manual_keyframe,low_confidence"
            )
            trackers.forEach { t ->
                t.keyframes.values.sortedBy { it.frameIndex }.forEach { kf ->
                    sb.append(
                        String.format(
                            Locale.US,
                            "\"%s\",%s,%d,%s,%.6f,%.6f,%.2f,%.2f,%.6f,%.6f,%.2f,%.2f,%.4f,%.3f,%.4f,%b,%b\n",
                            t.name.replace("\"", "\"\""),
                            t.mode.name,
                            kf.frameIndex,
                            formatTimecode(kf.frameIndex, metadata.fps),
                            kf.x,
                            kf.y,
                            kf.x * metadata.width,
                            kf.y * metadata.height,
                            kf.smoothX,
                            kf.smoothY,
                            kf.smoothX * metadata.width,
                            kf.smoothY * metadata.height,
                            kf.smoothScale,
                            kf.smoothRotationDeg,
                            kf.confidence,
                            kf.isManualKeyframe,
                            kf.isLowConfidence
                        )
                    )
                }
            }

            val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
            val fileName = "tracklab_${stamp}.csv"
            saveTextFile(context, fileName, "text/csv", sb.toString())
        }
    }

    private fun saveTextFile(
        context: Context,
        fileName: String,
        mimeType: String,
        content: String
    ): DataExportResult {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                put(MediaStore.Downloads.MIME_TYPE, mimeType)
                put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/TrackLab")
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            if (uri != null) {
                resolver.openOutputStream(uri)?.use { it.write(content.toByteArray(Charsets.UTF_8)) }
                values.clear()
                values.put(MediaStore.Downloads.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
                return DataExportResult(uri, "Downloads/TrackLab/$fileName", mimeType)
            }
        }

        val dir = File(context.cacheDir, "exports")
        if (!dir.exists()) dir.mkdirs()
        val file = File(dir, fileName)
        file.writeText(content, Charsets.UTF_8)
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        return DataExportResult(uri, file.absolutePath, mimeType)
    }
}
