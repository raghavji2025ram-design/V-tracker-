package com.example.tracker

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import android.media.Image
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import android.util.LruCache
import com.example.models.VideoMetadata
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.Closeable
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/**
 * Thread-safe, frame-accurate video decoder with:
 * 1. Memory-bounded LRU cache for instantaneous timeline scrubbing
 * 2. Fast sequential MediaExtractor + MediaCodec YUV420 reader for O(N) forward tracking & export
 * 3. Automatic MediaMetadataRetriever fallback for random/backward access
 */
class VideoFrameDecoder(private val context: Context) {

    private var retriever: MediaMetadataRetriever? = null
    private var currentMetadata: VideoMetadata? = null
    private val decodeMutex = Mutex()

    // Memory-bounded LRU cache (~48 MB max) for instant timeline scrubbing & looping playback
    private val frameCache = object : LruCache<Int, Bitmap>(48 * 1024) {
        override fun sizeOf(key: Int, value: Bitmap): Int {
            return (value.byteCount / 1024).coerceAtLeast(1)
        }
    }

    suspend fun openVideo(uri: Uri): Result<VideoMetadata> = withContext(Dispatchers.IO) {
        decodeMutex.withLock {
            runCatching {
                releaseInternal()

                val mmr = MediaMetadataRetriever()
                mmr.setDataSource(context, uri)
                retriever = mmr

                val rawWidth = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 1280
                val rawHeight = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 720
                val rotation = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
                val durationMs = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 1000L

                val (dispW, dispH) = if (rotation == 90 || rotation == 270) {
                    rawHeight to rawWidth
                } else {
                    rawWidth to rawHeight
                }

                var detectedFps = extractFpsViaExtractor(uri)
                if (detectedFps <= 1f) {
                    val frameCountMeta = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                        mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_FRAME_COUNT)?.toIntOrNull()
                    } else null
                    detectedFps = if (frameCountMeta != null && durationMs > 0L) {
                        (frameCountMeta * 1000f / durationMs.toFloat()).coerceIn(12f, 120f)
                    } else {
                        24f
                    }
                }

                val frameCountFromMeta = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_FRAME_COUNT)?.toIntOrNull()
                } else null

                val totalFrames = (frameCountFromMeta ?: ((durationMs / 1000f) * detectedFps).roundToInt())
                    .coerceAtLeast(1)

                val meta = VideoMetadata(
                    uri = uri,
                    displayName = queryDisplayName(uri),
                    width = dispW.coerceAtLeast(1),
                    height = dispH.coerceAtLeast(1),
                    fps = detectedFps,
                    durationMs = durationMs.coerceAtLeast(1L),
                    totalFrames = totalFrames,
                    rotationDegrees = rotation
                )
                currentMetadata = meta
                meta
            }
        }
    }

    /**
     * Decodes a specific frame index accurately (random access / scrubbing / backward pass).
     */
    suspend fun getFrame(frameIndex: Int, maxDecodeWidth: Int = 1440): Bitmap? = withContext(Dispatchers.IO) {
        val meta = currentMetadata ?: return@withContext null
        val clampedFrame = frameIndex.coerceIn(0, meta.totalFrames - 1)

        frameCache.get(clampedFrame)?.let { cached ->
            if (!cached.isRecycled) return@withContext cached
        }

        decodeMutex.withLock {
            frameCache.get(clampedFrame)?.let { cached ->
                if (!cached.isRecycled) return@withLock cached
            }

            val mmr = retriever ?: return@withLock null
            val maxSrcDim = max(meta.width, meta.height)
            val rawBitmap: Bitmap? = try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && maxSrcDim <= maxDecodeWidth) {
                    mmr.getFrameAtIndex(clampedFrame)
                } else {
                    val frameTimeUs = ((clampedFrame.toDouble() / meta.fps.toDouble()) * 1_000_000.0)
                        .roundToLong()
                        .coerceIn(0L, (meta.durationMs * 1000L).coerceAtLeast(0L))
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1 && maxSrcDim > maxDecodeWidth) {
                        val scale = maxDecodeWidth.toFloat() / maxSrcDim.toFloat()
                        val targetW = (meta.width * scale).roundToInt().coerceAtLeast(1)
                        val targetH = (meta.height * scale).roundToInt().coerceAtLeast(1)
                        mmr.getScaledFrameAtTime(
                            frameTimeUs,
                            MediaMetadataRetriever.OPTION_CLOSEST,
                            targetW,
                            targetH
                        )
                    } else {
                        mmr.getFrameAtTime(frameTimeUs, MediaMetadataRetriever.OPTION_CLOSEST)
                    }
                }
            } catch (_: Throwable) {
                val frameTimeUs = ((clampedFrame.toDouble() / meta.fps.toDouble()) * 1_000_000.0).roundToLong()
                runCatching { mmr.getFrameAtTime(frameTimeUs, MediaMetadataRetriever.OPTION_CLOSEST) }.getOrNull()
            }

            val normalized = rawBitmap?.let { bmp ->
                val maxDim = max(bmp.width, bmp.height)
                if (maxDim > maxDecodeWidth) {
                    val s = maxDecodeWidth.toFloat() / maxDim.toFloat()
                    val nw = (bmp.width * s).roundToInt().coerceAtLeast(1)
                    val nh = (bmp.height * s).roundToInt().coerceAtLeast(1)
                    val scaled = Bitmap.createScaledBitmap(bmp, nw, nh, true)
                    if (scaled !== bmp) bmp.recycle()
                    scaled
                } else {
                    bmp
                }
            }

            if (normalized != null) {
                frameCache.put(clampedFrame, normalized)
            }
            normalized
        }
    }

    /**
     * Opens a fast sequential MediaCodec decoder stream for O(N) forward tracking and export.
     * Falls back seamlessly to [getFrame] if the codec stream cannot deliver an Image for a frame.
     */
    fun openSequentialStream(startFrame: Int, maxDecodeWidth: Int): SequentialFrameReader? {
        val meta = currentMetadata ?: return null
        return runCatching {
            SequentialFrameReader(
                context = context,
                metadata = meta,
                startFrame = startFrame,
                maxDecodeWidth = maxDecodeWidth,
                fallbackDecoder = this
            )
        }.getOrNull()
    }

    fun getCachedFrame(frameIndex: Int): Bitmap? {
        val bmp = frameCache.get(frameIndex) ?: return null
        return if (bmp.isRecycled) null else bmp
    }

    fun cacheFrame(frameIndex: Int, bitmap: Bitmap) {
        if (!bitmap.isRecycled && frameCache.get(frameIndex) == null) {
            frameCache.put(frameIndex, bitmap)
        }
    }

    /**
     * Extracts lightweight filmstrip thumbnails across the clip using fast keyframe seeking (OPTION_CLOSEST_SYNC).
     */
    suspend fun extractFilmstripThumbnails(count: Int = 8, thumbMaxDim: Int = 112): List<Bitmap> =
        withContext(Dispatchers.IO) {
            decodeMutex.withLock {
                val meta = currentMetadata ?: return@withLock emptyList()
                val mmr = retriever ?: return@withLock emptyList()
                val n = count.coerceIn(2, 14)
                val aspect = meta.width.toFloat() / meta.height.toFloat().coerceAtLeast(1f)
                val tw = if (aspect >= 1f) thumbMaxDim else (thumbMaxDim * aspect).roundToInt().coerceAtLeast(24)
                val th = if (aspect >= 1f) (thumbMaxDim / aspect).roundToInt().coerceAtLeast(24) else thumbMaxDim
                val thumbs = ArrayList<Bitmap>(n)
                for (i in 0 until n) {
                    val frac = if (n == 1) 0f else i.toFloat() / (n - 1).toFloat()
                    val timeUs = (meta.durationMs * 1000.0 * frac).roundToLong()
                        .coerceIn(0L, (meta.durationMs * 1000L).coerceAtLeast(0L))
                    val bmp = runCatching {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                            mmr.getScaledFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, tw, th)
                        } else {
                            mmr.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)?.let { raw ->
                                val scaled = Bitmap.createScaledBitmap(raw, tw, th, false)
                                if (scaled !== raw) raw.recycle()
                                scaled
                            }
                        }
                    }.getOrNull()
                    if (bmp != null) thumbs.add(bmp)
                }
                thumbs
            }
        }

    fun clearCache() {
        frameCache.evictAll()
    }

    fun release() {
        releaseInternal()
    }

    private fun releaseInternal() {
        frameCache.evictAll()
        runCatching { retriever?.release() }
        retriever = null
        currentMetadata = null
    }

    private fun extractFpsViaExtractor(uri: Uri): Float {
        val extractor = MediaExtractor()
        return try {
            extractor.setDataSource(context, uri, null)
            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME) ?: ""
                if (mime.startsWith("video/")) {
                    if (fmt.containsKey(MediaFormat.KEY_FRAME_RATE)) {
                        val fps = try {
                            fmt.getInteger(MediaFormat.KEY_FRAME_RATE).toFloat()
                        } catch (_: ClassCastException) {
                            fmt.getFloat(MediaFormat.KEY_FRAME_RATE)
                        }
                        if (fps > 1f) return fps.coerceIn(1f, 240f)
                    }
                }
            }
            24f
        } catch (_: Throwable) {
            24f
        } finally {
            runCatching { extractor.release() }
        }
    }

    private fun queryDisplayName(uri: Uri): String {
        if (uri.scheme == "file") {
            return uri.lastPathSegment ?: "clip.mp4"
        }
        return runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) cursor.getString(idx) else null
                } else null
            }
        }.getOrNull() ?: uri.lastPathSegment ?: "clip.mp4"
    }
}

/**
 * High-speed sequential H.264/HEVC decoder using MediaExtractor + MediaCodec YUV420 output.
 */
class SequentialFrameReader(
    context: Context,
    private val metadata: VideoMetadata,
    startFrame: Int,
    private val maxDecodeWidth: Int,
    private val fallbackDecoder: VideoFrameDecoder
) : Closeable {

    private val extractor = MediaExtractor()
    private var codec: MediaCodec? = null
    private var inputEos = false
    private var outputEos = false
    private val bufferInfo = MediaCodec.BufferInfo()
    private var argbScratch: IntArray? = null
    private var yBytesScratch: ByteArray? = null
    private var uBytesScratch: ByteArray? = null
    private var vBytesScratch: ByteArray? = null
    private val rotMatrix = Matrix()
    private var currentDecodedIndex = -1
    private var streamUsable = false

    init {
        try {
            extractor.setDataSource(context, metadata.uri, null)
            var videoTrack = -1
            var videoFormat: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME) ?: ""
                if (mime.startsWith("video/")) {
                    videoTrack = i
                    videoFormat = fmt
                    break
                }
            }
            if (videoTrack >= 0 && videoFormat != null) {
                extractor.selectTrack(videoTrack)
                val startUs = ((startFrame.toDouble() / metadata.fps.toDouble()) * 1_000_000.0).roundToLong()
                extractor.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)

                val mime = videoFormat.getString(MediaFormat.KEY_MIME)!!
                videoFormat.setInteger(
                    MediaFormat.KEY_COLOR_FORMAT,
                    MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible
                )
                val mc = MediaCodec.createDecoderByType(mime)
                mc.configure(videoFormat, null, null, 0)
                mc.start()
                codec = mc
                streamUsable = true
            }
        } catch (_: Throwable) {
            streamUsable = false
        }
    }

    suspend fun nextFrame(targetFrame: Int): Bitmap? {
        if (!streamUsable || codec == null) {
            return fallbackDecoder.getFrame(targetFrame, maxDecodeWidth)
        }

        val targetUs = ((targetFrame.toDouble() / metadata.fps.toDouble()) * 1_000_000.0).roundToLong()
        val halfFrameUs = (500_000.0 / metadata.fps.toDouble()).roundToLong()
        val mc = codec!!

        var safetyCounter = 0
        while (!outputEos && safetyCounter < 400) {
            safetyCounter++
            if (!inputEos) {
                val inIdx = mc.dequeueInputBuffer(1_500L)
                if (inIdx >= 0) {
                    val inBuf = mc.getInputBuffer(inIdx)
                    if (inBuf != null) {
                        val size = extractor.readSampleData(inBuf, 0)
                        if (size < 0) {
                            mc.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputEos = true
                        } else {
                            mc.queueInputBuffer(inIdx, 0, size, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }
            }

            val outIdx = mc.dequeueOutputBuffer(bufferInfo, 2_500L)
            if (outIdx >= 0) {
                val isEos = (bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0
                if (isEos) outputEos = true

                val ptsUs = bufferInfo.presentationTimeUs
                val shouldEmit = ptsUs >= targetUs - halfFrameUs || isEos
                var emittedBitmap: Bitmap? = null

                if (shouldEmit && bufferInfo.size > 0) {
                    val img = runCatching { mc.getOutputImage(outIdx) }.getOrNull()
                    if (img != null) {
                        emittedBitmap = yuv420ImageToBitmap(img, metadata.rotationDegrees, maxDecodeWidth)
                        img.close()
                    }
                }
                mc.releaseOutputBuffer(outIdx, false)

                if (emittedBitmap != null) {
                    currentDecodedIndex = targetFrame
                    return emittedBitmap
                }
            }
        }

        return fallbackDecoder.getFrame(targetFrame, maxDecodeWidth)
    }

    private fun yuv420ImageToBitmap(image: Image, rotationDegrees: Int, maxWidth: Int): Bitmap? {
        val planes = image.planes
        if (planes.size < 3) return null
        val srcW = image.width
        val srcH = image.height
        if (srcW <= 0 || srcH <= 0) return null

        // Determine stride downsampling for 4K speed
        val dispRawW = if (rotationDegrees == 90 || rotationDegrees == 270) srcH else srcW
        val step = max(1, dispRawW / maxWidth)
        val outW = (srcW / step).coerceAtLeast(1)
        val outH = (srcH / step).coerceAtLeast(1)

        val needed = outW * outH
        var argb = argbScratch
        if (argb == null || argb.size != needed) {
            argb = IntArray(needed)
            argbScratch = argb
        }

        val yPlane = planes[0]
        val uPlane = planes[1]
        val vPlane = planes[2]

        val yBuf = yPlane.buffer
        val uBuf = uPlane.buffer
        val vBuf = vPlane.buffer

        val yLen = yBuf.remaining()
        val uLen = uBuf.remaining()
        val vLen = vBuf.remaining()

        var yBytes = yBytesScratch
        if (yBytes == null || yBytes.size < yLen) {
            yBytes = ByteArray(yLen)
            yBytesScratch = yBytes
        }
        var uBytes = uBytesScratch
        if (uBytes == null || uBytes.size < uLen) {
            uBytes = ByteArray(uLen)
            uBytesScratch = uBytes
        }
        var vBytes = vBytesScratch
        if (vBytes == null || vBytes.size < vLen) {
            vBytes = ByteArray(vLen)
            vBytesScratch = vBytes
        }

        yBuf.get(yBytes, 0, yLen)
        uBuf.get(uBytes, 0, uLen)
        vBuf.get(vBytes, 0, vLen)

        val yRowStride = yPlane.rowStride
        val yPixStride = yPlane.pixelStride
        val uRowStride = uPlane.rowStride
        val uPixStride = uPlane.pixelStride
        val vRowStride = vPlane.rowStride
        val vPixStride = vPlane.pixelStride

        if (yPixStride == 1 && step == 1) {
            for (oy in 0 until outH) {
                val yRowOff = oy * yRowStride
                val uvRow = oy shr 1
                val uRowOff = uvRow * uRowStride
                val vRowOff = uvRow * vRowStride
                val dstOff = oy * outW

                for (ox in 0 until outW) {
                    val yRaw = (yBytes[yRowOff + ox].toInt() and 0xFF) - 16
                    val uvCol = ox shr 1
                    val uVal = (uBytes[uRowOff + uvCol * uPixStride].toInt() and 0xFF) - 128
                    val vVal = (vBytes[vRowOff + uvCol * vPixStride].toInt() and 0xFF) - 128

                    val y1192 = if (yRaw > 0) 1192 * yRaw else 0
                    var r = (y1192 + 1634 * vVal) shr 10
                    var g = (y1192 - 833 * vVal - 400 * uVal) shr 10
                    var b = (y1192 + 2066 * uVal) shr 10

                    if (r < 0) r = 0 else if (r > 255) r = 255
                    if (g < 0) g = 0 else if (g > 255) g = 255
                    if (b < 0) b = 0 else if (b > 255) b = 255

                    argb[dstOff + ox] = -0x1000000 or (r shl 16) or (g shl 8) or b
                }
            }
        } else {
            for (oy in 0 until outH) {
                val sy = oy * step
                val yRowOff = sy * yRowStride
                val uvRow = sy shr 1
                val uRowOff = uvRow * uRowStride
                val vRowOff = uvRow * vRowStride
                val dstOff = oy * outW

                for (ox in 0 until outW) {
                    val sx = ox * step
                    val yRaw = (yBytes[yRowOff + sx * yPixStride].toInt() and 0xFF) - 16
                    val uvCol = sx shr 1
                    val uVal = (uBytes[uRowOff + uvCol * uPixStride].toInt() and 0xFF) - 128
                    val vVal = (vBytes[vRowOff + uvCol * vPixStride].toInt() and 0xFF) - 128

                    val y1192 = if (yRaw > 0) 1192 * yRaw else 0
                    var r = (y1192 + 1634 * vVal) shr 10
                    var g = (y1192 - 833 * vVal - 400 * uVal) shr 10
                    var b = (y1192 + 2066 * uVal) shr 10

                    if (r < 0) r = 0 else if (r > 255) r = 255
                    if (g < 0) g = 0 else if (g > 255) g = 255
                    if (b < 0) b = 0 else if (b > 255) b = 255

                    argb[dstOff + ox] = -0x1000000 or (r shl 16) or (g shl 8) or b
                }
            }
        }

        val baseBmp = Bitmap.createBitmap(argb, outW, outH, Bitmap.Config.ARGB_8888)
        if (rotationDegrees == 0) return baseBmp

        rotMatrix.reset()
        rotMatrix.postRotate(rotationDegrees.toFloat())
        val rotated = Bitmap.createBitmap(baseBmp, 0, 0, outW, outH, rotMatrix, false)
        if (rotated !== baseBmp) baseBmp.recycle()
        return rotated
    }

    override fun close() {
        runCatching { codec?.stop() }
        runCatching { codec?.release() }
        runCatching { extractor.release() }
        codec = null
    }
}
