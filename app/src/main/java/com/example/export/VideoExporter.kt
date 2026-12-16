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
import com.example.models.FramingAspect
import com.example.models.FramingSettings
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
import kotlin.math.roundToInt

/**
 * High-speed MP4 video exporter using SequentialFrameReader + MediaCodec H.264 Surface encoding.
 * Supports Dynamic Auto-Framing (Original / 9:16 Reels / 1:1 Square), stabilization, and attached layers.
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
        framing: FramingSettings,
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

            val (encW, encH) = computeExportDimensions(metadata.width, metadata.height, framing.aspect)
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

            val maxSrcDecodeW = metadata.width.coerceIn(720, 1920)
            val seqReader = decoder.openSequentialStream(startF, maxSrcDecodeW)
            val startTimeNs = System.nanoTime()

            try {
                for ((idxOffset, frame) in (startF..endF).withIndex()) {
                    currentCoroutineContext().ensureActive()

                    val bmp = seqReader?.nextFrame(frame)
                        ?: decoder.getFrame(frame, maxDecodeWidth = maxSrcDecodeW)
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
                            framing = framing,
                            applyStabilization = applyStabilization
                        )
                    } finally {
                        surface.unlockCanvasAndPost(canvas)
                    }

                    if (seqReader != null && decoder.getCachedFrame(frame) !== bmp) {
                        bmp.recycle()
                    }

                    drainEncoder(false)

                    val elapsedSec = ((System.nanoTime() - startTimeNs) / 1_000_000_000.0).coerceAtLeast(0.05)
                    val renderFps = ((idxOffset + 1) / elapsedSec).toFloat()
                    onProgress(
                        ExportProgress(
                            currentFrame = idxOffset + 1,
                            totalFrames = totalToRender,
                            fps = renderFps,
                            stageLabel = "Rendering ${encW}x${encH} ${framing.aspect.shortLabel}"
                        )
                    )
                }
                drainEncoder(true)
            } finally {
                runCatching { seqReader?.close() }
                runCatching { encoder.stop() }
                runCatching { encoder.release() }
                runCatching { surface.release() }
                if (muxerStarted) {
                    runCatching { muxer.stop() }
                }
                runCatching { muxer.release() }
            }

            saveVideoToGallery(context, tempFile, fileName)
        }
    }

    fun computeExportDimensions(srcW: Int, srcH: Int, aspect: FramingAspect): Pair<Int, Int> {
        val (rawW, rawH) = when (aspect) {
            FramingAspect.ORIGINAL -> {
                val scale = if (srcW > 1920) 1920f / srcW.toFloat() else 1f
                (srcW * scale).roundToInt() to (srcH * scale).roundToInt()
            }
            FramingAspect.VERTICAL_9_16 -> 720 to 1280
            FramingAspect.PORTRAIT_4_5 -> 720 to 896
            FramingAspect.SQUARE_1_1 -> 1080 to 1080
            FramingAspect.LANDSCAPE_16_9 -> 1280 to 720
        }
        val alignedW = ((rawW.coerceAtLeast(64)) / 16) * 16
        val alignedH = ((rawH.coerceAtLeast(64)) / 16) * 16
        return alignedW to alignedH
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
