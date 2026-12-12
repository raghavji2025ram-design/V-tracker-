package com.example.export

import android.content.ContentValues
import android.content.Context
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import com.example.models.AttachedLayer
import com.example.models.ExportProgress
import com.example.models.TrackerInstance
import com.example.models.VideoMetadata
import com.example.tracker.VideoFrameDecoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Renders the video frame-by-frame with stabilization and attached layers (Text, Image, Blur, Mosaic),
 * encodes H.264 MP4 via MediaCodec + MediaMuxer, and saves directly to the device Gallery (Movies/TrackLab).
 */
object VideoExporter {

    data class VideoExportResult(
        val uri: Uri,
        val displayLocation: String
    )

    suspend fun exportVideo(
        context: Context,
        decoder: VideoFrameDecoder,
        metadata: VideoMetadata,
        inFrame: Int,
        outFrame: Int,
        trackers: List<TrackerInstance>,
        layers: List<AttachedLayer>,
        applyStabilization: Boolean,
        onProgress: (ExportProgress) -> Unit
    ): Result<VideoExportResult> = withContext(Dispatchers.Default) {
        runCatching {
            val cacheDir = File(context.cacheDir, "exports")
            if (!cacheDir.exists()) cacheDir.mkdirs()
            val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
            val fileName = "TrackLab_Render_${stamp}.mp4"
            val tempFile = File(cacheDir, fileName)
            if (tempFile.exists()) tempFile.delete()

            // Cap export width at 1920 for reliable hardware encoder profile across all Android devices & align to 16px
            val scale = if (metadata.width > 1920) 1920f / metadata.width.toFloat() else 1f
            val encW = (((metadata.width * scale).roundToInt()).coerceAtLeast(64) / 16) * 16
            val encH = (((metadata.height * scale).roundToInt()).coerceAtLeast(64) / 16) * 16
            val fpsInt = metadata.fps.roundToInt().coerceIn(12, 60)
            val bitRate = (encW * encH * 6).coerceIn(2_500_000, 14_000_000)

            val startF = inFrame.coerceIn(0, metadata.totalFrames - 1)
            val endF = outFrame.coerceIn(startF, metadata.totalFrames - 1)
            val totalToRender = (endF - startF + 1).coerceAtLeast(1)

            val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, encW, encH).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
                setInteger(MediaFormat.KEY_BIT_RATE, bitRate)
                setInteger(MediaFormat.KEY_FRAME_RATE, fpsInt)
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
            }

            val encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
            encoder.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            val surface = encoder.createInputSurface()
            encoder.start()

            val muxer = MediaMuxer(tempFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            var trackIndex = -1
            var muxerStarted = false
            var encodedFrameIdx = 0L
            val frameDurationUs = 1_000_000L / fpsInt
            val bufferInfo = MediaCodec.BufferInfo()

            fun drainEncoder(endOfStream: Boolean) {
                if (endOfStream) encoder.signalEndOfInputStream()
                while (true) {
                    val idx = encoder.dequeueOutputBuffer(bufferInfo, if (endOfStream) 10_000L else 0L)
                    when {
                        idx == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                            if (!endOfStream) break
                        }
                        idx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            if (!muxerStarted) {
                                trackIndex = muxer.addTrack(encoder.outputFormat)
                                muxer.start()
                                muxerStarted = true
                            }
                        }
                        idx >= 0 -> {
                            val outBuf = encoder.getOutputBuffer(idx)
                            if (outBuf != null && (bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0 && bufferInfo.size > 0 && muxerStarted) {
                                outBuf.position(bufferInfo.offset)
                                outBuf.limit(bufferInfo.offset + bufferInfo.size)
                                bufferInfo.presentationTimeUs = encodedFrameIdx * frameDurationUs
                                encodedFrameIdx++
                                muxer.writeSampleData(trackIndex, outBuf, bufferInfo)
                            }
                            encoder.releaseOutputBuffer(idx, false)
                            if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break
                        }
                    }
                }
            }

            val startTimeNs = System.nanoTime()
            try {
                for ((idxOffset, frame) in (startF..endF).withIndex()) {
                    currentCoroutineContext().ensureActive()

                    val bmp = decoder.getFrame(frame, maxDecodeWidth = encW)
                        ?: throw IllegalStateException("Failed to decode frame $frame")

                    val canvas = surface.lockCanvas(null)
                    try {
                        LayerRenderer.renderFrameToCanvas(
                            canvas = canvas,
                            sourceFrame = bmp,
                            canvasWidth = encW,
                            canvasHeight = encH,
                            frameIndex = frame,
                            trackers = trackers,
                            layers = layers,
                            applyStabilization = applyStabilization
                        )
                    } finally {
                        surface.unlockCanvasAndPost(canvas)
                    }

                    drainEncoder(false)

                    val elapsedSec = ((System.nanoTime() - startTimeNs) / 1_000_000_000.0).coerceAtLeast(0.05)
                    val renderFps = ((idxOffset + 1) / elapsedSec).toFloat()
                    onProgress(
                        ExportProgress(
                            currentFrame = idxOffset + 1,
                            totalFrames = totalToRender,
                            fps = renderFps,
                            stageLabel = "Rendering ${encW}x${encH} MP4"
                        )
                    )
                }
                drainEncoder(true)
            } finally {
                runCatching { encoder.stop() }
                runCatching { encoder.release() }
                runCatching { surface.release() }
                if (muxerStarted) {
                    runCatching { muxer.stop() }
                }
                runCatching { muxer.release() }
            }

            // Save to Gallery via MediaStore.Video (zero storage permission needed on API 29+)
            saveVideoToGallery(context, tempFile, fileName)
        }
    }

    private fun saveVideoToGallery(context: Context, tempFile: File, fileName: String): VideoExportResult {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, fileName)
                put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/TrackLab")
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }
            val resolver = context.contentResolver
            val galleryUri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
            if (galleryUri != null) {
                resolver.openOutputStream(galleryUri)?.use { out ->
                    tempFile.inputStream().use { input -> input.copyTo(out) }
                }
                values.clear()
                values.put(MediaStore.Video.Media.IS_PENDING, 0)
                resolver.update(galleryUri, values, null, null)
                tempFile.delete()
                return VideoExportResult(galleryUri, "Movies/TrackLab/$fileName")
            }
        }

        val shareUri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", tempFile)
        return VideoExportResult(shareUri, tempFile.absolutePath)
    }
}
