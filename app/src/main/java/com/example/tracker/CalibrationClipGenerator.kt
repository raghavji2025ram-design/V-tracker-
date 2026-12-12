package com.example.tracker

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Generates a genuine H.264 MP4 calibration test clip on-device via MediaCodec + MediaMuxer
 * featuring textured fiducial markers, handheld camera shake, rotation, and scale motion
 * so optical flow tracking can be verified immediately even without gallery clips.
 */
object CalibrationClipGenerator {

    suspend fun generateClip(context: Context): Result<Uri> = withContext(Dispatchers.IO) {
        runCatching {
            val outDir = File(context.cacheDir, "exports")
            if (!outDir.exists()) outDir.mkdirs()
            val outFile = File(outDir, "calibration_handheld_24fps.mp4")
            if (outFile.exists()) outFile.delete()

            val width = 960
            val height = 540
            val fps = 24
            val totalFrames = 120 // 5.0 seconds
            val bitRate = 4_000_000

            val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
                setInteger(MediaFormat.KEY_BIT_RATE, bitRate)
                setInteger(MediaFormat.KEY_FRAME_RATE, fps)
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
            }

            val encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
            encoder.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            val inputSurface = encoder.createInputSurface()
            encoder.start()

            val muxer = MediaMuxer(outFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            var trackIndex = -1
            var muxerStarted = false
            var encodedFrameIdx = 0L
            val frameDurationUs = 1_000_000L / fps
            val bufferInfo = MediaCodec.BufferInfo()

            val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
            val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(44, 46, 52)
                strokeWidth = 2f
            }
            val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(78, 82, 92)
            }
            val cardPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(225, 228, 234)
            }
            val markerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(245, 158, 11)
            }
            val darkPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(22, 22, 26)
            }
            val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(28, 28, 32)
                textSize = 26f
                isFakeBoldText = true
            }
            val hudPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(156, 160, 172)
                textSize = 20f
            }

            fun drainEncoder(endOfStream: Boolean) {
                if (endOfStream) encoder.signalEndOfInputStream()
                while (true) {
                    val outIdx = encoder.dequeueOutputBuffer(bufferInfo, if (endOfStream) 10_000L else 0L)
                    when {
                        outIdx == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                            if (!endOfStream) break
                        }
                        outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            if (!muxerStarted) {
                                trackIndex = muxer.addTrack(encoder.outputFormat)
                                muxer.start()
                                muxerStarted = true
                            }
                        }
                        outIdx >= 0 -> {
                            val encoded = encoder.getOutputBuffer(outIdx)
                            if (encoded != null && (bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0 && bufferInfo.size > 0 && muxerStarted) {
                                encoded.position(bufferInfo.offset)
                                encoded.limit(bufferInfo.offset + bufferInfo.size)
                                bufferInfo.presentationTimeUs = encodedFrameIdx * frameDurationUs
                                encodedFrameIdx++
                                muxer.writeSampleData(trackIndex, encoded, bufferInfo)
                            }
                            encoder.releaseOutputBuffer(outIdx, false)
                            if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break
                        }
                    }
                }
            }

            try {
                for (f in 0 until totalFrames) {
                    val canvas: Canvas = inputSurface.lockCanvas(null)
                    try {
                        val t = f.toFloat() / totalFrames.toFloat()
                        val shakeX = (sin(f * 0.72) * 8.0 + cos(f * 1.45) * 4.0).toFloat()
                        val shakeY = (cos(f * 0.63) * 6.0 + sin(f * 1.8) * 3.5).toFloat()

                        bgPaint.color = Color.rgb(24, 25, 29)
                        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), bgPaint)

                        canvas.save()
                        canvas.translate(shakeX, shakeY)

                        // Textured background studio grid for rich optical features
                        for (gx in -60..width + 60 step 60) {
                            canvas.drawLine(gx.toFloat(), -60f, gx.toFloat(), height + 60f, gridPaint)
                        }
                        for (gy in -60..height + 60 step 60) {
                            canvas.drawLine(-60f, gy.toFloat(), width + 60f, gy.toFloat(), gridPaint)
                        }
                        for (gx in 30 until width step 60) {
                            for (gy in 30 until height step 60) {
                                canvas.drawCircle(gx.toFloat(), gy.toFloat(), 3.5f, dotPaint)
                            }
                        }

                        // Moving high-contrast fiducial target card (translation + slight rotation + scale)
                        val cx = width * 0.25f + t * (width * 0.48f) + sin(t * 2f * PI.toFloat()) * 42f
                        val cy = height * 0.52f + cos(t * 2f * PI.toFloat()) * 64f
                        val rotDeg = sin(t * 2f * PI.toFloat()) * 14f
                        val sc = 1f + 0.14f * sin(t * PI.toFloat())

                        canvas.save()
                        canvas.translate(cx, cy)
                        canvas.rotate(rotDeg)
                        canvas.scale(sc, sc)

                        val rect = RectF(-95f, -62f, 95f, 62f)
                        canvas.drawRoundRect(rect, 8f, 8f, cardPaint)
                        // High-contrast checkerboard fiducial pattern in center for crisp NCC lock
                        canvas.drawRect(-72f, -38f, -18f, 16f, darkPaint)
                        canvas.drawRect(-72f, -38f, -45f, -11f, markerPaint)
                        canvas.drawRect(-45f, -11f, -18f, 16f, markerPaint)
                        canvas.drawCircle(-45f, -11f, 6f, darkPaint)

                        canvas.drawText("TARGET-01", -6f, -6f, labelPaint)
                        canvas.drawText("FIDUCIAL", -6f, 22f, labelPaint)
                        canvas.restore()

                        // Secondary orbiting target for multi-tracker testing
                        val tx2 = width * 0.72f - t * (width * 0.35f)
                        val ty2 = height * 0.28f + sin(t * 4f * PI.toFloat()) * 32f
                        canvas.save()
                        canvas.translate(tx2, ty2)
                        canvas.drawCircle(0f, 0f, 34f, markerPaint)
                        canvas.drawCircle(0f, 0f, 20f, darkPaint)
                        canvas.drawCircle(0f, 0f, 9f, markerPaint)
                        canvas.restore()

                        canvas.restore()
                        canvas.drawText(String.format("CALIBRATION CLIP  F%03d/120  24.0 FPS", f + 1), 24f, 34f, hudPaint)
                    } finally {
                        inputSurface.unlockCanvasAndPost(canvas)
                    }

                    // Set presentation timestamp cleanly via drain loop
                    drainEncoder(false)
                }
                drainEncoder(true)
            } finally {
                runCatching { encoder.stop() }
                runCatching { encoder.release() }
                runCatching { inputSurface.release() }
                if (muxerStarted) {
                    runCatching { muxer.stop() }
                }
                runCatching { muxer.release() }
            }

            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", outFile)
        }
    }
}
